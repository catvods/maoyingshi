package com.github.maoyingshi.osc.tv.metadata;

import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Identity;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.MediaType;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.RatingSource;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Resource;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Source;
import com.github.maoyingshi.osc.tv.metadata.MetadataFieldRules.Field;
import com.github.maoyingshi.osc.tv.metadata.MetadataFieldRules.Origin;
import com.github.catvod.utils.Prefers;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

public final class MetadataPreferences implements MetadataRepository.Bindings {
    private static final String ENABLED = "detail_external_metadata";
    private static final String FIELD_RULES = "detail_metadata_fields_v1";
    private static final String FIELD_SOURCES_MIGRATED = "detail_metadata_field_sources_migrated_v1";
    private static final String MULTI_PLATFORM_RATINGS_MIGRATED = "detail_metadata_multi_platform_ratings_migrated_v1";
    private static final String MDBLIST_WORK_VIDEOS_MIGRATED = "detail_metadata_mdblist_work_videos_migrated_v1";
    private static final String LEGACY_IMDB = "detail_metadata_imdb";
    private static final String BINDING_PREFIX = "detail_metadata_binding_v1_";
    private static final AtomicLong POLICY_REVISION = new AtomicLong();
    private static String cachedFieldJson;
    private static MetadataFieldRules cachedFieldRules;

    public static boolean isEnabled() { return Prefers.getBoolean(ENABLED, true); }
    public static void setEnabled(boolean enabled) { setPolicy(ENABLED, enabled); }
    public static boolean isSourceEnabled(Source source) {
        return switch (source) {
            case TMDB -> Prefers.getBoolean(sourceKey(Source.TMDB), true);
            case DOUBAN -> fieldRules().uses(Origin.DOUBAN);
            case BANGUMI -> fieldRules().uses(Origin.BANGUMI);
        };
    }
    public static Set<RatingSource> enabledRatingSources() {
        if (!isEnabled()) return Set.of();
        Set<RatingSource> enabled = new LinkedHashSet<>();
        for (Origin origin : fieldRules().rule(Field.RATING).order()) {
            RatingSource ratingSource = toRatingSource(origin);
            if (ratingSource != null) enabled.add(ratingSource);
        }
        return enabled.isEmpty() ? Set.of() : Collections.unmodifiableSet(enabled);
    }
    public static boolean isRatingEnabled(RatingSource source) {
        return source != null && enabledRatingSources().contains(source);
    }
    public static boolean isImdbEnabled() { return isRatingEnabled(RatingSource.IMDB); }
    public static boolean isWikidataEnabled() { return isEnabled() && Prefers.getBoolean("detail_metadata_wikidata", true); }
    public static void setWikidataEnabled(boolean enabled) { setPolicy("detail_metadata_wikidata", enabled); }
    public static long policyRevision() { return POLICY_REVISION.get(); }

    public static boolean affectsDetailPolicy(String key) {
        return FIELD_RULES.equals(key) || ENABLED.equals(key) || "tmdb_config".equals(key)
                || "detail_metadata_wikidata".equals(key) || sourceKey(Source.TMDB).equals(key);
    }

    public static synchronized MetadataFieldRules fieldRules() {
        String json = Prefers.getString(FIELD_RULES);
        if (json == null) json = "";
        if (!json.equals(cachedFieldJson)) {
            cachedFieldRules = MetadataFieldRules.fromJson(json);
            cachedFieldJson = json;
        }
        if (!Prefers.getBoolean(FIELD_SOURCES_MIGRATED, false)) migrateFieldSources();
        if (!Prefers.getBoolean(MULTI_PLATFORM_RATINGS_MIGRATED, false)) migrateMultiPlatformRatings();
        if (!Prefers.getBoolean(MDBLIST_WORK_VIDEOS_MIGRATED, false)) migrateMdblistWorkVideos();
        return cachedFieldRules;
    }

    private static void migrateFieldSources() {
        var disabled = EnumSet.noneOf(Origin.class);
        if (!Prefers.getBoolean(sourceKey(Source.DOUBAN), true)) disabled.add(Origin.DOUBAN);
        if (!Prefers.getBoolean(sourceKey(Source.BANGUMI), true)) disabled.add(Origin.BANGUMI);
        if (!Prefers.getBoolean(LEGACY_IMDB, true)) disabled.add(Origin.IMDB);
        var editor = Prefers.getPrefers().edit().putBoolean(FIELD_SOURCES_MIGRATED, true);
        if (!disabled.isEmpty()) {
            var migrated = cachedFieldRules.without(disabled);
            if (!migrated.equals(cachedFieldRules)) {
                cachedFieldRules = migrated;
                cachedFieldJson = migrated.toJson();
                editor.putString(FIELD_RULES, cachedFieldJson);
            }
        }
        editor.apply();
    }

