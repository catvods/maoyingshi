package com.github.maoyingshi.osc.tv.module;

import com.github.catvod.net.OkHttp;
import com.github.maoyingshi.osc.tv.utils.GithubProxy;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Response;

/**
 * 模块 zip 下载：OkHttp + 断点续传（Range）+ 进度回调。
 *
 * <p>加速设置（2026-11-25 19:32 用户补充）：在线下载必须走现有的 GitHub 代理
 * {@link GithubProxy#apply(String)}，用用户配好的代理源/模式下载；代理失败时照
 * NodeLib 的做法回退直连（{@code NodeLib.fetch}：代理 URL 失败且与源 URL 不同时重试源 URL），
 * 直连也失败才报下载失败。本地导入是本地文件，不走代理、不受影响；代理配成直连（DIRECT）
 * 时 {@code GithubProxy.apply} 原样返回源 URL，下载即直连。
 * 调用方保证在工作线程执行；不做 UI。
 *
 * <p>弱网修法（2026-12-02，run 82 用户报总包下载 0% 卡住、动了又冻住）：同一 URL 失败后
 * 按 Range 断点续传重试（指数退避），代理源按配置列表轮询、轮完再回退直连；进度 256KB 或
 * 500ms 推一次，并上报当前阶段（代理 host / 直连、第几次重试）。
 *
 * <p>卡住看门狗（2026-12-30，用户报组件重新下载「卡 0 速」）：此前只有 90 秒读超时，
 * 且同一 URL 先重试 3 次才换源——响应头不来/无字节时单候选最长约 290 秒、6 个候选
 * 近半小时停在 0%，细流（每 &lt;90 秒来一点字节）更可无限拖；取消令牌也只在读到
 * 字节后才查，卡住时点取消无反应。现照市场下载（VpMarketActivity.DownloadWatchdog）
 * 加单候选看门狗：响应头 15 秒不来、无进展 15 秒、或 20 秒窗口平均低于 8KB/s，
 * 立即 cancel 当前 Call 并换下一个候选（已下字节留半截文件、下一候选 Range 续传），
 * 不再在同一卡住地址上重试；取消同样由看门狗立即断开。全部候选都卡住时错误
 * 带卡住原因与源，不再无声停在 0%。
 */
public final class ModuleDownloader {

    /** 连接/读超时：看门狗是主判定，这里只作兜底（原 90 秒，卡 0 速时太久）。 */
    private static final long CONNECT_TIMEOUT_MS = 10 * 1000L;
    private static final long READ_TIMEOUT_MS = 20 * 1000L;
    private static final int BUFFER_SIZE = 64 * 1024;
    /** 进度回调节流：收到 256KB 或距上次推送 500ms 即推一次，结束时再推一次（原每 1MB）。 */
    private static final long PROGRESS_STEP_BYTES = 256 * 1024L;
    private static final long PROGRESS_INTERVAL_MS = 500L;
    /** 同一 URL 失败后的断点续传重试次数（不含首次尝试）：2 次，退避 5s、15s。 */
    private static final int MAX_RETRIES_PER_URL = 2;
    private static final long[] RETRY_BACKOFF_MS = {5 * 1000L, 15 * 1000L};
    /** HTTP 状态码类错误的返回前缀：这类错误不重试同一 URL，直接换下一个候选源。 */
    private static final String HTTP_ERROR_PREFIX = "下载失败 HTTP ";
    /** 看门狗判定卡住的返回前缀：同上不重试同一 URL，直接换下一个候选源。 */
    private static final String STALL_ERROR_PREFIX = "下载卡住（";

    /** 看门狗参数（包内可见，单测注入短参数验换源，不等真实窗口）。 */
    record WatchdogConfig(long headerMs, long noProgressMs, long windowMs,
                          long minBytesPerSecond) {
        static final WatchdogConfig DEFAULT =
                new WatchdogConfig(15_000L, 15_000L, 20_000L, 8L * 1024L);
    }

    private ModuleDownloader() {
    }

    /**
     * 下载一个模块 zip（或总包）到 target。target 已存在半截文件时断点续传。
     * @return null 表示成功，否则为中文原因（可直接展示，失败后可重试）。
     */
    public static String download(String originUrl, File target,
                                  ModuleProgress.Listener progress,
                                  ModuleProgress.CancellationToken cancel) {
        if (originUrl == null || originUrl.isEmpty()) return "下载地址为空";
        if (target == null) return "下载目标不可用";
        // 自动模式：先并行测速把候选镜像（含直连）按吞吐排名，再按排名逐个
        // 断点续传下载，失败自动切下一个镜像续传；手动模式按配置顺序。
        if (progress != null && GithubProxy.willRank(originUrl)) {
            progress.onStage(new ModuleProgress.Stage(
                    ModuleProgress.Stage.Kind.PROBING, null, 1, 1));
        }
        List<String> ranked = GithubProxy.rankedCandidates(originUrl,
                () -> cancel != null && cancel.isCancelled());
        if (cancel != null && cancel.isCancelled()) return "已取消下载";
        return downloadFromCandidates(ranked, target, progress, cancel, null,
                WatchdogConfig.DEFAULT);
    }

