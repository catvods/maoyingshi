package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;

import com.fongmi.vodplus.module.content.ContentHost;
import com.fongmi.vodplus.module.content.MusicHost;
import com.github.maoyingshi.osc.tv.ui.activity.VideoActivity;

import org.json.JSONObject;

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

    @Override public JSONObject queue(int page, int size) {
        JSONObject out = new JSONObject();
        try { out.put("list", item.optJSONArray("queue") == null ? new org.json.JSONArray() : item.optJSONArray("queue")); }
        catch (Exception ignored) {}
        return out;
    }

    @Override public JSONObject detail() { return item.optJSONObject("detail"); }

    @Override public JSONObject resolve(String flag, String episodeUrl) throws Exception {
        JSONObject out = new JSONObject();
        out.put("url", episodeUrl);
        out.put("extra", item.optString("extra", ""));
        out.put("mime", item.optString("mime", ""));
        return out;
    }

    @Override public void saveProgress(long position) {
        loaded.environment.context().getSharedPreferences("content", 0).edit()
                .putLong("content_progress_" + id(), position).apply();
    }

    @Override public long progress() {
        return loaded.environment.context().getSharedPreferences("content", 0)
                .getLong("content_progress_" + id(), 0);
    }

    @Override public MusicHost music() {
        return new MusicHost() {
            @Override public boolean active() { return false; }
            @Override public boolean playing() { return false; }
            @Override public String title() { return ""; }
            @Override public String artist() { return ""; }
            @Override public String artwork() { return ""; }
            @Override public int index() { return 0; }
            @Override public long position() { return 0; }
            @Override public long duration() { return 0; }
            @Override public void toggle() {}
            @Override public void previous() {}
            @Override public void next() {}
            @Override public void seek(long position) {}
            @Override public void select(int index) {}
            @Override public void stop() {}
        };
    }

    @Override public void openOriginal() {
        VideoActivity.start(activity, site(), id(), title(), poster());
    }
}
