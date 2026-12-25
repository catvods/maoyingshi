package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.fongmi.vodplus.module.ModulePage;
import com.fongmi.vodplus.module.PageProvider;
import com.fongmi.vodplus.module.detail.DetailHost;
import com.fongmi.vodplus.module.detail.DetailProvider;
import com.fongmi.vodplus.module.slot.SlotHost;
import com.fongmi.vodplus.module.slot.SlotInfo;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * SDK 12 跨模块插槽会话（PageHost.slots / DetailHost.slots）。
 * 按启用状态、site、homeOnly、祖先路径与呈现方式筛选已声明 detailSlots；
 * 查询不创建提供方，open/mount 才加载。显式 presentations 的路由走
 * PageProvider.create，旧声明走 DetailProvider（comment.actions 默认 sheet，
 * 其余默认 inline）。移植自 vodplus-host-integration porting/ModuleSlot*。
 */
final class VpSlotSession implements SlotHost {

    private static final Pattern CUSTOM =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{1,95}:[A-Za-z][A-Za-z0-9._-]{0,63}");
    private static final int MAX_DEPTH = 3;

    static final class Item {
        final VpRuntime.Loaded loaded;
        final VpManifest.DetailSlotDecl decl;
        final SlotInfo info;
        final boolean legacyDetail;

        Item(VpRuntime.Loaded loaded, VpManifest.DetailSlotDecl decl, SlotInfo info, boolean legacy) {
            this.loaded = loaded;
            this.decl = decl;
            this.info = info;
            this.legacyDetail = legacy;
        }
    }

    private final Activity activity;
    private final VpPageHost parent;
    private final Set<String> path;
    private final DetailHost detail;
    private final JSONObject selection;
    private final String site;
    private final List<Mount> mounts = new ArrayList<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private final AutoCloseable moduleListener;
    private List<Item> items;
    private boolean closed;

    VpSlotSession(Activity activity, VpPageHost parent, Set<String> path,
                  JSONObject media, DetailHost detail) {
        this.activity = activity;
        this.parent = parent;
        this.path = new LinkedHashSet<>(path);
        this.detail = detail;
        this.site = media == null ? "" : media.optString("site", "");
        // 只传展示字段与显式 slotData，不把播放地址/凭据交给其他模块。
        JSONObject copy = new JSONObject();
        try {
            if (media != null) {
                String[] keys = {"site", "id", "title", "poster", "year", "type", "director",
                        "actors", "doubanId", "description", "slotData"};
                for (String key : keys) if (media.has(key)) copy.put(key, media.get(key));
            }
            copy.put("detail", detail != null);
        } catch (Exception ignored) {}
        if (copy.toString().length() > 65536) {
            throw new IllegalArgumentException("插槽参数超过 65536 字符");
        }
        this.selection = copy;
        this.items = find();
        this.moduleListener = VpRuntime.get().listen("modules", this::refresh);
    }

    private boolean alive() { return !closed && parent != null && !parent.isDestroyed(); }

