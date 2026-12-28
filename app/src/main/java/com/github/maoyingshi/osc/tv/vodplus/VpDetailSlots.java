package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fongmi.vodplus.module.ModulePage;
import com.fongmi.vodplus.module.PageProvider;
import com.fongmi.vodplus.module.detail.DetailHost;
import com.fongmi.vodplus.module.detail.DetailProvider;
import com.github.maoyingshi.osc.tv.bean.Vod;
import com.github.maoyingshi.osc.tv.player.PlayerManager;
import com.github.maoyingshi.osc.tv.server.Server;
import com.github.maoyingshi.osc.tv.service.PlaybackService;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 详情页模块槽位挂载：*.actions 等按钮进动作行，其余槽位（推荐区等）
 * 作为内嵌块插在动作行下方。内嵌页走 DetailProvider.create(route, host)，
 * route 是清单声明的路由（不是 position）；playback/control/selectEpisode
 * 经 PlaybackBridge 接宿主真实播放器，页面 attach 后调 onVisible、
 * 摘除时调 onHidden/destroy。无模块时零改动。
 */
public final class VpDetailSlots {

    /** 宿主播放桥：详情页把真实播放状态与控制动作交给内嵌模块页。 */
    public interface PlaybackBridge {
        JSONObject playback();

        void control(String action, long value);

        void selectEpisode(int line, int episode);

        /** 预告片原地换源：当前详情播放器接手返回 true。 */
        default boolean playTrailer(String url, String title) { return false; }
    }

    private static final class Mounted {
        final ModulePage page;
        final VpPageHost host;
        boolean visible;
        boolean destroyed;

        Mounted(ModulePage page, VpPageHost host) {
            this.page = page;
            this.host = host;
        }
    }

    // 内嵌块 View -> 已挂载页面（摘除时收生命周期）；actionRow -> 上次挂载签名（防重复重挂）
    private static final Map<View, Mounted> MOUNTED = new WeakHashMap<>();
    private static final Map<View, String> LAST_MOUNT = new WeakHashMap<>();

    private VpDetailSlots() {}

    public static void mount(Activity activity, ViewGroup actionRow, String siteKey, String vodId,
                             String title, String poster, Vod vod) {
        mount(activity, actionRow, siteKey, vodId, title, poster, vod, null);
    }

