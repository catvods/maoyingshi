package com.github.maoyingshi.osc.tv.vodplus;

import android.graphics.Typeface;
import android.widget.TextView;

import com.fongmi.vodplus.module.font.FontHost;
import com.fongmi.vodplus.module.font.FontInfo;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** FontHost：已启用字体模块的字体文件列出与应用（Typeface 文件加载）。 */
public final class VpFonts implements FontHost {

    @Override public List<FontInfo> list() {
        List<FontInfo> out = new ArrayList<>();
        for (VpRuntime.Loaded loaded : VpRuntime.get().enabledModules()) {
            for (VpManifest.FontDecl font : loaded.record.manifest.fonts) {
                out.add(new FontInfo(font.id, font.name, font.family,
                        loaded.record.id + ":" + font.id));
            }
        }
        return out;
    }

    @Override public boolean apply(String fontId, TextView view) {
        if (view == null) return false;
        Typeface typeface = typeface(fontId);
        if (typeface == null) return false;
        view.setTypeface(typeface);
        return true;
    }

    @Override public Typeface typeface(String fontId) {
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