    private List<Item> find() {
        List<Item> found = new ArrayList<>();
        if (path.size() > MAX_DEPTH) return found;
        for (VpRuntime.Loaded loaded : VpRuntime.get().enabledModules()) {
            VpManifest manifest = loaded.record.manifest;
            if (manifest.sdk < 10 || manifest.entry.isEmpty()) continue;
            if (path.contains(manifest.id)) continue;
            if (loaded.entry == null) continue;
            for (VpManifest.DetailSlotDecl decl : manifest.detailSlots) {
                if (decl.position == null || decl.position.isEmpty()) continue;
                if ("detail.content".equals(decl.position)) continue;
                boolean custom = CUSTOM.matcher(decl.position).matches();
                if (custom && manifest.sdk < 12) continue;
                if (!custom && site.isEmpty() && detail == null
                        && !selection.has("slotData")) {
                    // 无影片上下文时标准位置不可用，自定义位置仍可查询。
                    continue;
                }
                if (decl.site != null && !decl.site.isEmpty() && !decl.site.equals(site)) continue;
                if (decl.homeOnly && !loaded.record.defaultHome) continue;
                Set<String> allowed = decl.presentations;
                boolean legacy = allowed == null;
                if (legacy) {
                    if (custom) continue;
                    allowed = new LinkedHashSet<>();
                    allowed.add("comment.actions".equals(decl.position) ? SlotInfo.SHEET : SlotInfo.INLINE);
                }
                if (allowed.isEmpty()) continue;
                SlotInfo info = new SlotInfo(manifest.id, manifest.name, decl.position, decl.route,
                        decl.title == null || decl.title.isEmpty() ? manifest.name : decl.title,
                        decl.order, allowed);
                found.add(new Item(loaded, decl, info, legacy));
            }
        }
        found.sort(Comparator.comparingInt((Item i) -> i.info.order)
                .thenComparing(i -> i.info.moduleId).thenComparing(i -> i.info.route));
        return found;
    }

    private Item resolve(SlotInfo info) {
        if (!alive() || info == null) return null;
        for (Item item : items) if (item.info == info) return item;
        return null;
    }

    @Override public List<SlotInfo> list(String position) {
        List<SlotInfo> out = new ArrayList<>();
        if (alive()) {
            for (Item item : items) {
                if (position == null || position.isEmpty() || position.equals(item.info.position)) {
                    out.add(item.info);
                }
            }
        }
        return java.util.Collections.unmodifiableList(out);
    }

    @Override public boolean open(SlotInfo info, String mode) {
        Item item = resolve(info);
        if (item == null || !info.supports(mode)) return false;
        if (SlotInfo.SHEET.equals(mode)) {
            VpPageActivity.start(activity, info.moduleId, info.route, "", true, selection);
            return true;
        }
        if (SlotInfo.PAGE.equals(mode)) {
            VpPageActivity.start(activity, info.moduleId, info.route, "", false, selection);
            return true;
        }
        return false;
    }

    @Override public Binding mount(SlotInfo info, ViewGroup target) {
        Item item = resolve(info);
        if (item == null || !info.supports(SlotInfo.INLINE) || target == null) return () -> {};
        return bind(new Mount(info.position, info, target));
    }

    @Override public Binding mount(String position, ViewGroup target) {
        if (!alive() || position == null || position.isEmpty() || target == null) return () -> {};
        return bind(new Mount(position, null, target));
    }

    private Binding bind(Mount mount) {
        for (Mount previous : new ArrayList<>(mounts)) {
            if (previous.target == mount.target && previous.position.equals(mount.position)
                    && (previous.single == null || mount.single == null
                    || (previous.single.moduleId.equals(mount.single.moduleId)
                    && previous.single.route.equals(mount.single.route)))) {
                previous.close();
            }
        }
        mounts.add(mount);
        mount.rebuild();
        return mount;
    }

