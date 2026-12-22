package com.github.maoyingshi.osc.tv.api.loader;

import android.text.TextUtils;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.chaquo.Loader;
import com.github.maoyingshi.osc.tv.module.ModuleDefinition;
import com.github.maoyingshi.osc.tv.module.ModuleManager;
import com.github.maoyingshi.osc.tv.module.ModulePrompt;
import com.github.maoyingshi.osc.tv.module.ModuleUnavailableException;
import com.github.maoyingshi.osc.tv.setting.PreloadSetting;
import com.github.maoyingshi.osc.tv.utils.GithubProxy;
import com.github.catvod.crawler.SpiderNull;
import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderDebug;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class PyLoader {

    private static final String PY_TAG = "python-spider";

    private final SpiderRegistry spiders;
    private final Loader loader;
    private volatile String recent;
    private record Revision(Spider spider, String api, String digest) {}
    private final ConcurrentHashMap<String, Revision> revisions = new ConcurrentHashMap<>();

    public PyLoader() {
        this(createLoader());
    }

    /** Python 是可选模块：不可用时按状态明确提示（可点击直达模块页），不静默失败。 */
    private static Loader createLoader() {
        requirePython();
        return new Loader();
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

    PyLoader(PyLoader previous) {
        this(previous.loader);
    }

    private PyLoader(Loader loader) {
        spiders = new SpiderRegistry();
        this.loader = loader;
        // 依赖脚本（getDependence）与主脚本同链：chaquo 层够不着 app 的
        // GithubProxy，把镜像链拉取注入 Loader，Spider.download 经它取
        // 依赖（测速排名+轮询+内容校验），不再直连写错误页毒化缓存。
        Loader.setScriptFetcher(url -> GithubProxy.fetchText(url, 15 * 1000L,
                source -> GithubProxy.isPlausiblePythonScript(source, false)));
    }

    Runnable retire() {
        Runnable cleanup = spiders.retire();
        revisions.clear();
        recent = null;
        return cleanup;
    }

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
        synchronized (spiders) {
            if (!spiders.isClosed()) this.recent = BaseLoader.slot(namespace, key);
        }
    }

    /** 缓存键可能带命名空间前缀；对外的"活动插件"仍按脚本自己的 key 报告。 */
    public java.util.Set<String> activeKeys() {
        return BaseLoader.baseKeys(spiders.activeKeys());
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
        requirePython();
        String slot = BaseLoader.slot(namespace, key);
        // 已 destroy 的实例若还留在缓存里（配置刷新/切源竞态），复用只会命中死对象
        // （上游 2026-12-22 真机 PyObject is closed）：取用前淘汰，让下面重建活实例。
        // 放在负缓存判断之前，否则死实例+退避窗口会直接降级 SpiderNull。
        Spider cached = spiders.getIfPresent(slot);
        if (cached instanceof com.github.maoyingshi.osc.tv.chaquo.Spider python && python.isDestroyed()) {
            if (spiders.evict(slot, cached)) {
                SpiderDebug.log(PY_TAG, "evict destroyed spider key=%s", key);
                revisions.remove(slot);
            }
        }
        // 失败负缓存：退避窗口内不重复全量 init，原因仍在 SpiderLoadErrors
        // 登记里，内容入口照常抛明错；手动重新加载走 forceRetry 清退避。
        if (SpiderLoadErrors.shouldSkipInit(slot)) return new SpiderNull();
        Spider result = spiders.get(slot, () -> loadSpider(api), spider -> {
            spider.siteKey = key;
            spider.init(App.get(), normalizeExt(ext));
        }, e -> {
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
            // 需要 Python 扩展而扩展不可用：按扩展的实际状态弹可点击提示直达模块页。
            ModulePrompt.showPythonExtIfNeeded(e);
            // 登记失败原因：内容入口拿到 SpiderNull 时抛明错，空态显示原因
            // 而不是与源返回空无区别的「暂时没有内容」。
            SpiderLoadErrors.record(slot, SpiderLoadErrors.fingerprint(api, ext, ""), e);
        });
        if (!(result instanceof SpiderNull)) SpiderLoadErrors.clear(slot);
        return result;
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

    byte[] verifiedPreloadScript(String key, String api) {
        // Python 已关/已删时不给隔离预载喂脚本，预载静默回落主进程提示态。
        if (!ModuleManager.getInstance(App.get()).isUsable(ModuleDefinition.PYTHON)) {
            return null;
        }
        Spider active = spiders.getIfPresent(key);
        if (!(active instanceof com.github.maoyingshi.osc.tv.chaquo.Spider python)) return null;
        byte[] script = loader.verifiedPreloadScript(python, api);
        Revision revision = script == null ? null : new Revision(active, api, digest(script));
        if (!spiders.ifActive(key, active, () -> {
            if (revision == null) revisions.remove(key);
            else revisions.put(key, revision);
        })) return null;
        return script;
    }

    String currentPreloadRevision(String key, String api) {
        Revision revision = revisions.get(key);
        return revision != null && revision.spider() == spiders.getIfPresent(key) && revision.api().equals(api)
                ? revision.digest() : null;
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
        String value = TextUtils.isEmpty(ext) ? "" : ext.trim();
        // Many live Python spiders treat ext as an option object and call .get().
        // TV-style configs commonly express an empty extension as [], which would
        // otherwise deserialize to a list and crash those spiders during init.
        return "[]".equals(value) ? "{}" : ext;
    }

    public Object[] proxy(Map<String, String> params) throws Exception {
        requirePython();
        String key = recent;
        if (key == null) return null;
        Spider spider = spiders.getIfPresent(key);
        return spider != null ? spider.proxy(params) : null;
    }
}
