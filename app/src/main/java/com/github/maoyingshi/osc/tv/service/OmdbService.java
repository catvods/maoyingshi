package com.github.maoyingshi.osc.tv.service;

import com.github.maoyingshi.osc.tv.metadata.DetailMetadata;
import com.github.maoyingshi.osc.tv.metadata.MetadataRatingParser;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * OMDb client with per-title in-flight dedup (no global lock serialising
 * unrelated titles), a bounded response body, and cache keys that hold only
 * a fingerprint of the API key, never the key itself.
 */
public final class OmdbService {
    private static final String BASE_URL = "https://www.omdbapi.com/";
    private static final int MAX_BODY_BYTES = 256 * 1024;
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS).build();
    private record Key(String url, String id, String keyFingerprint) {}
    private record Cached(JsonObject value, long until) {}
    private static final Map<Key, Cached> CACHE = new LinkedHashMap<>(16, .75f, true);
    private static final Map<Key, CompletableFuture<JsonObject>> IN_FLIGHT = new HashMap<>();
    private OmdbService() {}

    public static boolean validId(String id) { return id != null && id.matches("tt[0-9]{7,10}"); }
    public static boolean validKey(String key) { return key != null && key.matches("[A-Za-z0-9]{1,64}"); }

    public static Double rating(JsonObject json) {
        try {
            var element = json.get("imdbRating");
            if (element == null || !element.isJsonPrimitive()) return null;
            String raw = element.getAsString();
            if (!raw.matches("[0-9]+(?:[.][0-9]+)?")) return null;
            double value = Double.parseDouble(raw);
            return Double.isFinite(value) && value >= 0 && value <= 10 ? value : null;
        } catch (RuntimeException e) { return null; }
    }

    public static DetailMetadata.RatingResult ratings(JsonObject json) {
        return MetadataRatingParser.parseOmdb(json);
    }

    public static JsonObject fetch(String imdbId, String apiKey) throws IOException { return fetch(BASE_URL, imdbId, apiKey); }

    static JsonObject fetch(String baseUrl, String imdbId, String apiKey) throws IOException {
        if (baseUrl == null || baseUrl.isBlank() || !validId(imdbId) || !validKey(apiKey)) return null;
        throwIfInterrupted();
        Key key = new Key(baseUrl, imdbId, fingerprint(apiKey));
        CompletableFuture<JsonObject> existing;
        CompletableFuture<JsonObject> owned = null;
        synchronized (CACHE) {
            Cached cached = CACHE.get(key);
            if (cached != null && System.currentTimeMillis() < cached.until())
                return cached.value() == null ? null : cached.value().deepCopy();
            existing = IN_FLIGHT.get(key);
            if (existing == null) {
                owned = new CompletableFuture<>();
                IN_FLIGHT.put(key, owned);
            }
        }
        if (existing != null) {
            try {
                JsonObject joined = existing.get(7, TimeUnit.SECONDS);
                return joined == null ? null : joined.deepCopy();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CancellationException("OMDb request cancelled");
            } catch (Exception e) {
                return null;
            }
        }
        JsonObject json = null;
        boolean completed = false;
        try {
            HttpUrl parsed = HttpUrl.parse(baseUrl);
            if (parsed == null) throw new IllegalArgumentException("Invalid OMDb base URL");
            HttpUrl url = parsed.newBuilder().addQueryParameter("i", imdbId).addQueryParameter("apikey", apiKey).build();
            try (Response response = CLIENT.newCall(new Request.Builder().url(url).build()).execute()) {
                throwIfInterrupted();
                if (response.isSuccessful() && response.body() != null) {
                    try {
                        String body = readBoundedUtf8(response.body());
                        if (body != null) {
                            JsonObject parsedBody = JsonParser.parseString(body).getAsJsonObject();
                            // Identity check: only accept the requested title.
                            if (parsedBody.has("imdbID") && imdbId.equals(parsedBody.get("imdbID").getAsString())
                                    && parsedBody.has("Response") && "True".equals(parsedBody.get("Response").getAsString()))
                                json = parsedBody;
                        }
                    } catch (RuntimeException ignored) { }
                }
            }
            throwIfInterrupted();
            completed = true;
            return json == null ? null : json.deepCopy();
        } finally {
            synchronized (CACHE) {
                if (IN_FLIGHT.get(key) == owned) IN_FLIGHT.remove(key);
                if (completed) {
                    CACHE.put(key, new Cached(json, System.currentTimeMillis() + (json == null ? 300_000 : 86_400_000)));
                    while (CACHE.size() > 128) CACHE.remove(CACHE.keySet().iterator().next());
                }
            }
            owned.complete(json);
        }
    }

    private static String readBoundedUtf8(ResponseBody body) throws IOException {
        long declared = body.contentLength();
        if (declared > MAX_BODY_BYTES) return null;
        try (InputStream in = body.byteStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(
                    declared > 0 ? (int) Math.min(declared, MAX_BODY_BYTES) : 4096);
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_BODY_BYTES) return null;
                out.write(buffer, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static String fingerprint(String apiKey) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(apiKey.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    static OkHttpClient clientForTest() { return CLIENT; }
    private static void throwIfInterrupted() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException("OMDb request cancelled");
    }
}
