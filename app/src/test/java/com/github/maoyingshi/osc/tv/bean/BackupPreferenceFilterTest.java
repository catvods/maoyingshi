package com.github.maoyingshi.osc.tv.bean;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BackupPreferenceFilterTest {

    @Test
    public void subtitleServicesBelongToSettingsForBothBackupFormats() {
        SyncOptions settings = new SyncOptions().spider(false).settings(true);
        SyncOptions spider = new SyncOptions().spider(true).settings(false);
        for (String key : new String[]{"subtitle_service_xunlei_enabled", "subtitle_service_subsource_token", "subtitle_search_token", "subtitle_translation_target_language", "subtitle_translation_deepl_key", "subtitle_translation_priority"}) {
            assertTrue(key, Backup.include(key, settings));
            assertFalse(key, Backup.include(key, spider));
            assertEquals("settings", Backup.webDavPreferenceOwner(key));
        }
        assertEquals("spider", Backup.webDavPreferenceOwner("subtitle_provider_custom"));
        assertEquals("spider", Backup.webDavPreferenceOwner("translation_provider_custom"));
    }

    @Test
    public void webHomeExtensionPreferencesFollowWebHomeOption() {
        SyncOptions webHomeOnly = new SyncOptions().config(false).spider(false).webHome(true).settings(false);
        SyncOptions spiderOnly = new SyncOptions().config(false).spider(true).webHome(false).settings(false);

        assertTrue(Backup.include("web_home_extension", webHomeOnly));
        assertTrue(Backup.include("web_home_extension_user_sources", webHomeOnly));
        assertTrue(Backup.include("web_home_ext_enabled_123", webHomeOnly));

        assertFalse(Backup.include("web_home_extension", spiderOnly));
        assertFalse(Backup.include("web_home_extension_user_sources", spiderOnly));
        assertFalse(Backup.include("web_home_ext_enabled_123", spiderOnly));
    }

    @Test
    public void unrelatedWebHomeDisplaySettingRemainsAnAppSetting() {
        SyncOptions webHomeOnly = new SyncOptions().config(false).spider(false).webHome(true).settings(false);
        SyncOptions settingsOnly = new SyncOptions().config(false).spider(false).webHome(false).settings(true);

        assertFalse(Backup.include("web_home_fullscreen", webHomeOnly));
        assertFalse(Backup.include("web_home_theme_enabled", webHomeOnly));
        assertFalse(Backup.include("web_home_theme_url", webHomeOnly));
        assertTrue(Backup.include("web_home_fullscreen", settingsOnly));
        assertTrue(Backup.include("web_home_theme_enabled", settingsOnly));
        assertTrue(Backup.include("web_home_theme_url", settingsOnly));
        assertFalse(Backup.include("web_home_theme_trusted_url", settingsOnly));
    }

    @Test
    public void episodeHistoryFollowsSettingsOption() {
        SyncOptions settingsOnly = new SyncOptions().config(false).spider(false).webHome(false).settings(true);
        SyncOptions spiderOnly = new SyncOptions().config(false).spider(true).webHome(false).settings(false);

        assertTrue(Backup.include("episode_history", settingsOnly));
        assertFalse(Backup.include("episode_history", spiderOnly));
    }

    @Test
    public void touchOptimizationFollowsSettingsOption() {
        SyncOptions settingsOnly = new SyncOptions().config(false).spider(false).webHome(false).settings(true);
        SyncOptions spiderOnly = new SyncOptions().config(false).spider(true).webHome(false).settings(false);

        assertTrue(Backup.include("touch_optimized", settingsOnly));
        assertFalse(Backup.include("touch_optimized", spiderOnly));
    }

    @Test
    public void playbackOverlayFollowsSettingsOption() {
        SyncOptions settingsOnly = new SyncOptions().config(false).spider(false).webHome(false).settings(true);
        SyncOptions spiderOnly = new SyncOptions().config(false).spider(true).webHome(false).settings(false);

        assertTrue(Backup.include("playback_overlay_enabled", settingsOnly));
        assertFalse(Backup.include("playback_overlay_enabled", spiderOnly));
    }

    @Test
    public void appearanceModeAndThemeProfileFollowSettingsOption() {
        SyncOptions settingsOnly = new SyncOptions().config(false).spider(false).webHome(false).settings(true);
        SyncOptions spiderOnly = new SyncOptions().config(false).spider(true).webHome(false).settings(false);

        for (String key : new String[]{
                "theme_mode", "theme_profile_v2_json",
                "theme_profile_v2_last_good", "theme_profile_v2_schema"}) {
            assertTrue(key, Backup.include(key, settingsOnly));
            assertFalse(key, Backup.include(key, spiderOnly));
        }
    }

    @Test
    public void githubProxyPreferencesFollowSettingsOption() {
        SyncOptions settingsOnly = new SyncOptions().config(false).spider(false).webHome(false).settings(true);
        SyncOptions webHomeOnly = new SyncOptions().config(false).spider(false).webHome(true).settings(false);

        assertTrue(Backup.include("github_proxy", settingsOnly));
        assertTrue(Backup.include("github_proxy_enabled", settingsOnly));
        assertTrue(Backup.include("github_proxy_mode", settingsOnly));
        assertFalse(Backup.include("github_proxy", webHomeOnly));
        assertFalse(Backup.include("github_proxy_enabled", webHomeOnly));
        assertFalse(Backup.include("github_proxy_mode", webHomeOnly));
    }

    @Test
    public void recentAppearanceModuleAndMirrorSettingsFollowSettingsOption() {
        SyncOptions settingsOnly = new SyncOptions().config(false).spider(false).webHome(false).settings(true);
        SyncOptions spiderOnly = new SyncOptions().config(false).spider(true).webHome(false).settings(false);

        for (String key : new String[]{
                // 镜像自动测速、液态/全局玻璃、主题色、壁纸亮度、界面缩放、语言、自动备份、图标
                "github_proxy_auto", "github_proxy_builtin_v", "github_proxy_removed",
                "liquid_glass", "liquid_glass_blur", "liquid_glass_distortion",
                "liquid_glass_translucency", "liquid_glass_dispersion",
                "glass_global", "glass_global_blur", "glass_global_translucency",
                "theme_color_enabled", "wall_luma", "ui_scale", "language",
                "auto_backup", "app_branding_icon",
                // 模块开关（含后加的 vlc/python 与未来模块的前缀）
                "module_enabled_vlc", "module_enabled_python", "module_enabled_future_x",
                "profile_card_hidden", "profile_card_order", "profile_tile_mode_WATCHING",
                "search_aggregate", "watch_together", "download_path", "player"}) {
            assertTrue(key, Backup.include(key, settingsOnly));
            assertFalse(key, Backup.include(key, spiderOnly));
            assertEquals(key, "settings", Backup.webDavPreferenceOwner(key));
        }
    }

    @Test
    public void c1AppearancePrefsAreWhitelistedForBackup() {
        Map<String, Object> filtered = Backup.filterC1Prefs(Map.of(
                "ui_style", "ios",
                "bottom_nav_style", "capsule",
                "home_theme_id", "design-moon",
                "merged_theme_id", "user-abc",
                "global_theme_id", "qingci",
                "theme_color_history", "[1,2]",
                "theme_editor_draft_user-abc", "{\"draft\":true}",
                "unrelated", "value"));

        assertEquals(7, filtered.size());
        assertEquals("ios", filtered.get("ui_style"));
        assertTrue(Backup.isC1PrefKey("theme_editor_draft_anything"));
        assertFalse(Backup.isC1PrefKey("theme_profile_json"));
        assertFalse(Backup.isC1PrefKey(null));
        assertTrue(Backup.filterC1Prefs(null).isEmpty());
    }

    @Test
    public void aiRelayTokenNeverEntersAnySyncBucket() {
        SyncOptions everything = new SyncOptions().config(true).spider(true).webHome(true).settings(true);
        assertFalse(Backup.include("ai_relay_token", everything));
        assertNull(Backup.webDavPreferenceOwner("ai_relay_token"));
        assertTrue(Backup.isDeviceLocalPref("ai_relay_token"));
        assertFalse(Backup.include("webdav_passphrase", everything));
        assertFalse(Backup.include("device_uuid", everything));
    }

    @Test
    public void aiConfigApiKeyNeverSyncsAndRestoreKeepsLocalKey() {
        String local = "{\"mode\":\"byok\",\"endpoint\":\"https://example.com\",\"apiKey\":\"enc-v1:LOCAL\",\"model\":\"m1\"}";
        // 出站剥离：只清 apiKey，其余字段照常同步/备份。
        String sanitized = (String) Backup.sanitizePrefValueForSync("ai_config", local);
        assertFalse(sanitized.contains("enc-v1:LOCAL"));
        assertTrue(sanitized.contains("\"apiKey\":\"\""));
        assertTrue(sanitized.contains("https://example.com"));
        assertTrue(sanitized.contains("\"model\":\"m1\""));
        // 损坏 JSON 无法安全剥离时整键不捕获，疑似含 key 的原文不外发。
        assertNull(Backup.sanitizePrefValueForSync("ai_config", "{broken enc-v1:LOCAL"));
        // 入站旧条目带别台设备密文：不采信，保留本机 key，其余字段应用。
        String incoming = "{\"mode\":\"byok\",\"endpoint\":\"https://other.example\",\"apiKey\":\"enc-v1:OTHER\",\"model\":\"m2\"}";
        String merged = (String) Backup.mergePrefValuePreservingDeviceLocal("ai_config", incoming, local);
        assertTrue(merged.contains("enc-v1:LOCAL"));
        assertFalse(merged.contains("enc-v1:OTHER"));
        assertTrue(merged.contains("https://other.example"));
        // 远端删除/备份未包含：只保留本机 key 的最小配置；本机无 key 则整键删除。
        String kept = (String) Backup.mergePrefValuePreservingDeviceLocal("ai_config", null, local);
        assertTrue(kept.contains("enc-v1:LOCAL"));
        assertNull(Backup.mergePrefValuePreservingDeviceLocal("ai_config", null, "{\"apiKey\":\"\"}"));
        // 非 ai_config 键不受影响。
        assertEquals("v", Backup.sanitizePrefValueForSync("other", "v"));
        assertEquals("v", Backup.mergePrefValuePreservingDeviceLocal("other", "v", "local"));
    }

    @Test
    public void smallLongPreferencesRestoreAsLong() {
        // 新备份记录了原始类型：小值 long 不能恢复成 int。
        Backup backup = new Backup();
        backup.setPrefers(Map.of("cache_mgmt_limit_exo", 0L, "some_int", 0, "ratio", 1.0f));
        assertEquals("long", backup.getPrefersTypes().get("cache_mgmt_limit_exo"));
        assertEquals("int", backup.getPrefersTypes().get("some_int"));
        assertEquals("float", backup.getPrefersTypes().get("ratio"));
        assertEquals("long", Backup.prefNumberType("cache_mgmt_limit_exo",
                new java.math.BigDecimal("0"), backup.getPrefersTypes()));
        assertEquals("int", Backup.prefNumberType("some_int",
                new java.math.BigDecimal("0"), backup.getPrefersTypes()));

        // 旧备份没有类型记录：已知 long 键小值也写 long，其余按范围/小数点推断。
        assertEquals("long", Backup.prefNumberType("cache_mgmt_total_limit_bytes",
                new java.math.BigDecimal("0"), Map.of()));
        assertEquals("long", Backup.prefNumberType("cache_mgmt_last_auto_ms",
                new java.math.BigDecimal("5"), null));
        assertEquals("int", Backup.prefNumberType("some_int",
                new java.math.BigDecimal("5"), null));
        assertEquals("long", Backup.prefNumberType("timestamp",
                new java.math.BigDecimal("1767225600000"), null));
        assertEquals("float", Backup.prefNumberType("ratio",
                new java.math.BigDecimal("1.0"), null));
    }

    @Test
    public void wantPayloadDistinguishesOldBackupFromEmptyList() {
        assertFalse(Backup.objectFrom("{\"config\":[]}").hasWantPayload());
        Backup empty = Backup.objectFrom("{\"config\":[],\"want\":[]}");
        assertTrue(empty.hasWantPayload());
        assertTrue(empty.getWant().isEmpty());
        Backup withWant = Backup.objectFrom(
                "{\"config\":[],\"want\":[{\"key\":\"site@@@vod@@@1\",\"vodName\":\"片名\",\"createTime\":7,\"cid\":1}]}");
        assertTrue(withWant.hasWantPayload());
        assertEquals(1, withWant.getWant().size());
        assertEquals("片名", withWant.getWant().get(0).getVodName());
    }

    @Test
    public void manifestCountCoversSourcesSwitchAndPerExtensionState() {
        Backup backup = new Backup();
        backup.setPrefers(Map.of(
                "web_home_extension", true,
                "web_home_extension_user_sources", "[{\"id\":\"one\"},{\"id\":\"two\"}]",
                "web_home_ext_enabled_123", false,
                "unrelated", "value"
        ));

        assertEquals(3, backup.getWebHomeExtensionPreferenceCount());
        assertEquals(2, backup.getWebHomeExtensionSourceCount());
    }

    @Test
    public void playbackExperimentStateRemainsDeviceLocal() {
        SyncOptions everything = new SyncOptions()
                .config(true)
                .spider(true)
                .webHome(true)
                .settings(true);

        assertFalse(Backup.include("playback_experiment_schema", everything));
        assertFalse(Backup.include("playback_experiment_enabled", everything));
        assertFalse(Backup.include("playback_experiment_exo", everything));
        assertFalse(Backup.include("playback_experiment_mpv", everything));
        assertFalse(Backup.include("playback_experiment_ijk", everything));
        assertFalse(Backup.include(
                "playback_experiment_exo_frame_schema", everything));
        assertFalse(Backup.include(
                "playback_experiment_exo_frame_device", everything));
        assertFalse(Backup.include(
                "playback_experiment_exo_frame_unit", everything));
        assertFalse(Backup.include(
                "playback_experiment_profile_ab_schema", everything));
        assertFalse(Backup.include(
                "playback_experiment_profile_ab_device", everything));
        assertFalse(Backup.include(
                "playback_experiment_profile_ab_enabled", everything));
        assertFalse(Backup.include(
                "playback_experiment_profile_ab_samples_v1", everything));
        assertFalse(Backup.include(
                "playback_performance_profile_merge_schema", everything));
        assertFalse(Backup.include(
                "playback_performance_profile_merge_rolled_back",
                everything));
        assertFalse(Backup.include(
                "playback_performance_profile_merge_migrated_mask",
                everything));
        assertFalse(Backup.include(
                "playback_performance_profile_auto_light_v1",
                everything));
        assertFalse(Backup.include(
                "playback_experiment_lightweight_assessment_schema",
                everything));
        assertFalse(Backup.include(
                "playback_experiment_lightweight_assessment_device",
                everything));
        assertFalse(Backup.include(
                "playback_experiment_lightweight_assessment_enabled",
                everything));
        assertFalse(Backup.include(
                "playback_experiment_lightweight_assessment_samples_v1",
                everything));
    }

    @Test
    public void dynamicNetworkProtectionFollowsSettingsBackupButRetiredConsentDoesNot() {
        SyncOptions everything = new SyncOptions()
                .config(true)
                .spider(true)
                .webHome(true)
                .settings(true);

        assertTrue(Backup.include(
                "perf_exo_network_protection_mode", everything));
        assertFalse(Backup.include(
                "perf_exo_single_rate_rescue_enabled_v1", everything));
    }

    @Test
    public void themeProfilePreferencesFollowSettingsOption() {
        SyncOptions settingsOnly = new SyncOptions().config(false).spider(false).webHome(false).settings(true);
        SyncOptions webHomeOnly = new SyncOptions().config(false).spider(false).webHome(true).settings(false);

        // The B-safe profile is persisted under the v2 keys only: the legacy v1
        // `theme_profile_*` keys are deliberately never reused, so an old TweakCN
        // profile can never be misread as a current one.
        assertTrue(Backup.include("theme_profile_v2_json", settingsOnly));
        assertTrue(Backup.include("theme_profile_v2_last_good", settingsOnly));
        assertTrue(Backup.include("theme_profile_v2_schema", settingsOnly));
        assertTrue(Backup.include("theme_mode", settingsOnly));
        assertFalse(Backup.include("theme_profile_v2_json", webHomeOnly));
        assertFalse("the legacy v1 profile key must not come back",
                Backup.include("theme_profile_json", settingsOnly));
    }

    @Test
    public void updateDownloadSettingsFollowAppSettingsSync() {
        SyncOptions settings = new SyncOptions().config(false).spider(false).settings(true);

        assertTrue(Backup.include("interface_failover_mode", settings));
        assertTrue(Backup.include("interface_order_vod", settings));
        assertTrue(Backup.include("update_source", settings));
        // 旧键仍要备份：恢复到新版后 Setting.migrateLegacyGithubProxy() 靠它们把
        // 用户当年的代理选择迁成 github_proxy 多源列表，剔掉就等于丢弃而非迁移。
        assertTrue(Backup.include("update_github_proxy", settings));
        assertTrue(Backup.include("update_github_proxy_url", settings));
        assertTrue(Backup.include("update_github_proxy_mode", settings));
        assertTrue(Backup.include("update_oci_mirror", settings));
        assertTrue(Backup.include("update_oci_mirror_url", settings));
        assertFalse(Backup.include("update_channel", settings));
        assertFalse(Backup.include("update_fallback", settings));
    }
}
