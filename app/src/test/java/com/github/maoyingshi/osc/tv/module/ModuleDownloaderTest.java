package com.github.maoyingshi.osc.tv.module;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.net.Proxy;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import mockwebserver3.Dispatcher;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okio.Buffer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ModuleDownloaderTest {

    private MockWebServer server;
    private File tempRoot;
    private byte[] content;
    private OkHttpClient client;

    @Before
    public void setUp() throws Exception {
        tempRoot = Files.createTempDirectory("module-downloader-test-").toFile();
        content = new byte[200 * 1024];
        for (int i = 0; i < content.length; i++) content[i] = (byte) (i % 251);
        // 模块包是 zip：内容须以 PK 头开头（下载器做内容嗅探）。
        content[0] = 'P';
        content[1] = 'K';
        content[2] = 3;
        content[3] = 4;
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                // mockwebserver 5.4.0（mockwebserver3）的 RecordedRequest 没有 getPath()：
                // 按官方 5.x 文档用 getUrl().encodedPath()；本测试的 URL 无 query，与旧 getPath() 等价。
                HttpUrl requestUrl = request.getUrl();
                String path = requestUrl != null ? requestUrl.encodedPath() : "";
                if ("/not-found.zip".equals(path)) {
                    return new MockResponse.Builder().code(404).build();
                }
                if ("/error-page.zip".equals(path)) {
                    // 镜像 200 错误页：不能当成功内容写盘。
                    return new MockResponse.Builder().code(200)
                            .addHeader("Content-Type", "text/html")
                            .body("<!DOCTYPE html><html><body>mirror error</body></html>")
                            .build();
                }
                if ("/stall.zip".equals(path)) {
                    // 细流源：1KB/5s，此前要等 90 秒读超时×3 次重试才换源。
                    return new MockResponse.Builder().code(200)
                            .body(new Buffer().write(content))
                            .throttleBody(1024, 5, TimeUnit.SECONDS)
                            .build();
                }
                if ("/ignore-range.zip".equals(path)) {
                    // 服务端忽略 Range 返回 200 全量：下载器应从头写，不虚增进度。
                    return new MockResponse.Builder().code(200)
                            .body(new Buffer().write(content)).build();
                }
                // 5.4.0 的 RecordedRequest 没有 getHeader(String)：
                // 用 getHeaders().get(name)，语义相同（首个值，不存在则 null）。
                String range = request.getHeaders().get("Range");
                if (range != null && range.startsWith("bytes=")) {
                    long start = Long.parseLong(range.substring(6, range.length() - 1));
                    if (start >= content.length) {
                        return new MockResponse.Builder().code(416).build();
                    }
                    byte[] rest = Arrays.copyOfRange(content, (int) start, content.length);
                    return new MockResponse.Builder().code(206)
                            .addHeader("Content-Range",
                                    "bytes " + start + "-" + (content.length - 1)
                                            + "/" + content.length)
                            .body(new Buffer().write(rest)).build();
                }
                return new MockResponse.Builder().code(200)
                        .body(new Buffer().write(content)).build();
            }
        });
        server.start();
        // 直连 plain client：不走应用全局 OkHttp（代理规则/拦截器/DoH/系统
        // 代理回退）。纯 JVM 单测只验下载逻辑本身，全局网络栈在 CI 的
        // Android stub + 系统代理环境下任一环出问题都会让本类全挂，
        // 且与被测的断点续传/回退/内容校验逻辑无关。
        client = new OkHttpClient.Builder()
                .proxy(Proxy.NO_PROXY)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .build();
    }

    @After
    public void tearDown() throws Exception {
        // 先清连接池再关 server：池里留着到 MockWebServer 的空闲 keep-alive
        // 连接时，server.close() 要等它断开，CI 上会拖慢甚至挂在 tearDown。
        client.connectionPool().evictAll();
        client.dispatcher().executorService().shutdown();
        server.close();
        ModuleVerifierTest.deleteRecursive(tempRoot);
    }

    @Test
    public void downloadFullFile() throws Exception {
        File target = new File(tempRoot, "full.zip");
        String error = ModuleDownloader.downloadWithResume(server.url("/full.zip").toString(),
                target, null, null, client);
        assertNull(error);
        assertArrayEquals(content, Files.readAllBytes(target.toPath()));
    }

    @Test
    public void downloadResumesPartialFile() throws Exception {
        File target = new File(tempRoot, "resume.zip");
        Files.write(target.toPath(), Arrays.copyOfRange(content, 0, 80 * 1024));
        String error = ModuleDownloader.downloadWithResume(server.url("/full.zip").toString(),
                target, null, null, client);
        assertNull(error);
        assertArrayEquals(content, Files.readAllBytes(target.toPath()));
    }

    @Test
    public void downloadRestartsWhenServerIgnoresRange() throws Exception {
        File target = new File(tempRoot, "ignore.zip");
        Files.write(target.toPath(), Arrays.copyOfRange(content, 0, 80 * 1024));
        String error = ModuleDownloader.downloadWithResume(
                server.url("/ignore-range.zip").toString(), target, null, null, client);
        assertNull(error);
        assertArrayEquals(content, Files.readAllBytes(target.toPath()));
    }

    @Test
    public void downloadRestartsAfter416() throws Exception {
        File target = new File(tempRoot, "gone.zip");
        // 半截文件比服务端文件还长：服务端回 416，下载器删旧文件从头下。
        byte[] longer = new byte[content.length + 10];
        System.arraycopy(content, 0, longer, 0, content.length);
        Files.write(target.toPath(), longer);
        String error = ModuleDownloader.downloadWithResume(server.url("/full.zip").toString(),
                target, null, null, client);
        assertNull(error);
        assertArrayEquals(content, Files.readAllBytes(target.toPath()));
    }

    @Test
    public void downloadReportsHttpError() throws Exception {
        File target = new File(tempRoot, "missing.zip");
        String error = ModuleDownloader.downloadWithResume(
                server.url("/not-found.zip").toString(), target, null, null, client);
        assertTrue(error.contains("404"));
    }

    @Test
    public void downloadFallsBackToSecondUrl() throws Exception {
        File target = new File(tempRoot, "fallback.zip");
        String error = ModuleDownloader.downloadWithFallback(
                server.url("/not-found.zip").toString(),
                server.url("/full.zip").toString(), target, null, null, client);
        assertNull(error);
        assertArrayEquals(content, Files.readAllBytes(target.toPath()));
    }

    @Test
    public void downloadRespectsCancellation() throws Exception {
        File target = new File(tempRoot, "cancel.zip");
        ModuleProgress.CancellationToken token = new ModuleProgress.CancellationToken();
        token.cancel();
        String error = ModuleDownloader.downloadWithResume(server.url("/full.zip").toString(),
                target, null, token, client);
        assertEquals("已取消下载", error);
        assertEquals(0L, target.length());
    }

    @Test
    public void downloadRejectsHtmlErrorPageAndFallsBack() throws Exception {
        File target = new File(tempRoot, "error-page.zip");
        String error = ModuleDownloader.downloadWithResume(
                server.url("/error-page.zip").toString(), target, null, null, client);
        assertTrue(error != null && error.contains("内容校验失败"));
        assertTrue(!target.exists() || target.length() == 0);
        // 切下一个候选后能正常下完，错误页残留不毒化断点续传。
        error = ModuleDownloader.downloadWithFallback(
                server.url("/error-page.zip").toString(),
                server.url("/full.zip").toString(), target, null, null, client);
        assertNull(error);
        assertArrayEquals(content, Files.readAllBytes(target.toPath()));
    }

    @Test
    public void downloadDiscardsPoisonedPartialFile() throws Exception {
        File target = new File(tempRoot, "poisoned.zip");
        Files.write(target.toPath(),
                "<html>old error page</html>".getBytes(StandardCharsets.UTF_8));
        String error = ModuleDownloader.downloadWithResume(
                server.url("/full.zip").toString(), target, null, null, client);
        assertNull(error);
        assertArrayEquals(content, Files.readAllBytes(target.toPath()));
    }

    @Test
    public void stalledSourceSwitchesToNextCandidate() throws Exception {
        // 看门狗：细流源约 1 秒无进展即判定卡住并换下一个候选续传，
        // 不在同一地址重试、不停在 0%（2026-12-30「卡 0 速」）。
        File target = new File(tempRoot, "stall-switch.zip");
        ModuleDownloader.WatchdogConfig fast =
                new ModuleDownloader.WatchdogConfig(2_000L, 1_000L, 1_000L, 8L * 1024L);
        long started = System.currentTimeMillis();
        String error = ModuleDownloader.downloadWithFallback(
                server.url("/stall.zip").toString(),
                server.url("/full.zip").toString(), target, null, null, client, fast);
        assertNull(error);
        assertArrayEquals(content, Files.readAllBytes(target.toPath()));
        assertTrue("stall switch took too long",
                System.currentTimeMillis() - started < 10_000L);
    }

    @Test
    public void allSourcesStalledReportsReason() throws Exception {
        File target = new File(tempRoot, "stall-only.zip");
        ModuleDownloader.WatchdogConfig fast =
                new ModuleDownloader.WatchdogConfig(2_000L, 1_000L, 1_000L, 8L * 1024L);
        String error = ModuleDownloader.downloadWithResume(
                server.url("/stall.zip").toString(), target, null, null, client, fast);
        assertTrue(error != null && error.contains("下载卡住"));
        assertTrue(error.contains("直连"));
    }

    @Test
    public void cancelDuringStallReturnsPromptly() throws Exception {
        // 卡住时点取消：看门狗立即 cancel 当前 Call，不等读超时。
        File target = new File(tempRoot, "stall-cancel.zip");
        ModuleProgress.CancellationToken token = new ModuleProgress.CancellationToken();
        Thread canceller = new Thread(() -> {
            try {
                Thread.sleep(500L);
            } catch (InterruptedException ignored) {
            }
            token.cancel();
        });
        canceller.start();
        long started = System.currentTimeMillis();
        String error = ModuleDownloader.downloadWithResume(
                server.url("/stall.zip").toString(), target, null, token, client);
        assertEquals("已取消下载", error);
        assertTrue(System.currentTimeMillis() - started < 5_000L);
    }

    @Test
    public void downloadReportsProgress() throws Exception {
        File target = new File(tempRoot, "progress.zip");
        final long[] last = {0L, 0L};
        String error = ModuleDownloader.downloadWithResume(server.url("/full.zip").toString(),
                target, (done, total) -> {
                    last[0] = done;
                    last[1] = total;
                }, null, client);
        assertNull(error);
        assertEquals(content.length, last[0]);
        assertEquals(content.length, last[1]);
    }
}
