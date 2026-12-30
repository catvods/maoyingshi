package com.github.maoyingshi.osc.tv.ui.helper;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;

import androidx.appcompat.app.AppCompatActivity;

import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.utils.ResUtil;
import com.google.android.material.button.MaterialButton;

/**
 * One palette per site dialog, taken from {@link ThemeController#current()}
 * so the panel follows the custom theme, the seed/wallpaper colour and the
 * glass derivation exactly like every other native control. (The seed used
 * to be re-derived here through MaterialColors, which bypassed the profile
 * and glass entirely; current() already contains that seed.)
 */
public record SiteDialogTheme(int surface, int onSurface, int onSurfaceVariant,
                              ColorStateList accent, ColorStateList buttonBackground,
                              ColorStateList buttonText, ColorStateList buttonStroke,
                              boolean glass, int outlineVariant) {


    public static SiteDialogTheme resolve(Context context, int seedColor) {
        // Refresh the snapshot first so a theme/glass change made on another
        // screen is not served stale here.
        Context cursor = context;
        while (cursor != null && !(cursor instanceof Activity)) {
            cursor = cursor instanceof ContextWrapper wrapper ? wrapper.getBaseContext() : null;
        }
        if (cursor instanceof AppCompatActivity activity) {
            ThemeController.applyFromPreferences(activity);
        }
        ThemeTokens tokens = ThemeController.current();
        boolean glass = ThemeController.glassEnabled();
        // Panel category: alpha 0.30 at translucency 100%
        // (true translucency), opaque at 0% / glass off.
        // 站源面板文字密集，alpha 地板 0xF0 防底下首页文字透上来叠字；
        // 只此面板，不改全局通透度语义。内层 face 按此实际面板
        // alpha 求解（见 faceOnPanel），不再按公式 0.30 误算。
        int surface = withAlpha(tokens.colorSurfaceContainer(), glass
                ? Math.max(0xF0, ThemeTokens.alphaByte(ThemeTokens.PANEL_FULL_ALPHA,
                        ThemeController.glassTranslucency()))
                : 0xFF);
        float panelAlpha = ((surface >>> 24) & 0xFF) / 255f;
        int primary = tokens.colorPrimary();
        // Selected face: solid primary off glass (paired onPrimary text);
        // glass face is the translucent primaryContainer with its paired
        // onPrimaryContainer text and a glass rim (see buttonStroke/apply).
        int selectedBg = glass ? tokens.colorPrimaryContainer() : primary;
        int selectedFg = glass ? tokens.colorOnPrimaryContainer() : tokens.colorOnPrimary();
        return new SiteDialogTheme(surface, tokens.colorOnSurface(), tokens.colorOnSurfaceVariant(),
                ColorStateList.valueOf(primary),
                states(faceOnPanel(selectedBg, ThemeTokens.SELECTED_FULL_ALPHA, glass, panelAlpha, 0.55f),
                        faceOnPanel(tokens.colorPrimaryContainer(),
                                ThemeTokens.SELECTED_FULL_ALPHA, glass, panelAlpha, 0.55f),
                        faceOnPanel(tokens.colorSurface(),
                                ThemeTokens.CHIP_FULL_ALPHA, glass, panelAlpha, 0.40f)),
                states(selectedFg, tokens.colorOnPrimaryContainer(), tokens.colorOnSurface()),
                glass
                        ? states(ThemeTokens.GLASS_OUTLINE, primary, ThemeTokens.GLASS_OUTLINE)
                        : states(primary, primary, tokens.colorOutline()),
                glass, tokens.colorOutlineVariant());
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    /**
     * Face stacked on the panel, solved against the panel's
     * ACTUAL alpha (floored at 0xF0, far above the 0.30 formula
     * value): solving against the formula made the selected face
     * wash out on the near-opaque panel. When the panel already
     * exceeds the composite target the solved inner alpha is 0,
     * so a minimum draw alpha keeps selected/search/icon faces
     * visible; glass off keeps the colour as-is.
     */
    private static int faceOnPanel(int color, float fullAlpha, boolean glass,
                                   float panelAlpha, float minAlpha) {
        if (!glass) return color;
        float t = ThemeController.glassTranslucency();
        float composite = ThemeTokens.alphaAt(fullAlpha, t);
        float solved = ThemeTokens.innerAlpha(composite, panelAlpha);
        float alpha = Math.max(solved, Math.min(1f, minAlpha));
        return withAlpha(color, Math.round(255f * alpha));
    }

    private float panelAlpha() {
        return ((surface >>> 24) & 0xFF) / 255f;
    }

    private static ColorStateList states(int selected, int active, int normal) {
        // Keep selected first and disabled labels fully opaque, matching all site dialog modes.
        return new ColorStateList(new int[][]{
                {android.R.attr.state_selected},
                {android.R.attr.state_focused},
                {android.R.attr.state_pressed},
                {}
        }, new int[]{selected, active, active, normal});
    }

    /**
     * Panel shell: surfaceContainer at the panel alpha with a 1dp rim
     * (glass outline under glass, outlineVariant otherwise), 22dp corners
     * matching the former shape_site_dialog.
     */
    public Drawable panelBackground() {
        GradientDrawable background = new GradientDrawable();
        emboss(background, surface);
        background.setCornerRadius(ResUtil.dp2px(22));
        background.setStroke(ResUtil.dp2px(1), glass ? ThemeTokens.GLASS_OUTLINE : outlineVariant);
        return background;
    }

    public void apply(MaterialButton button) {
        button.setTextColor(buttonText);
        button.setBackgroundTintList(buttonBackground);
        button.setStrokeColor(buttonStroke);
        button.setRippleColor(accent.withAlpha(31));
        // Narrower horizontal padding than the Material default (~24dp):
        // long site names were ellipsising early once the row icons gained
        // glass discs; reclaim the width for the label.
        int padH = ResUtil.dp2px(16);
        button.setPaddingRelative(padH, button.getPaddingTop(), padH, button.getPaddingBottom());
        if (glass) {
            button.setStrokeWidth(ResUtil.dp2px(1));
            button.setElevation(ResUtil.dp2px(3));
        } else {
            button.setStrokeWidth(0);
            button.setElevation(0);
        }
    }

    public void tint(ImageView image) {
        image.setImageTintList(accent);
    }

    /**
     * Icon action (hide/grid toggle, per-row search/change): glass on
     * gives it a 36dp glass disc (panel-family face + 1dp rim + soft
     * lift, glyph kept at 24dp by 6dp padding) instead of a bare icon
     * floating on the panel; off restores the layout size/padding and
     * borderless ripple exactly as before. The original geometry is
     * stashed off-view on first glass apply so toggling glass
     * while the dialog is open is reversible.
     */
    // Original geometry/background stashed off-view: the view tag
    // belongs to adapters/callers and must not be clobbered (or
    // read back as ours). Weak keys, entries die with the view.
    private static final java.util.Map<android.view.View, Object[]> STASH =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final Object NO_BACKGROUND = new Object();

    public void applyIcon(ImageView image) {
        tint(image);
        if (!glass) {
            Object[] original = STASH.remove(image);
            if (original != null && original[0] instanceof int[] geometry) {
                android.view.ViewGroup.LayoutParams params = image.getLayoutParams();
                if (params != null) {
                    params.width = geometry[0];
                    params.height = geometry[1];
                    image.setLayoutParams(params);
                }
                image.setPadding(geometry[2], geometry[3], geometry[4], geometry[5]);
                image.setBackground(original[1] == NO_BACKGROUND
                        ? null : (Drawable) original[1]);
            }
            image.setElevation(0);
            return;
        }
        if (!STASH.containsKey(image)) {
            android.view.ViewGroup.LayoutParams params = image.getLayoutParams();
            Drawable background = image.getBackground();
            STASH.put(image, new Object[]{new int[]{
                    params == null ? android.view.ViewGroup.LayoutParams.WRAP_CONTENT : params.width,
                    params == null ? android.view.ViewGroup.LayoutParams.WRAP_CONTENT : params.height,
                    image.getPaddingLeft(), image.getPaddingTop(),
                    image.getPaddingRight(), image.getPaddingBottom()},
                    background == null ? NO_BACKGROUND : background});
        }
        GradientDrawable disc = new GradientDrawable();
        disc.setShape(GradientDrawable.OVAL);
        emboss(disc, faceOnPanel(surface, ThemeTokens.CHIP_FULL_ALPHA, glass, panelAlpha(), 0.40f));
        disc.setStroke(ResUtil.dp2px(1), ThemeTokens.GLASS_OUTLINE);
        image.setBackground(disc);
        image.setElevation(ResUtil.dp2px(3));
        int pad = ResUtil.dp2px(6);
        image.setPadding(pad, pad, pad, pad);
        // Square the disc: header icons are 24x48 and row icons
        // wrap_content, both would stretch the oval. 36dp (not 40)
        // keeps the weighted name capsule from ellipsising early.
        android.view.ViewGroup.LayoutParams params = image.getLayoutParams();
        if (params != null) {
            params.width = ResUtil.dp2px(36);
            params.height = ResUtil.dp2px(36);
            image.setLayoutParams(params);
        }
    }

    /** Embossed face: lit-top/shaded-foot micro-gradient, alpha preserved. */
    private static void emboss(GradientDrawable drawable, int color) {
        int alpha = (color >>> 24) & 0xFF;
        if (alpha == 0) {
            drawable.setColor(color);
            return;
        }
        drawable.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        drawable.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        drawable.setColors(new int[]{blend(color, 0xFFFFFFFF, 0.14f), color,
                blend(color, 0xFF000000, 0.08f)});
    }

    private static int blend(int color, int toward, float fraction) {
        int alpha = (color >>> 24) & 0xFF;
        int r = Math.round(((color >> 16) & 0xFF) * (1 - fraction) + ((toward >> 16) & 0xFF) * fraction);
        int g = Math.round(((color >> 8) & 0xFF) * (1 - fraction) + ((toward >> 8) & 0xFF) * fraction);
        int b = Math.round((color & 0xFF) * (1 - fraction) + (toward & 0xFF) * fraction);
        return (alpha << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * Search keyword field: glass on fills the capsule with the glass
     * face + rim (the stock shape is transparent fill + outline, which
     * read as no glass at all on the glass panel); off leaves the
     * layout background untouched.
     */
    public void applySearch(EditText edit) {
        if (!glass) {
            Object[] original = STASH.remove(edit);
            if (original != null) {
                edit.setBackground(original[1] == NO_BACKGROUND
                        ? null : (Drawable) original[1]);
            }
            edit.setElevation(0);
            return;
        }
        if (!STASH.containsKey(edit)) {
            Drawable background = edit.getBackground();
            STASH.put(edit, new Object[]{null,
                    background == null ? NO_BACKGROUND : background});
        }
        GradientDrawable capsule = new GradientDrawable();
        emboss(capsule, faceOnPanel(surface, ThemeTokens.ROW_FULL_ALPHA, glass, panelAlpha(), 0.45f));
        capsule.setCornerRadius(ResUtil.dp2px(28));
        capsule.setStroke(ResUtil.dp2px(1), ThemeTokens.GLASS_OUTLINE);
        edit.setBackground(capsule);
        edit.setElevation(ResUtil.dp2px(3));
    }
}
