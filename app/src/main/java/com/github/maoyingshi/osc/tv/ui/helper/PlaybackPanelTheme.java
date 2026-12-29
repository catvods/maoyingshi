package com.github.maoyingshi.osc.tv.ui.helper;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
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
 * （ThemeController.tokensForDetail），面板与 chip 的面统一走
 * {@link EmbossDrawable} 浮雕（垂直顶高光/底暗边 + 柔影，玻璃开/关
 * 都成立，区别只在填充 alpha 地板），色值取主题 surface 系，
 * 压在视频/海报上不透字。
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
        return panelGradient(context, tokens, new float[]{radius, radius, radius, radius, radius, radius, radius, radius});
    }

    /** 底部浮层背景：只有上两角圆角（与原 shape_dialog_control_glass_panel 一致），半径跟风格。 */
    public static Drawable sheetBackground(Context context, ThemeTokens tokens) {
        float radius = ResUtil.dp2px(panelRadiusDp(context));
        return panelGradient(context, tokens, new float[]{radius, radius, radius, radius, 0f, 0f, 0f, 0f});
    }

    /** 右侧抽屉背景：只有左两角圆角，半径跟风格。 */
    public static Drawable drawerBackground(Context context, ThemeTokens tokens) {
        float radius = ResUtil.dp2px(panelRadiusDp(context));
        return panelGradient(context, tokens, new float[]{radius, radius, 0f, 0f, 0f, 0f, radius, radius});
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
        // 与 panelGradient 同口径：玻璃开时 alpha 跟通透度滑杆
        // （255->0xE8 地板），关时全不透明。此前写死 0xFF，
        // 滑杆对筛选面板完全无效；地板 + 窗口模糊/scrim
        // （TypeFilterDialog）保证海报字不透出来叠字。
        boolean glass = glassOn && ThemeController.glassEnabled();
        float t = glass ? ThemeController.glassTranslucency() : 0f;
        int alpha = glass ? Math.max(0xF2, Math.round(0xFF * (1f - 0.05f * t))) : 0xFF;
        int fill = withAlpha(tokens.colorSurfaceContainer(), alpha);
        return new EmbossDrawable(fill, withAlpha(tokens.colorOutline(), 0x66),
                ResUtil.dp2px(1),
                new float[]{radius, radius, radius, radius, 0f, 0f, 0f, 0f},
                false, density(context));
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
        Drawable pressed = shape(chip.getContext(),
                withAlpha(tokens.colorSurfaceContainerHighest(), 0xFF),
                tokens.colorPrimary(), 2, radius, true);
        Drawable selected = shape(chip.getContext(),
                withAlpha(tokens.colorPrimaryContainer(), 0xFF),
                tokens.colorPrimary(), 2, radius, true);
        Drawable def = shape(chip.getContext(),
                withAlpha(tokens.colorSurfaceContainerHigh(), 0xFF),
                tokens.colorOutlineVariant(), 1, radius, false);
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

    private static Drawable panelGradient(Context context, ThemeTokens tokens, float[] radii) {
        // Glass on: alpha follows the translucency slider within
        // a readable band floored at 0xF5; off: fully solid. The
        // emboss face (top highlight / shaded foot) is drawn either
        // way — only the fill alpha changes, so panels never go
        // flat when the glass switch is off and never show the
        // text underneath when it is on.
        boolean glass = ThemeController.glassEnabled();
        float t = glass ? ThemeController.glassTranslucency() : 0f;
        // 跟随通透度滑杆全程：255 -> 0xE8 地板（约 64% 处触底，
        // 之后由窗口模糊半径 + scrim 继续随滑杆变，见
        // ThemeController.applyGlassWindowBlur / ControlDialog，
        // 地板保证详情文字不透出来叠字）。chip 恒不透明
        // （shape()/applyPillChip 的 0xFF），不跟滑杆透。
        // Translucency 0 is fully opaque; even at 100% the panel
        // stays at the 0xF2 floor so detail text never ghosts
        // through (slider travel shows in blur/scrim instead).
        int alpha = glass ? Math.max(0xF2, Math.round(0xFF * (1f - 0.05f * t))) : 0xFF;
        int fill = withAlpha(tokens.colorSurfaceContainer(), alpha);
        int stroke = glass ? ThemeTokens.GLASS_OUTLINE
                : withAlpha(tokens.colorOutline(), 0x66);
        return new EmbossDrawable(fill, stroke, ResUtil.dp2px(1), radii,
                false, density(context));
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
        return shape(context, tokens.colorSurfaceContainerHigh(),
                tokens.colorOutlineVariant(), 1,
                ResUtil.dp2px(chipRadiusDp(context)), false);
    }

    /** 标题栏底（TMDB 播放弹窗）：surfaceContainer 浮雕面，与面板同族、不透字。 */
    public static Drawable toolbarBackground(Context context, ThemeTokens tokens) {
int alpha = 0xFF;
        int fill = withAlpha(tokens.colorSurfaceContainer(), alpha);
        int stroke = ThemeController.glassEnabled() ? ThemeTokens.GLASS_OUTLINE
                : withAlpha(tokens.colorOutlineVariant(), 0x80);
        return new EmbossDrawable(fill, stroke, ResUtil.dp2px(1), 0f,
                false, density(context));
    }

    /** 旧签名兼容：无 Context 时密度按 2 估，浮雕线宽略粗但不崩。 */
    public static Drawable toolbarBackground(ThemeTokens tokens) {
int alpha = 0xFF;
        int fill = withAlpha(tokens.colorSurfaceContainer(), alpha);
        int stroke = ThemeController.glassEnabled() ? ThemeTokens.GLASS_OUTLINE
                : withAlpha(tokens.colorOutlineVariant(), 0x80);
        return new EmbossDrawable(fill, stroke, ResUtil.dp2px(1), 0f, false, 2f);
    }

    private static Drawable chipBackground(Context context, ThemeTokens tokens) {
        float radius = ResUtil.dp2px(chipRadiusDp(context));
        Drawable pressed = shape(context, tokens.colorSurfaceContainerHighest(),
                tokens.colorPrimary(), 2, radius, true);
        Drawable selected = shape(context, tokens.colorPrimaryContainer(),
                tokens.colorPrimary(), 2, radius, true);
        Drawable def = shape(context, tokens.colorSurfaceContainerHigh(),
                tokens.colorOutlineVariant(), 1, radius, false);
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

    /**
     * chip/行/图标按钮的浮雕面：玻璃开时填充 alpha 跟通透度滑杆但
     * 地板 0xF0（压在面板上再透一层，海报字会从 chip 底透出来），
     * 关时全不透明；两种情况都画顶高光/底暗边，选中态加强一档且
     * 保留 accent 描边，常态描边走玻璃 rim / outlineVariant。
     */
    private static Drawable shape(Context context, int fill, int stroke,
                                  int strokeWidthDp, float radius, boolean selected) {
        boolean glass = ThemeController.glassEnabled();
int alpha = 0xFF;
        int base = withAlpha(fill, alpha);
        int rim = strokeWidthDp > 1 ? stroke
                : (glass ? ThemeTokens.GLASS_OUTLINE : stroke);
        return new EmbossDrawable(base, rim, ResUtil.dp2px(strokeWidthDp),
                radius, selected, density(context));
    }

    private static float density(Context context) {
        return context == null ? 2f
                : context.getResources().getDisplayMetrics().density;
    }

    /**
     * 浮雕柔影：玻璃开/关都给（关时面是实色浮雕，影子是它离开面板
     * 的唯一深度线索）；3dp 与 Flutter chip 的 offset 3/blur 9 同档，
     * 列表行靠 RepaintBoundary 等价物（硬件层）滚动不重绘影子形状。
     */
    private static void glassElevation(View view) {
        view.setElevation(ResUtil.dp2px(3));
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
