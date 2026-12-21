package com.github.maoyingshi.osc.tv.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class GithubProxyTest {

    @Test
    public void applyPrefixesGithubRawUrl() {
        String url = "https://raw.githubusercontent.com/FGBLH/GHK/refs/heads/main/a.json";

        assertEquals("https://ghfast.top/" + url, GithubProxy.apply(url, "https://ghfast.top/"));
    }

    @Test
    public void applyLeavesGithubDownloadsAloneWhenDisabled() {
        String releaseUrl = "https://github.com/xinyonghuu/moyingshi/releases/latest/download/mobile-arm64_v8a.apk";
        String rawUrl = "https://raw.githubusercontent.com/FGBLH/GHK/refs/heads/main/a.json";

        assertEquals(releaseUrl, GithubProxy.apply(releaseUrl, "https://ghfast.top/", false));
        assertEquals(rawUrl, GithubProxy.apply(rawUrl, "https://ghfast.top/", false));
    }

    @Test
    public void applyPrefixesGithubReleaseDownloadUrl() {
        String url = "https://github.com/xinyonghuu/moyingshi/releases/latest/download/mobile-arm64_v8a.apk";

        assertEquals("https://ghfast.top/" + url, GithubProxy.apply(url, "https://ghfast.top/"));
    }

    @Test
    public void applyPrefixesFixedUpdateChannelUrl() {
        String url = "https://github.com/xinyonghuu/moyingshi/releases/download/update-channel/mobile-arm64_v8a-beta.json";

        assertEquals("https://ghfast.top/" + url, GithubProxy.apply(url, "https://ghfast.top/"));
    }

    @Test
    public void applyLeavesGithubPageUrlAlone() {
        String url = "https://github.com/xinyonghuu/moyingshi";

        assertEquals(url, GithubProxy.apply(url, "https://ghfast.top/"));
    }

    @Test
    public void applyLeavesNonGithubUrlAlone() {
        String url = "https://example.com/a.json";

        assertEquals(url, GithubProxy.apply(url, "https://ghfast.top/"));
    }

    @Test
    public void applyDoesNotDoubleProxy() {
        String url = "https://ghfast.top/https://raw.githubusercontent.com/FGBLH/GHK/refs/heads/main/a.json";

        assertEquals(url, GithubProxy.apply(url, "https://ghfast.top/"));
    }

    @Test
    public void normalizeConfigKeepsFirstValidSources() {
        assertEquals("https://ghfast.top/\nhttps://99z.top/", GithubProxy.normalizeConfig("bad\nhttps://ghfast.top\nhttps://99z.top/"));
    }

    @Test
    public void addSourcesDeduplicatesExistingSources() {
        String configured = GithubProxy.addSources(
                "https://ghfast.top/\nhttps://example.com/\nhttps://ghfast.top",
                "https://example.com/\nhttps://99z.top"
        );

        assertEquals("https://ghfast.top/\nhttps://example.com/\nhttps://99z.top/",
                configured);
    }

    @Test
    public void probeUrlUsesNormalizedSourceAndFixedTarget() {
        assertEquals("https://ghfast.top/https://github.com/xinyonghuu/moyingshi/releases/download/update-channel/update.json",
                GithubProxy.probeUrl("https://ghfast.top"));
    }

    @Test
    public void configRewritesFullUrlAndStripScheme() {
        String url = "https://github.com/xinyonghuu/moyingshi/releases/download/v1/app.apk";

        assertEquals("https://ghfast.top/" + url,
                GithubProxy.config("https://ghfast.top", GithubProxy.MODE_FULL_URL, true).rewrite(url));
        assertEquals("https://github.chenc.dev/github.com/xinyonghuu/moyingshi/releases/download/v1/app.apk",
                GithubProxy.config("https://github.chenc.dev", GithubProxy.MODE_STRIP_SCHEME, true).rewrite(url));
    }

    @Test
    public void disabledConfigUsesDirectTarget() {
        String url = "https://github.com/xinyonghuu/moyingshi/releases/download/v1/app.apk";

        assertEquals(url, GithubProxy.config("https://ghfast.top", GithubProxy.MODE_FULL_URL, false).rewrite(url));
    }

    @Test
    public void defaultSourcesAreVerifiedMirrors() {
        String defaults = GithubProxy.defaultSources();
        // 2026-12-20 实测存活的镜像在清单内，已死的旧镜像不在。
        org.junit.Assert.assertTrue(defaults.contains("https://gh-proxy.com/"));
        org.junit.Assert.assertTrue(defaults.contains("https://gh.llkk.cc/"));
        org.junit.Assert.assertTrue(defaults.contains("https://gh-proxy.org/"));
        org.junit.Assert.assertTrue(defaults.contains("https://proxy.v2gh.com/"));
        org.junit.Assert.assertTrue(defaults.contains("https://gh.dpik.top/"));
        org.junit.Assert.assertFalse(defaults.contains("ghfast.top"));
        org.junit.Assert.assertFalse(defaults.contains("99z.top"));
    }

    @Test
    public void configRejectsUnsafeTarget() {
        assertThrows(IllegalArgumentException.class,
                () -> GithubProxy.config("https://ghfast.top", GithubProxy.MODE_FULL_URL, true)
                        .rewrite("http://github.com/xinyonghuu/moyingshi/releases/download/v1/app.apk"));
    }

    @Test
    public void candidatesRespectConfiguredListAndDirectLast() {
        String url = "https://github.com/catvods/maoyingshi/releases/download/v1/module.zip";
        // 存量用户经 Setting 一次性合并后，存储列表已含新内置镜像：候选按
        // 配置顺序展开、直连最后。候选展开本身不再强制并入内置镜像。
        String merged = GithubProxy.addSources(
                "https://ghfast.top/\nhttps://99z.top/",
                GithubProxy.defaultSources());
        java.util.List<String> candidates = GithubProxy.candidates(url, merged, true);
        assertEquals("https://ghfast.top/" + url, candidates.get(0));
        org.junit.Assert.assertTrue(candidates.contains("https://gh-proxy.com/" + url));
        org.junit.Assert.assertTrue(candidates.contains("https://gh.llkk.cc/" + url));
        org.junit.Assert.assertTrue(candidates.contains("https://gh-proxy.org/" + url));
        org.junit.Assert.assertTrue(candidates.contains("https://proxy.v2gh.com/" + url));
        org.junit.Assert.assertTrue(candidates.contains("https://gh.dpik.top/" + url));
        assertEquals(url, candidates.get(candidates.size() - 1));
        assertEquals(candidates.size(), new java.util.HashSet<>(candidates).size());
    }

    @Test
    public void candidatesDoNotResurrectDeletedBuiltIns() {
        String url = "https://github.com/catvods/maoyingshi/releases/download/v1/module.zip";
        // 用户删掉的内置镜像不在配置列表里，候选展开不得把它加回来。
        java.util.List<String> candidates = GithubProxy.candidates(url,
                "https://gh.llkk.cc/", true);
        org.junit.Assert.assertFalse(candidates.contains("https://gh-proxy.com/" + url));
        assertEquals(java.util.List.of("https://gh.llkk.cc/" + url, url), candidates);
        // 删光列表 = 只直连；合并时已删集合被排除。
        assertEquals(java.util.List.of(url), GithubProxy.candidates(url, "", true));
        assertEquals("", GithubProxy.normalizeConfig(""));
        String defaults = GithubProxy.withoutRemoved(GithubProxy.defaultSources(),
                "https://gh-proxy.com/\nhttps://gh.dpik.top/");
        org.junit.Assert.assertFalse(defaults.contains("gh-proxy.com"));
        org.junit.Assert.assertFalse(defaults.contains("gh.dpik.top"));
        org.junit.Assert.assertTrue(defaults.contains("gh.llkk.cc"));
    }

    @Test
    public void candidatesUnwrapPreProxiedUrlAndRespectDisabled() {
        String url = "https://raw.githubusercontent.com/a/b/main/config.json";
        java.util.List<String> candidates = GithubProxy.candidates(
                "https://ghfast.top/" + url, "https://ghfast.top/", true);
        assertEquals(java.util.List.of("https://ghfast.top/" + url, url), candidates);
        assertEquals(java.util.List.of(url),
                GithubProxy.candidates("https://ghfast.top/" + url, "https://ghfast.top/", false));
    }

    @Test
    public void sensitiveUrlsNeverGoThroughMirrors() {
        String base = "https://raw.githubusercontent.com/a/b/main/config.json";
        for (String url : new String[]{
                base + "?token=abc", base + "?key=abc", base + "?auth=abc",
                base + "?cookie=abc", base + "?access_token=abc",
                base + "?x=1&api_key=abc", base + "#signature=abc",
                "https://user:pass@raw.githubusercontent.com/a/b/main/config.json",
                base + "@Cookie=session=abc"}) {
            org.junit.Assert.assertTrue(url, GithubProxy.hasSensitiveParams(url));
            assertEquals(url, GithubProxy.apply(url, "https://gh-proxy.com/"));
            assertEquals(java.util.List.of(url),
                    GithubProxy.candidates(url, GithubProxy.defaultSources(), true));
        }
        // 普通参数不受影响。
        String plain = base + "?v=2&type=json";
        org.junit.Assert.assertFalse(GithubProxy.hasSensitiveParams(plain));
        org.junit.Assert.assertTrue(GithubProxy.candidates(plain,
                GithubProxy.defaultSources(), true).size() > 1);
    }

    @Test
    public void stripSchemeModeAppliesToApplyAndCandidates() {
        String url = "https://raw.githubusercontent.com/a/b/main/config.json";
        assertEquals("https://github.chenc.dev/raw.githubusercontent.com/a/b/main/config.json",
                GithubProxy.apply(url, "https://github.chenc.dev/", true,
                        GithubProxy.MODE_STRIP_SCHEME));
        java.util.List<String> candidates = GithubProxy.candidates(url,
                "https://github.chenc.dev/", true, GithubProxy.MODE_STRIP_SCHEME);
        assertEquals("https://github.chenc.dev/raw.githubusercontent.com/a/b/main/config.json",
                candidates.get(0));
        assertEquals(url, candidates.get(candidates.size() - 1));
        // strip 形态不被二次代理，unwrap 能还原。
        assertEquals(candidates.get(0), GithubProxy.apply(candidates.get(0),
                "https://gh-proxy.com/", true, GithubProxy.MODE_STRIP_SCHEME));
        assertEquals("https://github.chenc.dev/github.com/xinyonghuu/moyingshi/releases/download/update-channel/update.json",
                GithubProxy.probeUrl("https://github.chenc.dev", GithubProxy.MODE_STRIP_SCHEME));
    }

    @Test
    public void plausibleContentRejectsHtmlErrorPages() {
        byte[] html = "<!DOCTYPE html><html><body>error</body></html>"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] zip = {'P', 'K', 3, 4, 0, 0};
        byte[] json = "{\"sites\":[]}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        org.junit.Assert.assertFalse(GithubProxy.isPlausibleContent(
                "https://github.com/a/b/releases/download/v1/module.zip", html, html.length, "text/html"));
        org.junit.Assert.assertTrue(GithubProxy.isPlausibleContent(
                "https://github.com/a/b/releases/download/v1/module.zip", zip, zip.length, ""));
        org.junit.Assert.assertFalse(GithubProxy.isPlausibleContent(
                "https://raw.githubusercontent.com/a/b/main/config.json", html, html.length, "text/html"));
        org.junit.Assert.assertTrue(GithubProxy.isPlausibleContent(
                "https://raw.githubusercontent.com/a/b/main/config.json", json, json.length, "text/plain"));
        org.junit.Assert.assertTrue(GithubProxy.looksLikeHtmlError("  <html>oops</html>"));
        org.junit.Assert.assertFalse(GithubProxy.looksLikeHtmlError("#EXTM3U\n#EXTINF:-1,x"));
    }

    @Test
    public void unwrapHandlesStripSchemeAndLeavesOthersAlone() {
        assertEquals("https://raw.githubusercontent.com/a/b/main/config.json",
                GithubProxy.unwrap("https://gh-proxy.com/raw.githubusercontent.com/a/b/main/config.json"));
        assertEquals("https://codeload.github.com/a/b/zip/refs/heads/main",
                GithubProxy.unwrap("https://gh-proxy.com/https://codeload.github.com/a/b/zip/refs/heads/main"));
        assertEquals("https://example.com/a.json", GithubProxy.unwrap("https://example.com/a.json"));
        assertEquals("https://github.com/a/b", GithubProxy.unwrap("https://github.com/a/b"));
    }

    @Test
    public void applyPrefixesCodeloadAndArchiveUrls() {
        assertEquals("https://gh-proxy.com/https://codeload.github.com/a/b/zip/refs/heads/main",
                GithubProxy.apply("https://codeload.github.com/a/b/zip/refs/heads/main", "https://gh-proxy.com/"));
        assertEquals("https://gh-proxy.com/https://github.com/a/b/archive/refs/heads/main.zip",
                GithubProxy.apply("https://github.com/a/b/archive/refs/heads/main.zip", "https://gh-proxy.com/"));
    }

    @Test
    public void stripSchemeDoesNotBreakBuiltInMirrors() {
        String url = "https://raw.githubusercontent.com/a/b/main/config.json";
        // 内置镜像是 full_url 服务：全局 strip 模式也不能拼坏它们。
        assertEquals("https://gh-proxy.com/" + url,
                GithubProxy.apply(url, "https://gh-proxy.com/", true,
                        GithubProxy.MODE_STRIP_SCHEME));
        assertEquals("https://gh-proxy.com/" + url,
                GithubProxy.config("https://gh-proxy.com", GithubProxy.MODE_STRIP_SCHEME, true)
                        .rewrite(url));
        // 自定义源仍按 strip 拼。
        assertEquals("https://github.chenc.dev/raw.githubusercontent.com/a/b/main/config.json",
                GithubProxy.apply(url, "https://github.chenc.dev/", true,
                        GithubProxy.MODE_STRIP_SCHEME));
    }

    @Test
    public void sensitiveHeadersDetected() {
        org.junit.Assert.assertTrue(GithubProxy.hasSensitiveHeaders(
                java.util.Map.of("Cookie", "session=abc")));
        org.junit.Assert.assertTrue(GithubProxy.hasSensitiveHeaders(
                java.util.Map.of("authorization", "Bearer abc")));
        org.junit.Assert.assertTrue(GithubProxy.hasSensitiveHeaders(
                java.util.Map.of("X-Api-Key", "abc")));
        org.junit.Assert.assertFalse(GithubProxy.hasSensitiveHeaders(
                java.util.Map.of("User-Agent", "okhttp", "Referer", "https://example.com/")));
        org.junit.Assert.assertFalse(GithubProxy.hasSensitiveHeaders(java.util.Map.of()));
        org.junit.Assert.assertFalse(GithubProxy.hasSensitiveHeaders(null));
    }

    @Test
    public void plausibleContentAcceptsDexAndTransparentGzipAndEpg() {
        java.nio.charset.Charset utf8 = java.nio.charset.StandardCharsets.UTF_8;
        byte[] dex = "dex\n035\0".getBytes(utf8);
        // spider jar 是裸 dex，不能只认 PK。
        org.junit.Assert.assertTrue(GithubProxy.isPlausibleContent(
                "https://raw.githubusercontent.com/a/b/main/spider.jar", dex, dex.length, ""));
        org.junit.Assert.assertTrue(GithubProxy.isPlausibleContent(
                "https://raw.githubusercontent.com/a/b/main/classes.dex", dex, dex.length, ""));
        // xml.gz 透明解压后是 XML 文本；镜像误标 text/html 也不误杀 EPG。
        byte[] epg = "<?xml version=\"1.0\"?><tv><channel id=\"c\"/></tv>".getBytes(utf8);
        org.junit.Assert.assertTrue(GithubProxy.isPlausibleContent(
                "https://raw.githubusercontent.com/a/b/main/epg.xml.gz", epg, epg.length,
                "text/html"));
        org.junit.Assert.assertTrue(GithubProxy.isPlausibleContent(
                "https://raw.githubusercontent.com/a/b/main/epg.xml", epg, epg.length,
                "text/html"));
        byte[] tv = "<tv generator-info-name=\"x\"></tv>".getBytes(utf8);
        org.junit.Assert.assertTrue(GithubProxy.isPlausibleContent(
                "https://example.com/epg.xml", tv, tv.length, "text/html"));
        byte[] gzip = {0x1f, (byte) 0x8b, 8, 0};
        org.junit.Assert.assertTrue(GithubProxy.isPlausibleContent(
                "https://example.com/epg.xml.gz", gzip, gzip.length, ""));
    }

    @Test
    public void plausibleContentRejectsNonDoctypeErrorPages() {
        java.nio.charset.Charset utf8 = java.nio.charset.StandardCharsets.UTF_8;
        String[] errors = {
                "<div class=\"error\">502 Bad Gateway</div>",
                "<h1>404 Not Found</h1>",
                "<center><h1>503</h1></center>",
                "<pre>Cannot GET /a/b/config.json</pre>",
                "<script>location.href='/login'</script>",
                "<meta http-equiv=\"refresh\" content=\"0;url=/\">",
                "<!-- mirror --><div>error</div>",
                "<?xml version=\"1.0\"?><html><body>error</body></html>",
                "<Error><Code>NoSuchKey</Code></Error>",
                "404: Not Found",
        };
        for (String error : errors) {
            byte[] bytes = error.getBytes(utf8);
            org.junit.Assert.assertTrue(error, GithubProxy.looksLikeHtmlError(error));
            org.junit.Assert.assertFalse(error, GithubProxy.isPlausibleContent(
                    "https://raw.githubusercontent.com/a/b/main/config.json",
                    bytes, bytes.length, "text/html"));
        }
        // 合法直播/配置文本不误杀。
        org.junit.Assert.assertFalse(GithubProxy.looksLikeHtmlError(
                "#EXTM3U\n#EXTINF:-1,CCTV-1\nhttp://example.com/live.m3u8"));
        org.junit.Assert.assertFalse(GithubProxy.looksLikeHtmlError(
                "央视,#genre#\nCCTV-1,http://example.com/live.m3u8"));
    }

    @Test
    public void sensitiveGistSignedAndPathUrlsNeverGoThroughMirrors() {
        // secret gist 与公开 gist 形态分不出来，id 即凭据，一律只直连。
        for (String url : new String[]{
                "https://gist.githubusercontent.com/user/0123456789abcdef/raw/spider.py",
                "https://gist.github.com/user/0123456789abcdef/raw/spider.py",
                "https://raw.githubusercontent.com/a/b/main/spider.py?X-Amz-Signature=abc&X-Amz-Credential=xyz",
                "https://objects.githubusercontent.com/github-production-release-asset/1/2?X-Amz-Signature=abc",
                "https://example.com/token/abc123/spider.py",
                "https://raw.githubusercontent.com/a/b/main/config.json?v=ghp_0123456789abcdefghij"}) {
            org.junit.Assert.assertTrue(url, GithubProxy.hasSensitiveParams(url));
            assertEquals(url, GithubProxy.apply(url, "https://gh-proxy.com/"));
            assertEquals(java.util.List.of(url),
                    GithubProxy.candidates(url, GithubProxy.defaultSources(), true));
        }
    }

    @Test
    public void applyPrefixesMoreGithubDownloadShapes() {
        for (String url : new String[]{
                "https://github.com/a/b/raw/main/spider.py",
                "https://raw.github.com/a/b/main/spider.py",
                "https://media.githubusercontent.com/media/a/b/main/big.zip",
                "https://api.github.com/repos/a/b/contents/spider.py"}) {
            assertEquals(url, "https://gh-proxy.com/" + url,
                    GithubProxy.apply(url, "https://gh-proxy.com/"));
        }
        // 仓库主页/blob 页不是下载地址，不拼镜像。
        String blob = "https://github.com/a/b/blob/main/spider.py";
        assertEquals(blob, GithubProxy.apply(blob, "https://gh-proxy.com/"));
    }

    @Test
    public void pythonScriptValidationRejectsBadContent() {
        org.junit.Assert.assertTrue(GithubProxy.isPlausiblePythonScript(
                "from base.spider import Spider as Base\nclass Spider(Base):\n    pass\n", true));
        org.junit.Assert.assertTrue(GithubProxy.isPlausiblePythonScript(
                "import json\nVALUE = 1\n", false));
        // JSON 错误体、HTML 错误页、没有 Spider 类的像脚本坏内容都拒绝，
        // fetchText 据此换下一个候选（含直连），不覆盖好缓存。
        org.junit.Assert.assertFalse(GithubProxy.isPlausiblePythonScript(
                "{\"message\": \"404: Not Found\"}", true));
        org.junit.Assert.assertFalse(GithubProxy.isPlausiblePythonScript(
                "<html><body>502</body></html>", true));
        org.junit.Assert.assertFalse(GithubProxy.isPlausiblePythonScript(
                "import json\nprint('not a spider')\n", true));
        org.junit.Assert.assertFalse(GithubProxy.isPlausiblePythonScript("", true));
        byte[] jsonError = "{\"message\":\"Not Found\"}"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        org.junit.Assert.assertFalse(GithubProxy.isPlausibleContent(
                "https://raw.githubusercontent.com/a/b/main/spider.py",
                jsonError, jsonError.length, "application/json"));
    }

    @Test
    public void httpCodeFromMessageParsesStatus() {
        assertEquals(404, GithubProxy.httpCodeFromMessage("HTTP 404"));
        assertEquals(502, GithubProxy.httpCodeFromMessage("Failed with status code: 502"));
        assertEquals(0, GithubProxy.httpCodeFromMessage("timeout"));
        assertEquals(0, GithubProxy.httpCodeFromMessage(null));
    }
}