    public static void mount(Activity activity, ViewGroup actionRow, String siteKey, String vodId,
                             String title, String poster, Vod vod, PlaybackBridge bridge) {
        if (activity == null || actionRow == null) return;
        List<VpRuntime.Loaded> modules = VpRuntime.get().enabledModules();
        JSONObject selection = selection(siteKey, vodId, title, poster, vod);
        // 同一详情重复 mount（刷新/富集回调）且选择未变时不重建内嵌页，
        // 免得打断模块页的轮询状态（如片头已跳标记）。
        String signature = (siteKey == null ? "" : siteKey) + "|" + selection;
        synchronized (LAST_MOUNT) {
            if (signature.equals(LAST_MOUNT.get(actionRow)) && hasMounted(actionRow)) return;
            LAST_MOUNT.put(actionRow, signature);
        }
        // 清掉上次挂载（详情刷新/换源），内嵌页先收生命周期再摘除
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
            for (View child : staleBlocks) {
                destroyMounted(child);
                parent.removeView(child);
            }
        }
        if (modules.isEmpty()) return;
        ThemeTokens tokens = ThemeController.current();
        int blockIndex = parent == null ? -1 : parent.indexOfChild(actionRow) + 1;
        for (VpRuntime.Loaded loaded : modules) {
            List<VpManifest.DetailSlotDecl> slots = new ArrayList<>(loaded.record.manifest.detailSlots);
            slots.sort(Comparator.comparingInt(slot -> slot.order));
            for (VpManifest.DetailSlotDecl slot : slots) {
                if (slot.position == null || slot.route == null || slot.route.isEmpty()) continue;
                if (slot.site != null && !slot.site.isEmpty() && !slot.site.equals(siteKey)) continue;
                if (slot.homeOnly && !loaded.record.defaultHome) continue;
                if ("detail.content".equals(slot.position)) continue;
                java.util.Set<String> modes = slot.presentations;
                boolean inlineOnly = modes != null && modes.size() == 1 && modes.contains("inline");
                boolean sheetOrPage = modes != null && (modes.contains("sheet") || modes.contains("page"));
                if (!inlineOnly && (sheetOrPage || slot.position.endsWith(".actions")
                        || "toolbar".equals(slot.position) || "title".equals(slot.position))) {
                    TextView button = new TextView(activity);
                    button.setTag("vodplus-slot");
                    button.setText(slot.title == null || slot.title.isEmpty() ? loaded.record.manifest.name : slot.title);
                    button.setGravity(Gravity.CENTER);
                    button.setSingleLine(true);
                    int dp = com.fongmi.vodplus.module.ModuleUi.dp(activity, 1);
                    button.setPadding(14 * dp, 8 * dp, 14 * dp, 8 * dp);
                    button.setTextColor(tokens.colorOnSurface());
                    // 与详情次操作同款玻璃浮雕格（顶高光/底暗边+柔影），
                    // 不再是平胶囊贴在操作行里。
                    button.setBackground(new com.github.maoyingshi.osc.tv.ui.helper.EmbossDrawable(
                            tokens.colorSurfaceContainerHigh(),
                            tokens.colorOutlineVariant(),
                            Math.max(1, dp), 14 * dp, false,
                            activity.getResources().getDisplayMetrics().density));
                    button.setElevation(3 * dp);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.setMargins(4 * dp, 4 * dp, 4 * dp, 4 * dp);
                    button.setLayoutParams(lp);
                    button.setOnClickListener(v -> openSlot(activity, loaded, slot, selection));
                    actionRow.addView(button);
                } else if (parent != null) {
                    // 推荐区及其余内嵌槽位（title.after/episodes.before/after/
                    // description.after/detail.bottom/related.tabs 等）统一作为
                    // 块挂在动作行下方，不再静默丢弃未识别的 position。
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
                    parent.addView(block, blockIndex++, new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    if ("related.tabs".equals(slot.position) || "related.actions".equals(slot.position)) {
                        // related.tabs/actions：点击才加载内嵌页（懒挂载）。
                        label.setOnClickListener(v -> {
                            label.setOnClickListener(null);
                            mountEmbedded(activity, loaded, slot, selection, bridge, block);
                        });
                    } else {
                        mountEmbedded(activity, loaded, slot, selection, bridge, block);
                    }
                }
            }
        }
    }

    private static boolean hasMounted(ViewGroup actionRow) {
        for (int i = 0; i < actionRow.getChildCount(); i++) {
            if ("vodplus-slot".equals(actionRow.getChildAt(i).getTag())) return true;
        }
        ViewGroup parent = actionRow.getParent() instanceof ViewGroup ? (ViewGroup) actionRow.getParent() : null;
        if (parent != null) {
            for (int i = 0; i < parent.getChildCount(); i++) {
                if ("vodplus-block".equals(parent.getChildAt(i).getTag())) return true;
            }
        }
        return false;
    }

    private static void openSlot(Activity activity, VpRuntime.Loaded loaded,
                                 VpManifest.DetailSlotDecl slot, JSONObject selection) {
        boolean sheet;
        if (slot.presentations != null) {
            sheet = slot.presentations.contains("sheet");
        } else {
            sheet = opensAsSheet(loaded, slot.route)
                    || "comment.actions".equals(slot.position);
        }
        VpPageActivity.start(activity, loaded.record.id, slot.route, "", sheet, selection);
    }

    /** 页面形态以模块声明为准：opensAsSheet(route) 或清单 compactSheets。 */
    public static boolean opensAsSheet(VpRuntime.Loaded loaded, String route) {
        try {
            PageProvider pages = loaded.entry == null ? null : loaded.entry.pages();
            if (pages != null && pages.opensAsSheet(route)) return true;
        } catch (Throwable ignored) {}
        return loaded.record.manifest.compactSheets.contains(route);
    }

