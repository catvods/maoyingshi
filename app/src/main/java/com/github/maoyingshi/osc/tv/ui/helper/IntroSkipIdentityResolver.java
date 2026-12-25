package com.github.maoyingshi.osc.tv.ui.helper;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.api.SiteApi;
import com.github.maoyingshi.osc.tv.api.config.SubscriptionTmdbCredentialStore;
import com.github.maoyingshi.osc.tv.bean.TmdbConfig;
import com.github.maoyingshi.osc.tv.bean.TmdbItem;
import com.github.maoyingshi.osc.tv.bean.TmdbMatchCache;
import com.github.maoyingshi.osc.tv.bean.Vod;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Identity;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.MediaType;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Resource;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Source;
import com.github.maoyingshi.osc.tv.metadata.MetadataAccess;
import com.github.maoyingshi.osc.tv.metadata.MetadataFieldRules;
import com.github.maoyingshi.osc.tv.metadata.MetadataFieldRules.Field;
import com.github.maoyingshi.osc.tv.metadata.MetadataFieldRules.Origin;
import com.github.maoyingshi.osc.tv.metadata.MetadataPreferences;
import com.github.maoyingshi.osc.tv.service.IntroSkipSourceRules;
import com.github.maoyingshi.osc.tv.service.IntroSkipSourceRules.Provider;
import com.github.maoyingshi.osc.tv.service.TmdbService;
import com.github.maoyingshi.osc.tv.service.WikidataService;
import com.github.maoyingshi.osc.tv.setting.IntroSkipSourcePreferences;
import com.github.maoyingshi.osc.tv.setting.Setting;
import com.github.maoyingshi.osc.tv.setting.TmdbSitePolicy;
import com.github.maoyingshi.osc.tv.title.MediaTitleLearningExample;
import com.github.maoyingshi.osc.tv.title.MediaTitleRequest;
import com.github.maoyingshi.osc.tv.title.MediaTitleResolution;
import com.github.maoyingshi.osc.tv.title.MediaTitleResolver;
import com.github.maoyingshi.osc.tv.utils.Task;
import com.github.maoyingshi.osc.tv.utils.TmdbLanguagePolicy;
import com.github.catvod.crawler.SpiderDebug;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/** UI-free identity resolver so direct/native playback can query intro/outro providers. */
public final class IntroSkipIdentityResolver {
    private static final Pattern IMDB_ID = Pattern.compile("tt[0-9]{7,10}");
    private static final int MAX_CACHE = 128;
    private static final Map<String, Resolution> CACHE = Collections.synchronizedMap(new LinkedHashMap<>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Resolution> eldest) {
            return size() > MAX_CACHE;
        }
    });

    public interface HeadlessMatcher { TmdbItem match(Vod vod, TmdbConfig config) throws Exception; }
    public interface ExternalIds { String imdbId(TmdbItem item, TmdbConfig config) throws Exception; }
    public interface WikidataLookup { String imdbId(Identity identity, String language) throws Exception; }

    public record Resolution(TmdbItem item, String imdbId, String mediaType, boolean matchedInBackground) {
        public static final Resolution EMPTY = new Resolution(null, "", "", false);
        public Resolution {
            imdbId = imdbId == null ? "" : imdbId;
            mediaType = mediaType == null ? "" : mediaType.trim().toLowerCase(Locale.ROOT);
            if (mediaType.isEmpty() && valid(item)) mediaType = item.getMediaType();
        }
        public Resolution(TmdbItem item, String imdbId, boolean matchedInBackground) {
            this(item, imdbId, valid(item) ? item.getMediaType() : "", matchedInBackground);
        }
        public int tmdbId() { return valid(item) ? item.getTmdbId() : 0; }
        public boolean available() { return valid(item); }
        public boolean hasLookupKey() { return tmdbId() > 0 || !imdbId.isEmpty(); }
    }

    private final HeadlessMatcher matcher;
    private final ExternalIds externalIds;
    private final WikidataLookup wikidata;
    private Resolution current = Resolution.EMPTY;
    private String activeKey = "";
    private String loadedKey = "";
    private boolean loading;
    private int generation;

    public IntroSkipIdentityResolver(HeadlessMatcher matcher, ExternalIds externalIds) {
        this(matcher, externalIds, null);
    }

    public IntroSkipIdentityResolver(HeadlessMatcher matcher, ExternalIds externalIds, WikidataLookup wikidata) {
        this.matcher = matcher;
        this.externalIds = externalIds;
        this.wikidata = wikidata;
    }

    public static IntroSkipIdentityResolver createDefault() {
        TmdbService service = new TmdbService();
        return new IntroSkipIdentityResolver(
                (vod, config) -> defaultMatch(service, vod, config),
                (item, config) -> extractImdbId(service.detail(item, config, false)),
                (identity, language) -> {
                    WikidataService.Entity entity = WikidataService.resolve(identity, language);
                    return entity == null ? "" : entity.imdbId();
                });
    }

    public synchronized void reset() {
        generation++;
        loading = false;
        activeKey = "";
        loadedKey = "";
        current = Resolution.EMPTY;
    }

    public synchronized Resolution current() { return current; }
    @Nullable public synchronized TmdbItem item() { return current.item(); }
    public synchronized String imdbId() { return current.imdbId(); }
    public synchronized String mediaType() { return current.mediaType(); }

    /** Explicit playback, user pin/manual choice, source metadata, then safe cached auto match. */
    public static TmdbItem choose(TmdbItem explicit, TmdbItem manual, TmdbItem pinned,
                                  TmdbItem embedded, TmdbItem cached) {
        for (TmdbItem item : new TmdbItem[]{explicit, manual, pinned, embedded, cached})
            if (valid(item)) return item;
        return null;
    }

    public static TmdbItem fromPinned(Identity identity) {
        if (identity == null || identity.source() != Source.TMDB) return null;
        int id;
        try { id = Integer.parseInt(identity.id()); } catch (NumberFormatException invalid) { return null; }
        if (id <= 0 || identity.type() == MediaType.UNKNOWN) return null;
        return new TmdbItem(id, identity.type() == MediaType.MOVIE ? "movie" : "tv", "", "", "", "", "");
    }

    private static boolean valid(TmdbItem item) {
        return item != null && item.getTmdbId() > 0 && (item.isTv() || item.isMovie());
    }

    public static boolean needsTmdb(IntroSkipSourceRules rules) {
        return rules != null && (rules.uses(Provider.THE_INTRO_DB) || rules.uses(Provider.TODB));
    }

    public static boolean needsImdb(IntroSkipSourceRules rules) {
        return rules != null && rules.uses(Provider.INTRO_DB);
    }

    /** Direct-mode TMDB search is allowed whenever any enabled skip source can benefit and TMDB is configured & site-allowed. */
    public static boolean maySearchTmdb(IntroSkipSourceRules rules, boolean configured, boolean siteAllowed) {
        return rules != null && rules.anyEnabled() && configured && siteAllowed;
    }

    public static String imdbId(String candidate) {
        String value = candidate == null ? "" : candidate.trim();
        return IMDB_ID.matcher(value).matches() ? value : "";
    }

    public static List<Origin> metadataOrder(@Nullable MetadataFieldRules fieldRules, @Nullable Identity pinned) {
        MetadataFieldRules effective = fieldRules == null ? MetadataFieldRules.defaults() : fieldRules;
        List<Origin> order = new ArrayList<>();
        if (pinned != null) {
            Origin pinOrigin = Origin.valueOf(pinned.source().name());
            order.add(pinOrigin);
        }
        for (Origin origin : effective.rule(Field.TITLE).order()) {
            if (origin == Origin.IMDB) continue;
            if (!order.contains(origin)) order.add(origin);
        }
        return List.copyOf(order);
    }

    public Resolution resolve(IntroSkipSourceRules rules, TmdbConfig config, boolean siteAllowed,
                             Vod vod, TmdbItem explicit, TmdbItem manual, Identity pinned,
                             TmdbBundle embedded, TmdbItem cached) throws Exception {
        return resolve(rules, MetadataFieldRules.defaults(), true, false, Locale.getDefault().toLanguageTag(),
                config, siteAllowed, vod, explicit, manual, pinned, embedded, cached);
    }

    public Resolution resolve(IntroSkipSourceRules rules, MetadataFieldRules fieldRules,
                             boolean metadataEnabled, boolean wikidataEnabled, String language,
                             TmdbConfig config, boolean siteAllowed, Vod vod,
                             TmdbItem explicit, TmdbItem manual, Identity pinned,
                             TmdbBundle embedded, TmdbItem cached) throws Exception {
        if (rules == null || !rules.anyEnabled()) return Resolution.EMPTY;
        boolean configured = config != null && config.isReady();
        boolean canTmdb = maySearchTmdb(rules, configured, siteAllowed);
        TmdbItem sourceItem = embedded == null ? null : embedded.item();
        TmdbItem pinnedTmdb = fromPinned(pinned);
        TmdbItem item = choose(explicit, manual, pinnedTmdb, null, null);
        String imdb = "";
        String mediaType = valid(item) ? item.getMediaType() : "";
        boolean matched = false;
        boolean searchedTmdb = false;
        if (valid(item) && embedded != null && embedded.identityMatches(item)) {
            imdb = imdbId(extractImdbId(embedded.detail()));
        }
        // Follow configured metadata priority first for remaining usable identity.
        for (Origin origin : metadataOrder(fieldRules, pinned)) {
            if (origin == Origin.SOURCE && !valid(item) && valid(sourceItem)) {
                item = sourceItem;
                mediaType = item.getMediaType();
                if (imdb.isEmpty()) imdb = imdbId(extractImdbId(embedded.detail()));
            } else if (origin == Origin.TMDB && !valid(item)) {
                if (valid(cached)) {
                    item = cached;
                    mediaType = item.getMediaType();
                } else if (canTmdb && vod != null && matcher != null && !searchedTmdb) {
                    searchedTmdb = true;
                    TmdbItem found = matcher.match(vod, config);
                    if (valid(found)) { item = found; mediaType = item.getMediaType(); matched = true; }
                }
            } else if ((origin == Origin.DOUBAN || origin == Origin.BANGUMI) && imdb.isEmpty()
                    && needsImdb(rules) && metadataEnabled && wikidataEnabled && wikidata != null
                    && pinned != null && pinned.source().name().equals(origin.name())) {
                try {
                    String bridged = imdbId(wikidata.imdbId(pinned, language));
                    if (!bridged.isEmpty()) {
                        imdb = bridged;
                        if (mediaType.isEmpty() && pinned.type() != MediaType.UNKNOWN) {
                            mediaType = pinned.type() == MediaType.MOVIE ? "movie" : "tv";
                        }
                    }
                } catch (Exception ignored) { }
            }
        }
        // Guarantee direct/native support: zero-network embedded source, then configured TMDB fallback.
        if (!valid(item) && valid(sourceItem)) {
            item = sourceItem;
            mediaType = item.getMediaType();
            if (imdb.isEmpty()) imdb = imdbId(extractImdbId(embedded.detail()));
        }
        if (!valid(item) && valid(cached)) {
            item = cached;
            mediaType = item.getMediaType();
        }
        if (!valid(item) && canTmdb && vod != null && matcher != null && !searchedTmdb) {
            TmdbItem found = matcher.match(vod, config);
            if (valid(found)) { item = found; mediaType = item.getMediaType(); matched = true; }
        }
        if (valid(item) && imdb.isEmpty() && embedded != null && embedded.identityMatches(item)) {
            imdb = imdbId(extractImdbId(embedded.detail()));
        }
        if (valid(item) && imdb.isEmpty() && item.isTv() && needsImdb(rules)) {
            if (canTmdb && externalIds != null) {
                try { imdb = imdbId(externalIds.imdbId(item, config)); } catch (Exception ignored) { }
            }
            if (imdb.isEmpty() && metadataEnabled && wikidataEnabled && wikidata != null) {
                try {
                    Identity id = new Identity(Source.TMDB, MediaType.TV, String.valueOf(item.getTmdbId()));
                    imdb = imdbId(wikidata.imdbId(id, language));
                } catch (Exception ignored) { }
            }
        }
        if (!valid(item) && imdb.isEmpty()) return Resolution.EMPTY;
        return new Resolution(item, imdb, mediaType, matched);
    }

    private static String idType(@Nullable TmdbItem item) {
        return valid(item) ? item.getTmdbId() + ":" + item.getMediaType() : "0:";
    }

    /**
     * Identity cache key. The manual and auto TMDB match ids are part of the key:
     * re-matching a title to a different TMDB entry must not reuse an identity
     * (tmdb/imdb/media type) resolved from the previous match. Media type rides
     * along because the same numeric id exists as both a movie and a TV show.
     */
    static String identityKey(String baseKey, @Nullable TmdbItem manual, @Nullable TmdbItem autoCached) {
        return baseKey + "|manual=" + idType(manual) + "|auto=" + idType(autoCached);
    }

    static String identityBaseKey(String siteKey, String vodId, String title,
                                  @Nullable TmdbItem explicit, @Nullable TmdbItem embeddedItem,
                                  boolean configured, boolean siteAllowed,
                                  boolean needsImdb, boolean needsTmdb,
                                  long policyRevision, long sourceRevision, String language,
                                  @Nullable Identity pinned) {
        return (siteKey == null ? "" : siteKey) + "|" + (vodId == null ? "" : vodId) + "|" + title
                + "|explicit=" + idType(explicit) + "|embedded=" + idType(embeddedItem)
                + "|" + configured + "|" + siteAllowed
                + "|" + needsImdb + "|" + needsTmdb
                + "|" + policyRevision + "|" + sourceRevision + "|" + language
                + "|" + (pinned == null ? "" : pinned.source() + ":" + pinned.type() + ":" + pinned.id());
    }

    /** Drops every cached identity for one source entry, e.g. after a manual re-match. */
    public static void invalidateCached(String siteKey, String vodId) {
        String prefix = (siteKey == null ? "" : siteKey) + "|" + (vodId == null ? "" : vodId) + "|";
        synchronized (CACHE) {
            CACHE.keySet().removeIf(key -> key.startsWith(prefix));
        }
    }

    private static void evictStaleIdentities(String baseKey, String currentKey) {
        String prefix = baseKey + "|";
        synchronized (CACHE) {
            CACHE.keySet().removeIf(key -> key.startsWith(prefix) && !key.equals(currentKey));
        }
    }

    public void request(String siteKey, String vodId, Vod vod, @Nullable TmdbItem explicit,
                        @Nullable TmdbBundle embedded, Runnable onResolved) {
        if (vod == null) return;
        IntroSkipSourceRules rules = IntroSkipSourcePreferences.get();
        if (!rules.anyEnabled()) {
            reset();
            return;
        }
        TmdbConfig config = TmdbConfig.effectiveCurrent();
        SubscriptionTmdbCredentialStore.Scope scope = SubscriptionTmdbCredentialStore.currentScope();
        boolean configured = config != null && config.isReady();
        boolean siteAllowed = configured && TmdbSitePolicy.isEnabled(config, siteKey, vodId);
        Resource resource = MetadataAccess.currentResource(siteKey, vodId);
        Identity pinned = resource.valid() ? MetadataAccess.repository().pinned(resource) : null;
        MetadataFieldRules fieldRules = MetadataPreferences.fieldRules();
        boolean metadataEnabled = MetadataPreferences.isEnabled();
        boolean wikidataEnabled = MetadataPreferences.isWikidataEnabled();
        String language = TmdbLanguagePolicy.requestLanguage(config, Setting.getLanguage());
        String title = vod.getName() == null ? "" : vod.getName();
        String baseKey = identityBaseKey(siteKey, vodId, title, explicit,
                embedded == null ? null : embedded.item(), configured, siteAllowed,
                needsImdb(rules), needsTmdb(rules), MetadataPreferences.policyRevision(),
                IntroSkipSourcePreferences.revision(), language, pinned);
        int token;
        synchronized (this) {
            token = generation;
        }
        // The match cache is file-backed JSON, so reading the manual/auto match that
        // completes the identity key stays on a background thread. Dedup therefore
        // happens inside the task, once the full key (with tmdb ids) is known.
        Task.execute(() -> {
            TmdbItem manual = null;
            TmdbItem autoCached = null;
            try {
                TmdbMatchCache matchCache = Setting.getTmdbMatchCache();
                manual = matchCache.findManual(siteKey, vodId, title, language);
                autoCached = matchCache.find(siteKey, vodId, title, language);
            } catch (Throwable e) {
                SpiderDebug.log("intro-skip", "direct identity match read failed site=%s id=%s error=%s",
                        siteKey, vodId, e.getMessage());
            }
            String key = identityKey(baseKey, manual, autoCached);
            evictStaleIdentities(baseKey, key);
            Resolution cachedResolution = CACHE.get(key);
            synchronized (this) {
                if (token != generation) return;
                if (key.equals(loadedKey)) return;
                if (loading && key.equals(activeKey)) return;
                loading = true;
                activeKey = key;
                // The previous identity belongs to a different match/key; never let
                // it seed a plan query while the new one resolves.
                loadedKey = "";
                current = Resolution.EMPTY;
            }
            Resolution resolved = cachedResolution;
            if (resolved == null) {
                resolved = Resolution.EMPTY;
                try {
                    Vod safeVod = SiteApi.PUSH.equals(siteKey) && !TmdbMatchPolicy.shouldAutoMatchPushTitle(title) ? null : vod;
                    resolved = resolve(rules, fieldRules, metadataEnabled, wikidataEnabled, language,
                            config, siteAllowed, safeVod, explicit, manual, pinned, embedded, autoCached);
                    if (resolved.hasLookupKey() || !configured) CACHE.put(key, resolved);
                } catch (Throwable e) {
                    SpiderDebug.log("intro-skip", "direct identity failed site=%s id=%s error=%s", siteKey, vodId, e.getMessage());
                }
            }
            Resolution finalResolved = resolved;
            App.post(() -> {
                synchronized (this) {
                    if (token != generation || !key.equals(activeKey)) return;
                    loading = false;
                    activeKey = "";
                    if (configured && config.isTransientSubscriptionCredential()
                            && !SubscriptionTmdbCredentialStore.isCurrent(scope)) return;
                    loadedKey = key;
                    current = finalResolved;
                }
                SpiderDebug.log("intro-skip", "direct identity ready tmdbId=%d imdbId=%s mediaType=%s bgMatch=%s",
                        finalResolved.tmdbId(), finalResolved.imdbId(), finalResolved.mediaType(), finalResolved.matchedInBackground());
                if (onResolved != null) onResolved.run();
            });
        });
    }

    private static TmdbItem defaultMatch(TmdbService service, Vod vod, TmdbConfig config) {
        String title = vod == null ? "" : vod.getName();
        if (TextUtils.isEmpty(title) || config == null || !config.isReady()) return null;
        TmdbMatcher tmdbMatcher = new TmdbMatcher(service, config);
        MediaTitleRequest request = MediaTitleRequest.builder()
                .vodId(vod.getId())
                .rawTitle(title)
                .rawRemarks(vod.getRemarks())
                .vodYear(vod.getYear())
                .source(MediaTitleLearningExample.SOURCE_TMDB_AUTO)
                .allowAi(false)
                .build();
        MediaTitleResolver resolver = new MediaTitleResolver();
        MediaTitleResolution resolution = resolver.resolve(request);
        List<String> attempted = new ArrayList<>();
        Map<String, JsonObject> detailCache = new HashMap<>();
        for (String candidate : resolution.queryTitles()) {
            if (attempted.size() >= 4) break;
            String clean = tmdbMatcher.cleanVideoName(candidate);
            if (TextUtils.isEmpty(clean) || containsIgnoreCase(attempted, clean)) continue;
            attempted.add(clean);
            TmdbItem item = tmdbMatcher.searchAndMatch(candidate, vod, detailCache);
            if (valid(item)) return item;
        }
        for (String candidate : resolver.queryCleanedTitles(request, 4)) {
            String clean = tmdbMatcher.cleanVideoName(candidate);
            if (TextUtils.isEmpty(clean) || containsIgnoreCase(attempted, clean)) continue;
            attempted.add(clean);
            TmdbItem item = tmdbMatcher.searchAndMatch(candidate, vod, detailCache);
            if (valid(item)) return item;
        }
        return null;
    }

    private static boolean containsIgnoreCase(List<String> list, String value) {
        for (String item : list) if (item.equalsIgnoreCase(value)) return true;
        return false;
    }

    public static String extractImdbId(@Nullable JsonObject detail) {
        if (detail == null || !detail.has("external_ids") || !detail.get("external_ids").isJsonObject()) return "";
        JsonObject external = detail.getAsJsonObject("external_ids");
        if (!external.has("imdb_id") || external.get("imdb_id").isJsonNull()) return "";
        try { return imdbId(external.get("imdb_id").getAsString()); } catch (RuntimeException ignored) { return ""; }
    }
}
