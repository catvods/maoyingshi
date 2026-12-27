package com.github.maoyingshi.osc.tv.ui.helper;

import android.text.TextUtils;

import com.github.maoyingshi.osc.tv.bean.Episode;
import com.github.maoyingshi.osc.tv.bean.TmdbEpisode;

public final class EpisodeCardImagePolicy {

    private EpisodeCardImagePolicy() {
    }

    /**
     * 宽设备优先横向 backdrop，窄设备优先纵向海报；首选比例缺失时退到另一比例。
     */
    public static String fallbackFor(String wideFallback, String narrowFallback, boolean wide) {
        String preferred = wide ? wideFallback : narrowFallback;
        String alternate = wide ? narrowFallback : wideFallback;
        return TextUtils.isEmpty(preferred) ? alternate : preferred;
    }

    /**
     * 大卡剧照的集号叠加标签：优先 TMDB 集号，其次源集号，最后序号。
     * 标题里已有集号也照样叠——剧照区左上角的徽标是扫读锚点，
     * 海报裁切兜底时每集图面相近，更靠它区分。
     */
    public static String episodeBadge(Episode item, TmdbEpisode tmdbEpisode, int position) {
        int number = tmdbEpisode != null && tmdbEpisode.getNumber() > 0
                ? tmdbEpisode.getNumber()
                : item != null && item.getNumber() > 0 ? item.getNumber() : position + 1;
        return number > 0 ? "第" + number + "集" : "";
    }

    /**
     * 每集简介：TMDB overview 优先；没有时退源 desc，但 desc 只是
     * 集名缀（与标题相同/被标题包含）时不重复显示。实体已在
     * TmdbEpisode/Episode getter 解码，这里不二次处理。
     */
    public static String episodeOverview(Episode item, TmdbEpisode tmdbEpisode, String cardTitle) {
        if (tmdbEpisode != null && !TextUtils.isEmpty(tmdbEpisode.getOverview())) {
            return tmdbEpisode.getOverview();
        }
        if (item == null || TextUtils.isEmpty(item.getDesc())) return "";
        String desc = item.getDesc().trim();
        if (!TextUtils.isEmpty(cardTitle)
                && (cardTitle.contains(desc) || desc.equals(item.getName()))) return "";
        return desc;
    }

    /**
     * 共享海报/backdrop 兜底时的裁切种子：按集号在 3x3 取景网格里
     * 轮换焦点，同一张海报每集裁出不同区域，读作高光帧而非复制图。
     * 有专属 TMDB still 时不用种子（-1 = 原图 centerCrop）。
     */
    public static int cropSeed(Episode item, TmdbEpisode tmdbEpisode, int position,
                               boolean usingSharedFallback) {
        if (!usingSharedFallback) return -1;
        int number = tmdbEpisode != null && tmdbEpisode.getNumber() > 0
                ? tmdbEpisode.getNumber()
                : item != null && item.getNumber() > 0 ? item.getNumber() : position + 1;
        return Math.floorMod(number - 1, 9);
    }
}
