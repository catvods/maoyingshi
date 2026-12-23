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

    /** Panel alpha floor: below this, poster/list text behind shows through and overlaps. */
    private static final int PANEL_ALPHA_FLOOR = 0xEB; // 0.92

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
        int surface = tokens.colorSurfaceContainer();
        if (glass) surface = withAlphaFloor(surface, PANEL_ALPHA_FLOOR);
        int primary = tokens.colorPrimary();
        // Selected face: solid primary off glass (paired onPrimary text);
        // glass face is the translucent primaryContainer with its paired
        // onPrimaryContainer text and a glass rim (see buttonStroke/apply).
        int selectedBg = glass ? tokens.colorPrimaryContainer() : primary;
        int selectedFg = glass ? tokens.colorOnPrimaryContainer() : tokens.colorOnPrimary();
        return new SiteDialogTheme(surface, tokens.colorOnSurface(), tokens.colorOnSurfaceVariant(),
                ColorStateList.valueOf(primary),
                states(selectedBg, tokens.colorPrimaryContainer(), tokens.colorSurface()),
                states(selectedFg, tokens.colorOnPrimaryContainer(), tokens.colorOnSurface()),
                glass
                        ? states(ThemeTokens.GLASS_OUTLINE, primary, ThemeTokens.GLASS_OUTLINE)
                        : states(primary, primary, tokens.colorOutline()),
                glass, tokens.colorOutlineVariant());
    }

    private static int withAlphaFloor(int color, int floor) {
        return (color & 0x00FFFFFF) | (Math.max(floor, color >>> 24) << 24);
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
     * Panel shell: surfaceContainer at the alpha floor with a 1dp rim
     * (glass outline under glass, outlineVariant otherwise), 22dp corners
     * matching the former shape_site_dialog.
     */
    public Drawable panelBackground() {
        GradientDrawable background = new GradientDrawable();
        background.setColor(surface);
        background.setCornerRadius(ResUtil.dp2px(22));
        background.setStroke(ResUtil.dp2px(1), glass ? ThemeTokens.GLASS_OUTLINE : outlineVariant);
        return background;
    }

    public void apply(MaterialButton button) {
        button.setTextColor(buttonText);
        button.setBackgroundTintList(buttonBackground);
        button.setStrokeColor(buttonStroke);
        button.setRippleColor(accent.withAlpha(31));
        if (glass) {
            button.setStrokeWidth(ResUtil.dp2px(1));
            button.setElevation(ResUtil.dp2px(2));
        } else {
            button.setElevation(0);
        }
    }

    public void tint(ImageView image) {
        image.setImageTintList(accent);
    }

    /**
     * Icon action (hide/grid toggle, per-row search/change): glass on
     * gives it a glass disc (panel-family face + 1dp rim + soft lift)
     * instead of a bare icon floating on the panel; off keeps the
     * borderless ripple exactly as before. The view keeps its layout
     * size; padding insets the glyph inside the disc.
     */
    public void applyIcon(ImageView image) {
        tint(image);
        if (!glass) return;
        GradientDrawable disc = new GradientDrawable();
        disc.setShape(GradientDrawable.OVAL);
        disc.setColor(withAlphaFloor(surface, 0xE6));
        disc.setStroke(ResUtil.dp2px(1), ThemeTokens.GLASS_OUTLINE);
        image.setBackground(disc);
        image.setElevation(ResUtil.dp2px(2));
        int pad = ResUtil.dp2px(8);
        image.setPadding(pad, pad, pad, pad);
        // Square the disc: header icons are 24x48 and row icons
        // wrap_content, both would stretch the oval.
        android.view.ViewGroup.LayoutParams params = image.getLayoutParams();
        if (params != null) {
            params.width = ResUtil.dp2px(40);
            params.height = ResUtil.dp2px(40);
            image.setLayoutParams(params);
        }
    }

    /**
     * Search keyword field: glass on fills the capsule with the glass
     * face + rim (the stock shape is transparent fill + outline, which
     * read as no glass at all on the glass panel); off leaves the
     * layout background untouched.
     */
    public void applySearch(EditText edit) {
        if (!glass) return;
        GradientDrawable capsule = new GradientDrawable();
        capsule.setColor(withAlphaFloor(surface, 0xE6));
        capsule.setCornerRadius(ResUtil.dp2px(28));
        capsule.setStroke(ResUtil.dp2px(1), ThemeTokens.GLASS_OUTLINE);
        edit.setBackground(capsule);
        edit.setElevation(ResUtil.dp2px(2));
    }
}
