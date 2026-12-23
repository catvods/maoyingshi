package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;
import android.content.Intent;

import com.github.maoyingshi.osc.tv.ui.activity.VideoActivity;

import org.json.JSONObject;

/** SDK11 内容处理器分发：vod_player 命中 handler 时打开模块内容页。 */
public final class VpContent {

    private VpContent() {}

    public static final class Match {
        public final VpRuntime.Loaded loaded;
        public final VpManifest.HandlerDecl handler;
        Match(VpRuntime.Loaded loaded, VpManifest.HandlerDecl handler) {
            this.loaded = loaded;
            this.handler = handler;
        }
    }

    /** 按 handler id / type 别名 / moduleId:handlerId 匹配已启用模块。 */
    public static Match match(String vodPlayer) {
        if (vodPlayer == null || vodPlayer.isEmpty()) return null;
        String moduleId = null;
        String id = vodPlayer;
        int split = vodPlayer.indexOf(':');
        if (split > 0) { moduleId = vodPlayer.substring(0, split); id = vodPlayer.substring(split + 1); }
        for (VpRuntime.Loaded loaded : VpRuntime.get().enabledModules()) {
            if (moduleId != null && !moduleId.equals(loaded.record.id)) continue;
            for (VpManifest.HandlerDecl handler : loaded.record.manifest.handlers) {
                if (id.equals(handler.id)) return new Match(loaded, handler);
            }
        }
        for (VpRuntime.Loaded loaded : VpRuntime.get().enabledModules()) {
            if (moduleId != null && !moduleId.equals(loaded.record.id)) continue;
            for (VpManifest.HandlerDecl handler : loaded.record.manifest.handlers) {
                if (handler.types.contains(vodPlayer)) return new Match(loaded, handler);
            }
        }
        return null;
    }

    public static boolean open(Activity activity, JSONObject item) {
        if (item == null) return false;
        String handler = item.optString("handler", item.optString("vod_player", ""));
        if (!handler.isEmpty()) return openHandler(activity, handler, item);
        return false;
    }

    public static boolean openHandler(Activity activity, String handlerId, JSONObject item) {
        Match match = match(handlerId);
        if (match == null) return false;
        Intent intent = new Intent(activity, VpPageActivity.class);
        intent.putExtra("vp_module", match.loaded.record.id);
        intent.putExtra("vp_route", match.handler.route);
        intent.putExtra("vp_instance", item == null ? "" : item.optString("id", ""));
        intent.putExtra("vp_sheet", false);
        if (item != null) intent.putExtra("vp_selection", item.toString());
        intent.putExtra("vp_content_handler", match.handler.id);
        activity.startActivity(intent);
        return true;
    }

    /** 详情播放分发入口：playerContent 结果带 vod_player 时调用。 */
    public static boolean dispatchPlayer(Activity activity, String siteKey, String vodId, String title,
                                         String poster, JSONObject playerResult) {
        if (playerResult == null) return false;
        String handler = playerResult.optString("vod_player", "");
        if (handler.isEmpty() || match(handler) == null) return false;
        JSONObject item = new JSONObject();
        try {
            item.put("site", siteKey);
            item.put("id", vodId);
            item.put("title", title);
            item.put("poster", poster);
            item.put("handler", handler);
            item.put("extra", playerResult.optString("vod_extra", ""));
            item.put("mime", playerResult.optString("vod_mime", ""));
            item.put("url", playerResult.optString("url", ""));
        } catch (Exception ignored) {}
        return openHandler(activity, handler, item);
    }
}
