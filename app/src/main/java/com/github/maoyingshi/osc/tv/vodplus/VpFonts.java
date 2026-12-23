package com.github.maoyingshi.osc.tv.vodplus;

import android.graphics.Typeface;
import android.net.Uri;

import com.fongmi.vodplus.module.font.FontHost;
import com.fongmi.vodplus.module.font.FontInfo;
import com.github.maoyingshi.osc.tv.App;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** FontHost：已启用字体模块的字体列出与预览；应用字体走宿主字体设置。 */
public final class VpFonts implements FontHost {

    @Override public List<FontInfo> list() {
        List<FontInfo> out = new ArrayList<>();
        for (VpRuntime.Loaded loaded : VpRuntime.get().enabledModules()) {
            for (VpManifest.FontDecl font : loaded.record.manifest.fonts) {
                out.add(new FontInfo(loaded.record.id + ":" + font.id, font.name,
                        loaded.record.manifest.name, false));
            }
        }
        return out;
    }

    @Override public String current() {
        return App.get().getSharedPreferences("vodplus", 0).getString("font_current", "");
    }

    @Override public FontInfo importFont(Uri uri, String name) throws Exception {
        throw new UnsupportedOperationException("请通过扩展模块导入字体包");
    }

    @Override public Typeface preview(String fontId) throws Exception {
        Typeface typeface = typeface(fontId);
        if (typeface == null) throw new IllegalStateException("字体不存在：" + fontId);
        return typeface;
    }

    @Override public void apply(String fontId) {
        App.get().getSharedPreferences("vodplus", 0).edit().putString("font_current", fontId).apply();
        VpRuntime.get().fire("font");
    }

    @Override public void reset() {
        App.get().getSharedPreferences("vodplus", 0).edit().remove("font_current").apply();
        VpRuntime.get().fire("font");
    }

    @Override public void remove(String fontId) {}

    public Typeface typeface(String fontId) {
        if (fontId == null) return null;
        String moduleId = null;
        String id = fontId;
        int split = fontId.indexOf(':');
        if (split > 0) { moduleId = fontId.substring(0, split); id = fontId.substring(split + 1); }
        for (VpRuntime.Loaded loaded : VpRuntime.get().enabledModules()) {
            if (moduleId != null && !moduleId.equals(loaded.record.id)) continue;
            for (VpManifest.FontDecl font : loaded.record.manifest.fonts) {
                if (!id.equals(font.id)) continue;
                File file = new File(VpRuntime.get().store().packageDir(loaded.record.id), font.asset);
                try { return Typeface.createFromFile(file); } catch (Throwable e) { return null; }
            }
        }
        return null;
    }
}
