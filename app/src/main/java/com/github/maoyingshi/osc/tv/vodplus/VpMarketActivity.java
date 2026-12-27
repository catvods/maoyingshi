package com.github.maoyingshi.osc.tv.vodplus;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.system.Os;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.ViewGroup;
import android.content.SharedPreferences;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import com.github.catvod.net.OkHttp;
import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.lab.LabConfig;
import com.github.maoyingshi.osc.tv.lab.LabEnv;
import com.github.maoyingshi.osc.tv.lab.LabModels;
import com.github.maoyingshi.osc.tv.lab.LabRunner;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.utils.GithubProxy;
import com.github.maoyingshi.osc.tv.utils.Notify;
import com.github.maoyingshi.osc.tv.utils.Task;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * MuseTV 模块市场（实验室入口）：拉取 kuby007/musetv-modules 的 market.json，
 * 按平台与本机主 ABI 严格过滤，下载走 GithubProxy 镜像链逐个候选轮换，
 * 每候选都验 sha256/md5（清单缺哈希或哈希格式坏直接拒绝安装）。
 *
 * <p>状态如实分档，不把"落盘"说成"已安装"：
 * <ul>
 *   <li>.vpm：验签 + 发布者指纹确认后经 VpStore 安装，与清单 id/版本对账；</li>
 *   <li>.apk：包名从清单或包内解析，已装状态只认 PackageManager，
 *       取消系统安装/卸载后回来刷新即回落到"已下载未安装"；</li>
 *   <li>zip 导入包（type=import 且含 bin/ 二进制）：解到实验室包目录
 *       files/lab/&lt;包名&gt;/ 并登记实验室分组入口、链接共享 bin，
 *       实验室详情/终端可达，才称已安装；</li>
 *   <li>其余 zip（server/source 等本机无对应运行时）与 .json 等单文件：
 *       只落盘到 files/lab/market/&lt;id&gt;/，显示"已下载未启用（仅落盘）"。</li>
 * </ul>
 * 市场 id 与包内包名都过白名单，落盘/删除路径做 canonical 前缀校验，
 * 篡改清单的 ../ id 不能删到实验室目录。
 */
public class VpMarketActivity extends AppCompatActivity {

    static final String MARKET_URL =
            "https://raw.githubusercontent.com/kuby007/musetv-modules/main/market.json";
    private static final String ICON_BASE =
            "https://raw.githubusercontent.com/kuby007/musetv-modules/main/";
    private static final long MAX_PACKAGE_BYTES = 512L * 1024 * 1024;
    // 清单上限：自定义源可返回任意大响应，无上限 string() 会 OOM；
    // 8 MiB / 2000 条远超默认源规模（57 条），超限整源拒绝并轮换镜像。
    static final long MAX_MARKET_BYTES = 8L * 1024 * 1024;
    static final int MAX_MARKET_ENTRIES = 2000;
    private static final long MAX_UNPACKED_BYTES = 1024L * 1024 * 1024;
    private static final int MAX_ENTRIES = 20000;
    private static final long MAX_ICON_BYTES = 4L * 1024 * 1024;
    private static final int ICON_CACHE_MAX = 48;
    private static final long ICON_FAIL_RETRY_MS = 60_000L;
    // 市场包专用下载参数：比共享 client（30s/次读）更短，慢源靠看门狗换源，
    // 不让细流镜像把 4.8MB 的包拖成"卡在 10%"。
    private static final long DOWNLOAD_CONNECT_TIMEOUT_MS = 8_000L;
    private static final long DOWNLOAD_READ_TIMEOUT_MS = 10_000L;
    private static final long DOWNLOAD_HEADER_TIMEOUT_MS = 12_000L;
    private static final long DOWNLOAD_NO_PROGRESS_MS = 8_000L;
    private static final long DOWNLOAD_LOW_SPEED_WINDOW_MS = 10_000L;
    private static final long DOWNLOAD_MIN_BYTES_PER_SECOND = 16L * 1024;
    private static final long DOWNLOAD_PROGRESS_BYTES = 128L * 1024;
    private static final long CACHE_MAX_AGE_MS = 7L * 24 * 3600 * 1000;
    private static final int CACHE_MAX_FILES = 20;
    private static final Set<String> RESERVED_LAB_NAMES =
            new HashSet<>(Arrays.asList("bin", "market", "proot"));

    static final class Entry {
        String id = "";
        String name = "";
        String author = "";
        String desc = "";
        String version = "";
        String type = "";
        String category = "";
        String subCategory = "";
        String url = "";
        String icon = "";
        String md5 = "";
        String sha256 = "";
        String pkg = "";
        String changelog = "";
        /** 本条目所属市场源地址；空 = 默认 MuseTV 源（旧记录兼容）。 */
        String sourceUrl = "";
        boolean delisted;
        long size;
        final List<String> tags = new ArrayList<>();
        final List<String> abis = new ArrayList<>();

        /** 去掉 query/fragment 后的小写路径，后缀识别与取文件名都用它。 */
        String urlPath() {
            String u = url == null ? "" : url.trim();
            int cut = u.length();
            int q = u.indexOf('?');
            if (q >= 0) cut = Math.min(cut, q);
            int f = u.indexOf('#');
            if (f >= 0) cut = Math.min(cut, f);
            return u.substring(0, cut).toLowerCase(Locale.ROOT);
        }

        boolean isVpm() { return urlPath().endsWith(".vpm"); }
        boolean isApk() { return urlPath().endsWith(".apk"); }
        boolean isZip() { return urlPath().endsWith(".zip"); }

        boolean hasValidHash() {
            return isHex(sha256, 64) || isHex(md5, 32);
        }

        /**
         * 落盘身份：默认源沿用裸 id（旧目录不搬家）；自定义源同 id
         * 必须隔离，否则两源同 id 互相覆盖市场目录/实验室包/缓存。
         */
        String storageId() {
            return sourceScopedId(id, sourceUrl);
        }

        boolean hasMalformedHash() {
            return (!sha256.isEmpty() && !isHex(sha256, 64))
                    || (!md5.isEmpty() && !isHex(md5, 32));
        }
    }

