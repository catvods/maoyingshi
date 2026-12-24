package com.github.maoyingshi.osc.tv.vodplus;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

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
    public void parseMarketFiltersAbiStrictlyAndDedups() throws Exception {
        String body = "{\"plugins\":["
                + "{\"id\":\"nodejs\",\"url\":\"https://x/nodejs.zip\",\"abis\":[\"arm64-v8a\"]},"
                + "{\"id\":\"nodejs-arm32\",\"url\":\"https://x/n32.zip\",\"abis\":[\"armeabi-v7a\"]},"
                + "{\"id\":\"nodejs\",\"url\":\"https://x/dup.zip\"},"
                + "{\"id\":\"../evil\",\"url\":\"https://x/evil.zip\"},"
                + "{\"id\":\"uni\",\"url\":\"https://x/u.apk?token=1#frag\","
                + "\"platforms\":[\"universal\"]},"
                + "{\"id\":\"tvapp\",\"url\":\"https://x/t.apk\","
                + "\"platforms\":[\"android-tv\"]}"
                + "]}";
        java.util.List<VpMarketActivity.Entry> arm64 =
                VpMarketActivity.parseMarket(body, "arm64-v8a");
        assertEquals(3, arm64.size());
        assertEquals("nodejs", arm64.get(0).id);
        assertTrue(arm64.get(1).isApk());
        java.util.List<VpMarketActivity.Entry> arm32 =
                VpMarketActivity.parseMarket(body, "armeabi-v7a");
        assertEquals(3, arm32.size());
        assertEquals("nodejs-arm32", arm32.get(0).id);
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
}
