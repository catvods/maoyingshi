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
 * 按 Range 断点续传重试（指数退避），代理源按配置列表轮询、轮完再回退直连；读超时从 5 分钟
 * 缩到 90 秒——连接“没断、只是不来字节”时更快认失败、更快重试/换源；进度 256KB 或 500ms
 * 推一次，并上报当前阶段（代理 host / 直连、第几次重试），界面不再长时间 0% 无反馈。
 */
public final class ModuleDownloader {

    /** 传输超时：90 秒无字节即算 stall、走重试/换源（原 5 分钟，弱网下用户要干等数分钟）。 */
    private static final long TIMEOUT_MS = 90 * 1000L;
    private static final int BUFFER_SIZE = 64 * 1024;
    /** 进度回调节流：收到 256KB 或距上次推送 500ms 即推一次，结束时再推一次（原每 1MB）。 */
    private static final long PROGRESS_STEP_BYTES = 256 * 1024L;
    private static final long PROGRESS_INTERVAL_MS = 500L;
    /** 同一 URL 失败后的断点续传重试次数（不含首次尝试）：2 次，退避 5s、15s。 */
    private static final int MAX_RETRIES_PER_URL = 2;
    private static final long[] RETRY_BACKOFF_MS = {5 * 1000L, 15 * 1000L};
    /** HTTP 状态码类错误的返回前缀：这类错误不重试同一 URL，直接换下一个候选源。 */
    private static final String HTTP_ERROR_PREFIX = "下载失败 HTTP ";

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
        return downloadFromCandidates(ranked, target, progress, cancel, null);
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
        List<String> candidates = new ArrayList<>();
        candidates.add(firstUrl);
        if (fallbackUrl != null && !fallbackUrl.equals(firstUrl)) candidates.add(fallbackUrl);
        return downloadFromCandidates(candidates, target, progress, cancel, client);
    }

    /**
     * 按候选地址顺序下载：每个地址先断点续传重试耗尽，再换下一个；HTTP 状态码错误不重试
     * 同一地址，直接换下一个。全部候选都失败返回最后一次错误。
     */
    private static String downloadFromCandidates(List<String> candidates, File target,
                                                 ModuleProgress.Listener progress,
                                                 ModuleProgress.CancellationToken cancel,
                                                 OkHttpClient client) {
        String lastError = null;
        for (String url : candidates) {
            lastError = downloadWithRetries(url, target, progress, cancel, client);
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
                                              OkHttpClient client) {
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
            error = downloadWithResume(url, target, progress, cancel, client);
            if (error == null) return null;
            if (cancel != null && cancel.isCancelled()) return "已取消下载";
            if (isHttpError(error)) return error;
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
        return downloadWithResume(url, target, progress, cancel, client, false);
    }

    private static String downloadWithResume(String url, File target,
                                             ModuleProgress.Listener progress,
                                             ModuleProgress.CancellationToken cancel,
                                             OkHttpClient client,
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
        try (Response response = OkHttp.newCall(
                client != null ? client : OkHttp.client(TIMEOUT_MS), url, headers).execute()) {
            if (response.code() == 416 && !retried416) {
                // 服务端认为已传范围无效（如文件已换新），删半截文件从头下（只重试一次）。
                if (!target.delete()) return "断点续传失败，无法清理旧文件";
                return downloadWithResume(url, target, progress, cancel, client, true);
            }
            if (!response.isSuccessful() || response.body() == null) {
                // 404 等源站问题不冷却镜像（死链接不能连累全部镜像）。
                GithubProxy.markCandidateFailed(url, response.code());
                return HTTP_ERROR_PREFIX + response.code();
            }
            boolean resume = response.code() == 206;
            // 服务端忽略 Range 返回 200 时从头写：已传字节数清零，否则进度会虚高。
            if (!resume) done = 0L;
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
            return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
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
