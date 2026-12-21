package com.github.maoyingshi.osc.tv.player.extractor;

import android.net.Uri;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.Constant;
import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.bean.Episode;
import com.github.maoyingshi.osc.tv.bean.Result;
import com.github.maoyingshi.osc.tv.exception.ExtractException;
import com.github.maoyingshi.osc.tv.module.ModuleDefinition;
import com.github.maoyingshi.osc.tv.module.ModuleManager;
import com.github.maoyingshi.osc.tv.module.ModulePrompt;
import com.github.maoyingshi.osc.tv.module.ModuleUnavailableException;
import com.github.maoyingshi.osc.tv.player.Source;
import com.github.maoyingshi.osc.tv.utils.ResUtil;
import com.github.maoyingshi.osc.tv.utils.TorrentUrl;
import com.github.maoyingshi.osc.tv.utils.UrlUtil;
import com.github.catvod.utils.Path;
import com.xunlei.downloadlib.XLTaskHelper;
import com.xunlei.downloadlib.parameter.GetTaskId;
import com.xunlei.downloadlib.parameter.XLTaskInfo;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;

public class Thunder implements Source.Extractor {
    private Request current;
    private GetTaskId playing;

    /** 迅雷 .so 是否已在本进程内预载成功（仅供释放路径判断能否触 XLTaskHelper；
     *  .so 一旦载入无法卸载，但能不能新用由模块状态决定，见 ensureLoaded）。 */
    private static volatile boolean sLoaded;

    /**
     * 确保迅雷模块可用且已预载：每次都重新判定模块状态——运行中关/删/损坏/
     * 过期后立即返回 false，新解析回四态提示，不再凭 sLoaded 继续用已载入
     * 的 .so（正在播放的任务不受影响）。XLTaskHelper 首次触碰即加载 native
     * 库，所以任何 XLTaskHelper.get() 之前都必须先过这一关，否则抛
     * UnsatisfiedLinkError。做文件 IO（读 manifest），调用方保证在工作线程
     * 执行（播放解析与剧集解析均在后台线程）。
     */
    static boolean ensureLoaded() {
        boolean loaded = ModuleManager.getInstance(App.get())
                .ensureLoaded(ModuleDefinition.THUNDER);
        if (loaded) sLoaded = true;
        return loaded;
    }

    /** 迅雷 .so 是否已在本进程载入（未载入时任何 XLTaskHelper 触碰都会抛 UnsatisfiedLinkError）。 */
    static boolean loaded() {
        return sLoaded;
    }

    private static void requireModule() throws ExtractException {
        if (ensureLoaded()) return;
        // 四态文案 + 可点击直达模块页迅雷行（60 秒去重），异常文案同义兜底。
        ModuleUnavailableException.State state = ModuleManager.getInstance(App.get())
                .unavailableState(ModuleDefinition.THUNDER);
        if (state == null) state = ModuleUnavailableException.State.CORRUPT;
        ModuleUnavailableException unavailable =
                new ModuleUnavailableException(ModuleDefinition.THUNDER, state);
        ModulePrompt.showUnavailableFromForeground(unavailable);
        throw new ExtractException("磁力/电驴播放需要迅雷模块，" + unavailable.getMessage());
    }

    @Override
    public boolean match(Uri uri) {
        return List.of("magnet", "thunder", "ed2k").contains(UrlUtil.scheme(uri)) || Parser.isTorrent(uri.toString());
    }

    @Override
    public String fetch(String url) throws Exception {
        Result result = new Result();
        result.setUrl(url);
        return fetch(result);
    }

    @Override
    public String fetch(Result result) throws Exception {
        Request request = begin();
        try {
            String url = resolve(request, result, result.getUrl().v());
            publish(request, true);
            return url;
        } finally {
            cancel(request);
        }
    }

