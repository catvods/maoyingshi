package com.github.maoyingshi.osc.tv.ui.helper;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.github.maoyingshi.osc.tv.setting.Setting;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeSeed;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.utils.ResUtil;

/**
 * 播放器浮层面板（选集/线路、直播选源/EPG/线路/节目单、TMDB 播放弹窗等）
 * 的主题取色，与播放设置面板（ControlDialog.applyControlPanelTheme）同一套
 * 逻辑：亮/暗取全局主题（ThemeController.isNight），色值取详情页 token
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
        float radius = ResUtil.dp2px(panelRadiusDp(context));
        return panelGradient(tokens, new float[]{radius, radius, radius, radius, radius, radius, radius, radius});
    }

    /** 底部浮层背景：只有上两角圆角（与原 shape_dialog_control_glass_panel 一致），半径跟风格。 */
    public static Drawable sheetBackground(Context context, ThemeTokens tokens) {
        float radius = ResUtil.dp2px(panelRadiusDp(context));
        return panelGradient(tokens, new float[]{radius, radius, radius, radius, 0f, 0f, 0f, 0f});
    }

    /** 右侧抽屉背景：只有左两角圆角，半径跟风格。 */
    public static Drawable drawerBackground(Context context, ThemeTokens tokens) {
        float radius = ResUtil.dp2px(panelRadiusDp(context));
        return panelGradient(tokens, new float[]{radius, radius, 0f, 0f, 0f, 0f, radius, radius});
    }

    /**
     * 分类/筛选底部面板背景（TypeFilterDialog）：与 sheetBackground 同结构，
     * 但 tint 强度按「压在海报网格上」定档。旧底是写死的半透明深蓝渐变
     * （shape_dialog_type_filter_wallpaper，约 60% 不透明），不跟主题走，
     * 海报标题透出来与 chip 字叠字，浅色/自定义主题下整块面板还是深蓝。
     * 玻璃开时保留一点透光（F5/EE/EA，配窗口背景模糊），玻璃关时全不透明；
     * 两种情况下 tint 都足以盖住身后文字，底字成对走 surface/onSurface。
     */
    public static Drawable filterSheetBackground(Context context, ThemeTokens tokens, boolean glassOn) {
        float radius = ResUtil.dp2px(panelRadiusDp(context));
        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{withAlpha(tokens.colorSurfaceContainer(), glassOn ? 0xF8 : 0xFF),
                        withAlpha(tokens.colorSurface(), glassOn ? 0xF6 : 0xFF),
                        withAlpha(tokens.colorSurfaceContainer(), glassOn ? 0xF5 : 0xFF)});
        background.setCornerRadii(new float[]{radius, radius, radius, radius, 0f, 0f, 0f, 0f});
        background.setStroke(ResUtil.dp2px(1), withAlpha(tokens.colorOutline(), 0x66));
        return background;
    }

    /**
     * 分类/筛选 pill chip 的主题底+字色：几何沿用旧
     * selector_control_sheet_button（34dp 高、16dp 圆角，Material 风格
     * 收成 9dp 与 Flutter CategoryPillChip 一致），颜色成对走 token——
     * 常态 surfaceContainerHigh + onSurface，选中/激活
     * primaryContainer + onPrimaryContainer + 2dp primary 描边，
     * 按下/聚焦 surfaceContainerHighest。填充强制不透明：chip 压在
     * 面板上再透一层，海报字会从 chip 底透出来。
     * 每个 chip 一份新 drawable（有状态，不可共用）。
     */
    public static void applyPillChip(TextView chip, ThemeTokens tokens) {
        if (chip == null || tokens == null) return;
        float radius = ResUtil.dp2px("material".equals(uiStyle(chip.getContext())) ? 9 : 17);
        GradientDrawable pressed = shape(withAlpha(tokens.colorSurfaceContainerHighest(), 0xFF),
                tokens.colorPrimary(), 2, radius);
        GradientDrawable selected = shape(withAlpha(tokens.colorPrimaryContainer(), 0xFF),
                tokens.colorPrimary(), 2, radius);
        GradientDrawable def = shape(withAlpha(tokens.colorSurfaceContainerHigh(), 0xFF),
                tokens.colorOutlineVariant(), 1, radius);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{android.R.attr.state_activated}, selected);
        states.addState(new int[]{android.R.attr.state_selected}, selected);
        states.addState(new int[]{android.R.attr.state_focused}, pressed);
        states.addState(new int[]{}, def);
        chip.setBackground(new RippleDrawable(
                ColorStateList.valueOf(withAlpha(tokens.colorOnSurface(), 0x33)), states, null));
        chip.setTextColor(textColors(tokens, false));
        glassElevation(chip);
    }

    private static Drawable panelGradient(ThemeTokens tokens, float[] radii) {
        // Glass on: alpha follows the translucency slider within
        // a readable band floored at 0.92; off: fully solid.
        boolean glass = ThemeController.glassEnabled();
        float t = glass ? ThemeController.glassTranslucency() : 0f;
        // Alpha floor 0.92 (0xEB) on every stop, same as the station
        // panel: the old ladder bottomed at 0.72 at full translucency
        // and page text showed through the selection panel. Glass off
        // is fully solid (global-off = solid controls), not the old
        // translucent E6/D6/CC ladder.
        int hi = glass ? Math.max(0xF5, (int) (0xFF * (0.99f - 0.03f * t))) : 0xFF;
        int mid = glass ? Math.max(0xF5, (int) (0xFF * (0.98f - 0.03f * t))) : 0xFF;
        int lo = glass ? Math.max(0xF5, (int) (0xFF * (0.97f - 0.02f * t))) : 0xFF;
        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{withAlpha(tokens.colorSurfaceContainer(), hi),
                        withAlpha(tokens.colorSurface(), mid),
                        withAlpha(tokens.colorSurfaceContainer(), lo)});
        background.setCornerRadii(radii);
        background.setStroke(ResUtil.dp2px(1),
                ThemeController.glassEnabled() ? ThemeTokens.GLASS_OUTLINE
                        : withAlpha(tokens.colorOutline(), 0x66));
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
        chip.setBackground(chipBackground(chip.getContext(), tokens));
        chip.setTextColor(textColors(tokens, false));
        glassElevation(chip);
    }

    /** 整行条目（EPG/节目单行）的主题底：状态阶梯与 chip 一致，字色走 applyRowText。 */
    public static void applyRow(View row, ThemeTokens tokens) {
        if (row == null || tokens == null) return;
        row.setBackground(chipBackground(row.getContext(), tokens));
        glassElevation(row);
    }

    /**
     * 行内文字的主题字色：常态 onSurface（muted 时 onSurfaceVariant），
     * 选中/激活 onPrimaryContainer，禁用态半透明。子 view 需
     * duplicateParentState 才能跟随整行选中态。
     */
    public static void applyRowText(TextView text, ThemeTokens tokens, boolean muted) {
        if (text == null || tokens == null) return;
        text.setTextColor(textColors(tokens, muted));
    }

    /** 行尾小图标按钮（直播源的启动/密码图标）：主题底 + onSurface 图标色。 */
    public static void applyIconButton(ImageView icon, ThemeTokens tokens) {
        if (icon == null || tokens == null) return;
        icon.setBackground(chipBackground(icon.getContext(), tokens));
        glassElevation(icon);
        icon.setImageTintList(ColorStateList.valueOf(tokens.colorOnSurface()));
    }

    /** 面板标题/主文字：onSurface（不再是写死的白字/壁纸色）。 */
    public static void applyTitle(TextView text, ThemeTokens tokens) {
        if (text == null || tokens == null) return;
        text.setTextColor(tokens.colorOnSurface());
    }

    /** 面板次要文字（副标题/状态/数值）：onSurfaceVariant。 */
    public static void applyMuted(TextView text, ThemeTokens tokens) {
        if (text == null || tokens == null) return;
        text.setTextColor(tokens.colorOnSurfaceVariant());
    }

    /** 面板内裸图标（标题栏动作图标）：onSurface tint；玻璃开时加玻璃圆盘底 + rim，关时不加底。 */
    public static void applyIcon(ImageView icon, ThemeTokens tokens) {
        if (icon == null || tokens == null) return;
        icon.setImageTintList(ColorStateList.valueOf(tokens.colorOnSurface()));
        if (ThemeController.glassEnabled()) {
            icon.setBackground(chipBackground(icon.getContext(), tokens));
            glassElevation(icon);
        }
    }

    /** 输入框底：surfaceContainerHigh + outlineVariant 描边，圆角跟风格。 */
    public static Drawable inputBackground(Context context, ThemeTokens tokens) {
        return shape(tokens.colorSurfaceContainerHigh(), tokens.colorOutlineVariant(), 1,
                ResUtil.dp2px(chipRadiusDp(context)));
    }

    /** 标题栏底（TMDB 播放弹窗）：surfaceContainer 半透明，与面板同族。 */
    public static Drawable toolbarBackground(ThemeTokens tokens) {
        if (ThemeController.glassEnabled()) {
            // Same glass capsule treatment as shape(): soft top-light
            // gradient, translucency-slider alpha with a readability floor,
            // 1dp glass rim. Tokens may already be glass-derived, so the
            // alpha is recomputed from the slider instead of stacked.
            int alpha = Math.max(0xF5, (int) (0xFF * (1f - 0.04f * ThemeController.glassTranslucency())));
            int base = withAlpha(tokens.colorSurfaceContainer(), alpha);
            int light = blend(base, 0xFFFFFFFF, 0.22f);
            int shade = blend(base, 0xFF000000, 0.10f);
            GradientDrawable glass = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR, new int[]{light, base, shade});
            glass.setStroke(ResUtil.dp2px(1), ThemeTokens.GLASS_OUTLINE);
            return glass;
        }
        GradientDrawable background = new GradientDrawable();
        background.setColor(withAlpha(tokens.colorSurfaceContainer(), 0xFF));
        return background;
    }

    private static Drawable chipBackground(Context context, ThemeTokens tokens) {
        float radius = ResUtil.dp2px(chipRadiusDp(context));
        GradientDrawable pressed = shape(tokens.colorSurfaceContainerHighest(),
                tokens.colorPrimary(), 2, radius);
        GradientDrawable selected = shape(tokens.colorPrimaryContainer(),
                tokens.colorPrimary(), 2, radius);
        GradientDrawable def = shape(tokens.colorSurfaceContainerHigh(),
                tokens.colorOutlineVariant(), 1, radius);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{android.R.attr.state_activated}, selected);
        states.addState(new int[]{android.R.attr.state_selected}, selected);
        states.addState(new int[]{android.R.attr.state_focused}, pressed);
        states.addState(new int[]{}, def);
        return new RippleDrawable(
                ColorStateList.valueOf(withAlpha(tokens.colorOnSurface(), 0x33)), states, null);
    }

    private static ColorStateList textColors(ThemeTokens tokens, boolean muted) {
        int[][] textStates = new int[][]{
                new int[]{-android.R.attr.state_enabled},
                new int[]{android.R.attr.state_activated},
                new int[]{android.R.attr.state_selected},
                new int[]{}};
        int[] colors = new int[]{
                withAlpha(tokens.colorOnSurfaceVariant(), 0x99),
                tokens.colorOnPrimaryContainer(),
                tokens.colorOnPrimaryContainer(),
                muted ? tokens.colorOnSurfaceVariant() : tokens.colorOnSurface()};
        return new ColorStateList(textStates, colors);
    }

    private static GradientDrawable shape(int fill, int stroke, int strokeWidthDp, float radius) {
        if (ThemeController.glassEnabled()) {
            // Reference glass capsule: soft top-light gradient
            // (lighter at top-left, never a band across the face),
            // translucent fill with a readability floor, 1dp
            // highlight rim. Selected faces keep their accent
            // stroke; neutral faces take the glass outline.
            int alpha = Math.max(0xF0, (int) (0xFF * (1f - 0.05f * ThemeController.glassTranslucency())));
            int base = withAlpha(fill, alpha);
            int light = blend(base, 0xFFFFFFFF, 0.12f);
            GradientDrawable glass = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR, new int[]{light, base});
            glass.setCornerRadius(radius);
            int rim = strokeWidthDp > 1 ? stroke : ThemeTokens.GLASS_OUTLINE;
            glass.setStroke(ResUtil.dp2px(strokeWidthDp > 1 ? 2 : 1), rim);
            return glass;
        }
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(radius);
        shape.setStroke(ResUtil.dp2px(strokeWidthDp), stroke);
        return shape;
    }

    private static int blend(int color, int over, float amount) {
        int a = android.graphics.Color.alpha(color);
        int r = (int) (android.graphics.Color.red(color) * (1 - amount)
                + android.graphics.Color.red(over) * amount);
        int g = (int) (android.graphics.Color.green(color) * (1 - amount)
                + android.graphics.Color.green(over) * amount);
        int b = (int) (android.graphics.Color.blue(color) * (1 - amount)
                + android.graphics.Color.blue(over) * amount);
        return android.graphics.Color.argb(a, r, g, b);
    }

    /** Soft lift for glass chips/rows (reference panel shadow). */
    private static void glassElevation(View view) {
        view.setElevation(ThemeController.glassEnabled() ? ResUtil.dp2px(3) : 0);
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
