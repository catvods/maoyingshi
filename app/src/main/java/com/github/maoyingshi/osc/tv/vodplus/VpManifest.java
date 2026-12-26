package com.github.maoyingshi.osc.tv.vodplus;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** VodPlus .vpm 签名清单（manifest.json）解析。字段见 vodplus-module-dev protocol.md。 */
public final class VpManifest {

    public static final class DetailSlotDecl {
        public String position = "";
        public String title = "";
        public String route = "";
        public int order;
        public String site = "";
        public boolean homeOnly;
        public boolean global;
        /** SDK 12 显式呈现方式；null 表示旧声明（comment.actions=sheet，其余 inline）。 */
        public java.util.Set<String> presentations;
    }

    public static final class MenuDecl {
        public String position = "";
        public String title = "";
        public String route = "";
        public int order;
    }

    public static final class HandlerDecl {
        public String id = "";
        public String route = "";
        public String engine = "";
        public final List<String> types = new ArrayList<>();
        public final List<String> tags = new ArrayList<>();
        public final List<String> extensions = new ArrayList<>();
        public final List<String> mimeTypes = new ArrayList<>();
    }

    public final JSONObject raw;
    public final String id;
    public final String name;
    public final String description;
    public final String developer;
    public final String website;
    public final String version;
    public final int versionCode;
    public final int sdk;
    public final int minSdk;
    public final String abi;
    public final String kind;
    public final String entry;
    public final String icon;
    public final String desktopRoute;
    public final String homeRoute;
    public final String navigation;
    public final boolean lifecycle;
    public final int sheetHeightPercent;
    public final List<String> categories = new ArrayList<>();
    /** 清单显式能力声明（capabilities/permissions 数组，可选）；kind 亦是能力声明。 */
    public final List<String> capabilities = new ArrayList<>();
    public final List<String> compactSheets = new ArrayList<>();
    public final List<DetailSlotDecl> detailSlots = new ArrayList<>();
    public final List<MenuDecl> menus = new ArrayList<>();
    public final List<HandlerDecl> handlers = new ArrayList<>();
    public final List<FontDecl> fonts = new ArrayList<>();
    public final List<String> files = new ArrayList<>();
    public final boolean manageDetailSlots;
    public final boolean inheritHostTheme;
    public final boolean restartRequired;
    public final String runtime;
    public final boolean skinEnabled;
    public String navigationTitle = "";
    public String navigationRoute = "";
    public boolean navigationDefaultHome;

    public static final class FontDecl {
        public String id = "";
        public String name = "";
        public String family = "";
        public String asset = "";
    }

