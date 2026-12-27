package com.github.maoyingshi.osc.tv.ui.helper;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.github.maoyingshi.osc.tv.metadata.DetailMetadata;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Availability;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Identity;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Query;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Resource;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Source;
import com.github.maoyingshi.osc.tv.metadata.MetadataAccess;
import com.github.maoyingshi.osc.tv.metadata.MetadataPreferences;
import com.github.maoyingshi.osc.tv.metadata.MetadataRepository;
import com.github.maoyingshi.osc.tv.ui.dialog.MetadataMatchDialog;
import com.github.maoyingshi.osc.tv.utils.Task;
import com.github.maoyingshi.osc.tv.ui.dialog.MetadataCommentsDialog;
import com.github.maoyingshi.osc.tv.ui.dialog.MetadataPeopleDialog;
import com.github.maoyingshi.osc.tv.bean.TmdbPerson;
import com.github.maoyingshi.osc.tv.metadata.MetadataDetailContent;
import com.github.maoyingshi.osc.tv.bean.TmdbItem;
import com.github.maoyingshi.osc.tv.metadata.DetailMetadata.Candidate;
import com.github.catvod.utils.Prefers;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.concurrent.FutureTask;

/** Activity-scoped display overlay. All public calls must be made on the UI thread. */
public final class DetailMetadataSession implements DefaultLifecycleObserver {
    private final FragmentActivity activity;
    private final Engine engine;
    private MetadataMatchDialog dialog;
    private MetadataCommentsDialog commentsDialog;
    private MetadataPeopleDialog peopleDialog;
    private Resource resource;
    private Query query;
    private boolean closed;
    // Upstream policy-change watching, adapted to the fork (which has no
    // inline-comments controller; comments stay dialog-only): a detail
    // policy change while started, or while stopped, clears the overlay
    // via Engine.refreshPolicy() instead of leaving stale fields up.
    private boolean observingPolicy;
    private long stoppedPolicyRevision;
    private String stoppedTmdbConfig;
    private final Handler policyUi = new Handler(Looper.getMainLooper());
    private final SharedPreferences.OnSharedPreferenceChangeListener policyPreferences = (prefs, key) ->
            policyUi.post(() -> onMetadataPreferenceChanged(key));

    public DetailMetadataSession(FragmentActivity activity, Consumer<DetailMetadata> render) {
        this(activity, render, null);
    }

    public DetailMetadataSession(FragmentActivity activity, Consumer<DetailMetadata> render,
                                 Consumer<List<String>> renderPhotos) {
        this(activity, render, renderPhotos, MetadataAccess.repository(), Task.largeExecutor(),
                value -> MetadataAccess.currentResource(value.siteKey(), value.vodId()));
    }

    DetailMetadataSession(FragmentActivity activity, Consumer<DetailMetadata> render,
                          Consumer<List<String>> renderPhotos, MetadataRepository repository, Executor worker,
                          Engine.CurrentResource current) {
        this.activity = activity;
        engine = new Engine(repository, worker, activity::runOnUiThread, current,
                MetadataPreferences::isEnabled, MetadataPreferences::policyRevision, value -> {
                    if (!closed && !activity.isFinishing() && !activity.isDestroyed()) render.accept(value);
                }, renderPhotos == null ? null : photos -> {
                    if (!closed && !activity.isFinishing() && !activity.isDestroyed()) renderPhotos.accept(photos);
                });
        activity.getLifecycle().addObserver(this);
    }

    public void setContentRenderer(Consumer<MetadataDetailContent> renderContent) {
        engine.renderContent = renderContent == null ? null : content -> {
            if (!closed && !activity.isFinishing() && !activity.isDestroyed()) renderContent.accept(content);
        };
    }

    private void onMetadataPreferenceChanged(String key) {
        if (closed || !observingPolicy || !isBound()) return;
        if (MetadataPreferences.affectsDetailPolicy(key)) {
            dismissComments();
            engine.refreshPolicy();
        }
    }

