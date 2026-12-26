package com.github.maoyingshi.osc.tv.webdav;

import com.google.gson.JsonObject;

import java.util.HashSet;
import java.util.Set;

public enum WebDavModule {
    CONFIG("config"), HISTORY("history"), KEEP("keep"), TRACKS("tracks"), DEVICES("devices"),
    SEARCH("search"), WEB_HOME("webHome"), SETTINGS("settings"), SPIDER("spider"),
    LOGIN_STATE("loginState"), REMOTE_RELAY("remoteRelay"), MPV_CONFIG("mpvConfig"), WALLPAPER("wallpaper");

    private final String id;

    WebDavModule(String id) { this.id = id; }
    public String id() { return id; }
    public boolean recordLike() { return this == HISTORY || this == KEEP; }

    public static boolean enables(String key, WebDavModule owner, Set<WebDavModule> modules) {
        if (!canonical(key, owner)) return false;
        // 设备本地凭据（ai_relay_token）永不进任何同步桶：本地不捕获、不应用，
        // 远端/对端旧条目在 plan/merge 阶段因 canRead/enables 为假被跳过，
        // 既不整轮失败，也不推断成本地删除去删远端或本地值。
        if (isExcludedPrefKey(key)) return false;
        if (modules.contains(syncOwner(key, owner))) return true;
        if (sharedCsp(key)) return modules.contains(WEB_HOME) || modules.contains(SPIDER);
        if (key.startsWith("pref/cache/")) return modules.contains(SPIDER);
        if (key.startsWith("pref/accounts/")) return modules.contains(SPIDER) || modules.contains(SETTINGS);
        return false;
    }

    public static boolean canonical(String key, WebDavModule owner) {
        if (key == null || owner == null) return false;
        if (sharedCsp(key)) return owner == CONFIG;
        if (key.equals("pref/cache") || key.startsWith("pref/cache/"))
            return owner == WEB_HOME && digestKey(key, "pref/cache/");
        if (key.equals("pref/accounts") || key.startsWith("pref/accounts/"))
            return owner == LOGIN_STATE && digestKey(key, "pref/accounts/");
        return true;
    }

    public static boolean wireEnables(String key, WebDavModule owner, Set<WebDavModule> modules) {
        return enables(key, owner, modules)
                || canonical(key, owner) && owner == SPIDER && syncOwner(key, owner) == SETTINGS && modules.contains(SPIDER)
                // 旧版曾把 ai_relay_token 以 SPIDER 桶上云/广播：线格式校验仍须认它，
                // 否则对端索引/远端条目会让整轮同步因“非法条目”失败；认下之后由
                // enables()=false 在合并阶段跳过，不应用、不删除。
                || isExcludedPrefKey(key) && owner == SPIDER && modules.contains(SPIDER);
    }

    /** 永不进同步桶的设备本地偏好键（按 pref 身份摘要匹配，与 LegacySettings 同法）。 */
    public static boolean isExcludedPrefKey(String key) {
        return key != null && key.startsWith("pref/") && ExcludedPrefs.KEYS.contains(key);
    }

    private static final class ExcludedPrefs {
        private static final Set<String> KEYS = keys();

        private static Set<String> keys() {
            Set<String> keys = new HashSet<>();
            for (String name : new String[]{"ai_relay_token"}) {
                JsonObject row = new JsonObject();
                row.addProperty("name", name);
                keys.add(WebDavDataCodec.identity("pref", row, null));
            }
            return keys;
        }
    }

    public static WebDavModule syncOwner(String key, WebDavModule owner) {
        return owner == SPIDER && legacySettings(key) ? SETTINGS : owner;
    }

    static WebDavModule newEntryOwner(String key, WebDavModule owner) {
        return owner == SETTINGS && legacySettings(key) ? SPIDER : owner;
    }

    private static boolean legacySettings(String key) {
        return key.startsWith("pref/") && LegacySettings.KEYS.contains(key);
    }

    private static final class LegacySettings {
        // The dd60007 WebDAV client labeled these fork settings as SPIDER.
        private static final Set<String> KEYS = keys();

