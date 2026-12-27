package com.github.maoyingshi.osc.tv.metadata;

import androidx.annotation.Nullable;
import com.github.maoyingshi.osc.tv.bean.TmdbVideo;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * TMDB + MDBList 相关视频（预告片/花絮）合并去重与来源优先级策略。
 * (The old Douban VideoItem merge had no caller and was removed.)
 */
public final class RelatedVideoPolicy {

    private RelatedVideoPolicy() {
    }

    public static List<TmdbVideo> forDisplay(List<TmdbVideo> tmdb, @Nullable DetailMetadata overlay) {
        // Master switch off: native videos as-is, VIDEOS rule not applied.
        if (!MetadataPreferences.isEnabled()) return tmdb == null ? List.of() : tmdb;
        return select(MetadataPreferences.fieldRules().rule(MetadataFieldRules.Field.VIDEOS),
                tmdb, overlay == null ? List.of() : overlay.videos());
    }

    static List<TmdbVideo> select(MetadataFieldRules.Rule rule, List<TmdbVideo> tmdb, List<TmdbVideo> mdb) {
        List<TmdbVideo> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (MetadataFieldRules.Origin source : rule.order()) {
            List<TmdbVideo> videos = switch (source) {
                case TMDB -> tmdb == null ? List.of() : tmdb;
                case MDBLIST -> mdb == null ? List.of() : mdb;
                default -> List.of();
            };
            for (TmdbVideo video : videos) if (video != null && seen.add(video.getIdentity())) result.add(video);
            if (!result.isEmpty() && rule.mode() == MetadataFieldRules.Mode.PRIORITY) break;
        }
        return List.copyOf(result);
    }

    public static String normalizeIdentity(@Nullable String identity, @Nullable String url, @Nullable String title) {
        if (identity != null && !identity.trim().isEmpty()) {
            return "id:" + identity.trim().toLowerCase(Locale.ROOT);
        }
        if (url != null && !url.trim().isEmpty()) {
            String u = url.trim();
            int h = u.indexOf('#');
            if (h > 0) u = u.substring(0, h);
            // Keep the v= video id: watch?v=a and watch?v=b are different
            // videos, while tracking params (feature/si/t) are not identity.
            int q = u.indexOf('?');
            if (q > 0) {
                String videoId = "";
                for (String param : u.substring(q + 1).split("&")) {
                    if (param.startsWith("v=")) { videoId = param.substring(2); break; }
                }
                // Host/path fold case; the v= id itself is case-sensitive.
                return "url:" + u.substring(0, q).toLowerCase(Locale.ROOT)
                        + (videoId.isEmpty() ? "" : "?v=" + videoId);
            }
            return "url:" + u.toLowerCase(Locale.ROOT);
        }
        if (title != null && !title.trim().isEmpty()) {
            return "title:" + title.trim().toLowerCase(Locale.ROOT);
        }
        return "";
    }
}
