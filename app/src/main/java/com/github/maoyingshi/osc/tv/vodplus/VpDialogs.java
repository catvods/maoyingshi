package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;

import androidx.appcompat.app.AlertDialog;

import com.fongmi.vodplus.module.HostDialog;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.utils.Notify;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;

/**
 * 宿主原生弹窗映射：能接的接宿主面板，接不了返回 false 让模块隐藏入口/提示。
 * 站源/配置类面板在 Flutter 壳里，模块页从原生 Activity 打开时以管理页与提示承接。
 */
public final class VpDialogs {

    private VpDialogs() {}

    /** 模块异步回调可能在 Activity 销毁后才调弹窗：已销毁一律不弹，避免 BadToken 崩溃。 */
    private static boolean alive(Activity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    private static boolean showSafe(Activity activity, AlertDialog.Builder builder) {
        if (!alive(activity)) return false;
        AlertDialog dialog;
        try {
            dialog = builder.create();
            if (!alive(activity)) return false;
            dialog.show();
        } catch (RuntimeException e) {
            return false;
        }
        try {
            ThemeController.bindDialog(dialog);
        } catch (RuntimeException ignored) {
        }
        return true;
    }

    public static boolean show(Activity activity, String dialog) {
        if (!alive(activity) || dialog == null) return false;
        switch (dialog) {
            case HostDialog.THEME:
            case HostDialog.THEME_EDITOR:
            case HostDialog.THEME_MARKET:
            case HostDialog.BOTTOM_NAVIGATION:
            case HostDialog.DEFAULT_PLAYER:
            case HostDialog.DEFAULT_SPEED:
                Notify.show("请在设置中调整");
                return true;
            case HostDialog.VOD_SITES:
            case HostDialog.VOD_SITE_SETTINGS:
            case HostDialog.VOD_CONFIG:
            case HostDialog.VOD_EDIT:
            case HostDialog.VOD_HISTORY:
            case HostDialog.VOD_ROUTES:
            case HostDialog.LIVE_SOURCES:
            case HostDialog.LIVE_CONFIG:
            case HostDialog.LIVE_EDIT:
            case HostDialog.LIVE_HISTORY:
            case HostDialog.WALL_CONFIG:
            case HostDialog.WALL_EDIT:
            case HostDialog.WALL_HISTORY:
            case HostDialog.OPEN_LINK:
            case HostDialog.REMOTE:
            case HostDialog.REMOTE_SETTINGS:
                return VpSiteDialog.show(activity, dialog);
            default:
                return false;
        }
    }

    public static boolean showCategories(Activity activity, JSONArray types, int current, IntConsumer selected) {
        if (!alive(activity) || types == null || types.length() == 0) return false;
        String[] labels = new String[types.length()];
        for (int i = 0; i < types.length(); i++) {
            JSONObject type = types.optJSONObject(i);
            labels[i] = type == null ? "" : type.optString("name", type.optString("type_name", ""));
        }
        return showSafe(activity, new AlertDialog.Builder(activity)
                .setTitle("分类")
                .setSingleChoiceItems(labels, current, (d, which) -> {
                    d.dismiss();
                    if (selected != null) selected.accept(which);
                }));
    }

    public static boolean showFilters(Activity activity, JSONArray filters, Map<String, String> current,
                                      BiConsumer<String, String> changed) {
        if (!alive(activity) || filters == null || filters.length() == 0) return false;
        // 逐组选择：点一组弹选项，选完回调
        List<String> groupNames = new ArrayList<>();
        for (int i = 0; i < filters.length(); i++) {
            JSONObject group = filters.optJSONObject(i);
            groupNames.add(group == null ? "" : group.optString("name", group.optString("key", "")));
        }
        return showSafe(activity, new AlertDialog.Builder(activity)
                .setTitle("筛选")
                .setItems(groupNames.toArray(new String[0]), (d, which) -> {
                    JSONObject group = filters.optJSONObject(which);
                    if (group == null) return;
                    JSONArray values = group.optJSONArray("value");
                    if (values == null) values = group.optJSONArray("values");
                    if (values == null) return;
                    String[] labels = new String[values.length()];
                    String[] vals = new String[values.length()];
                    for (int i = 0; i < values.length(); i++) {
                        JSONObject v = values.optJSONObject(i);
                        labels[i] = v == null ? values.optString(i, "") : v.optString("name", "");
                        vals[i] = v == null ? values.optString(i, "") : v.optString("value", v.optString("name", ""));
                    }
                    String key = group.optString("key", "");
                    showSafe(activity, new AlertDialog.Builder(activity)
                            .setTitle(group.optString("name", key))
                            .setItems(labels, (d2, w2) -> {
                                if (changed != null) changed.accept(key, vals[w2]);
                            }));
                }));
    }

    public static void search(Activity activity, String title) {
        if (!alive(activity) || title == null || title.isEmpty()) return;
        VpSearch.open(activity, title);
    }
}
