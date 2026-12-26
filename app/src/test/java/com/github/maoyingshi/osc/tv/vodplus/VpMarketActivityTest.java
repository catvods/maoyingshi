package com.github.maoyingshi.osc.tv.vodplus;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public final class VpMarketActivityTest {

    @Test
    public void compareVersionOrdersDottedVersions() {
        assertTrue(VpMarketActivity.compareVersion("1.2.2", "1.2.1") > 0);
        assertTrue(VpMarketActivity.compareVersion("1.10.0", "1.9.9") > 0);
        assertTrue(VpMarketActivity.compareVersion("2.0", "2.0.0") == 0);
        assertTrue(VpMarketActivity.compareVersion("0.7.3", "1.0") < 0);
        assertTrue(VpMarketActivity.compareVersion("", "1.0") < 0);
        assertTrue(VpMarketActivity.compareVersion("1.8", null) > 0);
    }

    @Test
    public void compareVersionHandlesVPrefixAndPrerelease() {
        assertTrue(VpMarketActivity.compareVersion("v1.2.0", "1.2.0") == 0);
        assertTrue(VpMarketActivity.compareVersion("1.0.0-beta", "1.0.0") < 0);
        assertTrue(VpMarketActivity.compareVersion("1.0.0-alpha", "1.0.0-beta") < 0);
        assertTrue(VpMarketActivity.compareVersion("1.0.0-rc.2", "1.0.0-beta.10") > 0);
        assertTrue(VpMarketActivity.compareVersion("1.0.0+build5", "1.0.0") == 0);
    }

    @Test
    public void formatSizeUsesHumanUnits() {
        assertEquals("385 B", VpMarketActivity.formatSize(385));
        assertEquals("130.6 KB", VpMarketActivity.formatSize(133734));
        assertEquals("21.3 MB", VpMarketActivity.formatSize(22352394));
        assertEquals("1.50 GB", VpMarketActivity.formatSize(1610612736L));
    }

    @Test
    public void digestHexMatchesKnownVectors() throws Exception {
        File file = File.createTempFile("market-digest", ".bin");
        try {
            Files.write(file.toPath(), "abc".getBytes(StandardCharsets.UTF_8));
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                    VpMarketActivity.digestHex(file, "SHA-256"));
            assertEquals("900150983cd24fb0d6963f7d28e17f72",
                    VpMarketActivity.digestHex(file, "MD5"));
        } finally {
            file.delete();
        }
    }

    @Test
    public void validIdRejectsTraversal() {
        assertTrue(VpMarketActivity.isValidId("nodejs-arm32"));
        assertTrue(VpMarketActivity.isValidId("OpenList"));
        assertFalse(VpMarketActivity.isValidId(".."));
        assertFalse(VpMarketActivity.isValidId("../lab"));
        assertFalse(VpMarketActivity.isValidId("a/b"));
        assertFalse(VpMarketActivity.isValidId(".hidden"));
        assertFalse(VpMarketActivity.isValidId("a..b"));
        assertFalse(VpMarketActivity.isValidId(""));
    }

    @Test
    public void abiMatchesStrictPrimaryOnly() {
        VpMarketActivity.Entry arm64 = new VpMarketActivity.Entry();
        arm64.id = "nodejs";
        arm64.name = "Node.js 运行时";
        arm64.abis.add("arm64-v8a");
        assertTrue(VpMarketActivity.abiMatches(arm64, "arm64-v8a"));
        assertFalse(VpMarketActivity.abiMatches(arm64, "armeabi-v7a"));
        VpMarketActivity.Entry arm32 = new VpMarketActivity.Entry();
        arm32.id = "nodejs-arm32";
        arm32.name = "Node.js 运行时（32 位设备）";
        // 清单没写 abis 时按 id/名称标记兜底，arm64 机不再显示 32 位变体。
        assertFalse(VpMarketActivity.abiMatches(arm32, "arm64-v8a"));
        assertTrue(VpMarketActivity.abiMatches(arm32, "armeabi-v7a"));
        VpMarketActivity.Entry universal = new VpMarketActivity.Entry();
        universal.id = "uni";
        universal.name = "通用包";
        universal.url = " https://x/u.apk?token=1#frag ";
        assertTrue(universal.isApk());
        assertTrue(VpMarketActivity.abiMatches(universal, "arm64-v8a"));
    }

    @Test
    public void requireHashesRejectsMissingOrMalformed() throws Exception {
        VpMarketActivity.Entry e = new VpMarketActivity.Entry();
        try {
            VpMarketActivity.requireHashes(e);
            fail("missing hash must be rejected");
        } catch (java.io.IOException expected) {
        }
        e.sha256 = "xyz";
        try {
            VpMarketActivity.requireHashes(e);
            fail("malformed hash must be rejected");
        } catch (java.io.IOException expected) {
        }
        e.sha256 = "5aab8865306e27b3503c6495ed04325857f043ced7eb91161b002bfc4602a729";
        VpMarketActivity.requireHashes(e);
    }

    @Test
    public void deleteTreeUnderRefusesOutsideRoot() throws Exception {
        File root = Files.createTempDirectory("market-root").toFile();
        File inside = new File(root, "pkg");
        assertTrue(inside.mkdirs());
        assertTrue(new File(inside, "a.txt").createNewFile());
        File outside = Files.createTempDirectory("market-outside").toFile();
        assertFalse(VpMarketActivity.deleteTreeUnder(root, outside));
        assertTrue(outside.exists());
        assertFalse(VpMarketActivity.deleteTreeUnder(root, root));
        assertTrue(VpMarketActivity.deleteTreeUnder(root, inside));
        assertFalse(inside.exists());
        root.delete();
        outside.delete();
    }

    @Test
    public void parseContentRangeForResume() {
        assertArrayEquals(new long[]{1024L, 2047L, 4096L},
                VpMarketActivity.parseContentRange("bytes 1024-2047/4096"));
        assertArrayEquals(new long[]{-1L, -1L, 4096L},
                VpMarketActivity.parseContentRange("bytes */4096"));
        assertArrayEquals(new long[]{1024L, 2047L, -1L},
                VpMarketActivity.parseContentRange("bytes 1024-2047/*"));
        assertArrayEquals(new long[]{-1L, -1L, -1L},
                VpMarketActivity.parseContentRange(null));
        assertArrayEquals(new long[]{-1L, -1L, -1L},
                VpMarketActivity.parseContentRange("bytes abc-def/ghi"));
    }

    @Test
    public void downloadProgressTextShowsBytesAndSource() {
        assertEquals("正在下载 聚多星 … 10% · 480.0 KB / 4.7 MB · 源 2/6",
                VpMarketActivity.downloadProgressText(
                        "聚多星", 491520L, 4915200L, 2, 6, ""));
        assertEquals("源1失败（下载无进展），已切换 · 正在下载 聚多星 … 480.0 KB · 源 2/6",
                VpMarketActivity.downloadProgressText("聚多星", 491520L, -1L, 2, 6,
                        "源1失败（下载无进展），已切换"));
    }

    @Test
    public void isolatedLabNameSeparatesSameNameEntries() {
        String a = VpMarketActivity.isolatedLabName("filebrowser", "filebrowser-a");
        String b = VpMarketActivity.isolatedLabName("filebrowser", "filebrowser-b");
        assertFalse(a.equals(b));
        assertFalse(a.equals("filebrowser"));
        // Deterministic: updating the same entry lands in the same dir.
        assertEquals(a, VpMarketActivity.isolatedLabName("filebrowser", "filebrowser-a"));
        assertTrue(VpMarketActivity.isValidId(a));
        assertTrue(VpMarketActivity.isValidId(b));
        // Long desired + long id still fit the 64-char id whitelist.
        String longName = VpMarketActivity.isolatedLabName(
                "a".repeat(64), "entry-" + "b".repeat(58));
        assertTrue(longName.length() <= 64);
        assertTrue(VpMarketActivity.isValidId(longName));
    }

    @Test
    public void recoverBackupsRestoresSoleCopyAndDropsSuperseded() throws Exception {
        File root = Files.createTempDirectory("market-recover").toFile();
        try {
            // Killed mid-update: dest missing, backup is the only old copy.
            File backup = new File(root, ".backup-filebrowser");
            assertTrue(backup.mkdirs());
            assertTrue(new File(backup, "bin").mkdirs());
            assertTrue(new File(backup, ".market.json").createNewFile());
            // Update finished: dest present, backup is a superseded copy.
            File dest2 = new File(root, "openlist");
            assertTrue(dest2.mkdirs());
            File backup2 = new File(root, ".backup-openlist");
            assertTrue(backup2.mkdirs());
            assertTrue(new File(backup2, "old.txt").createNewFile());
            // Illegal backup name is left alone.
            File stray = new File(root, ".backup-..");
            assertTrue(stray.mkdirs());

            assertEquals(1, MarketSwapRecovery.recoverBackups(root));

            File restored = new File(root, "filebrowser");
            assertTrue(new File(restored, ".market.json").isFile());
            assertFalse(backup.exists());
            assertTrue(dest2.isDirectory());
            assertFalse(backup2.exists());
            assertTrue(stray.isDirectory());
        } finally {
            VpMarketActivity.deleteTreeUnder(root.getParentFile(), root);
        }
    }

    @Test
    public void sourceScopedIdIsolatesCrossSourceSameId() {
        String custom = "https://example.com/market.json";
        String other = "https://other.example/market.json";
        // Default source keeps the legacy bare id (no directory move).
        assertEquals("filebrowser",
                VpMarketActivity.sourceScopedId("filebrowser", VpMarketActivity.MARKET_URL));
        assertEquals("filebrowser", VpMarketActivity.sourceScopedId("filebrowser", ""));
        String a = VpMarketActivity.sourceScopedId("filebrowser", custom);
        String b = VpMarketActivity.sourceScopedId("filebrowser", other);
        assertFalse(a.equals("filebrowser"));
        assertFalse(a.equals(b));
        assertEquals(a, VpMarketActivity.sourceScopedId("filebrowser", custom));
        assertTrue(VpMarketActivity.isValidId(a));
        String longId = VpMarketActivity.sourceScopedId("a".repeat(64), custom);
        assertTrue(longId.length() <= 64);
        assertTrue(VpMarketActivity.isValidId(longId));
    }

    @Test
    public void sourceTrustLineNamesActualSource() {
        assertTrue(VpMarketActivity.sourceTrustLine("")
                .contains("MuseTV 模块市场（kuby007/musetv-modules）"));
        String custom = VpMarketActivity.sourceTrustLine("https://example.com/market.json");
        assertTrue(custom.contains("自定义市场源 example.com"));
        assertTrue(custom.contains("https://example.com/market.json"));
        assertTrue(custom.contains("非默认 MuseTV 源"));
    }

    @Test
    public void shortDownloadReasonStripsUrls() {
        assertEquals("Failed to connect to [地址]",
                VpMarketActivity.shortDownloadReason(
                        "Failed to connect to https://mirror.example/x.apk?token=1"));
        assertEquals("网络错误", VpMarketActivity.shortDownloadReason(null));
        assertEquals("HTTP 404", VpMarketActivity.shortDownloadReason(" HTTP 404 "));
    }
}
