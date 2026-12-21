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
        Path.clear(new File(file.getPath() + ".download-part"));
        future = null;
        return this;
    }

    private void doInBackground() {
        // GitHub release/raw 下载：自动模式先测速排名镜像（含直连），失败逐个
        // 切换下一个镜像重下；非 GitHub 地址只有一个候选，行为不变。
        // 先下到临时文件、内容嗅探通过才替换目标：镜像 200 错误页不能毒化
        // 已有缓存（EPG/jar/壁纸/so），失败也不删旧的好缓存。
        Exception lastError = null;
        File temp = new File(file.getPath() + ".download-part");
        for (String candidate : GithubProxy.rankedCandidates(url, () -> canceled)) {
            if (canceled) break;
            currentUrl = candidate;
            int httpCode = 0;
            try (Response res = OkHttp.newCall(candidate, candidate).execute()) {
                httpCode = res.code();
                if (!res.isSuccessful()) throw new IOException("Download failed: HTTP " + res.code());
                if (res.body() == null) throw new IOException("Download failed: empty response");
                String contentType = res.header(HttpHeaders.CONTENT_TYPE, "");
                boolean completed = download(res.body().byteStream(), getLength(res),
                        temp, contentType);
                if (!completed || canceled) {
                    Path.clear(temp);
                    return;
                }
                if (!replace(temp, file)) throw new IOException("Download failed: cannot save file");
                if (callback != null) App.post(() -> {
                    if (!canceled) callback.success(file);
                });
                return;
            } catch (Exception e) {
                Path.clear(temp);
                if (canceled || isCanceled(e)) return;
                // 404 等源站问题不冷却镜像；内容校验失败（200 错误页）
                // 时 httpCode 是 200，按镜像问题记冷却。
                GithubProxy.markCandidateFailed(candidate,
                        httpCode == 200 ? 0 : httpCode);
                lastError = e;
            }
        }
        if (canceled) return;
        String message = lastError == null ? "Download failed" : lastError.getMessage();
        if (callback != null) App.post(() -> callback.error(message));
        else throw new RuntimeException(message, lastError);
    }

    private static boolean replace(File temp, File target) {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        if (temp.renameTo(target)) return true;
        // 跨文件系统等 rename 失败时复制兜底。
        try (InputStream in = new java.io.FileInputStream(temp);
             FileOutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[16384];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            Path.clear(temp);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private boolean download(InputStream is, long length, File temp,
                             String contentType) throws IOException {
        try (BufferedInputStream input = new BufferedInputStream(is); FileOutputStream os = new FileOutputStream(Path.create(temp))) {
            byte[] buffer = new byte[16384];
            int readBytes;
            int lastProgress = -1;
            long totalBytes = 0;
            long startTime = System.currentTimeMillis();
            long lastNotifyTime = startTime;
            long lastNotifyBytes = 0;
            if (callback != null) App.post(() -> callback.progress(length > 0 ? 0 : -1, 0, length, 0, 0));
            // 先攒头部（最多 512 字节）嗅探再落盘：按源地址扩展名嗅探
            // （zip/jar PK 或 dex、so ELF、图片魔数、xml.gz 透明解压文本、
            // 文本拒绝 HTML 错误页），不可信抛错切下一个候选、毒化内容不
            // 进缓存。攒满再判，网络小分片（首读几字节）不误杀合法文件。
            byte[] head = new byte[512];
            int headLength = 0;
            while (headLength < head.length
                    && (readBytes = input.read(head, headLength, head.length - headLength)) != -1) {
                if (canceled || Thread.currentThread().isInterrupted()) return false;
                headLength += readBytes;
            }
            if (headLength > 0
                    && !GithubProxy.isPlausibleContent(url, head, headLength, contentType)
                    && !GithubProxy.isPlausibleContent(file.getName(), head, headLength,
                            contentType)) {
                throw new IOException("Download failed: unexpected content");
            }
            if (headLength > 0) {
                totalBytes += headLength;
                os.write(head, 0, headLength);
            }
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
            if (totalBytes <= 0) throw new IOException("Download failed: empty response");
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
