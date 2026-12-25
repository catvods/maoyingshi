package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;
import android.content.Intent;

import com.fongmi.vodplus.module.navigation.NavigationEntry;
import com.fongmi.vodplus.module.navigation.NavigationHost;
import com.github.maoyingshi.osc.tv.utils.Notify;

import java.util.ArrayList;
import java.util.List;

/** NavigationHost：host.* 固定入口 + 模块 tab 入口 + 默认首页（真接管见 C1）。 */
public final class VpNavigation implements NavigationHost {

    private static final String[][] HOST_ENTRIES = {
            {"host.home", "首页"}, {"host.vod", "点播"}, {"host.live", "直播"},
            {"host.search", "搜索"}, {"host.history", "历史"}, {"host.favorites", "收藏"},
            {"host.settings", "设置"}, {"host.modules", "扩展模块"}, {"host.files", "文件"},
            {"host.custom", "自定义"}, {"host.lab", "实验室"}, {"host.reset", "恢复官方首页"},
            {"host.exit", "退出"},
    };

    private final Activity activity;
    private final VpRuntime.Loaded loaded;

    VpNavigation(Activity activity, VpRuntime.Loaded loaded) {
        this.activity = activity;
        this.loaded = loaded;
    }

    @Override public List<NavigationEntry> entries() {
        List<NavigationEntry> out = new ArrayList<>();
        VpStore.Record home = VpRuntime.get().defaultHomeRecord();
        for (String[] host : HOST_ENTRIES) {
            out.add(new NavigationEntry(host[0], host[1], "", "",
                    "host.home".equals(host[0]) && home == null));
        }
        for (VpStore.Record record : VpRuntime.get().store().records()) {
            if (!record.enabled) continue;
            if (record.manifest.navigationRoute.isEmpty() && record.manifest.homeRoute.isEmpty()) continue;
            String id = record.manifest.navigation == null || record.manifest.navigation.isEmpty()
                    || "default".equals(record.manifest.navigation)
                    ? "module." + record.id : record.manifest.navigation;
            out.add(new NavigationEntry(id,
                    record.manifest.navigationTitle.isEmpty() ? record.manifest.name : record.manifest.navigationTitle,
                    record.id, record.manifest.icon, record.defaultHome));
        }
        return out;
    }

    @Override public void open(String entryId) {
        if (entryId == null) return;
        switch (entryId) {
            case "host.home":
            case "host.vod":
                openOfficialHome();
                return;
            case "host.reset":
                if (loaded != null) {
                    try { VpRuntime.get().store().setDefaultHome(loaded.record.id, false); }
                    catch (Exception ignored) {}
                }
                VpRuntime.get().fire("home");
                openOfficialHome();
                return;
            case "host.modules":
            case "host.lab":
                VpManagerActivity.start(activity);
                return;
            case "host.exit":
                activity.moveTaskToBack(true);
                return;
            case "host.live":
            case "host.search":
            case "host.history":
            case "host.favorites":
            case "host.settings":
            case "host.files":
            case "host.custom":
                openOfficialRoute(entryId.substring("host.".length()));
                return;
            default:
                break;
        }
        for (VpStore.Record record : VpRuntime.get().store().records()) {
            if (!record.enabled) continue;
            String id = record.manifest.navigation == null || record.manifest.navigation.isEmpty()
                    || "default".equals(record.manifest.navigation)
                    ? "module." + record.id : record.manifest.navigation;
            if (entryId.equals(id)) {
                String route = !record.manifest.navigationRoute.isEmpty()
                        ? record.manifest.navigationRoute : record.manifest.homeRoute;
                if (!route.isEmpty()) {
                    VpPageActivity.start(activity, record.id, route, "", false);
                    return;
                }
            }
        }
        Notify.show("导航入口不存在");
    }

    private void openOfficialHome() {
        try {
            Class<?> clazz = Class.forName(
                    "com.github.maoyingshi.osc.tv.flutter.C1ScreenActivity");
            Intent intent = new Intent(activity, clazz);
            intent.putExtra("b8_c1_route", "/home");
            intent.putExtra("vp_skip_home", true);
            activity.startActivity(intent);
        } catch (Throwable e) {
            Notify.show("无法打开官方首页");
        }
    }

    private void openOfficialRoute(String name) {
        try {
            Class<?> clazz = Class.forName(
                    "com.github.maoyingshi.osc.tv.flutter.C1ScreenActivity");
            Intent intent = new Intent(activity, clazz);
            intent.putExtra("b8_c1_route", "/" + name);
            intent.putExtra("vp_skip_home", true);
            activity.startActivity(intent);
        } catch (Throwable e) {
            openOfficialHome();
        }
    }

    @Override public void openLive(String group, String channel) {
        // 直播频道由官方直播页承接；频道定位参数透传路由。
        try {
            Class<?> clazz = Class.forName(
                    "com.github.maoyingshi.osc.tv.flutter.C1ScreenActivity");
            Intent intent = new Intent(activity, clazz);
            intent.putExtra("b8_c1_route", "/live");
            intent.putExtra("vp_skip_home", true);
            intent.putExtra("vp_live_group", group == null ? "" : group);
            intent.putExtra("vp_live_channel", channel == null ? "" : channel);
            activity.startActivity(intent);
        } catch (Throwable e) {
            Notify.show("请在直播页打开频道");
        }
    }

    @Override public void showAll() {
        VpManagerActivity.start(activity);
    }

    @Override public boolean isDefaultHome() {
        VpStore.Record record = VpRuntime.get().store().record(loaded.record.id);
        return record != null && record.defaultHome;
    }

    @Override public void setDefaultHome(boolean value) {
        if (value && loaded.record.manifest.homeRoute.isEmpty()) {
            Notify.show("该模块没有声明首页");
            return;
        }
        try {
            VpRuntime.get().store().setDefaultHome(loaded.record.id, value);
            if (value) VpRuntime.get().enforceSkinExclusive(loaded.record.id);
        } catch (Exception ignored) {}
        VpRuntime.get().fire("navigation");
        VpRuntime.get().fire("home");
    }
}
