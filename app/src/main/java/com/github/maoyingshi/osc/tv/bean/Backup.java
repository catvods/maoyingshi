package com.github.maoyingshi.osc.tv.bean;

import android.text.TextUtils;

import com.github.maoyingshi.osc.tv.api.loader.BaseLoader;

import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.api.config.LiveConfig;
import com.github.maoyingshi.osc.tv.api.config.HlsRuleConfig;
import com.github.maoyingshi.osc.tv.api.config.VodConfig;
import com.github.maoyingshi.osc.tv.api.config.WallConfig;
import com.github.maoyingshi.osc.tv.db.AppDatabase;
import com.github.maoyingshi.osc.tv.event.ConfigEvent;
import com.github.maoyingshi.osc.tv.event.RefreshEvent;
import com.github.maoyingshi.osc.tv.following.Following;
import com.github.maoyingshi.osc.tv.following.FollowingBackupCodec;
import com.github.maoyingshi.osc.tv.following.FollowingDatabase;
import com.github.maoyingshi.osc.tv.following.FollowingSource;
import com.github.maoyingshi.osc.tv.impl.Callback;
import com.github.maoyingshi.osc.tv.playback.PlaybackConfigIdentity;
import com.github.maoyingshi.osc.tv.web.HomeWebController;
import com.github.maoyingshi.osc.tv.web.ext.WebHomeExtensionRegistry;
import com.github.catvod.utils.Prefers;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.ToNumberPolicy;
import com.google.gson.annotations.SerializedName;