    public synchronized Request begin() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        ThunderMetadata.cancelExit();
        cancel(current);
        return current = new Request();
    }

    public synchronized void cancel(Request request) {
        if (request == null || request != current) return;
        current = null;
        request.cancel();
        if (request.pending != null) discard(request.pending);
    }

    public synchronized void fail(Request request) {
        if (request != current) return;
        request.failed = true;
        GetTaskId task = request.pending;
        request.pending = null;
        if (task != null) discard(task);
    }

    public synchronized boolean isCurrent(Request request) {
        return request != null && request == current;
    }

    public synchronized void publish(Request request, boolean playable) {
        request.check();
        if (request != current) throw new CancellationException();
        if (!playable) {
            cancel(request);
            return;
        }
        GetTaskId previous = playing;
        playing = request.pending;
        current = null;
        if (previous != null) discard(previous);
    }

    public String resolve(Request request, Result result, String id) throws Exception {
        request.check();
        // fork 模块化：迅雷 .so 不在基础包，触 XLTaskHelper 前必须先过模块门禁。
        requireModule();
        String url = result.getUrl().v();
        TorrentUrl selected = TorrentUrl.match(id) ? TorrentUrl.from(id) : null;
        if (TorrentUrl.match(url)) {
            TorrentUrl target = TorrentUrl.from(url);
            if (selected == null) selected = target;
            url = target.id();
        }
        // deleteTask recursively deletes all downloads under the task path, even siblings.
        File directory = directory();
        try {
            ThunderMetadata.Media media = ThunderMetadata.resolve(url, result, TorrentUrl.original(id), selected, request);
            if (media.torrent() == null && List.of("http", "https").contains(UrlUtil.scheme(media.url()))) {
                request.remaining();
                return media.url();
            }
            GetTaskId task = create(request, media, directory);
            File file;
            if (media.torrent() != null) {
                // The legacy helper dereferences a null filename in getTaskInfo(BT).
                // Use a nonexistent status path to obtain the real parent status.
                if (task.getFileName() == null) task.mFileName = ".status-" + UUID.randomUUID();
                int index = media.index();
                while (true) {
                    request.remaining();
                    status(XLTaskHelper.get().getTaskInfo(task));
                    request.check();
                    if (status(XLTaskHelper.get().getBtSubTaskInfo(task, index).mTaskInfo) != 0) break;
                    request.pause();
                }
                file = TorrentUrl.resolve(directory, media.name());
            } else {
                file = TorrentUrl.resolve(directory, task.getFileName());
                status(XLTaskHelper.get().getTaskInfo(task));
            }
            request.remaining();
            String local = XLTaskHelper.get().getLocalUrl(file);
            request.remaining();
            if (local == null || local.trim().isEmpty()) throw new IOException("Missing local stream");
            result.useThunderStream();
            return local;
        } finally {
            if (request.pending == null) Path.clear(directory);
        }
    }

    private GetTaskId create(Request request, ThunderMetadata.Media media, File directory) throws Exception {
        request.remaining();
        ThunderMetadata.retain();
        boolean owned = false;
        try {
            XLTaskHelper sdk = XLTaskHelper.get();
            GetTaskId task = media.torrent() == null ? sdk.addThunderTask(media.url(), directory)
                    : sdk.addTorrentTask(media.torrent(), directory, media.index());
            if (task == null || task.getTaskId() <= 0) throw new IOException("Thunder task failed");
            synchronized (this) {
                if (request == current) {
                    request.pending = task;
                    owned = true;
                    return task;
                }
            }
            sdk.deleteTask(task);
            throw new CancellationException();
        } finally {
            if (!owned) ThunderMetadata.drop();
        }
    }

    static File directory() throws IOException {
        File root = Path.thunder();
        if (!root.getCanonicalFile().getParentFile().equals(Path.cache().getCanonicalFile()))
            throw new IllegalArgumentException("Invalid Thunder root");
        File directory = TorrentUrl.resolve(root, UUID.randomUUID().toString());
        if (!directory.mkdir()) throw new IOException("Could not create Thunder directory");
        return directory;
    }

    private static void discard(GetTaskId task) {
        try {
            XLTaskHelper.get().deleteTask(task);
            Path.clear(task.getSavePath());
        } finally {
            ThunderMetadata.drop();
        }
    }

    static int status(XLTaskInfo info) throws ExtractException {
        if (info == null) throw new ExtractException("Missing Thunder task status");
        if (info.mTaskStatus == 3) throw new ExtractException(info.getErrorMsg());
        if (info.mTaskStatus < 0 || info.mTaskStatus > 2) throw new ExtractException("Unexpected Thunder status");
        return info.mTaskStatus;
    }

    @Override
    public synchronized void stop() {
        try {
            cancel(current);
        } finally {
            GetTaskId previous = playing;
            playing = null;
            if (previous != null) discard(previous);
        }
    }

    @Override
    public synchronized void exit() {
        try {
            stop();
        } finally {
            ThunderMetadata.releaseWhenIdle();
        }
    }

    public static final class Request {
        private final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Constant.TIMEOUT_VOD);
        private volatile boolean canceled;
        private volatile boolean failed;
        private GetTaskId pending;
        private Call download;

        public void check() {
            if (canceled || failed || Thread.currentThread().isInterrupted()) throw new CancellationException();
        }

        public boolean canceled() {
            return canceled;
        }

        long remaining() throws ExtractException {
            check();
            long left = deadline - System.nanoTime();
            if (left <= 0) throw new ExtractException(ResUtil.getString(R.string.error_play_timeout));
            return left;
        }

        void pause() throws Exception {
            TimeUnit.NANOSECONDS.sleep(Math.min(remaining(), TimeUnit.MILLISECONDS.toNanos(100)));
        }

        synchronized void attach(Call call) {
            check();
            download = call;
        }

        synchronized void detach() {
            download = null;
        }

        private synchronized void cancel() {
            canceled = true;
            if (download != null) download.cancel();
        }
    }

    public record Parser(String url) implements Callable<List<Episode>> {
        public static boolean match(String url) {
            return List.of("magnet", "thunder", "ed2k").contains(UrlUtil.scheme(url)) || isTorrent(url);
        }

        public static Parser get(String url) {
            return new Parser(url);
        }

        public static boolean isTorrent(String url) {
            Uri uri = Uri.parse(url);
            if (!List.of("", "file", "http", "https", "content").contains(UrlUtil.scheme(uri))) return false;
            String path = uri.getLastPathSegment();
            return path != null && path.split(";", 2)[0].toLowerCase(Locale.ROOT).endsWith(".torrent");
        }

        @Override
        public List<Episode> call() throws Exception {
            requireModule();
            Result result = new Result();
            ThunderMetadata.Media media = ThunderMetadata.resolve(TorrentUrl.original(url), result, TorrentUrl.original(url),
                    TorrentUrl.match(url) ? TorrentUrl.from(url) : null, new Request());
            if (media.torrent() != null) return result.getResolvedEpisodes();
            return List.of(Episode.create(media.name(), media.url()));
        }
    }
}