    static boolean isHex(String value, int length) {
        if (value == null || value.length() != length) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) {
                return false;
            }
        }
        return true;
    }

    /** 源地址归一：空/默认地址都算默认源，旧记录无 source 字段即默认源。 */
    static String canonicalSource(String sourceUrl) {
        String value = sourceUrl == null ? "" : sourceUrl.trim();
        return value.isEmpty() ? MARKET_URL : value;
    }

    static boolean isDefaultSource(String sourceUrl) {
        return MARKET_URL.equals(canonicalSource(sourceUrl));
    }

    /**
     * 自定义源的隔离 id：{@code <id截断>--<源地址哈希12>}，确定性
     * （同源同 id 恒同目录）、过 isValidId（<=64、无连续点）。
     */
    static String sourceScopedId(String id, String sourceUrl) {
        if (isDefaultSource(sourceUrl)) return id;
        String hash;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonicalSource(sourceUrl).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                hex.append(String.format(Locale.ROOT, "%02x", digest[i]));
            }
            hash = hex.toString();
        } catch (Exception ignored) {
            hash = String.format(Locale.ROOT, "%012x",
                    canonicalSource(sourceUrl).hashCode() & 0xffffffffffffL);
        }
        String suffix = "--" + hash;
        String base = id == null ? "" : id;
        if (base.length() + suffix.length() > 64) {
            base = base.substring(0, Math.max(1, 64 - suffix.length()));
        }
        while (base.contains("..")) base = base.replace("..", ".");
        while (base.endsWith(".")) base = base.substring(0, base.length() - 1);
        return base + suffix;
    }

    /** 实验室包/市场记录的标记是否属于本条目（id + 源双认，防跨源同 id 冒充）。 */
    static boolean markerBelongsTo(Entry e, JSONObject marker) {
        return marker != null
                && e.id.equals(marker.optString("id", ""))
                && canonicalSource(marker.optString("source", ""))
                        .equals(canonicalSource(e.sourceUrl));
    }

    /** 安装确认的信任文案按源显示：自定义源绝不冒充默认 MuseTV。 */
    static String sourceTrustLine(String sourceUrl) {
        if (isDefaultSource(sourceUrl)) {
            return "来源：MuseTV 模块市场（kuby007/musetv-modules）\n";
        }
        String url = canonicalSource(sourceUrl);
        return "来源：自定义市场源 " + sourceLabel(url) + "\n"
                + "源地址：" + url + "\n"
                + "（非默认 MuseTV 源，清单与包均由该源提供）\n";
    }

    /** 安装状态分档：只有真正接通运行时/系统已装才叫 INSTALLED。 */
    enum StateKind { NOT_INSTALLED, INSTALLED, DOWNLOADED_NOT_ENABLED, APK_DOWNLOADED }

    static final class InstallState {
        final StateKind kind;
        final String version;
        final String pkg;
        final String labName;
        final JSONObject record;
        String serviceCommand = "";
        int servicePort = 0;

        InstallState(StateKind kind, String version, String pkg, String labName, JSONObject record) {
            this.kind = kind;
            this.version = version == null ? "" : version;
            this.pkg = pkg == null ? "" : pkg;
            this.labName = labName == null ? "" : labName;
            this.record = record;
        }

        static InstallState notInstalled() {
            return new InstallState(StateKind.NOT_INSTALLED, "", "", "", null);
        }
    }

    // busy 跨实例静态：旋转重建 Activity 后旧任务仍占位，不能并发装同一包。
    private static final Object BUSY_LOCK = new Object();
    private static String busyIdStatic = "";

    private static boolean acquireBusy(String id) {
        synchronized (BUSY_LOCK) {
            if (!busyIdStatic.isEmpty()) return false;
            busyIdStatic = id;
            return true;
        }
    }

    private static void releaseBusy(String id) {
        synchronized (BUSY_LOCK) {
            if (busyIdStatic.equals(id)) busyIdStatic = "";
        }
    }

    private static String busyId() {
        synchronized (BUSY_LOCK) {
            return busyIdStatic;
        }
    }

    /**
     * 市场/实验室包目录文件系统锁（跨 Activity 实例静态）：
     * 旧包自动迁入、安装换入、卸载删除、残留清理互斥。
     * 没有它时多次 refreshStates 并发迁入，后到者会把先到者刚迁好的
     * 已装包目录删掉再 rename 失败，包凭空消失（运行中服务文件也被删）。
     */
    private static final Object MARKET_FS_LOCK = MarketSwapRecovery.LOCK;

    // 图标缓存跨实例静态，带上限淘汰、去重与失败冷却。
    private static final LinkedHashMap<String, Bitmap> ICON_CACHE =
            new LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
                    return size() > ICON_CACHE_MAX;
                }
            };
    private static final Set<String> ICON_IN_FLIGHT = new HashSet<>();
    private static final Map<String, Long> ICON_FAILED_AT = new HashMap<>();
    private static final Map<String, List<WeakReference<ImageView>>> ICON_WAITERS = new HashMap<>();

    private LinearLayout list;
    private TextView status;
    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, InstallState> stateCache = new HashMap<>();
    private String filter = "all"; // all / env / app / installed
    private String defaultStatus = "模块市场 · 第三方模块，安装前请确认来源可信";
    /** 当前 entries 实际来自哪个源；与当前源不一致/拉取失败时旧列表标记过期。 */
    private String entriesSourceUrl = "";
    private boolean listStale;
    private int loadSeq;
    private int stateSeq;
    private int serviceTickSeq;
    private String lastServiceSignature = "";
    private boolean dialogShowing;
    private AlertDialog currentDialog;

    public static void start(Context context) {
        Intent intent = new Intent(context, VpMarketActivity.class);
        if (!(context instanceof android.app.Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            filter = savedInstanceState.getString("filter", "all");
        }
        ThemeController.applyFromPreferences(this);
        ThemeTokens tokens = ThemeController.current();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(tokens.colorSurface());
        TextView title = new TextView(this);
        title.setText("模块市场");
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(tokens.colorOnSurface());
        title.setPadding(dp(20), dp(16), dp(20), dp(4));
        root.addView(title);
        status = new TextView(this);
        // 初始状态行就按当前源显示，自定义源不冒充 MuseTV。
        defaultStatus = sourceLabel(marketUrl())
                + " 模块市场 · 第三方模块，安装前请确认来源可信";
        status.setText(defaultStatus);
        status.setTextColor(tokens.colorOnSurfaceVariant());
        status.setPadding(dp(20), 0, dp(20), dp(10));
        root.addView(status);
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(dp(16), 0, dp(16), dp(10));
        chips.addView(chip("全部", "all"));
        chips.addView(chip("运行环境", "env"));
        chips.addView(chip("应用", "app"));
        chips.addView(chip("已装/已下载", "installed"));
        chips.addView(chip("刷新", "refresh"));
        chips.addView(chip("源", "source"));
        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.addView(chips);
        root.addView(chipScroll);
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), 0, dp(16), dp(24));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        ThemeController.bindTheme(root);
        cleanupLeftoversAsync();
        loadMarket();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("filter", filter);
    }

    @Override protected void onResume() {
        super.onResume();
        // 从系统安装器/卸载界面回来：状态以系统为准，重新核对。
        if (!entries.isEmpty()) {
            refreshStates();
            renderRows();
        }
        startServiceTicker();
    }

    @Override protected void onPause() {
        serviceTickSeq++; // 作废在途 tick，离开页面不再轮询
        super.onPause();
    }

    /**
     * 服务运行态实时刷新：服务自己退出（daemon 无 onExit 回调）、或在实验室页
     * 被启停时，市场行不能一直显示旧状态。只在签名变化时重渲染，
     * 避免每 2 秒重建列表丢 TV 焦点/滚动位置。
     */
    private void startServiceTicker() {
        final int seq = ++serviceTickSeq;
        App.post(() -> serviceTick(seq), 2000);
    }

    private void serviceTick(int seq) {
        if (seq != serviceTickSeq || !alive()) return;
        if (!dialogShowing && !serviceSignature().equals(lastServiceSignature)) {
            renderRows();
        }
        App.post(() -> serviceTick(seq), 2000);
    }

    private String serviceSignature() {
        List<String> parts = new ArrayList<>();
        for (InstallState state : stateCache.values()) {
            if (state == null || state.serviceCommand.isEmpty()) continue;
            parts.add(state.labName + "="
                    + (LabRunner.isRunning(state.labName + "/market_service") ? "1" : "0"));
        }
        java.util.Collections.sort(parts);
        return String.join(",", parts);
    }

    @Override protected void onDestroy() {
        serviceTickSeq++;
        try {
            if (currentDialog != null && currentDialog.isShowing()) currentDialog.dismiss();
        } catch (RuntimeException ignored) {
        }
        currentDialog = null;
        dialogShowing = false;
        Notify.dismiss();
        super.onDestroy();
    }

    private boolean alive() {
        return !isFinishing() && !isDestroyed();
    }

    /** 回主线程且 Activity 还活着才跑，避免 BadToken / 已销毁回调。 */
    private void postUi(Runnable runnable) {
        App.post(() -> {
            if (!alive()) return;
            try {
                runnable.run();
            } catch (WindowManager.BadTokenException ignored) {
                // 检查与弹窗之间 Activity 被销毁的竞态：吞掉，不崩。
            }
        });
    }

    /**
     * 异步结果回主线程：cleanup（释放 busy 等）无论死活都跑，
     * UI（弹窗/Toast/进度/渲染）只在 Activity 还活着时跑并兜 BadToken。
     */
    private void postResult(Runnable cleanup, Runnable ui) {
        App.post(() -> {
            if (cleanup != null) cleanup.run();
            if (!alive()) return;
            try {
                ui.run();
            } catch (WindowManager.BadTokenException ignored) {
            }
        });
    }

    private int dp(int v) { return com.fongmi.vodplus.module.ModuleUi.dp(this, v); }

    private TextView chip(String text, String key) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(14), dp(7), dp(14), dp(7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), 0, dp(4), 0);
        view.setLayoutParams(lp);
        view.setTag(key);
        view.setFocusable(true);
        view.setClickable(true);
        paintChip(view, key.equals(filter));
        view.setOnClickListener(v -> {
            if ("refresh".equals(key)) {
                synchronized (ICON_FAILED_AT) { ICON_FAILED_AT.clear(); }
                loadMarket();
                return;
            }
            if ("source".equals(key)) {
                showSourceDialog();
                return;
            }
            filter = key;
            LinearLayout parent = (LinearLayout) v.getParent();
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                if (child instanceof TextView && child.getTag() instanceof String) {
                    paintChip((TextView) child, filter.equals(child.getTag()));
                }
            }
            renderRows();
        });
        return view;
    }

    private GradientDrawable pillDrawable(int fill, int stroke, int strokeWidth) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(999));
        bg.setColor(fill);
        bg.setStroke(Math.max(1, strokeWidth), stroke);
        return bg;
    }

    /** 带 TV 焦点态的胶囊背景：聚焦时主色粗描边。 */
    private Drawable focusablePill(int fill) {
        ThemeTokens tokens = ThemeController.current();
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},
                pillDrawable(fill, tokens.colorPrimary(), dp(2)));
        states.addState(new int[]{},
                pillDrawable(fill, tokens.colorOutlineVariant(), dp(1)));
        return states;
    }

    private void paintChip(TextView view, boolean selected) {
        ThemeTokens tokens = ThemeController.current();
        view.setBackground(focusablePill(
                selected ? tokens.colorPrimaryContainer() : tokens.colorSurfaceContainer()));
        view.setTextColor(selected ? tokens.colorOnPrimaryContainer() : tokens.colorOnSurfaceVariant());
    }

    private TextView actionButton(String text, View.OnClickListener click) {
        TextView button = new TextView(this);
        button.setText(text);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setPadding(dp(16), dp(8), dp(16), dp(8));
        ThemeTokens tokens = ThemeController.current();
        button.setTextColor(tokens.colorOnPrimaryContainer());
        button.setBackground(focusablePill(tokens.colorPrimaryContainer()));
        button.setElevation(dp(3));
        button.setFocusable(true);
        button.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), 0, dp(4), 0);
        button.setLayoutParams(lp);
        button.setOnClickListener(click);
        return button;
    }

    /** 统一弹窗入口：已有一个弹窗时第二个不静默失效，给提示并拒绝叠开。 */
    private AlertDialog showDialog(AlertDialog.Builder builder) {
        return showDialog(builder, null);
    }

    /** neutralAction 非空时中立按钮点击不关弹窗（如复制哈希后继续确认）。 */
    private AlertDialog showDialog(AlertDialog.Builder builder, Runnable neutralAction) {
        if (!alive()) return null;
        // 防重以弹窗本体为准，不以标志为准：侧滑/返回/系统回收关掉弹窗时
        // onDismiss 可能不达，标志卡死会让后续弹窗全被「已有弹窗」挡住。
        if (currentDialog != null && currentDialog.isShowing()) {
            Notify.show("已有弹窗打开，请先处理当前弹窗");
            return null;
        }
        currentDialog = null;
        dialogShowing = false;
        AlertDialog dialog;
        try {
            dialog = builder.create();
        } catch (Throwable e) {
            return null;
        }
        dialog.setOnDismissListener(d -> {
            // 只清自己：旧弹窗的迟到 dismiss 不能清掉新弹窗的标志，
            // 否则第三个弹窗会叠到新弹窗上。
            if (currentDialog == dialog) {
                currentDialog = null;
                dialogShowing = false;
            }
        });
        dialogShowing = true;
        currentDialog = dialog;
        try {
            if (!alive()) throw new WindowManager.BadTokenException("activity gone");
            dialog.show();
        } catch (Throwable e) {
            // 含 BadTokenException：异步回来 Activity 已 destroyed 时不崩、不留假状态。
            if (currentDialog == dialog) {
                dialogShowing = false;
                currentDialog = null;
            }
            return null;
        }
        try {
            if (neutralAction != null && dialog.getButton(AlertDialog.BUTTON_NEUTRAL) != null) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                        .setOnClickListener(v -> neutralAction.run());
            }
            ThemeController.bindDialog(dialog);
        } catch (Throwable ignored) {
            // 弹窗已显示，绑定失败不回滚状态。
        }
        return dialog;
    }

    private void copyText(String label, String text) {
        try {
            ClipboardManager clipboard =
                    (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText(label, text));
                Notify.show("已复制" + label);
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------- 市场源配置 ----------
    // 可填配置源地址（market.json）：多源保存切换，默认 MuseTV。
    // 源地址是用户自填的第三方清单入口，安装确认仍逐包走哈希/验签，
    // 换源不放宽任何安装校验。

    private static final String SOURCE_PREFS = "vp_market_sources";
    private static final String SOURCE_KEY_LIST = "urls";
    private static final String SOURCE_KEY_CURRENT = "current";
    private static final String SOURCE_KEY_NAMES = "names";

    private SharedPreferences sourcePrefs() {
        return getSharedPreferences(SOURCE_PREFS, Context.MODE_PRIVATE);
    }

    private List<String> marketSources() {
        List<String> result = new ArrayList<>();
        result.add(MARKET_URL);
        try {
            JSONArray saved = new JSONArray(
                    sourcePrefs().getString(SOURCE_KEY_LIST, "[]"));
            for (int i = 0; i < saved.length(); i++) {
                String url = saved.optString(i, "").trim();
                if (isValidSourceUrl(url) && !result.contains(url)) result.add(url);
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    private String marketUrl() {
        String current = sourcePrefs().getString(SOURCE_KEY_CURRENT, MARKET_URL);
        return isValidSourceUrl(current) ? current.trim() : MARKET_URL;
    }

    private void saveMarketSource(String url, boolean makeCurrent) {
        List<String> sources = marketSources();
        if (!sources.contains(url)) sources.add(url);
        JSONArray array = new JSONArray();
        for (String source : sources) {
            if (!MARKET_URL.equals(source)) array.put(source);
        }
        SharedPreferences.Editor editor = sourcePrefs().edit()
                .putString(SOURCE_KEY_LIST, array.toString());
        if (makeCurrent) editor.putString(SOURCE_KEY_CURRENT, url);
        editor.apply();
    }

    private String sourceName(String url) {
        try {
            JSONObject names = new JSONObject(
                    sourcePrefs().getString(SOURCE_KEY_NAMES, "{}"));
            return names.optString(url, "").trim();
        } catch (Exception e) {
            return "";
        }
    }

    /** 保存源（名称+地址）：oldUrl 非空且不同时替换旧条目（编辑当前源）。 */
    private void saveMarketSource(String oldUrl, String name, String url) {
        List<String> sources = marketSources();
        if (oldUrl != null && !oldUrl.equals(url) && !MARKET_URL.equals(oldUrl)) {
            sources.remove(oldUrl);
        }
        if (!sources.contains(url)) sources.add(url);
        JSONArray array = new JSONArray();
        for (String source : sources) {
            if (!MARKET_URL.equals(source)) array.put(source);
        }
        JSONObject names;
        try {
            names = new JSONObject(sourcePrefs().getString(SOURCE_KEY_NAMES, "{}"));
        } catch (Exception e) {
            names = new JSONObject();
        }
        try {
            if (oldUrl != null && !oldUrl.equals(url)) names.remove(oldUrl);
            if (name == null || name.trim().isEmpty()) names.remove(url);
            else names.put(url, name.trim());
        } catch (Exception ignored) {
        }
        sourcePrefs().edit()
                .putString(SOURCE_KEY_LIST, array.toString())
                .putString(SOURCE_KEY_NAMES, names.toString())
                .putString(SOURCE_KEY_CURRENT, url)
                .apply();
    }

    private void deleteMarketSource(String url) {
        if (MARKET_URL.equals(url)) return;
        List<String> sources = marketSources();
        sources.remove(url);
        JSONArray array = new JSONArray();
        for (String source : sources) {
            if (!MARKET_URL.equals(source)) array.put(source);
        }
        JSONObject names;
        try {
            names = new JSONObject(sourcePrefs().getString(SOURCE_KEY_NAMES, "{}"));
            names.remove(url);
        } catch (Exception e) {
            names = new JSONObject();
        }
        SharedPreferences.Editor editor = sourcePrefs().edit()
                .putString(SOURCE_KEY_LIST, array.toString())
                .putString(SOURCE_KEY_NAMES, names.toString());
        if (url.equals(marketUrl())) editor.putString(SOURCE_KEY_CURRENT, MARKET_URL);
        editor.apply();
    }

    /** 源地址校验：http/https + 有 host；格式不对不保存、不切换。 */
    static boolean isValidSourceUrl(String url) {
        if (url == null) return false;
        String value = url.trim();
        if (value.isEmpty() || value.length() > 2048) return false;
        try {
            java.net.URI uri = new java.net.URI(value);
            String scheme = uri.getScheme();
            return ("http".equalsIgnoreCase(scheme)
                    || "https".equalsIgnoreCase(scheme))
                    && uri.getHost() != null && !uri.getHost().isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    private String displaySourceLabel(String url) {
        String name = sourceName(url);
        return name.isEmpty() ? sourceLabel(url) : name;
    }

    static String sourceLabel(String url) {
        if (MARKET_URL.equals(url)) return "MuseTV（默认）";
        try {
            String host = new java.net.URI(url).getHost();
            return host == null || host.isEmpty() ? url : host;
        } catch (Exception e) {
            return url;
        }
    }

    /** 相对图标的基准：条目所属源 market.json 所在目录（不是当前选中源）。 */
    static String iconBaseFor(String sourceUrl) {
        String url = canonicalSource(sourceUrl);
        int slash = url.lastIndexOf('/');
        return slash > 0 ? url.substring(0, slash + 1) : ICON_BASE;
    }

    private void showSourceDialog() {
        List<String> sources = marketSources();
        String current = marketUrl();
        String[] labels = new String[sources.size()];
        int checked = 0;
        for (int i = 0; i < sources.size(); i++) {
            labels[i] = displaySourceLabel(sources.get(i)) + "\n" + sources.get(i);
            if (sources.get(i).equals(current)) checked = i;
        }
        showDialog(new AlertDialog.Builder(this)
                .setTitle("市场源（market.json 地址）")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    String url = sources.get(which);
                    saveMarketSource(url, true);
                    dialog.dismiss();
                    synchronized (ICON_FAILED_AT) { ICON_FAILED_AT.clear(); }
                    loadMarket();
                })
                .setNeutralButton("添加/编辑源", (dialog, which) -> {
                    // 按钮监听在自动 dismiss 之前跑，且 dismiss 的
                    // onDismiss 经 Handler 异步达：直接开编辑弹窗会被
                    // 防重挡下（源没法编辑）。先关本弹窗，下一帧再开。
                    dialog.dismiss();
                    App.post(this::showEditSourceDialog);
                })
                .setNegativeButton("取消", null));
    }

    private void showEditSourceDialog() {
        final String editingUrl = marketUrl();
        final boolean editingDefault = MARKET_URL.equals(editingUrl);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        form.setPadding(pad, dp(8), pad, 0);
        EditText nameInput = new EditText(this);
        nameInput.setSingleLine(true);
        nameInput.setHint("源名称（可空，如 我的市场）");
        nameInput.setText(sourceName(editingUrl));
        form.addView(nameInput);
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("https://…/market.json");
        input.setText(editingUrl);
        input.setSelection(input.getText().length());
        form.addView(input);
        AlertDialog dialog = showDialog(new AlertDialog.Builder(this)
                .setTitle(editingDefault ? "添加市场源" : "编辑市场源")
                .setMessage(editingDefault
                        ? "当前是默认 MuseTV 源，地址本身不可改；改好名称/地址保存后"
                                + "将新增为自定义源并立即切换。删掉自定义源即回到默认源。"
                        : "保存后立即切换并拉取；格式须为 http/https 的 market.json 地址。"
                                + "删除当前源后回到默认 MuseTV 源。")
                .setView(form)
                .setPositiveButton("保存并切换", null)
                .setNeutralButton("删除当前源", null)
                .setNegativeButton("取消", null));
        if (dialog == null) return;
        // 校验失败不关弹窗、不丢已填内容（按钮默认监听会无条件 dismiss）。
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String url = input.getText().toString().trim();
            if (!isValidSourceUrl(url)) {
                Notify.show("源地址格式不对：须为 http/https 地址");
                return;
            }
            saveMarketSource(editingUrl, nameInput.getText().toString(), url);
            dialog.dismiss();
            synchronized (ICON_FAILED_AT) { ICON_FAILED_AT.clear(); }
            loadMarket();
        });
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            if (editingDefault) {
                Notify.show("默认源不能删除，改地址保存即新增自定义源");
                return;
            }
            deleteMarketSource(editingUrl);
            dialog.dismiss();
            loadMarket();
        });
    }

    // ---------- 市场清单 ----------

    private void loadMarket() {
        final int seq = ++loadSeq;
        // 本次拉取的源在发起时钉死：拉取期间再切源，旧响应按 seq 作废，
        // 不会把 A 源清单装到 B 源名下。
        final String requestedUrl = marketUrl();
        // 切源后旧列表立即标记过期：新源拉取成功前不可安装/更新
        // （卸载/服务仍可用），失败后也保持标记，不拿旧源包冒充新源。
        if (!entries.isEmpty() && !requestedUrl.equals(entriesSourceUrl)) {
            listStale = true;
        }
        status.setText("正在拉取模块市场（" + sourceLabel(requestedUrl) + "）…");
        if (listStale) renderRows();
        Task.execute(() -> {
            try {
                List<Entry> parsed = fetchMarketWithMirrors(requestedUrl);
                postUi(() -> {
                    if (seq != loadSeq) return; // 旧刷新响应不覆盖新结果
                    entries.clear();
                    entries.addAll(parsed);
                    entriesSourceUrl = requestedUrl;
                    listStale = false;
                    stateCache.clear();
                    int visible = 0;
                    for (Entry e : entries) if (!e.delisted) visible++;
                    defaultStatus = sourceLabel(requestedUrl) + " 模块市场 · " + visible
                            + " 个适用于本机的模块 · 第三方包，安装前确认来源";
                    status.setText(defaultStatus);
                    renderRows();
                    refreshStates();
                });
            } catch (Throwable e) {
                postUi(() -> {
                    if (seq != loadSeq) return;
                    if (!entries.isEmpty()) listStale = true;
                    status.setText("市场拉取失败（" + sourceLabel(requestedUrl) + "）："
                            + e.getMessage()
                            + (entries.isEmpty()
                                    ? "（点刷新重试）"
                                    : "；下方为旧列表，已标记过期，不可安装/更新，"
                                            + "可卸载，点刷新重试"));
                    renderRows();
                });
            }
        });
    }

    /** 镜像候选逐个拉取并解析：坏镜像返回垃圾/空清单也轮换下一候选/直连。 */
    private List<Entry> fetchMarketWithMirrors(String sourceUrl) throws Exception {
        Exception last = null;
        for (String candidate : candidatesWithDirect(sourceUrl)) {
            try {
                Request request = new Request.Builder().url(candidate).build();
                try (Response response = OkHttp.client().newCall(request).execute()) {
                    if (!response.isSuccessful() || response.body() == null) {
                        throw new IOException("HTTP " + response.code());
                    }
                    long declared = response.body().contentLength();
                    if (declared > MAX_MARKET_BYTES) {
                        throw new IOException("清单超过 " + formatSize(MAX_MARKET_BYTES) + " 上限");
                    }
                    // 限长读：声明长度可谎报/缺失，实际字节数才是准绳。
                    String text = new String(
                            readLimited(response.body().byteStream(), MAX_MARKET_BYTES),
                            StandardCharsets.UTF_8);
                    if (text.trim().isEmpty()) throw new IOException("空响应");
                    List<Entry> parsed = parseMarket(text, primaryAbi(), sourceUrl);
                    if (parsed.isEmpty()) throw new IOException("清单为空或无适用条目");
                    return parsed;
                }
            } catch (Exception e) {
                last = e;
                GithubProxy.markCandidateFailed(candidate,
                        GithubProxy.httpCodeFromMessage(e.getMessage()));
            }
        }
        throw last == null ? new IOException("无可用镜像") : last;
    }

    /** 镜像排名候选 + 直连兜底（去重，直连永远在列尾可轮换到）。 */
    private static List<String> candidatesWithDirect(String url) {
        List<String> candidates = new ArrayList<>(GithubProxy.rankedCandidates(url, null));
        String direct = GithubProxy.unwrap(url);
        if (!candidates.contains(direct)) candidates.add(direct);
        return candidates;
    }

    static List<Entry> parseMarket(String body) throws Exception {
        return parseMarket(body, primaryAbi());
    }

    static List<Entry> parseMarket(String body, String primaryAbi) throws Exception {
        return parseMarket(body, primaryAbi, MARKET_URL);
    }

    static List<Entry> parseMarket(String body, String primaryAbi, String sourceUrl)
            throws Exception {
        if (body == null || body.length() > MAX_MARKET_BYTES) {
            throw new IOException("清单超过 " + formatSize(MAX_MARKET_BYTES) + " 上限");
        }
        JSONObject root = new JSONObject(body);
        JSONArray plugins = root.optJSONArray("plugins");
        if (plugins == null) throw new IOException("清单格式不对：缺 plugins 数组");
        if (plugins.length() > MAX_MARKET_ENTRIES) {
            throw new IOException("清单条目超过 " + MAX_MARKET_ENTRIES + " 条上限");
        }
        List<Entry> result = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        for (int i = 0; i < plugins.length(); i++) {
            JSONObject o = plugins.optJSONObject(i);
            if (o == null) continue;
            if (!platformMatches(o.optJSONArray("platforms"))) continue;
            Entry e = new Entry();
            e.id = o.optString("id", "").trim();
            e.sourceUrl = canonicalSource(sourceUrl);
            // 字段截断：清单是不可信输入，超长文本不进 UI/记录。
            e.name = clip(o.optString("name", e.id).trim(), 200);
            e.author = clip(o.optString("author", "").trim(), 200);
            e.desc = clip(o.optString("desc", "").trim(), 2000);
            e.version = clip(o.optString("version", "").trim(), 100);
            e.type = clip(o.optString("type", "").trim(), 100);
            e.category = clip(o.optString("category", "").trim(), 100);
            e.subCategory = clip(o.optString("subCategory", "").trim(), 100);
            e.url = o.optString("url", "").trim();
            e.icon = clip(o.optString("icon", "").trim(), 2048);
            e.md5 = o.optString("md5", "").trim().toLowerCase(Locale.ROOT);
            e.sha256 = o.optString("sha256", "").trim().toLowerCase(Locale.ROOT);
            e.pkg = o.optString("pkg", "").trim();
            if (!isValidPackageName(e.pkg)) e.pkg = "";
            e.changelog = clip(o.optString("changelog", "").trim(), 8000);
            e.delisted = o.optBoolean("delisted", false);
            e.size = o.optLong("size", 0);
            JSONArray tags = o.optJSONArray("tags");
            if (tags != null) {
                for (int t = 0; t < Math.min(tags.length(), 32); t++) {
                    String tag = tags.optString(t, "").trim();
                    if (!tag.isEmpty()) e.tags.add(tag);
                }
            }
            JSONArray abis = o.optJSONArray("abis");
            if (abis != null) {
                for (int t = 0; t < Math.min(abis.length(), 16); t++) {
                    String abi = normalizeAbi(abis.optString(t, ""));
                    if (!abi.isEmpty()) e.abis.add(abi);
                }
            }
            // id 白名单：../ 之类直接丢弃，篡改清单进不了落盘/删除路径。
            if (!isValidId(e.id) || e.url.isEmpty() || e.url.length() > 2048) continue;
            if (!seenIds.add(e.id)) continue; // 重复 id 只留第一条
            if (!abiMatches(e, primaryAbi)) continue;
            result.add(e);
        }
        return result;
    }

    private static String clip(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static boolean platformMatches(JSONArray platforms) {
        if (platforms == null || platforms.length() == 0) return true;
        for (int i = 0; i < platforms.length(); i++) {
            String p = platforms.optString(i, "").trim().toLowerCase(Locale.ROOT);
            if (p.equals("android") || p.equals("universal") || p.equals("all")
                    || p.equals("any") || p.equals("android-tv") || p.equals("android_tv")
                    || p.equals("tv")) {
                return true;
            }
        }
        return false;
    }

    static String normalizeAbi(String abi) {
        if (abi == null) return "";
        String a = abi.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        if (a.equals("arm64") || a.equals("aarch64")) return "arm64-v8a";
        if (a.equals("armeabi") || a.equals("armv7") || a.equals("armv7-a") || a.equals("armv7a")) {
            return "armeabi-v7a";
        }
        return a;
    }

    private static String primaryAbi() {
        String[] supported = Build.SUPPORTED_ABIS;
        if (supported != null && supported.length > 0 && supported[0] != null) {
            return normalizeAbi(supported[0]);
        }
        return normalizeAbi(Build.CPU_ABI == null ? "" : Build.CPU_ABI);
    }

    /**
     * ABI 严格过滤：只认本机主 ABI。arm64 机 SUPPORTED_ABIS 里也有
     * armeabi-v7a，旧口径会把 32 位变体一起显示易装错；清单没写 abis
     * 时按 id/名称里的 arm32/32 位、arm64 标记兜底判断。
     */
    static boolean abiMatches(Entry e, String primaryAbi) {
        String primary = normalizeAbi(primaryAbi);
        if (!e.abis.isEmpty()) return e.abis.contains(primary);
        String id = e.id.toLowerCase(Locale.ROOT);
        if (id.endsWith("-arm32") || id.endsWith("_arm32")
                || e.name.contains("32 位") || e.name.contains("32位")) {
            return "armeabi-v7a".equals(primary);
        }
        if (id.endsWith("-arm64") || id.endsWith("_arm64")) {
            return "arm64-v8a".equals(primary);
        }
        return true;
    }

    /** id/包名白名单：字母数字开头，只许 ._-，且不含连续点。 */
    static boolean isValidId(String id) {
        if (id == null || id.isEmpty() || id.length() > 64) return false;
        if (id.contains("..")) return false;
        char first = id.charAt(0);
        if (!Character.isLetterOrDigit(first)) return false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '.' && c != '_' && c != '-') return false;
        }
        return true;
    }

    static boolean isValidPackageName(String pkg) {
        if (pkg == null || pkg.isEmpty() || !pkg.contains(".")) return false;
        for (String part : pkg.split("\\.")) {
            if (part.isEmpty()) return false;
            char first = part.charAt(0);
            if (!Character.isLetter(first) && first != '_') return false;
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                if (!Character.isLetterOrDigit(c) && c != '_') return false;
            }
        }
        return true;
    }

    // ---------- 路径与已安装状态 ----------

    private File marketRoot() {
        return new File(new File(getFilesDir(), "lab"), "market");
    }

    /** 市场条目目录，canonical 父目录必须是市场根，越界直接抛。 */
    private File entryDir(Entry e) {
        // 源隔离目录：自定义源同 id 不与默认源/他源共用市场目录。
        return checkedChild(marketRoot(), e.storageId());
    }

    private static File checkedChild(File root, String name) {
        if (!isValidId(name)) throw new IllegalArgumentException("非法模块 id：" + name);
        try {
            File child = new File(root, name);
            String rootPath = root.getCanonicalPath();
            String childPath = child.getCanonicalPath();
            if (!childPath.startsWith(rootPath + File.separator)
                    || childPath.substring(rootPath.length() + 1).contains(File.separator)) {
                throw new IllegalArgumentException("模块路径越界：" + name);
            }
            return child;
        } catch (IOException ex) {
            throw new IllegalArgumentException("模块路径校验失败：" + name, ex);
        }
    }

    /** canonical 前缀校验：file 必须严格位于 root 之下（不等于 root 本身）。 */
    static boolean isUnder(File root, File file) {
        if (root == null || file == null) return false;
        try {
            String rootPath = root.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            return filePath.startsWith(rootPath + File.separator);
        } catch (IOException e) {
            return false;
        }
    }

    /** 只删 root 之下的路径，返回值如实报告删没删干净。 */
    static boolean deleteTreeUnder(File root, File file) {
        if (file == null || !file.exists()) return true;
        if (!isUnder(root, file)) return false;
        return deleteTree(file);
    }

    private static boolean deleteTree(File file) {
        if (file == null || !file.exists()) return true;
        boolean ok = true;
        if (file.isDirectory() && !isSymlink(file)) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) ok = deleteTree(child) && ok;
            }
        }
        return file.delete() && ok;
    }

    private static boolean isSymlink(File file) {
        try {
            return !file.getCanonicalPath().equals(file.getAbsolutePath());
        } catch (IOException e) {
            return false;
        }
    }

    private JSONObject readRecord(File dir) {
        File record = new File(dir, ".market.json");
        if (!record.isFile()) return null;
        try {
            return new JSONObject(new String(readAll(record), StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    /**
     * 核对真实状态（后台线程调用，含文件 IO 与 PackageManager 查询）：
     * vpm 看 VpStore；apk 只认系统包（记录只提供包名/已下载标记）；
     * zip 已登记实验室且包目录真有二进制才算已安装，其余落盘一律未启用。
     */
    private InstallState computeState(Entry e) {
        try {
            if (e.isVpm()) {
                VpStore.Record record = VpRuntime.get().store().record(e.id);
                return record == null ? InstallState.notInstalled()
                        : new InstallState(StateKind.INSTALLED, record.version, "", "", null);
            }
            JSONObject record = readRecord(entryDir(e));
            if (e.isApk()) {
                String pkg = !e.pkg.isEmpty() ? e.pkg
                        : record == null ? "" : record.optString("pkg", "");
                if (!isValidPackageName(pkg)) pkg = "";
                if (!pkg.isEmpty()) {
                    try {
                        PackageInfo info = getPackageManager().getPackageInfo(pkg, 0);
                        return new InstallState(StateKind.INSTALLED,
                                info.versionName == null ? "" : info.versionName, pkg, "", record);
                    } catch (Exception ignored) {
                        // 系统里没装（取消安装/已卸载）：回落已下载未安装。
                    }
                }
                if (record != null) {
                    return new InstallState(StateKind.APK_DOWNLOADED,
                            record.optString("version", ""), pkg, "", record);
                }
                return InstallState.notInstalled();
            }
            if (record == null) return InstallState.notInstalled();
            String version = record.optString("version", "");
            String labName = record.optString("labName", "");
            if (record.optBoolean("enabled", false) && isValidId(labName)
                    && !RESERVED_LAB_NAMES.contains(labName)) {
                File packageDir = checkedChild(LabEnv.baseRoot(this), labName);
                JSONObject marker = readRecord(packageDir);
                LabModels.Item item = new LabModels.Item();
                item.name = labName;
                item.binary_path = record.optString("binaryPath", "");
                // 标记必须属于本条目：同名包被另一条目占用时，本条目
                // 不能冒充已安装（否则卸载会删掉另一个包）。
                if (markerBelongsTo(e, marker)
                        && LabEnv.installed(this, item)) {
                    InstallState state = new InstallState(
                            StateKind.INSTALLED, version, "", labName, record);
                    LabRegistration service = planLabRegistration(e, packageDir);
                    if (service != null) {
                        state.serviceCommand = service.serviceCommand;
                        state.servicePort = service.servicePort;
                    }
                    return state;
                }
                // 实验室包已被别处卸载：记录陈旧，按未安装处理（重装覆盖）。
                return InstallState.notInstalled();
            }
            return new InstallState(StateKind.DOWNLOADED_NOT_ENABLED, version, "", labName, record);
        } catch (Throwable ignored) {
            return InstallState.notInstalled();
        }
    }

    /** 后台批量核对状态后回主线程渲染，render 本身不做逐行 IO。 */
    private void refreshStates() {
        final int seq = ++stateSeq;
        final List<Entry> snapshot = new ArrayList<>(entries);
        Task.execute(() -> {
            Map<String, InstallState> computed = new HashMap<>();
            for (Entry e : snapshot) {
                // Older builds only landed service packages on disk;
                // adopt them into the lab runtime on sight so the
                // user does not have to re-download to enable them.
                // 迁入+核对同持文件系统锁：并发 refresh 不互相删包，
                // 也不会读到安装换入一半的目录误报未安装。
                synchronized (MARKET_FS_LOCK) {
                    try { adoptDownloaded(e); } catch (Throwable ignored) { }
                    computed.put(e.storageId(), computeState(e));
                }
            }
            postUi(() -> {
                if (seq != stateSeq) return;
                stateCache.clear();
                stateCache.putAll(computed);
                renderRows();
            });
        });
    }

    private static byte[] readAll(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return out.toByteArray();
        }
    }

    /**
     * 版本比较：容忍 v 前缀；预发布段（-beta/-rc 等）小于正式版，
     * alpha &lt; beta &lt; rc &lt; 正式；a&gt;b 返回正数。
     */
    static int compareVersion(String a, String b) {
        String[] pa = splitVersion(a);
        String[] pb = splitVersion(b);
        int cmp = compareVersionParts(pa[0], pb[0]);
        if (cmp != 0) return cmp;
        return comparePrerelease(pa[1], pb[1]);
    }

    /** 返回 [主版本, 预发布段]，去掉 v 前缀与 +构建号。 */
    private static String[] splitVersion(String version) {
        String v = version == null ? "" : version.trim();
        if (v.startsWith("v") || v.startsWith("V")) v = v.substring(1);
        int plus = v.indexOf('+');
        if (plus >= 0) v = v.substring(0, plus);
        int dash = v.indexOf('-');
        if (dash >= 0) return new String[]{v.substring(0, dash), v.substring(dash + 1)};
        return new String[]{v, ""};
    }

    private static int compareVersionParts(String a, String b) {
        String[] pa = a.split("\\.");
        String[] pb = b.split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            String sa = i < pa.length ? pa[i] : "0";
            String sb = i < pb.length ? pb[i] : "0";
            long na = parseLongOr(sa, -1);
            long nb = parseLongOr(sb, -1);
            int cmp = (na >= 0 && nb >= 0) ? Long.compare(na, nb) : sa.compareTo(sb);
            if (cmp != 0) return cmp;
        }
        return 0;
    }

    private static int comparePrerelease(String a, String b) {
        if (a.isEmpty() && b.isEmpty()) return 0;
        if (a.isEmpty()) return 1; // 正式版 > 预发布
        if (b.isEmpty()) return -1;
        String[] pa = a.split("[.\\-]");
        String[] pb = b.split("[.\\-]");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            if (i >= pa.length) return -1;
            if (i >= pb.length) return 1;
            String sa = pa[i].toLowerCase(Locale.ROOT);
            String sb = pb[i].toLowerCase(Locale.ROOT);
            int ra = prereleaseRank(sa);
            int rb = prereleaseRank(sb);
            if (ra != rb) return Integer.compare(ra, rb);
            long na = parseLongOr(sa, -1);
            long nb = parseLongOr(sb, -1);
            int cmp = (na >= 0 && nb >= 0) ? Long.compare(na, nb) : sa.compareTo(sb);
            if (cmp != 0) return cmp;
        }
        return 0;
    }

    private static int prereleaseRank(String part) {
        if (part.startsWith("alpha") || part.equals("a")) return 0;
        if (part.startsWith("beta") || part.equals("b")) return 1;
        if (part.startsWith("rc") || part.startsWith("pre")) return 2;
        return 3;
    }

    private static long parseLongOr(String s, long fallback) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    // ---------- 列表渲染 ----------

    private void renderRows() {
        if (list == null) return;
        lastServiceSignature = serviceSignature();
        list.removeAllViews();
        ThemeTokens tokens = ThemeController.current();
        String busy = busyId();
        int shown = 0;
        for (Entry e : entries) {
            InstallState state = stateCache.get(e.storageId());
            // 已下架条目只对已装/已下载用户可见，保证能卸载/删除。
            if (e.delisted && (state == null || state.kind == StateKind.NOT_INSTALLED)) continue;
            if ("env".equals(filter) && !"env".equals(e.category)) continue;
            if ("app".equals(filter) && !"app".equals(e.category)) continue;
            if ("installed".equals(filter)
                    && (state == null || state.kind == StateKind.NOT_INSTALLED)) continue;
            list.addView(row(e, state, busy, tokens));
            shown++;
        }
        if (shown == 0) {
            TextView empty = new TextView(this);
            empty.setText(entries.isEmpty() ? "市场为空或尚未拉取成功。" : "该分类下没有模块。");
            empty.setTextColor(tokens.colorOnSurfaceVariant());
            empty.setPadding(dp(8), dp(24), dp(8), dp(24));
            list.addView(empty);
        }
    }

    private View row(Entry e, InstallState state, String busy, ThemeTokens tokens) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardDrawable(tokens));
        card.setElevation(dp(3));
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(6));
        card.setLayoutParams(lp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setCornerRadius(dp(10));
        iconBg.setColor(tokens.colorSurfaceContainerHigh());
        icon.setBackground(iconBg);
        head.addView(icon);
        loadIcon(e, icon);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, dp(8), 0);
        TextView name = new TextView(this);
        name.setText(e.name);
        name.setTextSize(16);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(tokens.colorOnSurface());
        texts.addView(name);
        TextView meta = new TextView(this);
        StringBuilder sb = new StringBuilder();
        if (!e.version.isEmpty()) sb.append("v").append(e.version.replaceFirst("^[vV]", ""));
        if (e.size > 0) sb.append(" · ").append(formatSize(e.size));
        sb.append(" · ").append(categoryLabel(e));
        if (!e.abis.isEmpty()) sb.append(" · ").append(String.join("/", e.abis));
        if (!e.author.isEmpty()) sb.append(" · ").append(e.author);
        if (e.delisted) sb.append("\n已下架（仅可卸载/删除）");
        if (listStale) sb.append("\n旧列表已过期（源已切换/拉取失败），不可安装/更新");
        if (state != null && state.kind != StateKind.NOT_INSTALLED) {
            sb.append("\n").append(stateLabel(state));
            if (!state.version.isEmpty()) {
                sb.append(" v").append(state.version.replaceFirst("^[vV]", ""));
            }
            int cmp = compareVersion(e.version, state.version);
            if (cmp > 0) sb.append("（有新版）");
            else if (cmp < 0 && state.kind == StateKind.INSTALLED) sb.append("（市场版较旧）");
        }
        meta.setText(sb.toString());
        meta.setTextColor(tokens.colorOnSurfaceVariant());
        meta.setTextSize(12);
        texts.addView(meta);
        head.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head);

        if (!e.desc.isEmpty()) {
            TextView desc = new TextView(this);
            desc.setText(e.desc);
            desc.setTextColor(tokens.colorOnSurfaceVariant());
            desc.setTextSize(13);
            desc.setMaxLines(3);
            desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
            desc.setPadding(0, dp(8), 0, dp(4));
            card.addView(desc);
        }

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(8), 0, 0);
        boolean working = e.storageId().equals(busy);
        boolean otherBusy = !busy.isEmpty() && !working;
        if (working) {
            actions.addView(actionButton("处理中…", v -> { }));
        } else if (state == null) {
            actions.addView(actionButton("状态核对中…", v -> { }));
        } else if (state.kind == StateKind.NOT_INSTALLED) {
            if (!e.delisted && !listStale) {
                actions.addView(actionButton("安装", v -> confirmInstall(e, state)));
            } else if (!e.delisted) {
                actions.addView(actionButton("旧列表·不可安装", v -> { }));
            }
        } else {
            int cmp = compareVersion(e.version, state.version);
            if (!e.delisted && !otherBusy && !listStale) {
                if (state.kind == StateKind.APK_DOWNLOADED) {
                    actions.addView(actionButton("打开系统安装器",
                            v -> confirmInstall(e, state)));
                } else if (cmp > 0) {
                    actions.addView(actionButton(
                            (state.kind == StateKind.INSTALLED ? "更新到 v" : "更新下载 v")
                                    + e.version.replaceFirst("^[vV]", ""),
                            v -> confirmInstall(e, state)));
                } else if (cmp < 0 && state.kind == StateKind.INSTALLED) {
                    actions.addView(actionButton(
                            "降级到 v" + e.version.replaceFirst("^[vV]", ""),
                            v -> confirmInstall(e, state)));
                } else {
                    actions.addView(actionButton(
                            state.kind == StateKind.INSTALLED ? "重新安装" : "重新下载",
                            v -> confirmInstall(e, state)));
                }
            }
            if (state.kind == StateKind.INSTALLED
                    && !state.serviceCommand.isEmpty()) {
                boolean running = LabRunner.isRunning(
                        state.labName + "/market_service");
                actions.addView(actionButton(
                        running ? "停止服务" : "启动服务",
                        v -> toggleService(e, state)));
            }
            actions.addView(actionButton(uninstallLabel(e, state),
                    v -> confirmUninstall(e, state)));
        }
        if (!e.changelog.isEmpty()) {
            actions.addView(actionButton("更新日志", v -> showText(e.name + " 更新日志", e.changelog)));
        }
        HorizontalScrollView actionScroll = new HorizontalScrollView(this);
        actionScroll.setHorizontalScrollBarEnabled(false);
        actionScroll.addView(actions);
        card.addView(actionScroll);
        return card;
    }

    /** 卡片面：玻璃开启时（表面色带透明）加亮边+顶部高光，关时实色描边。 */
    private Drawable cardDrawable(ThemeTokens tokens) {
        int fill = tokens.colorSurfaceContainer();
        GradientDrawable base = new GradientDrawable();
        base.setCornerRadius(dp(18));
        base.setColor(fill);
        boolean glass = ((fill >>> 24) & 0xFF) < 0xFF;
        base.setStroke(Math.max(1, dp(1)),
                glass ? ThemeTokens.GLASS_OUTLINE : tokens.colorOutlineVariant());
        if (!glass) return base;
        GradientDrawable highlight = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x33FFFFFF, 0x00FFFFFF});
        highlight.setCornerRadius(dp(18));
        LayerDrawable layers = new LayerDrawable(new Drawable[]{base, highlight});
        layers.setLayerInset(1, dp(1), dp(1), dp(1), dp(24));
        return layers;
    }

    private String stateLabel(InstallState state) {
        switch (state.kind) {
            case INSTALLED:
                if (!state.serviceCommand.isEmpty()) {
                    boolean running = LabRunner.isRunning(
                            state.labName + "/market_service");
                    return "已安装 · 服务" + (running ? "运行中" : "已停止")
                            + (state.servicePort > 0
                                    ? " · http://127.0.0.1:" + state.servicePort
                                    : "");
                }
                return "已安装";
            case DOWNLOADED_NOT_ENABLED: return "已下载未启用（仅落盘）";
            case APK_DOWNLOADED: return "已下载未安装";
            default: return "";
        }
    }

    private static String uninstallLabel(Entry e, InstallState state) {
        if (state.kind == StateKind.DOWNLOADED_NOT_ENABLED) return "删除下载";
        if (state.kind == StateKind.APK_DOWNLOADED) return "删除记录";
        return "卸载";
    }

    private String categoryLabel(Entry e) {
        String base;
        if ("env".equals(e.category)) base = "运行环境";
        else if ("app".equals(e.category)) base = "应用";
        else if (!e.category.isEmpty()) base = e.category;
        else base = "未分类";
        String type;
        switch (e.type) {
            case "import": type = e.isVpm() ? "扩展模块" : "导入包"; break;
            case "server": type = "服务"; break;
            case "source": type = "源"; break;
            case "apk": type = "APK"; break;
            case "live": type = "直播源"; break;
            default: type = e.type;
        }
        StringBuilder sb = new StringBuilder(base);
        if (!type.isEmpty()) sb.append(" / ").append(type);
        if (!e.tags.isEmpty()) sb.append(" · ").append(String.join(" ", e.tags));
        return sb.toString();
    }

    static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024f);
        if (bytes < 1024L * 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f MB", bytes / 1024f / 1024f);
        }
        return String.format(Locale.ROOT, "%.2f GB", bytes / 1024f / 1024f / 1024f);
    }

    private void loadIcon(Entry e, ImageView view) {
        if (e.icon.isEmpty()) return;
        String url = e.icon.startsWith("http") ? e.icon : iconBaseFor(e.sourceUrl) + e.icon;
        view.setTag(url);
        synchronized (ICON_CACHE) {
            Bitmap cached = ICON_CACHE.get(url);
            if (cached != null) {
                view.setImageBitmap(cached);
                return;
            }
            Long failedAt = ICON_FAILED_AT.get(url);
            if (failedAt != null && System.currentTimeMillis() - failedAt < ICON_FAIL_RETRY_MS) {
                return; // 失败冷却内不重试，手动刷新清冷却
            }
            List<WeakReference<ImageView>> waiters = ICON_WAITERS.get(url);
            if (waiters == null) {
                waiters = new ArrayList<>();
                ICON_WAITERS.put(url, waiters);
            }
            waiters.add(new WeakReference<>(view));
            if (!ICON_IN_FLIGHT.add(url)) return; // 同图标只拉一次
        }
        Task.execute(() -> {
            Bitmap bitmap = null;
            try {
                bitmap = fetchIconWithMirrors(url);
            } catch (Exception ignored) {
                // 图标失败只留占位底色，不影响安装。
            }
            List<WeakReference<ImageView>> waiters;
            synchronized (ICON_CACHE) {
                ICON_IN_FLIGHT.remove(url);
                waiters = ICON_WAITERS.remove(url);
                if (bitmap != null) {
                    ICON_CACHE.put(url, bitmap);
                    ICON_FAILED_AT.remove(url);
                } else {
                    ICON_FAILED_AT.put(url, System.currentTimeMillis());
                }
            }
            if (bitmap == null || waiters == null) return;
            final Bitmap loaded = bitmap;
            postUi(() -> {
                for (WeakReference<ImageView> ref : waiters) {
                    ImageView target = ref.get();
                    if (target != null && url.equals(target.getTag())) {
                        target.setImageBitmap(loaded);
                    }
                }
            });
        });
    }

    /** 图标镜像轮换 + 大小上限 + 采样解码，防坏镜像与 OOM。 */
    private Bitmap fetchIconWithMirrors(String url) throws Exception {
        Exception last = null;
        for (String candidate : candidatesWithDirect(url)) {
            try {
                Request request = new Request.Builder().url(candidate).build();
                try (Response response = OkHttp.client().newCall(request).execute()) {
                    if (!response.isSuccessful() || response.body() == null) {
                        throw new IOException("HTTP " + response.code());
                    }
                    byte[] bytes = readLimited(response.body().byteStream(), MAX_ICON_BYTES);
                    Bitmap bitmap = decodeSampled(bytes, 256);
                    if (bitmap == null) throw new IOException("图标解码失败");
                    return bitmap;
                }
            } catch (Exception ex) {
                last = ex;
                GithubProxy.markCandidateFailed(candidate,
                        GithubProxy.httpCodeFromMessage(ex.getMessage()));
            }
        }
        throw last == null ? new IOException("无可用镜像") : last;
    }

    private static byte[] readLimited(InputStream in, long maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) throw new IOException("响应超过上限");
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static Bitmap decodeSampled(byte[] bytes, int maxDim) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        while (bounds.outWidth / (sample * 2) >= maxDim
                || bounds.outHeight / (sample * 2) >= maxDim) {
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }

    private void showText(String title, String text) {
        showDialog(new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(text)
                .setPositiveButton("关闭", null));
    }

    private void toggleService(Entry e, InstallState state) {
        String key = state.labName + "/market_service";
        if (LabRunner.isRunning(key)) {
            LabRunner.stop(key);
            Notify.show("服务已停止：" + e.name);
            renderRows();
            return;
        }
        if (state.serviceCommand.contains("exec node")
                && !nodeAvailable()) {
            Notify.show("需先在市场安装 Node.js 运行时，再启动 " + e.name);
            return;
        }
        LabModels.Item item = new LabModels.Item();
        item.name = state.labName;
        item.binary_path = state.record == null ? ""
                : state.record.optString("binaryPath", "");
        item.var_path = new java.util.HashMap<>();
        item.var_path.put("LD_LIBRARY_PATH", "bin");
        LabRunner.runShellCommand(this, item, key, state.serviceCommand,
                new LabRunner.OutputListener() {
                    @Override public void onOutput(String text) { }
                    @Override public void onExit(int code) {
                        postUi(() -> {
                            // 回调排队期间已重启且新服务在跑：旧退出提示作废，
                            // 不能对着运行中的服务弹「启动失败」。
                            if (!LabRunner.isRunning(key)) {
                                Notify.show(code == 0
                                        ? "服务已退出：" + e.name
                                        : "服务启动失败（退出码 " + code
                                                + "），实验室详情可看日志：" + e.name);
                            }
                            renderRows();
                        });
                    }
                });
        Notify.show("服务启动中：" + e.name
                + (state.servicePort > 0
                        ? " · http://127.0.0.1:" + state.servicePort : ""));
        renderRows();
    }

    private boolean nodeAvailable() {
        File base = LabEnv.baseRoot(this);
        return new File(base, "nodejs/bin/node").isFile()
                || new File(LabEnv.sharedBin(this), "node").exists();
    }

    /**
     * 把旧版仅落盘的服务包迁入实验室运行时（同文件系统改名）。
     *
     * <p>并发/原子性不变量：全程持 {@link #MARKET_FS_LOCK} 并在锁内重读记录，
     * 并发 refresh 的后到者看到已启用就退出，绝不删已装包；目标目录只要
     * 非空（无论有无市场标记、是不是本条目）一律不删不覆盖，只删空目录；
     * 同名包有任何命令在跑时不迁入；启用标记在改名前写进包内，改名即
     * 原子就位，另留迁入墓碑文件，改名后崩溃也能按墓碑修复入口记录。
     */
    private void adoptDownloaded(Entry e) throws Exception {
        if (e.isVpm() || e.isApk()) return;
        synchronized (MARKET_FS_LOCK) {
            // 有安装/卸载在跑时不插手（同 labName 的异条目也可能正在换包），
            // 下一次 refresh 再迁。
            if (!busyId().isEmpty()) return;
            File dir = entryDir(e);
            JSONObject record = readRecord(dir);
            File labRoot = LabEnv.baseRoot(this);
            if (record == null) {
                repairAdoptionAfterCrash(e, labRoot);
                return;
            }
            LabRegistration registration = planLabRegistration(e, dir);
            if (registration == null) return;
            String version = record.optString("version", "");
            if (version.isEmpty()) version = e.version;
            // 同名隔离：目标名被另一市场条目占用时迁入隔离目录，
            // 不覆盖、不删除对方的包。
            registration.labName = resolveLabName(e, registration.labName, labRoot);
            File packageDir = checkedChild(labRoot, registration.labName);
            JSONObject marker = readRecord(packageDir);
            if (record.optBoolean("enabled", false)
                    && markerBelongsTo(e, marker)) {
                adoptTombstone(e).delete(); // 已迁好，墓碑是残留
                return;
            }
            // 已启用但包目录不在/标记不对，且落盘目录里还有包内容：
            // 是改名前崩溃的待迁状态，继续走迁入；其余情况下面统一拦截。
            if (isLabServiceRunning(registration.labName)) return;
            if (packageDir.exists()) {
                if (marker != null) {
                    // 同名已装包（本条目或异条目）绝不删：同条目同版本时
                    // 只把陈旧的未启用记录修复为已启用。
                    if (markerBelongsTo(e, marker)
                            && marker.optBoolean("enabled", false)
                            && version.equals(marker.optString("version", ""))) {
                        writeMarketRecord(dir, e, true, registration.labName,
                                registration.binaryPath, "", version);
                    }
                    return;
                }
                File[] children = packageDir.listFiles();
                if (!packageDir.isDirectory()
                        || (children != null && children.length > 0)) {
                    return; // 非市场所有的同名包/文件，不覆盖
                }
                if (!packageDir.delete()) return; // 只删空目录
            }
            if (!marketRoot().exists()) marketRoot().mkdirs();
            writeJsonAtomic(adoptTombstone(e), new JSONObject()
                    .put("id", e.id)
                    .put("source", canonicalSource(e.sourceUrl))
                    .put("labName", registration.labName)
                    .put("version", version)
                    .put("binaryPath", registration.binaryPath));
            // 启用标记先写进包内再改名：包目录一出现就是完整已装状态。
            writeMarketRecord(dir, e, true, registration.labName,
                    registration.binaryPath, "", version);
            if (!dir.renameTo(packageDir)) {
                try {
                    writeMarketRecord(dir, e, false, registration.labName,
                            registration.binaryPath, "", version);
                } catch (Exception ignored) {
                }
                adoptTombstone(e).delete();
                return;
            }
            linkSharedBin(packageDir);
            registerLabEntry(e, registration);
            LabConfig.get().saveInstalledVersion(registration.labName, version);
            File recordDir = entryDir(e);
            if (!recordDir.exists()) recordDir.mkdirs();
            writeMarketRecord(recordDir, e, true, registration.labName,
                    registration.binaryPath, "", version);
            adoptTombstone(e).delete();
        }
    }

    /** 改名后、入口记录写完前崩溃：按墓碑修复入口记录与登记，不动包目录。 */
    private void repairAdoptionAfterCrash(Entry e, File labRoot) throws Exception {
        File tombstone = adoptTombstone(e);
        JSONObject pending = readJsonFile(tombstone);
        if (pending == null || !e.id.equals(pending.optString("id", ""))
                || !canonicalSource(pending.optString("source", ""))
                        .equals(canonicalSource(e.sourceUrl))) return;
        String labName = pending.optString("labName", "");
        if (!isValidId(labName) || RESERVED_LAB_NAMES.contains(labName)) {
            tombstone.delete();
            return;
        }
        File packageDir = checkedChild(labRoot, labName);
        JSONObject marker = readRecord(packageDir);
        if (!markerBelongsTo(e, marker)) {
            tombstone.delete(); // 包没迁成/已被卸/属他源，墓碑作废
            return;
        }
        String version = pending.optString("version", "");
        if (version.isEmpty()) version = marker.optString("version", e.version);
        LabRegistration registration = planLabRegistration(e, packageDir);
        if (registration != null) {
            // 登记名以墓碑为准（同名隔离目录），不能用重算的包内名，
            // 否则入口会指向另一个同名包的目录。
            registration.labName = labName;
            linkSharedBin(packageDir);
            registerLabEntry(e, registration);
            LabConfig.get().saveInstalledVersion(labName, version);
        }
        File recordDir = entryDir(e);
        if (!recordDir.exists()) recordDir.mkdirs();
        writeMarketRecord(recordDir, e, true, labName,
                pending.optString("binaryPath", ""), "", version);
        tombstone.delete();
    }

    private File adoptTombstone(Entry e) {
        return new File(marketRoot(), ".adopt-" + e.storageId() + ".json");
    }

    /** 同名实验室包有任何命令在跑（不只 market_service）就不动它的目录。 */
    private static boolean isLabServiceRunning(String labName) {
        String prefix = labName + "/";
        for (String key : LabRunner.runningKeys()) {
            if (key.startsWith(prefix)) return true;
        }
        return false;
    }

    private JSONObject readJsonFile(File file) {
        if (file == null || !file.isFile()) return null;
        try {
            return new JSONObject(new String(readAll(file), StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return null;
        }
    }

    /** 临时文件 + 改名原子写 JSON，读者不会读到半截内容。 */
    private static void writeJsonAtomic(File target, JSONObject json) throws Exception {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(parent, target.getName()
                + ".tmp-" + Thread.currentThread().getId());
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(json.toString().getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(target)) {
            try (FileOutputStream out = new FileOutputStream(target)) {
                out.write(json.toString().getBytes(StandardCharsets.UTF_8));
            }
            tmp.delete();
        }
    }

    // ---------- 安装 / 更新 / 卸载 ----------

    /** 第三方受信任提示 + 完整哈希确认；缺哈希/哈希格式坏直接拒绝。 */
    private void confirmInstall(Entry e, InstallState state) {
        if (!busyId().isEmpty() || e.delisted) return;
        if (listStale) {
            Notify.show("市场源已切换或拉取失败，旧列表不可安装，请刷新成功后再试");
            return;
        }
        if (!e.hasValidHash() || e.hasMalformedHash()) {
            showDialog(new AlertDialog.Builder(this)
                    .setTitle("无法安装 " + e.name)
                    .setMessage("市场清单缺少有效的 MD5/SHA-256 哈希，无法校验包完整性，"
                            + "已拒绝安装。请等市场补齐哈希后再试。")
                    .setPositiveButton("关闭", null));
            return;
        }
        int cmp = state == null ? 1 : compareVersion(e.version, state.version);
        boolean downgrade = state != null && state.kind == StateKind.INSTALLED && cmp < 0;
        StringBuilder message = new StringBuilder();
        if (!e.desc.isEmpty()) message.append(e.desc).append("\n\n");
        message.append("版本：").append(e.version.isEmpty() ? "—" : e.version);
        if (e.size > 0) message.append(" · ").append(formatSize(e.size));
        message.append("\n");
        if (!e.author.isEmpty()) message.append("作者：").append(e.author).append("\n");
        message.append(sourceTrustLine(e.sourceUrl));
        if (!e.sha256.isEmpty()) message.append("SHA-256：\n").append(e.sha256).append("\n");
        if (!e.md5.isEmpty()) message.append("MD5：\n").append(e.md5).append("\n");
        message.append("\n");
        if (downgrade) {
            message.append("注意：市场版本低于已安装版本，这是降级安装，"
                    + "模块数据可能与旧版本不兼容。\n\n");
        }
        if (e.isVpm()) {
            message.append("这是 VodPlus 扩展模块，代码将在应用进程内运行。"
                    + "下载后还会校验签名并展示发布者指纹，再次确认才安装。");
        } else if (e.isApk()) {
            message.append("这是独立 APK，下载校验后交系统安装器安装；"
                    + "是否已装以系统包状态为准，取消安装不会显示已安装。");
        } else if (e.isZip() && "import".equals(e.type)) {
            message.append("这是导入包：含二进制时将解到实验室包目录并登记实验室分组入口；"
                    + "无二进制或包名冲突时只落盘并显示未启用。只安装可信来源。");
        } else {
            message.append("本机没有这类包（服务/源/直播等）的对应运行时，"
                    + "下载后只落盘到实验室市场目录，不会启用，也不会显示已安装。只下载可信来源。");
        }
        String title = (downgrade ? "降级 " : cmp > 0 && state != null
                && state.kind != StateKind.NOT_INSTALLED ? "更新 " : "安装 ") + e.name;
        String fingerprint = !e.sha256.isEmpty() ? e.sha256 : e.md5;
        showDialog(new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message.toString())
                .setPositiveButton("确认安装", (d, w) -> downloadAndInstall(e))
                .setNeutralButton("复制哈希", null)
                .setNegativeButton("取消", null),
                () -> copyText("哈希", fingerprint));
    }

    private void downloadAndInstall(Entry e) {
        if (listStale) {
            Notify.show("市场源已切换或拉取失败，旧列表不可安装，请刷新成功后再试");
            return;
        }
        if (!acquireBusy(e.storageId())) {
            Notify.show("已有模块正在处理，请稍候");
            return;
        }
        renderRows();
        if (alive()) Notify.progress(this);
        Task.execute(() -> {
            File file = null;
            boolean keepCache = false;
            try {
                file = downloadWithMirrors(e);
                if (e.isVpm()) {
                    keepCache = true; // 确认弹窗处理完再删
                    verifyVpmAndConfirm(e, file);
                } else if (e.isApk()) {
                    keepCache = true; // 系统安装器要用，过期清理兜底
                    installApk(e, file);
                } else if (e.isZip()) {
                    InstallOutcome outcome = installZip(e, file);
                    finishOk(e, outcome.message);
                } else {
                    installFile(e, file);
                    finishOk(e, "已下载（未启用，仅落盘）：" + e.name);
                }
            } catch (Throwable ex) {
                if (file != null && !e.isApk()) file.delete();
                final String message = ex.getMessage();
                final boolean downloadFailed = ex instanceof DownloadFailedException;
                postResult(() -> releaseBusy(e.storageId()), () -> {
                    Notify.dismiss();
                    renderRows();
                    refreshStates();
                    if (downloadFailed) {
                        // 全部源失败：列明各源原因并给重试，.part 残片续传不重下。
                        status.setText("下载失败，可重试：" + e.name);
                        showDialog(new AlertDialog.Builder(this)
                                .setTitle("下载失败 " + e.name)
                                .setMessage(message)
                                .setPositiveButton("重试", (d, w) -> downloadAndInstall(e))
                                .setNegativeButton("关闭", (d, w) -> status.setText(defaultStatus)));
                    } else {
                        Notify.show("安装失败：" + message);
                        status.setText(defaultStatus);
                    }
                });
            } finally {
                if (file != null && !keepCache) file.delete();
            }
        });
    }

    private static final class InstallOutcome {
        final boolean enabled;
        final String message;

        InstallOutcome(boolean enabled, String message) {
            this.enabled = enabled;
            this.message = message;
        }
    }

    private void finishOk(Entry e, String message) {
        postResult(() -> releaseBusy(e.storageId()), () -> {
            Notify.dismiss();
            Notify.show(message);
            status.setText(defaultStatus); // 进度状态行恢复
            renderRows();
            refreshStates();
        });
    }

    /** 全部下载源失败：与安装阶段失败分开，UI 给"重试"（续传已下部分）。 */
    private static final class DownloadFailedException extends IOException {
        DownloadFailedException(String message) {
            super(message);
        }
    }

    /** 专用下载 client：复用共享 client 的拦截器/连接池，只收紧超时。 */
    private static volatile OkHttpClient marketDownloadClient;

    private static OkHttpClient marketDownloadClient() {
        OkHttpClient client = marketDownloadClient;
        if (client == null) {
            synchronized (VpMarketActivity.class) {
                client = marketDownloadClient;
                if (client == null) {
                    client = OkHttp.client().newBuilder()
                            .connectTimeout(DOWNLOAD_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                            .readTimeout(DOWNLOAD_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                            .writeTimeout(DOWNLOAD_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                            .build();
                    marketDownloadClient = client;
                }
            }
        }
        return client;
    }

    /**
     * 单候选看门狗：响应头迟迟不来、无进展、或窗口平均速度过低时
     * cancel 当前 Call，让上层换下一个镜像/直连。已下字节留在 .part
     * 文件里，下一候选带 Range 续传，不从零开始。
     */
    private static final class DownloadWatchdog implements Runnable {
        private final Call call;
        private final long startedAt = System.currentTimeMillis();
        private volatile boolean stopped;
        private volatile boolean streaming;
        private volatile long done;
        private volatile long lastProgressAt = startedAt;
        private volatile String abortReason = "";
        private volatile long windowStartedAt = startedAt;
        private volatile long windowStartedBytes;
        private Thread thread;

        DownloadWatchdog(Call call, long initialDone) {
            this.call = call;
            this.done = initialDone;
            this.windowStartedBytes = initialDone;
        }

        void start() {
            thread = new Thread(this, "vp-market-download-watchdog");
            thread.setDaemon(true);
            thread.start();
        }

        void beginStreaming(long currentDone) {
            long now = System.currentTimeMillis();
            done = currentDone;
            lastProgressAt = now;
            windowStartedAt = now;
            windowStartedBytes = currentDone;
            streaming = true;
        }

        void progress(long currentDone) {
            done = currentDone;
            lastProgressAt = System.currentTimeMillis();
        }

        String abortReason() {
            return abortReason;
        }

        void stop() {
            stopped = true;
            if (thread != null) thread.interrupt();
        }

        @Override
        public void run() {
            while (!stopped) {
                try {
                    Thread.sleep(500L);
                } catch (InterruptedException e) {
                    return;
                }
                if (stopped) return;
                long now = System.currentTimeMillis();
                String reason = "";
                if (!streaming) {
                    if (now - startedAt > DOWNLOAD_HEADER_TIMEOUT_MS) {
                        reason = "连接/响应超时";
                    }
                } else if (now - lastProgressAt > DOWNLOAD_NO_PROGRESS_MS) {
                    reason = "下载无进展";
                } else if (now - windowStartedAt >= DOWNLOAD_LOW_SPEED_WINDOW_MS) {
                    long elapsed = now - windowStartedAt;
                    long moved = done - windowStartedBytes;
                    if (moved * 1000L < DOWNLOAD_MIN_BYTES_PER_SECOND * elapsed) {
                        reason = "下载过慢（低于 "
                                + formatSize(DOWNLOAD_MIN_BYTES_PER_SECOND) + "/s）";
                    } else {
                        windowStartedAt = now;
                        windowStartedBytes = done;
                    }
                }
                if (!reason.isEmpty()) {
                    abortReason = reason;
                    call.cancel();
                    return;
                }
            }
        }
    }

    /** 进度上报节流：百分比变化或每 128KB 报一次，状态行带源序号。 */
    private final class DownloadProgress {
        private final Entry entry;
        private final int sourceIndex;
        private final int sourceCount;
        private final String switchNote;
        private long lastReportedBytes = -1L;
        private int lastReportedPercent = -1;

        DownloadProgress(Entry entry, int sourceIndex, int sourceCount, String switchNote) {
            this.entry = entry;
            this.sourceIndex = sourceIndex;
            this.sourceCount = sourceCount;
            this.switchNote = switchNote == null ? "" : switchNote;
        }

        void report(long done, long total, boolean force) {
            int percent = total > 0
                    ? (int) Math.min(100L, done * 100L / total) : -1;
            if (!force && percent == lastReportedPercent
                    && done - lastReportedBytes < DOWNLOAD_PROGRESS_BYTES) {
                return;
            }
            lastReportedBytes = done;
            lastReportedPercent = percent;
            final String text = downloadProgressText(entry.name, done, total,
                    sourceIndex, sourceCount, switchNote);
            postUi(() -> status.setText(text));
        }
    }

    static String downloadProgressText(String name, long done, long total,
                                       int sourceIndex, int sourceCount,
                                       String switchNote) {
        StringBuilder sb = new StringBuilder();
        if (switchNote != null && !switchNote.isEmpty()) {
            sb.append(switchNote).append(" · ");
        }
        sb.append("正在下载 ").append(name).append(" … ");
        if (total > 0) {
            int percent = (int) Math.min(100L, done * 100L / total);
            sb.append(percent).append("% · ")
                    .append(formatSize(done)).append(" / ").append(formatSize(total));
        } else {
            sb.append(formatSize(done));
        }
        sb.append(" · 源 ").append(sourceIndex).append('/').append(sourceCount);
        return sb.toString();
    }

    /** 解析 Content-Range（bytes start-end/total 或星号/total），失败项为 -1。 */
    static long[] parseContentRange(String header) {
        long[] result = {-1L, -1L, -1L};
        if (header == null) return result;
        String value = header.trim().toLowerCase(Locale.ROOT);
        if (!value.startsWith("bytes ")) return result;
        value = value.substring("bytes ".length()).trim();
        int slash = value.indexOf('/');
        if (slash < 0) return result;
        String range = value.substring(0, slash).trim();
        String total = value.substring(slash + 1).trim();
        try {
            if (!"*".equals(total)) result[2] = Long.parseLong(total);
            if (!"*".equals(range)) {
                int dash = range.indexOf('-');
                if (dash <= 0) return new long[]{-1L, -1L, -1L};
                result[0] = Long.parseLong(range.substring(0, dash).trim());
                result[1] = Long.parseLong(range.substring(dash + 1).trim());
            }
        } catch (NumberFormatException e) {
            return new long[]{-1L, -1L, -1L};
        }
        return result;
    }

    /** 失败原因压成一行短文案：去 URL、截断，聚合报错与换源提示共用。 */
    static String shortDownloadReason(String message) {
        String text = message == null ? "" : message.trim();
        text = text.replaceAll("https?://\\S+", "[地址]");
        text = text.replaceAll("\\s+", " ");
        if (text.isEmpty()) text = "网络错误";
        if (text.length() > 80) text = text.substring(0, 80) + "…";
        return text;
    }

    /**
     * 断点续传暂存文件：文件名带期望哈希，清单换版本/换包时旧残片
     * 不会被拼进新包；全部失败时保留，点重试继续续传。
     */
    private File partFileFor(Entry e, File target) {
        String fingerprint = !e.sha256.isEmpty() ? e.sha256 : e.md5;
        return new File(target.getParentFile(),
                target.getName() + "." + fingerprint + ".part");
    }

    /**
     * 经 GithubProxy 镜像链下载：专用短超时 client + 看门狗中止慢源并
     * 自动换下一候选/直连；已下部分保留在 .part，跨候选带 Range 续传
     * （服务端忽略 Range 回 200 时从零重下该候选），下完仍按清单哈希
     * 全量校验，坏镜像/拼接错误删残片轮换下一候选。清单 size 过期但
     * 哈希对得上时以哈希为准，不拒绝。全部失败抛 DownloadFailedException，
     * 文案列各源原因并提示可重试续传。
     */
    private File downloadWithMirrors(Entry e) throws Exception {
        requireHashes(e);
        File dir = new File(getCacheDir(), "market");
        if (!dir.exists()) dir.mkdirs();
        File target = cacheFileFor(e);
        File part = partFileFor(e, target);
        if (part.isFile() && part.length() > MAX_PACKAGE_BYTES) part.delete();
        List<String> candidates = candidatesWithDirect(e.url);
        if (candidates.isEmpty()) {
            throw new DownloadFailedException("无可用下载源，可稍后重试");
        }
        List<String> failures = new ArrayList<>();
        String switchNote = "";
        for (int index = 0; index < candidates.size(); index++) {
            String candidate = candidates.get(index);
            boolean restarted = false;
            while (true) {
                long existing = part.isFile() ? part.length() : 0L;
                if (existing > MAX_PACKAGE_BYTES) {
                    part.delete();
                    existing = 0L;
                }
                DownloadProgress progress = new DownloadProgress(
                        e, index + 1, candidates.size(), switchNote);
                // 清单 size 可能过期：残片已超过它时不拿它当总大小显示。
                progress.report(existing, e.size > existing ? e.size : -1L, true);
                Request.Builder request = new Request.Builder()
                        .url(candidate)
                        .header("Accept-Encoding", "identity");
                if (existing > 0) {
                    request.header("Range", "bytes=" + existing + "-");
                }
                Call call = marketDownloadClient().newCall(request.build());
                DownloadWatchdog watchdog = new DownloadWatchdog(call, existing);
                boolean restartSameCandidate = false;
                try {
                    watchdog.start();
                    try (Response response = call.execute()) {
                        int code = response.code();
                        if (code == 416 && existing > 0) {
                            long[] range = parseContentRange(
                                    response.header("Content-Range"));
                            if (range[2] == existing) {
                                // 残片已是完整包：直接走哈希校验。
                                return finishDownload(e, part, target, progress, existing);
                            }
                            if (!restarted) {
                                // 残片与源站总大小对不上：清掉在本候选重下一次。
                                part.delete();
                                restarted = true;
                                restartSameCandidate = true;
                            } else {
                                throw new IOException("HTTP 416");
                            }
                        } else if (!response.isSuccessful() || response.body() == null) {
                            throw new IOException("HTTP " + code);
                        } else {
                            boolean append;
                            long declaredTotal;
                            long contentLength = response.body().contentLength();
                            if (code == 206) {
                                long[] range = parseContentRange(
                                        response.header("Content-Range"));
                                if (range[0] != existing) {
                                    if (existing > 0 && !restarted) {
                                        part.delete();
                                        restarted = true;
                                        restartSameCandidate = true;
                                        append = false;
                                        declaredTotal = -1L;
                                    } else {
                                        throw new IOException("镜像续传范围不一致");
                                    }
                                } else {
                                    append = existing > 0;
                                    declaredTotal = range[2] > 0 ? range[2]
                                            : contentLength > 0
                                                    ? existing + contentLength : -1L;
                                }
                            } else {
                                // 200：服务端忽略 Range，从零重下（进度随之回落可见）。
                                append = false;
                                declaredTotal = contentLength > 0 ? contentLength : -1L;
                            }
                            if (!restartSameCandidate) {
                                if (declaredTotal > MAX_PACKAGE_BYTES) {
                                    throw new IOException("包超过 512 MiB 上限");
                                }
                                long done = append ? existing : 0L;
                                long displayTotal = declaredTotal > 0 ? declaredTotal
                                        : e.size > done ? e.size : -1L;
                                watchdog.beginStreaming(done);
                                progress.report(done, displayTotal, true);
                                try (InputStream in = response.body().byteStream();
                                     FileOutputStream out =
                                             new FileOutputStream(part, append)) {
                                    byte[] buffer = new byte[64 * 1024];
                                    int read;
                                    while ((read = in.read(buffer)) != -1) {
                                        done += read;
                                        if (done > MAX_PACKAGE_BYTES) {
                                            throw new IOException("包超过 512 MiB 上限");
                                        }
                                        out.write(buffer, 0, read);
                                        watchdog.progress(done);
                                        progress.report(done, displayTotal, false);
                                    }
                                    out.flush();
                                }
                                if (!watchdog.abortReason().isEmpty()) {
                                    throw new IOException(watchdog.abortReason());
                                }
                                if (declaredTotal > 0 && done < declaredTotal) {
                                    throw new IOException("下载不完整（"
                                            + formatSize(done) + " / "
                                            + formatSize(declaredTotal) + "）");
                                }
                                if (declaredTotal > 0 && done > declaredTotal) {
                                    part.delete();
                                    throw new IOException("镜像返回数据超过声明大小");
                                }
                                return finishDownload(e, part, target, progress, done);
                            }
                        }
                    }
                } catch (Exception ex) {
                    String reason = !watchdog.abortReason().isEmpty()
                            ? watchdog.abortReason() : ex.getMessage();
                    String shortReason = shortDownloadReason(reason);
                    failures.add("源" + (index + 1) + " " + shortReason);
                    GithubProxy.markCandidateFailed(candidate,
                            GithubProxy.httpCodeFromMessage(reason));
                    switchNote = "源" + (index + 1) + "失败（" + shortReason + "），已切换";
                    break;
                } finally {
                    watchdog.stop();
                }
                if (restartSameCandidate) continue;
                break;
            }
        }
        long kept = part.isFile() ? part.length() : 0L;
        StringBuilder message = new StringBuilder("所有下载源均失败（已试 ")
                .append(candidates.size()).append(" 个源）：")
                .append(String.join("；", failures)).append("。");
        if (kept > 0) {
            message.append("已下载 ").append(formatSize(kept))
                    .append(" 已保留，点“重试”可断点续传。");
        } else {
            message.append("点“重试”可重新下载。");
        }
        throw new DownloadFailedException(message.toString());
    }

    /** 下完收尾：全量哈希校验（不变）后 .part 改名为正式缓存文件。 */
    private File finishDownload(Entry e, File part, File target,
                                DownloadProgress progress, long done) throws Exception {
        try {
            verifyHashes(e, part);
        } catch (Exception ex) {
            // 坏镜像/跨源拼接错误：残片不可信，删掉让下一候选从零下。
            part.delete();
            throw ex;
        }
        if (target.exists()) target.delete();
        if (!part.renameTo(target)) {
            copyFile(part, target);
            part.delete();
        }
        progress.report(done, done, true);
        return target;
    }

    private File cacheFileFor(Entry e) {
        File dir = new File(getCacheDir(), "market");
        String fileName = urlFileName(e);
        return new File(dir, e.storageId() + "-" + fileName);
    }

    /** URL 路径末段文件名（去 query/fragment 并消毒）。 */
    private static String urlFileName(Entry e) {
        String path = e.urlPath();
        String name = path.substring(path.lastIndexOf('/') + 1);
        name = name.replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.isEmpty() || name.equals(".") || name.equals("..")
                || name.equals(".market.json")) {
            name = e.id + ".bin";
        }
        return name;
    }

    /** 缺 md5 且缺 sha256、或任一哈希格式坏：一律拒绝。 */
    static void requireHashes(Entry e) throws IOException {
        if (!e.hasValidHash() || e.hasMalformedHash()) {
            throw new IOException("市场清单缺少有效哈希（MD5/SHA-256），拒绝安装");
        }
    }

    /** 清单里有哪个验哪个：sha256 与 md5 都在则都验。 */
    private void verifyHashes(Entry e, File file) throws Exception {
        requireHashes(e);
        if (!e.sha256.isEmpty()) {
            String actual = digestHex(file, "SHA-256");
            if (!actual.equalsIgnoreCase(e.sha256)) {
                throw new IOException("SHA-256 校验失败，包可能被篡改或下载损坏");
            }
        }
        if (!e.md5.isEmpty()) {
            String actual = digestHex(file, "MD5");
            if (!actual.equalsIgnoreCase(e.md5)) {
                throw new IOException("MD5 校验失败，包可能被篡改或下载损坏");
            }
        }
    }

    static String digestHex(File file, String algorithm) throws Exception {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : digest.digest()) sb.append(String.format(Locale.ROOT, "%02x", b));
        return sb.toString();
    }

    /**
     * .vpm：验签后与清单对账（manifest id 必须等于清单 id，版本
     * 不一致拒绝；低于已装版本明确提示降级），展示完整发布者指纹，
     * 用户再次确认才经 VpStore 安装/更新。
     */
    private void verifyVpmAndConfirm(Entry e, File file) throws Exception {
        VpPackage.Verified verified = VpPackage.verify(file);
        VpManifest m = verified.manifest;
        if (!e.id.equals(m.id)) {
            file.delete();
            throw new IOException("包内模块 id（" + m.id + "）与市场清单 id（"
                    + e.id + "）不一致，拒绝安装");
        }
        if (!e.version.isEmpty() && compareVersion(m.version, e.version) != 0) {
            file.delete();
            throw new IOException("包内版本（" + m.version + "）与市场清单版本（"
                    + e.version + "）不一致，拒绝安装");
        }
        VpStore.Record existing = VpRuntime.get().store().record(m.id);
        int previousVersion = existing == null ? 0 : existing.versionCode;
        boolean downgrade = existing != null && m.versionCode < existing.versionCode;
        App.post(() -> {
            if (!alive()) {
                releaseBusy(e.storageId());
                file.delete();
                return;
            }
            try {
            Notify.dismiss();
            status.setText(defaultStatus);
            StringBuilder message = new StringBuilder();
            message.append("模块：").append(m.name).append(" v").append(m.version)
                    .append("（").append(m.versionCode).append("）\n");
            message.append(sourceTrustLine(e.sourceUrl));
            if (!m.developer.isEmpty()) message.append("开发者：").append(m.developer).append("\n");
            message.append("发布者指纹：\n").append(verified.fingerprint).append("\n\n");
            if (existing == null) {
                message.append("首次安装该模块。模块代码将在应用进程内运行，请确认发布者可信。");
            } else if (downgrade) {
                message.append("注意：这是降级安装（已装 versionCode ")
                        .append(existing.versionCode).append("），模块数据可能不兼容。");
            } else {
                message.append("将更新已安装模块（同发布者校验通过）。");
            }
            AlertDialog shown = showDialog(new AlertDialog.Builder(this)
                    .setTitle((existing == null ? "安装 " : downgrade ? "降级 " : "更新 ") + m.name)
                    .setMessage(message.toString())
                    .setPositiveButton(downgrade ? "降级安装" : "安装",
                            (d, w) -> installVpm(e, verified, previousVersion, file))
                    .setNeutralButton("复制指纹", null)
                    .setNegativeButton("取消", (d, w) -> cancelVpm(e, file))
                    .setOnCancelListener(d -> cancelVpm(e, file)),
                    () -> copyText("发布者指纹", verified.fingerprint));
            // 双弹窗被拒时 showDialog 已提示，这里必须释放 busy 防卡死。
            // 以返回值判被拒：被拒时 dialogShowing 仍是另一个弹窗的 true。
            if (shown == null) cancelVpm(e, file);
            } catch (WindowManager.BadTokenException ex) {
                // 验签回来 Activity 已 destroyed：不弹窗，释放 busy 并删缓存包。
                cancelVpm(e, file);
            }
        });
    }

    private void cancelVpm(Entry e, File file) {
        releaseBusy(e.storageId());
        if (file != null) file.delete();
        if (alive()) renderRows();
    }

    private void installVpm(Entry e, VpPackage.Verified verified, int previousVersion, File file) {
        if (alive()) Notify.progress(this);
        Task.execute(() -> {
            try {
                boolean update = VpRuntime.get().store().install(verified);
                VpRuntime.get().afterInstall(verified.manifest.id, update, previousVersion);
                finishOk(e, "已安装 " + verified.manifest.name);
            } catch (Throwable ex) {
                if (file != null && !e.isApk()) file.delete();
                final String message = ex.getMessage();
                postResult(() -> releaseBusy(e.storageId()), () -> {
                    Notify.dismiss();
                    Notify.show("安装失败：" + message);
                    status.setText(defaultStatus);
                    renderRows();
                    refreshStates();
                });
            } finally {
                if (file != null) file.delete();
            }
        });
    }

    /**
     * zip 包：安全解压到暂存目录。import 包含 bin/ 二进制时登记实验室
     * （包目录 + 分组入口 + 共享 bin 链接）；其余只落市场目录未启用。
     * 替换旧目录走备份回滚，失败不丢旧版。
     */
    private InstallOutcome installZip(Entry e, File file) throws Exception {
        File root = marketRoot();
        File staging = createStaging(root, e);
        try {
            unzipTo(e, file, staging);
            normalizeStaging(staging);
            LabRegistration registration = planLabRegistration(e, staging);
            if (registration != null) {
                // 换入实验室 + 写市场记录与迁入/卸载互斥，不被并发 refresh 插队。
                synchronized (MARKET_FS_LOCK) {
                    installToLab(e, staging, registration);
                    // 市场侧记录（状态核对与卸载入口），包目录里另有标记。
                    File recordDir = entryDir(e);
                    if (!recordDir.exists()) recordDir.mkdirs();
                    writeMarketRecord(recordDir, e, true, registration.labName,
                            registration.binaryPath, "");
                }
                return new InstallOutcome(true,
                        "已安装并登记实验室分组：" + e.name
                                + (registration.serviceCommand.isEmpty() ? ""
                                        : "，点「启动服务」运行"
                                                + (registration.servicePort > 0
                                                        ? "（http://127.0.0.1:"
                                                                + registration.servicePort + "）"
                                                        : "")));
            }
            synchronized (MARKET_FS_LOCK) {
                writeMarketRecord(staging, e, false, "", "", "");
                swapIntoPlace(root, staging, entryDir(e));
            }
            return new InstallOutcome(false, "已下载未启用（仅落盘）：" + e.name);
        } finally {
            synchronized (MARKET_FS_LOCK) {
                deleteTreeUnder(root, staging);
            }
        }
    }

    /**
     * 暂存目录创建持文件系统锁：残留清理在同一把锁内复查 busy，
     * 不会删掉刚建好正在解压的 staging（清理先跑则创建等它跑完，
     * 安装先占 busy 则清理直接跳过）。
     */
    private File createStaging(File root, Entry e) throws IOException {
        synchronized (MARKET_FS_LOCK) {
            if (!root.exists()) root.mkdirs();
            File staging = new File(root, MarketSwapRecovery.STAGING_PREFIX + e.storageId());
            deleteTreeUnder(root, staging);
            if (!staging.mkdirs()) throw new IOException("无法创建安装目录");
            return staging;
        }
    }

    private void unzipTo(Entry e, File file, File staging) throws Exception {
        long total = 0;
        int count = 0;
        String stagingPath = staging.getCanonicalPath();
        try (InputStream in = new FileInputStream(file);
             ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry entry;
            byte[] buffer = new byte[64 * 1024];
            while ((entry = zip.getNextEntry()) != null) {
                if (++count > MAX_ENTRIES) throw new IOException("包内文件过多");
                String name = entry.getName();
                if (name == null || name.isEmpty()) continue;
                File target = new File(staging, name);
                if (!target.getCanonicalPath().startsWith(stagingPath + File.separator)) {
                    throw new IOException("包内路径越界：" + name);
                }
                if (entry.isDirectory()) {
                    target.mkdirs();
                    continue;
                }
                if (target.getParentFile() != null) target.getParentFile().mkdirs();
                boolean shebang = false;
                boolean firstChunk = true;
                try (FileOutputStream out = new FileOutputStream(target)) {
                    int read;
                    while ((read = zip.read(buffer)) != -1) {
                        if (firstChunk && read >= 2) {
                            shebang = buffer[0] == '#' && buffer[1] == '!';
                        }
                        firstChunk = false;
                        total += read;
                        if (total > MAX_UNPACKED_BYTES) throw new IOException("解压后超过 1 GiB 上限");
                        out.write(buffer, 0, read);
                    }
                }
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.startsWith("bin/") || lower.contains("/bin/")
                        || lower.endsWith(".so") || lower.endsWith(".sh") || shebang) {
                    target.setExecutable(true, false);
                }
            }
        }
    }

    /** 单层顶目录包（<包名>/plugin.json…）把内容提升一层。 */
    private void normalizeStaging(File staging) throws IOException {
        if (new File(staging, "plugin.json").isFile()
                || new File(staging, "server.json").isFile()) return;
        File[] children = staging.listFiles();
        if (children == null || children.length != 1 || !children[0].isDirectory()) return;
        File only = children[0];
        if (!new File(only, "plugin.json").isFile()
                && !new File(only, "server.json").isFile()
                && !new File(only, "bin").isDirectory()) return;
        File[] inner = only.listFiles();
        if (inner == null) return;
        for (File child : inner) {
            File dest = new File(staging, child.getName());
            if (dest.exists() || !child.renameTo(dest)) {
                throw new IOException("包结构整理失败：" + child.getName());
            }
        }
        only.delete();
    }

    private static final class LabRegistration {
        String labName = "";
        String binaryPath = "";
        String title = "";
        String info = "";
        String serviceCommand = "";
        int servicePort = 0;
    }

    /**
     * 判断能否接实验室运行时：仅 type=import（或未标类型）且含 bin/
     * 二进制的包。server/source/live 本机无对应运行时，不登记假入口。
     */
    private LabRegistration planLabRegistration(Entry e, File staging) {
        // Service packages declare how to run: plugin.json
        // (runtime=binary + binaries.android + params/env/port) or
        // server.json (runtime=node/python + workDir/entry/port).
        // Plain import packages with bin/ register as before.
        // source/live packages without either declaration have no
        // runtime here and stay downloaded-not-enabled.
        LabRegistration registration = new LabRegistration();
        String pluginName = "";
        File pluginJson = new File(staging, "plugin.json");
        File serverJson = new File(staging, "server.json");
        try {
            if (pluginJson.isFile()) {
                JSONObject plugin = new JSONObject(
                        new String(readAll(pluginJson), StandardCharsets.UTF_8));
                pluginName = plugin.optString("name", "").trim();
                registration.title = plugin.optString("title", "").trim();
                registration.info = plugin.optString("desc", "").trim();
                String binary = "";
                JSONObject binaries = plugin.optJSONObject("binaries");
                if (binaries != null) binary = binaries.optString("android", "").trim();
                File binFile = resolvePackageFile(staging, binary);
                if (binFile == null) binFile = firstBinFile(staging);
                if (binFile != null) {
                    registration.binaryPath = relativePath(staging, binFile);
                    if ("binary".equals(plugin.optString("runtime", ""))
                            || !plugin.optString("params", "").isEmpty()) {
                        StringBuilder cmd = new StringBuilder();
                        JSONObject env = plugin.optJSONObject("env");
                        if (env != null) {
                            java.util.Iterator<String> keys = env.keys();
                            while (keys.hasNext()) {
                                String key = keys.next();
                                // HOME points at the other host's data
                                // dir; the package dir is cwd instead.
                                if ("HOME".equals(key)
                                        || !key.matches("[A-Za-z_][A-Za-z0-9_]*")) continue;
                                cmd.append(key).append("=")
                                        .append(shellQuote(env.optString(key, "")))
                                        .append(' ');
                            }
                        }
                        cmd.append("exec ./").append(registration.binaryPath);
                        String params = plugin.optString("params", "").trim();
                        if (!params.isEmpty()) cmd.append(' ').append(params);
                        registration.serviceCommand = cmd.toString();
                        JSONObject health = plugin.optJSONObject("healthCheck");
                        if (health != null) registration.servicePort = health.optInt("port", 0);
                    }
                }
            } else if (serverJson.isFile()) {
                JSONObject server = new JSONObject(
                        new String(readAll(serverJson), StandardCharsets.UTF_8));
                String runtime = server.optString("runtime", "").trim();
                String workDir = server.optString("workDir", "").trim();
                String entry = server.optString("entry", "").trim();
                registration.info = server.optString("desc", "").trim();
                registration.title = server.optString("serviceName", "").trim();
                if (("node".equals(runtime) || "python".equals(runtime))
                        && isSafeRelative(entry) && isSafeRelative(workDir)) {
                    File entryFile = new File(new File(staging, workDir), entry);
                    if (entryFile.isFile()) {
                        registration.binaryPath = (workDir.isEmpty()
                                ? entry : workDir + "/" + entry);
                        StringBuilder cmd = new StringBuilder();
                        if (!workDir.isEmpty()) {
                            cmd.append("cd ").append(shellQuote(workDir))
                                    .append(" && ");
                        }
                        cmd.append("exec ")
                                .append("node".equals(runtime) ? "node" : "python3")
                                .append(' ').append(shellQuote(entry));
                        registration.serviceCommand = cmd.toString();
                        registration.servicePort = server.optInt("port", 0);
                    }
                }
            }
        } catch (Exception ignored) {
            // Declaration unreadable: fall through to bin/ detection.
        }
        if (registration.binaryPath.isEmpty()) {
            if (!"import".equals(e.type) && !e.type.isEmpty()) return null;
            File binFile = firstBinFile(staging);
            if (binFile == null) return null;
            registration.binaryPath = relativePath(staging, binFile);
        }
        String labName = isValidId(pluginName) ? pluginName : baseLabName(e.id);
        if (!isValidId(labName) || RESERVED_LAB_NAMES.contains(labName)) return null;
        registration.labName = labName;
        return registration;
    }

    private static boolean isSafeRelative(String path) {
        return path != null && !path.startsWith("/") && !path.contains("..");
    }

    private static String shellQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private File resolvePackageFile(File staging, String binary) {
        if (binary == null || binary.isEmpty()) return null;
        String base = new File(binary).getName();
        File inBin = new File(new File(staging, "bin"), base);
        if (inBin.isFile()) return inBin;
        File atRoot = new File(staging, base);
        return atRoot.isFile() ? atRoot : null;
    }

    private File firstBinFile(File staging) {
        File binDir = new File(staging, "bin");
        File[] bins = binDir.isDirectory() ? binDir.listFiles(File::isFile) : null;
        if (bins == null || bins.length == 0) return null;
        Arrays.sort(bins, (a, b) -> a.getName().compareTo(b.getName()));
        return bins[0];
    }

    private static String relativePath(File root, File file) {
        String rootPath = root.getAbsolutePath();
        String path = file.getAbsolutePath();
        return path.startsWith(rootPath + File.separator)
                ? path.substring(rootPath.length() + 1).replace(File.separatorChar, '/')
                : file.getName();
    }

    /** nodejs-arm32 与 nodejs 落同一实验室包目录，与清单说明一致。 */
    private static String baseLabName(String id) {
        String name = id;
        for (String suffix : new String[]{"-arm32", "_arm32", "-arm64", "_arm64"}) {
            if (name.toLowerCase(Locale.ROOT).endsWith(suffix)) {
                name = name.substring(0, name.length() - suffix.length());
                break;
            }
        }
        return name;
    }

    /**
     * 同名隔离目录名：包内名（plugin.json name）或去 ABI 后缀的 id
     * 相同的不同市场条目，各自落 {@code <包名>--<条目id>-<id哈希>}，
     * 互不覆盖。确定性命名：同一条目更新时仍落同一隔离目录；
     * 哈希后缀防截断后撞名。结果过 isValidId（<=64、合法字符）。
     */
    static String isolatedLabName(String desired, String entryId) {
        String base = desired == null ? "" : desired;
        String id = entryId == null ? "" : entryId;
        String snippet = id.replaceAll("[^A-Za-z0-9_-]", "-");
        String hash;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(id.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 4; i++) hex.append(String.format(Locale.ROOT, "%02x", digest[i]));
            hash = hex.toString();
        } catch (Exception ignored) {
            hash = String.format(Locale.ROOT, "%08x", id.hashCode());
        }
        String suffix = "--" + snippet + "-" + hash;
        if (base.length() + suffix.length() > 64) {
            int keep = Math.max(1, 64 - suffix.length());
            base = base.substring(0, Math.min(base.length(), keep));
        }
        String name = base + suffix;
        if (name.length() > 64) name = name.substring(0, 64);
        // 截断可能切出连续点/尾点，收尾保证过白名单。
        while (name.contains("..")) name = name.replace("..", ".");
        while (name.endsWith(".")) name = name.substring(0, name.length() - 1);
        return name;
    }

    /**
     * 决定本条目的实验室目录名（调用方须持 MARKET_FS_LOCK）：
     * 已装记录指向的目录标记属于本条目时沿用（更新不搬家，对方
     * 卸载后也不漂移）；期望名被另一市场条目占用时用隔离名；
     * 期望名是本条目的或空闲/非市场占用时用期望名（非市场占用
     * 由 installToLab 明确报错、adoptDownloaded 静默跳过，不静默
     * 复制一份运行时）。
     */
    private String resolveLabName(Entry e, String desired, File labRoot) {
        JSONObject record = readRecord(entryDir(e));
        if (record != null) {
            String previous = record.optString("labName", "");
            if (isValidId(previous) && !RESERVED_LAB_NAMES.contains(previous)) {
                JSONObject marker = readRecord(checkedChild(labRoot, previous));
                if (markerBelongsTo(e, marker)) {
                    return previous;
                }
            }
        }
        JSONObject marker = readRecord(checkedChild(labRoot, desired));
        if (marker != null && !markerBelongsTo(e, marker)) {
            // 同名包属另一条目——含跨源同 id：走隔离目录，互不覆盖。
            String owner = marker.optString("id", "");
            if (!owner.isEmpty() && isValidId(owner)) {
                return isolatedLabName(desired, e.storageId());
            }
        }
        return desired;
    }

    /**
     * 把暂存内容换入实验室包目录并登记分组入口。已有非市场所有的
     * 实验室包（模板下载等）不覆盖，明确报错让用户先在实验室处理；
     * 同名但属于另一市场条目的包走隔离目录，互不覆盖/删除。
     */
    private void installToLab(Entry e, File staging, LabRegistration registration)
            throws Exception {
        File labRoot = LabEnv.baseRoot(this);
        // 先定目录名再停服务：同名异条目时停的是隔离目录的服务，
        // 不能把对方正在跑的服务停掉。
        registration.labName = resolveLabName(e, registration.labName, labRoot);
        // 该包全部命令都停再换目录，不只 market_service。
        for (String key : LabRunner.runningKeys()) {
            if (key.startsWith(registration.labName + "/")) LabRunner.stop(key);
        }
        LabRunner.stop(registration.labName + "/market_service");
        File packageDir = checkedChild(labRoot, registration.labName);
        if (packageDir.isDirectory()) {
            File[] existing = packageDir.listFiles();
            boolean hasContent = existing != null && existing.length > 0;
            JSONObject marker = readRecord(packageDir);
            // 只覆盖本条目自己的旧版：无标记（非市场包）或标记属于
            // 另一条目（隔离名撞名/篡改）一律拒绝，绝不删对方的包。
            if (hasContent && !markerBelongsTo(e, marker)) {
                throw new IOException("实验室已有同名包「" + registration.labName
                        + "」（非本条目所有），不覆盖；请先在实验室卸载或改名后再装");
            }
        }
        writeMarketRecord(staging, e, true, registration.labName,
                registration.binaryPath, "");
        swapIntoPlace(labRoot, staging, packageDir);
        linkSharedBin(packageDir);
        registerLabEntry(e, registration);
        LabConfig.get().saveInstalledVersion(registration.labName, e.version);
    }

    /** 登记实验室分组入口（导入包清单），详情页可达、可开终端/加命令。 */
    private void registerLabEntry(Entry e, LabRegistration registration) throws Exception {
        JSONObject item = new JSONObject();
        item.put("name", registration.labName);
        item.put("group", "env".equals(e.category) ? "runtime" : "tools");
        item.put("version", e.version);
        item.put("icon", e.icon.startsWith("http") || e.icon.isEmpty()
                ? e.icon : iconBaseFor(e.sourceUrl) + e.icon);
        String info = !registration.info.isEmpty() ? registration.info : e.desc;
        item.put("info", (info.isEmpty() ? e.name : info)
                + "\n\n由模块市场安装，已登记实验室分组。"
                + (registration.serviceCommand.isEmpty()
                        ? "二进制在包目录 bin/ 下，可在详情页开终端或添加自定义命令运行。"
                        : "市场页或本页命令可启动/停止服务"
                                + (registration.servicePort > 0
                                        ? "（http://127.0.0.1:"
                                                + registration.servicePort + "）"
                                        : "")
                                + "。"));
        item.put("available", true);
        item.put("show", true);
        item.put("auto_install", false);
        item.put("binary_path", registration.binaryPath);
        JSONObject varPath = new JSONObject();
        varPath.put("LD_LIBRARY_PATH", "bin");
        item.put("var_path", varPath);
        JSONArray commands = new JSONArray();
        if (!registration.serviceCommand.isEmpty()) {
            JSONObject service = new JSONObject();
            service.put("id", "market_service");
            service.put("name", "启动服务");
            service.put("description", registration.servicePort > 0
                    ? "后台运行，http://127.0.0.1:" + registration.servicePort
                    : "后台运行服务");
            service.put("command", registration.serviceCommand);
            service.put("auto_execute", false);
            service.put("background", true);
            service.put("show_output", false);
            commands.put(service);
        }
        JSONObject listFiles = new JSONObject();
        listFiles.put("id", "market_files");
        listFiles.put("name", "查看包文件");
        listFiles.put("description", "列出包目录与 bin/ 内容");
        listFiles.put("command", "ls -la; echo ---; ls -la bin");
        listFiles.put("auto_execute", false);
        listFiles.put("show_output", true);
        commands.put(listFiles);
        item.put("commands", commands);
        LabConfig.get().saveImported(item.toString());
    }

    /** bin/ 文件链接进实验室共享 bin（不覆盖他人文件/链接）。 */
    private void linkSharedBin(File packageDir) {
        File binDir = new File(packageDir, "bin");
        File[] bins = binDir.isDirectory() ? binDir.listFiles(File::isFile) : null;
        if (bins == null) return;
        File shared = LabEnv.sharedBin(this);
        for (File bin : bins) {
            bin.setExecutable(true, false);
            File link = new File(shared, bin.getName());
            try {
                if (link.exists() || isSymlink(link)) {
                    String target = null;
                    try {
                        target = Os.readlink(link.getAbsolutePath());
                    } catch (Exception ignored) {
                    }
                    boolean ours = target != null
                            && target.startsWith(packageDir.getAbsolutePath() + File.separator);
                    if (!ours) continue;
                    link.delete();
                }
                Os.symlink(bin.getAbsolutePath(), link.getAbsolutePath());
            } catch (Exception ignored) {
                // 链接失败不影响包目录本身可用。
            }
        }
    }

    private void unlinkSharedBin(File packageDir) {
        File[] links = LabEnv.sharedBin(this).listFiles();
        if (links == null) return;
        String prefix = packageDir.getAbsolutePath() + File.separator;
        for (File link : links) {
            try {
                String target = Os.readlink(link.getAbsolutePath());
                if (target != null && target.startsWith(prefix)) link.delete();
            } catch (Exception ignored) {
            }
        }
    }

    /** 暂存换入目标：旧目录先改名备份，换入失败回滚，成功删备份并核对。 */
    private void swapIntoPlace(File root, File staging, File dest) throws IOException {
        if (!isUnder(root, dest) || !isUnder(root, staging)) {
            throw new IOException("安装路径越界，已拒绝");
        }
        File backup = new File(root, MarketSwapRecovery.backupName(dest.getName()));
        if (backup.exists() && !dest.exists()) {
            // 上次更新中断留下的备份是旧版唯一副本：先恢复回目标，
            // 再走正常备份换入，绝不直接删掉。
            if (!backup.renameTo(dest)) {
                throw new IOException("旧版备份恢复失败，未改动旧版");
            }
        } else if (backup.exists() && !deleteTreeUnder(root, backup)) {
            throw new IOException("旧版备份清理失败，未改动旧版");
        }
        boolean backedUp = false;
        if (dest.exists()) {
            if (!dest.renameTo(backup)) throw new IOException("旧目录备份失败，未改动旧版");
            backedUp = true;
        }
        if (!staging.renameTo(dest)) {
            if (backedUp) backup.renameTo(dest);
            throw new IOException("安装目录替换失败，旧版已保留");
        }
        if (backedUp && !deleteTreeUnder(root, backup)) {
            // 新版已就位，备份残留只提示不清零成功状态。
            postUi(() -> Notify.show("旧版备份清理失败，可稍后重试卸载重装"));
        }
    }

    /** 非 zip/vpm/apk 单文件包（live json 等）：暂存后换入，只落盘未启用。 */
    private void installFile(Entry e, File file) throws Exception {
        File root = marketRoot();
        File staging = createStaging(root, e);
        try {
            copyFile(file, new File(staging, urlFileName(e)));
            synchronized (MARKET_FS_LOCK) {
                writeMarketRecord(staging, e, false, "", "", "");
                swapIntoPlace(root, staging, entryDir(e));
            }
        } finally {
            synchronized (MARKET_FS_LOCK) {
                deleteTreeUnder(root, staging);
            }
        }
    }

    /**
     * APK：先从包内解析真实包名写记录，再交系统安装器。已装状态只认
     * PackageManager，取消安装回来显示"已下载未安装"，不冒充已装。
     */
    private void installApk(Entry e, File file) throws Exception {
        PackageInfo archive = getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(), 0);
        if (archive == null || !isValidPackageName(archive.packageName)) {
            throw new IOException("APK 解析失败，包可能损坏或不是有效的 Android 安装包");
        }
        if (!e.pkg.isEmpty() && !e.pkg.equals(archive.packageName)) {
            throw new IOException("APK 包名（" + archive.packageName
                    + "）与市场清单（" + e.pkg + "）不一致，拒绝安装");
        }
        File dest = entryDir(e);
        if (!dest.exists()) dest.mkdirs();
        writeMarketRecord(dest, e, false, "", "", archive.packageName);
        postResult(() -> releaseBusy(e.storageId()), () -> {
            Notify.dismiss();
            status.setText(defaultStatus);
            try {
                Uri uri = FileProvider.getUriForFile(this,
                        getPackageName() + ".provider", file);
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(uri, "application/vnd.android.package-archive");
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                Notify.show("已下载并校验 " + e.name + "，请在系统安装器完成安装");
            } catch (Throwable ex) {
                Notify.show("无法打开系统安装器：" + ex.getMessage());
            }
            renderRows();
            refreshStates();
        });
    }

    private void writeMarketRecord(File dir, Entry e, boolean enabled, String labName,
                                   String binaryPath, String pkg) throws Exception {
        writeMarketRecord(dir, e, enabled, labName, binaryPath, pkg, e.version);
    }

    /** version 显式传入：迁入旧包时记录的是落盘版本，不是市场最新版。 */
    private void writeMarketRecord(File dir, Entry e, boolean enabled, String labName,
                                   String binaryPath, String pkg, String version)
            throws Exception {
        JSONObject record = new JSONObject();
        record.put("id", e.id);
        record.put("source", canonicalSource(e.sourceUrl));
        record.put("storageId", e.storageId());
        record.put("name", e.name);
        record.put("version", version);
        record.put("type", e.type);
        record.put("category", e.category);
        record.put("sha256", e.sha256);
        record.put("md5", e.md5);
        record.put("url", e.url);
        record.put("enabled", enabled);
        record.put("labName", labName);
        record.put("binaryPath", binaryPath);
        record.put("pkg", pkg);
        record.put("installedAt", System.currentTimeMillis());
        writeJsonAtomic(new File(dir, ".market.json"), record);
    }

    private void confirmUninstall(Entry e, InstallState state) {
        if (!busyId().isEmpty()) return;
        String message;
        if (e.isVpm()) {
            message = "将移除模块包与入口，模块数据保留。";
        } else if (e.isApk() && state.kind == StateKind.INSTALLED) {
            message = "将打开系统卸载界面。取消卸载则保持已安装；"
                    + "卸载完成后本行变为已下载未安装，可再删除记录。";
        } else if (e.isApk() && state.pkg.isEmpty()) {
            message = "无法确定该 APK 的包名（旧记录），只能删除市场记录；"
                    + "应用本体如已安装，请去系统设置里卸载。";
        } else if (e.isApk()) {
            message = "系统里未安装该应用，将只删除市场下载记录与缓存包。";
        } else if (state.kind == StateKind.DOWNLOADED_NOT_ENABLED) {
            message = "该包只是落盘未启用，将删除实验室市场目录中的下载文件。";
        } else {
            message = "将删除实验室包目录、分组入口与共享 bin 链接。";
        }
        showDialog(new AlertDialog.Builder(this)
                .setTitle(uninstallLabel(e, state) + " " + e.name)
                .setMessage(message)
                .setPositiveButton(uninstallLabel(e, state), (d, w) -> uninstall(e, state))
                .setNegativeButton("取消", null));
    }

    private void uninstall(Entry e, InstallState state) {
        if (e.isApk() && state.kind == StateKind.INSTALLED && !state.pkg.isEmpty()) {
            try {
                startActivity(new Intent(Intent.ACTION_DELETE,
                        Uri.parse("package:" + state.pkg)));
                Notify.show("请在系统界面完成卸载，返回后状态自动刷新");
            } catch (Throwable ex) {
                Notify.show("无法打开系统卸载：" + ex.getMessage());
            }
            // 记录保留：取消卸载仍已装，卸完变已下载未安装再删记录。
            return;
        }
        if (!acquireBusy(e.storageId())) {
            Notify.show("已有模块正在处理，请稍候");
            return;
        }
        renderRows();
        Task.execute(() -> {
            try {
                boolean ok;
                // 删除与迁入/安装换入互斥：并发 refresh 不会把正在卸的包又迁回来，
                // 也不删到刚换入的新包。
                synchronized (MARKET_FS_LOCK) {
                ok = true;
                if (e.isVpm()) {
                    VpRuntime.get().beforeUninstall(e.id);
                    VpRuntime.get().store().uninstall(e.id);
                } else if (e.isApk()) {
                    ok = deleteTreeUnder(marketRoot(), entryDir(e));
                    File cached = cacheFileFor(e);
                    cached.delete();
                    partFileFor(e, cached).delete();
                } else if (state.kind == StateKind.INSTALLED && !state.labName.isEmpty()) {
                    // 该包全部命令都停（不只 market_service），再删目录。
                    for (String key : LabRunner.runningKeys()) {
                        if (key.startsWith(state.labName + "/")) LabRunner.stop(key);
                    }
                    LabRunner.stop(state.labName + "/market_service");
                    File labRoot = LabEnv.baseRoot(this);
                    File packageDir = checkedChild(labRoot, state.labName);
                    // 只删本条目自己的包目录（标记 id 必须等于本条目），
                    // 防同名异条目/实验室自装包被误删。
                    JSONObject marker = readRecord(packageDir);
                    if (!markerBelongsTo(e, marker)
                            && packageDir.isDirectory()
                            && packageDir.listFiles() != null
                            && packageDir.listFiles().length > 0) {
                        throw new IOException("实验室同名包非本条目所有，已拒绝删除");
                    }
                    unlinkSharedBin(packageDir);
                    ok = deleteTreeUnder(labRoot, packageDir);
                    LabConfig.get().removeImported(state.labName);
                    LabConfig.get().clearInstalledVersion(state.labName);
                    ok = deleteTreeUnder(marketRoot(), entryDir(e)) && ok;
                } else {
                    ok = deleteTreeUnder(marketRoot(), entryDir(e));
                }
                adoptTombstone(e).delete();
                }
                if (!ok) throw new IOException("文件删除不干净，请重试");
                finishOk(e, uninstallLabel(e, state) + "完成：" + e.name);
            } catch (Throwable ex) {
                final String message = ex.getMessage();
                postResult(() -> releaseBusy(e.storageId()), () -> {
                    Notify.show("卸载失败：" + message);
                    renderRows();
                    refreshStates();
                });
            }
        });
    }

    /**
     * 启动恢复+清理：先恢复中断更新的备份（目标缺失时备份是旧版
     * 唯一副本，改名回滚，绝不删），再删 staging 残留与过期下载
     * 缓存（有任务在跑时跳过）。
     */
    private void cleanupLeftoversAsync() {
        Task.execute(() -> {
            // 锁内复查 busy 并恢复/删残留：与 staging 创建/换入备份
            // 互斥，不删正在解压的 staging 或正在回滚的 backup。
            synchronized (MARKET_FS_LOCK) {
                if (!busyId().isEmpty()) return;
                File root = marketRoot();
                File labRoot = LabEnv.baseRoot(this);
                MarketSwapRecovery.recoverBackups(labRoot, root);
                File[] children = root.isDirectory() ? root.listFiles() : null;
                if (children != null) {
                    for (File child : children) {
                        if (child.getName().startsWith(MarketSwapRecovery.STAGING_PREFIX)) {
                            deleteTreeUnder(root, child);
                        }
                    }
                }
            }
            if (!busyId().isEmpty()) return;
            File cacheDir = new File(getCacheDir(), "market");
            File[] cached = cacheDir.isDirectory() ? cacheDir.listFiles(File::isFile) : null;
            if (cached == null) return;
            long now = System.currentTimeMillis();
            List<File> kept = new ArrayList<>();
            for (File file : cached) {
                if (now - file.lastModified() > CACHE_MAX_AGE_MS) file.delete();
                else kept.add(file);
            }
            kept.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (int i = CACHE_MAX_FILES; i < kept.size(); i++) kept.get(i).delete();
        });
    }

    private static void copyFile(File from, File to) throws IOException {
        try (InputStream in = new FileInputStream(from);
             FileOutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
        }
    }
}