        private static Set<String> keys() {
            Set<String> keys = new HashSet<>();
            for (String name : new String[]{
                    "ai_ad_detection", "ai_config", "ai_recommendation", "ai_title_extraction",
                    "audio_config", "auto_skip_intro_outro", "builtin_hls_rule_overrides", "custom_aspect_height",
                    "custom_aspect_width", "detail_interaction_mode", "detail_open_mode", "detail_theme_mode",
                    "disabled_default_rule_ids", "disabled_group_rule_ids", "display_mini", "display_progress",
                    "display_size", "display_time", "display_title", "display_traffic",
                    "episode_history", "following_enabled", "following_notifications", "following_server_import",
                    "following_source_probe", "github_proxy", "github_proxy_enabled", "github_proxy_mode",
                    "global_history_mode", "history_aggregation_by_tmdb", "interface_failover_mode", "interface_order_vod",
                    "personal_recommendation", "playback_overlay_enabled", "player_failure_fallback", "player_osd_media_badge_position",
                    "player_osd_media_badges", "player_osd_media_badges_persist", "short_drama_config", "site_names",
                    "subtitle_ai_chunk_count", "subtitle_ai_max_concurrency", "theme_mode", "theme_profile_v2_json",
                    "theme_profile_v2_last_good", "theme_profile_v2_schema", "tmdb_config", "tmdb_detail_backdrop_slide",
                    "tmdb_detail_theme", "tmdb_enabled", "tmdb_model", "touch_optimized",
                    "user_ad_rules", "user_group_rules", "web_home_theme_enabled", "web_home_theme_url"
            }) {
                JsonObject row = new JsonObject();
                row.addProperty("name", name);
                keys.add(WebDavDataCodec.identity("pref", row, null));
            }
            // 2026.12.21（123a3be）把下面 121 个键从 SPIDER 桶改归 SETTINGS
            // （APP_PREFS 新增 120 个 + profile_tile_mode_ 前缀命中的现存键），
            // 却没登记到这里：旧版已同步过的远端/对端条目仍是 SPIDER 归属，
            // 新版 plan 阶段 syncOwner 对不上直接抛 MODULE_OWNERSHIP 整轮失败；
            // 只选 SPIDER（默认模块组合）时本地捕获不到这些键，又会被推断成
            // 本地删除，把远端设置删回默认。登记后与 dd60007 那批同待遇：
            // 读取按 SETTINGS 门控（只选 SPIDER 时跳过、不删），线格式仍写
            // SPIDER，旧版客户端照常能读。module_enabled_ 其余现存键在改版前
            // 已是 SETTINGS，未来新模块生来就是 SETTINGS，都不需要登记。
            for (String name : new String[]{
                    "github_proxy_auto", "github_proxy_builtin_v", "liquid_glass", "liquid_glass_blur",
                    "liquid_glass_distortion", "liquid_glass_translucency", "liquid_glass_dispersion",
                    "glass_global", "glass_global_blur", "glass_global_translucency", "theme_color_enabled",
                    "wall_luma", "ui_scale", "language", "auto_backup", "app_branding_icon", "module_enabled_vlc",
                    "module_enabled_python", "ai_dice_reason", "ai_home_recommend", "ai_search_suggest",
                    "ai_subtitle_target_lang", "ai_subtitle_translate", "ai_viewing_report", "ai_group_rules",
                    "audio_background", "audio_background_decorated", "audio_background_decoration_seed",
                    "audio_background_light_effect", "audio_background_seed", "audio_book_notification",
                    "audio_music_notification", "audio_pass_through", "desktop_lyrics", "desktop_lyrics_x",
                    "desktop_lyrics_y", "lyrics_rows", "lyrics_source_mode", "lyrics_text_size",
                    "lyrics_time_offset", "karaoke_basic_pitch_tflite", "karaoke_difficulty",
                    "karaoke_github_sources", "karaoke_mic_delay", "karaoke_mode", "immersive_audio_mode", "dice_bg",
                    "dice_block_film", "dice_block_genre", "dice_category", "dice_duration", "dice_entry",
                    "dice_history", "dice_mode", "dice_no_repeat", "dice_pool", "dice_presets",
                    "download_concurrent", "download_enabled", "download_path", "exo_next_episode_preload",
                    "exo_next_episode_preload_mode", "preload_decoder_prewarming", "episode_column", "mpv_render",
                    "night_mode_default", "night_mode_level", "play_back_to_detail", "playback_artwork_wall",
                    "player", "player_auto_play", "player_brightness", "player_defer_flag_switch", "ad_block_notice",
                    "csp_warmup", "csp_warmup_mode", "csp_warmup_sites", "detail_metadata_wikidata",
                    "following_calendar_source", "fullscreen_menu_key", "hidden_settings_enabled", "home_history",
                    "home_menu_key", "home_site_lock", "home_vod_auto_load", "home_widget", "intro_skip_kinds",
                    "intro_skip_mode", "lab_nav", "live_list_style", "live_source_fallback", "local_source_dialog",
                    "search_aggregate", "search_aggregate_merge", "search_current_site_default",
                    "search_detail_page", "search_result_sort", "search_similarity", "search_thread", "search_ui",
                    "short_drama_collected", "site_column", "site_health_dialog_sort", "site_health_sort",
                    "smb_browser_enabled", "subtitle_assrt_token", "subtitle_auto_match",
                    "subtitle_preferred_language", "subtitle_realtime_model", "subtitle_source_environment",
                    "tmdb_detail_style", "tmdb_episode_file_size", "tmdb_episode_grid_mode", "tmdb_episode_view_mode",
                    "tmdb_episode_show_scraped_name", "tmdb_match_dialog", "tmdb_match_mode", "profile_card_hidden",
                    "profile_card_order", "watch_nickname", "watch_together", "profile_tile_mode_WATCHING"
            }) {
                JsonObject row = new JsonObject();
                row.addProperty("name", name);
                keys.add(WebDavDataCodec.identity("pref", row, null));
            }
            return keys;
        }
    }

    private static boolean sharedCsp(String key) {
        return key.equals("file/shared/TV/CustomCsp") || key.startsWith("file/shared/TV/CustomCsp/");
    }

    private static boolean digestKey(String key, String prefix) {
        if (!key.startsWith(prefix) || key.length() != prefix.length() + 64) return false;
        for (int i = prefix.length(); i < key.length(); i++) {
            char c = key.charAt(i);
            if (!(c >= '0' && c <= '9') && !(c >= 'a' && c <= 'f')) return false;
        }
        return true;
    }
}
