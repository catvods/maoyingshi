package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.fongmi.vodplus.module.ExternalResult;
import com.fongmi.vodplus.module.ModulePage;
import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.utils.Notify;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** 模块页面宿主 Activity：整页或底部面板形态，承载 ModulePage 的 View 与生命周期。 */
public class VpPageActivity extends AppCompatActivity {

    private static final String EXTRA_MODULE = "vp_module";
    private static final String EXTRA_ROUTE = "vp_route";
    private static final String EXTRA_INSTANCE = "vp_instance";
    private static final String EXTRA_SHEET = "vp_sheet";
    private static final String EXTRA_SELECTION = "vp_selection";
    private static final int REQUEST_PERMISSIONS = 7301;

    private ModulePage page;
    private VpPageHost host;
    private com.fongmi.vodplus.module.content.ContentHost contentHost;
    private VpRuntime.Loaded loadedRef;
    private boolean homeMode;
    private LinearLayout toolbar;
    private Consumer<ExternalResult> externalCallback;
    private Consumer<Map<String, Boolean>> permissionCallback;
    private String[] pendingPermissions;

    private final ActivityResultLauncher<Intent> externalLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                Consumer<ExternalResult> callback = externalCallback;
                externalCallback = null;
                if (callback != null) callback.accept(new ExternalResult(result.getResultCode(), result.getData()));
            });

    public static void start(Context context, String moduleId, String route, String instanceId, boolean sheet) {
        start(context, moduleId, route, instanceId, sheet, null);
    }

    public static void start(Context context, String moduleId, String route, String instanceId,
                             boolean sheet, JSONObject selection) {
        Intent intent = new Intent(context, VpPageActivity.class);
        intent.putExtra(EXTRA_MODULE, moduleId);
        intent.putExtra(EXTRA_ROUTE, route == null ? "" : route);
        intent.putExtra(EXTRA_INSTANCE, instanceId == null ? "" : instanceId);
        intent.putExtra(EXTRA_SHEET, sheet);
        if (selection != null) intent.putExtra(EXTRA_SELECTION, selection.toString());
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ThemeController.applyFromPreferences(this);
        String moduleId = getIntent().getStringExtra(EXTRA_MODULE);
        String route = getIntent().getStringExtra(EXTRA_ROUTE);
        String instanceId = getIntent().getStringExtra(EXTRA_INSTANCE);
        boolean sheet = getIntent().getBooleanExtra(EXTRA_SHEET, false);
        homeMode = getIntent().getBooleanExtra("vp_home", false);
        VpRuntime.Loaded loaded = moduleId == null ? null : VpRuntime.get().loaded(moduleId);
        if (loaded == null || loaded.entry == null
                || (loaded.entry.pages() == null && loaded.entry.detail() == null)) {
            String reason = loaded != null && loaded.error != null
                    ? "模块加载失败：" + loaded.error : "模块不可用";
            if (homeMode && moduleId != null) { fallbackOfficialHome(moduleId, reason); return; }
            Notify.show(reason);
            finish();
            return;
        }
        JSONObject selection = null;
        String selectionText = getIntent().getStringExtra(EXTRA_SELECTION);
        if (selectionText != null) {
            try { selection = new JSONObject(selectionText); } catch (Exception ignored) {}
        }
        String contentHandler = getIntent().getStringExtra("vp_content_handler");
        contentHost = contentHandler == null ? null
                : new VpContentHost(this, loaded, contentHandler, selection);
        loadedRef = loaded;
        try {
            String routeName = route == null ? "" : route;
            if (contentHost != null) {
                page = loaded.entry.onContentOpen(contentHost);
            }
            if (page == null && loaded.entry.pages() != null) {
                page = loaded.entry.pages().create(routeName, instanceId == null ? "" : instanceId);
            }
            if (page == null) {
                String fallback = getIntent().getStringExtra("vp_fallback_route");
                if (fallback != null && !fallback.isEmpty() && !fallback.equals(routeName)
                        && loaded.entry.pages() != null) {
                    page = loaded.entry.pages().create(fallback, instanceId == null ? "" : instanceId);
                }
            }
            // 只实现 DetailProvider 的模块（或 pages 不认该 route）走详情提供者，
            // route 原样传，playback/control 用全局播放器兜底。
            if (page == null && loaded.entry.detail() != null) {
                page = loaded.entry.detail().create(routeName,
                        VpDetailSlots.detailHost(selection, null));
            }
        } catch (Throwable e) {
            if (homeMode) { fallbackOfficialHome(moduleId, "模块页面创建失败：" + e.getMessage()); return; }
            Notify.show("模块页面创建失败：" + e.getMessage());
            finish();
            return;
        }
        if (page == null) {
            if (homeMode) { fallbackOfficialHome(moduleId, "模块没有这个页面"); return; }
            Notify.show("模块没有这个页面");
            finish();
            return;
        }
        host = new VpPageHost(this, loaded, instanceId, selection, contentHost, null);
        host.vodHome = homeMode;
        View content;
        try {
            content = page.createView(host, savedInstanceState);
        } catch (Throwable e) {
            if (homeMode) { fallbackOfficialHome(moduleId, "模块页面打开失败：" + e.getMessage()); return; }
            Notify.show("模块页面打开失败：" + e.getMessage());
            finish();
            return;
        }
        if (content == null) {
            if (homeMode) { fallbackOfficialHome(moduleId, "模块首页为空"); return; }
            Notify.show("模块页面为空");
            finish();
            return;
        }
        if (homeMode) VpRuntime.get().noteHomeSuccess(moduleId);
        ThemeTokens tokens = ThemeController.current();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        if (!page.edgeToEdge()) root.setBackgroundColor(tokens.colorSurface());
        // SDK 12：二级页/面板默认无宿主工具栏，显式 showHostToolbar 才建。
        // SDK<12 旧插件按旧契约依赖宿主工具栏（返回/标题），恢复默认显示；
        // 默认首页接管是 SDK 12 功能，homeMode 不加工具栏。
        boolean showToolbar = false;
        try { showToolbar = page.showHostToolbar(); } catch (Throwable ignored) {}
        if (!showToolbar && !homeMode && loaded.record.manifest.sdk < 12) showToolbar = true;
        if (showToolbar && !sheet) {
            toolbar = new LinearLayout(this);
            toolbar.setOrientation(LinearLayout.HORIZONTAL);
            toolbar.setGravity(Gravity.CENTER_VERTICAL);
            TextView back = new TextView(this);
            back.setText("‹");
            back.setTextSize(24);
            back.setTextColor(tokens.colorOnSurface());
            back.setPadding(dp(16), dp(8), dp(4), dp(8));
            back.setOnClickListener(v -> onBackPressed());
            toolbar.addView(back);
            TextView title = new TextView(this);
            String pageTitle = null;
            try { pageTitle = page.title(); } catch (Throwable ignored) {}
            title.setText(pageTitle == null || pageTitle.isEmpty() ? loaded.record.manifest.name : pageTitle);
            title.setTextSize(18);
            title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            title.setTextColor(tokens.colorOnSurface());
            title.setPadding(dp(8), dp(14), dp(12), dp(10));
            toolbar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            root.addView(toolbar);
        }
        boolean edge = false;
        try { edge = page.edgeToEdge(); } catch (Throwable ignored) {}
        if (edge && !sheet) {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        }
        final boolean edgeFinal = edge;
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout()
                            | androidx.core.view.WindowInsetsCompat.Type.ime());
            if (edgeFinal && !sheet) {
                int top = toolbar == null ? safe.top : 0;
                host.updateSafeInsets(new android.graphics.Rect(safe.left, top, safe.right, safe.bottom));
                if (toolbar != null) toolbar.setPadding(0, safe.top, 0, 0);
                view.setPadding(0, 0, 0, 0);
            } else {
                host.updateSafeInsets(new android.graphics.Rect());
                view.setPadding(safe.left, sheet ? 0 : safe.top, safe.right, safe.bottom);
            }
            return insets;
        });
        if (content != null) {
            root.addView(content, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        if (sheet) {
            FrameLayout frame = new FrameLayout(this);
            frame.setBackgroundColor(0x66000000);
            int percent = loaded.record.manifest.sheetHeightPercent;
            if (percent < 40 || percent > 90) percent = 80;
            int height = (int) (getResources().getDisplayMetrics().heightPixels * percent / 100f);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, height, Gravity.BOTTOM);
            frame.addView(root, lp);
            frame.setOnClickListener(v -> finish());
            root.setOnClickListener(v -> {});
            setContentView(frame);
        } else if (homeMode) {
            FrameLayout frame = new FrameLayout(this);
            frame.addView(root, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            frame.addView(escapePill(moduleId, tokens));
            setContentView(frame);
        } else {
            setContentView(root);
        }
        ThemeController.bindTheme(root);
    }

    /**
     * 默认首页逃生开关：半透明小 pill，点按回官方首页（本次），
     * 长按恢复官方首页（解除接管）。插件首页损坏/空白时不必清数据。
     */
    private TextView escapePill(String moduleId, ThemeTokens tokens) {
        TextView pill = new TextView(this);
        pill.setText("官方首页");
        pill.setTextSize(12);
        pill.setTextColor(tokens.colorOnSurface());
        pill.setAlpha(0.55f);
        pill.setPadding(dp(12), dp(6), dp(12), dp(6));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(999));
        bg.setColor(tokens.colorSurfaceContainer());
        bg.setStroke(Math.max(1, dp(1)), tokens.colorOutlineVariant());
        pill.setBackground(bg);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        lp.setMargins(dp(12), dp(12), dp(12), dp(28));
        pill.setLayoutParams(lp);
        pill.setOnClickListener(v -> openOfficialHome());
        pill.setOnLongClickListener(v -> {
            try { VpRuntime.get().store().setDefaultHome(moduleId, false); }
            catch (Exception ignored) {}
            VpRuntime.get().fire("home");
            Notify.show("已恢复官方首页");
            openOfficialHome();
            return true;
        });
        return pill;
    }

    private void openOfficialHome() {
        try {
            Class<?> clazz = Class.forName(
                    "com.github.maoyingshi.osc.tv.flutter.C1ScreenActivity");
            Intent intent = new Intent(this, clazz);
            intent.putExtra("b8_c1_route", "/home");
            intent.putExtra("vp_skip_home", true);
            startActivity(intent);
        } catch (Throwable e) {
            Notify.show("无法打开官方首页");
            return;
        }
        finish();
    }

    /** 默认首页打开失败：计数（连续失败自动解除接管）并回落官方首页，不留死页。 */
    private void fallbackOfficialHome(String moduleId, String reason) {
        boolean released = VpRuntime.get().noteHomeFailure(moduleId, reason);
        Notify.show(reason + (released
                ? "，已自动恢复官方首页" : "，已回落官方首页"));
        openOfficialHome();
    }

    private int dp(int v) { return com.fongmi.vodplus.module.ModuleUi.dp(this, v); }

    boolean setToolbarActions(View view) {
        if (toolbar == null || view == null) return false;
        if (view.getParent() instanceof ViewGroup parent) parent.removeView(view);
        toolbar.addView(view);
        return true;
    }

    void launchExternal(Intent intent, Consumer<ExternalResult> callback) {
        externalCallback = callback;
        try {
            externalLauncher.launch(intent);
        } catch (Throwable e) {
            externalCallback = null;
            if (callback != null) callback.accept(new ExternalResult(Activity.RESULT_CANCELED, null));
        }
    }

    void requestPermissions(String[] names, Consumer<Map<String, Boolean>> callback) {
        if (names == null || names.length == 0) {
            if (callback != null) callback.accept(new HashMap<>());
            return;
        }
        pendingPermissions = names;
        permissionCallback = callback;
        ActivityCompat.requestPermissions(this, names, REQUEST_PERMISSIONS);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_PERMISSIONS) return;
        Map<String, Boolean> result = new HashMap<>();
        for (int i = 0; i < permissions.length; i++) {
            result.put(permissions[i], i < grantResults.length
                    && grantResults[i] == PackageManager.PERMISSION_GRANTED);
        }
        Consumer<Map<String, Boolean>> callback = permissionCallback;
        permissionCallback = null;
        if (callback != null) callback.accept(result);
    }

    @Override protected void onResume() {
        super.onResume();
        if (page != null) { try { page.onVisible(); } catch (Throwable ignored) {} }
    }

    @Override protected void onPause() {
        if (page != null) { try { page.onHidden(); } catch (Throwable ignored) {} }
        if (host != null) host.restoreSystemBars();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (page != null) { try { page.saveState(outState); } catch (Throwable ignored) {} }
    }

    @Override public void onBackPressed() {
        if (page != null) {
            try { if (page.onBack()) return; } catch (Throwable ignored) {}
        }
        if (homeMode) {
            // 默认首页根页未消费返回：显示全部功能（扩展模块管理含原始首页恢复）。
            VpManagerActivity.start(this);
            return;
        }
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (page != null) { try { page.destroy(); } catch (Throwable ignored) {} }
        if (contentHost != null && loadedRef != null && loadedRef.entry != null) {
            try { loadedRef.entry.onContentClose(contentHost); } catch (Throwable ignored) {}
        }
        if (host != null) host.destroy();
        super.onDestroy();
    }

    /** 默认首页入口：整页打开模块 homeRoute。 */
    public static void startHome(Context context, String moduleId, String route) {
        Intent intent = new Intent(context, VpPageActivity.class);
        intent.putExtra(EXTRA_MODULE, moduleId);
        intent.putExtra(EXTRA_ROUTE, route == null ? "" : route);
        intent.putExtra(EXTRA_INSTANCE, "");
        intent.putExtra(EXTRA_SHEET, false);
        intent.putExtra("vp_home", true);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }
}
