package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;

import com.fongmi.vodplus.module.navigation.NavigationEntry;
import com.fongmi.vodplus.module.navigation.NavigationHost;
import com.github.maoyingshi.osc.tv.utils.Notify;

import java.util.ArrayList;
import java.util.List;

/** NavigationHost：模块导航条目与默认首页标记（registry defaultHome）。 */
public final class VpNavigation implements NavigationHost {

    private final Activity activity;
    private final VpRuntime.Loaded loaded;

    VpNavigation(Activity activity, VpRuntime.Loaded loaded) {
        this.activity = activity;
        this.loaded = loaded;
    }

    @Override public List<NavigationEntry> entries() {
        List<NavigationEntry> out = new ArrayList<>();
        for (VpStore.Record record : VpRuntime.get().store().records()) {
            if (record.manifest.navigationRoute.isEmpty()) continue;
            out.add(new NavigationEntry(record.manifest.navigation,
                    record.manifest.navigationTitle.isEmpty() ? record.manifest.name : record.manifest.navigationTitle,
                    record.id, record.manifest.icon, record.defaultHome));
        }
        return out;
    }

    @Override public void open(String entryId) {
        for (VpStore.Record record : VpRuntime.get().store().records()) {
            if (entryId != null && entryId.equals(record.manifest.navigation)
                    && !record.manifest.navigationRoute.isEmpty()) {
                VpPageActivity.start(activity, record.id, record.manifest.navigationRoute, "", false);
                return;
            }
        }
        Notify.show("导航入口不存在");
    }

    @Override public void openLive(String group, String channel) {
        Notify.show("请在直播页打开频道");
    }

    @Override public void showAll() {
        VpManagerActivity.start(activity);
    }

    @Override public boolean isDefaultHome() {
        VpStore.Record record = VpRuntime.get().store().record(loaded.record.id);
        return record != null && record.defaultHome;
    }

    @Override public void setDefaultHome(boolean value) {
        try { VpRuntime.get().store().setDefaultHome(loaded.record.id, value); } catch (Exception ignored) {}
        VpRuntime.get().fire("navigation");
        VpRuntime.get().fire("home");
    }
}
