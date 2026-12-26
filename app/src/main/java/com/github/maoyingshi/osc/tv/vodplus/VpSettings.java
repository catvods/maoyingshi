package com.github.maoyingshi.osc.tv.vodplus;

import com.fongmi.vodplus.module.settings.SettingsHost;
import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.setting.Setting;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * SettingsHost：白名单批量设置 + 主题快照/应用。
 * 只开放外观与行为类设置，不提供授权数据、密钥、代理与路径类设置。
 * 键名 setting.X 与 SDK 10 文档一致（如 setting.QuickSearch）。
 */
public final class VpSettings implements SettingsHost {

    private final VpManifest manifest;

    VpSettings() { this(null); }

    VpSettings(VpManifest manifest) { this.manifest = manifest; }

    /** 写宿主设置/主题需清单声明 ui/skin 等能力；读快照不限。 */
    private void requireSettingsCapability() {
        if (manifest == null || !manifest.canSettings()) {
            throw new UnsupportedOperationException("模块未在清单声明界面能力，不能修改宿主设置或主题");
        }
    }

    private static final class BoolSetting {
        final String title;
        final BooleanSupplier get;
        final Consumer<Boolean> put;
        BoolSetting(String title, BooleanSupplier get, Consumer<Boolean> put) {
            this.title = title; this.get = get; this.put = put;
        }
    }

    private static final class IntSetting {
        final String title;
        final IntSupplier get;
        final IntConsumer put;
        final int min;
        final int max;
        IntSetting(String title, IntSupplier get, IntConsumer put, int min, int max) {
            this.title = title; this.get = get; this.put = put; this.min = min; this.max = max;
        }
    }

    private static Map<String, BoolSetting> bools() {
        Map<String, BoolSetting> map = new LinkedHashMap<>();
        map.put("setting.QuickSearch", new BoolSetting("搜索默认当前站源",
                Setting::isSearchCurrentSiteDefault, Setting::putSearchCurrentSiteDefault));
        map.put("setting.Incognito", new BoolSetting("无痕模式",
                Setting::isIncognito, Setting::putIncognito));
        map.put("setting.LiquidGlass", new BoolSetting("液态玻璃",
                Setting::isLiquidGlass, Setting::putLiquidGlass));
        map.put("setting.GlassGlobal", new BoolSetting("全局玻璃特效",
                Setting::isGlassGlobal, Setting::putGlassGlobal));
        map.put("setting.AdBlockNotice", new BoolSetting("去广告提示",
                Setting::isAdBlockNotice, Setting::putAdBlockNotice));
        map.put("setting.DriveCheck", new BoolSetting("网盘检测",
                Setting::isDriveCheck, Setting::putDriveCheck));
        map.put("setting.HomeWidget", new BoolSetting("首页组件",
                Setting::isHomeWidget, Setting::putHomeWidget));
        map.put("setting.CompactEpisodeTitle", new BoolSetting("紧凑选集标题",
                Setting::isCompactEpisodeTitle, Setting::putCompactEpisodeTitle));
        map.put("setting.SiteHealthSort", new BoolSetting("站源健康排序",
                Setting::isSiteHealthSort, Setting::putSiteHealthSort));
        return map;
    }

    private static Map<String, IntSetting> ints() {
        Map<String, IntSetting> map = new LinkedHashMap<>();
        map.put("setting.ThemeMode", new IntSetting("外观模式",
                Setting::getThemeMode, Setting::putThemeMode, -1, 1));
        map.put("setting.ThemeColor", new IntSetting("主题色",
                Setting::getThemeColor, Setting::putThemeColor, Integer.MIN_VALUE, Integer.MAX_VALUE));
        map.put("setting.SiteColumn", new IntSetting("站源列数",
                Setting::getSiteColumn, Setting::putSiteColumn, 1, 12));
        map.put("setting.GlassGlobalBlur", new IntSetting("全局模糊",
                Setting::getGlassGlobalBlur, Setting::putGlassGlobalBlur, 0, 40));
        map.put("setting.GlassGlobalTranslucency", new IntSetting("全局通透度",
                Setting::getGlassGlobalTranslucency, Setting::putGlassGlobalTranslucency, 0, 100));
        map.put("setting.Language", new IntSetting("语言",
                Setting::getLanguage, Setting::putLanguage, 0, 8));
        return map;
    }