    /**
     * 代理优先、失败回退直连（包内可见，供 MockWebServer 单元测试）。
     * client 为 null 时走应用全局 OkHttp（代理规则/拦截器/DoH 全套）；
     * 单测注入直连 plain client，把下载逻辑与应用网络栈、系统代理选择器、
     * Android stub 环境隔开——纯 JVM 单测里全局栈的任一环（系统代理回退、
     * 拦截器、平台 TLS）挂掉都会让全部下载用例陪绑，且与被测逻辑无关。
     */
    static String downloadWithFallback(String firstUrl, String fallbackUrl, File target,
                                       ModuleProgress.Listener progress,
                                       ModuleProgress.CancellationToken cancel,
                                       OkHttpClient client) {
        return downloadWithFallback(firstUrl, fallbackUrl, target, progress, cancel,
                client, WatchdogConfig.DEFAULT);
    }

    static String downloadWithFallback(String firstUrl, String fallbackUrl, File target,
                                       ModuleProgress.Listener progress,
                                       ModuleProgress.CancellationToken cancel,
                                       OkHttpClient client, WatchdogConfig config) {
        List<String> candidates = new ArrayList<>();
        candidates.add(firstUrl);
        if (fallbackUrl != null && !fallbackUrl.equals(firstUrl)) candidates.add(fallbackUrl);
        return downloadFromCandidates(candidates, target, progress, cancel, client, config);
    }

    /**
     * 按候选地址顺序下载：每个地址先断点续传重试耗尽，再换下一个；HTTP 状态码错误不重试
     * 同一地址，直接换下一个。全部候选都失败返回最后一次错误。
     */
    private static String downloadFromCandidates(List<String> candidates, File target,
                                                 ModuleProgress.Listener progress,
                                                 ModuleProgress.CancellationToken cancel,
                                                 OkHttpClient client,
                                                 WatchdogConfig config) {
        String lastError = null;
        for (String url : candidates) {
            lastError = downloadWithRetries(url, target, progress, cancel, client, config);
            if (lastError == null) return null;
            if (cancel != null && cancel.isCancelled()) return "已取消下载";
        }
        return lastError;
    }

