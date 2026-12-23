package com.github.maoyingshi.osc.tv.vodplus;

import com.fongmi.vodplus.module.settings.SettingsHost;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;

import org.json.JSONArray;
import org.json.JSONObject;

/** SettingsHost：主题快照可读；设置批量更新暂不开放（防模块改宿主关键设置）。 */
public final class VpSettings implements SettingsHost {

    @Override public JSONArray list() { return new JSONArray(); }

    @Override public JSONObject update(JSONObject values) throws Exception {
        throw new UnsupportedOperationException("宿主未开放设置批量更新");
    }

    @Override public JSONObject theme() {
        ThemeTokens tokens = ThemeController.current();
        JSONObject out = new JSONObject();
        try {
            out.put("primary", tokens.colorPrimary());
            out.put("onPrimary", tokens.colorOnPrimary());
            out.put("surface", tokens.colorSurface());
            out.put("onSurface", tokens.colorOnSurface());
            out.put("night", ThemeController.isNight(com.github.maoyingshi.osc.tv.App.get()));
            out.put("glass", ThemeController.glassEnabled());
        } catch (Exception ignored) {}
        return out;
    }

    @Override public void applyTheme(JSONObject theme) throws Exception {
        throw new UnsupportedOperationException("请在主题界面切换主题");
    }

    @Override public void resetTheme() {}
}
