package com.github.maoyingshi.osc.tv.theme;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;

import androidx.annotation.NonNull;

/**
 * 直播页（mobile 竖屏嵌入模式）与直播设置面板的主题接线。
 *
 * <p>只覆盖「不在视频画面上」的那部分：竖屏时视频下方的列表区（背景、TV 卡片、分组/频道/EPG 行）
 * 与从它打开的设置面板（{@code LiveControlDialog}）。横屏/旋转后菜单浮在视频上时
 * （{@code liveMenuOverlay}）保持原样：列表仍是 {@link LiveListScrim} 黑遮罩、行文字仍是白色，
 * 因为那时的底材是视频画面而不是主题表面，改成主题色会不可读；视频区的控制条同理不动。
 *
 * <p>做法沿用 {@link LiveListScrim}/{@link PlaybackMenuScrim} 的先例：编译期 XML 画不出的
 * token 颜色在运行时从 {@link ThemeController#current()} 取，画成 drawable。纯颜色决策是
 * {@code static int} 方法（见同包的 LiveTvThemeTest），不依赖 Android 运行时即可断言；
 * drawable 组装另外走同名方法。深色档的取值贴近改动前的深色外观（不透明的深容器色代替
 * 原先压在深壁纸上的半透明黑）；浅色档则按 token 走浅色表面，这正是本次要修的缺口。
 * 选中行沿用「易读」档已有的 {@code ?attr/colorSecondaryContainer} 同色。
 */
public final class LiveTvTheme {

    /** 行/卡片圆角；与 {@code shape_live.xml} 的 4dp 一致。 */
    public static final float ROW_CORNER_DP = 4f;
    /** 设置面板顶部圆角；与 {@code shape_dialog_control_glass_panel.xml} 的 22dp 一致。 */
    public static final float PANEL_CORNER_DP = 22f;
    /** 设置面板 pill 圆角；与 {@code selector_control_sheet_button.xml} 的 16dp 一致。 */
    public static final float PILL_CORNER_DP = 16f;
    /** 行/卡片/面板描边宽度；与 {@code shape_live.xml} 的 1dp 一致。 */
    public static final float STROKE_DP = 1f;
    /** pill 选中态描边宽度；与 {@code selector_control_sheet_button.xml} 的 2dp 一致。 */
    public static final float PILL_SELECTED_STROKE_DP = 2f;

    private LiveTvTheme() {
    }

    // ------------------------------------------------------------------ 纯颜色决策

    /** 嵌入模式列表容器底色：整页底色，恒不透明（页面底不是玻璃面）。 */
    public static int listBackground(@NonNull ThemeTokens tokens) {
        return tokens.colorSurface() | 0xFF000000;
    }

    /** TV 卡片底色。 */
    public static int cardFill(@NonNull ThemeTokens tokens) {
        return tokens.colorSurfaceContainerHigh();
    }

    /** 行底色。「通透」档用容器色，「易读」档用高一级的容器色（更实、更易读）。 */
    public static int rowFill(@NonNull ThemeTokens tokens, boolean classic) {
        return classic ? tokens.colorSurfaceContainerHigh() : tokens.colorSurfaceContainer();
    }

    /** 行选中底色；与「易读」档已有的 {@code ?attr/colorSecondaryContainer} 同色。 */
    public static int rowFillSelected(@NonNull ThemeTokens tokens) {
        return tokens.colorSecondaryContainer();
    }

    /** 行按下底色。 */
    public static int rowFillPressed(@NonNull ThemeTokens tokens) {
        return tokens.colorSurfaceContainerHighest();
    }

    /** 行文字色（常态）。 */
    public static int rowText(@NonNull ThemeTokens tokens) {
        return tokens.colorOnSurface();
    }

    /** 行文字色（选中态，与选中底色配对）。 */
    public static int rowTextSelected(@NonNull ThemeTokens tokens) {
        return tokens.colorOnSecondaryContainer();
    }

    /** 设置面板渐变上沿。 */
    public static int panelTop(@NonNull ThemeTokens tokens) {
        return panelFace(tokens.colorSurfaceContainerHigh());
    }

