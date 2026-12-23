package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;

import com.fongmi.vodplus.module.content.ContentHost;
import com.github.maoyingshi.osc.tv.ui.activity.VideoActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;

/** ContentHost：当前内容条目与队列，进度经模块隔离存储。 */
public final class VpContentHost implements ContentHost {

    private final Activity activity;
    private final VpRuntime.Loaded loaded;
    private final String handlerId;
    private final JSONObject item;

    VpContentHost(Activity activity, VpRuntime.Loaded loaded, String handlerId, JSONObject item) {
        this.activity = activity;
        this.loaded = loaded;
        this.handlerId = handlerId == null ? "" : handlerId;
        this.item = item == null ? new JSONObject() : item;
    }

    @Override public String handler() { return handlerId; }
    @Override public String route() {
        for (VpManifest.HandlerDecl h : loaded.record.manifest.handlers) {
            if (handlerId.equals(h.id)) return h.route;
        }
        return "";
    }
    @Override public String type() { return item.optString("type", ""); }
    @Override public String site() { return item.optString("site", ""); }
    @Override public String id() { return item.optString("id", ""); }
    @Override public String title() { return item.optString("title", ""); }
    @Override public String poster() { return item.optString("poster", ""); }
    @Override public JSONObject item() { return item; }
    @Override public JSONArray queue() { return item.optJSONArray("queue") == null ? new JSONArray() : item.optJSONArray("queue"); }
    @Override public JSONObject detail() { return item.optJSONObject("detail"); }

    @Override public JSONObject resolve(String episodeUrl) throws Exception {
        JSONObject out = new JSONObject();
        out.put("url", episodeUrl);
        out.put("extra", item.optString("extra", ""));
        out.put("mime", item.optString("mime", ""));
        return out;
    }

    @Override public void saveProgress(String episodeId, long position, long duration) {
        loaded.environment.context().getSharedPreferences("content", 0).edit().putString("content_progress_" + id() + "_" + episodeId,
                position + "/" + duration).apply();
    }

    @Override public long progress(String episodeId) {
        String value = loaded.environment.context().getSharedPreferences("content", 0).getString("content_progress_" + id() + "_" + episodeId, "");
        int split = value.indexOf('/');
        if (split <= 0) return 0;
        try { return Long.parseLong(value.substring(0, split)); } catch (Exception e) { return 0; }
    }

    @Override public void openOriginal() {
        VideoActivity.start(activity, site(), id(), title(), poster());
    }

    @Override public boolean playMusic(String url, String title, String artist, String artwork,
                                       Map<String, String> headers) {
        VideoActivity.start(activity, url);
        return true;
    }
}
