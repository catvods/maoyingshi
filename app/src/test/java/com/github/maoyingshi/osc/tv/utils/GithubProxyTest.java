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
    public void candidatesMergeBuiltInsAndDirectForLegacyConfig() {
        String url = "https://github.com/catvods/maoyingshi/releases/download/v1/module.zip";
        // 存量用户旧列表：全是已死镜像，新内置镜像不在其中。
        java.util.List<String> candidates = GithubProxy.candidates(url,
                "https://ghfast.top/\nhttps://99z.top/\nhttps://proxy.api.030101.xyz/", true);
        // 配置顺序在前（手动首选不变），新内置镜像强制并入，直连最后且只出现一次。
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
    public void candidatesUnwrapPreProxiedUrlAndRespectDisabled() {
        String url = "https://raw.githubusercontent.com/a/b/main/config.json";
        java.util.List<String> candidates = GithubProxy.candidates(
                "https://ghfast.top/" + url, "https://ghfast.top/", true);
        assertEquals("https://ghfast.top/" + url, candidates.get(0));
        org.junit.Assert.assertTrue(candidates.contains("https://gh-proxy.com/" + url));
        assertEquals(url, candidates.get(candidates.size() - 1));
        assertEquals(java.util.List.of(url),
                GithubProxy.candidates("https://ghfast.top/" + url, "https://ghfast.top/", false));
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
}
