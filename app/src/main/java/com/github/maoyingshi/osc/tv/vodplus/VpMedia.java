package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;

import com.fongmi.vodplus.module.media.ModuleEpisode;
import com.fongmi.vodplus.module.media.ModuleLine;
import com.fongmi.vodplus.module.media.ModuleMedia;
import com.github.maoyingshi.osc.tv.bean.Vod;
import com.github.maoyingshi.osc.tv.ui.activity.VideoActivity;
import com.github.maoyingshi.osc.tv.utils.Notify;

import org.json.JSONArray;
import org.json.JSONObject;

/** openMedia：模块构造的媒体转宿主 Vod 详情直开（线路/选集随详情缓存）。 */
public final class VpMedia {

    private VpMedia() {}

    public static void open(Activity activity, VpRuntime.Loaded loaded, ModuleMedia media) {
        if (media == null) return;
        if (media.handler() != null && !media.handler().isEmpty()
                && VpContent.openHandler(activity, media.handler(), mediaToItem(media))) {
            return;
        }
        Vod vod = new Vod();
        vod.setId(media.id());
        vod.setName(media.title());
        vod.setPic(media.poster());
        vod.setYear(media.year());
        vod.setTypeName(media.type());
        vod.setDirector(media.director());
        vod.setActor(media.actors());
        vod.setContent(media.description());
        StringBuilder from = new StringBuilder();
        StringBuilder urls = new StringBuilder();
        if (media.lines() != null) for (ModuleLine line : media.lines()) {
            if (from.length() > 0) { from.append("$$$"); urls.append("$$$"); }
            from.append(line.name());
            boolean first = true;
            if (line.episodes() != null) for (ModuleEpisode episode : line.episodes()) {
                if (!first) urls.append('#');
                first = false;
                urls.append(episode.name()).append('$').append(episode.url());
            }
        }
        vod.setPlayFrom(from.toString());
        vod.setPlayUrl(urls.toString());
        vod.setFlags();
        try {
            VideoActivity.startDirectResolved(activity, vod);
        } catch (Throwable e) {
            Notify.show("打开媒体失败：" + e.getMessage());
        }
    }

    static JSONObject mediaToItem(ModuleMedia media) {
        JSONObject item = new JSONObject();
        try {
            item.put("id", media.id());
            item.put("title", media.title());
            item.put("poster", media.poster());
            item.put("type", media.type());
            item.put("handler", media.handler());
        } catch (Exception ignored) {}
        return item;
    }
}
