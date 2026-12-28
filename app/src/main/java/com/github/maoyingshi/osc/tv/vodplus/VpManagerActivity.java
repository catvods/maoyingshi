package com.github.maoyingshi.osc.tv.vodplus;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.dialog.DialogControlTheme;
import com.github.maoyingshi.osc.tv.utils.Notify;
import com.github.maoyingshi.osc.tv.utils.Task;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;

/**
 * 扩展模块管理页（VodPlus .vpm）：导入（文件/URL）、发布者指纹确认、
 * 启停、卸载、打开模块设置页。模块在宿主进程运行，安装前明确提示受信任代码。
 */
public class VpManagerActivity extends AppCompatActivity {

    private LinearLayout list;
    private boolean busy;

    private final ActivityResultLauncher<Intent> importLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getData() == null || result.getData().getData() == null) return;
                importFromUri(result.getData().getData());
            });

    public static void start(Context context) {
        Intent intent = new Intent(context, VpManagerActivity.class);
        if (!(context instanceof android.app.Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    /** Open straight at the .vpm import picker (lab module zone). */
    public static void startImport(Context context) {
        Intent intent = new Intent(context, VpManagerActivity.class);
        intent.putExtra("vp_import", true);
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
        title.setText("扩展模块");
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(tokens.colorOnSurface());
        title.setPadding(dp(20), dp(16), dp(20), dp(4));
        root.addView(title);
        TextView sub = new TextView(this);
        sub.setText("VodPlus .vpm 模块在应用进程内运行，只安装可信来源。安装会校验签名与发布者指纹。");
        sub.setTextColor(tokens.colorOnSurfaceVariant());
        sub.setPadding(dp(20), 0, dp(20), dp(10));
        root.addView(sub);
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(dp(16), 0, dp(16), dp(10));
        actions.addView(actionButton("＋ 导入模块", v -> pickFile()));
        actions.addView(actionButton("URL 导入", v -> promptUrl()));
        actions.addView(actionButton("模块市场", v -> VpMarketActivity.start(this)));
        root.addView(actions);
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), 0, dp(16), dp(24));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        ThemeController.bindTheme(root);
        handleIntent(getIntent());
        refresh();
        if (getIntent() != null && getIntent().getBooleanExtra("vp_import", false)) pickFile();
    }

    @Override protected void onDestroy() {
        Notify.dismiss();
        super.onDestroy();
    }

    private boolean alive() {
        return !isFinishing() && !isDestroyed();
    }

    /** 异步回调回主线程：Activity 已销毁就不碰 UI，弹窗竞态兜 BadToken。 */
    private void postUi(Runnable runnable) {
        App.post(() -> {
            if (!alive()) return;
            try {
                runnable.run();
            } catch (WindowManager.BadTokenException ignored) {
            }
        });
    }

    private AlertDialog currentDialog;

    /** 统一弹窗入口：已销毁不弹，show 竞态 BadToken 不崩；
     *  防重以弹窗本体为准，标志卡死不挡后续弹窗。 */
    private void showDialog(AlertDialog.Builder builder) {
        if (!alive()) return;
        if (currentDialog != null && currentDialog.isShowing()) return;
        currentDialog = null;
        AlertDialog dialog = null;
        try {
            dialog = builder.create();
            if (!alive()) return;
            final AlertDialog shown = dialog;
            dialog.setOnDismissListener(d -> {
                if (currentDialog == shown) currentDialog = null;
            });
            currentDialog = dialog;
            dialog.show();
        } catch (RuntimeException e) {
            if (currentDialog == dialog) currentDialog = null;
            return;
        }
        try {
            ThemeController.bindDialog(dialog);
        } catch (RuntimeException ignored) {
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        if (data != null && "vodplus".equals(data.getScheme())) {
            String url = data.getQueryParameter("url");
            if (url != null && !url.isEmpty()) importFromUrl(url);
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            Uri stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (stream != null) importFromUri(stream);
        } else if (data != null && ("content".equals(data.getScheme()) || "file".equals(data.getScheme()))) {
            importFromUri(data);
        }
    }

    private int dp(int v) { return com.fongmi.vodplus.module.ModuleUi.dp(this, v); }

    private TextView actionButton(String text, View.OnClickListener click) {
        TextView button = new TextView(this);
        button.setText(text);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(18), dp(10), dp(18), dp(10));
        ThemeTokens tokens = ThemeController.current();
        button.setTextColor(tokens.colorOnPrimaryContainer());
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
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

    private void pickFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        importLauncher.launch(intent);
    }

    private void promptUrl() {
        EditText input = new EditText(this);
        input.setHint("https://…/module.vpm 或 GitHub 仓库地址");
        input.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        showDialog(new AlertDialog.Builder(this)
                .setTitle("URL 导入模块")
                .setView(input)
                .setPositiveButton("下载", (d, w) -> importFromUrl(input.getText().toString().trim()))
                .setNegativeButton("取消", null));
    }

    private void importFromUri(Uri uri) {
        if (busy) return;
        busy = true;
        if (alive()) Notify.progress(this);
        Task.execute(() -> {
            try {
                File tmp = new File(getCacheDir(), "vodplus-import.vpm");
                try (InputStream in = getContentResolver().openInputStream(uri);
                     FileOutputStream out = new FileOutputStream(tmp)) {
                    if (in == null) throw new java.io.IOException("无法打开文件");
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    long total = 0;
                    while ((read = in.read(buffer)) != -1) {
                        total += read;
                        if (total > VpPackage.MAX_PACKAGE_BYTES) throw new java.io.IOException("包超过 512 MiB 上限");
                        out.write(buffer, 0, read);
                    }
                }
                verifyAndConfirm(tmp);
            } catch (Throwable e) {
                App.post(() -> { busy = false; Notify.dismiss(); Notify.show("导入失败：" + e.getMessage()); });
            }
        });
    }

    private void importFromUrl(String url) {
        if (busy || url == null || url.isEmpty()) return;
        busy = true;
        if (alive()) Notify.progress(this);
        Task.execute(() -> {
            try {
                File tmp = VpDownload.download(this, url);
                verifyAndConfirm(tmp);
            } catch (Throwable e) {
                App.post(() -> { busy = false; Notify.dismiss(); Notify.show("下载失败：" + e.getMessage()); });
            }
        });
    }

    /** 后台验签后回主线程展示发布者指纹，用户确认才安装。 */
    private void verifyAndConfirm(File file) throws Exception {
        VpPackage.Verified verified = VpPackage.verify(file);
        VpStore.Record existing = VpRuntime.get().store().record(verified.manifest.id);
        int previousVersion = existing == null ? 0 : existing.versionCode;
        App.post(() -> {
            busy = false;
            Notify.dismiss();
            if (!alive()) return; // 验签回来页面已销毁：不弹窗，避免 BadToken 崩溃
            VpManifest m = verified.manifest;
            StringBuilder message = new StringBuilder();
            if (!m.description.isEmpty()) message.append(m.description).append("\n\n");
            message.append("版本：").append(m.version).append("（").append(m.versionCode).append("）\n");
            if (!m.developer.isEmpty()) message.append("开发者：").append(m.developer).append("\n");
            message.append("发布者指纹：\n").append(shortFingerprint(verified.fingerprint)).append("\n\n");
            message.append(existing == null
                    ? "首次安装该模块。模块代码将在应用进程内运行，请确认来源可信。"
                    : "将更新已安装模块（同发布者校验通过）。");
            showDialog(new AlertDialog.Builder(this)
                    .setTitle((existing == null ? "安装 " : "更新 ") + m.name)
                    .setMessage(message.toString())
                    .setPositiveButton("安装", (d, w) -> install(verified, previousVersion))
                    .setNegativeButton("取消", null));
        });
    }

    static String shortFingerprint(String fingerprint) {
        if (fingerprint == null || fingerprint.length() < 32) return String.valueOf(fingerprint);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 32; i += 4) {
            if (i > 0) sb.append(' ');
            sb.append(fingerprint, i, i + 4);
        }
        return sb.append("…").toString();
    }

    private void install(VpPackage.Verified verified, int previousVersion) {
        if (alive()) Notify.progress(this);
        Task.execute(() -> {
            try {
                boolean update = VpRuntime.get().store().install(verified);
                VpRuntime.get().afterInstall(verified.manifest.id, update, previousVersion);
                App.post(() -> {
                    Notify.dismiss();
                    Notify.show("已安装 " + verified.manifest.name);
                    if (alive()) refresh();
                });
            } catch (Throwable e) {
                App.post(() -> { Notify.dismiss(); Notify.show("安装失败：" + e.getMessage()); });
            }
        });
    }

    private void refresh() {
        list.removeAllViews();
        List<VpStore.Record> records = VpRuntime.get().store().records();
        ThemeTokens tokens = ThemeController.current();
        if (records.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有扩展模块。点「导入模块」选择 .vpm 包。");
            empty.setTextColor(tokens.colorOnSurfaceVariant());
            empty.setPadding(dp(8), dp(24), dp(8), dp(24));
            list.addView(empty);
            return;
        }
        for (VpStore.Record record : records) list.addView(row(record, tokens));
    }

    private View row(VpStore.Record record, ThemeTokens tokens) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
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
        TextView name = new TextView(this);
        name.setText(record.manifest.name);
        name.setTextSize(16);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(tokens.colorOnSurface());
        head.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch toggle = new Switch(this);
        toggle.setChecked(record.enabled);
        toggle.setOnCheckedChangeListener((button, checked) -> toggleModule(record, checked));
        head.addView(toggle);
        card.addView(head);

        TextView meta = new TextView(this);
        StringBuilder sb = new StringBuilder();
        sb.append(record.id).append(" · ").append(record.manifest.version);
        if (!record.manifest.developer.isEmpty()) sb.append(" · ").append(record.manifest.developer);
        if (!record.manifest.description.isEmpty()) sb.append("\n").append(record.manifest.description);
        meta.setText(sb.toString());
        meta.setTextColor(tokens.colorOnSurfaceVariant());
        meta.setPadding(0, dp(4), 0, dp(8));
        card.addView(meta);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(actionButton("打开", v -> openModule(record)));
        actions.addView(actionButton("管理", v -> manageModule(record)));
        card.addView(actions);
        return card;
    }

    private void toggleModule(VpStore.Record record, boolean enabled) {
        Task.execute(() -> {
            try {
                VpRuntime.get().store().setEnabled(record.id, enabled);
                if (enabled) VpRuntime.get().afterEnable(record.id);
                else VpRuntime.get().afterDisable(record.id);
                postUi(this::refresh);
            } catch (Throwable e) {
                App.post(() -> {
                    Notify.show("操作失败：" + e.getMessage());
                    if (alive()) refresh();
                });
            }
        });
    }

    private void openModule(VpStore.Record record) {
        VpRuntime.Loaded loaded = VpRuntime.get().loaded(record.id);
        if (loaded == null || loaded.entry == null || loaded.entry.pages() == null) {
            Notify.show(loaded != null && loaded.error != null
                    ? "模块加载失败：" + loaded.error : "该模块没有独立页面");
            return;
        }
        String route = loaded.entry.pages().settingsRoute();
        if (route == null || route.isEmpty()) route = record.manifest.desktopRoute;
        if (route == null || route.isEmpty()) {
            Notify.show("该模块没有独立设置页");
            return;
        }
        boolean sheet = loaded.entry.pages().settingsAsSheet()
                || VpDetailSlots.opensAsSheet(loaded, route);
        Intent intent = new Intent(this, VpPageActivity.class);
        intent.putExtra("vp_module", record.id);
        intent.putExtra("vp_route", route);
        intent.putExtra("vp_instance", "");
        intent.putExtra("vp_sheet", sheet);
        // settingsRoute 默认 "settings" 不存在时回落桌面路由，避免无设置页模块报错。
        intent.putExtra("vp_fallback_route", record.manifest.desktopRoute);
        startActivity(intent);
    }

    private void manageModule(VpStore.Record record) {
        java.util.List<String> items = new java.util.ArrayList<>();
        items.add("桌面入口");
        boolean hasHome = record.manifest.homeRoute != null && !record.manifest.homeRoute.isEmpty();
        if (hasHome && !record.defaultHome) items.add("设为默认首页");
        if (record.defaultHome) items.add("恢复官方首页");
        items.add("卸载（保留数据）");
        showDialog(new AlertDialog.Builder(this)
                .setTitle(record.manifest.name)
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    String item = items.get(which);
                    switch (item) {
                        case "桌面入口" -> addDesktopShortcut(record);
                        case "设为默认首页" -> setDefaultHome(record, true);
                        case "恢复官方首页" -> setDefaultHome(record, false);
                        default -> {
                            d.dismiss();
                            App.post(() -> confirmUninstall(record));
                        }
                    }
                }));
    }

    private void setDefaultHome(VpStore.Record record, boolean value) {
        Task.execute(() -> {
            try {
                VpRuntime.get().store().setDefaultHome(record.id, value);
                if (value) VpRuntime.get().enforceSkinExclusive(record.id);
                VpRuntime.get().fire("home");
                VpRuntime.get().fire("navigation");
                App.post(() -> {
                    Notify.show(value ? "已设为默认首页，下次打开首页生效" : "已恢复官方首页");
                    if (alive()) refresh();
                });
            } catch (Throwable e) {
                App.post(() -> Notify.show("操作失败：" + e.getMessage()));
            }
        });
    }

    private void addDesktopShortcut(VpStore.Record record) {
        if (record.manifest.desktopRoute == null || record.manifest.desktopRoute.isEmpty()) {
            Notify.show("该模块没有声明桌面入口");
            return;
        }
        try {
            android.content.pm.ShortcutManager manager = getSystemService(android.content.pm.ShortcutManager.class);
            Intent intent = new Intent(this, VpPageActivity.class)
                    .setAction(Intent.ACTION_VIEW)
                    .putExtra("vp_module", record.id)
                    .putExtra("vp_route", record.manifest.desktopRoute)
                    .putExtra("vp_instance", "");
            android.content.pm.ShortcutInfo info = new android.content.pm.ShortcutInfo.Builder(this, "vodplus_" + record.id)
                    .setShortLabel(record.manifest.name)
                    .setIntent(intent)
                    .build();
            if (manager != null && manager.isRequestPinShortcutSupported()) {
                manager.requestPinShortcut(info, null);
            } else {
                Notify.show("当前桌面不支持添加快捷方式");
            }
        } catch (Throwable e) {
            Notify.show("添加失败：" + e.getMessage());
        }
    }

    private void confirmUninstall(VpStore.Record record) {
        showDialog(new AlertDialog.Builder(this)
                .setTitle("卸载 " + record.manifest.name)
                .setMessage("将移除模块包与入口，模块数据保留。")
                .setPositiveButton("卸载", (d, w) -> Task.execute(() -> {
                    try {
                        VpRuntime.get().beforeUninstall(record.id);
                        VpRuntime.get().store().uninstall(record.id);
                        App.post(() -> {
                            Notify.show("已卸载");
                            if (alive()) refresh();
                        });
                    } catch (Throwable e) {
                        App.post(() -> Notify.show("卸载失败：" + e.getMessage()));
                    }
                }))
                .setNegativeButton("取消", null));
    }
}
