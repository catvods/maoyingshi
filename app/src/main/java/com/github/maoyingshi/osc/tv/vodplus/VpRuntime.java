package com.github.maoyingshi.osc.tv.vodplus;

import android.content.Context;
import android.os.Build;
import android.util.Log;

import com.fongmi.vodplus.module.CrawlerEngine;
import com.fongmi.vodplus.module.HostServices;
import com.fongmi.vodplus.module.ModuleEntry;
import com.fongmi.vodplus.module.ModuleEnvironment;
import com.fongmi.vodplus.module.ModuleSource;
import com.fongmi.vodplus.module.NativeLibraries;
import com.fongmi.vodplus.module.SourceRequest;
import com.github.catvod.crawler.Spider;
import com.github.maoyingshi.osc.tv.App;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import dalvik.system.DexClassLoader;

/**
 * VodPlus 模块运行时：已启用模块按需 DexClassLoader 加载（父加载器共享宿主 SDK API、
 * Spider 与 androidx），attach 后注册页面/引擎/详情插槽/站源。
 * 模块在宿主进程运行、是受信任代码扩展不是沙箱（协议明示）；安装时已验签名并展示指纹。
 */
public final class VpRuntime {

    private static final String TAG = "VodPlus";
    private static volatile VpRuntime instance;

    public static final class Loaded {
        public VpStore.Record record;
        public ModuleEntry entry;
        public ModuleEnvironment environment;
        public ClassLoader classLoader;
        public String error;
        VpTasks tasks;
        boolean hostReady;
    }