import java.util.Collections;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class Backup {

    public static final String PREF_WEB_HOME_EXTENSION = "web_home_extension";
    public static final String PREF_WEB_HOME_EXTENSION_SOURCES = "web_home_extension_user_sources";

    private static final Set<String> APP_PREFS = Set.of("doh", "ua", "wall", "wall_type", "reset", "site_mode", "site_block_keys", "site_names", "search_column", "sync_mode", "sync_paths", "incognito", "touch_optimized", "playback_overlay_enabled", "drive_check", "drive_check_cache", "compact_episode_title", "web_home_fullscreen", "web_home_theme_enabled", "web_home_theme_url", "audio_config", "short_drama_config", "tmdb_enabled", "tmdb_config", "tmdb_model", "ai_config", "ai_title_extraction", "ai_ad_detection", "user_ad_rules", "user_group_rules", "disabled_group_rule_ids", "disabled_default_rule_ids", "builtin_hls_rule_overrides", "subtitle_ai_max_concurrency", "subtitle_ai_chunk_count", "detail_open_mode", "detail_interaction_mode", "detail_theme_mode", "tmdb_detail_theme", "tmdb_detail_backdrop_slide", "personal_recommendation", "episode_history", "global_history_mode", "history_aggregation_by_tmdb", "ai_recommendation", "auto_skip_intro_outro", "viewing_record_sync_enabled", "viewing_record_sync_local_write", "playback_remote_sync_config", "playback_webhook_config", "playback_webhook_privacy_accepted", "shell_proxy", "shell_proxy_rules", "shell_proxy_url", "shell_proxy_hosts", "github_proxy", "github_proxy_enabled", "github_proxy_mode", "update", "adblock", "zhuyin", "theme_mode", "theme_color", "theme_profile_v2_json", "theme_profile_v2_last_good", "theme_profile_v2_schema", "wall_color", "crash", "render", "pad_live_mode", "size", "scale", "custom_aspect_width", "custom_aspect_height", "buffer", "buffer_bytes", "back_buffer", "play_cache", "preload", "preload_threads", "preload_size", "preload_time", "player_auto_change", "player_failure_fallback", "background", "speed", "play_speed", "caption", "tunnel", "exo_4k_compat", "playback_performance_profile", "playback_performance_initialized", "perf_codec_async_queueing", "perf_dynamic_scheduling", "perf_video_duration_progress", "perf_late_drop_input", "perf_load_only_selected_tracks", "perf_surface_fixed_size", "perf_decoder_fallback", "perf_soft_video_tune", "perf_high_buffer", "perf_bandwidth_meter", "perf_exo_network_protection_mode", "player_button_order", "player_button_hidden", "audio_prefer", "video_prefer", "prefer_aac", "subtitle_text_size", "subtitle_position", "display_time", "display_traffic", "display_size", "display_progress", "display_mini", "display_title", "player_osd_title", "player_osd_resolution", "player_osd_time", "player_osd_progress", "player_osd_traffic", "player_osd_mini", "player_osd_diagnostics", "player_osd_media_badges", "player_osd_media_badge_position", "player_osd_media_badges_persist", "boot_live", "across", "change", "invert", "scale_live", "live_epg_url", "live_epg_history", "update_source", "update_github_proxy", "update_github_proxy_url", "update_github_proxy_mode", "update_oci_mirror", "update_oci_mirror_url", "playback_bluray_menu", "perf_track_limit", "perf_adaptive_downgrade", "interface_failover_mode", "interface_order_vod", "following_enabled", "following_notifications", "following_source_probe", "following_server_import", "module_enabled_mpv", "module_enabled_sherpa", "module_enabled_dovi", "module_enabled_ijk", "module_enabled_lut", "module_enabled_thunder", "module_enabled_fonts", "github_proxy_auto", "github_proxy_builtin_v", "github_proxy_removed", "liquid_glass", "liquid_glass_blur", "liquid_glass_distortion", "liquid_glass_translucency", "liquid_glass_dispersion", "glass_global", "glass_global_blur", "glass_global_translucency", "theme_color_enabled", "wall_luma", "ui_scale", "language", "auto_backup", "app_branding_icon", "module_enabled_vlc", "module_enabled_python", "module_enabled_node", "ai_dice_reason", "ai_home_recommend", "ai_search_suggest", "ai_subtitle_target_lang", "ai_subtitle_translate", "ai_viewing_report", "ai_group_rules", "audio_background", "audio_background_decorated", "audio_background_decoration_seed", "audio_background_light_effect", "audio_background_seed", "audio_book_notification", "audio_music_notification", "audio_pass_through", "desktop_lyrics", "desktop_lyrics_x", "desktop_lyrics_y", "lyrics_rows", "lyrics_source_mode", "lyrics_text_size", "lyrics_time_offset", "karaoke_basic_pitch_tflite", "karaoke_difficulty", "karaoke_github_sources", "karaoke_mic_delay", "karaoke_mode", "immersive_audio_mode", "dice_bg", "dice_block_film", "dice_block_genre", "dice_category", "dice_duration", "dice_entry", "dice_history", "dice_mode", "dice_no_repeat", "dice_pool", "dice_presets", "download_concurrent", "download_enabled", "download_path", "exo_next_episode_preload", "exo_next_episode_preload_mode", "preload_decoder_prewarming", "episode_column", "mpv_render", "night_mode_default", "night_mode_level", "play_back_to_detail", "playback_artwork_wall", "player", "player_auto_play", "player_brightness", "player_defer_flag_switch", "ad_block_notice", "csp_warmup", "csp_warmup_mode", "csp_warmup_sites", "detail_metadata_wikidata", "following_calendar_source", "fullscreen_menu_key", "hidden_settings_enabled", "home_history", "home_menu_key", "home_site_lock", "home_vod_auto_load", "home_widget", "intro_skip_kinds", "intro_skip_mode", "intro_skip_highlights", "intro_skip_undo", "intro_skip_source_rules_v1", "intro_skip_color_RECAP", "intro_skip_color_INTRO", "intro_skip_color_OUTRO", "intro_skip_color_PREVIEW", "intro_skip_color_POST_CREDITS", "intro_skip_color_ADVERTISEMENT", "intro_skip_color_INTERMISSION", "lab_nav", "live_list_style", "live_source_fallback", "local_source_dialog", "search_aggregate", "search_aggregate_merge", "search_current_site_default", "search_detail_page", "search_result_sort", "search_similarity", "search_thread", "search_ui", "short_drama_collected", "site_column", "site_health_dialog_sort", "site_health_sort", "smb_browser_enabled", "subtitle_assrt_token", "subtitle_auto_match", "subtitle_preferred_language", "subtitle_realtime_model", "subtitle_source_environment", "tmdb_detail_style", "tmdb_episode_file_size", "tmdb_episode_grid_mode", "tmdb_episode_view_mode", "tmdb_episode_show_scraped_name", "tmdb_match_dialog", "tmdb_match_mode", "profile_card_hidden", "profile_card_order", "watch_nickname", "watch_together");

    @SerializedName("site")
    private List<Site> site;
    @SerializedName("live")
    private List<Live> live;
    @SerializedName("keep")
    private List<Keep> keep;
    // 想看清单（Want 表）：此前完整备份不捕获它，restoreAll 的 clearAllTables
    // 却会把现存清单整表清掉。旧备份没有这个字段（want==null）时恢复保留现状，
    // 新备份写空数组表示备份时确实为空、恢复后也应为空，两者必须区分。
    @SerializedName("want")
    private List<Want> want;
    @SerializedName("config")
    private List<Config> config;
    private transient Set<Config> configsMissingSyncIdentity = Collections.newSetFromMap(new IdentityHashMap<>());
    private transient Set<Config> configsMissingSyncAddressAliases = Collections.newSetFromMap(new IdentityHashMap<>());
    @SerializedName("history")
    private List<History> history;
    @SerializedName("tmdbSeasonProgress")
    private List<TmdbSeasonProgress> tmdbSeasonProgress;
    @SerializedName("following")
    private List<Following> following;
    @SerializedName("followingSource")
    private List<FollowingSource> followingSource;
    @SerializedName("followingSchemaVersion")
    private Integer followingSchemaVersion;
    @SerializedName("track")
    private List<Track> track;
    @SerializedName("device")
    private List<Device> device;
    @SerializedName("prefers")
    private Map<String, ?> prefers;
    // C1ScreenActivity 私有 SharedPreferences 里的外观状态（界面风格/底栏样式/
    // 首页与合并/全局主题 id/主题编辑草稿/吸色历史）。它们不在默认 Prefers 里，
    // 此前整份备份都漏掉：恢复后主题配色（theme_profile_v2_json）回来了，
    // 结构与风格却回到默认。单独一个字段存，旧备份没有它时恢复不触碰现状，
    // 旧版应用读新备份也会忽略这个未知字段。
    @SerializedName("c1Prefs")
    private Map<String, ?> c1Prefs;
    // prefers/c1Prefs 里数值键的原始类型（"long"/"int"/"float"）：JSON 数字
    // 分不清 int 与 long，小值 long（如 cache_mgmt_limit_*=0 表示不限）恢复成
    // int 后 Prefers.getLong 抛 ClassCast 被吞、静默回默认。旧备份没有这两个
    // 字段时靠已知 long 键清单 + 超 int 范围推断（见 prefNumberType）。
    // 旧版应用读新备份会忽略未知字段。
    @SerializedName("prefersTypes")
    private Map<String, String> prefersTypes;
    @SerializedName("c1PrefsTypes")
    private Map<String, String> c1PrefsTypes;

    public static Backup create() {
        Backup backup = new Backup();
        // 设备本地凭据不进备份文件：ai_relay_token 是 Keystore 绑定的密文，
        // 换机解不开、留在备份里只有泄漏面；恢复时保留本机现值（见 restorePrefers）。
        // ai_config 里的 BYOK apiKey 同理是设备绑定密文，只剥离该字段，
        // 其余 AI 设置（模式/端点/模型/提示词）照常进备份。
        Map<String, Object> prefers = sanitizePrefersForSync(Prefers.getPrefers().getAll());
        prefers.keySet().removeIf(Backup::isDeviceLocalPref);
        backup.setPrefers(prefers);
        backup.setC1Prefs(captureC1Prefs());
        backup.setSite(AppDatabase.get().getSiteDao().findAll());
        backup.setLive(AppDatabase.get().getLiveDao().findAll());
        backup.setKeep(AppDatabase.get().getKeepDao().findAll());
        backup.setWant(AppDatabase.get().getWantDao().findAll());
        backup.setConfig(AppDatabase.get().getConfigDao().findAll());
        backup.setHistory(AppDatabase.get().getHistoryDao().findAll());
        backup.setTmdbSeasonProgress(AppDatabase.get().getTmdbSeasonProgressDao().findAll());
        FollowingBackupCodec.Payload payload = FollowingBackupCodec.capture();
        backup.setFollowing(payload.following());
        backup.setFollowingSource(payload.sources());
        backup.setFollowingSchemaVersion(FollowingDatabase.VERSION);
        backup.setTrack(AppDatabase.get().getTrackDao().findAll());
        backup.setDevice(AppDatabase.get().getDeviceDao().findAll());
        return backup;
    }

    public static Backup create(SyncOptions options) {
        Backup backup = new Backup();
        if (options.isConfig()) {
            backup.setSite(AppDatabase.get().getSiteDao().findAll());
            backup.setLive(AppDatabase.get().getLiveDao().findAll());
            backup.setConfig(AppDatabase.get().getConfigDao().findAll());
        }
        if (options.isKeep()) backup.setKeep(AppDatabase.get().getKeepDao().findAll());
        if (options.isHistory()) {
            backup.setHistory(AppDatabase.get().getHistoryDao().findAll());
            backup.setTmdbSeasonProgress(AppDatabase.get().getTmdbSeasonProgressDao().findAll());
        }
        if (options.isFollow()) {
            FollowingBackupCodec.Payload payload = FollowingBackupCodec.capture();
            backup.setFollowing(payload.following());
            backup.setFollowingSource(payload.sources());
            backup.setFollowingSchemaVersion(FollowingDatabase.VERSION);
        }
        backup.setPrefers(filter(Prefers.getPrefers().getAll(), options));
        if (options.isSettings()) backup.setC1Prefs(captureC1Prefs());
        return backup;
    }

    public static Backup objectFrom(String json) {
        try {
            Gson gson = new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LAZILY_PARSED_NUMBER).create();
            JsonElement source = JsonParser.parseString(json);
            Backup backup = gson.fromJson(source, Backup.class);
            if (backup == null) return new Backup();
            backup.configsMissingSyncIdentity = Collections.newSetFromMap(new IdentityHashMap<>());
            backup.configsMissingSyncAddressAliases = Collections.newSetFromMap(new IdentityHashMap<>());
            JsonElement rows = source.isJsonObject() ? source.getAsJsonObject().get("config") : null;
            if (rows != null && rows.isJsonArray()) {
                List<Config> configs = backup.getConfig();
                for (int i = 0; i < rows.getAsJsonArray().size() && i < configs.size(); i++) {
                    JsonElement row = rows.getAsJsonArray().get(i);
                    Config config = configs.get(i);
                    if (config == null || !row.isJsonObject()) continue;
                    if (missingBackupField(row, "syncIdentity")) backup.configsMissingSyncIdentity.add(config);
                    if (missingBackupField(row, "syncAddressAliasesJson")) backup.configsMissingSyncAddressAliases.add(config);
                }
            }
            return backup;
        } catch (Exception e) {
            return new Backup();
        }
    }

    private static boolean missingBackupField(JsonElement row, String name) {
        if (!row.isJsonObject()) return true;
        JsonElement value = row.getAsJsonObject().get(name);
        return value == null || value.isJsonNull() || value.isJsonPrimitive() && value.getAsString().isEmpty();
    }

    public void restore() {
        restore(true);
    }

    public void restore(boolean preserveMissingWebHomePrefs) {
        com.github.maoyingshi.osc.tv.webdav.WebDavDataGeneration.duringLegacyRestore(() -> restoreAll(preserveMissingWebHomePrefs));
    }

    private void restoreAll(boolean preserveMissingWebHomePrefs) {
        List<Config> currentConfigs = AppDatabase.get().getConfigDao().findAll();
        List<Config> restoreConfigs = mergeConfigSyncMetadata(getConfig(), currentConfigs);
        // 旧备份没有 want 字段：想看清单不在备份里，恢复不能顺手清掉它。
        // PlaybackDeleteTombstone/HistoryDeletionEvent 是与历史同批替换的同步
        // 元数据，继续随 clearAllTables 清掉，避免旧删除事件反删恢复出的历史。
        List<Want> preservedWant = hasWantPayload() ? null : AppDatabase.get().getWantDao().findAll();
        AppDatabase.get().clearAllTables();
        AppDatabase.get().getSiteDao().insertOrUpdate(getSite());
        AppDatabase.get().getLiveDao().insertOrUpdate(getLive());
        AppDatabase.get().getKeepDao().insertOrUpdate(getKeep());
        AppDatabase.get().getWantDao().insertOrUpdate(preservedWant != null ? preservedWant : getWant());
        AppDatabase.get().getConfigDao().insertOrUpdate(restoreConfigs);
        // 恢复是直接写 DAO 的整表替换，绕开了 Config 的写路径，必须自己失效播放身份缓存，
        // 否则 KEY_CACHE/NAME_CACHE 会一直回放恢复前的 cid→interfaceKey 映射。
        PlaybackConfigIdentity.invalidateAll();
        AppDatabase.get().getHistoryDao().insertOrUpdate(getHistory());
        restoreTmdbSeasonProgress(Collections.emptyMap());
        AppDatabase.get().getTrackDao().insertOrUpdate(getTrack());
        AppDatabase.get().getDeviceDao().insertOrUpdate(getDevice());
        if (hasFollowingPayload()) FollowingBackupCodec.restoreFull(following, followingSource);
        restorePrefers(getPrefers(), true, preserveMissingWebHomePrefs, getPrefersTypes());
        restoreC1Prefs();
        // prefers 里的玻璃/主题 profile 与 c1Prefs 一起被整表替换：
        // 即使旧备份没有 c1Prefs，也要通知 Flutter 重读外观状态。
        bumpAppearanceRestoreGeneration();
    }

    public void restore(SyncOptions options, boolean force) {
        if (force && (options.isConfig() || options.isKeep() || options.isHistory())) {
            com.github.maoyingshi.osc.tv.webdav.WebDavDataGeneration.duringLegacyRestore(() -> restoreSelectedData(options, true));
        } else restoreSelectedData(options, force);
        if (options.isConfig() || options.isSpider() || options.isWebHome() || options.isLoginState()) BaseLoader.get().clear();
        if (options.isConfig() || options.isSpider() || options.isWebHome() || options.isLoginState()) reloadConfig();
        if (options.isWebHome()) refreshWebHomeExtensions();
        if (options.isKeep()) RefreshEvent.keep();
        if (options.isHistory()) RefreshEvent.history();
    }

    private void restoreSelectedData(SyncOptions options, boolean force) {
        Map<Integer, Integer> cids = new HashMap<>();
        if (options.isConfig()) {
            List<Config> currentConfigs = AppDatabase.get().getConfigDao().findAll();
            if (force) {
                AppDatabase.get().getSiteDao().delete();
                AppDatabase.get().getLiveDao().delete();
                AppDatabase.get().getConfigDao().delete();
            }
            AppDatabase.get().getSiteDao().insertOrUpdate(getSite());
            AppDatabase.get().getLiveDao().insertOrUpdate(getLive());
            cids.putAll(restoreConfig(currentConfigs));
            PlaybackConfigIdentity.invalidateAll();
        }
        if (options.isKeep()) {
            if (force) AppDatabase.get().getKeepDao().deleteAll();
            for (Keep item : getKeep()) if (cids.containsKey(item.getCid())) item.setCid(cids.get(item.getCid()));
            AppDatabase.get().getKeepDao().insertOrUpdate(getKeep());
        }
        if (options.isHistory()) {
            if (force) AppDatabase.get().getHistoryDao().delete();
            if (force) AppDatabase.get().getTmdbSeasonProgressDao().deleteAll();
            for (History item : getHistory()) if (cids.containsKey(item.getCid())) item.setCid(cids.get(item.getCid()));
            AppDatabase.get().getHistoryDao().insertOrUpdate(getHistory());
            restoreTmdbSeasonProgress(cids);
        }
        if (options.isFollow() && hasFollowingPayload()) FollowingBackupCodec.merge(following, followingSource);
        Map<String, ?> prefers = filter(getPrefers(), options);
        if (options.isMpvConfig()) clearMpvConfigPreferences();
        restorePrefers(prefers, false, false, getPrefersTypes());
        if (options.isSettings()) {
            restoreC1Prefs();
            bumpAppearanceRestoreGeneration();
        }
        RefreshEvent.home();
    }

    private void reloadConfig() {
        VodConfig.get().clear("sync-restore").init().load(new Callback());
        LiveConfig.get().clear().init().load();
        WallConfig.get().initPreservingSelection().load();
        ConfigEvent.common();
    }

    private Map<Integer, Integer> restoreConfig(List<Config> currentConfigs) {
        Map<Integer, Integer> cids = new HashMap<>();
        for (Config item : getConfig()) {
            int source = item.getId();
            Config current = findConfigForRestore(item, currentConfigs);
            if (current == null && !TextUtils.isEmpty(item.getInterfaceKey()))
                current = AppDatabase.get().getConfigDao().findByInterfaceKey(item.getInterfaceKey(), item.getType());
            if (current == null) current = AppDatabase.get().getConfigDao().find(item.getUrl(), item.getType());
            if (current != null) {
                mergeConfigSyncMetadata(item, current);
                item.interfaceKey(current.getInterfaceKey()).mergeUrls(current.getUrls())
                        .addLegacyConfigKeys(current.getLegacyConfigKeys()).addAddressMatchAliases(current.getAddressMatchAliases());
            } else {
                item.ensureInterfaceKey();
            }
            item.setId(current == null ? 0 : current.getId());
            long id = AppDatabase.get().getConfigDao().insert(item);
            if (id == -1) AppDatabase.get().getConfigDao().update(item);
            else item.setId(Math.toIntExact(id));
            com.github.maoyingshi.osc.tv.playback.PlaybackIdentityResolver.resolveSaved(item);
            if (source > 0) cids.put(source, item.getId());
        }
        return cids;
    }

    private void restoreTmdbSeasonProgress(Map<Integer, Integer> cids) {
        List<TmdbSeasonProgress> items = sanitizeTmdbSeasonProgress(getTmdbSeasonProgress());
        if (!items.isEmpty()) {
            for (TmdbSeasonProgress item : items) {
                if (cids.containsKey(item.cid)) item.cid = cids.get(item.cid);
            }
            AppDatabase.get().getTmdbSeasonProgressDao().insertOrUpdate(items);
            return;
        }
        AppDatabase.get().getTmdbSeasonProgressDao().insertOrUpdate(
                latestTmdbSeasonProgress(getHistory()));
    }

    static List<TmdbSeasonProgress> latestTmdbSeasonProgress(List<History> histories) {
        Map<String, TmdbSeasonProgress> latest = new LinkedHashMap<>();
        if (histories == null) return List.of();
        for (History history : histories) {
            TmdbSeasonProgress progress = com.github.maoyingshi.osc.tv.playback.TmdbSeasonProgressStore.fromHistory(history);
            if (progress == null) continue;
            TmdbSeasonProgress previous = latest.get(progress.identityKey());
            if (previous == null || progress.updatedAt > previous.updatedAt) {
                latest.put(progress.identityKey(), progress);
            }
        }
        return new ArrayList<>(latest.values());
    }

    private static void normalize(TmdbSeasonProgress item) {
        if (item == null) return;
        item.mediaType = TmdbSeasonProgress.normalizeMediaType(item.mediaType);
        if (item.sourceFlag == null) item.sourceFlag = "";
        if (item.sourceEpisodeName == null) item.sourceEpisodeName = "";
        if (item.sourceEpisodeUrl == null) item.sourceEpisodeUrl = "";
        if (item.sourceHistoryKey == null) item.sourceHistoryKey = "";
        if (item.sourceBindingKey == null) item.sourceBindingKey = "";
    }

    static List<TmdbSeasonProgress> sanitizeTmdbSeasonProgress(List<TmdbSeasonProgress> source) {
        List<TmdbSeasonProgress> result = new ArrayList<>();
        if (source == null) return result;
        for (TmdbSeasonProgress item : source) {
            if (item == null) continue;
            normalize(item);
            if (!"tv".equals(item.mediaType) || item.tmdbId <= 0 || item.seasonNumber < 0
                    || item.episodeNumber <= 0 || item.sourceHistoryKey.isEmpty()) continue;
            result.add(item);
        }
        return result;
    }

    private List<Config> mergeConfigSyncMetadata(List<Config> configs, List<Config> currentConfigs) {
        for (Config item : configs) mergeConfigSyncMetadata(item, findConfigForRestore(item, currentConfigs));
        return configs;
    }

    private void mergeConfigSyncMetadata(Config item, Config current) {
        if (current == null) return;
        if (configsMissingSyncIdentity.contains(item)) item.setSyncIdentity(current.getSyncIdentity());
        if (configsMissingSyncAddressAliases.contains(item) || !current.getSyncAddressAliases().isEmpty()) {
            item.addSyncAddressAliases(current.getSyncAddressAliases());
        }
    }

    private static Config findConfigForRestore(Config item, List<Config> currentConfigs) {
        if (currentConfigs == null || item == null) return null;
        for (Config current : currentConfigs) {
            if (current != null && current.getType() == item.getType()
                    && !TextUtils.isEmpty(item.getInterfaceKey())
                    && item.getInterfaceKey().equals(current.getInterfaceKey())) return current;
        }
        for (Config current : currentConfigs) {
            if (current != null && current.getType() == item.getType()
                    && TextUtils.equals(current.getUrl(), item.getUrl())) return current;
        }
        return null;
    }

    private static Map<String, ?> filter(Map<String, ?> source, SyncOptions options) {
        Map<String, Object> result = new HashMap<>();
        for (Map.Entry<String, ?> entry : source.entrySet()) {
            if (entry.getValue() == null || !include(entry.getKey(), options)) continue;
            Object value = sanitizePrefValueForSync(entry.getKey(), entry.getValue());
            if (value != null) result.put(entry.getKey(), value);
        }
        return result;
    }

    public static final String PREF_AI_CONFIG = "ai_config";

    /**
     * 出站（备份/WebDAV/局域网同步捕获）时剥离设备本地密钥字段：
     * ai_config 的 apiKey 是本机 Keystore（或本地文件密钥）绑定的密文，
     * 同步到别的设备解不开，应用远端值还会覆盖本机 key 静默失效，
     * 与 ai_relay_token 同待遇——只不过 ai_config 其余字段仍可同步。
     * 返回 null 表示该值无法安全剥离（JSON 损坏），调用方应整键不捕获，
     * 宁可不同步也不能把疑似含 key 的原文发出去。
     */
    public static Object sanitizePrefValueForSync(String key, Object value) {
        if (!PREF_AI_CONFIG.equals(key) || value == null) return value;
        if (!(value instanceof String)) return null;
        String text = (String) value;
        if (text.isEmpty()) return text;
        try {
            JsonElement element = JsonParser.parseString(text);
            if (!element.isJsonObject()) return null;
            JsonObject object = element.getAsJsonObject();
            object.addProperty("apiKey", "");
            return object.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 捕获一份偏好快照的出站形态：设备本地键原样保留与否由调用方决定，这里只剥密钥字段。 */
    public static Map<String, Object> sanitizePrefersForSync(Map<String, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (source == null) return result;
        for (Map.Entry<String, ?> entry : source.entrySet()) {
            Object value = sanitizePrefValueForSync(entry.getKey(), entry.getValue());
            if (value != null) result.put(entry.getKey(), value);
        }
        return result;
    }

    /** 取 ai_config JSON 里的 apiKey 原文（密文形态）；无此字段/解析失败返回空串。 */
    static String aiConfigApiKey(Object value) {
        if (!(value instanceof String) || ((String) value).isEmpty()) return "";
        try {
            JsonElement element = JsonParser.parseString((String) value);
            if (!element.isJsonObject()) return "";
            JsonElement key = element.getAsJsonObject().get("apiKey");
            return key != null && key.isJsonPrimitive() ? key.getAsString() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * 入站（恢复/同步应用）合并：入站 ai_config 的 apiKey 一律不采信
     * （新数据已被剥离为空，旧同步条目/旧备份里是别台设备的密文），
     * 永远保留本机现值；入站为 null（远端删除/备份未包含）时只保留
     * 本机 key 的最小配置，本机也没有 key 则返回 null 表示整键删除/不写。
     */
    public static Object mergePrefValuePreservingDeviceLocal(String key, Object incoming, Object local) {
        if (!PREF_AI_CONFIG.equals(key)) return incoming;
        String localKey = aiConfigApiKey(local);
        JsonObject object = null;
        if (incoming instanceof String && !((String) incoming).isEmpty()) {
            try {
                JsonElement element = JsonParser.parseString((String) incoming);
                if (element.isJsonObject()) object = element.getAsJsonObject();
            } catch (Throwable ignored) {
                object = null;
            }
        }
        if (object == null) {
            if (localKey.isEmpty()) return incoming instanceof String ? incoming : null;
            object = new JsonObject();
        }
        object.addProperty("apiKey", localKey);
        return object.toString();
    }

    /**
     * 设备本地、永不进任何同步桶/备份文件的偏好键。ai_relay_token 此前不在
     * APP_PREFS 里，落进默认 SPIDER 桶被默认 WebDAV/局域网同步上云广播：
     * 它是 Keystore 绑定的设备 token 密文，别的设备解不开，应用远端值还会
     * 覆盖本机 token 把中转打坏。webdav_ 前缀键与设备 id 同理只属于本机。
     */
    static boolean isDeviceLocalPref(String key) {
        return key != null && (key.equals("ai_relay_token") || key.startsWith("trakt_")
                || key.startsWith("webdav_") || key.startsWith("web_dav_")
                || key.startsWith("remote_trust_")
                || key.equals("android_id") || key.equals("device_id") || key.equals("device_uuid"));
    }

    static boolean include(String key, SyncOptions options) {
        if (isDeviceLocalPref(key)) return false;
        if (key.startsWith("playback_experiment_")) return false;
        if (key.startsWith("playback_performance_profile_merge_")) {
            return false;
        }
        if ("playback_performance_profile_auto_light_v1".equals(key)) {
            return false;
        }
        if ("perf_exo_single_rate_rescue_enabled_v1".equals(key)) {
            return false;
        }
        if (key.startsWith("remote_trust_")) return false;
        if (isWebHomeExtensionPref(key)) return options.isWebHome();
        if (key.startsWith("cache_")) return false;
        if (key.startsWith("config_")) return options.isConfig();
        if ("site_names".equals(key)) return options.isConfig() || options.isSettings();
        if ("keyword".equals(key) || "hot".equals(key) || key.startsWith("hot_")) return options.isSearch();
        if ("git_cloud_accounts".equals(key)) return options.isSpider() || options.isSettings() || options.isLoginState();
        if (key.startsWith("login_state_")) return options.isLoginState();
        if (key.startsWith("mpv_config_")) return options.isMpvConfig();
        if (isAppPref(key)) return options.isSettings();
        return options.isSpider();
    }

    static boolean isWebHomeExtensionPref(String key) {
        return PREF_WEB_HOME_EXTENSION.equals(key) || key.startsWith("web_home_extension_") || key.startsWith("web_home_ext_enabled_");
    }

    /** Complete portable preference classification, without changing legacy one-key filters. */
    public static String webDavPreferenceOwner(String key) {
        if (key == null || isDeviceLocalPref(key)) return null;
        if (isWebHomeExtensionPref(key) || key.startsWith("cache_")) return "webHome";
        if (key.startsWith("config_")) return "config";
        if ("keyword".equals(key) || "hot".equals(key) || key.startsWith("hot_")) return "search";
        if (key.equals("git_cloud_accounts") || key.startsWith("login_state_")) return "loginState";
        if (key.startsWith("mpv_config_")) return "mpvConfig";
        if (isAppPref(key) || key.startsWith("playback_experiment_")
                || key.equals("perf_exo_single_rate_rescue_enabled_v1")) return "settings";
        return "spider";
    }

    private static boolean isAppPref(String key) {
        return key.startsWith("subtitle_service_") || key.startsWith("subtitle_translation_") || key.equals("subtitle_search_token")
                || APP_PREFS.contains(key)
                // 三个 update_github_proxy* 是已废弃的旧键，但必须继续随「设置」备份走：
                // 从旧版备份恢复时它们要落盘，Setting.migrateLegacyGithubProxy() 才会触发
                // 并把用户当年的代理选择迁到 github_proxy。剔掉它们等于把那个选择丢弃而非迁移。
                || Set.of("update_source", "update_github_proxy", "update_github_proxy_url", "update_github_proxy_mode", "update_oci_mirror", "update_oci_mirror_url").contains(key)
                // 模块开关按前缀走：新模块（如 vlc/python）不用再回来补清单，漏一个就等于
                // 「只同步设置」时那个模块的开关状态丢掉、落到 spider 桶里。
                || key.startsWith("module_enabled_") || key.startsWith("profile_tile_mode_")
                || key.startsWith("danmaku_") || key.startsWith("playback_performance_") || key.startsWith("perf_exo_") || key.startsWith("perf_mpv_") || key.startsWith("perf_ijk_") || key.startsWith("perf_kernel_");
    }

    private static void restorePrefers(Map<String, ?> values, boolean clear, boolean preserveMissingWebHomePrefs,
                                       Map<String, String> types) {
        Map<String, Object> preserved = new HashMap<>();
        if (clear) {
            for (Map.Entry<String, ?> entry : Prefers.getPrefers().getAll().entrySet()) {
                // 设备本地凭据不在备份里（旧备份里若有也是别台设备的密文）：
                // 整表替换不能清掉本机 token，更不能用备份里的覆盖它。
                if (isDeviceLocalPref(entry.getKey())) preserved.put(entry.getKey(), entry.getValue());
                else if (preserveMissingWebHomePrefs && isWebHomeExtensionPref(entry.getKey())
                        && !values.containsKey(entry.getKey())) preserved.put(entry.getKey(), entry.getValue());
            }
        }
        Map<String, Object> restored = new LinkedHashMap<>();
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            if (!isDeviceLocalPref(entry.getKey())) restored.put(entry.getKey(), entry.getValue());
        }
        // ai_config 的 BYOK key 是设备本地密文：备份里已被剥离（旧备份里是
        // 别台设备的密文），恢复只能保留本机现值，绝不能覆盖。整表替换且
        // 备份未包含 ai_config 时也不能把本机 key 清掉。
        Object localAiConfig = Prefers.getPrefers().getAll().get(PREF_AI_CONFIG);
        if (restored.containsKey(PREF_AI_CONFIG)) {
            Object merged = mergePrefValuePreservingDeviceLocal(
                    PREF_AI_CONFIG, restored.get(PREF_AI_CONFIG), localAiConfig);
            if (merged == null) restored.remove(PREF_AI_CONFIG);
            else restored.put(PREF_AI_CONFIG, merged);
        } else if (clear && !aiConfigApiKey(localAiConfig).isEmpty()) {
            restored.put(PREF_AI_CONFIG,
                    mergePrefValuePreservingDeviceLocal(PREF_AI_CONFIG, null, localAiConfig));
        }
        SharedPreferences.Editor editor = Prefers.getPrefers().edit();
        if (clear) editor.clear();
        if (containsPlaybackPerformanceProfile(restored)) {
            editor.remove("playback_performance_profile_auto_light_v1");
        }
        putPrefers(editor, preserved, null);
        putPrefers(editor, restored, types);
        editor.commit();
        HlsRuleConfig.invalidate();
    }

    private static void clearMpvConfigPreferences() {
        SharedPreferences preferences = Prefers.getPrefers();
        SharedPreferences.Editor editor = preferences.edit();
        boolean changed = false;
        for (String key : preferences.getAll().keySet()) {
            if (key.startsWith("mpv_config_")) {
                editor.remove(key);
                changed = true;
            }
        }
        if (changed) editor.commit();
    }

    private static boolean containsPlaybackPerformanceProfile(
            Map<String, ?> values) {
        return values.containsKey("playback_performance_profile")
                || values.containsKey("perf_exo_profile")
                || values.containsKey("perf_mpv_profile")
                || values.containsKey("perf_ijk_profile");
    }

    /** 捕获时记录数值键的原始类型，供恢复时保真写回（见 prefersTypes 字段）。 */
    static Map<String, String> capturePrefTypes(Map<String, ?> values) {
        Map<String, String> types = new LinkedHashMap<>();
        if (values != null) {
            for (Map.Entry<String, ?> entry : values.entrySet()) {
                Object value = entry.getValue();
                if (value instanceof Long) types.put(entry.getKey(), "long");
                else if (value instanceof Integer) types.put(entry.getKey(), "int");
                else if (value instanceof Float) types.put(entry.getKey(), "float");
            }
        }
        return types;
    }

    /**
     * 恢复一个 JSON 数字时该写回的类型。优先用备份里记录的原始类型；旧备份
     * 没有记录时，已知以 long 存的键（缓存上限 0=不限、时间戳、累计字节）
     * 即使是小值也写 long，其余超 int 范围写 long、带小数点写 float。
     * 写错类型不是无害的：Prefers.getLong 读到 int 抛 ClassCast 被吞成默认值。
     */
    static String prefNumberType(String key, Number number, Map<String, String> types) {
        String recorded = types == null ? null : types.get(key);
        if ("long".equals(recorded) || "int".equals(recorded) || "float".equals(recorded)) return recorded;
        if (number instanceof Long) return "long";
        if (number instanceof Integer) return "int";
        if (number instanceof Float) return "float";
        String text = number.toString();
        if (text.contains(".") || text.contains("e") || text.contains("E")) return "float";
        if (isKnownLongPref(key)) return "long";
        long value = number.longValue();
        return value > Integer.MAX_VALUE || value < Integer.MIN_VALUE ? "long" : "int";
    }

    private static boolean isKnownLongPref(String key) {
        return key != null && (key.startsWith("cache_mgmt_limit_")
                || key.equals("cache_mgmt_total_limit_bytes")
                || key.equals("cache_mgmt_last_auto_ms")
                || key.equals("cache_mgmt_last_limit_ms")
                || key.equals("cache_mgmt_total_blocked_bytes"));
    }

    private static void putPrefers(SharedPreferences.Editor editor, Map<String, ?> values,
                                   Map<String, String> types) {
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof String) editor.putString(entry.getKey(), (String) value);
            else if (value instanceof Boolean) editor.putBoolean(entry.getKey(), (Boolean) value);
            else if (value instanceof Number) {
                Number number = (Number) value;
                switch (prefNumberType(entry.getKey(), number, types)) {
                    case "long" -> editor.putLong(entry.getKey(), number.longValue());
                    case "float" -> editor.putFloat(entry.getKey(), number.floatValue());
                    default -> editor.putInt(entry.getKey(), number.intValue());
                }
            }
            else if (value instanceof java.util.Collection) {
                // SharedPreferences 的 StringSet 在 JSON 里是数组，恢复时此前被静默丢弃
                // （如播放性能的 per-kernel override 集合）。数组只可能来自 StringSet。
                java.util.Set<String> strings = new java.util.LinkedHashSet<>();
                for (Object item : (java.util.Collection<?>) value) if (item instanceof String) strings.add((String) item);
                editor.putStringSet(entry.getKey(), strings);
            }
        }
    }

    // C1ScreenActivity 用 getPreferences(MODE_PRIVATE)，文件名为其 local class name；
    // UiStyleSwitchView/PlaybackPanelTheme 读的也是这两个名字（新名优先、旧名兜底）。
    private static final String[] C1_PREF_FILES = {"flutter.C1ScreenActivity", "C1ScreenActivity"};

    private static final Set<String> C1_PREF_KEYS = Set.of(
            "home_theme_id", "merged_theme_id", "global_theme_id",
            "bottom_nav_style", "bottom_nav_presets", "ui_style", "theme_color_history",
            "theme_condition_rules", "live_theme_state");

    static boolean isC1PrefKey(String key) {
        return key != null && (C1_PREF_KEYS.contains(key) || key.startsWith("theme_editor_draft_"));
    }

    static Map<String, Object> filterC1Prefs(Map<String, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (source != null) {
            for (Map.Entry<String, ?> entry : source.entrySet()) {
                if (entry.getValue() != null && isC1PrefKey(entry.getKey())) result.put(entry.getKey(), entry.getValue());
            }
        }
        return result;
    }

    private static Map<String, Object> captureC1Prefs() {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            // 旧名先读、新名后读覆盖：与读取侧「新名优先」一致。
            for (int i = C1_PREF_FILES.length - 1; i >= 0; i--) {
                result.putAll(filterC1Prefs(App.get()
                        .getSharedPreferences(C1_PREF_FILES[i], android.content.Context.MODE_PRIVATE).getAll()));
            }
        } catch (Throwable ignored) {
            // 拿不到 C1 私有 prefs 时退回旧行为（不带这部分），不能让整份备份失败。
            // 返回 null 而不是空表：空表在恢复侧表示「备份时确实没有外观
            // 状态、恢复后也应清空」，捕获失败绝不能冒充空表清掉现状。
            return null;
        }
        return result;
    }

    /**
     * 外观恢复代次键（存在 C1 私有 prefs 里，不进备份捕获清单）：
     * 恢复把主题 id/界面风格/底栏选择等写回 prefs 时，活着的
     * Flutter isolate 里 notifier 还是恢复前的值，不重启不生效，
     * 且旧状态下一次写入（如底栏胜负被主题声明清掉时持久化旧
     * 选择）会把恢复值覆盖回去。每次恢复递增代次，Dart 侧在
     * 路由切换/回前台时比对，变了就整组重读（main.dart
     * _checkAppearanceRestore）。C1ScreenActivity 的
     * getAppearanceRestoreGeneration 读同一键。
     */
    public static final String APPEARANCE_RESTORE_GENERATION =
            "appearance_restore_generation";

    private void restoreC1Prefs() {
        // 旧备份没有 c1Prefs 字段（null）：保持现状不动，不能把
        // 用户当前风格/主题 id 清掉。字段存在但某键缺失则表示
        // 备份时该项就是默认/未选，恢复必须清掉现值，否则恢复
        // 完还是恢复前的主题/底栏，等于没恢复这一项。
        if (c1Prefs == null) return;
        Map<String, Object> values = filterC1Prefs(getC1Prefs());
        try {
            // 新旧两个 prefs 文件都整组替换：读取侧新名优先、旧名
            // 兜底（UiStyleSwitchView），只清新名会让旧名里的旧值
            // 在键被删后复活。草稿同理整组替换。
            for (String file : C1_PREF_FILES) {
                SharedPreferences prefs = App.get().getSharedPreferences(
                        file, android.content.Context.MODE_PRIVATE);
                SharedPreferences.Editor editor = prefs.edit();
                for (String key : prefs.getAll().keySet()) {
                    if (isC1PrefKey(key) && !values.containsKey(key)) {
                        editor.remove(key);
                    }
                }
                putPrefers(editor, values, getC1PrefsTypes());
                editor.commit();
            }
        } catch (Throwable ignored) {
            // 同 capture：这部分恢复失败不拖垮整份恢复。
        }
    }

    /** 递增外观恢复代次，通知活着的 Flutter isolate 整组重读。 */
    private static void bumpAppearanceRestoreGeneration() {
        try {
            SharedPreferences prefs = App.get().getSharedPreferences(
                    C1_PREF_FILES[0], android.content.Context.MODE_PRIVATE);
            long next = prefs.getLong(APPEARANCE_RESTORE_GENERATION, 0L) + 1L;
            prefs.edit().putLong(APPEARANCE_RESTORE_GENERATION, next).commit();
        } catch (Throwable ignored) {
            // 代次写不进去时退回旧行为（重启生效），不拖垮恢复。
        }
    }

    public static void refreshWebHomeExtensions() {
        WebHomeExtensionRegistry.get().clear();
        HomeWebController.requestExtensionReload();
    }

    public int getWebHomeExtensionPreferenceCount() {
        int count = 0;
        for (String key : getPrefers().keySet()) if (isWebHomeExtensionPref(key)) count++;
        return count;
    }

    public int getWebHomeExtensionSourceCount() {
        Object value = getPrefers().get(PREF_WEB_HOME_EXTENSION_SOURCES);
        if (!(value instanceof String) || ((String) value).isEmpty()) return 0;
        try {
            JsonElement element = new Gson().fromJson((String) value, JsonElement.class);
            return element != null && element.isJsonArray() ? element.getAsJsonArray().size() : 0;
        } catch (Throwable e) {
            return 0;
        }
    }

    public List<Site> getSite() {
        return site == null ? Collections.emptyList() : site;
    }

    public void setSite(List<Site> site) {
        this.site = site;
    }

    public List<Live> getLive() {
        return live == null ? Collections.emptyList() : live;
    }

    public void setLive(List<Live> live) {
        this.live = live;
    }

    public List<Keep> getKeep() {
        return keep == null ? Collections.emptyList() : keep;
    }

    public void setKeep(List<Keep> keep) {
        this.keep = keep;
    }

    public List<Want> getWant() {
        if (want == null) return Collections.emptyList();
        List<Want> result = new ArrayList<>();
        for (Want item : want) if (item != null && item.getKey() != null) result.add(item);
        return result;
    }

    public void setWant(List<Want> want) {
        this.want = want;
    }

    /** 备份里带了想看清单字段（哪怕为空）；旧备份没有，恢复时保留现状。 */
    public boolean hasWantPayload() {
        return want != null;
    }

    public List<Config> getConfig() {
        return config == null ? Collections.emptyList() : config;
    }

    public void setConfig(List<Config> config) {
        this.config = config;
    }

    public List<History> getHistory() {
        return history == null ? Collections.emptyList() : history;
    }

    public void setHistory(List<History> history) {
        this.history = history;
    }

    public List<TmdbSeasonProgress> getTmdbSeasonProgress() {
        return tmdbSeasonProgress == null ? Collections.emptyList() : tmdbSeasonProgress;
    }

    public void setTmdbSeasonProgress(List<TmdbSeasonProgress> progress) {
        this.tmdbSeasonProgress = progress;
    }

    public List<Following> getFollowing() {
        return following == null ? Collections.emptyList() : following;
    }

    public void setFollowing(List<Following> following) {
        this.following = following;
    }

    public List<FollowingSource> getFollowingSource() {
        return followingSource == null ? Collections.emptyList() : followingSource;
    }

    public void setFollowingSource(List<FollowingSource> followingSource) {
        this.followingSource = followingSource;
    }

    public Integer getFollowingSchemaVersion() {
        return followingSchemaVersion;
    }

    public void setFollowingSchemaVersion(Integer followingSchemaVersion) {
        this.followingSchemaVersion = followingSchemaVersion;
    }

    public boolean hasFollowingPayload() {
        return following != null && followingSchemaVersion != null && followingSchemaVersion > 0;
    }

    public List<Track> getTrack() {
        return track == null ? Collections.emptyList() : track;
    }

    public void setTrack(List<Track> track) {
        this.track = track;
    }

    public List<Device> getDevice() {
        return device == null ? Collections.emptyList() : device;
    }

    public void setDevice(List<Device> device) {
        this.device = device;
    }

    public Map<String, ?> getPrefers() {
        return prefers == null ? new HashMap<>() : prefers;
    }

    public Map<String, ?> getC1Prefs() {
        return c1Prefs == null ? Collections.emptyMap() : c1Prefs;
    }

    public void setC1Prefs(Map<String, ?> c1Prefs) {
        this.c1Prefs = c1Prefs;
        this.c1PrefsTypes = capturePrefTypes(c1Prefs);
    }

    public void setPrefers(Map<String, ?> prefers) {
        this.prefers = prefers;
        this.prefersTypes = capturePrefTypes(prefers);
    }

    public Map<String, String> getPrefersTypes() {
        return prefersTypes == null ? Collections.emptyMap() : prefersTypes;
    }

    public Map<String, String> getC1PrefsTypes() {
        return c1PrefsTypes == null ? Collections.emptyMap() : c1PrefsTypes;
    }

    @NonNull
    @Override
    public String toString() {
        return App.gson().toJson(this);
    }
}
