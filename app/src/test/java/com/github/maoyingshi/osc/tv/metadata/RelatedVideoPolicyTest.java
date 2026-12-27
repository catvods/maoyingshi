package com.github.maoyingshi.osc.tv.metadata;

import com.github.maoyingshi.osc.tv.bean.TmdbVideo;
import com.github.maoyingshi.osc.tv.metadata.MetadataFieldRules.*;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

public class RelatedVideoPolicyTest {
    private static TmdbVideo video(String key, String id) {
        JsonObject json = new JsonObject();
        json.addProperty("site", "YouTube");
        json.addProperty("key", key);
        json.addProperty("id", id);
        return TmdbVideo.from(json, TmdbVideo.Scope.TITLE, -1, -1);
    }

    @Test public void mergedTrailersHonorPreferenceAndDeduplicateByPlaybackKeyNotSourceId() {
        TmdbVideo trailer = video("sameKey", "mdblist");
        TmdbVideo extra = video("otherKey", "extra");
        List<TmdbVideo> nativeVideos = List.of(video("sameKey", "tmdb"), extra);
        Rule aggregate = new Rule(Mode.AGGREGATE, List.of(Origin.MDBLIST, Origin.TMDB));
        Rule priority = new Rule(Mode.PRIORITY, aggregate.order());
        assertEquals(List.of(trailer, extra), RelatedVideoPolicy.select(aggregate, nativeVideos, List.of(trailer)));
        assertEquals(List.of(trailer), RelatedVideoPolicy.select(priority, nativeVideos, List.of(trailer)));
        assertEquals(nativeVideos, RelatedVideoPolicy.select(priority, nativeVideos, List.of()));
        assertEquals(List.of(), RelatedVideoPolicy.select(new Rule(Mode.AGGREGATE, List.of()), nativeVideos, List.of(trailer)));
    }

    @Test public void normalizeIdentityKeepsVideoIdParamOnly() {
        assertEquals(RelatedVideoPolicy.normalizeIdentity("", "https://youtube.com/watch?v=abc&feature=x", ""),
                RelatedVideoPolicy.normalizeIdentity("", "https://youtube.com/watch?v=abc&t=3#frag", ""));
        org.junit.Assert.assertNotEquals(
                RelatedVideoPolicy.normalizeIdentity("", "https://youtube.com/watch?v=abc", ""),
                RelatedVideoPolicy.normalizeIdentity("", "https://youtube.com/watch?v=abd", ""));
        org.junit.Assert.assertNotEquals(
                RelatedVideoPolicy.normalizeIdentity("", "https://youtube.com/watch?v=AbC", ""),
                RelatedVideoPolicy.normalizeIdentity("", "https://youtube.com/watch?v=abc", ""));
    }
}