    private final Context context;
    private final VpStore store;
    private final Map<String, Loaded> loaded = new ConcurrentHashMap<>();
    private final Map<String, List<Runnable>> listeners = new ConcurrentHashMap<>();
    private final List<ModuleSource> sources = new CopyOnWriteArrayList<>();
    private volatile boolean hostReadySent;
    private volatile boolean foreground;
    private final java.util.concurrent.ExecutorService lifecycleQueue =
            java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
                Thread thread = new Thread(task, "vodplus-lifecycle");
                thread.setDaemon(true);
                return thread;
            });

    private VpRuntime(Context context) {
        this.context = context.getApplicationContext();
        this.store = new VpStore(this.context);
        NativeLibraries.install(new NativeLibraries.Provider() {
            @Override public boolean load(String name) throws Exception {
                for (Loaded l : loaded.values()) {
                    File dir = new File(store.nativeDir(l.record.id), abiDir());
                    File so = new File(dir, "lib" + name + ".so");
                    if (!so.isFile()) so = new File(dir, name);
                    if (so.isFile()) { System.load(so.getAbsolutePath()); return true; }
                }
                return false;
            }
            @Override public File asset(String name) throws Exception {
                for (Loaded l : loaded.values()) {
                    File f = new File(store.assetsDir(l.record.id), name);
                    if (f.isFile()) return f;
                    File n = new File(new File(store.nativeDir(l.record.id), abiDir()), name);
                    if (n.isFile()) return n;
                }
                throw new java.io.FileNotFoundException(name);
            }
        });
    }

    public static VpRuntime get() {
        VpRuntime local = instance;
        if (local == null) {
            synchronized (VpRuntime.class) {
                if (instance == null) instance = new VpRuntime(App.get());
                local = instance;
            }
        }
        return local;
    }

    public VpStore store() { return store; }

    static String abiDir() {
        for (String abi : Build.SUPPORTED_ABIS) return abi;
        return "arm64-v8a";
    }

    /** 冷启动/宿主就绪：加载全部已启用模块并发 onHostReady（lifecycle 模块）。 */
    public synchronized void start() {
        // 先清上个进程残留再加载模块：死代理回环地址、已停用模块的独占配置。
        VpProxy.recoverStaleOnProcessStart();
        VpConfig.recoverStaleOnProcessStart(store);
        for (VpStore.Record record : store.records()) {
            if (record.enabled) load(record);
        }
        VpBrowser.installLegado();
        if (!hostReadySent) {
            hostReadySent = true;
            for (Loaded l : loaded.values()) {
                if (l.entry != null && l.record.manifest.lifecycle) {
                    dispatchReady(l);
                }
            }
        }
    }

    public synchronized Loaded load(VpStore.Record record) {
        Loaded existing = loaded.get(record.id);
        if (existing != null && existing.record.versionCode == record.versionCode) return existing;
        if (existing != null) unload(record.id, false);
        Loaded l = new Loaded();
        l.record = record;
        loaded.put(record.id, l);
        try {
            if (record.manifest.isFontOnly() || record.manifest.entry.isEmpty()) return l;
            File packageDir = store.packageDir(record.id);
            StringBuilder dexPath = new StringBuilder();
            File[] files = packageDir.listFiles();
            List<String> dexes = new ArrayList<>();
            if (files != null) for (File f : files) {
                if (f.getName().matches("classes\\d*\\.dex")) dexes.add(f.getAbsolutePath());
            }
            Collections.sort(dexes);
            for (String dex : dexes) {
                if (dexPath.length() > 0) dexPath.append(File.pathSeparator);
                dexPath.append(dex);
            }
            File optimized = new File(store.moduleDir(record.id), "oat");
            optimized.mkdirs();
            String nativePath = new File(store.nativeDir(record.id), abiDir()).getAbsolutePath();
            DexClassLoader loader = new DexClassLoader(dexPath.toString(), optimized.getAbsolutePath(),
                    nativePath, VpRuntime.class.getClassLoader());
            l.classLoader = loader;
            Class<?> clazz = Class.forName(record.manifest.entry, true, loader);
            Object obj = clazz.getDeclaredConstructor().newInstance();
            if (!(obj instanceof ModuleEntry)) throw new IllegalStateException("入口未实现 ModuleEntry");
            l.entry = (ModuleEntry) obj;
            l.environment = new VpEnvironment(this, record, l);
            l.tasks = new VpTasks(() -> loaded.get(record.id) == l && record.enabled,
                    loader, error -> Log.e(TAG, "task " + record.id, error));
            l.entry.attach(l.environment);
        } catch (Throwable e) {
            l.error = String.valueOf(e.getMessage());
            Log.e(TAG, "load " + record.id + " failed", e);
        }
        return l;
    }

    public synchronized void unload(String id, boolean lifecycleDisable) {
        Loaded l = loaded.remove(id);
        sources.removeIf(s -> id.equals(s.moduleId));
        if (l != null && l.tasks != null) l.tasks.close();
        // 即使本进程没加载过（l==null）也要释放：代理标记可能来自上个进程。
        VpProxy.release(id, l == null || l.environment == null ? context : l.environment.context());
        if (VpVpnService.isRunning(id)) VpVpnService.stop(id);
        if (l == null || l.entry == null) return;
        if (l.record.manifest.hasKind("proxy")) {
            runQuietly("stopProxy", l, () -> l.entry.stopProxy());
        }
        if (lifecycleDisable && l.record.manifest.lifecycle) {
            runQuietly("onDisable", l, () -> l.entry.onDisable());
        }
        runQuietly("close", l, () -> l.entry.close());
    }

    public Loaded loaded(String id) {
        Loaded l = loaded.get(id);
        if (l != null) return l;
        VpStore.Record record = store.record(id);
        if (record == null || !record.enabled) return null;
        return load(record);
    }

    public List<Loaded> enabledModules() {
        List<Loaded> out = new ArrayList<>();
        for (VpStore.Record record : store.records()) {
            if (record.enabled) out.add(load(record));
        }
        return out;
    }

    // ---- 生命周期事件（安装/更新/启停/卸载后由管理页调用） ----
    public void afterInstall(String id, boolean update, int previousVersionCode) {
        VpStore.Record record = store.record(id);
        if (record == null) return;
        unload(id, false);
        if (!record.enabled) return;
        Loaded l = load(record);
        if (l.entry == null || !record.manifest.lifecycle) return;
        if (update) runQuietly("onUpdate", l, () -> l.entry.onUpdate(previousVersionCode));
        else runQuietly("onInstall", l, () -> l.entry.onInstall());
        runQuietly("onEnable", l, () -> l.entry.onEnable());
        if (hostReadySent) dispatchReady(l);
    }

    public void afterEnable(String id) {
        VpStore.Record record = store.record(id);
        if (record == null) return;
        Loaded l = load(record);
        if (l.entry != null && record.manifest.lifecycle) {
            runQuietly("onEnable", l, () -> l.entry.onEnable());
            if (hostReadySent) dispatchReady(l);
        }
        fire("modules");
    }

    public void afterDisable(String id) {
        VpConfig.revokeExclusive(id);
        unload(id, true);
        fire("modules");
    }

    public void beforeUninstall(String id) {
        VpConfig.revokeExclusive(id);
        Loaded l = loaded.get(id);
        if (l != null && l.entry != null && l.record.manifest.lifecycle) {
            runQuietly("onDisable", l, () -> l.entry.onDisable());
            runQuietly("onUninstall", l, () -> l.entry.onUninstall());
        }
        unload(id, false);
        fire("modules");
    }

    private interface ThrowingRunnable { void run() throws Exception; }

    /** 生命周期串行分发（工作线程），带模块类加载器。 */
    private void runQuietly(String what, Loaded l, ThrowingRunnable action) {
        lifecycleQueue.execute(() -> {
            ClassLoader previous = Thread.currentThread().getContextClassLoader();
            try {
                if (l.classLoader != null) Thread.currentThread().setContextClassLoader(l.classLoader);
                action.run();
            } catch (Throwable e) {
                Log.e(TAG, what + " " + l.record.id, e);
            } finally {
                Thread.currentThread().setContextClassLoader(previous);
            }
        });
    }

    private void dispatchReady(Loaded l) {
        runQuietly("onHostReady", l, () -> {
            l.entry.onHostReady();
            l.hostReady = true;
            if (l.record.manifest.hasKind("proxy") && VpProxy.shouldResume(l.record.id)) {
                try { l.entry.onProxyEnabled(); } catch (Throwable ignored) {}
                try { l.entry.onProxySettingsChanged(); } catch (Throwable ignored) {}
            }
            if (foreground && l.record.manifest.sdk >= 12) {
                try { l.entry.onHostForeground(); } catch (Throwable ignored) {}
            }
        });
    }

    /** SDK 12 前后台（App Activity 计数去重后调用）：只派发已就绪 lifecycle 模块。 */
    public void onHostVisibility(boolean visible) {
        if (foreground == visible) return;
        foreground = visible;
        for (Loaded l : loaded.values()) {
            if (l.entry == null || !l.hostReady || !l.record.manifest.lifecycle
                    || l.record.manifest.sdk < 12) continue;
            runQuietly(visible ? "onHostForeground" : "onHostBackground", l,
                    visible ? () -> l.entry.onHostForeground() : () -> l.entry.onHostBackground());
        }
    }

    public boolean isForeground() { return foreground; }

    /** SDK 12 低内存：只通知已就绪模块释放可重建缓存。 */
    public void onTrimMemory(int level) {
        for (Loaded l : loaded.values()) {
            if (l.entry == null || !l.hostReady || !l.record.manifest.lifecycle
                    || l.record.manifest.sdk < 12) continue;
            runQuietly("onTrimMemory", l, () -> l.entry.onTrimMemory(level));
        }
    }

    /** 当前默认首页模块（enabled + defaultHome + homeRoute 非空），无则 null。 */
    public VpStore.Record defaultHomeRecord() {
        for (VpStore.Record record : store.records()) {
            if (record.enabled && record.defaultHome
                    && record.manifest.homeRoute != null && !record.manifest.homeRoute.isEmpty()) {
                return record;
            }
        }
        return null;
    }

    /**
     * 默认首页打开失败：计数，连续失败达上限自动解除接管。
     * 返回是否已自动解除（调用方应回落官方首页）。
     */
    public boolean noteHomeFailure(String id, String reason) {
        boolean released = store.noteHomeFailure(id);
        Log.e(TAG, "home takeover failed " + id + ": " + reason
                + (released ? " (auto-released)" : ""));
        if (released) fire("home");
        return released;
    }

    public void noteHomeSuccess(String id) {
        store.clearHomeFailures(id);
    }

    /** 完整皮肤互斥：启用 homeRoute 模块时停用其他完整皮肤并转移默认首页。 */
    public synchronized void enforceSkinExclusive(String keepId) {
        for (VpStore.Record record : store.records()) {
            if (record.id.equals(keepId) || !record.enabled) continue;
            if (record.manifest.homeRoute == null || record.manifest.homeRoute.isEmpty()) continue;
            try {
                store.setEnabled(record.id, false);
                afterDisable(record.id);
            } catch (Exception ignored) {}
        }
    }

    // ---- 事件 ----
    public AutoCloseable listen(String event, Runnable callback) {
        List<Runnable> list = listeners.computeIfAbsent(event, k -> new CopyOnWriteArrayList<>());
        list.add(callback);
        return () -> list.remove(callback);
    }

    public void fire(String event) {
        List<Runnable> list = listeners.get(event);
        if (list == null) return;
        App.post(() -> { for (Runnable r : list) { try { r.run(); } catch (Throwable ignored) {} } });
    }

    // ---- 站源注册 ----
    void registerSource(ModuleSource source) {
        sources.removeIf(s -> s.moduleId.equals(source.moduleId) && s.instanceId.equals(source.instanceId));
        sources.add(source);
        fire("site");
    }

    void removeSource(String moduleId, String instanceId) {
        sources.removeIf(s -> s.moduleId.equals(moduleId) && s.instanceId.equals(instanceId));
        fire("site");
    }

    public List<ModuleSource> sources() { return new ArrayList<>(sources); }

    // ---- 引擎分发 ----
    /** 引擎是站源劫持面：清单未声明 engine 的模块不参与分发。 */
    private static boolean engineAllowed(Loaded l) {
        return l.entry != null && l.record.manifest.canEngine();
    }
    public String normalizeConfig(String content, String sourceUrl) {
        for (Loaded l : enabledModules()) {
            if (!engineAllowed(l)) continue;
            try {
                CrawlerEngine engine = l.entry.engine();
                if (engine == null) continue;
                String normalized = engine.normalizeConfig(content, sourceUrl);
                if (normalized != null) return normalized;
            } catch (Throwable e) {
                Log.e(TAG, "normalizeConfig " + l.record.id, e);
            }
        }
        return null;
    }

    public Spider createSpider(SourceRequest request) {
        for (Loaded l : enabledModules()) {
            if (!engineAllowed(l)) continue;
            try {
                CrawlerEngine engine = l.entry.engine();
                if (engine == null || !engine.supports(request)) continue;
                Spider spider = engine.create(request);
                if (spider != null) return spider;
            } catch (Throwable e) {
                Log.e(TAG, "createSpider " + l.record.id, e);
            }
        }
        return null;
    }

    /** 引擎本地流代理分发：首个非空结果为准。 */
    public Object[] engineProxy(String protocol, Map<String, String> parameters) {
        for (Loaded l : enabledModules()) {
            if (!engineAllowed(l)) continue;
            try {
                CrawlerEngine engine = l.entry.engine();
                if (engine == null) continue;
                Object[] result = engine.proxy(protocol, parameters);
                if (result != null) return result;
            } catch (Throwable e) {
                Log.e(TAG, "engineProxy " + l.record.id, e);
            }
        }
        return null;
    }

    public void engineRecent(String key) {
        for (Loaded l : enabledModules()) {
            if (!engineAllowed(l)) continue;
            try {
                CrawlerEngine engine = l.entry.engine();
                if (engine != null) engine.recent(key);
            } catch (Throwable ignored) {}
        }
    }

    public void engineRelease(String key) {
        for (Loaded l : enabledModules()) {
            if (!engineAllowed(l)) continue;
            try {
                CrawlerEngine engine = l.entry.engine();
                if (engine != null) engine.release(key);
            } catch (Throwable ignored) {}
        }
    }

    public void engineClear() {
        for (Loaded l : loaded.values()) {
            if (!engineAllowed(l)) continue;
            try {
                CrawlerEngine engine = l.entry.engine();
                if (engine != null) engine.clear();
            } catch (Throwable ignored) {}
        }
    }

    HostServices hostServices(String moduleId) {
        return new VpHostServices(this, moduleId);
    }
}