    private static void migrateMultiPlatformRatings() {
        String stored = cachedFieldJson == null ? "" : cachedFieldJson;
        if (stored.isBlank() || stored.length() > 32768) return;
        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(stored);
            if (!parsed.isJsonObject()) return;
            root = parsed.getAsJsonObject();
            if (!root.has("version") || !root.get("version").isJsonPrimitive() || root.get("version").getAsInt() != 1) return;
            if (!root.has("rules") || !root.get("rules").isJsonObject()) return;
        } catch (RuntimeException ignored) {
            return;
        }
        JsonObject rulesObj = root.getAsJsonObject("rules");
        if (!rulesObj.has(Field.RATING.name()) || !rulesObj.get(Field.RATING.name()).isJsonObject()) {
            Prefers.put(MULTI_PLATFORM_RATINGS_MIGRATED, true);
            return;
        }
        JsonObject ratingObj = rulesObj.getAsJsonObject(Field.RATING.name());
        if (!ratingObj.has("order") || !ratingObj.get("order").isJsonArray()) {
            Prefers.put(MULTI_PLATFORM_RATINGS_MIGRATED, true);
            return;
        }
        JsonArray orderArray = ratingObj.getAsJsonArray("order");
        Set<Origin> existing = EnumSet.noneOf(Origin.class);
        boolean hasSupportedRatingSource = false;
        for (JsonElement item : orderArray) {
            if (item == null || !item.isJsonPrimitive()) continue;
            try {
                Origin origin = Origin.valueOf(item.getAsString());
                existing.add(origin);
                if (MetadataFieldRules.supports(Field.RATING, origin)) hasSupportedRatingSource = true;
            } catch (RuntimeException ignored) {}
        }
        if (!hasSupportedRatingSource) {
            Prefers.put(MULTI_PLATFORM_RATINGS_MIGRATED, true);
            return;
        }
        boolean appended = false;
        for (Origin origin : MetadataFieldRules.MULTI_PLATFORM_RATING_SOURCES) {
            if (!existing.contains(origin)) {
                orderArray.add(origin.name());
                appended = true;
            }
        }
        var editor = Prefers.getPrefers().edit().putBoolean(MULTI_PLATFORM_RATINGS_MIGRATED, true);
        if (appended) {
            String updated = root.toString();
            cachedFieldJson = updated;
            cachedFieldRules = MetadataFieldRules.fromJson(updated);
            editor.putString(FIELD_RULES, updated);
            POLICY_REVISION.incrementAndGet();
        }
        editor.apply();
    }

    /**
     * One-time: stored work-field/VIDEOS rules predating MDBLIST gain it, so
     * trailers and work details are visible by default. An explicitly empty
     * order is respected (field turned off), and any later explicit save sets
     * the migrated flag in {@link #setFieldRules}, so a deliberate MDBLIST
     * deletion after this migration is never resurrected. A pre-migration
     * explicit deletion cannot be told apart from the old stored default
     * (toJson writes every field), so it is restored once.
     */
    private static void migrateMdblistWorkVideos() {
        String stored = cachedFieldJson == null ? "" : cachedFieldJson;
        if (stored.isBlank()) {
            // No stored rules: defaults already include MDBLIST.
            Prefers.put(MDBLIST_WORK_VIDEOS_MIGRATED, true);
            return;
        }
        if (stored.length() > 32768) return;
        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(stored);
            if (!parsed.isJsonObject()) return;
            root = parsed.getAsJsonObject();
            if (!root.has("version") || !root.get("version").isJsonPrimitive() || root.get("version").getAsInt() != 1) return;
            if (!root.has("rules") || !root.get("rules").isJsonObject()) return;
        } catch (RuntimeException ignored) {
            return;
        }
        JsonObject rulesObj = root.getAsJsonObject("rules");
        boolean changed = false;
        for (Field field : MetadataFieldRules.MDBLIST_MIGRATION_FIELDS) {
            if (!rulesObj.has(field.name()) || !rulesObj.get(field.name()).isJsonObject()) continue;
            JsonObject fieldObj = rulesObj.getAsJsonObject(field.name());
            if (!fieldObj.has("order") || !fieldObj.get("order").isJsonArray()) continue;
            JsonArray orderArray = fieldObj.getAsJsonArray("order");
            if (orderArray.isEmpty()) continue;
            boolean hasMdblist = false;
            boolean hasSupported = false;
            int sourceIndex = -1;
            for (int i = 0; i < orderArray.size(); i++) {
                JsonElement item = orderArray.get(i);
                if (item == null || !item.isJsonPrimitive()) continue;
                try {
                    Origin origin = Origin.valueOf(item.getAsString());
                    if (origin == Origin.MDBLIST) hasMdblist = true;
                    if (origin == Origin.SOURCE && sourceIndex < 0) sourceIndex = i;
                    if (MetadataFieldRules.supports(field, origin)) hasSupported = true;
                } catch (RuntimeException ignored) {}
            }
            if (hasMdblist || !hasSupported) continue;
            // Before SOURCE, matching the work-field default; VIDEOS has no
            // SOURCE, so MDBLIST lands after TMDB there.
            JsonElement mdblist = new com.google.gson.JsonPrimitive(Origin.MDBLIST.name());
            if (sourceIndex >= 0) {
                JsonArray rebuilt = new JsonArray();
                for (int i = 0; i < orderArray.size(); i++) {
                    if (i == sourceIndex) rebuilt.add(mdblist);
                    rebuilt.add(orderArray.get(i));
                }
                fieldObj.add("order", rebuilt);
            } else {
                orderArray.add(mdblist);
            }
            changed = true;
        }
        var editor = Prefers.getPrefers().edit().putBoolean(MDBLIST_WORK_VIDEOS_MIGRATED, true);
        if (changed) {
            String updated = root.toString();
            cachedFieldJson = updated;
            cachedFieldRules = MetadataFieldRules.fromJson(updated);
            editor.putString(FIELD_RULES, updated);
            POLICY_REVISION.incrementAndGet();
        }
        editor.apply();
    }

    public static synchronized void setFieldRules(MetadataFieldRules rules) {
        if (rules == null || rules.equals(fieldRules())) return;
        String json = rules.toJson();
        Prefers.getPrefers().edit()
                .putString(FIELD_RULES, json)
                .putBoolean(MULTI_PLATFORM_RATINGS_MIGRATED, true)
                .putBoolean(MDBLIST_WORK_VIDEOS_MIGRATED, true)
                .apply();
        cachedFieldJson = json;
        cachedFieldRules = rules;
        POLICY_REVISION.incrementAndGet();
    }

    public static void resetFieldRules() { setFieldRules(MetadataFieldRules.defaults()); }

    private static RatingSource toRatingSource(Origin origin) {
        if (origin == null) return null;
        return switch (origin) {
            case TMDB -> RatingSource.TMDB;
            case DOUBAN -> RatingSource.DOUBAN;
            case BANGUMI -> RatingSource.BANGUMI;
            case IMDB -> RatingSource.IMDB;
            case ROTTEN_TOMATOES -> RatingSource.ROTTEN_TOMATOES;
            case ROTTEN_TOMATOES_AUDIENCE -> RatingSource.ROTTEN_TOMATOES_AUDIENCE;
            case METACRITIC -> RatingSource.METACRITIC;
            case TRAKT -> RatingSource.TRAKT;
            case LETTERBOXD -> RatingSource.LETTERBOXD;
            case MY_ANIME_LIST -> RatingSource.MY_ANIME_LIST;
            case ROGER_EBERT -> RatingSource.ROGER_EBERT;
            case MDBLIST -> RatingSource.MDBLIST;
            case SOURCE -> null;
        };
    }

    private static synchronized void setPolicy(String key, boolean enabled) {
        if (Prefers.getBoolean(key, true) == enabled) return;
        Prefers.put(key, enabled);
        POLICY_REVISION.incrementAndGet();
    }

    @Override public Identity get(Resource resource) {
        if (resource == null || !resource.valid()) return null;
        String[] fields = Prefers.getString(bindingKey(resource)).split(":", -1);
        if (fields.length != 3) return null;
        try {
            return new Identity(Source.valueOf(fields[0]), MediaType.valueOf(fields[1]), fields[2]);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    @Override public void put(Resource resource, Identity identity) {
        if (resource == null || !resource.valid() || identity == null) return;
        Prefers.put(bindingKey(resource), identity.source().name() + ":" + identity.type().name() + ":" + identity.id());
    }

    @Override public void clear(Resource resource) {
        if (resource != null && resource.valid()) Prefers.remove(bindingKey(resource));
    }

    private static String sourceKey(Source source) { return ENABLED + "_" + source.name(); }

    private static String bindingKey(Resource resource) {
        String value = segment(resource.configKey()) + segment(resource.siteKey()) + segment(resource.vodId());
        try {
            return BINDING_PREFIX + hex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder text = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) text.append(Character.forDigit((value & 0xff) >>> 4, 16)).append(Character.forDigit(value & 0xf, 16));
        return text.toString();
    }

    private static String segment(String value) { return value.length() + ":" + value; }
}
