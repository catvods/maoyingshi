package com.github.maoyingshi.osc.tv.vodplus;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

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
    public void formatSizeUsesHumanUnits() {
        assertEquals("385 B", VpMarketActivity.formatSize(385));
        assertEquals("130.6 KB", VpMarketActivity.formatSize(133734));
        assertEquals("21.3 MB", VpMarketActivity.formatSize(22352394));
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
}