    public boolean showPerson(TmdbPerson person) {
        if (person == null || person.getMetadataRef() == null) return false;
        if (person.getMetadataRef().source() == Source.TMDB
                && person.getMetadataRef().kind() == com.github.maoyingshi.osc.tv.metadata.MetadataPeople.EntityKind.PERSON
                && person.getPersonId() > 0) return false;
        if (!isBound() || query == null || activity.isFinishing() || activity.isDestroyed()) return true;
        dismissDialog();
        engine.suspendPeopleContent();
        Resource requested = resource;
        peopleDialog = MetadataPeopleDialog.showPerson(activity, engine.repository, requested, query,
                new com.github.maoyingshi.osc.tv.metadata.MetadataPeople.Credit(person.getMetadataRef(), person.getName(), "", person.getProfileUrl()),
                () -> engine.current.get(requested), engine.peopleWorker, engine.ui);
        peopleDialog.setOnDismissAction(engine::resumePeopleContent);
        return true;
    }

    public void bind(Resource resource, Query query, DetailMetadata raw, DetailMetadata existingTmdb) {
        if (closed) return;
        dismissDialog();
        this.resource = resource;
        this.query = query;
        engine.bind(resource, query, raw, existingTmdb);
    }

    public void updateTmdb(DetailMetadata existingTmdb) { engine.updateTmdb(existingTmdb); }
    public void updateTmdb(DetailMetadata existingTmdb, com.github.maoyingshi.osc.tv.bean.TmdbItem item, com.google.gson.JsonObject detail) {
        Identity identity = item != null && item.getTmdbId() > 0 ? new Identity(Source.TMDB,
                "movie".equalsIgnoreCase(item.getMediaType()) ? DetailMetadata.MediaType.MOVIE : DetailMetadata.MediaType.TV,
                String.valueOf(item.getTmdbId())) : null;
        String imdbId = "";
        try { imdbId = detail.getAsJsonObject("external_ids").get("imdb_id").getAsString(); }
        catch (RuntimeException ignored) { }
        engine.updateTmdb(existingTmdb, identity, imdbId);
    }

    public void showMatchDialog(Predicate<TmdbItem> applyNativeMatch) {
        if (!isBound() || query == null || activity.isFinishing() || activity.isDestroyed()) return;
        dismissDialog();
        dialog = MetadataMatchDialog.show(activity, engine.repository, resource, query, () -> {
            dismissComments();
            engine.refreshPolicy();
        }, applyNativeMatch == null ? null : candidate -> {
            TmdbItem item = nativeTmdbMatch(candidate);
            return item != null && applyNativeMatch.test(item);
        });
    }

    static TmdbItem nativeTmdbMatch(Candidate candidate) {
        Identity identity = candidate.identity();
        if (identity.source() != Source.TMDB) return null;
        String type = switch (identity.type()) {
            case MOVIE -> "movie";
            case TV -> "tv";
            default -> null;
        };
        if (type == null) return null;
        int id;
        try {
            id = Integer.parseInt(identity.id());
        } catch (NumberFormatException ignored) {
            return null;
        }
        if (id <= 0) return null;
        String year = candidate.year() > 0 ? Integer.toString(candidate.year()) : "";
        return new TmdbItem(id, type, candidate.title(), year, "", candidate.poster(), "");
    }

