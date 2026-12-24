package com.github.maoyingshi.osc.tv.vodplus;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import com.github.catvod.net.OkHttp;
import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.utils.GithubProxy;
import com.github.maoyingshi.osc.tv.utils.Notify;
import com.github.maoyingshi.osc.tv.utils.Task;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import okhttp3.Request;
import okhttp3.Response;

/**
 * MuseTV 模块市场（实验室入口）：拉取 kuby007/musetv-modules 的 market.json，
 * 按平台（android）与本机 ABI 过滤，下载走 GithubProxy 镜像链并校验
 * sha256/md5（清单里有哪个验哪个）。
 *
 * <p>包格式分流：.vpm 复用 {@link VpPackage} 验签 + 发布者指纹确认后经
 * {@link VpStore} 安装/更新/卸载；zip（import/server/source）解压到实验室
 * 目录 files/lab/market/<id>/ 并记录版本，可更新/卸载；.apk 交系统安装器；
 * .json（live）落盘到同一市场目录。全部为第三方包，安装前统一受信任提示，
 * 并展示包的 sha256 指纹供核对。
 */
public class VpMarketActivity extends AppCompatActivity {

    static final String MARKET_URL =
            "https://raw.githubusercontent.com/kuby007/musetv-modules/main/market.json";
    private static final String ICON_BASE =
            "https://raw.githubusercontent.com/kuby007/musetv-modules/main/";
    private static final long MAX_PACKAGE_BYTES = 512L * 1024 * 1024;
    private static final long MAX_UNPACKED_BYTES = 1024L * 1024 * 1024;
    private static final int MAX_ENTRIES = 20000;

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
        long size;
        final List<String> tags = new ArrayList<>();

