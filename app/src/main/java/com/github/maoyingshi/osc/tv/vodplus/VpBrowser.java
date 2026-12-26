package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import com.fongmi.legado.LegadoInteraction;
import com.fongmi.vodplus.module.BrowserProvider;
import com.fongmi.vodplus.module.BrowserSession;
import com.github.maoyingshi.osc.tv.App;

import org.json.JSONObject;

import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * browser runtime：优先分发给已启用 kind=browser 模块的 BrowserProvider；
 * 无模块时宿主 WebView 兜底会话（open/evaluate/cookie/visible）。
 * 同时安装 LegadoInteraction.Provider，阅读书源验证走同一浏览器会话。
 */
final class VpBrowser {

    private VpBrowser() {}

    /** 已启用 browser 模块的提供方（首个），无则 null。 */
    static BrowserProvider moduleProvider() {
        for (VpRuntime.Loaded loaded : VpRuntime.get().enabledModules()) {
            if (loaded.entry == null || !loaded.record.manifest.hasKind("browser")) continue;
            try {
                BrowserProvider provider = loaded.entry.browser();
                if (provider != null) return provider;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /** 为 owner 建立会话：模块提供方优先，宿主 WebView 兜底。 */
    static BrowserSession create(String owner) throws Exception {
        BrowserProvider provider = moduleProvider();
        if (provider != null) {
            BrowserSession session = provider.create(owner == null ? "" : owner);
            if (session != null) return session;
        }
        return new WebViewSession(owner == null ? "" : owner);
    }

    static void installLegado() {
        LegadoInteraction.install(new LegadoInteraction.Provider() {
            @Override public LegadoInteraction.BrowserResult openBrowser(
                    LegadoInteraction.BrowserRequest request) throws Exception {
                try (BrowserSession session = create("legado")) {
                    JSONObject result = session.open(request.url(), request.headers(),
                            request.awaitResult(), 120_000);
                    String html = result == null ? "" : result.optString("html", "");
                    if (html.isEmpty() && request.html() != null && !request.html().isEmpty()) {
                        html = request.html();
                    }
                    String cookie = "";
                    try { cookie = session.cookie(request.url()); } catch (Throwable ignored) {}
                    return new LegadoInteraction.BrowserResult(
                            result == null ? request.url() : result.optString("url", request.url()),
                            html, cookie == null ? "" : cookie);
                }
            }

            @Override public void showBrowser(LegadoInteraction.BrowserRequest request) {
                new Thread(() -> {
                    try { openBrowser(request); } catch (Throwable ignored) {}
                }, "vodplus-legado-browser").start();
            }

            @Override public String requestVerificationCode(
                    LegadoInteraction.VerificationCodeRequest request) throws Exception {
                Activity activity = App.activity();
                if (activity == null) throw new IllegalStateException("无前台界面输入验证码");
                CountDownLatch latch = new CountDownLatch(1);
                AtomicReference<String> value = new AtomicReference<>("");
                new Handler(Looper.getMainLooper()).post(() -> {
                    android.widget.EditText input = new android.widget.EditText(activity);
                    input.setHint("验证码");
                    new AlertDialog.Builder(activity)
                            .setTitle(request.sourceName())
                            .setView(input)
                            .setPositiveButton("确定", (d, w) -> {
                                value.set(input.getText().toString().trim());
                                latch.countDown();
                            })
                            .setNegativeButton("取消", (d, w) -> latch.countDown())
                            .setOnCancelListener(d -> latch.countDown())
                            .show();
                });
                if (!latch.await(180, TimeUnit.SECONDS)) throw new IllegalStateException("验证码输入超时");
                return value.get();
            }
        });
    }

    /**
     * 宿主 WebView 会话：工作线程调用 open/evaluate，UI 操作切主线程。
     * Cookie 隔离：CookieManager 是进程全局的，无法按模块分 profile，
     * 故会话串行（静态锁，open 到 close），进场清全局并注入本 owner 的
     * cookie jar，退场把当前站 cookie 收回 jar 再清全局，其他插件/宿主
     * 页面拿不到本 owner 的 cookie，本 owner 也拿不到别人的。
     * jar 按 owner+host 落私有 prefs。残留：DOM storage 仍按 origin 共享，
     * 会话期间宿主其他 WebView 的 cookie 会被清（隔离的代价）。
     */
    static final class WebViewSession implements BrowserSession {
        private static final ReentrantLock SESSION_LOCK = new ReentrantLock();
        private static final String JAR_PREFS = "vodplus_browser_cookies";

        private final String owner;
        private final Handler main = new Handler(Looper.getMainLooper());
        private WebView webView;
        private AlertDialog dialog;
        private volatile boolean visible;
        private volatile boolean closed;
        private volatile String lastUrl = "";
        private volatile int lastStatus;
        private boolean lockHeld;
        private boolean jarSwappedIn;

        WebViewSession(String owner) { this.owner = owner; }

        private android.content.SharedPreferences jar() {
            return App.get().getSharedPreferences(JAR_PREFS, Context.MODE_PRIVATE);
        }

        private String jarKey(String url) {
            try {
                String host = android.net.Uri.parse(url).getHost();
                return owner + "\n" + (host == null ? "" : host.toLowerCase(java.util.Locale.ROOT));
            } catch (Throwable e) {
                return owner + "\n";
            }
        }

        /** 串行占会话并换入本 owner jar（清全局后注入该站 cookie）。 */
        private void swapIn(String url, long timeoutMs) throws Exception {
            if (!lockHeld) {
                long wait = timeoutMs > 0 ? timeoutMs : 30_000;
                if (!SESSION_LOCK.tryLock(wait, TimeUnit.MILLISECONDS)) {
                    throw new IllegalStateException("另一浏览器会话占用中");
                }
                lockHeld = true;
            }
            if (jarSwappedIn) return;
            Runnable swap = () -> {
                CookieManager manager = CookieManager.getInstance();
                // 同步清：异步回调可能回主线程，调用方若在主线程等 latch 会死锁。
                //noinspection deprecation
                manager.removeAllCookie();
                String saved = jar().getString(jarKey(url), "");
                if (saved != null && !saved.isEmpty() && url != null && !url.isEmpty()) {
                    for (String pair : saved.split(";")) {
                        String cookie = pair.trim();
                        if (!cookie.isEmpty()) manager.setCookie(url, cookie);
                    }
                    manager.flush();
                }
            };
            runOnMainAndWait(swap, 10);
            jarSwappedIn = true;
        }

        /** 把当前站 cookie 收回本 owner jar（只收 jarKey 对应 host，不串站）。 */
        private void harvest(String url) {
            if (!jarSwappedIn || url == null || url.isEmpty()) return;
            try {
                String value = CookieManager.getInstance().getCookie(url);
                if (value != null && !value.isEmpty()) {
                    jar().edit().putString(jarKey(url), value).apply();
                }
            } catch (Throwable ignored) {}
        }

        /** 退场：收 jar、清全局、放锁。 */
        private void swapOut() {
            if (jarSwappedIn) {
                harvest(lastUrl);
                jarSwappedIn = false;
                runOnMainAndWait(() -> {
                    //noinspection deprecation
                    CookieManager.getInstance().removeAllCookie();
                }, 5);
            }
            if (lockHeld) {
                lockHeld = false;
                if (SESSION_LOCK.isHeldByCurrentThread()) SESSION_LOCK.unlock();
            }
        }

        private void runOnMainAndWait(Runnable action, long seconds) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                action.run();
                return;
            }
            CountDownLatch latch = new CountDownLatch(1);
            main.post(() -> {
                try { action.run(); } finally { latch.countDown(); }
            });
            try { latch.await(seconds, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }

        private WebView ensureWebView() throws Exception {
            if (webView != null) return webView;
            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<Throwable> error = new AtomicReference<>();
            main.post(() -> {
                try {
                    Context context = App.activity() != null ? App.activity() : App.get();
                    webView = new WebView(context);
                    WebSettings settings = webView.getSettings();
                    settings.setJavaScriptEnabled(true);
                    settings.setDomStorageEnabled(true);
                    settings.setDatabaseEnabled(true);
                    CookieManager.getInstance().setAcceptCookie(true);
                    CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);
                } catch (Throwable e) {
                    error.set(e);
                } finally {
                    latch.countDown();
                }
            });
            if (!latch.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("WebView 创建超时");
            if (error.get() != null) throw new IllegalStateException(error.get());
            return webView;
        }

        @Override public JSONObject open(String url, Map<String, String> headers,
                                         boolean show, long timeout) throws Exception {
            if (closed) throw new IllegalStateException("浏览器会话已关闭");
            swapIn(url, timeout);
            WebView view = ensureWebView();
            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<String> html = new AtomicReference<>("");
            main.post(() -> {
                view.setWebViewClient(new WebViewClient() {
                    @Override public void onPageFinished(WebView v, String finishedUrl) {
                        lastUrl = finishedUrl == null ? "" : finishedUrl;
                        harvest(lastUrl);
                        v.evaluateJavascript(
                                "(function(){return document.documentElement?document.documentElement.outerHTML:''})()",
                                value -> {
                                    html.set(decodeJsString(value));
                                    latch.countDown();
                                });
                    }

                    @Override public void onReceivedHttpError(WebView v, WebResourceRequest request,
                                                              WebResourceResponse response) {
                        if (request != null && request.isForMainFrame() && response != null) {
                            lastStatus = response.getStatusCode();
                        }
                    }

                    @Override public void onReceivedError(WebView v, WebResourceRequest request,
                                                          android.webkit.WebResourceError error) {
                        if (request != null && request.isForMainFrame()) latch.countDown();
                    }
                });
                if (headers == null || headers.isEmpty()) view.loadUrl(url);
                else view.loadUrl(url, headers);
                if (show) showDialog(view);
            });
            long wait = timeout > 0 ? timeout : 30_000;
            latch.await(wait, TimeUnit.MILLISECONDS);
            harvest(lastUrl.isEmpty() ? url : lastUrl);
            JSONObject out = new JSONObject();
            out.put("url", lastUrl.isEmpty() ? url : lastUrl);
            out.put("html", html.get());
            out.put("status", lastStatus);
            return out;
        }

        private void showDialog(WebView view) {
            Activity activity = App.activity();
            if (activity == null || activity.isFinishing()) return;
            if (view.getParent() instanceof android.view.ViewGroup parent) parent.removeView(view);
            FrameLayout frame = new FrameLayout(activity);
            frame.addView(view);
            dialog = new AlertDialog.Builder(activity).setView(frame)
                    .setPositiveButton("完成", (d, w) -> visible = false)
                    .setOnDismissListener(d -> visible = false)
                    .create();
            dialog.show();
            visible = true;
        }

        @Override public Object evaluate(String script, long timeout) throws Exception {
            WebView view = ensureWebView();
            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<String> result = new AtomicReference<>();
            main.post(() -> view.evaluateJavascript(script, value -> {
                result.set(decodeJsString(value));
                latch.countDown();
            }));
            latch.await(timeout > 0 ? timeout : 15_000, TimeUnit.MILLISECONDS);
            harvest(lastUrl);
            return result.get();
        }

        @Override public JSONObject responseHeaders() throws Exception {
            JSONObject out = new JSONObject();
            // WebView 公开 API 读不到实际响应头，如实报不可用，不伪造 200。
            out.put("available", false);
            if (lastStatus > 0) out.put("status", lastStatus);
            return out;
        }

        @Override public String cookie(String url) {
            // 只给本 owner jar 里的 cookie，绝不直读全局（可能是别人的）。
            harvest(url);
            String value = jar().getString(jarKey(url), "");
            return value == null ? "" : value;
        }

        @Override public void visible(boolean show) throws Exception {
            if (show) swapIn(lastUrl, 30_000);
            WebView view = ensureWebView();
            main.post(() -> {
                if (show) showDialog(view);
                else if (dialog != null) dialog.dismiss();
                visible = show;
            });
            if (!show) harvest(lastUrl);
        }

        @Override public boolean isVisible() { return visible; }

        @Override public void close() {
            closed = true;
            main.post(() -> {
                if (dialog != null) dialog.dismiss();
                if (webView != null) {
                    webView.stopLoading();
                    webView.destroy();
                    webView = null;
                }
                visible = false;
            });
            swapOut();
        }

        private static String decodeJsString(String value) {
            if (value == null || "null".equals(value)) return "";
            try {
                Object parsed = new org.json.JSONTokener(value).nextValue();
                return parsed == null ? "" : String.valueOf(parsed);
            } catch (Exception e) {
                return value;
            }
        }
    }
}
