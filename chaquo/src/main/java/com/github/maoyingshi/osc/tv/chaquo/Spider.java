package com.github.maoyingshi.osc.tv.chaquo;

import android.content.Context;

import androidx.annotation.Keep;

import com.chaquo.python.PyObject;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.UriUtil;
import com.github.catvod.utils.Util;
import com.google.gson.Gson;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public class Spider extends com.github.catvod.crawler.Spider {

    private static final String TAG = "python-spider";

    private final PyObject app;
    private final PyObject obj;
    private final PyObject entryOwner;
    private final String api;
    private final Gson gson;
    private final Set<DanmakuSubscription> danmakuSubscriptions = ConcurrentHashMap.newKeySet();
    /** app 层注入的镜像链拉取器（见 Loader.setScriptFetcher）；null 时直连。 */
    private volatile java.util.function.Function<String, String> scriptFetcher;
    private final AtomicBoolean destroyed = new AtomicBoolean();

    public Spider(PyObject app, PyObject obj, String api) {
        this(app, obj, api, null);
    }

    void setScriptFetcher(java.util.function.Function<String, String> fetcher) {
        this.scriptFetcher = fetcher;
    }

    Spider(PyObject app, PyObject obj, String api, PyObject entryOwner) {
        this.gson = new Gson();
        this.app = app;
        this.obj = obj;
        this.api = api;
        this.entryOwner = entryOwner;
    }

    /**
     * 统一调用入口：源在方法里懒 import numpy/cryptography 等扩展包时，
     * 扩展模块未安装/已关闭/已损坏/已过期要转明确四态提示，不裸抛
     * ImportError（此前只有 Loader 加载源时转，init/home/category/
     * player 等懒 import 全裸抛）。其余异常原样上抛。
     */
    private PyObject call(String name, Object... args) {
        try {
            return app.callAttr(name, args);
        } catch (RuntimeException error) {
            IllegalStateException missing = PythonExt.missingModuleError(error);
            throw missing != null ? missing : error;
        }
    }

    @Override
    public void init(Context context, String extend) {
        PyObject dependence = call("getDependence", obj);
        if (dependence != null) {
            for (PyObject item : dependence.asList()) {
                // A dependency that cannot be fetched must not abort init(): that used
                // to propagate to PyLoader, which degrades the whole site to an
                // all-empty SpiderNull, so a single unreachable .py made home,
                // category and search silently render nothing.  Log and continue; a
                // spider that really needs the module fails later with a clear
                // ImportError instead.  Throwable rather than Exception so a JVM-level
                // Error (OutOfMemoryError, StackOverflowError) raised inside the download
                // call path cannot abort init() either; a Python exception arrives as
                // Chaquopy's PyException, which is itself a RuntimeException.
                try {
                    download(item + ".py");
                } catch (Throwable e) {
                    SpiderDebug.log(TAG, "depend download failed name=%s error=%s", item, e);
                    // SpiderDebug.log() is gated on DebugLogStore.acceptsTag(), which is
                    // false whenever 调试日志 is off (the default), so the structured line
                    // alone would leave a skipped dependency invisible in Logcat.  Keep the
                    // unconditional channel too, as PyLoader does for a failed init.
                    e.printStackTrace();
                }
            }
        }
        obj.put("siteKey", siteKey);
        call("init", obj, extend);
        // 诊断（上游 2026-12-21）：init 成功与否、ext 是否传到，在日志中心
        // python-spider 标签下直接确认，不再靠症状猜失败点。
        SpiderDebug.log(TAG, "init ok key=%s extLen=%d", siteKey, extend == null ? -1 : extend.length());
    }

    @Override
    public String homeContent(boolean filter) {
        return callLogged("homeContent", () -> toStr(call("homeContent", obj, filter)));
    }

    @Override
    public String homeVideoContent() {
        return callLogged("homeVideoContent", () -> toStr(call("homeVideoContent", obj)));
    }

    /**
     * 首页两调用的诊断包装（上游 2026-12-21）：记录返回长度、耗时与异常类型后
     * 原样抛出。脚本正常返回空 JSON、抛 PyException、还是 native 层
     * LinkageError，三种空白在界面上长得一样，只能靠这条日志区分。
     * 不记录返回内容片段，避免带 token 的地址落日志（fork 脱敏口径）。
     */
    private String callLogged(String method, java.util.function.Supplier<String> call) {
        long start = System.currentTimeMillis();
        try {
            String result = call.get();
            SpiderDebug.log(TAG, "%s key=%s len=%d costMs=%d", method, siteKey,
                    result == null ? -1 : result.length(), System.currentTimeMillis() - start);
            return result;
        } catch (Throwable e) {
            SpiderDebug.log(TAG, "%s failed key=%s costMs=%d error=%s:%s", method, siteKey,
                    System.currentTimeMillis() - start, e.getClass().getName(), e.getMessage());
            SpiderDebug.log(TAG, e);
            if (e instanceof RuntimeException runtime) throw runtime;
            if (e instanceof Error error) throw error;
            throw new RuntimeException(e);
        }
    }

    @Override
    public String categoryContent(String tid, String pg, boolean filter, HashMap<String, String> extend) {
        return callLogged("categoryContent", () -> toStr(call("categoryContent", obj, tid, pg, filter, gson.toJson(extend))));
    }

    @Override
    public String detailContent(List<String> ids) {
        return toStr(call("detailContent", obj, gson.toJson(ids)));
    }

    @Override
    public String searchContent(String key, boolean quick) {
        return toStr(call("searchContent", obj, key, quick));
    }

    @Override
    public String searchContent(String key, boolean quick, String pg) {
        return toStr(call("searchContent", obj, key, quick, pg));
    }

    @Override
    public String playerContent(String flag, String id, List<String> vipFlags) {
        return toStr(call("playerContent", obj, flag, id, gson.toJson(vipFlags)));
    }

    public String playerContentForPreload(String flag, String id, List<String> vipFlags, boolean bypassLocalProxyRewrite) {
        if (!bypassLocalProxyRewrite) return playerContent(flag, id, vipFlags);
        return toStr(call("playerContentForPreload", obj, flag, id, gson.toJson(vipFlags), true));
    }

    @Override
    public String liveContent(String url) {
        return toStr(call("liveContent", obj, url));
    }

    @Override
    public boolean manualVideoCheck() {
        return toBool(call("manualVideoCheck", obj));
    }

    @Override
    public boolean isVideoFormat(String url) {
        return toBool(call("isVideoFormat", obj, url));
    }

    @Override
    public Object[] proxy(Map<String, String> params) throws Exception {
        long started = System.currentTimeMillis();
        PyObject container = call("localProxy", obj, gson.toJson(params));
        List<PyObject> list = container.asList();
        Object[] result = new Object[4];
        // 脚本简写 [302, 直链]：此前 list.get(2) 直接抛 IndexOutOfBounds，
        // 代理回 500，播放器重试转圈 0 KB/s。
        if (list.size() == 2) {
            int code = list.get(0).toInt();
            if (code >= 300 && code < 400) {
                result[0] = code;
                result[1] = null;
                result[2] = null;
                result[3] = Map.of("Location", list.get(1).toString());
                SpiderDebug.log("proxy", "py localProxy cost=%dms code=%d body=redirect-shorthand",
                        System.currentTimeMillis() - started, code);
                return result;
            }
        }
        boolean base64 = list.size() > 4 && list.get(4).toInt() == 1;
        boolean header = list.size() > 3 && list.get(3) != null;
        result[0] = list.get(0).toInt();
        result[1] = list.get(1) == null ? null : list.get(1).toString();
        String kind = bodyKind(list.get(2));
        result[2] = getStream(list.get(2), base64, kind);
        result[3] = header ? getHeader(list.get(3)) : null;
        // 诊断：卡 0 速时看耗时与返回形态——cost 大且 body=bytes 说明
        // 脚本整段下载后才返回；无此行说明卡在脚本内部没返回。
        SpiderDebug.log("proxy", "py localProxy cost=%dms code=%s body=%s",
                System.currentTimeMillis() - started, result[0], kind);
        return result;
    }

    private String bodyKind(PyObject body) {
        if (body == null) return "none";
        try {
            PyObject kind = app.callAttr("proxy_body_kind", body);
            return kind == null ? "other" : kind.toString();
        } catch (Exception ignored) {
            return "other";
        }
    }

    @Override
    public String action(String action) {
        return toStr(call("action", obj, action));
    }

    public String subtitleInit(String config) {
        return toStr(call("subtitle_init", obj, config == null ? "" : config));
    }

    public String subtitleSearch(String request) {
        return toStr(call("subtitle_search", obj, request));
    }

    public String subtitleResolve(String request) {
        return toStr(call("subtitle_resolve", obj, request));
    }

    @Override
    public AutoCloseable danmaku(String id, Consumer<JSONObject> emit) {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Danmaku ID is required");
        if (emit == null) throw new IllegalArgumentException("Danmaku listener is required");
        if (destroyed.get()) throw new IllegalStateException("Spider is destroyed");
        Emitter emitter = new Emitter(emit);
        DanmakuSubscription subscription = new DanmakuSubscription(emitter);
        danmakuSubscriptions.add(subscription);
        if (destroyed.get()) { subscription.close(); throw new IllegalStateException("Spider is destroyed"); }
        PyObject stop;
        try {
            stop = call("danmaku", obj, id, emitter);
            if (stop == null) throw new IllegalStateException("Spider returned no stop function");
            subscription.install(stop);
            return subscription;
        } catch (RuntimeException | Error error) {
            subscription.close();
            throw error;
        }
    }

    private final class DanmakuSubscription implements AutoCloseable {
        private final Emitter emitter;
        private final AtomicBoolean closed = new AtomicBoolean();
        private final AtomicReference<PyObject> stop = new AtomicReference<>();
        DanmakuSubscription(Emitter emitter) { this.emitter = emitter; }
        void install(PyObject function) {
            stop.set(function);
            if (closed.get()) stopOnce();
        }
        private void stopOnce() {
            PyObject function = stop.getAndSet(null);
            if (function != null) function.call();
        }
        @Override public void close() {
            if (!closed.compareAndSet(false, true)) return;
            emitter.close();
            danmakuSubscriptions.remove(this);
            stopOnce();
        }
    }

    @Keep
    public static final class Emitter {

        private final AtomicReference<Consumer<JSONObject>> listener;

        private Emitter(Consumer<JSONObject> listener) {
            this.listener = new AtomicReference<>(listener);
        }

        public void emit(String json) throws JSONException {
            if (json == null) return;
            Consumer<JSONObject> current = listener.get();
            if (current != null) current.accept(new JSONObject(json));
        }

        private void close() {
            listener.set(null);
        }
    }

    @Override
    public void destroy() {
        if (!destroyed.compareAndSet(false, true)) return;
        DanmakuSubscription[] subscriptions = danmakuSubscriptions.toArray(new DanmakuSubscription[0]);
        for (DanmakuSubscription subscription : subscriptions) {
            try { subscription.close(); } catch (RuntimeException ignored) { }
        }
        try {
            if (entryOwner == null) app.callAttr("destroy", obj);
            else app.callAttr("destroy", obj, entryOwner);
        } catch (Exception ignored) {
        }
    }

    private Map<String, String> getHeader(PyObject obj) {
        try {
            Map<String, String> header = new HashMap<>();
            for (Map.Entry<PyObject, PyObject> entry : obj.asMap().entrySet()) header.put(entry.getKey().toString(), entry.getValue().toString());
            return header;
        } catch (Exception e) {
            return null;
        }
    }

    private java.io.InputStream getStream(PyObject o, boolean base64, String kind) {
        if (o == null) return null;
        if ("bytes".equals(kind)) return new ByteArrayInputStream(o.toJava(byte[].class));
        // 流式返回体（resp.raw / iter_content 生成器）：逐块拉取，
        // 边下边发。此前一律 toString() 把生成器对象 repr 当正文发，
        // 或等脚本整段下完才有首字节，播放器 0 KB/s 转圈。
        if ("file".equals(kind) || "iter".equals(kind)) return new PyStream(o);
        String content = o.toString();
        if (base64 && content.contains("base64,")) content = content.split("base64,")[1];
        return new ByteArrayInputStream(base64 ? Util.decode(content) : content.getBytes());
    }

    /** Python file-like / iterator 桥接为 InputStream，Nano 线程逐块读。 */
    private final class PyStream extends java.io.InputStream {
        private final PyObject body;
        private byte[] buffer = new byte[0];
        private int offset;
        private boolean eof;

        PyStream(PyObject body) {
            this.body = body;
        }

        private boolean fill() throws java.io.IOException {
            while (offset >= buffer.length && !eof) {
                PyObject chunk;
                try {
                    chunk = app.callAttr("proxy_body_read", body, 64 * 1024);
                } catch (Exception e) {
                    throw new java.io.IOException("py proxy stream read failed", e);
                }
                if (chunk == null) {
                    eof = true;
                    buffer = new byte[0];
                    offset = 0;
                    return false;
                }
                buffer = chunk.toJava(byte[].class);
                offset = 0;
                // 空块（iter_content 保活）继续拉下一块，不当结束。
            }
            return offset < buffer.length;
        }

        @Override
        public int read() throws java.io.IOException {
            if (!fill()) return -1;
            return buffer[offset++] & 0xff;
        }

        @Override
        public int read(byte[] target, int targetOffset, int length) throws java.io.IOException {
            if (length == 0) return 0;
            if (!fill()) return -1;
            int count = Math.min(length, buffer.length - offset);
            System.arraycopy(buffer, offset, target, targetOffset, count);
            offset += count;
            return count;
        }

        @Override
        public void close() {
            eof = true;
            try {
                app.callAttr("proxy_body_close", body);
            } catch (Exception ignored) {
            }
        }
    }

    private void download(String name) {
        String path = Path.py(name).getAbsolutePath();
        String url = resolveDependenceUrl(name);
        java.util.function.Function<String, String> fetcher = scriptFetcher;
        if (fetcher != null && (url.startsWith("http://") || url.startsWith("https://"))) {
            // 与主脚本同链：镜像测速+轮询+内容校验都在 fetcher 里
            // （app 层 GithubProxy）。拉不到/校验不过就抛错，init 逐个
            // 依赖捕获并继续，已有好缓存不被错误页覆盖。
            String content = fetcher.apply(url);
            if (content == null || content.isEmpty()) {
                throw new IllegalStateException("dependence download failed: " + name);
            }
            app.callAttr("writeFile", path, content);
            return;
        }
        app.callAttr("download", path, url);
    }

    /**
     * 依赖地址按 api 相对解析；api 带查询串（常见 token 鉴权）且解析结果
     * 同 host 无查询串时把查询串带上，否则依赖请求丢鉴权必 401。带
     * token 的地址在镜像链里会被判敏感、只直连，不经公共镜像。
     */
    private String resolveDependenceUrl(String name) {
        String url = UriUtil.resolve(api, name);
        if (api == null || url == null) return url;
        int query = api.indexOf('?');
        if (query < 0 || url.contains("?")) return url;
        try {
            java.net.URI base = java.net.URI.create(api);
            java.net.URI resolved = java.net.URI.create(url);
            if (base.getHost() != null && base.getHost().equals(resolved.getHost())) {
                return url + api.substring(query);
            }
        } catch (Exception ignored) {
            // 解析不了就按原解析结果走，不因拼查询串把依赖下载弄挂。
        }
        return url;
    }

    // 绝不 close() 任何 PyObject（上游 2026-12-22 真机「ValueError: PyObject is closed」）：
    // Chaquopy 同一 Python 对象在 Java 侧的全部引用是同一个 PyObject，close 一处
    // 其余全部失效。返回值里有 bool 单例（manualVideoCheck/isVideoFormat 的
    // True/False）、小整数、脚本缓存复用的字符串/列表，关掉任何一个，下次拿到
    // 同一对象就抛 PyObject is closed。close 本就非必需：PyObject 被 GC 时自动释放。
    private static String toStr(PyObject o) {
        return o == null ? null : o.toString();
    }

    private static boolean toBool(PyObject o) {
        return o != null && o.toBoolean();
    }

    /** 已 destroy 的实例不许再被缓存复用（PyLoader 取用前检查并淘汰重建）。 */
    public boolean isDestroyed() {
        return destroyed.get();
    }
}