    // Sheet face: panel category (alpha 0.30 at translucency
    // 100%, opaque at 0% / glass off), same contract as
    // PlaybackPanelTheme. Anti-ghosting is the window scrim +
    // minimum blur (ThemeController.applyGlassWindowEffects,
    // re-applied after the live dialogs clear FLAG_DIM_BEHIND).
    private static int panelFace(int color) {
        int alpha = ThemeController.glassEnabled()
                ? ThemeTokens.alphaByte(ThemeTokens.PANEL_FULL_ALPHA,
                        ThemeController.glassTranslucency())
                : 0xFF;
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    /** Pill face solved against the panel (composite target). */
    private static int pillFace(int color, float fullAlpha) {
        if (!ThemeController.glassEnabled()) return color | 0xFF000000;
        float t = ThemeController.glassTranslucency();
        float composite = ThemeTokens.alphaAt(fullAlpha, t);
        float panel = ThemeTokens.alphaAt(ThemeTokens.PANEL_FULL_ALPHA, t);
        int alpha = Math.round(255f * ThemeTokens.innerAlpha(composite, panel));
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    /** 设置面板渐变下沿。 */
    public static int panelBottom(@NonNull ThemeTokens tokens) {
        return panelFace(tokens.colorSurfaceContainer());
    }

    /** pill 底色（常态）：chip 类别，与面板复合拉满 0.50。 */
    public static int pillFill(@NonNull ThemeTokens tokens) {
        return pillFace(tokens.colorSurfaceContainerHighest(),
                ThemeTokens.CHIP_FULL_ALPHA);
    }

    /** pill 底色（选中态，与选中文字配对）：选中类别，复合拉满 0.55。 */
    public static int pillFillSelected(@NonNull ThemeTokens tokens) {
        return pillFace(tokens.colorSecondaryContainer(),
                ThemeTokens.SELECTED_FULL_ALPHA);
    }

    /** pill 文字色（常态）。 */
    public static int pillText(@NonNull ThemeTokens tokens) {
        return tokens.colorOnSurface();
    }

    /** pill 文字色（选中态）。 */
    public static int pillTextSelected(@NonNull ThemeTokens tokens) {
        return tokens.colorOnSecondaryContainer();
    }

    /** 分组标题文字色。 */
    public static int titleText(@NonNull ThemeTokens tokens) {
        return tokens.colorOnSurfaceVariant();
    }

    /** 行/卡片/面板/pill 的描边色。 */
    public static int stroke(@NonNull ThemeTokens tokens) {
        return tokens.colorOutlineVariant();
    }

    // ------------------------------------------------------------------ drawable 组装

    /** 嵌入模式列表容器背景：纯色表面。 */
    public static Drawable listBackgroundDrawable(@NonNull ThemeTokens tokens) {
        return new ColorDrawable(listBackground(tokens));
    }

    /** TV 卡片背景：高容器色实心 + 描边。 */
    public static GradientDrawable cardBackground(@NonNull ThemeTokens tokens, float density) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(cardFill(tokens));
        drawable.setCornerRadius(ROW_CORNER_DP * density);
        drawable.setStroke(Math.max(1, Math.round(STROKE_DP * density)), stroke(tokens));
        return drawable;
    }

    /**
     * 行背景：按下/选中/常态三态。包一层涟漪做按下反馈，涟漪色取当前主题的
     * {@code ?attr/colorControlHighlight}（取不到时回落到 12% 黑）。
     */
    public static Drawable rowBackground(@NonNull Context context, @NonNull ThemeTokens tokens,
                                         boolean classic) {
        float density = context.getResources().getDisplayMetrics().density;
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},
                rowShape(rowFillPressed(tokens), tokens, density));
        states.addState(new int[]{android.R.attr.state_selected},
                rowShape(rowFillSelected(tokens), tokens, density));
        states.addState(new int[]{},
                rowShape(rowFill(tokens, classic), tokens, density));
        return new RippleDrawable(ColorStateList.valueOf(rippleColor(context)),
                states, rowShape(Color.WHITE, tokens, density));
    }

    private static GradientDrawable rowShape(int fill, @NonNull ThemeTokens tokens, float density) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(ROW_CORNER_DP * density);
        drawable.setStroke(Math.max(1, Math.round(STROKE_DP * density)), stroke(tokens));
        return drawable;
    }

    /** 行文字色：选中态配选中底，余下常态。 */
    public static ColorStateList rowTextColors(@NonNull ThemeTokens tokens) {
        return new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_selected}, new int[]{}},
                new int[]{rowTextSelected(tokens), rowText(tokens)});
    }

    /** 设置面板背景：高容器色到容器色的纵向渐变，顶部圆角 + 描边。 */
    public static GradientDrawable panelBackground(@NonNull ThemeTokens tokens, float density) {
        GradientDrawable drawable = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{panelTop(tokens), panelBottom(tokens)});
        float radius = PANEL_CORNER_DP * density;
        drawable.setCornerRadii(new float[]{radius, radius, radius, radius, 0f, 0f, 0f, 0f});
        drawable.setStroke(Math.max(1, Math.round(STROKE_DP * density)), stroke(tokens));
        return drawable;
    }

    /**
     * pill 背景：选中态用次容器色 + 2dp 描边，常态用最高容器色 + 1dp 描边，包一层涟漪。
     * 选中态与「易读」行选中同色，整页只有一个选中语义。
     */
    public static Drawable pillBackground(@NonNull Context context, @NonNull ThemeTokens tokens) {
        float density = context.getResources().getDisplayMetrics().density;
        StateListDrawable states = new StateListDrawable();
        GradientDrawable selected = new GradientDrawable();
        selected.setColor(pillFillSelected(tokens));
        selected.setCornerRadius(PILL_CORNER_DP * density);
        selected.setStroke(Math.max(1, Math.round(PILL_SELECTED_STROKE_DP * density)), stroke(tokens));
        states.addState(new int[]{android.R.attr.state_selected}, selected);
        GradientDrawable rest = new GradientDrawable();
        rest.setColor(pillFill(tokens));
        rest.setCornerRadius(PILL_CORNER_DP * density);
        rest.setStroke(Math.max(1, Math.round(STROKE_DP * density)), stroke(tokens));
        states.addState(new int[]{}, rest);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor(context)),
                states, pillMask(density));
    }

    private static GradientDrawable pillMask(float density) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(PILL_CORNER_DP * density);
        return mask;
    }

    /** pill 文字色：选中态配选中底，禁用态次级文字，余下常态。 */
    public static ColorStateList pillTextColors(@NonNull ThemeTokens tokens) {
        return new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_selected},
                        new int[]{-android.R.attr.state_enabled},
                        new int[]{}},
                new int[]{pillTextSelected(tokens), titleText(tokens), pillText(tokens)});
    }

    private static int rippleColor(Context context) {
        if (context == null) return 0x1F000000;
        TypedValue value = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.colorControlHighlight, value, true)
                && value.type >= TypedValue.TYPE_FIRST_COLOR_INT
                && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            return value.data;
        }
        return 0x1F000000;
    }
}