    @Override public JSONArray list() {
        JSONArray out = new JSONArray();
        try {
            for (Map.Entry<String, BoolSetting> e : bools().entrySet()) {
                JSONObject o = new JSONObject();
                o.put("key", e.getKey());
                o.put("title", e.getValue().title);
                o.put("type", "boolean");
                o.put("value", e.getValue().get.getAsBoolean());
                out.put(o);
            }
            for (Map.Entry<String, IntSetting> e : ints().entrySet()) {
                JSONObject o = new JSONObject();
                o.put("key", e.getKey());
                o.put("title", e.getValue().title);
                o.put("type", "int");
                o.put("value", e.getValue().get.getAsInt());
                o.put("min", e.getValue().min);
                o.put("max", e.getValue().max);
                out.put(o);
            }
        } catch (Exception ignored) {}
        return out;
    }

    @Override public JSONObject update(JSONObject values) throws Exception {
        requireSettingsCapability();
        if (values == null) throw new IllegalArgumentException("设置为空");
        Map<String, BoolSetting> bools = bools();
        Map<String, IntSetting> ints = ints();
        JSONObject applied = new JSONObject();
        JSONArray rejected = new JSONArray();
        java.util.Iterator<String> keys = values.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = values.opt(key);
            if (bools.containsKey(key) && value instanceof Boolean b) {
                bools.get(key).put.accept(b);
                applied.put(key, b);
            } else if (ints.containsKey(key) && value instanceof Number n) {
                IntSetting setting = ints.get(key);
                int v = Math.max(setting.min, Math.min(setting.max, n.intValue()));
                setting.put.accept(v);
                applied.put(key, v);
            } else {
                rejected.put(key);
            }
        }
        if (applied.length() > 0) {
            VpRuntime.get().fire("settings");
            VpRuntime.get().fire("theme");
        }
        JSONObject out = new JSONObject();
        out.put("applied", applied);
        out.put("rejected", rejected);
        return out;
    }

    @Override public JSONObject theme() {
        ThemeTokens tokens = ThemeController.current();
        JSONObject out = new JSONObject();
        try {
            out.put("primary", tokens.colorPrimary());
            out.put("onPrimary", tokens.colorOnPrimary());
            out.put("secondary", tokens.colorSecondary());
            out.put("onSecondary", tokens.colorOnSecondary());
            out.put("background", tokens.colorSurface());
            out.put("onBackground", tokens.colorOnSurface());
            out.put("surface", tokens.colorSurface());
            out.put("onSurface", tokens.colorOnSurface());
            out.put("surfaceVariant", tokens.colorSurfaceContainerHigh());
            out.put("onSurfaceVariant", tokens.colorOnSurfaceVariant());
            out.put("night", ThemeController.isNight(App.get()));
            out.put("glass", ThemeController.glassEnabled());
            out.put("mode", Setting.getThemeMode());
            out.put("color", Setting.getThemeColor());
        } catch (Exception ignored) {}
        return out;
    }

    @Override public void applyTheme(JSONObject theme) throws Exception {
        requireSettingsCapability();
        if (theme == null) throw new IllegalArgumentException("主题为空");
        if (theme.has("mode")) Setting.putThemeMode(theme.optInt("mode", -1));
        if (theme.has("night")) Setting.putThemeMode(theme.optBoolean("night") ? 1 : 0);
        if (theme.has("primary")) {
            Setting.putThemeColor(theme.optInt("primary"));
            Setting.putThemeColorEnabled(true);
        }
        if (theme.has("color")) {
            Setting.putThemeColor(theme.optInt("color"));
            Setting.putThemeColorEnabled(true);
        }
        if (theme.has("glass")) Setting.putGlassGlobal(theme.optBoolean("glass"));
        App.post(() -> {
            android.app.Activity activity = App.activity();
            if (activity instanceof androidx.appcompat.app.AppCompatActivity appCompat) {
                ThemeController.applyFromPreferences(appCompat);
            }
        });
        VpRuntime.get().fire("theme");
        VpRuntime.get().fire("settings");
    }

    @Override public void resetTheme() {
        requireSettingsCapability();
        Setting.putThemeMode(-1);
        Setting.putThemeColorEnabled(false);
        App.post(() -> {
            android.app.Activity activity = App.activity();
            if (activity instanceof androidx.appcompat.app.AppCompatActivity appCompat) {
                ThemeController.applyFromPreferences(appCompat);
            }
        });
        VpRuntime.get().fire("theme");
    }
}
