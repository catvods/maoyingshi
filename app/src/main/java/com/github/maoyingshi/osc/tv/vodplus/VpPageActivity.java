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
        VpRuntime.Loaded loaded = moduleId == null ? null : VpRuntime.get().loaded(moduleId);
        if (loaded == null || loaded.entry == null
                || (loaded.entry.pages() == null && loaded.entry.detail() == null)) {
            Notify.show(loaded != null && loaded.error != null ? "模块加载失败：" + loaded.error : "模块不可用");
            finish();
            return;
        }
        JSONObject selection = null;
        String selectionText = getIntent().getStringExtra(EXTRA_SELECTION);
        if (selectionText != null) {
            try { selection = new JSONObject(selectionText); } catch (Exception ignored) {}
        }
        try {
            String routeName = route == null ? "" : route;
            if (loaded.entry.pages() != null) {
                page = loaded.entry.pages().create(routeName, instanceId == null ? "" : instanceId);
            }
            // 只实现 DetailProvider 的模块（或 pages 不认该 route）走详情提供者，
            // route 原样传，playback/control 用全局播放器兜底。
            if (page == null && loaded.entry.detail() != null) {
                page = loaded.entry.detail().create(routeName,
                        VpDetailSlots.detailHost(selection, null));
            }
        } catch (Throwable e) {
            Notify.show("模块页面创建失败：" + e.getMessage());
            finish();
            return;
        }
        if (page == null) {
            Notify.show("模块没有这个页面");
            finish();
            return;
        }
        String contentHandler = getIntent().getStringExtra("vp_content_handler");
        com.fongmi.vodplus.module.content.ContentHost contentHost = contentHandler == null ? null
                : new VpContentHost(this, loaded, contentHandler, selection);
        host = new VpPageHost(this, loaded, instanceId, selection, contentHost, null);
        View content;
        try {
            content = page.createView(host, savedInstanceState);
        } catch (Throwable e) {
            Notify.show("模块页面打开失败：" + e.getMessage());
            finish();
            return;
        }
        ThemeTokens tokens = ThemeController.current();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(tokens.colorSurface());
        toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        String pageTitle = page.title();
        title.setText(pageTitle == null || pageTitle.isEmpty() ? loaded.record.manifest.name : pageTitle);
        title.setTextSize(18);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setTextColor(tokens.colorOnSurface());
        title.setPadding(dp(20), dp(14), dp(12), dp(10));
        toolbar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(toolbar);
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
        } else {
            setContentView(root);
        }
        ThemeController.bindTheme(root);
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
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (page != null) { try { page.destroy(); } catch (Throwable ignored) {} }
        if (host != null) host.destroy();
        super.onDestroy();
    }
}
