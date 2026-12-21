package com.github.maoyingshi.osc.tv.webdav;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.EnumSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WebDavModuleTest {

    private static String preferenceKey(String name) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(("[\"pref\",\"" + name + "\"]").getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b & 255));
        return "pref/" + hex;
    }

    @Test
    public void settingsMovedIn20261221KeepLegacySpiderWireOwner() throws Exception {
        // 2026.12.21 把这批键从 SPIDER 改归 SETTINGS：旧远端/对端条目仍是
        // SPIDER 归属，必须按 SETTINGS 门控读取、线格式仍写 SPIDER，
        // 否则整轮同步抛 MODULE_OWNERSHIP，或只选 SPIDER 时被推断删除。
        for (String name : new String[]{
                "liquid_glass", "glass_global", "github_proxy_auto", "module_enabled_vlc",
                "module_enabled_python", "profile_tile_mode_WATCHING", "player",
                "search_aggregate", "watch_together", "subtitle_assrt_token", "download_path"}) {
            String key = preferenceKey(name);
            assertEquals(name, WebDavModule.SETTINGS, WebDavModule.syncOwner(key, WebDavModule.SPIDER));
            assertEquals(name, WebDavModule.SPIDER,
                    WebDavModule.newEntryOwner(key, WebDavModule.SETTINGS));
            assertTrue(name, WebDavModule.enables(key, WebDavModule.SPIDER,
                    EnumSet.of(WebDavModule.SETTINGS)));
            assertFalse(name, WebDavModule.enables(key, WebDavModule.SPIDER,
                    EnumSet.of(WebDavModule.SPIDER)));
            assertTrue(name, WebDavModule.wireEnables(key, WebDavModule.SPIDER,
                    EnumSet.of(WebDavModule.SPIDER)));
        }
    }

    @Test
    public void aiRelayTokenIsExcludedButOldWireEntriesStayReadable() throws Exception {
        String key = preferenceKey("ai_relay_token");
        assertTrue(WebDavModule.isExcludedPrefKey(key));
        // 本地任何模块组合都不捕获/不应用它。
        assertFalse(WebDavModule.enables(key, WebDavModule.SPIDER,
                EnumSet.allOf(WebDavModule.class)));
        // 旧版已上云/广播的 SPIDER 条目线格式校验仍认，合并阶段跳过不删不失败。
        assertTrue(WebDavModule.wireEnables(key, WebDavModule.SPIDER,
                EnumSet.of(WebDavModule.SPIDER)));
        assertFalse(WebDavModule.isExcludedPrefKey(preferenceKey("ai_config")));
        assertFalse(WebDavModule.isExcludedPrefKey(null));
    }
}
