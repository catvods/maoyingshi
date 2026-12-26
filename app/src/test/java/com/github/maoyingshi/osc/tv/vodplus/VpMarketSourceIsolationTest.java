package com.github.maoyingshi.osc.tv.vodplus;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 市场换源隔离：标记归属与清单上限（需真 org.json，故 Robolectric）。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public final class VpMarketSourceIsolationTest {

    @Test
    public void markerBelongsToRequiresIdAndSource() throws Exception {
        VpMarketActivity.Entry custom = new VpMarketActivity.Entry();
        custom.id = "filebrowser";
        custom.sourceUrl = "https://example.com/market.json";
        org.json.JSONObject legacy = new org.json.JSONObject().put("id", "filebrowser");
        // Legacy marker (no source) belongs to the default source only.
        assertFalse(VpMarketActivity.markerBelongsTo(custom, legacy));
        org.json.JSONObject own = new org.json.JSONObject()
                .put("id", "filebrowser")
                .put("source", "https://example.com/market.json");
        assertTrue(VpMarketActivity.markerBelongsTo(custom, own));
        VpMarketActivity.Entry def = new VpMarketActivity.Entry();
        def.id = "filebrowser";
        assertTrue(VpMarketActivity.markerBelongsTo(def, legacy));
        assertFalse(VpMarketActivity.markerBelongsTo(def, own));
        assertFalse(VpMarketActivity.markerBelongsTo(def, null));
    }

    @Test
    public void parseMarketRejectsOversizedManifest() throws Exception {
        StringBuilder many = new StringBuilder("{\"plugins\":[");
        for (int i = 0; i <= VpMarketActivity.MAX_MARKET_ENTRIES; i++) {
            if (i > 0) many.append(',');
            many.append("{\"id\":\"m").append(i)
                    .append("\",\"url\":\"https://x/m.zip\"}");
        }
        many.append("]}");
        try {
            VpMarketActivity.parseMarket(many.toString(), "arm64-v8a",
                    "https://example.com/market.json");
            fail("oversized entry count must be rejected");
        } catch (java.io.IOException expected) {
        }
        try {
            VpMarketActivity.parseMarket(
                    "x".repeat((int) VpMarketActivity.MAX_MARKET_BYTES + 1),
                    "arm64-v8a", "https://example.com/market.json");
            fail("oversized body must be rejected");
        } catch (java.io.IOException expected) {
        }
        // Entries carry their source for isolation/trust display.
        java.util.List<VpMarketActivity.Entry> parsed = VpMarketActivity.parseMarket(
                "{\"plugins\":[{\"id\":\"a\",\"url\":\"https://x/a.zip\"}]}",
                "arm64-v8a", "https://example.com/market.json");
        assertEquals(1, parsed.size());
        assertEquals("https://example.com/market.json", parsed.get(0).sourceUrl);
        assertFalse(parsed.get(0).storageId().equals("a"));
    }

}