    public VpManifest(JSONObject raw) {
        this.raw = raw;
        id = raw.optString("id", "").trim();
        name = raw.optString("name", id);
        description = raw.optString("description", "");
        developer = raw.optString("developer", "");
        website = raw.optString("website", "");
        version = raw.optString("version", "");
        versionCode = raw.optInt("versionCode", 0);
        sdk = raw.optInt("sdk", 0);
        minSdk = raw.optInt("minSdk", 0);
        abi = raw.optString("abi", "any");
        kind = raw.optString("kind", "");
        entry = raw.optString("entry", "").trim();
        icon = raw.optString("icon", "");
        desktopRoute = raw.optString("desktopRoute", "");
        homeRoute = raw.optString("homeRoute", "");
        Object navRaw = raw.opt("navigation");
        if (navRaw instanceof JSONObject nav) {
            navigation = nav.optString("id", "default");
            navigationTitle = nav.optString("title", "");
            navigationRoute = nav.optString("route", "");
            navigationDefaultHome = nav.optBoolean("defaultHome", false);
        } else {
            navigation = raw.optString("navigation", "default");
        }
        JSONArray fontsArr = raw.optJSONArray("fonts");
        if (fontsArr != null) for (int i = 0; i < fontsArr.length(); i++) {
            JSONObject o = fontsArr.optJSONObject(i);
            if (o == null) continue;
            FontDecl f = new FontDecl();
            f.id = o.optString("id", "");
            f.name = o.optString("name", f.id);
            f.family = o.optString("family", "");
            f.asset = o.optString("asset", o.optString("path", o.optString("regular", "")));
            if (!f.id.isEmpty() && !f.asset.isEmpty()) fonts.add(f);
        }
        // files 协议形态是 {路径: sha256} 哈希表；旧包也可能写成数组，两种都认。
        // 只按数组解析会让 files 恒空，activateAsset 的声明校验永远失败。
        JSONObject filesObj = raw.optJSONObject("files");
        if (filesObj != null) {
            java.util.Iterator<String> keys = filesObj.keys();
            while (keys.hasNext()) files.add(keys.next());
        }
        JSONArray filesArr = raw.optJSONArray("files");
        if (filesArr != null) for (int i = 0; i < filesArr.length(); i++) {
            Object entry = filesArr.opt(i);
            if (entry instanceof JSONObject o) files.add(o.optString("path", ""));
            else if (entry != null) files.add(String.valueOf(entry));
        }
        readStrings(raw.optJSONArray("capabilities"), capabilities);
        readStrings(raw.optJSONArray("permissions"), capabilities);
        lifecycle = raw.optBoolean("lifecycle", false);
        manageDetailSlots = raw.optBoolean("manageDetailSlots", false);
        inheritHostTheme = raw.optBoolean("inheritHostTheme", false);
        restartRequired = raw.optBoolean("restartRequired", false);
        JSONObject skin = raw.optJSONObject("skin");
        skinEnabled = skin != null && skin.optBoolean("enabled", false);
        String skinRuntime = skin == null ? "" : skin.optString("runtime", "");
        runtime = !skinRuntime.isEmpty() ? skinRuntime : raw.optString("runtime", "shared");
        sheetHeightPercent = raw.optInt("sheetHeightPercent", 80);
        readStrings(raw.optJSONArray("categories"), categories);
        readStrings(raw.optJSONArray("compactSheets"), compactSheets);
        JSONArray slots = raw.optJSONArray("detailSlots");
        if (slots != null) for (int i = 0; i < slots.length(); i++) {
            JSONObject o = slots.optJSONObject(i);
            if (o == null) continue;
            DetailSlotDecl d = new DetailSlotDecl();
            d.position = o.optString("position", "");
            d.title = o.optString("title", "");
            d.route = o.optString("route", "");
            d.order = o.optInt("order", 0);
            d.site = o.optString("site", "");
            d.homeOnly = o.optBoolean("homeOnly", false);
            d.global = o.optBoolean("global", false);
            JSONArray modes = o.optJSONArray("presentations");
            if (modes != null && sdk >= 12) {
                java.util.Set<String> allowed = new java.util.LinkedHashSet<>();
                for (int m = 0; m < Math.min(modes.length(), 3); m++) {
                    String mode = modes.optString(m, "");
                    if (mode.equals("sheet") || mode.equals("inline") || mode.equals("page")) allowed.add(mode);
                }
                d.presentations = allowed;
            }
            if (!d.position.isEmpty() && !d.route.isEmpty()) detailSlots.add(d);
        }
        JSONArray menusArr = raw.optJSONArray("menus");
        if (menusArr != null) for (int i = 0; i < menusArr.length(); i++) {
            JSONObject o = menusArr.optJSONObject(i);
            if (o == null) continue;
            MenuDecl m = new MenuDecl();
            m.position = o.optString("position", "");
            m.title = o.optString("title", "");
            m.route = o.optString("route", "");
            if (!m.position.isEmpty() && !m.route.isEmpty()) menus.add(m);
        }
        JSONArray handlersArr = raw.optJSONArray("handlers");
        if (handlersArr != null) for (int i = 0; i < handlersArr.length(); i++) {
            JSONObject o = handlersArr.optJSONObject(i);
            if (o == null) continue;
            HandlerDecl h = new HandlerDecl();
            h.id = o.optString("id", "");
            h.route = o.optString("route", "");
            h.engine = o.optString("engine", "");
            readStrings(o.optJSONArray("types"), h.types);
            readStrings(o.optJSONArray("tags"), h.tags);
            readStrings(o.optJSONArray("extensions"), h.extensions);
            readStrings(o.optJSONArray("mimeTypes"), h.mimeTypes);
            if (!h.id.isEmpty()) handlers.add(h);
        }
    }

    private static void readStrings(JSONArray arr, List<String> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "");
            if (!s.isEmpty()) out.add(s);
        }
    }

    /** 能力是否已在清单声明：capabilities/permissions 数组或 kind 组合任一命中。 */
    public boolean declares(String... names) {
        for (String name : names) {
            if (capabilities.contains(name) || hasKind(name)) return true;
        }
        return false;
    }

    /**
     * 可否切换/激活点播配置与站源（劫持面）：协议里模块配置归 lifecycle
     * 内容源模块（SDK 11），故 lifecycle、engine、source/tool 分类或显式
     * config 能力任一声明才放行；纯 ui 增强模块不放行。
     */
    public boolean canConfig() {
        return lifecycle || declares("config", "engine")
                || categories.contains("source") || categories.contains("tool");
    }

    /** 可否注册站源/提供爬虫引擎：kind 必须声明 engine（或显式 source/engine 能力）。 */
    public boolean canEngine() {
        return declares("engine", "source", "crawler");
    }

    /** 可否写宿主设置/主题：ui/skin 类模块或带页面/首页/插槽/菜单声明。 */
    public boolean canSettings() {
        return declares("ui", "skin", "settings", "theme") || skinEnabled
                || !homeRoute.isEmpty() || !desktopRoute.isEmpty()
                || !detailSlots.isEmpty() || !menus.isEmpty();
    }

    public boolean hasKind(String k) {
        for (String part : kind.split(",")) if (part.trim().equals(k)) return true;
        return false;
    }

    public boolean isFontOnly() {
        return hasKind("font") && entry.isEmpty();
    }
}
