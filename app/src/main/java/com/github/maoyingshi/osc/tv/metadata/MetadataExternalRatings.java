package com.github.maoyingshi.osc.tv.metadata;

import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Identity;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.MediaType;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.RatingResult;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.RatingSource;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Source;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;

/**
 * Optional MDBList/OMDb multi-platform ratings.
 *
 * <p>The two providers (plus the Wikidata identity bridge when the IMDb id is
 * not known yet) run concurrently under one hard time budget instead of
 * serially, so a slow network cannot stall the detail overlay for the sum of
 * every provider timeout. OMDb is hedged: it only starts once MDBList has
 * had a short grace period without completing (or completed without the
 * OMDb-covered scores), which keeps the common fast path from spending OMDb
 * quota on scores MDBList already returned. MDBList scores always win;
 * OMDb only fills missing sources.
 */
public final class MetadataExternalRatings {
    private static final Set<RatingSource> OMDB_SOURCES = Set.of(RatingSource.IMDB,
            RatingSource.ROTTEN_TOMATOES, RatingSource.METACRITIC);
    private static final Set<RatingSource> MDBLIST_SOURCES = Set.of(RatingSource.IMDB,
            RatingSource.ROTTEN_TOMATOES, RatingSource.ROTTEN_TOMATOES_AUDIENCE, RatingSource.METACRITIC,
            RatingSource.TRAKT, RatingSource.LETTERBOXD, RatingSource.MY_ANIME_LIST,
            RatingSource.ROGER_EBERT, RatingSource.MDBLIST);
    static final long BUDGET_MILLIS = 8_000L;
    static final long HEDGE_MILLIS = 1_500L;
    private static final ThreadPoolExecutor EXECUTOR = new ThreadPoolExecutor(
            4, 4, 30L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32), runnable -> {
                Thread thread = new Thread(runnable, "rating-external");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.AbortPolicy());

    interface Bridge { String resolve(Identity identity, String language) throws Exception; }
    interface MdblistFetch { RatingResult fetch(int tmdbId, String imdbId, MediaType type, String key) throws Exception; }
    interface OmdbFetch { RatingResult fetch(String imdbId, String key) throws Exception; }

    private MetadataExternalRatings() {}

    public static boolean hasUsableKeys(String mdblistKey, String omdbKey) {
        return validMdblistKey(mdblistKey) || validOmdbKey(omdbKey);
    }

    static RatingResult resolve(Identity identity, String language, String trustedImdbId, Set<RatingSource> enabled,
                                String mdblistKey, String omdbKey, boolean wikidataEnabled, LongSupplier policyRevision,
                                Bridge bridge, MdblistFetch mdblist, OmdbFetch omdb) {
        return resolve(identity, language, trustedImdbId, enabled, mdblistKey, omdbKey, wikidataEnabled,
                policyRevision, bridge, mdblist, omdb, BUDGET_MILLIS, HEDGE_MILLIS);
    }

