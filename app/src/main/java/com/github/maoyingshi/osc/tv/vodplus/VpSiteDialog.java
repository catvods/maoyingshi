package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;

import androidx.appcompat.app.AlertDialog;

import com.fongmi.vodplus.module.HostDialog;
import com.github.maoyingshi.osc.tv.api.config.VodConfig;
import com.github.maoyingshi.osc.tv.bean.Site;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.utils.Notify;

import java.util.ArrayList;
import java.util.List;

/** 站源类宿主弹窗：站源切换真接 VodConfig；配置类引导回设置。 */
public final class VpSiteDialog {

    private VpSiteDialog() {}

    public static boolean show(Activity activity, String dialog) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
        if (HostDialog.VOD_SITES.equals(dialog)) {
            List<Site> sites = new ArrayList<>();
            for (Site site : VodConfig.get().getSites()) if (!site.isHide()) sites.add(site);
            if (sites.isEmpty()) {
                Notify.show("还没有站源，请先添加配置");
                return true;
            }
            String[] labels = new String[sites.size()];
            int current = 0;
            Site home = VodConfig.get().getHome();
            for (int i = 0; i < sites.size(); i++) {
                labels[i] = sites.get(i).getDisplayName();
                if (home != null && sites.get(i).getKey().equals(home.getKey())) current = i;
            }
            AlertDialog alert;
            try {
                alert = new AlertDialog.Builder(activity)
                        .setTitle("切换站源")
                        .setSingleChoiceItems(labels, current, (d, which) -> {
                            VodConfig.get().setHome(sites.get(which));
                            VpRuntime.get().fire("site");
                            d.dismiss();
                        })
                        .create();
                if (activity.isFinishing() || activity.isDestroyed()) return false;
                alert.show();
            } catch (RuntimeException e) {
                return false;
            }
            try {
                ThemeController.bindDialog(alert);
            } catch (RuntimeException ignored) {
            }
            return true;
        }
        Notify.show("请在设置中管理配置");
        return true;
    }
}