    public void showCommentsDialog() {
        if (!isBound() || query == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (commentsDialog != null && commentsDialog.isShowing()) return;
        dismissDialog();
        commentsDialog = MetadataCommentsDialog.show(activity, engine.repository, resource, query);
    }

    public void showPeopleDialog() {
        if (!isBound() || query == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (peopleDialog != null && peopleDialog.isShowing()) return;
        dismissDialog();
        engine.suspendPeopleContent();
        Resource requested = resource;
        peopleDialog = MetadataPeopleDialog.show(activity, engine.repository, requested, query,
                () -> engine.current.get(requested), engine.peopleWorker, engine.ui);
        peopleDialog.setOnDismissAction(engine::resumePeopleContent);
    }

    public void reset() {
        if (closed) return;
        dismissDialog();
        resource = null;
        query = null;
        engine.reset();
    }

    public void close() {
        if (closed) return;
        closed = true;
        stopObservingPolicy();
        dismissDialog();
        resource = null;
        query = null;
        engine.close();
        activity.getLifecycle().removeObserver(this);
    }

    @Override public void onDestroy(LifecycleOwner owner) { close(); }
    @Override public void onStop(LifecycleOwner owner) {
        stoppedPolicyRevision = MetadataPreferences.policyRevision();
        String tmdbConfig = Prefers.getString("tmdb_config");
        stoppedTmdbConfig = tmdbConfig == null ? "" : tmdbConfig;
        stopObservingPolicy();
        dismissDialog();
        engine.invalidate();
    }

    @Override public void onStart(LifecycleOwner owner) {
        if (!observingPolicy) {
            observingPolicy = true;
            Prefers.getPrefers().registerOnSharedPreferenceChangeListener(policyPreferences);
        }
        if (stoppedTmdbConfig != null && (stoppedPolicyRevision != MetadataPreferences.policyRevision()
                || !Objects.equals(stoppedTmdbConfig, Prefers.getString("tmdb_config")))) {
            engine.refreshPolicy();
        } else {
            engine.refresh();
        }
        stoppedTmdbConfig = null;
    }

    private void stopObservingPolicy() {
        if (!observingPolicy) return;
        observingPolicy = false;
        Prefers.getPrefers().unregisterOnSharedPreferenceChangeListener(policyPreferences);
        policyUi.removeCallbacksAndMessages(null);
    }
    public boolean isBound() { return !closed && engine.isBound(); }

    private void dismissDialog() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
        dismissComments();
        if (peopleDialog != null) peopleDialog.dismiss();
        peopleDialog = null;
    }

    private void dismissComments() {
        if (commentsDialog != null) commentsDialog.dismiss();
        commentsDialog = null;
    }

    static final class Engine {
        interface CurrentResource { Resource get(Resource requested); }
        interface Enabled { boolean get(); }
        private final MetadataRepository repository;
        private final Executor worker, ui, peopleWorker;
        private boolean peopleContentSuspended;
        private final CurrentResource current;
        private final Enabled enabled;
        private final Consumer<DetailMetadata> render;
        private final Consumer<List<String>> renderPhotos;
        private Consumer<MetadataDetailContent> renderContent;
        private final LongSupplier revision;
        private FutureTask<Void> pending;
        private FutureTask<Void> pendingRatings;
        private FutureTask<Void> pendingPhotos;
        private Resource resource;
        private Query query;
        private DetailMetadata raw, tmdb;
        private Identity tmdbIdentity;
        private String trustedImdbId = "";
        private long token;
        private boolean closed;

        Engine(MetadataRepository repository, Executor worker, Executor ui, CurrentResource current,
               Enabled enabled, Consumer<DetailMetadata> render) {
            this(repository, worker, ui, current, enabled, () -> 0L, render, null);
        }

        Engine(MetadataRepository repository, Executor worker, Executor ui, CurrentResource current,
               Enabled enabled, LongSupplier revision, Consumer<DetailMetadata> render) {
            this(repository, worker, ui, current, enabled, revision, render, null);
        }

        Engine(MetadataRepository repository, Executor worker, Executor ui, CurrentResource current,
               Enabled enabled, LongSupplier revision, Consumer<DetailMetadata> render,
               Consumer<List<String>> renderPhotos) {
            this.revision = revision;
            this.repository = repository;
            this.worker = worker;
            this.peopleWorker = com.google.common.util.concurrent.MoreExecutors.newSequentialExecutor(worker);
            this.ui = ui;
            this.current = current;
            this.enabled = enabled;
            this.render = render;
            this.renderPhotos = renderPhotos;
        }

        synchronized void bind(Resource resource, Query query, DetailMetadata raw, DetailMetadata tmdb) {
            if (closed) return;
            this.resource = resource;
            this.query = query;
            this.raw = raw == null ? DetailMetadata.EMPTY : raw;
            this.tmdb = tmdb;
            this.tmdbIdentity = null;
            this.trustedImdbId = "";
            invalidate();
            clearPhotos(token);
            resolve(token);
        }

        synchronized void updateTmdb(DetailMetadata value) { updateTmdb(value, null, ""); }

        synchronized void updateTmdb(DetailMetadata value, Identity identity, String imdbId) {
            if (closed || resource == null) return;
            // Identity check: a manual re-match to a different work must not
            // keep showing the previous work's overlay (ratings and external
            // links included) while the new one resolves.
            boolean changedIdentity = tmdbIdentity != null && !Objects.equals(tmdbIdentity, identity);
            tmdb = value;
            tmdbIdentity = identity;
            trustedImdbId = imdbId == null ? "" : imdbId;
            invalidate();
            // deliver(token, null) also clears photos/content, so the
            // clearPhotos branch is only needed when identity is unchanged.
            if (changedIdentity) deliver(token, null);
            else clearPhotos(token);
            resolve(token);
        }

        synchronized void refresh() {
            if (closed || resource == null) return;
            invalidate();
            clearPhotos(token);
            resolve(token);
        }

        synchronized void refreshPolicy() {
            if (closed || resource == null) return;
            invalidate();
            deliver(token, null);
            resolve(token);
        }
        synchronized void suspendPeopleContent() {
            peopleContentSuspended = true;
            if (pendingPhotos != null) pendingPhotos.cancel(true);
            pendingPhotos = null;
        }

        synchronized void resumePeopleContent() {
            if (!peopleContentSuspended) return;
            peopleContentSuspended = false;
            refresh();
        }

        synchronized void invalidate() {
            ++token;
            if (pending != null) pending.cancel(true);
            if (pendingRatings != null) pendingRatings.cancel(true);
            if (pendingPhotos != null) pendingPhotos.cancel(true);
            pending = null;
            pendingRatings = null;
            pendingPhotos = null;
        }
        synchronized boolean isBound() {
            return !closed && resource != null && resource.valid() && resource.equals(current.get(resource));
        }

        synchronized void reset() {
            if (closed) return;
            invalidate();
            long expected = token;
            resource = null; query = null; raw = null; tmdb = null;
            deliver(expected, null);
        }

        synchronized void close() {
            invalidate();
            closed = true;
            resource = null; query = null; raw = null; tmdb = null;
        }

        private void deliver(long expected, DetailMetadata value) {
            ui.execute(() -> {
                synchronized (Engine.this) {
                    if (!closed && token == expected) {
                        render.accept(value);
                        if (renderPhotos != null) renderPhotos.accept(List.of());
                        if (renderContent != null) renderContent.accept(MetadataDetailContent.EMPTY);
                    }
                }
            });
        }

        private void resolve(long expected) {
            Resource requested = resource;
            Query requestedQuery = query;
            DetailMetadata requestedRaw = raw, requestedTmdb = tmdb;
            Identity requestedIdentity = tmdbIdentity;
            String requestedImdbId = trustedImdbId;
            if (!isBound() || requestedQuery == null || !enabled.get()) {
                ui.execute(() -> {
                    synchronized (Engine.this) {
                        if (!closed && token == expected) {
                            render.accept(null);
                            if (renderPhotos != null) renderPhotos.accept(List.of());
                            if (renderContent != null) renderContent.accept(MetadataDetailContent.EMPTY);
                        }
                    }
                });
                return;
            }
            Map<Source, Availability> available = availability(requested);
            Identity pin = repository.pinned(requested);
            long policyRevision = revision.getAsLong();
            pending = new FutureTask<>(() -> {
                synchronized (Engine.this) {
                    if (closed || token != expected || !isBound() || revision.getAsLong() != policyRevision
                            || Thread.currentThread().isInterrupted()) return null;
                }
                // Phase 1 renders the overlay without the MDBList/OMDb chain;
                // phase 2 (below) merges platform ratings in when they land,
                // so slow rating providers never block detail rendering.
                boolean deferRatings = repository.platformRatingsAvailable();
                DetailMetadata result = repository.resolve(requested, requestedQuery, requestedRaw, requestedTmdb,
                        requestedIdentity, requestedImdbId, !deferRatings);
                if (Thread.currentThread().isInterrupted()) return null;
                ui.execute(() -> {
                    synchronized (Engine.this) {
                        if (closed || token != expected || !requested.equals(resource) || !isBound()
                                || revision.getAsLong() != policyRevision) return;
                        if (!Objects.equals(pin, repository.pinned(requested))) return;
                        if (!enabled.get() || !available.equals(availability(requested))) {
                            render.accept(null);
                            if (renderPhotos != null) renderPhotos.accept(List.of());
                            if (renderContent != null) renderContent.accept(MetadataDetailContent.EMPTY);
                            return;
                        }
                        render.accept(result.equals(requestedRaw) ? null : result);
                        schedulePhotos(expected, requested, requestedQuery, requestedTmdb, pin, available, policyRevision);
                        if (deferRatings) schedulePlatformRatings(expected, requested, requestedQuery, requestedRaw,
                                requestedTmdb, requestedIdentity, requestedImdbId, result, pin, available, policyRevision);
                    }
                });
                return null;
            });
            worker.execute(pending);
        }

        private void schedulePlatformRatings(long expected, Resource requested, Query requestedQuery,
                                             DetailMetadata requestedRaw, DetailMetadata requestedTmdb,
                                             Identity requestedIdentity, String requestedImdbId,
                                             DetailMetadata base, Identity pin,
                                             Map<Source, Availability> available, long policyRevision) {
            if (closed || token != expected || !isBound() || revision.getAsLong() != policyRevision) return;
            pendingRatings = new FutureTask<>(() -> {
                synchronized (Engine.this) {
                    if (closed || token != expected || !isBound() || revision.getAsLong() != policyRevision
                            || Thread.currentThread().isInterrupted()) return null;
                }
                DetailMetadata full = repository.resolve(requested, requestedQuery, requestedRaw, requestedTmdb,
                        requestedIdentity, requestedImdbId, true);
                if (Thread.currentThread().isInterrupted()) return null;
                // Videos ride along with the platform phase too: keep the
                // phase-1 list unless the full resolve produced its own, so
                // merging ratings never drops base videos (the shorter
                // DetailMetadata constructor defaults videos to empty).
                java.util.List<com.github.maoyingshi.osc.tv.bean.TmdbVideo> videos =
                        full.videos().isEmpty() ? base.videos() : full.videos();
                if (full.ratings().equals(base.ratings()) && full.ratingLinks().equals(base.ratingLinks())
                        && videos.equals(base.videos())) return null;
                // Merge only ratings/links/videos into the already-rendered
                // overlay so text fields do not flicker or reset when
                // scores arrive.
                DetailMetadata merged = new DetailMetadata(base.title(), base.overview(), base.poster(),
                        base.backdrop(), base.year(), base.genre(), base.region(), base.actors(),
                        base.directors(), null, full.ratings(), base.photos(), full.ratingLinks(), videos);
                ui.execute(() -> {
                    synchronized (Engine.this) {
                        if (closed || token != expected || !requested.equals(resource) || !isBound()
                                || revision.getAsLong() != policyRevision) return;
                        if (!Objects.equals(pin, repository.pinned(requested))) return;
                        if (!enabled.get() || !available.equals(availability(requested))) return;
                        render.accept(merged.equals(requestedRaw) ? null : merged);
                    }
                });
                return null;
            });
            worker.execute(pendingRatings);
        }

        private void schedulePhotos(long expected, Resource requested, Query requestedQuery, DetailMetadata requestedTmdb,
                                   Identity pin, Map<Source, Availability> available, long policyRevision) {
            if (peopleContentSuspended || (renderPhotos == null && renderContent == null) || closed || token != expected || !isBound() || revision.getAsLong() != policyRevision
                    || !Objects.equals(pin, repository.pinned(requested))) return;
            pendingPhotos = new FutureTask<>(() -> {
                synchronized (Engine.this) {
                    if (peopleContentSuspended || closed || token != expected || !isBound() || revision.getAsLong() != policyRevision
                            || Thread.currentThread().isInterrupted()) return null;
                }
                MetadataDetailContent content = renderContent == null ? null
                        : MetadataDetailContent.load(repository, requested, requestedQuery, requestedTmdb);
                List<String> photos = content == null ? repository.resolvePhotos(requested, requestedQuery, requestedTmdb) : content.photos();
                if (Thread.currentThread().isInterrupted()) return null;
                ui.execute(() -> {
                    synchronized (Engine.this) {
                        if (peopleContentSuspended || closed || token != expected || !requested.equals(resource) || !isBound()
                                || revision.getAsLong() != policyRevision || !Objects.equals(pin, repository.pinned(requested))) return;
                        if (!enabled.get() || !available.equals(availability(requested))) {
                            if (renderPhotos != null) renderPhotos.accept(List.of());
                            if (renderContent != null) renderContent.accept(MetadataDetailContent.EMPTY);
                            return;
                        }
                        if (renderPhotos != null) renderPhotos.accept(photos);
                        if (renderContent != null && content != null) renderContent.accept(content);
                    }
                });
                return null;
            });
            peopleWorker.execute(pendingPhotos);
        }

        private void clearPhotos(long expected) {
            if (renderPhotos == null && renderContent == null) return;
            ui.execute(() -> {
                synchronized (Engine.this) {
                    if (!closed && token == expected) {
                        if (renderPhotos != null) renderPhotos.accept(List.of());
                        if (renderContent != null) renderContent.accept(MetadataDetailContent.EMPTY);
                    }
                }
            });
        }

        private Map<Source, Availability> availability(Resource value) {
            EnumMap<Source, Availability> result = new EnumMap<>(Source.class);
            for (Source source : Source.values()) result.put(source, repository.availability(value, source));
            return result;
        }
    }
}