    @Override public Binding onChanged(Runnable listener) {
        if (!closed && listener != null) listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void refresh() {
        if (!alive()) return;
        List<Item> next = find();
        boolean same = next.size() == items.size();
        if (same) {
            for (int i = 0; i < next.size(); i++) {
                if (next.get(i).loaded != items.get(i).loaded
                        || !next.get(i).info.route.equals(items.get(i).info.route)
                        || !next.get(i).info.position.equals(items.get(i).info.position)) {
                    same = false;
                    break;
                }
            }
        }
        if (same) return;
        items = next;
        for (Mount mount : new ArrayList<>(mounts)) mount.rebuild();
        for (Runnable listener : new ArrayList<>(listeners)) {
            try { listener.run(); } catch (Throwable ignored) {}
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        try { moduleListener.close(); } catch (Exception ignored) {}
        for (Mount mount : new ArrayList<>(mounts)) mount.close();
        mounts.clear();
        listeners.clear();
        items = new ArrayList<>();
        if (parent != null) parent.releaseSlots(this);
    }

    private final class Mount implements Binding {
        final String position;
        final SlotInfo single;
        final ViewGroup target;
        final List<Child> children = new ArrayList<>();

        Mount(String position, SlotInfo single, ViewGroup target) {
            this.position = position;
            this.single = single;
            this.target = target;
        }

        void rebuild() {
            clear();
            for (Item item : items) {
                if (!item.info.position.equals(position)) continue;
                if (!item.info.supports(SlotInfo.INLINE)) continue;
                if (single != null && (!single.moduleId.equals(item.info.moduleId)
                        || !single.route.equals(item.info.route))) continue;
                Child child = new Child(item);
                children.add(child);
                child.attach(target);
            }
        }

        void clear() {
            for (Child child : new ArrayList<>(children)) child.close();
            children.clear();
        }

        @Override public void close() { mounts.remove(this); clear(); }
    }

    /** 单个内嵌提供方页：随父页与容器显隐，销毁时收生命周期。 */
    private final class Child implements View.OnAttachStateChangeListener {
        final Item item;
        final FrameLayout frame;
        ModulePage page;
        VpPageHost host;
        boolean closedChild;
        boolean shown;

        Child(Item item) {
            this.item = item;
            this.frame = new FrameLayout(activity);
            frame.addOnAttachStateChangeListener(this);
        }

        void attach(ViewGroup target) {
            try {
                Set<String> childPath = new LinkedHashSet<>(path);
                childPath.add(parent.loaded.record.id);
                host = new VpPageHost(activity, item.loaded, "", selection, null, null);
                host.slotPath = childPath;
                host.inlineSlot = true;
                if (item.legacyDetail) {
                    DetailProvider provider = item.loaded.entry.detail();
                    if (provider == null) { close(); return; }
                    page = provider.create(item.info.route, detailHost());
                } else {
                    PageProvider pages = item.loaded.entry.pages();
                    if (pages == null) { close(); return; }
                    page = pages.create(item.info.route, "");
                }
                if (page == null) { close(); return; }
                View view = page.createView(host, null);
                if (view == null) { close(); return; }
                if (view.getParent() instanceof ViewGroup p) p.removeView(view);
                frame.addView(view, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                target.addView(frame, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                if (frame.isAttachedToWindow()) show(true);
            } catch (Throwable error) {
                close();
            }
        }

        private DetailHost detailHost() {
            return new DetailHost() {
                @Override public JSONObject media() {
                    return detail != null ? detail.media() : selection;
                }
                @Override public JSONObject playback() {
                    return detail != null ? detail.playback() : new JSONObject();
                }
                @Override public SlotHost slots() {
                    Set<String> childPath = new LinkedHashSet<>(path);
                    childPath.add(parent.loaded.record.id);
                    childPath.add(item.loaded.record.id);
                    return new VpSlotSession(activity, host, childPath, selection, detail);
                }
                @Override public void selectEpisode(int line, int episode) {
                    if (detail != null && shown) detail.selectEpisode(line, episode);
                }
                @Override public void control(String action, long value) {
                    if (detail != null && shown) detail.control(action, value);
                }
            };
        }

        @Override public void onViewAttachedToWindow(View v) { show(true); }
        @Override public void onViewDetachedFromWindow(View v) { show(false); }

        void show(boolean visible) {
            if (closedChild || page == null || shown == visible) return;
            shown = visible;
            try {
                if (visible) page.onVisible(); else page.onHidden();
            } catch (Throwable ignored) {}
        }

        void close() {
            if (closedChild) return;
            closedChild = true;
            show(false);
            if (page != null) { try { page.destroy(); } catch (Throwable ignored) {} }
            if (host != null) host.destroy();
            frame.removeOnAttachStateChangeListener(this);
            frame.removeAllViews();
            if (frame.getParent() instanceof ViewGroup p) p.removeView(frame);
            page = null;
            host = null;
        }
    }
}
