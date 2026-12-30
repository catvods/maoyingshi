package com.github.maoyingshi.osc.tv.chaquo;

import android.text.TextUtils;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Asset;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.Util;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;

import okhttp3.Response;

public class Loader {

    /**
     * app 层注入的脚本拉取器（GithubProxy 镜像链：测速+轮询+内容校验）。
     * chaquo 不能反向依赖 app，故依赖脚本（getDependence）经此回调与主
     * 脚本同链；未注入时回落 app.py 的直连 download（带错误页校验，
     * 不毒化缓存）。返回空串/null 表示拉取或校验失败。
     */
    private static volatile java.util.function.Function<String, String> scriptFetcher;

    /** CPython 已在本进程启动（经任何 Loader 入口）：组件页
     *  装/删/关 Python 时凭此提示重启后完全生效。 */
    private static volatile boolean pythonStartedInProcess;

    public static boolean isPythonStartedInProcess() {
        return pythonStartedInProcess || Python.isStarted();
    }

    public static void setScriptFetcher(java.util.function.Function<String, String> fetcher) {
        scriptFetcher = fetcher;
    }

    static java.util.function.Function<String, String> scriptFetcher() {
        return scriptFetcher;
    }

    private final PyObject app;
    private final java.util.Map<Spider, String> versions = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public Loader() {
        startPythonOnce();
        // Python 合并组件已安装时预载原生库 + 挂 sys.path；
        // 未安装什么都不做，普通 Python 源照常（见 PythonExt）。
        PythonExt.ensureLoaded();
        try {
            Python.getInstance().getModule("webhtv_logging").callAttr("install");
        } catch (RuntimeException error) {
            SpiderDebug.log("python-spider", error);
        }
        app = Python.getInstance().getModule("app");
    }

    /**
     * Starts CPython at most once per process.
     *
     * <p>{@code Python.start()} throws {@code IllegalStateException("Python already started")}
     * on a second call, and the previous bare {@code if (!Python.isStarted()) Python.start()}
     * was a check-then-act race: PyLoader, JsLoader and PythonSubtitleScriptRuntime can all
     * construct a Loader concurrently (the subtitle registry is warmed up on a background
     * thread at app start, while the vod config loader may already be starting CPython).
     * When the race was lost the {@code BaseLoader$Loader} static initializer threw, and every
     * later {@code BaseLoader.get()} failed with {@code NoClassDefFoundError} — restoring a
     * backup then crashed the process.
     *
     * <p>The lock is on this class rather than on {@code Python} because chaquo owns that type.
     * Losing the race is harmless either way: the loser re-checks under the lock and returns.
     */
    private static synchronized void startPythonOnce() {
        if (Python.isStarted()) {
            pythonStartedInProcess = true;
            return;
        }
        try {
            Python.start(Platform.create());
        } catch (IllegalStateException alreadyStarted) {
            // Another thread won between the check and the call; the runtime is up either way.
            if (!Python.isStarted()) throw alreadyStarted;
        }
        pythonStartedInProcess = true;
    }

    public Spider spider(String api) {
        return spider(api, false);
    }

    public Spider spider(String api, boolean trackVersion) {
        return spiderWithSource(api, null, trackVersion);
    }

    /**
     * 调用方已拉到脚本正文时走这里（app 侧经镜像链拉取，见 PyLoader）：
     * api 仍是源地址，缓存名与依赖解析（Spider.download 按 api 相对解析）
     * 不变；source 为 null 时按原路径下载/读盘。
     */
    public Spider spiderWithSource(String api, String fetched, boolean trackVersion) {
        // 模块可能在 Python 启动后才下载安装：每次加载源前再试一次（成功后零成本）。
        PythonExt.ensureLoaded();
        String name = scriptName(api);
        String source = fetched != null ? fetched : source(api, name);
        String cached = Path.read(Path.py(name));
        boolean cachedUsable = !TextUtils.isEmpty(cached) && isUsableScript(cached);
        if (!isUsableScript(source)) {
            // 镜像/源站返回 200 错误页、JSON 错误体或无 Spider 类的坏内容时
            // 不能当脚本 exec，更不能覆盖好缓存；有好缓存用缓存，没有报明错
            // （api 不进文案，免得带 token 的地址进 toast/空态）。
            if (cachedUsable) source = cached;
            else throw new IllegalStateException("Python 脚本下载到错误内容（非脚本）");
        }
        try {
            return createSpider(api, source, name, trackVersion);
        } catch (RuntimeException error) {
            // 执行失败（截断/语法错/像脚本的坏内容在 compile 或 exec 阶段
            // 才暴露）：app.py 已把坏内容写进缓存，先恢复好缓存再用它重试
            // 一次；没有好缓存就删掉坏缓存，免得下次离线回落到坏副本。
            // 扩展模块缺失不是脚本坏，不走恢复（重试缓存同样缺扩展）。
            IllegalStateException missing = PythonExt.missingModuleError(error);
            if (missing != null) throw missing;
            if (cachedUsable && !cached.equals(source)) {
                Path.write(Path.py(name), cached.getBytes(StandardCharsets.UTF_8));
                try {
                    return createSpider(api, cached, name, trackVersion);
                } catch (RuntimeException retryError) {
                    IllegalStateException retryMissing =
                            PythonExt.missingModuleError(retryError);
                    throw retryMissing != null ? retryMissing : error;
                }
            }
            if (!cachedUsable) Path.py(name).delete();
            throw error;
        }
    }