    static RatingResult resolve(Identity identity, String language, String trustedImdbId, Set<RatingSource> enabled,
                                String mdblistKey, String omdbKey, boolean wikidataEnabled, LongSupplier policyRevision,
                                Bridge bridge, MdblistFetch mdblist, OmdbFetch omdb,
                                long budgetMillis, long hedgeMillis) {
        if (enabled == null || enabled.isEmpty() || Thread.currentThread().isInterrupted()) return RatingResult.EMPTY;
        // MDBList is requested only for a platform it actually supplies.
        // With every such platform deleted (only native TMDB/Douban/Bangumi
        // left) no MDBList request is spent; MDBLIST itself need not be
        // enabled for its Rotten Tomatoes/MAL/etc. scores to be used.
        boolean useMdblist = validMdblistKey(mdblistKey) && enabled.stream().anyMatch(MDBLIST_SOURCES::contains);
        boolean useOmdb = validOmdbKey(omdbKey) && enabled.stream().anyMatch(OMDB_SOURCES::contains);
        if (!useMdblist && !useOmdb) return RatingResult.EMPTY;
        long revision = policyRevision.getAsLong();
        int tmdbId = tmdbId(identity);
        MediaType mediaType = identity == null ? MediaType.UNKNOWN : identity.type();
        String imdbId = validImdbId(trustedImdbId) ? trustedImdbId : "";
        boolean canBridge = wikidataEnabled && identity != null;
        if (tmdbId == 0 && imdbId.isEmpty() && !canBridge) return RatingResult.EMPTY;

        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(1L, budgetMillis));
        Future<RatingResult> mdbFuture = null;
        Future<RatingResult> omdbFuture = null;
        Future<String> bridgeFuture = null;
        RatingResult mdbResult = null;
        boolean bridgeAttempted = false;
        try {
            if (useMdblist && (tmdbId > 0 || validImdbId(imdbId))) {
                String routeImdbId = imdbId;
                mdbFuture = submit(() -> mdblist.fetch(tmdbId, routeImdbId, mediaType, DetailMetadata.text(mdblistKey)));
            }
            if (mdbFuture != null && useOmdb) {
                mdbResult = await(mdbFuture, Math.min(deadline,
                        System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0L, hedgeMillis))));
                if (mdbResult != null && !current(revision, policyRevision)) return RatingResult.EMPTY;
            }
            if (mdbFuture == null && useMdblist && !validImdbId(imdbId) && canBridge) {
                // Non-TMDB identity: MDBList needs the bridged IMDb id first,
                // then it can run in parallel with OMDb below.
                bridgeAttempted = true;
                bridgeFuture = submit(() -> bridgeId(identity, language, bridge));
                String bridged = await(bridgeFuture, deadline);
                if (validImdbId(bridged)) imdbId = bridged;
                bridgeFuture = null;
                if (validImdbId(imdbId) && current(revision, policyRevision)) {
                    String routeImdbId = imdbId;
                    mdbFuture = submit(() -> mdblist.fetch(tmdbId, routeImdbId, mediaType, DetailMetadata.text(mdblistKey)));
                }
            }
            if (useOmdb && !omdbComplete(mdbResult, enabled)) {
                if (!validImdbId(imdbId) && mdbResult != null) imdbId = imdbIdFrom(mdbResult);
                if (!validImdbId(imdbId) && canBridge) {
                    bridgeAttempted = true;
                    bridgeFuture = submit(() -> bridgeId(identity, language, bridge));
                    if (mdbFuture == null || mdbResult != null) {
                        String bridged = await(bridgeFuture, deadline);
                        if (validImdbId(bridged)) imdbId = bridged;
                        bridgeFuture = null;
                    }
                }
                if (validImdbId(imdbId) && current(revision, policyRevision)) {
                    String routeImdbId = imdbId;
                    omdbFuture = submit(() -> omdb.fetch(routeImdbId, DetailMetadata.text(omdbKey)));
                }
            }
            if (mdbFuture != null && mdbResult == null) mdbResult = await(mdbFuture, deadline);
            if (bridgeFuture != null) {
                String bridged = await(bridgeFuture, deadline);
                if (validImdbId(bridged)) imdbId = bridged;
                bridgeFuture = null;
                if (useOmdb && omdbFuture == null && validImdbId(imdbId)
                        && !omdbComplete(mdbResult, enabled) && current(revision, policyRevision)) {
                    String routeImdbId = imdbId;
                    omdbFuture = submit(() -> omdb.fetch(routeImdbId, DetailMetadata.text(omdbKey)));
                }
            }
            if (!bridgeAttempted && useOmdb && omdbFuture == null && mdbResult != null
                    && !omdbComplete(mdbResult, enabled) && current(revision, policyRevision)) {
                if (!validImdbId(imdbId)) imdbId = imdbIdFrom(mdbResult);
                if (validImdbId(imdbId)) {
                    String routeImdbId = imdbId;
                    omdbFuture = submit(() -> omdb.fetch(routeImdbId, DetailMetadata.text(omdbKey)));
                }
            }
            RatingResult result = mdbResult == null ? RatingResult.EMPTY : mdbResult.filtered(enabled);
            if (omdbFuture != null) {
                RatingResult omdbResult = await(omdbFuture, deadline);
                if (omdbResult != null) result = result.mergeMissing(omdbResult.filtered(enabled));
            }
            return current(revision, policyRevision) ? result.filtered(enabled) : RatingResult.EMPTY;
        } catch (CancellationException e) {
            cancel(mdbFuture); cancel(omdbFuture); cancel(bridgeFuture);
            throw e;
        } finally {
            cancelIfRunning(mdbFuture); cancelIfRunning(omdbFuture); cancelIfRunning(bridgeFuture);
        }
    }

    private interface Call<T> { T run() throws Exception; }

    private static <T> Future<T> submit(Call<T> call) {
        try {
            return EXECUTOR.submit(() -> {
                try {
                    return call.run();
                } catch (CancellationException e) {
                    throw e;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return null;
                } catch (Exception ignored) {
                    return null;
                }
            });
        } catch (RejectedExecutionException e) {
            return null;
        }
    }

    private static <T> T await(Future<T> future, long deadlineNanos) {
        if (future == null) return null;
        long remaining = deadlineNanos - System.nanoTime();
        try {
            if (future.isDone()) return future.get();
            if (remaining <= 0) return null;
            return future.get(remaining, TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException("External ratings interrupted");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof CancellationException cancellation) throw cancellation;
            return null;
        }
    }

    private static void cancel(Future<?> future) {
        if (future != null) future.cancel(true);
    }

    private static void cancelIfRunning(Future<?> future) {
        if (future != null && !future.isDone()) future.cancel(true);
    }

    private static boolean omdbComplete(RatingResult result, Set<RatingSource> enabled) {
        if (result == null) return false;
        Set<RatingSource> present = new HashSet<>();
        result.ratings().forEach(rating -> present.add(rating.source()));
        return enabled.stream().noneMatch(source -> OMDB_SOURCES.contains(source) && !present.contains(source));
    }

    static int tmdbId(Identity identity) {
        if (identity == null || identity.source() != Source.TMDB || identity.type() == MediaType.UNKNOWN) return 0;
        try { return Integer.parseInt(identity.id()); } catch (NumberFormatException ignored) { return 0; }
    }
    static String bridgeId(Identity identity, String language, Bridge bridge) {
        try {
            String id = bridge.resolve(identity, language);
            return validImdbId(id) ? id : "";
        } catch (CancellationException e) { throw e; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return ""; }
        catch (Exception ignored) { return ""; }
    }
    private static String imdbIdFrom(RatingResult result) {
        String url = result.links().getOrDefault(RatingSource.IMDB, "");
        try {
            String path = java.net.URI.create(url).getPath();
            if (path == null) return "";
            java.util.regex.Matcher match = java.util.regex.Pattern.compile("^/title/(tt[0-9]{7,10})(?:/.*)?$").matcher(path);
            return match.matches() ? match.group(1) : "";
        } catch (IllegalArgumentException ignored) { return ""; }
    }
    static boolean validImdbId(String id) { return id != null && id.matches("tt[0-9]{7,10}"); }
    /** The one MDBList key format, shared by gating and the service itself. */
    public static boolean validMdblistKey(String key) { return DetailMetadata.text(key).matches("[A-Za-z0-9_-]{1,128}"); }
    public static boolean validOmdbKey(String key) { return DetailMetadata.text(key).matches("[A-Za-z0-9]{1,64}"); }
    private static boolean current(long revision, LongSupplier policyRevision) {
        return !Thread.currentThread().isInterrupted() && revision == policyRevision.getAsLong();
    }
}
