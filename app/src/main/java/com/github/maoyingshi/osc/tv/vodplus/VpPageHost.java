package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.ImageView;

import androidx.appcompat.app.AlertDialog;

import com.fongmi.vodplus.module.ExternalResult;
import com.fongmi.vodplus.module.HostDialog;
import com.fongmi.vodplus.module.ModuleEnvironment;
import com.fongmi.vodplus.module.PageHost;
import com.fongmi.vodplus.module.PageWidgets;
import com.fongmi.vodplus.module.VpnControl;
import com.fongmi.vodplus.module.content.ContentHost;
import com.fongmi.vodplus.module.media.ModuleMedia;
import com.fongmi.vodplus.module.navigation.NavigationHost;
import com.fongmi.vodplus.module.player.PlayerSurface;
import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.ui.activity.VideoActivity;
import com.github.maoyingshi.osc.tv.ui.dialog.DialogControlTheme;
import com.github.maoyingshi.osc.tv.utils.ImgUtil;
import com.github.maoyingshi.osc.tv.utils.Notify;
import com.github.maoyingshi.osc.tv.utils.Task;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** PageHost 实现：绑定当前 Activity，页面销毁后丢弃回调。 */
public final class VpPageHost implements PageHost {

    final Activity activity;
    final VpRuntime.Loaded loaded;
    final String instanceId;
    final JSONObject selection;
    final ContentHost content;
    final DetailBridge detailBridge;
    private final Task.Scope scope = new Task.Scope(Task.executor());
    private final List<AutoCloseable> listeners = new ArrayList<>();
    private volatile boolean destroyed;
    private View toolbarActions;

    public interface DetailBridge {
        boolean showDialog(String dialog);
        boolean playTrailer(String url, String title);
    }

    VpPageHost(Activity activity, VpRuntime.Loaded loaded, String instanceId,
               JSONObject selection, ContentHost content, DetailBridge detailBridge) {
        this.activity = activity;
        this.loaded = loaded;
        this.instanceId = instanceId == null ? "" : instanceId;
        this.selection = selection;
        this.content = content;
        this.detailBridge = detailBridge;
    }

    void destroy() {
        destroyed = true;
        scope.close();
        for (AutoCloseable c : listeners) { try { c.close(); } catch (Exception ignored) {} }
        listeners.clear();
    }

    @Override public Context context() { return activity; }
    @Override public ModuleEnvironment environment() { return loaded.environment; }
    @Override public String instanceId() { return instanceId; }
    @Override public boolean isVodHome() { return false; }

    @Override public boolean setToolbarActions(View view) {
        toolbarActions = view;
        if (activity instanceof VpPageActivity page) return page.setToolbarActions(view);
        return false;
    }

    @Override public void openPage(String route, String instance) {
        // 带上当前 selection，详情内嵌页打开子页时不丢详情上下文。
        VpPageActivity.start(activity, loaded.record.id, route, instance, false, selection);
    }

    @Override public void openSheet(String route, String instance) {
        VpPageActivity.start(activity, loaded.record.id, route, instance, true, selection);
    }

    @Override public void back() {
        // 内嵌在详情页的模块页 back 不能关掉宿主详情页。
        if (activity instanceof VpPageActivity) activity.finish();
    }
    @Override public ContentHost content() { return content; }

    @Override public void openDetail(String sourceKey, String id, String title, String poster) {
        VideoActivity.start(activity, sourceKey, id, title, poster);
    }

    @Override public void openContent(JSONObject item) {
        if (item == null) return;
        if (VpContent.open(activity, item)) return;
        openDetail(item.optString("site", ""), item.optString("id", item.optString("vod_id", "")),
                item.optString("title", item.optString("vod_name", "")),
                item.optString("poster", item.optString("vod_pic", "")));
    }

    @Override public void play(String url, String title) {
        VideoActivity.start(activity, url);
    }

    @Override public boolean playTrailer(String url, String title) {
        if (detailBridge != null) return detailBridge.playTrailer(url, title);
        return false;
    }

    @Override public JSONObject selection() { return selection; }
    @Override public NavigationHost navigation() { return new VpNavigation(activity, loaded); }
    @Override public void openMedia(ModuleMedia media) { VpMedia.open(activity, loaded, media); }
    @Override public boolean isCatalogLoading() { return false; }

    @Override public AutoCloseable listen(String event, Runnable callback) {
        AutoCloseable closeable = VpRuntime.get().listen(event, callback);
        listeners.add(closeable);
        return closeable;
    }

