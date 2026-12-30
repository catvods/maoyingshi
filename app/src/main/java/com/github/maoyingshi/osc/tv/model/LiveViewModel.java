package com.github.maoyingshi.osc.tv.model;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.github.maoyingshi.osc.tv.Constant;
import com.github.maoyingshi.osc.tv.api.LiveApi;
import com.github.maoyingshi.osc.tv.bean.Channel;
import com.github.maoyingshi.osc.tv.bean.Epg;
import com.github.maoyingshi.osc.tv.bean.EpgData;
import com.github.maoyingshi.osc.tv.bean.Live;
import com.github.maoyingshi.osc.tv.bean.Result;
import com.github.maoyingshi.osc.tv.exception.ExtractException;
import com.github.maoyingshi.osc.tv.module.ModuleNotInstalledException;
import com.github.maoyingshi.osc.tv.module.ModulePrompt;
import com.github.maoyingshi.osc.tv.module.ModuleUnavailableException;
import com.github.maoyingshi.osc.tv.utils.Task;
import com.google.common.util.concurrent.FluentFuture;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

public class LiveViewModel extends ViewModel {

    private final MutableLiveData<Boolean> xml;
    private final MutableLiveData<Result> url;
    private final MutableLiveData<Live> live;
    private final MutableLiveData<Epg> epg;

    /** 最近一次节目列表拉取失败的具体原因（换源走完时由界面显示）。 */
    private volatile String lastParseError = "";

    private final Map<TaskType, ListenableFuture<?>> futures;
    private final Map<TaskType, AtomicInteger> taskIds;
    private volatile ZoneId zoneId;

    public LiveViewModel() {
        this.epg = new MutableLiveData<>();
        this.xml = new MutableLiveData<>();
        this.url = new MutableLiveData<>();
        this.live = new MutableLiveData<>();
        this.zoneId = ZoneId.systemDefault();
        this.futures = new EnumMap<>(TaskType.class);
        this.taskIds = new EnumMap<>(TaskType.class);
        for (TaskType type : TaskType.values()) taskIds.put(type, new AtomicInteger(0));
    }

    public LiveData<Result> url() {
        return url;
    }

    public LiveData<Boolean> xml() {
        return xml;
    }

    public LiveData<Epg> epg() {
        return epg;
    }

    public LiveData<Live> live() {
        return live;
    }

    public ZoneId getZoneId() {
        return zoneId;
    }

    public void parse(Live item) {
        execute(TaskType.LIVE, () -> {
            LiveApi.parse(item);
            setTimeZone(item);
            return item;
        }, result -> {
            lastParseError = "";
            live.postValue(result);
        }, error -> {
            // 记下具体原因并仍发空 Live 触发自动换源；换源走完/未开
            // 换源时界面读 lastParseError 显示，不再只剩转圈。此前
            // 原因发到 url 通道会被当播放地址 start()，或被吞成空。
            lastParseError = userMessage(error);
            live.postValue(new Live());
        });
    }

    /** 最近一次 parse 失败原因；成功后清空。界面空态显示用。 */
    public String getLastParseError() {
        return lastParseError;
    }

    public void parseXml(Live item) {
        execute(TaskType.XML, () -> LiveApi.parseXml(item), xml::postValue, error -> xml.postValue(false));
    }

    public void getEpg(Channel item) {
        execute(TaskType.EPG, () -> LiveApi.getEpg(item, zoneId), epg::postValue, error -> epg.postValue(new Epg()));
    }

    public void getUrl(Channel item) {
        execute(TaskType.URL, () -> LiveApi.getUrl(item), url::postValue, this::handleUrlError);
    }

    public void getUrl(Channel item, EpgData data) {
        execute(TaskType.URL, () -> LiveApi.getUrl(item, data), url::postValue, this::handleUrlError);
    }

    private void handleUrlError(Throwable t) {
        // 原因经 Result.error 发到界面，start() 认 hasMsg 显示具体
        // 原因，不再拿空地址去播放。
        url.postValue(Result.error(userMessage(t)));
    }

    /** 能原样给用户看的错误文案（与 SiteViewModel 同口径）：提取失败与模块未安装。 */
    private static String userMessage(Throwable error) {
        if (error instanceof ExtractException) return error.getMessage();
        ModuleNotInstalledException missing = ModuleNotInstalledException.find(error);
        if (missing != null) return missing.getMessage();
        // Python 扩展库懒 import 缺失（直播 liveContent 等方法里
        // 才 import numpy 等）：chaquo 转的是带四态文案的 IllegalStateException，
        // 此前不在放行名单里被吞成空白。识别后浮提示并弹直达模块页对话框。
        ModuleUnavailableException ext =
                ModulePrompt.pythonExtError(error);
        if (ext != null) {
            ModulePrompt.showUnavailableFromForeground(ext);
            return ext.getMessage();
        }
        // 与 SiteViewModel 同口径：其余异常显示简明根因（含 LiveApi
        // 抛的「站源加载失败: …」原文），不再吞成与源返回空无区别的空白。
        if (error instanceof java.util.concurrent.TimeoutException) return "加载超时，站源无响应";
        String message = error.getMessage();
        if (message != null && (message.startsWith("站源加载失败")
                || message.startsWith("该站源"))) return message;
        return "加载失败: " + com.github.maoyingshi.osc.tv.api.loader.SpiderLoadErrors.describe(error);
    }

    private void setTimeZone(Live live) {
        try {
            this.zoneId = live.getTimeZone().isEmpty() ? ZoneId.systemDefault() : ZoneId.of(live.getTimeZone());
        } catch (Exception ignored) {
        }
    }

    private <T> void execute(TaskType type, Callable<T> callable, Consumer<T> onSuccess, Consumer<Throwable> onError) {
        AtomicInteger taskId = taskIds.get(type);
        int currentId = taskId.incrementAndGet();
        ListenableFuture<?> old = futures.get(type);
        if (old != null) old.cancel(true);
        FluentFuture<T> future = FluentFuture.from(Task.executor().submit(callable)).withTimeout(type.timeout, TimeUnit.MILLISECONDS, Task.scheduler());
        futures.put(type, future);
        future.addCallback(Task.callback(
                result -> {
                    if (taskId.get() == currentId) onSuccess.accept(result);
                },
                error -> {
                    if (error instanceof CancellationException) return;
                    if (taskId.get() != currentId) return;
                    onError.accept(error);
                }
        ), MoreExecutors.directExecutor());
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        futures.values().forEach(future -> future.cancel(true));
    }

    private enum TaskType {

        LIVE(Constant.TIMEOUT_LIVE),
        EPG(Constant.TIMEOUT_EPG),
        XML(Constant.TIMEOUT_XML),
        URL(Constant.TIMEOUT_PARSE_LIVE);

        final long timeout;

        TaskType(long timeout) {
            this.timeout = timeout;
        }
    }
}