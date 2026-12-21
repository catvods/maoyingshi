package com.github.maoyingshi.osc.tv.utils;

import com.github.maoyingshi.osc.tv.App;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Path;
import com.google.common.net.HttpHeaders;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Future;

import okhttp3.Response;

public class Download {

    private final File file;
    private final String url;
    private Callback callback;
    private Future<?> future;
    private String tag;
    private volatile String currentUrl;
    private volatile boolean canceled;

    public static Download create(String url, File file) {
        return new Download(url, file);
    }

    public Download(String url, File file) {
        this.tag = url;
        // 上游可能已用 UrlUtil.convert 拼过首选镜像（壁纸/TVBus so 等）：
        // 还原源地址，rankedCandidates 才能展开全部镜像测速/轮询/直连回退。
        this.url = GithubProxy.unwrap(url);
        this.currentUrl = url;
        this.file = file;
    }

    public Download tag(String tag) {
        this.tag = tag;
        return this;
    }

    public File get() {
        doInBackground();
        return file;
    }

    public void start(Callback callback) {
        this.callback = callback;
        this.canceled = false;
        future = Task.submit(this::doInBackground);
    }

    public Download cancel() {
        canceled = true;
        if (future != null) future.cancel(true);
        OkHttp.cancel(tag);
        if (currentUrl != null) OkHttp.cancel(currentUrl);
        Path.clear(file);
        future = null;
        return this;
    }

    private void doInBackground() {
        // GitHub release/raw 下载：自动模式先测速排名镜像（含直连），失败逐个
        // 切换下一个镜像重下；非 GitHub 地址只有一个候选，行为不变。
        Exception lastError = null;
        for (String candidate : GithubProxy.rankedCandidates(url, () -> canceled)) {
            if (canceled) break;
            currentUrl = candidate;
            try (Response res = OkHttp.newCall(candidate, candidate).execute()) {
                if (!res.isSuccessful()) throw new IOException("Download failed: HTTP " + res.code());
                if (res.body() == null) throw new IOException("Download failed: empty response");
                boolean completed = download(res.body().byteStream(), getLength(res));
                if (!completed || canceled) {
                    Path.clear(file);
                    return;
                }
                if (callback != null) App.post(() -> {
                    if (!canceled) callback.success(file);
                });
                return;
            } catch (Exception e) {
                Path.clear(file);
                if (canceled || isCanceled(e)) return;
                lastError = e;
            }
        }
        if (canceled) return;
        String message = lastError == null ? "Download failed" : lastError.getMessage();
        if (callback != null) App.post(() -> callback.error(message));
        else throw new RuntimeException(message, lastError);
    }

    private boolean download(InputStream is, long length) throws IOException {
        try (BufferedInputStream input = new BufferedInputStream(is); FileOutputStream os = new FileOutputStream(Path.create(file))) {
            byte[] buffer = new byte[16384];
            int readBytes;
            int lastProgress = -1;
            long totalBytes = 0;
            long startTime = System.currentTimeMillis();
            long lastNotifyTime = startTime;
            long lastNotifyBytes = 0;
            if (callback != null) App.post(() -> callback.progress(length > 0 ? 0 : -1, 0, length, 0, 0));
            while ((readBytes = input.read(buffer)) != -1) {
                if (canceled || Thread.currentThread().isInterrupted()) return false;
                totalBytes += readBytes;
                os.write(buffer, 0, readBytes);
                if (callback == null) continue;
                long now = System.currentTimeMillis();
                int progress = length > 0 ? (int) (totalBytes * 100.0 / length) : -1;
                boolean shouldNotify = progress != lastProgress || now - lastNotifyTime >= 1000;
                if (!shouldNotify) continue;
                long deltaTime = Math.max(1, now - lastNotifyTime);
                long speed = (totalBytes - lastNotifyBytes) * 1000 / deltaTime;
                long elapsed = now - startTime;
                lastProgress = progress;
                lastNotifyTime = now;
                lastNotifyBytes = totalBytes;
                long bytes = totalBytes;
                long total = length;
                App.post(() -> callback.progress(progress, bytes, total, speed, elapsed));
            }
            if (length > 0 && totalBytes != length) throw new IOException("Download incomplete");
            return !canceled;
        }
    }

    private boolean isCanceled(Exception e) {
        String message = e.getMessage();
        return "Canceled".equals(message) || "Socket closed".equals(message);
    }

    private long getLength(Response res) {
        try {
            String header = res.header(HttpHeaders.CONTENT_LENGTH);
            return header != null ? Long.parseLong(header) : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    public interface Callback {

        void progress(int progress);

        default void progress(int progress, long bytes, long total, long speed, long elapsed) {
            progress(progress);
        }

        void error(String msg);

        void success(File file);
    }
}
