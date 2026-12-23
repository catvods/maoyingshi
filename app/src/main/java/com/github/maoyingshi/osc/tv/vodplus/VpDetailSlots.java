package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fongmi.vodplus.module.ModulePage;
import com.fongmi.vodplus.module.detail.DetailProvider;
import com.github.maoyingshi.osc.tv.bean.Vod;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.utils.Task;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 详情页模块槽位挂载：comment.actions 等按钮进动作行，
 * related.recommendations 推荐区插在动作行下方。无模块时零改动。
 */
public final class VpDetailSlots {

    private VpDetailSlots() {}

    public static void mount(Activity activity, ViewGroup actionRow, String siteKey, String vodId,
                             String title, String poster, Vod vod) {
        if (activity == null || actionRow == null) return;
        List<VpRuntime.Loaded> modules = VpRuntime.get().enabledModules();
        if (modules.isEmpty()) return;
        JSONObject selection = selection(siteKey, vodId, title, poster, vod);
        // 清掉上次挂载（详情刷新/换源）
        List<View> stale = new ArrayList<>();
        for (int i = 0; i < actionRow.getChildCount(); i++) {
            View child = actionRow.getChildAt(i);
            if ("vodplus-slot".equals(child.getTag())) stale.add(child);
        }
        for (View child : stale) actionRow.removeView(child);
        ViewGroup parent = actionRow.getParent() instanceof ViewGroup ? (ViewGroup) actionRow.getParent() : null;
        if (parent != null) {
            List<View> staleBlocks = new ArrayList<>();
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                if ("vodplus-block".equals(child.getTag())) staleBlocks.add(child);
            }
            for (View child : staleBlocks) parent.removeView(child);
        }
        ThemeTokens tokens = ThemeController.current();
        for (VpRuntime.Loaded loaded : modules) {
            for (VpManifest.DetailSlotDecl slot : loaded.record.manifest.detailSlots) {
                if (slot.position == null) continue;
                if (slot.position.endsWith(".actions") || "toolbar".equals(slot.position)
                        || "title".equals(slot.position)) {
                    TextView button = new TextView(activity);
                    button.setTag("vodplus-slot");
                    button.setText(slot.title == null || slot.title.isEmpty() ? loaded.record.manifest.name : slot.title);
                    button.setGravity(Gravity.CENTER);
                    button.setSingleLine(true);
                    int dp = com.fongmi.vodplus.module.ModuleUi.dp(activity, 1);
                    button.setPadding(14 * dp, 8 * dp, 14 * dp, 8 * dp);
                    button.setTextColor(tokens.colorOnSurface());
                    android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                    bg.setCornerRadius(999 * dp);
                    bg.setColor(tokens.colorSurfaceContainerHigh());
                    bg.setStroke(Math.max(1, dp), tokens.colorOutlineVariant());
                    button.setBackground(bg);
                    button.setElevation(3 * dp);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.setMargins(4 * dp, 4 * dp, 4 * dp, 4 * dp);
                    button.setLayoutParams(lp);
                    button.setOnClickListener(v -> openSlot(activity, loaded, slot, selection));
                    actionRow.addView(button);
                } else if ("related.recommendations".equals(slot.position) && parent != null) {
                    LinearLayout block = new LinearLayout(activity);
                    block.setTag("vodplus-block");
                    block.setOrientation(LinearLayout.VERTICAL);
                    int dp = com.fongmi.vodplus.module.ModuleUi.dp(activity, 1);
                    block.setPadding(16 * dp, 8 * dp, 16 * dp, 8 * dp);
                    TextView label = new TextView(activity);
                    label.setText(slot.title == null || slot.title.isEmpty() ? loaded.record.manifest.name : slot.title);
                    label.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    label.setTextColor(tokens.colorOnSurface());
                    block.addView(label);
                    int index = parent.indexOfChild(actionRow);
                    parent.addView(block, index + 1, new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    loadRecommendations(activity, loaded, slot, selection, block);
                }
            }
        }
    }

    private static void openSlot(Activity activity, VpRuntime.Loaded loaded,
                                 VpManifest.DetailSlotDecl slot, JSONObject selection) {
        VpPageActivity.start(activity, loaded.record.id, slot.route, "", true, selection);
    }

    private static void loadRecommendations(Activity activity, VpRuntime.Loaded loaded,
                                            VpManifest.DetailSlotDecl slot, JSONObject selection,
                                            LinearLayout block) {
        Task.execute(() -> {
            try {
                DetailProvider provider = loaded.entry == null ? null : loaded.entry.detail();
                if (provider == null) return;
                VpPageHost host = new VpPageHost(activity, loaded, "", selection, null, null);
                ModulePage page = provider.create(slot.position, new com.fongmi.vodplus.module.detail.DetailHost() {
                    @Override public org.json.JSONObject media() { return selection; }
                    @Override public org.json.JSONObject playback() { return new org.json.JSONObject(); }
                    @Override public void selectEpisode(int line, int episode) {}
                    @Override public void control(String action, long value) {}
                });
                if (page == null) return;
                View view = page.createView(host, null);
                if (view == null) return;
                com.github.maoyingshi.osc.tv.App.post(() -> {
                    if (view.getParent() instanceof ViewGroup p) p.removeView(view);
                    block.addView(view);
                });
            } catch (Throwable ignored) {}
        });
    }

    static JSONObject selection(String siteKey, String vodId, String title, String poster, Vod vod) {
        JSONObject o = new JSONObject();
        try {
            o.put("site", siteKey == null ? "" : siteKey);
            o.put("id", vodId == null ? "" : vodId);
            o.put("title", vod != null && vod.getName() != null ? vod.getName() : (title == null ? "" : title));
            o.put("poster", vod != null && vod.getPic() != null ? vod.getPic() : (poster == null ? "" : poster));
            if (vod != null) {
                o.put("year", vod.getYear() == null ? "" : vod.getYear());
                o.put("type", vod.getTypeName() == null ? "" : vod.getTypeName());
                JSONObject detail = new JSONObject();
                detail.put("director", vod.getDirector() == null ? "" : vod.getDirector());
                detail.put("actors", vod.getActor() == null ? "" : vod.getActor());
                detail.put("description", vod.getContent() == null ? "" : vod.getContent());
                o.put("detail", detail);
            }
        } catch (Exception ignored) {}
        return o;
    }

    /** 长按菜单：返回模块菜单项（标题→打开），供宿主长按菜单合并。 */
    public static List<String[]> menuItems(String position) {
        List<String[]> out = new ArrayList<>();
        for (VpRuntime.Loaded loaded : VpRuntime.get().enabledModules()) {
            for (VpManifest.MenuDecl menu : loaded.record.manifest.menus) {
                if (position.equals(menu.position)) {
                    out.add(new String[]{menu.title, loaded.record.id, menu.route});
                }
            }
        }
        return out;
    }

    public static void openMenu(Activity activity, String[] item, JSONObject selection) {
        VpPageActivity.start(activity, item[1], item[2], "", true, selection);
    }
}
