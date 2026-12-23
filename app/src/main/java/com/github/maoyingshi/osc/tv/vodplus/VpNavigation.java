package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;

import com.fongmi.vodplus.module.ModuleTab;
import com.fongmi.vodplus.module.navigation.NavigationEntry;
import com.fongmi.vodplus.module.navigation.NavigationHost;
import com.github.maoyingshi.osc.tv.utils.Notify;

import java.util.ArrayList;
import java.util.List;

/** NavigationHost：底栏条目读写以 registry defaultHome 承接；完整底栏接线见报告。 */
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
            out.add(new NavigationEntry(record.manifest.navigation, record.id,
                    record.manifest.navigationTitle, record.manifest.navigationRoute,
                    record.manifest.navigationDefaultHome, record.defaultHome));
        }
        return out;
    }

    @Override public void setEntries(List<NavigationEntry> entries) {
        if (entries == null) return;
        for (NavigationEntry entry : entries) {
            if (entry.moduleId() != null) {
                VpRuntime.get().store().setDefaultHome(entry.moduleId(), entry.defaultHome());
            }
        }
        VpRuntime.get().fire("navigation");
    }

    @Override public void setDefaultHome(String moduleId, boolean value) {
        VpRuntime.get().store().setDefaultHome(moduleId, value);
        VpRuntime.get().fire("navigation");
        VpRuntime.get().fire("home");
    }

    @Override public void open(String moduleId, String route) {
        VpPageActivity.start(activity, moduleId, route, "", false);
    }

    @Override public void openTab(ModuleTab tab) {
        if (tab == null) return;
        VpPageActivity.start(activity, loaded.record.id, tab.route(), "", false);
    }

    @Override public void openRoute(String route) {
        if (route == null) return;
        if (route.startsWith("/")) {
            Notify.show("请在应用内打开该页面");
            return;
        }
        VpPageActivity.start(activity, loaded.record.id, route, "", false);
    }
}
