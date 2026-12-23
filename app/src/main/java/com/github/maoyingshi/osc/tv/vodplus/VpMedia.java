package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;

import com.fongmi.vodplus.module.media.ModuleEpisode;
import com.fongmi.vodplus.module.media.ModuleLine;
import com.fongmi.vodplus.module.media.ModuleMedia;
import com.github.maoyingshi.osc.tv.bean.Vod;
import com.github.maoyingshi.osc.tv.ui.activity.VideoActivity;
import com.github.maoyingshi.osc.tv.utils.Notify;

/** openMedia：模块构造的媒体转宿主 Vod 详情直开（线路/选集随详情缓存）。 */
public final class VpMedia {

    private VpMedia() {}

    public static void open(Activity activity, VpRuntime.Loaded loaded, ModuleMedia media) {
        if (media == null) return;
        Vod vod = new Vod();
        vod.setId(media.id);
        vod.setName(media.title);
        vod.setPic(media.poster);
        vod.setYear(media.year);
        vod.setContent(media.description);
        StringBuilder from = new StringBuilder();
        StringBuilder urls = new StringBuilder();
        if (media.lines != null) for (ModuleLine line : media.lines) {
            if (from.length() > 0) { from.append("$$$"); urls.append("$$$"); }
            from.append(line.name);
            boolean first = true;
            if (line.episodes != null) for (ModuleEpisode episode : line.episodes) {
                if (!first) urls.append('#');
                first = false;
                urls.append(episode.label).append('$').append(episode.resource);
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
}
