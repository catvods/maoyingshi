package com.github.maoyingshi.osc.tv.following;

import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Prefers;
import com.github.maoyingshi.osc.tv.BuildConfig;
import com.github.maoyingshi.osc.tv.bean.History;
import com.github.maoyingshi.osc.tv.setting.Setting;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Trakt account sync with user-supplied API credentials (device-local only,
 * see Backup.isDeviceLocalPref: every trakt_ key stays off backups/sync).
 * Device-code authorization, offline watched queue, 85% auto mark-watched.
 * Implemented from the public Trakt API documentation.
 */
public final class TraktSync {

    private static final String API = "https://api.trakt.tv";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "trakt-sync");
        t.setDaemon(true);
        return t;
    });
    private static volatile boolean polling;

    private TraktSync() {
    }

    public static String clientSecret() {
        try {
            return Prefers.getString("trakt_client_secret", "").trim();
        } catch (Throwable e) {
            return "";
        }
    }

    public static void putCredentials(String clientId, String clientSecret) {
        if (clientId != null && !clientId.trim().isEmpty()) Setting.putTraktClientId(clientId);
        if (clientSecret != null && !clientSecret.trim().isEmpty()) {
            Prefers.put("trakt_client_secret", clientSecret.trim());
        }
    }

    public static boolean hasCredentials() {
        return !Setting.getTraktClientId().isEmpty() && !clientSecret().isEmpty();
    }

    public static boolean isAuthorized() {
        try {
            return !Prefers.getString("trakt_access_token", "").isEmpty();
        } catch (Throwable e) {
            return false;
        }
    }

    public static String username() {
        try {
            return Prefers.getString("trakt_username", "");
        } catch (Throwable e) {
            return "";
        }
    }

    public static void disconnect() {
        Prefers.remove("trakt_access_token");
        Prefers.remove("trakt_refresh_token");
        Prefers.remove("trakt_token_expiry");
        Prefers.remove("trakt_username");
    }

    /** Starts device-code flow; returns "user_code|verification_url" or throws. */
    public static String startDeviceAuth() throws IOException {
        if (!hasCredentials()) throw new IOException("Trakt Client ID/Secret not configured");
        JsonObject body = new JsonObject();
        body.addProperty("client_id", Setting.getTraktClientId());
        JsonObject resp = postJson(API + "/oauth/device/code", body, false);
        String deviceCode = str(resp, "device_code");
        String userCode = str(resp, "user_code");
        String url = str(resp, "verification_url");
        int interval = Math.max(1, integer(resp, "interval"));
        int expiresIn = Math.max(interval, integer(resp, "expires_in"));
        if (deviceCode.isEmpty() || userCode.isEmpty()) throw new IOException("Trakt device code unavailable");
        pollDeviceToken(deviceCode, interval, expiresIn);
        return userCode + "|" + (url.isEmpty() ? "https://trakt.tv/activate" : url);
    }

    private static void pollDeviceToken(String deviceCode, int intervalSec, int expiresInSec) {
        if (polling) return;
        polling = true;
        EXECUTOR.execute(() -> {
            try {
                long deadline = System.currentTimeMillis() + expiresInSec * 1000L;
                while (System.currentTimeMillis() < deadline) {
                    Thread.sleep(intervalSec * 1000L);
                    JsonObject body = new JsonObject();
                    body.addProperty("code", deviceCode);
                    body.addProperty("client_id", Setting.getTraktClientId());
                    body.addProperty("client_secret", clientSecret());
                    int[] code = {0};
                    JsonObject resp = postJson(API + "/oauth/device/token", body, false, code);
                    if (code[0] == 200 && resp != null) {
                        saveTokens(resp);
                        fetchUsername();
                        flushQueueAsync();
                        return;
                    }
                    if (code[0] == 400 || code[0] == 429) continue; // pending / slow down
                    return; // 404/409/410/418: give up, user can retry
                }
            } catch (Exception ignored) {
            } finally {
                polling = false;
            }
        });
    }

    private static void saveTokens(JsonObject resp) {
        Prefers.put("trakt_access_token", str(resp, "access_token"));
        Prefers.put("trakt_refresh_token", str(resp, "refresh_token"));
        long created = longVal(resp, "created_at");
        long expires = longVal(resp, "expires_in");
        long expiryMs = created > 0 && expires > 0
                ? (created + expires) * 1000L
                : System.currentTimeMillis() + Math.max(0, expires) * 1000L;
        Prefers.put("trakt_token_expiry", String.valueOf(expiryMs));
    }

    private static boolean refreshToken() {
        String refresh = Prefers.getString("trakt_refresh_token", "");
        if (refresh.isEmpty() || !hasCredentials()) return false;
        try {
            JsonObject body = new JsonObject();
            body.addProperty("refresh_token", refresh);
            body.addProperty("client_id", Setting.getTraktClientId());
            body.addProperty("client_secret", clientSecret());
            body.addProperty("redirect_uri", "urn:ietf:wg:oauth:2.0:oob");
            body.addProperty("grant_type", "refresh_token");
            JsonObject resp = postJson(API + "/oauth/token", body, false);
            if (resp == null || str(resp, "access_token").isEmpty()) return false;
            saveTokens(resp);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Valid access token or "" (refreshes when near expiry). Blocking; call off-main. */
    public static String accessToken() {
        String token = Prefers.getString("trakt_access_token", "");
        if (token.isEmpty()) return "";
        long expiry = 0;
        try {
            expiry = Long.parseLong(Prefers.getString("trakt_token_expiry", "0"));
        } catch (NumberFormatException ignored) {
        }
        if (expiry > 0 && System.currentTimeMillis() > expiry - 60_000L) {
            if (refreshToken()) return Prefers.getString("trakt_access_token", "");
        }
        return token;
    }

    private static void fetchUsername() {
        try {
            String token = accessToken();
            if (token.isEmpty()) return;
            Request request = authed(new Request.Builder().url(API + "/users/me"), token).build();
            try (Response response = OkHttp.client(15_000).newCall(request).execute()) {
                if (!response.isSuccessful() || response.body() == null) return;
                JsonObject me = JsonParser.parseString(response.body().string()).getAsJsonObject();
                String name = str(me, "username");
                if (!name.isEmpty()) Prefers.put("trakt_username", name);
            }
        } catch (Exception ignored) {
        }
    }

    private static Request.Builder authed(Request.Builder builder, String token) {
        return builder.header("Content-Type", "application/json")
                .header("User-Agent", "WebHTV/" + BuildConfig.VERSION_NAME)
                .header("trakt-api-version", "2")
                .header("trakt-api-key", Setting.getTraktClientId())
                .header("Authorization", "Bearer " + token);
    }

    private static JsonObject postJson(String url, JsonObject body, boolean auth) throws IOException {
        return postJson(url, body, auth, null);
    }

    private static JsonObject postJson(String url, JsonObject body, boolean auth, int[] codeOut) throws IOException {
        Request.Builder builder = new Request.Builder().url(url)
                .post(RequestBody.create(body.toString(), JSON));
        if (auth) {
            String token = accessToken();
            if (token.isEmpty()) throw new IOException("Trakt not authorized");
            authed(builder, token);
        } else {
            builder.header("Content-Type", "application/json")
                    .header("User-Agent", "WebHTV/" + BuildConfig.VERSION_NAME);
        }
        try (Response response = OkHttp.client(15_000).newCall(builder.build()).execute()) {
            if (codeOut != null) codeOut[0] = response.code();
            String text = response.body() == null ? "" : response.body().string();
            if (!response.isSuccessful()) {
                if (codeOut != null) return null;
                throw new IOException("Trakt HTTP " + response.code());
            }
            if (text.isEmpty()) return new JsonObject();
            JsonElement el = JsonParser.parseString(text);
            return el.isJsonObject() ? el.getAsJsonObject() : new JsonObject();
        }
    }

    // ---- watched marking + offline queue ----

    /** 85% watched with a TMDB identity: enqueue once, flush when authorized. */
    public static void maybeMarkWatched(History history) {
        try {
            if (history == null || history.getTmdbId() <= 0) return;
            long duration = history.getDuration();
            long position = history.getPosition();
            if (duration <= 0 || position * 100 < duration * 85) return;
            boolean movie = "movie".equalsIgnoreCase(history.getMediaType())
                    || history.getTmdbEpisodeNumber() <= 0;
            int season = history.getTmdbSeasonNumber();
            int episode = history.getTmdbEpisodeNumber();
            if (!movie && (season < 0 || episode <= 0)) return;
            String key = history.getTmdbId() + "|" + (movie ? "movie" : season + "x" + episode);
            synchronized (TraktSync.class) {
                List<String> marked = readList("trakt_marked");
                if (marked.contains(key)) return;
                List<String> queue = readList("trakt_pending_queue");
                if (!queue.contains(key)) {
                    queue.add(key);
                    writeList("trakt_pending_queue", queue);
                }
            }
            flushQueueAsync();
        } catch (Exception ignored) {
        }
    }

    public static void flushQueueAsync() {
        EXECUTOR.execute(TraktSync::flushQueue);
    }

    private static void flushQueue() {
        List<String> queue;
        synchronized (TraktSync.class) {
            queue = readList("trakt_pending_queue");
        }
        if (queue.isEmpty() || !isAuthorized() || !hasCredentials()) return;
        List<String> done = new ArrayList<>();
        for (String key : queue) {
            try {
                postJson(API + "/sync/history", historyBody(key), true);
                done.add(key);
            } catch (IOException e) {
                break; // offline / auth issue: keep the rest queued
            }
        }
        if (done.isEmpty()) return;
        synchronized (TraktSync.class) {
            List<String> pending = readList("trakt_pending_queue");
            pending.removeAll(done);
            writeList("trakt_pending_queue", pending);
            List<String> marked = readList("trakt_marked");
            for (String key : done) if (!marked.contains(key)) marked.add(key);
            while (marked.size() > 2000) marked.remove(0);
            writeList("trakt_marked", marked);
        }
    }

    static JsonObject historyBody(String key) {
        String[] parts = key.split("\\|", 2);
        int tmdbId = Integer.parseInt(parts[0]);
        JsonObject ids = new JsonObject();
        ids.addProperty("tmdb", tmdbId);
        JsonObject item = new JsonObject();
        item.add("ids", ids);
        JsonObject body = new JsonObject();
        JsonArray items = new JsonArray();
        if (parts.length > 1 && !"movie".equals(parts[1])) {
            String[] se = parts[1].split("x", 2);
            JsonObject ep = new JsonObject();
            ep.addProperty("number", Integer.parseInt(se[1]));
            JsonArray episodes = new JsonArray();
            episodes.add(ep);
            JsonObject season = new JsonObject();
            season.addProperty("number", Integer.parseInt(se[0]));
            season.add("episodes", episodes);
            JsonArray seasons = new JsonArray();
            seasons.add(season);
            item.add("seasons", seasons);
            items.add(item);
            body.add("shows", items);
        } else {
            items.add(item);
            body.add("movies", items);
        }
        return body;
    }

    private static List<String> readList(String prefKey) {
        List<String> out = new ArrayList<>();
        String raw = Prefers.getString(prefKey, "");
        if (raw.isEmpty()) return out;
        try {
            JsonElement el = JsonParser.parseString(raw);
            if (el.isJsonArray()) for (JsonElement e : el.getAsJsonArray()) out.add(e.getAsString());
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void writeList(String prefKey, List<String> values) {
        JsonArray array = new JsonArray();
        for (String v : values) array.add(v);
        Prefers.put(prefKey, array.toString());
    }

    private static String str(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return "";
        return obj.get(key).getAsString();
    }

    private static int integer(JsonObject obj, String key) {
        return obj == null || !obj.has(key) || obj.get(key).isJsonNull() ? 0 : obj.get(key).getAsInt();
    }

    private static long longVal(JsonObject obj, String key) {
        return obj == null || !obj.has(key) || obj.get(key).isJsonNull() ? 0 : obj.get(key).getAsLong();
    }
}