    /**
     * 同一 URL 上断点续传重试：IOException（超时、断流）后按 Range 从断点续，
     * 最多重试 MAX_RETRIES_PER_URL 次（退避 RETRY_BACKOFF_MS）；HTTP 状态码错误
     * 不重试（调用方换下一个候选源）。每次尝试前上报当前阶段。
     */
    private static String downloadWithRetries(String url, File target,
                                              ModuleProgress.Listener progress,
                                              ModuleProgress.CancellationToken cancel,
                                              OkHttpClient client,
                                              WatchdogConfig config) {
        String error = null;
        int maxAttempts = MAX_RETRIES_PER_URL + 1;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            if (cancel != null && cancel.isCancelled()) return "已取消下载";
            if (attempt > 1) {
                // 退避等待：可被取消打断（等待中取消不等满退避时间）。
                if (!sleepBackoff(RETRY_BACKOFF_MS[attempt - 2], cancel)) {
                    return "已取消下载";
                }
            }
            reportStage(progress, url, attempt, maxAttempts);
            error = downloadWithResume(url, target, progress, cancel, client, config);
            if (error == null) return null;
            if (cancel != null && cancel.isCancelled()) return "已取消下载";
            // HTTP 错误与看门狗卡住都不重试同一地址：前者重试无用，
            // 后者已证明该源当前不来字节，立刻换下一个候选续传。
            if (isHttpError(error) || isStallError(error)) return error;
        }
        return error;
    }

    /** 退避等待：返回 false 表示等待中被取消。 */
    private static boolean sleepBackoff(long millis, ModuleProgress.CancellationToken cancel) {
        long deadline = System.currentTimeMillis() + millis;
        while (true) {
            if (cancel != null && cancel.isCancelled()) return false;
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) return true;
            try {
                Thread.sleep(Math.min(remaining, 200L));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    private static boolean isHttpError(String error) {
        return error != null && error.startsWith(HTTP_ERROR_PREFIX);
    }

    private static boolean isStallError(String error) {
        return error != null && error.startsWith(STALL_ERROR_PREFIX);
    }

    /** 上报当前阶段：代理 host / 直连 + 本 URL 第几次尝试（供界面显示“代理 x · 重试 1/2”）。 */
    private static void reportStage(ModuleProgress.Listener progress, String url,
                                    int attempt, int maxAttempts) {
        if (progress == null) return;
        if (isProxiedUrl(url)) {
            progress.onStage(new ModuleProgress.Stage(
                    ModuleProgress.Stage.Kind.PROXY, hostOf(url), attempt, maxAttempts));
        } else {
            progress.onStage(new ModuleProgress.Stage(
                    ModuleProgress.Stage.Kind.DIRECT, null, attempt, maxAttempts));
        }
    }

    /** 与 GithubProxy.isProxied 同义：URL 里又嵌了一层 http(s):// 即走了代理。 */
    private static boolean isProxiedUrl(String url) {
        return url != null && url.matches("https?://[^/]+/https?://.*");
    }

    private static String hostOf(String url) {
        try {
            String host = new URI(url).getHost();
            return host != null ? host : url;
        } catch (Exception e) {
            return url;
        }
    }

    /** 单次下载：支持 Range 断点续传（包内可见，供 MockWebServer 单元测试）。 */
    static String downloadWithResume(String url, File target,
                                     ModuleProgress.Listener progress,
                                     ModuleProgress.CancellationToken cancel,
                                     OkHttpClient client) {
        return downloadWithResume(url, target, progress, cancel, client,
                WatchdogConfig.DEFAULT);
    }

    static String downloadWithResume(String url, File target,
                                     ModuleProgress.Listener progress,
                                     ModuleProgress.CancellationToken cancel,
                                     OkHttpClient client, WatchdogConfig config) {
        return downloadWithResume(url, target, progress, cancel, client, config, false);
    }

    private static OkHttpClient downloadClient() {
        // 复用全局 client 的拦截器/连接池/DoH，只收紧超时（看门狗主判定）。
        return OkHttp.client().newBuilder()
                .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .writeTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .build();
    }

    private static String downloadWithResume(String url, File target,
                                             ModuleProgress.Listener progress,
                                             ModuleProgress.CancellationToken cancel,
                                             OkHttpClient client,
                                             WatchdogConfig config,
                                             boolean retried416) {
        // 已取消就不要再发请求/建文件：此前只在读循环里查取消，取消后仍会
        // 真连一次服务端，服务端慢/无正文时取消语义还取决于响应形态。
        if (cancel != null && cancel.isCancelled()) return "已取消下载";
        // 旧半截文件若不是 zip 头（此前镜像 200 错误页被当成功写下的毒化
        // 残留），删掉重下，否则断点续传会把 zip 字节拼在错误页后面。
        if (target.exists() && target.length() > 0 && !hasZipHeader(target)) {
            if (!target.delete()) return "断点续传失败，无法清理旧文件";
        }
        long done = target.exists() ? target.length() : 0L;
        Map<String, String> headers = new HashMap<>();
        if (done > 0) headers.put("Range", "bytes=" + done + "-");
        Call call = OkHttp.newCall(
                client != null ? client : downloadClient(), url, headers);
        Watchdog watchdog = new Watchdog(call, cancel, config, done);
        watchdog.start();
        try (Response response = call.execute()) {
            if (response.code() == 416 && !retried416) {
                // 服务端认为已传范围无效（如文件已换新），删半截文件从头下（只重试一次）。
                if (!target.delete()) return "断点续传失败，无法清理旧文件";
                watchdog.stop();
                return downloadWithResume(url, target, progress, cancel, client, config, true);
            }
            if (!response.isSuccessful() || response.body() == null) {
                // 404 等源站问题不冷却镜像（死链接不能连累全部镜像）。
                GithubProxy.markCandidateFailed(url, response.code());
                return HTTP_ERROR_PREFIX + response.code();
            }
            boolean resume = response.code() == 206;
            // 服务端忽略 Range 返回 200 时从头写：已传字节数清零，否则进度会虚高。
            if (!resume) done = 0L;
            watchdog.beginStreaming(done);
            long total = response.body().contentLength();
            if (total > 0 && resume) total += done;
            try (InputStream in = response.body().byteStream();
                 OutputStream out = new FileOutputStream(target, resume)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int length;
                boolean headChecked = resume && done > 0;
                long lastPostBytes = done;
                long lastPostTime = System.currentTimeMillis();
                while ((length = in.read(buffer)) != -1) {
                    if (cancel != null && cancel.isCancelled()) return "已取消下载";
                    if (!headChecked) {
                        headChecked = true;
                        // 模块包必是 zip：镜像 200 错误页（HTML）在此拦截，
                        // 不写盘、不当成功，删残留并按 HTTP 类错误切下一镜像。
                        if (!GithubProxy.isPlausibleContent("module.zip", buffer, length,
                                response.header("Content-Type", ""))) {
                            out.close();
                            target.delete();
                            GithubProxy.markCandidateFailed(url);
                            return HTTP_ERROR_PREFIX + "内容校验失败（非 zip）";
                        }
                    }
                    out.write(buffer, 0, length);
                    done += length;
                    watchdog.progress(done);
                    if (progress != null) {
                        long now = System.currentTimeMillis();
                        if (done - lastPostBytes >= PROGRESS_STEP_BYTES
                                || now - lastPostTime >= PROGRESS_INTERVAL_MS) {
                            lastPostBytes = done;
                            lastPostTime = now;
                            progress.onProgress(done, total);
                        }
                    }
                }
            }
            if (progress != null) progress.onProgress(done, total);
            if (done <= 0 || !hasZipHeader(target)) {
                target.delete();
                GithubProxy.markCandidateFailed(url);
                return HTTP_ERROR_PREFIX + "内容校验失败（非 zip）";
            }
            return null;
        } catch (IOException e) {
            if (cancel != null && cancel.isCancelled()) return "已取消下载";
            String stall = watchdog.abortReason();
            if (stall != null) {
                // 该源卡住：冷却它，调用方换下一个候选续传；全部卡住时
                // 这条原因就是最终报错（带源），不再无声停在 0%。
                GithubProxy.markCandidateFailed(url);
                String source = isProxiedUrl(url) ? "代理 " + hostOf(url) : "直连";
                return STALL_ERROR_PREFIX + stall + "，源：" + source
                        + "），已自动换源仍未成功，可稍后重试（已下部分会续传）";
            }
            return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        } finally {
            watchdog.stop();
        }
    }

    /**
     * 单候选看门狗（照 VpMarketActivity.DownloadWatchdog）：响应头迟迟
     * 不来、无进展、或窗口平均速度过低时 cancel 当前 Call，让上层换
     * 下一个镜像/直连；用户取消同样立即断开，不等读超时。已下字节
     * 留在半截文件里，下一候选带 Range 续传。
     */
    private static final class Watchdog implements Runnable {
        private final Call call;
        private final ModuleProgress.CancellationToken cancel;
        private final WatchdogConfig config;
        private final long startedAt = System.currentTimeMillis();
        private volatile boolean stopped;
        private volatile boolean streaming;
        private volatile long done;
        private volatile long lastProgressAt = startedAt;
        private volatile String abortReason;
        private volatile long windowStartedAt = startedAt;
        private volatile long windowStartedBytes;
        private Thread thread;

        Watchdog(Call call, ModuleProgress.CancellationToken cancel,
                 WatchdogConfig config, long initialDone) {
            this.call = call;
            this.cancel = cancel;
            this.config = config;
            this.done = initialDone;
            this.windowStartedBytes = initialDone;
        }

        void start() {
            thread = new Thread(this, "module-download-watchdog");
            thread.setDaemon(true);
            thread.start();
        }

        void beginStreaming(long currentDone) {
            long now = System.currentTimeMillis();
            done = currentDone;
            lastProgressAt = now;
            windowStartedAt = now;
            windowStartedBytes = currentDone;
            streaming = true;
        }

        void progress(long currentDone) {
            done = currentDone;
            lastProgressAt = System.currentTimeMillis();
        }

        String abortReason() {
            return abortReason;
        }

        void stop() {
            stopped = true;
            if (thread != null) thread.interrupt();
        }

        @Override
        public void run() {
            while (!stopped) {
                try {
                    Thread.sleep(250L);
                } catch (InterruptedException e) {
                    return;
                }
                if (stopped) return;
                if (cancel != null && cancel.isCancelled()) {
                    call.cancel();
                    return;
                }
                long now = System.currentTimeMillis();
                String reason = null;
                if (!streaming) {
                    if (now - startedAt > config.headerMs()) {
                        reason = (config.headerMs() / 1000L) + " 秒无响应";
                    }
                } else if (now - lastProgressAt > config.noProgressMs()) {
                    reason = (config.noProgressMs() / 1000L) + " 秒无进展";
                } else if (now - windowStartedAt >= config.windowMs()) {
                    long elapsed = now - windowStartedAt;
                    long moved = done - windowStartedBytes;
                    if (moved * 1000L < config.minBytesPerSecond() * elapsed) {
                        reason = "速度过低（低于 "
                                + (config.minBytesPerSecond() / 1024L) + "KB/s）";
                    } else {
                        windowStartedAt = now;
                        windowStartedBytes = done;
                    }
                }
                if (reason != null) {
                    abortReason = reason;
                    call.cancel();
                    return;
                }
            }
        }
    }

    private static boolean hasZipHeader(File file) {
        byte[] head = new byte[4];
        int read = 0;
        try (InputStream in = new java.io.FileInputStream(file)) {
            while (read < head.length) {
                int step = in.read(head, read, head.length - read);
                if (step == -1) break;
                read += step;
            }
        } catch (IOException e) {
            return false;
        }
        return GithubProxy.isPlausibleContent("module.zip", head, read, "");
    }
}