        boolean isVpm() { return url.toLowerCase(Locale.ROOT).endsWith(".vpm"); }
        boolean isApk() { return url.toLowerCase(Locale.ROOT).endsWith(".apk"); }
        boolean isZip() { return url.toLowerCase(Locale.ROOT).endsWith(".zip"); }
    }

    private LinearLayout list;
    private TextView status;
    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, Bitmap> iconCache = new HashMap<>();
    private String filter = "all"; // all / env / app / installed
    private boolean busy;
    private String busyId = "";

    public static void start(Context context) {
        Intent intent = new Intent(context, VpMarketActivity.class);
        if (!(context instanceof android.app.Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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
        status.setText("MuseTV 模块市场 · 第三方模块，安装前请确认来源可信");
        status.setTextColor(tokens.colorOnSurfaceVariant());
        status.setPadding(dp(20), 0, dp(20), dp(10));
        root.addView(status);
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(dp(16), 0, dp(16), dp(10));
        chips.addView(chip("全部", "all"));
        chips.addView(chip("运行环境", "env"));
        chips.addView(chip("应用", "app"));
        chips.addView(chip("已安装", "installed"));
        chips.addView(chip("刷新", "refresh"));
        root.addView(chips);
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), 0, dp(16), dp(24));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        ThemeController.bindTheme(root);
        loadMarket();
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
        paintChip(view, key.equals(filter));
        view.setOnClickListener(v -> {
            if ("refresh".equals(key)) {
                loadMarket();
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
            render();
        });
        return view;
    }

    private void paintChip(TextView view, boolean selected) {
        ThemeTokens tokens = ThemeController.current();
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(999));
        bg.setColor(selected ? tokens.colorPrimaryContainer() : tokens.colorSurfaceContainer());
        bg.setStroke(Math.max(1, dp(1)), tokens.colorOutlineVariant());
        view.setBackground(bg);
        view.setTextColor(selected ? tokens.colorOnPrimaryContainer() : tokens.colorOnSurfaceVariant());
    }

    private TextView actionButton(String text, View.OnClickListener click) {
        TextView button = new TextView(this);
        button.setText(text);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(16), dp(8), dp(16), dp(8));
        ThemeTokens tokens = ThemeController.current();
        button.setTextColor(tokens.colorOnPrimaryContainer());
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(999));
        bg.setColor(tokens.colorPrimaryContainer());
        bg.setStroke(Math.max(1, dp(1)), tokens.colorOutlineVariant());
        button.setBackground(bg);
        button.setElevation(dp(3));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), 0, dp(4), 0);
        button.setLayoutParams(lp);
        button.setOnClickListener(click);
        return button;
    }

    // ---------- 市场清单 ----------

    private void loadMarket() {
        status.setText("正在拉取模块市场…");
        Task.execute(() -> {
            try {
                String body = fetchTextWithMirrors(MARKET_URL);
                List<Entry> parsed = parseMarket(body);
                App.post(() -> {
                    entries.clear();
                    entries.addAll(parsed);
                    status.setText("MuseTV 模块市场 · " + entries.size()
                            + " 个适用于本机的模块 · 第三方包，安装前确认来源");
                    render();
                });
            } catch (Throwable e) {
                App.post(() -> {
                    status.setText("市场拉取失败：" + e.getMessage() + "（点刷新重试）");
                    render();
                });
            }
        });
    }

    /** 经 GithubProxy 镜像链逐个候选拉文本，任一成功即返回。 */
    private String fetchTextWithMirrors(String url) throws Exception {
        Exception last = null;
        for (String candidate : GithubProxy.rankedCandidates(url, null)) {
            try {
                Request request = new Request.Builder().url(candidate).build();
                try (Response response = OkHttp.client().newCall(request).execute()) {
                    if (!response.isSuccessful() || response.body() == null) {
                        throw new IOException("HTTP " + response.code());
                    }
                    String text = response.body().string();
                    if (text == null || text.trim().isEmpty()) throw new IOException("空响应");
                    return text;
                }
            } catch (Exception e) {
                last = e;
                GithubProxy.markCandidateFailed(candidate,
                        GithubProxy.httpCodeFromMessage(e.getMessage()));
            }
        }
        throw last == null ? new IOException("无可用镜像") : last;
    }

    static List<Entry> parseMarket(String body) throws Exception {
        JSONObject root = new JSONObject(body);
        JSONArray plugins = root.optJSONArray("plugins");
        List<Entry> result = new ArrayList<>();
        if (plugins == null) return result;
        for (int i = 0; i < plugins.length(); i++) {
            JSONObject o = plugins.optJSONObject(i);
            if (o == null) continue;
            if (o.optBoolean("delisted", false)) continue;
            if (!platformMatches(o.optJSONArray("platforms"))) continue;
            if (!abiMatches(o.optJSONArray("abis"))) continue;
            Entry e = new Entry();
            e.id = o.optString("id", "");
            e.name = o.optString("name", e.id);
            e.author = o.optString("author", "");
            e.desc = o.optString("desc", "");
            e.version = o.optString("version", "");
            e.type = o.optString("type", "");
            e.category = o.optString("category", "");
            e.subCategory = o.optString("subCategory", "");
            e.url = o.optString("url", "");
            e.icon = o.optString("icon", "");
            e.md5 = o.optString("md5", "").trim().toLowerCase(Locale.ROOT);
            e.sha256 = o.optString("sha256", "").trim().toLowerCase(Locale.ROOT);
            e.pkg = o.optString("pkg", "");
            e.changelog = o.optString("changelog", "");
            e.size = o.optLong("size", 0);
            JSONArray tags = o.optJSONArray("tags");
            if (tags != null) {
                for (int t = 0; t < tags.length(); t++) {
                    String tag = tags.optString(t, "");
                    if (!tag.isEmpty()) e.tags.add(tag);
                }
            }
            if (e.id.isEmpty() || e.url.isEmpty()) continue;
            result.add(e);
        }
        return result;
    }

    private static boolean platformMatches(JSONArray platforms) {
        if (platforms == null || platforms.length() == 0) return true;
        for (int i = 0; i < platforms.length(); i++) {
            if ("android".equalsIgnoreCase(platforms.optString(i, ""))) return true;
        }
        return false;
    }

    private static boolean abiMatches(JSONArray abis) {
        if (abis == null || abis.length() == 0) return true;
        String[] supportedAbis = Build.SUPPORTED_ABIS;
        if (supportedAbis == null) return false;
        for (int i = 0; i < abis.length(); i++) {
            String abi = abis.optString(i, "");
            for (String supported : supportedAbis) {
                if (supported.equals(abi)) return true;
            }
        }
        return false;
    }

    // ---------- 已安装状态 ----------

    private File marketRoot() {
        return new File(new File(getFilesDir(), "lab"), "market");
    }

    private File entryDir(Entry e) {
        return new File(marketRoot(), safeId(e.id));
    }

    private static String safeId(String id) {
        return id.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** 已安装版本（未装返回 null）：.vpm 看 VpStore，apk 看系统包，其余看市场记录。 */
    private String installedVersion(Entry e) {
        if (e.isVpm()) {
            VpStore.Record record = VpRuntime.get().store().record(e.id);
            return record == null ? null : record.version;
        }
        if (e.isApk() && !e.pkg.isEmpty()) {
            try {
                return getPackageManager().getPackageInfo(e.pkg, 0).versionName;
            } catch (Exception ignored) {
                // 未装或查不到，落到市场记录（下载过但未完成安装也提示）。
            }
        }
        File record = new File(entryDir(e), ".market.json");
        if (!record.isFile()) return null;
        try {
            byte[] bytes = readAll(record);
            return new JSONObject(new String(bytes, StandardCharsets.UTF_8))
                    .optString("version", "");
        } catch (Exception ignored) {
            return "";
        }
    }

    private static byte[] readAll(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return out.toByteArray();
        }
    }

    /** 点分版本比较：a>b 返回正数。非数字段按字符串比。 */
    static int compareVersion(String a, String b) {
        if (a == null) a = "";
        if (b == null) b = "";
        String[] pa = a.split("[.\\-+]");
        String[] pb = b.split("[.\\-+]");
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

    private static long parseLongOr(String s, long fallback) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    // ---------- 列表渲染 ----------

    private void render() {
        list.removeAllViews();
        ThemeTokens tokens = ThemeController.current();
        int shown = 0;
        for (Entry e : entries) {
            String installed = installedVersion(e);
            if ("env".equals(filter) && !"env".equals(e.category)) continue;
            if ("app".equals(filter) && !"app".equals(e.category)) continue;
            if ("installed".equals(filter) && installed == null) continue;
            list.addView(row(e, installed, tokens));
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

    private View row(Entry e, String installed, ThemeTokens tokens) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        bg.setColor(tokens.colorSurfaceContainer());
        bg.setStroke(Math.max(1, dp(1)), tokens.colorOutlineVariant());
        card.setBackground(bg);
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
        if (!e.version.isEmpty()) sb.append("v").append(e.version);
        if (e.size > 0) sb.append(" · ").append(formatSize(e.size));
        sb.append(" · ").append(categoryLabel(e));
        if (!e.author.isEmpty()) sb.append(" · ").append(e.author);
        if (installed != null) {
            sb.append("\n已安装");
            if (!installed.isEmpty()) sb.append(" v").append(installed);
            if (compareVersion(e.version, installed) > 0) sb.append("（有新版）");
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
        boolean working = busy && e.id.equals(busyId);
        if (working) {
            actions.addView(actionButton("处理中…", v -> { }));
        } else if (installed == null) {
            actions.addView(actionButton("安装", v -> confirmInstall(e, false)));
        } else {
            if (compareVersion(e.version, installed) > 0) {
                actions.addView(actionButton("更新到 v" + e.version, v -> confirmInstall(e, true)));
            } else {
                actions.addView(actionButton("重新安装", v -> confirmInstall(e, true)));
            }
            actions.addView(actionButton("卸载", v -> confirmUninstall(e)));
        }
        if (!e.changelog.isEmpty()) {
            actions.addView(actionButton("更新日志", v -> showText(e.name + " 更新日志", e.changelog)));
        }
        card.addView(actions);
        return card;
    }

    private String categoryLabel(Entry e) {
        String base = "env".equals(e.category) ? "运行环境" : "应用";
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
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024f);
        return String.format(Locale.ROOT, "%.1f MB", bytes / 1024f / 1024f);
    }

    private void loadIcon(Entry e, ImageView view) {
        if (e.icon.isEmpty()) return;
        String url = e.icon.startsWith("http") ? e.icon : ICON_BASE + e.icon;
        Bitmap cached = iconCache.get(url);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        Task.execute(() -> {
            try {
                Request request = new Request.Builder().url(GithubProxy.apply(url)).build();
                try (Response response = OkHttp.client().newCall(request).execute()) {
                    if (!response.isSuccessful() || response.body() == null) return;
                    byte[] bytes = response.body().bytes();
                    Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    if (bitmap == null) return;
                    App.post(() -> {
                        iconCache.put(url, bitmap);
                        view.setImageBitmap(bitmap);
                    });
                }
            } catch (Exception ignored) {
                // 图标失败只留占位底色，不影响安装。
            }
        });
    }

    private void showText(String title, String text) {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(text)
                .setPositiveButton("关闭", null)
                .create();
        dialog.show();
        ThemeController.bindDialog(dialog);
    }

    // ---------- 安装 / 更新 / 卸载 ----------

    /** 第三方受信任提示 + 包指纹确认，确认后才下载。 */
    private void confirmInstall(Entry e, boolean update) {
        if (busy) return;
        StringBuilder message = new StringBuilder();
        if (!e.desc.isEmpty()) message.append(e.desc).append("\n\n");
        message.append("版本：").append(e.version.isEmpty() ? "—" : e.version);
        if (e.size > 0) message.append(" · ").append(formatSize(e.size));
        message.append("\n");
        if (!e.author.isEmpty()) message.append("作者：").append(e.author).append("\n");
        message.append("来源：MuseTV 模块市场（kuby007/musetv-modules）\n");
        if (!e.sha256.isEmpty()) {
            message.append("包指纹（SHA-256）：\n")
                    .append(VpManagerActivity.shortFingerprint(e.sha256)).append("\n");
        } else if (!e.md5.isEmpty()) {
            message.append("包指纹（MD5）：\n").append(e.md5).append("\n");
        }
        message.append("\n");
        if (e.isVpm()) {
            message.append("这是 VodPlus 扩展模块，代码将在应用进程内运行。"
                    + "下载后还会校验签名并展示发布者指纹，再次确认才安装。");
        } else if (e.isApk()) {
            message.append("这是独立 APK，下载校验后交系统安装器安装。");
        } else {
            message.append("这是第三方模块包，可能包含可执行程序/服务脚本，"
                    + "将安装到实验室目录。只安装可信来源。");
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle((update ? "更新 " : "安装 ") + e.name)
                .setMessage(message.toString())
                .setPositiveButton("确认安装", (d, w) -> downloadAndInstall(e))
                .setNegativeButton("取消", null)
                .create();
        dialog.show();
        ThemeController.bindDialog(dialog);
    }

    private void downloadAndInstall(Entry e) {
        if (busy) return;
        busy = true;
        busyId = e.id;
        render();
        Notify.progress(this);
        Task.execute(() -> {
            try {
                File file = downloadWithMirrors(e);
                verifyHashes(e, file);
                if (e.isVpm()) {
                    verifyVpmAndConfirm(e, file);
                } else if (e.isApk()) {
                    installApk(e, file);
                } else if (e.isZip()) {
                    installZip(e, file);
                    finishOk(e, "已安装 " + e.name);
                } else {
                    installFile(e, file);
                    finishOk(e, "已安装 " + e.name);
                }
            } catch (Throwable ex) {
                App.post(() -> {
                    busy = false;
                    busyId = "";
                    Notify.dismiss();
                    Notify.show("安装失败：" + ex.getMessage());
                    render();
                });
            }
        });
    }

    private void finishOk(Entry e, String message) {
        App.post(() -> {
            busy = false;
            busyId = "";
            Notify.dismiss();
            Notify.show(message);
            render();
        });
    }

    /** 经 GithubProxy 镜像链下载，候选逐个试，进度写状态行。 */
    private File downloadWithMirrors(Entry e) throws Exception {
        File dir = new File(getCacheDir(), "market");
        if (!dir.exists()) dir.mkdirs();
        String fileName = e.url.substring(e.url.lastIndexOf('/') + 1);
        if (fileName.isEmpty()) fileName = safeId(e.id) + ".bin";
        File target = new File(dir, safeId(e.id) + "-" + fileName);
        Exception last = null;
        for (String candidate : GithubProxy.rankedCandidates(e.url, null)) {
            try {
                Request request = new Request.Builder().url(candidate).build();
                try (Response response = OkHttp.client().newCall(request).execute()) {
                    if (!response.isSuccessful() || response.body() == null) {
                        throw new IOException("HTTP " + response.code());
                    }
                    long total = response.body().contentLength();
                    try (InputStream in = response.body().byteStream();
                         FileOutputStream out = new FileOutputStream(target)) {
                        byte[] buffer = new byte[64 * 1024];
                        int read;
                        long done = 0;
                        long lastReport = 0;
                        while ((read = in.read(buffer)) != -1) {
                            done += read;
                            if (done > MAX_PACKAGE_BYTES) throw new IOException("包超过 512 MiB 上限");
                            out.write(buffer, 0, read);
                            if (total > 0 && done - lastReport > 512 * 1024) {
                                lastReport = done;
                                int percent = (int) (done * 100 / total);
                                App.post(() -> status.setText(
                                        "正在下载 " + e.name + " … " + percent + "%"));
                            }
                        }
                    }
                }
                if (e.size > 0 && target.length() != e.size) {
                    throw new IOException("下载大小与市场清单不符（" + target.length()
                            + " ≠ " + e.size + "）");
                }
                return target;
            } catch (Exception ex) {
                last = ex;
                GithubProxy.markCandidateFailed(candidate,
                        GithubProxy.httpCodeFromMessage(ex.getMessage()));
            }
        }
        throw last == null ? new IOException("无可用镜像") : last;
    }

    /** 清单里有哪个验哪个：sha256 与 md5 都在则都验。 */
    private void verifyHashes(Entry e, File file) throws Exception {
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

    /** .vpm：验签后展示发布者指纹，用户再次确认才经 VpStore 安装/更新。 */
    private void verifyVpmAndConfirm(Entry e, File file) throws Exception {
        VpPackage.Verified verified = VpPackage.verify(file);
        VpStore.Record existing = VpRuntime.get().store().record(verified.manifest.id);
        int previousVersion = existing == null ? 0 : existing.versionCode;
        App.post(() -> {
            Notify.dismiss();
            VpManifest m = verified.manifest;
            StringBuilder message = new StringBuilder();
            message.append("模块：").append(m.name).append(" v").append(m.version)
                    .append("（").append(m.versionCode).append("）\n");
            if (!m.developer.isEmpty()) message.append("开发者：").append(m.developer).append("\n");
            message.append("发布者指纹：\n")
                    .append(VpManagerActivity.shortFingerprint(verified.fingerprint)).append("\n\n");
            message.append(existing == null
                    ? "首次安装该模块。模块代码将在应用进程内运行，请确认发布者可信。"
                    : "将更新已安装模块（同发布者校验通过）。");
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle((existing == null ? "安装 " : "更新 ") + m.name)
                    .setMessage(message.toString())
                    .setPositiveButton("安装", (d, w) -> installVpm(e, verified, previousVersion))
                    .setNegativeButton("取消", (d, w) -> {
                        busy = false;
                        busyId = "";
                        render();
                    })
                    .setOnCancelListener(d -> {
                        busy = false;
                        busyId = "";
                        render();
                    })
                    .create();
            dialog.show();
            ThemeController.bindDialog(dialog);
        });
    }

    private void installVpm(Entry e, VpPackage.Verified verified, int previousVersion) {
        Notify.progress(this);
        Task.execute(() -> {
            try {
                boolean update = VpRuntime.get().store().install(verified);
                VpRuntime.get().afterInstall(verified.manifest.id, update, previousVersion);
                finishOk(e, "已安装 " + verified.manifest.name);
            } catch (Throwable ex) {
                App.post(() -> {
                    busy = false;
                    busyId = "";
                    Notify.dismiss();
                    Notify.show("安装失败：" + ex.getMessage());
                    render();
                });
            }
        });
    }

    /** zip 包：安全解压到暂存目录后整体替换 files/lab/market/<id>/。 */
    private void installZip(Entry e, File file) throws Exception {
        File root = marketRoot();
        if (!root.exists()) root.mkdirs();
        File staging = new File(root, ".staging-" + safeId(e.id));
        deleteTree(staging);
        if (!staging.mkdirs()) throw new IOException("无法创建安装目录");
        try {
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
                    try (FileOutputStream out = new FileOutputStream(target)) {
                        int read;
                        while ((read = zip.read(buffer)) != -1) {
                            total += read;
                            if (total > MAX_UNPACKED_BYTES) throw new IOException("解压后超过 1 GiB 上限");
                            out.write(buffer, 0, read);
                        }
                    }
                    if (name.contains("/bin/") || name.startsWith("bin/")
                            || name.endsWith(".so")) {
                        target.setExecutable(true, false);
                    }
                }
            }
            writeMarketRecord(staging, e);
            File dest = entryDir(e);
            deleteTree(dest);
            if (!staging.renameTo(dest)) throw new IOException("安装目录替换失败");
        } catch (Exception ex) {
            deleteTree(staging);
            throw ex;
        }
    }

    /** 非 zip/vpm/apk 的单文件包（live json 等）：落盘到市场目录。 */
    private void installFile(Entry e, File file) throws Exception {
        File dest = entryDir(e);
        deleteTree(dest);
        if (!dest.mkdirs()) throw new IOException("无法创建安装目录");
        String fileName = e.url.substring(e.url.lastIndexOf('/') + 1);
        if (fileName.isEmpty()) fileName = safeId(e.id) + ".json";
        copyFile(file, new File(dest, fileName));
        writeMarketRecord(dest, e);
    }

    private void installApk(Entry e, File file) throws Exception {
        // 先落市场记录（系统安装器结果不可靠回调），已装状态优先看系统包。
        File dest = entryDir(e);
        if (!dest.exists()) dest.mkdirs();
        writeMarketRecord(dest, e);
        App.post(() -> {
            busy = false;
            busyId = "";
            Notify.dismiss();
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
            render();
        });
    }

    private void writeMarketRecord(File dir, Entry e) throws Exception {
        JSONObject record = new JSONObject();
        record.put("id", e.id);
        record.put("name", e.name);
        record.put("version", e.version);
        record.put("type", e.type);
        record.put("category", e.category);
        record.put("sha256", e.sha256);
        record.put("md5", e.md5);
        record.put("url", e.url);
        record.put("installedAt", System.currentTimeMillis());
        try (FileOutputStream out = new FileOutputStream(new File(dir, ".market.json"))) {
            out.write(record.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    private void confirmUninstall(Entry e) {
        if (busy) return;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("卸载 " + e.name)
                .setMessage(e.isVpm()
                        ? "将移除模块包与入口，模块数据保留。"
                        : e.isApk() && !e.pkg.isEmpty()
                                ? "将打开系统卸载界面。"
                                : "将删除实验室市场目录中的该模块文件。")
                .setPositiveButton("卸载", (d, w) -> uninstall(e))
                .setNegativeButton("取消", null)
                .create();
        dialog.show();
        ThemeController.bindDialog(dialog);
    }

    private void uninstall(Entry e) {
        if (e.isApk() && !e.pkg.isEmpty()) {
            try {
                startActivity(new Intent(Intent.ACTION_DELETE,
                        Uri.parse("package:" + e.pkg)));
            } catch (Throwable ex) {
                Notify.show("无法打开系统卸载：" + ex.getMessage());
            }
            // 市场记录一并清掉，系统包状态以包管理器为准。
            Task.execute(() -> {
                deleteTree(entryDir(e));
                App.post(this::render);
            });
            return;
        }
        busy = true;
        busyId = e.id;
        render();
        Task.execute(() -> {
            try {
                if (e.isVpm()) {
                    VpRuntime.get().beforeUninstall(e.id);
                    VpRuntime.get().store().uninstall(e.id);
                } else {
                    deleteTree(entryDir(e));
                }
                finishOk(e, "已卸载 " + e.name);
            } catch (Throwable ex) {
                App.post(() -> {
                    busy = false;
                    busyId = "";
                    Notify.show("卸载失败：" + ex.getMessage());
                    render();
                });
            }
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

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        file.delete();
    }
}