    private static void mountEmbedded(Activity activity, VpRuntime.Loaded loaded,
                                      VpManifest.DetailSlotDecl slot, JSONObject selection,
                                      PlaybackBridge bridge, LinearLayout block) {
        // create/createView 必须在 UI 线程（模块页在这里建 View）。
        try {
            if (loaded.entry == null) return;
            VpPageHost host = new VpPageHost(activity, loaded, "", selection, null,
                    bridge == null ? null : new VpPageHost.DetailBridge() {
                        @Override public boolean showDialog(String dialog) { return false; }
                        @Override public boolean playTrailer(String url, String title) {
                            return bridge.playTrailer(url, title);
                        }
                    });
            host.inlineSlot = true;
            ModulePage page;
            if (slot.presentations != null) {
                PageProvider pages = loaded.entry.pages();
                if (pages == null) { host.destroy(); return; }
                page = pages.create(slot.route, "");
            } else {
                DetailProvider provider = loaded.entry.detail();
                if (provider == null) { host.destroy(); return; }
                page = provider.create(slot.route, detailHost(activity, host, selection, bridge));
            }
            if (page == null) {
                host.destroy();
                return;
            }
            View view = page.createView(host, null);
            if (view == null) {
                try { page.destroy(); } catch (Throwable ignored) {}
                host.destroy();
                return;
            }
            if (view.getParent() instanceof ViewGroup p) p.removeView(view);
            block.addView(view);
            Mounted mounted = new Mounted(page, host);
            synchronized (MOUNTED) { MOUNTED.put(block, mounted); }
            block.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) { setVisible(mounted, true); }
                @Override public void onViewDetachedFromWindow(View v) { setVisible(mounted, false); }
            });
            if (block.isAttachedToWindow()) setVisible(mounted, true);
        } catch (Throwable ignored) {}
    }

    private static void setVisible(Mounted mounted, boolean visible) {
        if (mounted.destroyed || mounted.visible == visible) return;
        mounted.visible = visible;
        try {
            if (visible) mounted.page.onVisible();
            else mounted.page.onHidden();
        } catch (Throwable ignored) {}
    }

    private static void destroyMounted(View block) {
        Mounted mounted;
        synchronized (MOUNTED) { mounted = MOUNTED.remove(block); }
        if (mounted == null || mounted.destroyed) return;
        setVisible(mounted, false);
        mounted.destroyed = true;
        try { mounted.page.destroy(); } catch (Throwable ignored) {}
        mounted.host.destroy();
    }

    /** DetailHost：media=详情选择，playback/control/selectEpisode 走桥或全局播放器兜底。 */
    static DetailHost detailHost(JSONObject selection, PlaybackBridge bridge) {
        return detailHost(null, null, selection, bridge);
    }

    static DetailHost detailHost(Activity activity, VpPageHost parent,
                                 JSONObject selection, PlaybackBridge bridge) {
        return new DetailHost() {
            @Override public com.fongmi.vodplus.module.slot.SlotHost slots() {
                if (activity == null || parent == null) return null;
                java.util.Set<String> path = new java.util.LinkedHashSet<>(parent.slotPath);
                path.add(parent.loaded.record.id);
                VpSlotSession session = new VpSlotSession(activity, parent, path, selection, this);
                return session;
            }
            @Override public JSONObject media() { return selection; }

            @Override public JSONObject playback() {
                if (bridge != null) {
                    try {
                        JSONObject state = bridge.playback();
                        if (state != null) return state;
                    } catch (Throwable ignored) {}
                }
                return globalPlayback();
            }

            @Override public void selectEpisode(int line, int episode) {
                if (bridge == null) return;
                try { bridge.selectEpisode(line, episode); } catch (Throwable ignored) {}
            }

            @Override public void control(String action, long value) {
                if (bridge != null) {
                    try { bridge.control(action, value); } catch (Throwable ignored) {}
                    return;
                }
                globalControl(action, value);
            }
        };
    }

    private static PlayerManager globalPlayer() {
        try {
            PlaybackService service = Server.get().getService();
            PlayerManager player = service == null ? null : service.player();
            return player == null || player.isReleased() ? null : player;
        } catch (Throwable e) {
            return null;
        }
    }

    private static JSONObject globalPlayback() {
        JSONObject state = new JSONObject();
        try {
            PlayerManager player = globalPlayer();
            boolean ready = player != null && !player.isEmpty();
            state.put("playing", ready && player.isPlaying());
            state.put("position", ready ? Math.max(0, player.getPosition()) : 0);
            state.put("duration", ready ? Math.max(0, player.getDuration()) : 0);
            state.put("episode", -1);
        } catch (Exception ignored) {}
        return state;
    }

    private static void globalControl(String action, long value) {
        PlayerManager player = globalPlayer();
        if (player == null || player.isEmpty() || action == null) return;
        try {
            switch (action) {
                case "seek" -> player.seekTo(Math.max(0, value));
                case "play" -> player.play();
                case "pause" -> player.pause();
                default -> { /* next/prev 需详情页桥接，全局兜底不猜 */ }
            }
        } catch (Throwable ignored) {}
    }

    static JSONObject selection(String siteKey, String vodId, String title, String poster, Vod vod) {
        JSONObject o = new JSONObject();
        try {
            String name = vod != null && vod.getName() != null && !vod.getName().isEmpty()
                    ? vod.getName() : (title == null ? "" : title);
            String pic = vod != null && vod.getPic() != null && !vod.getPic().isEmpty()
                    ? vod.getPic() : (poster == null ? "" : poster);
            o.put("site", siteKey == null ? "" : siteKey);
            o.put("id", vodId == null ? "" : vodId);
            o.put("vod_id", vodId == null ? "" : vodId);
            putAliases(o, name, pic, vod);
            JSONObject detail = new JSONObject();
            putAliases(detail, name, pic, vod);
            o.put("detail", detail);
        } catch (Exception ignored) {}
        return o;
    }

    /** 顶层与 detail 内都放全字段别名，模块按任一常见键名都能读到。 */
    private static void putAliases(JSONObject o, String name, String pic, Vod vod) throws Exception {
        o.put("title", name);
        o.put("vod_name", name);
        o.put("name", name);
        o.put("poster", pic);
        o.put("vod_pic", pic);
        o.put("pic", pic);
        if (vod == null) return;
        String year = vod.getYear() == null ? "" : vod.getYear();
        String area = vod.getArea() == null ? "" : vod.getArea();
        String type = vod.getTypeName() == null ? "" : vod.getTypeName();
        String remarks = vod.getRemarks() == null ? "" : vod.getRemarks();
        String director = vod.getDirector() == null ? "" : vod.getDirector();
        String actor = vod.getActor() == null ? "" : vod.getActor();
        String content = vod.getContent() == null ? "" : vod.getContent();
        o.put("year", year);
        o.put("vod_year", year);
        o.put("area", area);
        o.put("vod_area", area);
        o.put("type", type);
        o.put("type_name", type);
        o.put("vod_type", type);
        o.put("vod_class", type);
        o.put("class", type);
        o.put("remarks", remarks);
        o.put("vod_remarks", remarks);
        o.put("director", director);
        o.put("vod_director", director);
        o.put("actor", actor);
        o.put("actors", actor);
        o.put("vod_actor", actor);
        o.put("content", content);
        o.put("description", content);
        o.put("vod_content", content);
        o.put("vod_blurb", content);
    }

    /** 长按菜单：返回模块菜单项（标题→打开），供宿主长按菜单合并。 */
    public static List<String[]> menuItems(String position) {
        List<String[]> out = new ArrayList<>();
        List<VpManifest.MenuDecl> decls = new ArrayList<>();
        List<VpRuntime.Loaded> owners = new ArrayList<>();
        for (VpRuntime.Loaded loaded : VpRuntime.get().enabledModules()) {
            for (VpManifest.MenuDecl menu : loaded.record.manifest.menus) {
                if (position.equals(menu.position)) { decls.add(menu); owners.add(loaded); }
            }
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < decls.size(); i++) order.add(i);
        order.sort(java.util.Comparator.comparingInt(i -> decls.get(i).order));
        for (int i : order) {
            VpManifest.MenuDecl menu = decls.get(i);
            String title = menu.title == null || menu.title.isEmpty()
                    ? owners.get(i).record.manifest.name : menu.title;
            out.add(new String[]{title, owners.get(i).record.id, menu.route});
        }
        return out;
    }

    /** 长按菜单弹窗：无模块菜单返回 false，宿主保留原长按行为。 */
    public static boolean showMenu(Activity activity, String position, JSONObject selection) {
        List<String[]> items = menuItems(position);
        if (items.isEmpty() || activity == null) return false;
        String[] titles = new String[items.size()];
        for (int i = 0; i < items.size(); i++) titles[i] = items.get(i)[0];
        new androidx.appcompat.app.AlertDialog.Builder(activity)
                .setItems(titles, (dialog, which) -> openMenu(activity, items.get(which), selection))
                .show();
        return true;
    }

    public static void openMenu(Activity activity, String[] item, JSONObject selection) {
        VpRuntime.Loaded loaded = VpRuntime.get().loaded(item[1]);
        boolean sheet = loaded == null || opensAsSheet(loaded, item[2]);
        VpPageActivity.start(activity, item[1], item[2], "", sheet, selection);
    }
}
