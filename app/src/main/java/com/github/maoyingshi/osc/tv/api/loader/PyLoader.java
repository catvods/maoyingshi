package com.github.maoyingshi.osc.tv.api.loader;

import android.text.TextUtils;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.chaquo.Loader;
import com.github.maoyingshi.osc.tv.exception.ExtractException;
import com.github.maoyingshi.osc.tv.module.ModuleDefinition;
import com.github.maoyingshi.osc.tv.module.ModuleManager;
import com.github.maoyingshi.osc.tv.module.ModulePrompt;
import com.github.maoyingshi.osc.tv.module.ModuleUnavailableException;
import com.github.maoyingshi.osc.tv.setting.PreloadSetting;
import com.github.maoyingshi.osc.tv.utils.GithubProxy;
import com.github.catvod.crawler.SpiderNull;
import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderDebug;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class PyLoader {

    private static final String PY_TAG = "python-spider";

    private final BaseLoader.ScriptSpiders spiders = new BaseLoader.ScriptSpiders("py", com.github.maoyingshi.osc.tv.chaquo.Spider.class);
    private final Loader loader;
    private record Revision(Spider spider, String digest) {}
    private final ConcurrentHashMap<SpiderCache.Key, Revision> revisions = new ConcurrentHashMap<>();
    /** 最近一次 init 失败（按槽位键）：降级 SpiderNull 会让首页一片空白无提示，
     *  改为返回抛 ExtractException 的 FailingSpider 把错误浮到界面。 */
    private final ConcurrentHashMap<String, Throwable> initErrors = new ConcurrentHashMap<>();

    public PyLoader() {
        this(createLoader());
    }

    /** Python 是可选模块：不可用时按状态明确提示（可点击直达模块页），不静默失败。 */
    private static Loader createLoader() {
        requirePython();
        Loader loader = new Loader();
        // Python 已在本进程启动标记：组件页装/删/关 Python 时
        // 凭此提示重启后完全生效（解释器无法热卸载/热替换）。
        ModuleManager.getInstance(App.get())
                .markLoadedInProcess(ModuleDefinition.PYTHON.id);
        return loader;
    }

    /**
     * 每次取源都重新把关：运行中关/删 Python 后当前进程立即回到提示态，
     * 不再用已缓存的 Loader/spider 继续跑（已打开播放页手里的 spider 实例
     * 无法召回，下一次取源/代理请求起生效）。普通（非 Python）源不经过这里。
     */
    private static void requirePython() {
        try {
            ModuleManager.requireInstalled(App.get(), ModuleDefinition.PYTHON);
        } catch (ModuleUnavailableException unavailable) {
            ModulePrompt.showUnavailableFromForeground(unavailable);
            throw unavailable;
        }
    }

    PyLoader(Loader loader) {
        this.loader = loader;
        // 依赖脚本（getDependence）与主脚本同链：chaquo 层够不着 app 的
        // GithubProxy，把镜像链拉取注入 Loader，Spider.download 经它取
        // 依赖（测速排名+轮询+内容校验），不再直连写错误页毒化缓存。
        Loader.setScriptFetcher(url -> GithubProxy.fetchText(url, 15 * 1000L,
                source -> GithubProxy.isPlausiblePythonScript(source, false)));
    }

    PyLoader successor() {
        return new PyLoader(loader);
    }

    Runnable retire() {
        Runnable cleanup = spiders.retire();
        revisions.clear();
        initErrors.clear();
        return cleanup;
    }

    Runnable clearNowAndReturnCleanup() { return retire(); }

    public void clear() { retire().run(); }

    public void setRecent(String recent) {
        setRecent("", recent);
    }

    /**
     * 与 {@link JsLoader#setRecent(String, String)} 同构：spiders 按
     * {@link BaseLoader#slot(String, String)} 建键，proxy() 又用 recent 查同一张表，
     * 所以 recent 也必须是槽位键，否则桥接配置的 ?do=py 查不到自己或命中激活配置的同名站源。
     */
    public void setRecent(String namespace, String key) {
        spiders.setRecent(BaseLoader.slot(namespace, key));
    }

    /** 缓存键可能带命名空间前缀；对外的"活动插件"仍按脚本自己的 key 报告。 */
    public java.util.Set<String> activeKeys() {
        return BaseLoader.baseKeys(spiders.activeKeys());
    }

    private SpiderCache.Key identity(String key, String api, String ext) {
        return new SpiderCache.Key(key, api, normalizeExt(ext), null);
    }

    public Spider getSpider(String key, String api, String ext) {
        return getSpider("", key, api, ext);
    }

    /**
     * 按 (命名空间, siteKey) 取 spider：桥接解析非激活配置时不能写进激活配置的槽位，
     * 否则 A、B 两个配置的同名站点会互相串源。空命名空间等于原来的行为。
     *
     * <p>初始化失败不缓存：SpiderInit.create 失败时返回 null，不发布进缓存，下次访问会重试。
     */
    public Spider getSpider(String namespace, String key, String api, String ext) {
        // loader 为 null 只出现在单测替身（createSpider 被覆写、无 chaquo 运行时），
        // 真实路径 loader 恒非空，把关不因此放松。
        if (loader != null) requirePython();
        String slot = BaseLoader.slot(namespace, key);
        SpiderCache.Key identity = identity(slot, api, ext);
        // 已 destroy 的实例若还留在缓存里（配置刷新/切源竞态），复用只会命中死对象
        // （2026-12-22 真机 PyObject is closed）：取用前淘汰，让下面重建活实例。
        Spider cached = spiders.getIfPresent(identity);
        if (cached instanceof com.github.maoyingshi.osc.tv.chaquo.Spider python && python.isDestroyed()) {
            if (spiders.evict(identity, cached)) {
                SpiderDebug.log(PY_TAG, "evict destroyed spider key=%s", key);
                revisions.remove(identity);
            }
        }
        // 失败负缓存：退避窗口内不重复全量 init（见 SpiderLoadErrors），
        // 但错误仍以 FailingSpider 浮到界面，不静默空白；手动重新加载
        // 走 forceRetry 清退避。
        if (SpiderLoadErrors.shouldSkipInit(slot)) {
            String message = SpiderLoadErrors.message(slot);
            if (message != null) return new FailingSpider(key, "Python 源加载失败：" + message);
            return new SpiderNull();
        }
        Spider spider = spiders.get(identity, key, () -> createSpider(key, api, identity.ext()), e -> {
            initErrors.put(slot, e);
            // A failed bridge init is otherwise hard to attribute: SpiderNull then
            // returns "" for every method, so home/category/search just render empty.
            // Record it under the python-spider tag (already routed to the NETWORK
            // category) and name the callable that failed, because the stack alone
            // does not tell whether it was init(), getDependence() or the import.
            SpiderDebug.log(PY_TAG, "init failed key=%s api=%s error=%s:%s", key,
                    SpiderLoadErrors.sanitize(api), e.getClass().getName(),
                    SpiderLoadErrors.sanitize(e.getMessage()));
            SpiderDebug.log(PY_TAG, e);
            // SpiderDebug.log() is gated on DebugLogStore.acceptsTag(), which is false
            // whenever 调试日志 is off (the default). Relying on it alone would make a
            // failed init invisible in Logcat even though this catch is the only place
            // that explains an all-empty site. Keep the unconditional channel too, as
            // the sibling JsLoader does for its own init failure.
            e.printStackTrace();
            // 需要扩展库而 Python 组件不可用：按组件实际状态弹可点击提示直达组件页。
            ModulePrompt.showPythonExtIfNeeded(e);
            // 登记失败原因：内容入口拿到 SpiderNull 时抛明错，空态显示原因
            // 而不是与源返回空无区别的「暂时没有内容」。
            SpiderLoadErrors.record(slot, SpiderLoadErrors.fingerprint(api, ext, ""), e);
        });
        if (spider instanceof SpiderNull) {
            Throwable error = initErrors.get(slot);
            // init 失败降级成 SpiderNull 时每个方法都返回 ""，首页只剩一片空白、
            // 用户无从知道原因（2026-12-21 真机：装好 Python 模块开 .py 源空白）。
            // 改返回 FailingSpider：内容方法抛 ExtractException，SiteViewModel
            // 已放行该类型，错误文案能原样浮到界面。失败不进 spider 缓存，
            // 退避窗口后下次访问仍重试。
            if (error != null) return new FailingSpider(key, error);
            return spider;
        }
        initErrors.remove(slot);
        SpiderLoadErrors.clear(slot);
        return spider;
    }

    /** init 失败的占位 spider：内容方法统一抛带原因的 ExtractException，不静默空白。 */
    static final class FailingSpider extends Spider {

        private final String message;

        FailingSpider(String key, Throwable error) {
            this.siteKey = key;
            this.message = "Python 源加载失败：" + brief(error);
        }

        FailingSpider(String key, String message) {
            this.siteKey = key;
            this.message = message;
        }

        private ExtractException fail() {
            return new ExtractException(message);
        }

        @Override public String homeContent(boolean filter) throws Exception { throw fail(); }
        @Override public String homeVideoContent() throws Exception { throw fail(); }
        @Override public String categoryContent(String tid, String pg, boolean filter, HashMap<String, String> extend) throws Exception { throw fail(); }
        @Override public String detailContent(List<String> ids) throws Exception { throw fail(); }
        @Override public String searchContent(String key, boolean quick) throws Exception { throw fail(); }
        @Override public String searchContent(String key, boolean quick, String pg) throws Exception { throw fail(); }
        @Override public String playerContent(String flag, String id, List<String> vipFlags) throws Exception { throw fail(); }
        @Override public String liveContent(String url) throws Exception { throw fail(); }
        @Override public String action(String action) throws Exception { throw fail(); }
        @Override public Object[] proxy(Map<String, String> params) throws Exception { throw fail(); }
        @Override public boolean manualVideoCheck() { return false; }
        @Override public boolean isVideoFormat(String url) { return false; }
    }

    /** 错误摘要：Python traceback 取最后一行（异常类型+消息），其余取类名+消息，截断防刷屏。 */
    public static String brief(Throwable error) {
        String text = SpiderLoadErrors.sanitize(error.getMessage());
        if (text == null || text.isBlank()) text = error.getClass().getSimpleName();
        String[] lines = text.strip().split("\\R");
        String last = lines[lines.length - 1].strip();
        if (!last.contains(":")) last = error.getClass().getSimpleName() + ": " + last;
        return last.length() > 300 ? last.substring(0, 300) + "…" : last;
    }

    /**
     * 远程 .py 脚本先经镜像链拉取（测速排名+失败轮询+内容校验，与配置族
     * 同链）：此前 chaquo Loader 直连下载，GitHub raw 直连不通/镜像返回
     * 200 错误页时 init 静默失败，整站只剩空态。校验不止嗅探错误页：
     * JSON 错误体、截断、没有 Spider 类的像脚本坏内容都判失败并换下一个
     * 候选（含直连），不拿坏内容覆盖好缓存（Loader 侧另有执行失败恢复
     * 缓存的兜底）。非 GitHub 的 .py 源候选只有直连，校验失败同样回落
     * Loader 直连重试+好缓存。本机 /file/ 地址与 assets:// 仍走 Loader
     * 原路径（读盘）。
     */
    private Spider loadSpider(String api) {
        boolean track = PreloadSetting.isNextEpisodePreload();
        if (api != null && (api.startsWith("http://") || api.startsWith("https://"))
                && !api.startsWith("http://127.0.0.1:") && !api.startsWith("http://localhost:")) {
            String source = GithubProxy.fetchText(api, 15 * 1000L,
                    text -> GithubProxy.isPlausiblePythonScript(text, true));
            if (!TextUtils.isEmpty(source)) return loader.spiderWithSource(api, source, track);
        }
        return loader.spider(api, track);
    }

    protected Spider createSpider(String key, String api, String ext) throws Exception {
        return loadSpider(api);
    }

    byte[] verifiedPreloadScript(String key, String api, String ext) {
        // Python 已关/已删时不给隔离预载喂脚本，预载静默回落主进程提示态。
        if (!ModuleManager.getInstance(App.get()).isUsable(ModuleDefinition.PYTHON)) {
            return null;
        }
        SpiderCache.Key identity = identity(key, api, ext);
        Spider active = spiders.getIfPresent(identity);
        if (!(active instanceof com.github.maoyingshi.osc.tv.chaquo.Spider python)) return null;
        byte[] script = loader.verifiedPreloadScript(python, api);
        Revision revision = script == null ? null : new Revision(active, digest(script));
        if (!spiders.ifActive(identity, active, () -> {
            if (revision == null) revisions.remove(identity);
            else revisions.put(identity, revision);
        })) return null;
        return script;
    }

    String currentPreloadRevision(String key, String api, String ext) {
        SpiderCache.Key identity = identity(key, api, ext);
        Revision revision = revisions.get(identity);
        return revision != null && revision.spider() == spiders.getIfPresent(identity) ? revision.digest() : null;
    }

    static String digest(byte[] bytes) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte value : hash) hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException unavailable) { return null; }
    }

    private String normalizeExt(String ext) {
        String value = ext == null ? "" : ext.trim();
        // Many live Python spiders treat ext as an option object and call .get().
        // TV-style configs commonly express an empty extension as [], which would
        // otherwise deserialize to a list and crash those spiders during init.
        return "[]".equals(value) ? "{}" : ext;
    }

    public Object[] proxy(Map<String, String> params) throws Exception {
        // 运行中关/删 Python 后代理请求同样回到提示态（见 requirePython）。
        if (loader != null) requirePython();
        return spiders.proxy(params);
    }
}