    private boolean alive() {
        return !destroyed && activity != null
                && !activity.isFinishing() && !activity.isDestroyed();
    }

    /** 模块异步回调弹窗统一入口：页面已销毁不弹，show 竞态 BadToken 不崩。 */
    private void showSafe(AlertDialog.Builder builder) {
        if (!alive()) return;
        AlertDialog dialog;
        try {
            dialog = builder.create();
            if (!alive()) return;
            dialog.show();
        } catch (RuntimeException e) {
            return;
        }
        try {
            ThemeController.bindDialog(dialog);
        } catch (RuntimeException ignored) {
        }
    }

    @Override public boolean systemBars(int statusColor, int navigationColor, boolean darkIcons) {
        if (!alive() || activity.getWindow() == null) return false;
        activity.getWindow().setStatusBarColor(statusColor);
        activity.getWindow().setNavigationBarColor(navigationColor);
        return true;
    }

    @Override public PlayerSurface musicPlayer() { return PlayerSurface.NONE; }
    @Override public void message(String text) { Notify.show(text); }
    @Override public void image(String url, ImageView view) { ImgUtil.load("", url, view, true); }
    @Override public void artwork(String url, ImageView view) { ImgUtil.load("", url, view, false); }

    @Override public void style(View view) {
        if (view == null) return;
        ThemeController.bindTheme(view);
        DialogControlTheme.applyToTree(view, true);
    }

    @Override public PageWidgets widgets() { return new VpWidgets(activity, this); }

    @Override public VpnControl vpn() {
        return new VpnControl() {
            @Override public void start(android.os.Bundle options, Consumer<Boolean> callback) {
                if (callback != null) callback.accept(false);
            }
            @Override public void stop() {}
            @Override public boolean isRunning() { return false; }
        };
    }

    @Override public void launch(Intent intent, Consumer<ExternalResult> callback) {
        if (activity instanceof VpPageActivity page) page.launchExternal(intent, callback);
        else if (callback != null) callback.accept(new ExternalResult(Activity.RESULT_CANCELED, null));
    }

    @Override public void permissions(String[] names, Consumer<Map<String, Boolean>> callback) {
        if (activity instanceof VpPageActivity page) page.requestPermissions(names, callback);
        else if (callback != null) callback.accept(java.util.Collections.emptyMap());
    }

    @Override public boolean showDialog(String dialog) {
        if (detailBridge != null && detailBridge.showDialog(dialog)) return true;
        return VpDialogs.show(activity, dialog);
    }

    @Override public boolean showCategories(JSONArray types, int current, IntConsumer selected) {
        return VpDialogs.showCategories(activity, types, current, selected);
    }

    @Override public boolean showFilters(JSONArray filters, Map<String, String> current,
                                          BiConsumer<String, String> changed) {
        return VpDialogs.showFilters(activity, filters, current, changed);
    }

    @Override public void dialog(String title, View content, String confirmText, Runnable confirm) {
        if (!alive()) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(content);
        if (confirm != null) builder.setPositiveButton(confirmText == null ? "确定" : confirmText,
                (d, w) -> confirm.run());
        builder.setNegativeButton("关闭", null);
        showSafe(builder);
    }

    @Override public void actions(String title, String[] labels, android.graphics.drawable.Drawable[] icons,
                                   IntConsumer selected) {
        choose(title, labels, selected);
    }

    @Override public void choose(String title, String[] labels, IntConsumer selected) {
        if (!alive()) return;
        showSafe(new AlertDialog.Builder(activity)
                .setTitle(title)
                .setItems(labels, (d, which) -> { if (selected != null) selected.accept(which); }));
    }

    @Override public void requestDesktopShortcut() {
        Notify.show("请在扩展模块管理中添加桌面入口");
    }

    @Override public <T> void request(Callable<T> task, Consumer<T> success, Consumer<Throwable> failure) {
        scope.submitCallable(() -> {
            try {
                T result = task.call();
                if (!destroyed) App.post(() -> { if (!destroyed && success != null) success.accept(result); });
            } catch (Throwable e) {
                if (!destroyed) App.post(() -> { if (!destroyed && failure != null) failure.accept(e); });
            }
            return null;
        });
    }

    void searchByTitle(String title) {
        // 推荐卡点击按片名走宿主搜索：经站源搜索页入口（B9）不可直达时退回详情提示
        Notify.show(title);
        VpDialogs.search(activity, title);
    }
}
