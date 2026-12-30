package com.github.maoyingshi.osc.tv.module;

import java.util.HashMap;
import java.util.Map;

/**
 * 模块下载的进行中状态：应用级单例。
 *
 * <p>下载跑在应用级线程池里，与 Activity 生命周期无关；状态放 Activity 实例字段时，
 * 用户中途离页导致 Activity 销毁重建会丢进度显示、且“已有下载在跑”的守卫失效，
 * 可能对同一文件再起一个下载、两线程同时写同一个目标文件。状态放这里：重建后仍显示
 * 进行中的下载，重复下载仍被拦住。
 *
 * <p>调用方约定：开始下载调 {@link #register}，结束（成功/失败/取消）调
 * {@link #unregister}；不调 unregister 的状态会一直残留、拦住后续下载。
 */
public final class ModuleDownloadState {

    /** 单条下载的状态快照（只读视图；写入口只在下方同步方法里）。 */
    public static final class State {
        public int percent = -1;
        public long done;
        public long total;
        public ModuleProgress.Stage stage;

        State copy() {
            State copy = new State();
            copy.percent = percent;
            copy.done = done;
            copy.total = total;
            copy.stage = stage;
            return copy;
        }
    }

    private static final ModuleDownloadState INSTANCE = new ModuleDownloadState();

    public static ModuleDownloadState get() {
        return INSTANCE;
    }

    /** 下载中：模块 id → 状态；同时作为“有下载在跑”的 guard。 */
    private final Map<String, State> downloading = new HashMap<>();
    private final Map<String, ModuleProgress.CancellationToken> tokens = new HashMap<>();

    private ModuleDownloadState() {
    }

    public synchronized void register(String key, ModuleProgress.CancellationToken token) {
        State state = new State();
        state.percent = 0;
        downloading.put(key, state);
        tokens.put(key, token);
    }

    /**
     * 原子登记忙碌态：已有下载/导入在跑时返回 false 不登记。
     * 此前调用方先 isEmpty 检查、进后台线程才 register，两步
     * 之间第二个下载/导入/删除能插进来并发装删同一组件；
     * 本地导入此前甚至不登记，导入中能再点下载/删除/再导入。
     */
    public synchronized boolean tryRegister(String key,
                                            ModuleProgress.CancellationToken token) {
        if (!downloading.isEmpty()) return false;
        register(key, token);
        return true;
    }

    public synchronized void unregister(String key) {
        downloading.remove(key);
        tokens.remove(key);
    }

    public synchronized boolean isEmpty() {
        return downloading.isEmpty();
    }

    /** 取一份快照（调用方只读）；无此 key 返回 null。 */
    public synchronized State snapshot(String key) {
        State state = downloading.get(key);
        return state == null ? null : state.copy();
    }

    public synchronized void updateProgress(String key, long done, long total) {
        State state = downloading.get(key);
        if (state == null) return;
        state.done = done;
        state.total = total;
        state.percent = total > 0 ? (int) (done * 100L / total) : -1;
    }

    public synchronized void updateStage(String key, ModuleProgress.Stage stage) {
        State state = downloading.get(key);
        if (state == null) return;
        state.stage = stage;
    }

    public synchronized ModuleProgress.CancellationToken token(String key) {
        return tokens.get(key);
    }
}
