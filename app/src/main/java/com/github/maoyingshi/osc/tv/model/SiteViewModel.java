package com.github.maoyingshi.osc.tv.model;

import androidx.arch.core.executor.ArchTaskExecutor;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.Constant;
import com.github.maoyingshi.osc.tv.api.SiteApi;
import com.github.maoyingshi.osc.tv.api.config.VodConfig;
import com.github.maoyingshi.osc.tv.bean.Result;
import com.github.maoyingshi.osc.tv.bean.Site;
import com.github.maoyingshi.osc.tv.bean.Vod;
import com.github.maoyingshi.osc.tv.event.RefreshEvent;
import com.github.maoyingshi.osc.tv.exception.ExtractException;
import com.github.maoyingshi.osc.tv.module.ModuleNotInstalledException;
import com.github.maoyingshi.osc.tv.module.ModulePrompt;
import com.github.maoyingshi.osc.tv.module.ModuleUnavailableException;
import com.github.maoyingshi.osc.tv.playback.PlaybackResult;
import com.github.maoyingshi.osc.tv.playback.vod.VodDetailRecovery;
import com.github.maoyingshi.osc.tv.playback.vod.VodEpisodeQueue;
import com.github.maoyingshi.osc.tv.playback.vod.VodPlayRequest;
import com.github.maoyingshi.osc.tv.playback.vod.VodPlaybackController;
import com.github.maoyingshi.osc.tv.player.karaoke.KaraokeResult;
import com.github.maoyingshi.osc.tv.playback.vod.VodEpisodeQueue;
import com.github.maoyingshi.osc.tv.player.Source;
import com.github.maoyingshi.osc.tv.player.extractor.Thunder;
import com.github.maoyingshi.osc.tv.player.karaoke.KaraokeResult;
import com.github.maoyingshi.osc.tv.setting.PlayerSetting;
import com.github.maoyingshi.osc.tv.setting.Setting;
import com.github.maoyingshi.osc.tv.setting.SiteBlockSetting;
import com.github.maoyingshi.osc.tv.setting.SiteHealthStore;
import com.github.maoyingshi.osc.tv.utils.Notify;
import com.github.maoyingshi.osc.tv.utils.Task;
import com.google.common.util.concurrent.FluentFuture;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.ListeningExecutorService;
import com.google.common.util.concurrent.MoreExecutors;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public class SiteViewModel extends ViewModel {

    private final MutableLiveData<Result> result;
    private final MutableLiveData<Result> player;
    private final MutableLiveData<Result> search;
    private final MutableLiveData<SearchProgress> searchProgress;
    /** 聚合搜索全军覆没（零结果且有站源失败）时的汇总原因；有结果时为空。 */
    private final MutableLiveData<String> searchFailure;
    private final MutableLiveData<Result> action;

    private final Map<TaskType, ListenableFuture<?>> futures;
    private final Map<TaskType, AtomicInteger> taskIds;
    private final List<Future<?>> searchFuture;
    private final ListeningExecutorService playerExecutor;
    private final ListeningExecutorService isolatedPlayerExecutor;
    private Thunder.Request pendingSource;
    private Result torrentSource;
    private final AtomicInteger searchEpoch;
    private final Object searchLock;
    private record SearchPageKey(String siteKey, String keyword, boolean quick) { }
    private final Map<SearchPageKey, String> searchPageKeywords = new HashMap<>();
    private final Object isolatedPlayerLock;
    private final VodPlaybackController playback = new VodPlaybackController();
    private final AtomicInteger isolatedPlayerId;
    private ListeningExecutorService searchExecutor;
    private ListenableFuture<Result> isolatedPlayerFuture;
    private final Executor callbackExecutor;
    private final HomeLoader homeLoader;
    private final Consumer<String> errorNotifier;
    private boolean loadingHome;
    private final Object playerLifecycleLock;
    private final AtomicLong activePlayerSourceOwner;
    private final AtomicLong boundPlayerSourceOwner;
    private volatile int activePlayerResultId;
    private KaraokeResult karaokeResult;
    private int karaokeResultAction;
    /**
     * onCleared() 会用 shutdownNow() 终止两个串行执行器。此后任何 submit 都会抛
     * RejectedExecutionException，并顺着宿主（播放页、阅读器）的调用栈冒出去打崩 App。
     * 清理后的提交一律降级为「本次请求作废」：调用方拿到取消结果或直接不发请求，
     * 宿主不再需要为 ViewModel 的生命周期兜异常。
     */
    private volatile boolean cleared;

    interface HomeLoader {
        Result load(Site site) throws Exception;
    }

    public SiteViewModel() {
        this(App::post, SiteApi::homeContent, Notify::show);
    }

    SiteViewModel(Executor callbackExecutor, HomeLoader homeLoader, Consumer<String> errorNotifier) {
        result = new MutableLiveData<>();
        player = new MutableLiveData<>();
        search = new MutableLiveData<>();
        searchProgress = new MutableLiveData<>();
        searchFailure = new MutableLiveData<>();
        action = new MutableLiveData<>();
        searchEpoch = new AtomicInteger(0);
        playerLifecycleLock = new Object();
        activePlayerSourceOwner = new AtomicLong(0L);
        boundPlayerSourceOwner = new AtomicLong(0L);
        searchFuture = new CopyOnWriteArrayList<>();
        searchLock = new Object();
        this.callbackExecutor = Objects.requireNonNull(callbackExecutor);
        this.homeLoader = Objects.requireNonNull(homeLoader);
        this.errorNotifier = Objects.requireNonNull(errorNotifier);
        // Player spiders can share a loopback proxy and may ignore interruption.
        // Keep resolutions serial so a canceled source fully exits before the next starts.
        playerExecutor = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor());
        // The queue resolver must not share the foreground PLAYER slot: a late next-item
        // result must never replace or cancel the item the user explicitly selected.
        isolatedPlayerExecutor = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor());
        isolatedPlayerLock = new Object();
        isolatedPlayerId = new AtomicInteger(0);
        futures = new EnumMap<>(TaskType.class);
        taskIds = new EnumMap<>(TaskType.class);
        for (TaskType type : TaskType.values()) taskIds.put(type, new AtomicInteger(0));
    }

    public LiveData<Result> getResult() {
        return result;
    }

    public LiveData<Result> getPlayer() {
        return player;
    }

    public LiveData<Result> getSearch() {
        return search;
    }

    public LiveData<SearchProgress> getSearchProgress() {
        return searchProgress;
    }

    /** 聚合搜索零结果且有失败时的汇总原因（B10 空态/TV 提示用）。 */
    public LiveData<String> getSearchFailure() {
        return searchFailure;
    }

    public LiveData<Result> getAction() {
        return action;
    }

    public KaraokeResult getKaraokeResult() {
        return karaokeResult;
    }

    public int getKaraokeResultAction() {
        return karaokeResultAction;
    }

    public void setKaraokeResult(KaraokeResult result, int action) {
        karaokeResult = result;
        karaokeResultAction = action;
    }

    public void clearKaraokeResult() {
        karaokeResult = null;
        karaokeResultAction = 0;
    }

    public SiteViewModel init() {
        search.setValue(null);
        searchProgress.setValue(null);
        cancelDetailContent();
        result.setValue(null);
        cancelPlayerContent();
        action.setValue(null);
        return this;
    }

    public void homeContent() {
        loadingHome = true;
        loadHomeContent(VodConfig.get().getHome(), false);
    }

    public void refreshHomeContent(Site site) {
        if (site != null && !site.isEmpty()) loadHomeContent(site, true);
    }

    private void loadHomeContent(Site site, boolean notifyCategories) {
        if (cleared) return;
        AtomicInteger taskId = Objects.requireNonNull(taskIds.get(TaskType.RESULT));
        int currentId = taskId.incrementAndGet();
        ListenableFuture<?> old = futures.get(TaskType.RESULT);
        if (old != null) old.cancel(true);
        String siteKey = site == null ? "" : site.getKey();
        FluentFuture<Result> future = FluentFuture.from(Task.executor().submit(() -> homeLoader.load(site)))
                .withTimeout(Constant.TIMEOUT_VOD, TimeUnit.MILLISECONDS, Task.scheduler());
        futures.put(TaskType.RESULT, future);
        future.addCallback(Task.callback(
                value -> {
                    if (taskId.get() == currentId) onHomeContent(siteKey, value, notifyCategories);
                },
                error -> {
                    if (error instanceof CancellationException) return;
                    if (taskId.get() == currentId) handleHomeError(error);
                }
        ), callbackExecutor);
    }

    private void onHomeContent(String siteKey, Result value, boolean notifyCategories) {
        Result safe = value == null ? Result.empty() : value;
        boolean success = safe.getCode() == 0;
        if (!loadingHome && !success) return;
        loadingHome = false;
        result.setValue(safe);
        if (notifyCategories && success) RefreshEvent.homeContentLoaded(siteKey, safe);
    }

    /**
     * 能原样给用户看的错误文案：爬虫提取失败（ExtractException）与可选模块未安装
     * （ModuleNotInstalledException，如没装 Python 模块开 .py 源）原样显示；
     * 其余异常显示简明根因（类名+首行消息），不再吞成与「源返回空」无区别的
     * 空白——2026-12-21 真机 Python 源全空且无一字提示，就是吞在这里。
     * 短剧等直连 SiteApi 的面共用同一口径。
     */
    public static String userMessage(Throwable error) {
        // 所有分支统一脱敏+截断：带 token 的 api 不原样进 toast/空态，
        // 长原因不溢出。四态指引文案本身无凭据，脱敏不伤它。
        if (error instanceof ExtractException) {
            return com.github.maoyingshi.osc.tv.api.loader.SpiderLoadErrors
                    .userText(error.getMessage());
        }
        ModuleNotInstalledException missing = ModuleNotInstalledException.find(error);
        if (missing != null) {
            return com.github.maoyingshi.osc.tv.api.loader.SpiderLoadErrors
                    .userText(missing.getMessage());
        }
        // Python 扩展库懒 import 缺失（点播 playerContent/searchContent 等方法里
        // 才 import numpy 等）：chaquo 转的是带四态文案的 IllegalStateException，
        // 此前不在放行名单里被吞成空白。识别后浮提示并弹直达模块页对话框。
        ModuleUnavailableException ext =
                ModulePrompt.pythonExtError(error);
        if (ext != null) {
            ModulePrompt.showUnavailableFromForeground(ext);
            return com.github.maoyingshi.osc.tv.api.loader.SpiderLoadErrors
                    .userText(ext.getMessage());
        }
        if (error instanceof java.util.concurrent.TimeoutException) return "加载超时，站源无响应，请重试";
        String message = error.getMessage();
        if (message != null && (message.startsWith("站源加载失败")
                || message.startsWith("该站源") || message.startsWith("站源返回为空"))) return message;
        return "加载失败: " + com.github.maoyingshi.osc.tv.api.loader.SpiderLoadErrors.describe(error);
    }

    private void handleHomeError(Throwable error) {
        boolean publish = loadingHome;
        loadingHome = false;
        String message = userMessage(error);
        // 首页只报一处：已发布空态（B11 显示原因）就不再 toast 同文；
        // 未发布（非首页加载期）才 toast，避免双报刷屏。
        if (publish) result.setValue(message != null ? Result.error(message) : Result.empty());
        else if (message != null) errorNotifier.accept(message);
        error.printStackTrace();
    }

    public void categoryContent(String key, String tid, String page, boolean filter, HashMap<String, String> extend) {
        execute(TaskType.RESULT, result, () -> SiteApi.categoryContent(key, tid, page, filter, extend), null, null, true);
    }

    public void action(String key, String act) {
        execute(TaskType.ACTION, action, () -> SiteApi.action(key, act));
    }

    // A failed detail is not a player failure. Keep the current intent intact until a
    // candidate has passed its own detail check. Only a live foreground request may deliver.
    private DetailLookup detailLookup;

    public void cancelDetailRecovery() {
        DetailLookup lookup = detailLookup;
        detailLookup = null;
        if (lookup != null) lookup.cancel();
    }

    public void recoverDetail(String key, String id, String name, String year,
                              BiConsumer<Vod, Result> callback) {
        cancelDetailRecovery();
        List<Site> sites = new ArrayList<>();
        for (Site site : VodConfig.get().getSites()) {
            // The broken origin site cannot recover itself; keeping
            // it only burns one of the eight search slots.
            if (site.isChangeable() && site.isSearchable() && site.isQuickSearch()
                    && !SiteApi.PUSH.equals(site.getKey())
                    && !site.getKey().equals(key)) sites.add(site);
        }
        SiteHealthStore.sortSites(sites);
        detailLookup = new DetailLookup(new VodDetailRecovery(name, year, key, id), callback);
        detailLookup.start(sites, name);
    }

    private final class DetailLookup {
        final VodDetailRecovery candidates;
        final BiConsumer<Vod, Result> callback;
        final List<Future<?>> jobs = new ArrayList<>();
        final Runnable timeout = () -> finish(null, null);
        int searching;
        boolean probing;

        DetailLookup(VodDetailRecovery candidates, BiConsumer<Vod, Result> callback) {
            this.candidates = candidates;
            this.callback = callback;
        }

        void start(List<Site> sites, String title) {
            int count = Math.min(8, sites.size());
            searching = count;
            App.post(timeout, 10000);
            if (searching == 0) {
                finish(null, null);
                return;
            }
            for (int i = 0; i < count; i++) {
                SearchTask search = SearchTask.create(sites.get(i), title, true);
                run(Task.largeExecutor(), search, 5, result -> {
                    searching--;
                    if (result != null) for (Vod vod : result.getList()) candidates.offer(vod);
                    advance();
                });
            }
        }

        void advance() {
            if (probing) return;
            // Unknown original year: wait for every search so a
            // same-title work from another year cannot slip past
            // accepts() simply by answering first.
            if (searching > 0 && candidates.needsYearDisambiguation()) return;
            Vod next = candidates.next();
            if (next == null) {
                if (searching == 0 || candidates.exhausted()) finish(null, null);
                return;
            }
            probing = true;
            run(Task.executor(), () -> SiteApi.detailContent(next.getSiteKey(), next.getId()), 3, detail -> {
                probing = false;
                Vod item = detail == null || detail.getList().isEmpty() ? null : detail.getVod();
                if (candidates.accepts(next, item)) finish(next, detail);
                else advance();
            });
        }

        void run(ListeningExecutorService executor, Callable<Result> task, int seconds, Consumer<Result> receive) {
            FluentFuture<Result> future = FluentFuture.from(executor.submit(task))
                    .withTimeout(seconds, TimeUnit.SECONDS, Task.scheduler());
            jobs.add(future);
            Consumer<Result> deliver = value -> postToMain(() -> {
                if (detailLookup == this) receive.accept(value);
            });
            future.addCallback(Task.callback(deliver::accept, failure -> deliver.accept(null)),
                    MoreExecutors.directExecutor());
        }

        void finish(Vod candidate, Result detail) {
            if (detailLookup != this) return;
            cancelDetailRecovery();
            callback.accept(candidate, detail);
        }

        void cancel() {
            App.removeCallbacks(timeout);
            for (Future<?> job : jobs) job.cancel(true);
        }
    }

    public void detailContent(String key, String id) {
        detailContent(key, id, false);
    }

    public void detailContent(String key, String id, boolean refresh) {
        execute(TaskType.RESULT, result, () -> {
            try {
                return SiteApi.detailContent(key, id, refresh);
            } catch (Exception e) {
                if (VodDetailRecovery.isDns(e)) return Result.empty().markDetailDnsFailure();
                throw e;
            }
        });
    }

    /** 详情请求作废：只取消在途 RESULT 任务，不动 PLAYER 取流。 */
    public void cancelDetailContent() {
        cancelDetailRecovery();
        Objects.requireNonNull(taskIds.get(TaskType.RESULT)).incrementAndGet();
        ListenableFuture<?> future = futures.remove(TaskType.RESULT);
        if (future != null) future.cancel(true);
    }

    public int getCurrentTaskIdForResult() {
        return Objects.requireNonNull(taskIds.get(TaskType.RESULT)).get();
    }

    public int getCurrentPlayerTaskId() {
        return Objects.requireNonNull(taskIds.get(TaskType.PLAYER)).get();
    }

    public Result getActivePlayerValue() {
        int currentId = getCurrentPlayerTaskId();
        return activePlayerResultId != 0 && activePlayerResultId == currentId ? player.getValue() : null;
    }

    public void stopPlayer() {
        long pendingOwner;
        long boundOwner;
        synchronized (playerLifecycleLock) {
            pendingOwner = activePlayerSourceOwner.getAndSet(0L);
            boundOwner = boundPlayerSourceOwner.getAndSet(0L);
            resetPlayerTaskLocked();
            torrentSource = null;
        }
        if (boundOwner > 0 || pendingOwner > 0) {
            Task.execute(() -> {
                if (boundOwner > 0) stopSource(boundOwner);
                if (pendingOwner > 0 && pendingOwner != boundOwner) stopSource(pendingOwner);
            });
        }
    }

    public void playerContent(String key, String flag, String id) {
        playerContent(key, flag, id, PlayerSetting.getActivePlayer(), null);
    }

    public void playerContent(String key, String flag, String id, SiteApi.PreparedVodPlayer prepared) {
        playerContent(key, flag, id, PlayerSetting.getActivePlayer(), prepared);
    }

    public void playerContent(String key, String flag, String id, int playerType, SiteApi.PreparedVodPlayer prepared) {
        if (cleared || playerExecutor.isShutdown()) return;
        AtomicInteger epoch = Objects.requireNonNull(taskIds.get(TaskType.PLAYER));
        int generation = epoch.incrementAndGet();
        Runnable submit = () -> {
            if (cleared || playerExecutor.isShutdown() || epoch.get() != generation) return;
            playerContentOnMainThread(key, flag, id, playerType, prepared);
        };
        if (ArchTaskExecutor.getInstance().isMainThread()) submit.run();
        else callbackExecutor.execute(submit);
    }

    private void playerContentOnMainThread(String key, String flag, String id, int playerType,
                                           SiteApi.PreparedVodPlayer prepared) {
        if (cleared || playerExecutor.isShutdown()) return;
        VodPlayRequest request = VodPlayRequest.create(key, flag, id);
        synchronized (playerLifecycleLock) {
            if (cleared || playerExecutor.isShutdown()) return;
            int currentId = resetPlayerTaskLocked();
            playback.requestPlayer(request);
            Result previous = player.getValue();
            if (previous != null) torrentSource = previous.getTorrentFile() == null ? null : previous;
            Result cached = torrentSource;
            Callable<Result> task = ownedPlayerTask(currentId, () -> {
                Thunder.Request source;
                synchronized (playerLifecycleLock) {
                    if (getCurrentPlayerTaskId() != currentId) throw new CancellationException();
                    source = pendingSource = Source.get().begin();
                }
                Result next = cached == null || prepared != null ? null : cached.continueTorrent(key, flag, id);
                if (next == null) return SiteApi.resolvePlayer(Source.get(), source, key, flag, id, playerType, prepared);
                Source.get().prepareVodPlayback(source);
                next.setUrl(Source.get().resolve(source, next, id, playerType, true));
                return next;
            });
            FluentFuture<Result> future;
            try {
                future = FluentFuture.from(playerExecutor.submit(task))
                        .withTimeout(Constant.TIMEOUT_VOD, TimeUnit.MILLISECONDS, Task.scheduler());
            } catch (RejectedExecutionException clearedExecutor) {
                playback.invalidate();
                return;
            }
            futures.put(TaskType.PLAYER, future);
            future.addCallback(Task.callback(
                    result -> publishPlayer(currentId, new PlaybackResult<>(request, result), null),
                    error -> {
                        String message = userMessage(error);
                        Result failure = message != null ? Result.error(message) : Result.empty();
                        publishPlayer(currentId, new PlaybackResult<>(request, failure), error);
                    }
            ), MoreExecutors.directExecutor());
        }
        player.setValue(null);
    }

    /** 按指定内核取播放地址：取址要按内核区分线路，所以内核必须显式传入而不是读全局默认。 */
    public void playerContent(String key, String flag, String id, int playerType) {
        playerContent(key, flag, id, playerType, null);
    }

    /**
     * 接管预载好的 EXO 播放列表：把已准备好的下一集交到播放器，切集时不再重新取流。
     * 只取消在途 PLAYER 任务（不置空 player 值、不碰代际号），随后在 playerExecutor
     * 上提交播放源切换，最后把预载结果发给播放页。
     * 上游同款还调 playback.invalidate()（VodPlaybackController）；fork 没有该控制器，
     * 其作用（作废旧的取流请求）已由下面的取消在途任务覆盖。
     */
    public void adoptVodPlaylistResult(Result result, VodEpisodeQueue.SourceHandoff handoff) {
        if (handoff == null) return;
        synchronized (playerLifecycleLock) {
            if (cleared || playerExecutor.isShutdown()) return;
            int currentId = resetPlayerTaskLocked();
            torrentSource = null;
            try {
                futures.put(TaskType.PLAYER, playerExecutor.submit(ownedPlayerTask(currentId, () -> {
                    SiteApi.commitExoPlaylistSource(handoff);
                    return null;
                })));
            } catch (RejectedExecutionException clearedExecutor) {
                return;
            }
            activePlayerResultId = currentId;
        }
        player.setValue(result);
    }

    public void adoptOffsetPreloadResult(Result result) {
        if (result == null) return;
        synchronized (playerLifecycleLock) {
            if (cleared) return;
            torrentSource = null;
            activePlayerResultId = resetPlayerTaskLocked();
        }
        player.setValue(result);
    }

    /**
     * 换条目时使旧取流请求失效；LiveData 消费方只接受下一次请求或空值。
     */
    public void cancelPlayerContent() {
        synchronized (playerLifecycleLock) {
            resetPlayerTaskLocked();
            torrentSource = null;
        }
        player.setValue(null);
        futures.remove(TaskType.PLAYER);
    }

    // Cancel only pending work here: Thunder keeps the playing stream until its replacement is published.
    private int resetPlayerTaskLocked() {
        int currentId = Objects.requireNonNull(taskIds.get(TaskType.PLAYER)).incrementAndGet();
        activePlayerResultId = 0;
        playback.invalidate();
        if (pendingSource != null) Source.get().cancel(pendingSource);
        pendingSource = null;
        ListenableFuture<?> future = futures.remove(TaskType.PLAYER);
        if (future != null) future.cancel(true);
        return currentId;
    }

    private void publishPlayer(int currentId, PlaybackResult<VodPlayRequest> result, Throwable error) {
        Thunder.Request source;
        synchronized (playerLifecycleLock) {
            if (getCurrentPlayerTaskId() != currentId) return;
            source = pendingSource;
            if (error instanceof CancellationException) {
                if (source != null) Source.get().cancel(source);
                pendingSource = null;
                return;
            }
            if (error != null && source != null) Source.get().fail(source);
        }
        postToMain(() -> {
            if (getCurrentPlayerTaskId() != currentId) return;
            playback.applyPlayback(result, value -> {
                try {
                    if (error == null) {
                        Source.get().publish(source, value);
                        torrentSource = value.getTorrentFile() == null ? null : value;
                    } else {
                        if (source != null && !Source.get().isCurrent(source)) return;
                        error.printStackTrace();
                    }
                } catch (CancellationException obsolete) {
                    return;
                } finally {
                    if (error != null && source != null) Source.get().cancel(source);
                    if (pendingSource == source) pendingSource = null;
                }
                activePlayerResultId = currentId;
                player.setValue(value);
            });
        });
    }

    protected void postToMain(Runnable action) {
        callbackExecutor.execute(action);
    }

    protected long nextSourceOwner() {
        return Source.get().nextOwner();
    }

    protected void bindSourceOwner(long owner) {
        Source.get().bindOwner(owner);
    }

    protected void clearSourceOwnerBinding() {
        Source.get().clearOwnerBinding();
    }

    protected boolean stopSource(long owner) {
        return Source.get().stopIfOwner(owner);
    }

    protected void recordSearch(Site site, boolean success, int count, long cost, String error) {
        SiteHealthStore.recordSearch(site, success, count, cost, error);
    }

    /**
     * Resolves one future episode without touching the foreground PLAYER LiveData/future.
     *
     * <p>There is deliberately only one isolated request at a time.  Spider implementations
     * may share a loopback proxy and may not stop immediately on interruption, so a dedicated
     * serial executor gives cancellation a safe boundary without allowing it to interfere with
     * the user's current selection.</p>
     */
    public ListenableFuture<Result> playerContentIsolated(
            String key,
            String flag,
            String id,
            int playerType,
            Consumer<Result> onSuccess,
            Consumer<Throwable> onError) {
        if (cleared) return cancelledFuture();
        int requestId = isolatedPlayerId.incrementAndGet();
        cancelIsolatedFuture();
        FluentFuture<Result> future;
        try {
            future = FluentFuture.from(isolatedPlayerExecutor.submit(
                    () -> SiteApi.playerContentIsolated(key, flag, id, playerType)))
                    .withTimeout(Constant.TIMEOUT_VOD, TimeUnit.MILLISECONDS, Task.scheduler());
        } catch (RejectedExecutionException e) {
            // 与 onCleared() 的竞态窗口：执行器已终止，本次请求作废即可。
            return cancelledFuture();
        }
        synchronized (isolatedPlayerLock) {
            isolatedPlayerFuture = future;
        }
        future.addCallback(Task.callback(
                value -> App.post(() -> {
                    if (!isCurrentIsolatedRequest(requestId, future)) return;
                    if (onSuccess != null) onSuccess.accept(value);
                    clearIsolatedFuture(requestId, future);
                }),
                error -> {
                    if (error instanceof CancellationException) return;
                    App.post(() -> {
                        if (!isCurrentIsolatedRequest(requestId, future)) return;
                        if (onError != null) onError.accept(error);
                        clearIsolatedFuture(requestId, future);
                    });
                }
        ), MoreExecutors.directExecutor());
        return future;
    }

    /** 已取消的占位 future：让「ViewModel 已清理」与「请求已作废」在调用方看来是同一件事。 */
    private ListenableFuture<Result> cancelledFuture() {
        return Futures.immediateCancelledFuture();
    }

    /** Cancels only the outstanding next-item resolver, leaving the foreground PLAYER request intact. */
    public void cancelPlayerContentIsolated() {
        isolatedPlayerId.incrementAndGet();
        cancelIsolatedFuture();
    }

    private void cancelIsolatedFuture() {
        ListenableFuture<Result> future;
        synchronized (isolatedPlayerLock) {
            future = isolatedPlayerFuture;
            isolatedPlayerFuture = null;
        }
        if (future != null) future.cancel(true);
    }

    private boolean isCurrentIsolatedRequest(int requestId, ListenableFuture<Result> future) {
        synchronized (isolatedPlayerLock) {
            return isolatedPlayerId.get() == requestId && isolatedPlayerFuture == future;
        }
    }

    private void clearIsolatedFuture(int requestId, ListenableFuture<Result> future) {
        synchronized (isolatedPlayerLock) {
            if (isolatedPlayerId.get() == requestId && isolatedPlayerFuture == future) isolatedPlayerFuture = null;
        }
    }

    public void searchContent(Site site, String keyword, boolean quick, String page) {
        SearchPageKey key = new SearchPageKey(site.getKey(), keyword == null ? "" : keyword, quick);
        SearchTask task;
        int epoch;
        synchronized (searchLock) {
            epoch = searchEpoch.get();
            if ("1".equals(page)) searchPageKeywords.remove(key);
            task = SearchTask.create(site, searchPageKeywords.getOrDefault(key, keyword), quick, page);
        }
        execute(TaskType.RESULT, result, task,
                value -> {
                    rememberSearchKeyword(epoch, task);
                    if (task.hasStarted()) recordSearch(site, true, value.getList().size(), task.elapsedMillis(), "");
                },
                error -> {
                    if (task.hasStarted()) recordSearch(site, false, 0, task.elapsedMillis(), error.getMessage());
                });
    }

    private void rememberSearchKeyword(int epoch, SearchTask task) {
        if (task.fallbackKeyword() == null) return;
        synchronized (searchLock) {
            if (searchEpoch.get() != epoch) return;
            SearchPageKey key = new SearchPageKey(task.site().getKey(), task.keyword(), task.quick());
            searchPageKeywords.put(key, task.fallbackKeyword());
        }
    }

    public void searchContent(List<Site> sites, String keyword, boolean quick) {
        synchronized (searchLock) {
            // 清理后不再新建搜索执行器：否则会为已死的 ViewModel 起一批无人接收的搜索。
            if (cleared) return;
            int epoch = stopSearchLocked();
            // 进入播放也会 stopSearch，返回列表仍需沿用各站首屏命中的词。
            searchPageKeywords.clear();
            List<Site> tasks = new ArrayList<>();
            for (Site site : sites) {
                if (quick && !site.isQuickSearch()) continue;
                tasks.add(site);
            }
            int total = tasks.size();
            AtomicInteger completed = new AtomicInteger();
            searchFailure.postValue("");
            // 单站搜索是显式手动提交，清退避立即重试；聚合多站不逐站
            // 强刷（坏源整排重 init 会把超时叠回来），靠负缓存快速失败
            // 并在零结果时汇总原因，手动下拉/重试由 B10 宿主 force。
            if (total == 1) {
                Site only = tasks.get(0);
                com.github.maoyingshi.osc.tv.api.loader.SpiderLoadErrors.forceRetry(
                        com.github.maoyingshi.osc.tv.api.loader.BaseLoader.slot(only.getNamespace(), only.getKey()));
            }
            // 聚合失败汇总：逐站吞错继续出结果是设计，但零结果时必须
            // 区分「源返回空」与「站源失败」并给出具体原因，不能只剩
            // 「这里什么都没有」。有任一站出结果则不打扰。
            AtomicInteger failures = new AtomicInteger();
            AtomicInteger itemsFound = new AtomicInteger();
            AtomicReference<String> firstFailure = new AtomicReference<>("");
            postSearchProgressStart(epoch, total);
            long outerTimeoutMs = Math.max(TimeUnit.SECONDS.toMillis(45), Constant.TIMEOUT_SEARCH_SITE * 3);
            // A site spider may ignore interruption after its timeout. Isolate every
            // generation so an uncooperative old worker cannot starve the next search;
            // shutdownNow() remains best-effort because the JVM cannot forcibly stop it.
            ListeningExecutorService executor = searchExecutor = Task.newSearchExecutor(Setting.getSearchThread());
            // 聚合搜索逐站吞错是设计（其余站继续出结果），但模块未装（如没装 Python
            // 模块时 .py 站）用户必须知道原因：本轮只提示一次，不逐站刷屏。
            AtomicBoolean modulePromptShown = new AtomicBoolean();
            for (Site site : tasks) {
                SearchTask task = SearchTask.create(site, keyword, quick, "1", () -> searchEpoch.get() != epoch || Thread.currentThread().isInterrupted());
                FluentFuture<Result> future = FluentFuture.from(executor.submit(task)).withTimeout(outerTimeoutMs, TimeUnit.MILLISECONDS, Task.scheduler());
                searchFuture.add(future);
                future.addCallback(Task.callback(
                        result -> {
                            if (searchEpoch.get() != epoch) return;
                            rememberSearchKeyword(epoch, task);
                            if (task.hasStarted()) {
                                recordSearch(site, true, result.getList().size(), task.elapsedMillis(), "");
                            }
                            if (!result.getList().isEmpty()) {
                                itemsFound.addAndGet(result.getList().size());
                            } else if (result.hasMsg()) {
                                // 空结果带原因（spider 吞错/返回为空提示）：
                                // 按失败计入汇总，不当正常无结果。
                                failures.incrementAndGet();
                                firstFailure.compareAndSet("",
                                        site.getDisplayName() + ": " + result.getMsg());
                            }
                            postSearchResult(epoch, result);
                            finishSearchSite(epoch, completed, total, failures, itemsFound, firstFailure, modulePromptShown);
                        },
                        error -> {
                            if (searchEpoch.get() != epoch) return;
                            if (error instanceof CancellationException) return;
                            if (task.hasStarted()) {
                                recordSearch(site, false, 0, task.elapsedMillis(), error.getMessage());
                            }
                            ModuleNotInstalledException missing = ModuleNotInstalledException.find(error);
                            if (missing == null) {
                                // 聚合搜索里扩展懒 import 缺失同样只提示一次，不逐站空白。
                                missing = ModulePrompt.pythonExtError(error);
                                if (missing != null) {
                                    ModulePrompt.showUnavailableFromForeground(
                                            (ModuleUnavailableException) missing);
                                }
                            }
                            if (missing != null && modulePromptShown.compareAndSet(false, true)) {
                                // 回调在搜索执行器线程，Toast 必须切回主线程。
                                ModuleNotInstalledException prompt = missing;
                                App.post(() -> errorNotifier.accept(prompt.getMessage()));
                            }
                            failures.incrementAndGet();
                            // 不再调 userMessage：模块提示已在上面弹过，
                            // 二次调用会重复弹对话框。
                            String reason = missing != null ? missing.getMessage()
                                    : error instanceof java.util.concurrent.TimeoutException
                                            ? "加载超时，站源无响应，请重试"
                                            : error.getMessage() != null
                                                    && error.getMessage().startsWith("站源")
                                                    ? error.getMessage()
                                                    : "加载失败: " + com.github.maoyingshi.osc.tv.api.loader.SpiderLoadErrors.describe(error);
                            firstFailure.compareAndSet("",
                                    site.getDisplayName() + ": " + reason);
                            finishSearchSite(epoch, completed, total, failures, itemsFound, firstFailure, modulePromptShown);
                            error.printStackTrace();
                        }
                ), MoreExecutors.directExecutor());
            }
        }
    }

    private void postSearchResult(int epoch, Result result) {
        postToMain(() -> {
            if (searchEpoch.get() == epoch) search.setValue(result);
        });
    }

    void postSearchProgressStart(int epoch, int total) {
        postToMain(() -> {
            if (searchEpoch.get() == epoch) searchProgress.setValue(SearchProgress.start(total));
        });
    }

    void postSearchProgress(int epoch, AtomicInteger completed, int total) {
        if (searchEpoch.get() != epoch) return;
        completed.incrementAndGet();
        postToMain(() -> {
            if (searchEpoch.get() == epoch) searchProgress.setValue(SearchProgress.of(completed.get(), total));
        });
    }

    int currentSearchEpochForTest() {
        return searchEpoch.get();
    }

    /**
     * 一站搜索结束：推进度；全部结束且零结果、有失败时发汇总原因
     * （searchFailure 给 B10 空态，errorNotifier 给 TV/原生 toast，
     * 模块提示已弹过则不重复 toast）。有结果时保持沉默，逐站失败
     * 不刷屏——那是聚合搜索的既有设计。
     */
    private void finishSearchSite(int epoch, AtomicInteger completed, int total,
                                  AtomicInteger failures, AtomicInteger itemsFound,
                                  AtomicReference<String> firstFailure,
                                  AtomicBoolean modulePromptShown) {
        if (searchEpoch.get() != epoch) return;
        int done = completed.incrementAndGet();
        searchProgress.postValue(SearchProgress.of(done, total));
        if (done < total || itemsFound.get() > 0 || failures.get() == 0) return;
        String summary = total == 1
                ? firstFailure.get()
                : failures.get() + " 个站源搜索失败（其余站源无结果），首个原因：" + firstFailure.get();
        searchFailure.postValue(summary);
        if (!modulePromptShown.get()) App.post(() -> {
            if (searchEpoch.get() == epoch) errorNotifier.accept(summary);
        });
    }

    private void execute(TaskType type, MutableLiveData<Result> liveData, Callable<Result> callable) {
        execute(type, liveData, callable, null, null);
    }

    protected void execute(TaskType type, MutableLiveData<Result> liveData, Callable<Result> callable, Consumer<Result> onSuccess, Consumer<Throwable> onError) {
        execute(type, liveData, callable, onSuccess, onError, false);
    }

    // guardDelivery（本地保留）：分类/详情错误除塞进 Result 外还要直接弹提示，
    // 分类页 UI 不读 msg、只剩空状态（2026-12-22 真机分类空无提示）。
    private void execute(TaskType type, MutableLiveData<Result> liveData, Callable<Result> callable, Consumer<Result> onSuccess, Consumer<Throwable> onError, boolean guardDelivery) {
        if (cleared) return;
        AtomicInteger taskId = Objects.requireNonNull(taskIds.get(type));
        if (type == TaskType.PLAYER) {
            synchronized (playerLifecycleLock) {
                int currentId = resetPlayerTaskLocked();
                submitTask(type, taskId, currentId, liveData, ownedPlayerTask(currentId, callable), onSuccess, onError, guardDelivery);
            }
            return;
        }
        int currentId = taskId.incrementAndGet();
        ListenableFuture<?> old = futures.get(type);
        if (old != null) old.cancel(true);
        submitTask(type, taskId, currentId, liveData, callable, onSuccess, onError, guardDelivery);
    }

    private Callable<Result> ownedPlayerTask(int currentId, Callable<Result> callable) {
        long sourceOwner = nextSourceOwner();
        activePlayerSourceOwner.set(sourceOwner);
        return () -> {
            synchronized (playerLifecycleLock) {
                if (getCurrentPlayerTaskId() != currentId || activePlayerSourceOwner.get() != sourceOwner) {
                    throw new CancellationException("Playback task superseded");
                }
                bindSourceOwner(sourceOwner);
                boundPlayerSourceOwner.set(sourceOwner);
            }
            try {
                return callable.call();
            } finally {
                clearSourceOwnerBinding();
            }
        };
    }

    private void submitTask(TaskType type, AtomicInteger taskId, int currentId, MutableLiveData<Result> liveData, Callable<Result> callable, Consumer<Result> onSuccess, Consumer<Throwable> onError, boolean guardDelivery) {
        ListeningExecutorService executor = type == TaskType.PLAYER ? playerExecutor : Task.executor();
        FluentFuture<Result> future;
        try {
            future = FluentFuture.from(executor.submit(callable)).withTimeout(Constant.TIMEOUT_VOD, TimeUnit.MILLISECONDS, Task.scheduler());
        } catch (RejectedExecutionException e) {
            // 与 onCleared() 的竞态窗口：执行器已终止，本次请求作废即可。
            return;
        }
        futures.put(type, future);
        future.addCallback(Task.callback(
                result -> {
                    if (taskId.get() != currentId) return;
                    if (onSuccess != null) onSuccess.accept(result);
                    deliverResult(type, taskId, currentId, liveData, result);
                },
                error -> {
                    if (taskId.get() != currentId) return;
                    if (error instanceof CancellationException) return;
                    String message = userMessage(error);
                    // 分类/详情（guardDelivery）此前只把错误塞进 Result，分类页 UI
                    // 不读 msg、只剩空状态（2026-12-22 真机分类空无提示）：与首页
                    // handleHomeError 同口径，明确文案直接弹给用户。
                    if (guardDelivery && message != null) errorNotifier.accept(message);
                    if (onError != null) onError.accept(error);
                    Result failure = message != null ? Result.error(message) : Result.empty();
                    deliverResult(type, taskId, currentId, liveData, failure);
                    error.printStackTrace();
                }
        ), MoreExecutors.directExecutor());
    }

    private void deliverResult(TaskType type, AtomicInteger taskId, int currentId, MutableLiveData<Result> liveData, Result value) {
        postToMain(() -> {
            if (taskId.get() != currentId) return;
            if (type == TaskType.PLAYER) activePlayerResultId = currentId;
            liveData.setValue(value);
        });
    }

    void submitPlayerTaskForTest(Callable<Result> callable) {
        execute(TaskType.PLAYER, player, callable, null, null);
    }

    void awaitPlayerExecutorIdleForTest() throws Exception {
        playerExecutor.submit(() -> null).get(3, TimeUnit.SECONDS);
    }

    public int stopSearch() {
        synchronized (searchLock) {
            return stopSearchLocked();
        }
    }

    private int stopSearchLocked() {
        int epoch = searchEpoch.incrementAndGet();
        searchFuture.forEach(future -> future.cancel(true));
        searchFuture.clear();
        if (searchExecutor != null) {
            searchExecutor.shutdownNow();
            searchExecutor = null;
        }
        return epoch;
    }

    @Override
    protected void onCleared() {
        cancelDetailRecovery();
        super.onCleared();
        // 必须先置位再关池：反过来会留下「池已终止但 cleared=false」的窗口。
        cleared = true;
        stopSearch();
        stopPlayer();
        cancelPlayerContentIsolated();
        for (TaskType type : TaskType.values()) {
            if (type == TaskType.PLAYER) continue;
            Objects.requireNonNull(taskIds.get(type)).incrementAndGet();
            ListenableFuture<?> future = futures.remove(type);
            if (future != null) future.cancel(true);
        }
        playerExecutor.shutdownNow();
        isolatedPlayerExecutor.shutdownNow();
    }

    protected enum TaskType {RESULT, PLAYER, ACTION}
}
