package com.github.maoyingshi.osc.tv.lanmesh;

import com.github.maoyingshi.osc.tv.webdav.WebDavModule;
import com.github.maoyingshi.osc.tv.webdav.WebDavProtocolState;

import java.util.Locale;
import java.util.Set;

public final class LanMeshScope {
    private static final String[] BLOCKED_SEGMENTS = {
            "webdav-settings.enc", "lan-mesh-settings.enc", "lan-mesh-peers.json",
            "replica.enc", ".sync-lock", "git_cloud_token.key",
            "/no_backup/", "/databases/", "/code_cache/", "/cache/"
    };

    private LanMeshScope() {}

    public static boolean cacheAllowed(String key, WebDavModule owner) {
        try {
            LanMeshSettings.Options current = LanMeshSettings.get();
            return current.enabled && current.hasGroup() && !WebDavModule.isExcludedPrefKey(key)
                    && !com.github.maoyingshi.osc.tv.setting.Setting.isIncognito()
                    && (owner != WebDavModule.HISTORY || com.github.maoyingshi.osc.tv.playback.ViewingRecordSyncStore.isEnabled())
                    && accepts(key, owner, current.modules);
        } catch (RuntimeException unavailable) { return false; }
    }

    public static boolean accepts(String key, WebDavModule owner, Set<WebDavModule> selection) {
        if (selection == null || !WebDavProtocolState.validKey(key)) return false;
        // 旧版对端索引里可能还带着 ai_relay_token 的 SPIDER 条目：线格式层面认下，
        // 免得整轮局域网同步因一条已排除的旧条目被判非法；合并阶段 enables()
        // 为假会跳过它，不应用、不删除（见 WebDavModule.isExcludedPrefKey）。
        if (WebDavModule.isExcludedPrefKey(key)) return owner == WebDavModule.SPIDER && selection.contains(WebDavModule.SPIDER);
        if (!WebDavModule.enables(key, owner, selection)) return false;
        if (key.startsWith("file/")) {
            String lower = key.toLowerCase(Locale.ROOT);
            if (key.contains("\\") || lower.contains("..") || lower.contains("//") || lower.endsWith("/")) return false;
            for (String blocked : BLOCKED_SEGMENTS) {
                if (lower.contains(blocked)) return false;
            }
            return switch (owner) {
                case SPIDER -> key.startsWith("file/shared/") && !key.startsWith("file/shared/TV/CustomCsp/");
                case CONFIG -> key.startsWith("file/shared/TV/CustomCsp/");
                case LOGIN_STATE -> key.startsWith("file/login/");
                case MPV_CONFIG -> key.startsWith("file/mpv/");
                case WALLPAPER -> key.startsWith("file/wallpaper/");
                default -> false;
            };
        }
        if (key.startsWith("secret/gitToken/")) return owner == WebDavModule.LOGIN_STATE;
        if (key.startsWith("pref/")) return true;
        if (key.startsWith("relay/")) return owner == WebDavModule.REMOTE_RELAY;
        return switch (owner) {
            case CONFIG -> key.startsWith("db/config/") || key.startsWith("db/site/") || key.startsWith("db/live/");
            case HISTORY -> key.startsWith("db/history/");
            case KEEP -> key.startsWith("db/keep/");
            case TRACKS -> key.startsWith("db/track/");
            case DEVICES -> key.startsWith("db/device/");
            default -> false;
        };
    }
}
