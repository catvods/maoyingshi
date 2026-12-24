package com.github.maoyingshi.osc.tv.following;

import com.google.gson.JsonObject;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TraktSyncTest {

    @Test
    public void movieHistoryBody() {
        JsonObject body = TraktSync.historyBody("123|movie");
        assertTrue(body.has("movies"));
        assertEquals(123, body.getAsJsonArray("movies").get(0).getAsJsonObject()
                .getAsJsonObject("ids").get("tmdb").getAsInt());
    }

    @Test
    public void showMissingEpisodeIsNotMarkedAsMovie() {
        assertNull(TraktSync.watchedKey(42, "tv", 1, 0));
        assertNull(TraktSync.watchedKey(42, "tv", -1, 5));
        assertNull(TraktSync.watchedKey(42, "", 0, 0));
        assertEquals("42|0x1", TraktSync.watchedKey(42, "tv", 0, 1));
        assertEquals("42|2x5", TraktSync.watchedKey(42, "tv", 2, 5));
        assertEquals("123|movie", TraktSync.watchedKey(123, "movie", -1, 0));
    }

    @Test
    public void invalidQueueKeysAreDropped() {
        assertNull(TraktSync.historyBody("42|"));
        assertNull(TraktSync.historyBody("42|tv"));
        assertNull(TraktSync.historyBody("42|-1x5"));
        assertNull(TraktSync.historyBody("42|2x0"));
        assertNull(TraktSync.historyBody("x|movie"));
        assertNull(TraktSync.historyBody(null));
    }

    @Test
    public void episodeHistoryBody() {
        JsonObject body = TraktSync.historyBody("42|2x5");
        JsonObject show = body.getAsJsonArray("shows").get(0).getAsJsonObject();
        assertEquals(42, show.getAsJsonObject("ids").get("tmdb").getAsInt());
        JsonObject season = show.getAsJsonArray("seasons").get(0).getAsJsonObject();
        assertEquals(2, season.get("number").getAsInt());
        assertEquals(5, season.getAsJsonArray("episodes").get(0).getAsJsonObject()
                .get("number").getAsInt());
    }
}