    private Spider createSpider(String api, String source, String name, boolean trackVersion) {
        Spider spider;
        if (!trackVersion) {
            // 不 close 返回的 tuple：同一 Python 对象的 Java 引用是同一个 PyObject，
            // close 连带失效其余引用（上游 2026-12-22 真机 PyObject is closed）；
            // PyObject 由 GC 自动释放，无需手动关。
            PyObject opened = app.callAttr("spider", Path.py().getAbsolutePath(), source, name);
            List<PyObject> entry = opened.asList();
            spider = new Spider(app, entry.get(0), api, entry.get(1));
        } else {
            var loaded = app.callAttr("spider_with_version", Path.py().getAbsolutePath(), source, name).asList();
            PyObject obj = loaded.get(0);
            PyObject owner = app.callAttr("spider_entry_owner", obj);
            spider = new Spider(app, obj, api, owner);
            versions.put(spider, loaded.get(1).toString());
        }
        spider.setScriptFetcher(scriptFetcher);
        return spider;
    }

    /** 脚本正文是否可用：非空、非 HTML 错误页、非 JSON 错误体、带 Spider 定义。 */
    static boolean isUsableScript(String source) {
        if (TextUtils.isEmpty(source) || looksLikeHtml(source)) return false;
        String trimmed = source.strip();
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            String head = trimmed.substring(0, Math.min(trimmed.length(), 512))
                    .toLowerCase(java.util.Locale.ROOT);
            if (head.contains("\"message\"") || head.contains("\"error\"")
                    || head.contains("\"code\"") || head.contains("\"status\"")) return false;
        }
        return java.util.regex.Pattern.compile("(?m)^class\\s+Spider\\b|^Spider\\s*=|^from\\s+\\S+\\s+import\\s+[^\\n]*\\bSpider\\b")
                .matcher(source).find();
    }

    public byte[] verifiedPreloadScript(Spider active, String api) {
        int limit = 128 * 1024;
        String expected = versions.get(active);
        File snapshot = Path.py(scriptName(api));
        if (expected == null || !snapshot.isFile() || snapshot.length() == 0 || snapshot.length() > limit) return null;
        try (var input = new java.io.FileInputStream(snapshot);
             var output = new java.io.ByteArrayOutputStream((int) snapshot.length())) {
            byte[] buffer = new byte[8192];
            for (int count; (count = input.read(buffer)) != -1; ) {
                if (count > limit - output.size()) return null;
                output.write(buffer, 0, count);
            }
            byte[] bytes = output.toByteArray();
            return expected.equals(digest(bytes)) ? bytes : null;
        } catch (java.io.IOException unreadable) {
            return null;
        }
    }

    public Spider initSnapshot(byte[] script, String site, String extend, java.util.function.Consumer<Spider> beforeInit) {
        // 隔离预载进程走这里：与 spider() 同样先挂扩展库（真实组件目录，
        // 见 PythonExt.realContext），否则需 numpy 等的源预载必失败。
        PythonExt.ensureLoaded();
        String name = "worker_" + java.util.UUID.randomUUID().toString().replace("-", "") + ".py";
        try {
            var obj = app.callAttr("spider_from_snapshot", Path.py().getAbsolutePath(), script, name);
            var owner = app.callAttr("spider_entry_owner", obj);
            var dependency = app.callAttr("getDependence", obj);
            if (dependency != null && !dependency.asList().isEmpty()) throw new IllegalStateException("unverified worker dependency");
            var spider = new Spider(app, obj, name, owner);
            spider.siteKey = site;
            obj.put("siteKey", site);
            beforeInit.accept(spider);
            app.callAttr("init", obj, extend);
            return spider;
        } catch (RuntimeException error) {
            // 快照加载/init 懒 import 扩展包失败同样转四态提示，不裸抛。
            IllegalStateException missing = PythonExt.missingModuleError(error);
            throw missing != null ? missing : error;
        }
    }

    private static String digest(byte[] bytes) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >>> 4) & 15, 16));
                hex.append(Character.forDigit(b & 15, 16));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private String source(String api, String name) {
        if (api.startsWith("assets://")) {
            String source = Asset.read(api);
            if (TextUtils.isEmpty(source)) throw new IllegalStateException("Empty asset python script");
            return source;
        }
        if (!api.startsWith("http")) return api;
        // 本机服务地址（http://127.0.0.1:端口/file/... 或 localhost）先直接读盘：
        // 调试日志已证实这条 HTTP 回环下载会失败（"Unable to download python script"，
        // 服务没起 / 端口被占 / /file/ 解析失败都会走到这里），读盘失败再回落 HTTP 下载。
        // 只对本机 /file/ 地址做还原，远程 http 地址保持原样走下载。
        File local = localFile(api);
        if (local != null && local.isFile()) {
            String direct = Path.read(local);
            if (!TextUtils.isEmpty(direct)) {
                Path.write(Path.py(name), direct.getBytes(StandardCharsets.UTF_8));
                SpiderDebug.log("python-spider", "load local file directly file=%s", local.getAbsolutePath());
                return direct;
            }
        }
        File cache = Path.py(name);
        try (Response response = OkHttp.newCall(OkHttp.client(15000), api).execute()) {
            if (!response.isSuccessful()) throw new IllegalStateException("HTTP " + response.code());
            String source = response.body().string();
            if (TextUtils.isEmpty(source)) throw new IllegalStateException("Empty python script");
            // 直连同样校验：非 GitHub 源返回错误页/JSON 错误体时不拿坏
            // 内容覆盖好缓存，回落缓存；无好缓存报明错（不带 api 原文）。
            if (!isUsableScript(source)) {
                String cached = Path.read(cache);
                if (!TextUtils.isEmpty(cached) && isUsableScript(cached)) return cached;
                throw new IllegalStateException("Python 脚本下载到错误内容（非脚本）");
            }
            return source;
        } catch (IllegalStateException e) {
            // 错误内容已在上面回落过好缓存，到这里说明无好缓存，保留明错；
            // HTTP/空响应等其余失败仍走下面的离线缓存回落（原有行为）。
            if (e.getMessage() != null && e.getMessage().startsWith("Python 脚本下载到错误内容")) throw e;
            String cached = Path.read(cache);
            if (!TextUtils.isEmpty(cached) && isUsableScript(cached)) return cached;
            throw new IllegalStateException("Unable to download python script", e);
        } catch (Exception e) {
            String cached = Path.read(cache);
            if (!TextUtils.isEmpty(cached) && isUsableScript(cached)) return cached;
            throw new IllegalStateException("Unable to download python script", e);
        }
    }

    /**
     * 把本机服务地址 {@code http://127.0.0.1:端口/file/<绝对路径>}（或 localhost）还原成本地文件。
     * 端口不校验具体数值：服务没起时 Proxy.getPort() 是 -1，地址会是 {@code http://127.0.0.1:-1/file/...}，
     * 还原只取 /file/ 后的路径，端口多少都能读到盘。非本机 /file/ 地址返回 null。
     */
    private static File localFile(String api) {
        String rest;
        if (api.startsWith("http://127.0.0.1:")) rest = api.substring("http://127.0.0.1:".length());
        else if (api.startsWith("http://localhost:")) rest = api.substring("http://localhost:".length());
        else return null;
        int slash = rest.indexOf('/');
        if (slash <= 0) return null;
        String path = rest.substring(slash);
        if (!path.startsWith("/file/")) return null;
        return Path.local(path.substring(5));
    }

    /** 脚本正文是否像 HTML 错误页（合法 .py 不以标签开头）。 */
    private static boolean looksLikeHtml(String source) {
        if (source == null) return false;
        String head = source.stripLeading();
        if (head.length() > 512) head = head.substring(0, 512);
        String lower = head.toLowerCase(java.util.Locale.ROOT);
        return lower.startsWith("<!doctype") || lower.startsWith("<html")
                || lower.startsWith("<head") || lower.startsWith("<body")
                || lower.startsWith("<div") || lower.startsWith("<error");
    }

    private String scriptName(String api) {
        String lower = api.toLowerCase();
        String suffix = lower.contains(".py") ? ".py" : ".script";
        return Util.md5(api) + suffix;
    }
}
