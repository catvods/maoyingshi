package com.github.maoyingshi.osc.tv.ui.helper;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.TextView;

import com.github.maoyingshi.osc.tv.setting.Setting;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeSeed;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.utils.ResUtil;

/**
 * 播放器浮层面板（选集/线路等）的主题取色，与播放设置面板
 * （ControlDialog.applyControlPanelTheme）同一套逻辑：亮/暗取全局主题
 * （ThemeController.isNight），色值取详情页 token
 * （ThemeController.tokensForDetail），面板保留原玻璃面板的
 * 315° 三段渐变 + 1dp 描边结构，只把写死的深蓝换成主题 surface 系，
 * alpha 阶梯 E6/D6/CC 沿用原值，压在视频上仍可读。
 * 圆角跟界面风格走（iOS 20 / 鸿蒙 24 / Material 28 / 原生 22），
 * chip 圆角同理（10 / 14 / 8 / 8）。
 */
public final class PlaybackPanelTheme {

    private PlaybackPanelTheme() {
    }

    /** 当前主题的详情页 token（与 ControlDialog.detailThemeTokens 一致）。 */
    public static ThemeTokens tokens(Context context) {
        boolean light = !ThemeController.isNight(context);
        int themeColor = Setting.getThemeColor();
        ThemeSeed seed = themeColor == -1 ? ThemeSeed.NONE
                : (themeColor == 0 ? ThemeSeed.WALLPAPER : ThemeSeed.EXPLICIT);
        int explicit = themeColor == 0 ? 0 : themeColor;
        return ThemeController.tokensForDetail(ThemeController.activeProfile(), seed,
                explicit, Setting.getWallColor(), !light);
    }

    /** 面板背景：主题 surface 三段渐变 + outline 描边，四角圆角跟风格。 */
    public static Drawable panelBackground(Context context, ThemeTokens tokens) {
        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{withAlpha(tokens.colorSurfaceContainer(), 0xE6),
                        withAlpha(tokens.colorSurface(), 0xD6),
                        withAlpha(tokens.colorSurfaceContainer(), 0xCC)});
        background.setCornerRadius(ResUtil.dp2px(panelRadiusDp(context)));
        background.setStroke(ResUtil.dp2px(1), withAlpha(tokens.colorOutline(), 0x66));
        return background;
    }

    /**
     * 线路 chip / 分组 chip / 集数格的主题底+字色：常态
     * surfaceContainerHigh + onSurface，选中/激活 primaryContainer +
     * onPrimaryContainer（不再是写死的黄字黑底），按下
     * surfaceContainerHighest，描边 outlineVariant / primary。
     * 每个 chip 一份新 drawable（有状态，不可共用）。
     */
    public static void applyChip(TextView chip, ThemeTokens tokens) {
        if (chip == null || tokens == null) return;
        float radius = ResUtil.dp2px(chipRadiusDp(chip.getContext()));
        GradientDrawable pressed = shape(tokens.colorSurfaceContainerHighest(),
                tokens.colorPrimary(), 2, radius);
        GradientDrawable selected = shape(tokens.colorPrimaryContainer(),
                tokens.colorPrimary(), 1, radius);
        GradientDrawable def = shape(tokens.colorSurfaceContainerHigh(),
                tokens.colorOutlineVariant(), 1, radius);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{android.R.attr.state_activated}, selected);
        states.addState(new int[]{android.R.attr.state_selected}, selected);
        states.addState(new int[]{android.R.attr.state_focused}, pressed);
        states.addState(new int[]{}, def);
        chip.setBackground(new RippleDrawable(
                ColorStateList.valueOf(withAlpha(tokens.colorOnSurface(), 0x33)), states, null));
        int[][] textStates = new int[][]{
                new int[]{-android.R.attr.state_enabled},
                new int[]{android.R.attr.state_activated},
                new int[]{android.R.attr.state_selected},
                new int[]{}};
        int[] textColors = new int[]{
                withAlpha(tokens.colorOnSurfaceVariant(), 0x99),
                tokens.colorOnPrimaryContainer(),
                tokens.colorOnPrimaryContainer(),
                tokens.colorOnSurface()};
        chip.setTextColor(new ColorStateList(textStates, textColors));
    }

    private static GradientDrawable shape(int fill, int stroke, int strokeWidthDp, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(radius);
        shape.setStroke(ResUtil.dp2px(strokeWidthDp), stroke);
        return shape;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private static String uiStyle(Context context) {
        String id = context.getSharedPreferences("flutter.C1ScreenActivity", Context.MODE_PRIVATE)
                .getString("ui_style", "");
        if (id == null || id.isEmpty()) {
            id = context.getSharedPreferences("C1ScreenActivity", Context.MODE_PRIVATE)
                    .getString("ui_style", "");
        }
        return id == null ? "" : id;
    }

    private static int panelRadiusDp(Context context) {
        return switch (uiStyle(context)) {
            case "ios" -> 20;
            case "harmony" -> 24;
            case "material" -> 28;
            default -> 22;
        };
    }

    private static int chipRadiusDp(Context context) {
        return switch (uiStyle(context)) {
            case "ios" -> 10;
            case "harmony" -> 14;
            case "material" -> 8;
            default -> 8;
        };
    }
}
