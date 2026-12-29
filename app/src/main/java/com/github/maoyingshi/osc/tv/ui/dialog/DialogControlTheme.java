package com.github.maoyingshi.osc.tv.ui.dialog;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.TextView;

import android.widget.Button;
import android.widget.ImageView;

import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.theme.UiStyleSwitchView;
import com.github.maoyingshi.osc.tv.utils.ResUtil;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.textfield.TextInputLayout;

/**
 * 同步类弹窗（局域网共享 / WebDAV / 一键同步）控件的主题取色。
 *
 * <p>这些弹窗的勾选框、输入框在布局里用的是静态色 selector
 * （{@code selector_lan_mesh_checkbox_focus}、{@code dialog_checkbox_tint}、
 * {@code selector_git_cloud_inline_focus} 等），而 {@code ThemeBinder} 只改写
 * 非状态色、状态 selector 一律跳过，于是自定义主题下文字跟着主题走、
 * 焦点底色和勾选色却停在静态色板，底字不成对（自定义深色主题配系统
 * 浅色时尤其明显）。这里在弹窗 initView 时按当前主题 token 把
 * 勾选色、焦点底、字色成对写入，几何（7dp 圆角、2dp 焦点描边）
 * 与原 selector 一致，默认主题下外观不变。
 */
public final class DialogControlTheme {

    private DialogControlTheme() {
    }

    public static ThemeTokens tokens() {
        return ThemeController.current();
    }

    /** 遍历弹窗视图树：勾选框全套主题色；inputs 为真时输入框一并处理。 */
    public static void applyToTree(View root, boolean inputs) {
        if (root == null) return;
        ThemeTokens tokens = tokens();
        applyToTree(root, tokens, inputs);
    }

    private static void applyToTree(View view, ThemeTokens tokens, boolean inputs) {
        if (view instanceof MaterialCheckBox box) applyCheckBox(box, tokens);
        else if (inputs && view instanceof EditText edit) applyInput(edit, tokens);
        else if (view instanceof ImageView image && isBareIcon(image)) applyIconButton(image, tokens);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                applyToTree(group.getChildAt(i), tokens, inputs);
            }
        }
    }

    /** 勾选框/单选钮：勾选色、焦点底、字色成对走主题 token。 */
    public static void applyCheckBox(CompoundButton button, ThemeTokens tokens) {
        if (button == null || tokens == null) return;
        // Paired checkbox colours: disabled was outlineVariant, which
        // under glass tokens is translucent and on light surfaces
        // near-invisible; disabled now takes onSurfaceVariant at 60%
        // (still reads as disabled, still visible), unchecked/checked
        // are forced opaque so the box and check never wash out.
        button.setButtonTintList(new ColorStateList(
                new int[][]{
                        new int[]{-android.R.attr.state_enabled},
                        new int[]{android.R.attr.state_checked},
                        new int[]{android.R.attr.state_focused},
                        new int[]{}},
                new int[]{
                        withAlpha(tokens.colorOnSurfaceVariant(), 0x99),
                        opaque(tokens.colorPrimary()),
                        opaque(tokens.colorPrimary()),
                        opaque(tokens.colorOnSurfaceVariant())}));
        button.setTextColor(textColors(tokens));
        button.setBackground(focusBackground(tokens));
    }

    /** 输入框：焦点底 primaryContainer 配 onPrimaryContainer 字，常态透明底配 onSurface。 */
    public static void applyInput(EditText edit, ThemeTokens tokens) {
        if (edit == null || tokens == null) return;
        edit.setBackground(focusBackground(tokens));
        edit.setTextColor(textColors(tokens));
        edit.setHintTextColor(tokens.colorOnSurfaceVariant());
    }

    /**
     * 描边输入框族（{@code selector_dialog_input} / {@code Widget.WebHTV.Input} /
     * TextInputLayout 盒）与多选勾选框的整树主题化：输入框底/描边/字/提示成对
     * 走 token，几何与原 selector 一致（8dp 圆角、常态 1dp outline、聚焦
     * 1.5dp primary，填充 surfaceContainerHighest）；勾选框只换勾选色与字色、
     * 保留行自带底（surface row 等）；图形开关重读界面风格。
     * TextInputLayout 内的输入框不另设底，改盒子的填充/描边/提示色，避免双框。
     */
    public static void applyOutlinedTree(View root) {
        if (root == null) return;
        applyOutlinedTree(root, tokens());
    }

    private static void applyOutlinedTree(View view, ThemeTokens tokens) {
        if (view instanceof UiStyleSwitchView switchView) switchView.refreshStyle();
        else if (view instanceof CompoundButton button) applyCheckBoxTint(button, tokens);
        else if (view instanceof EditText edit) applyInputOutlined(edit, tokens);
        else if (view instanceof ImageView image && isBareIcon(image)) applyIconButton(image, tokens);
        // Every button embossed: soft lift under glass, flat off.
        if (view instanceof Button button)
            button.setElevation(ThemeController.glassEnabled() ? ResUtil.dp2px(3) : 0);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                applyOutlinedTree(group.getChildAt(i), tokens);
            }
        }
    }

    /** 多选勾选框/单选钮：勾选色与字色走 token，背景保留行自带底。 */
    public static void applyCheckBoxTint(CompoundButton button, ThemeTokens tokens) {
        if (button == null || tokens == null) return;
        // Paired checkbox colours: disabled was outlineVariant, which
        // under glass tokens is translucent and on light surfaces
        // near-invisible; disabled now takes onSurfaceVariant at 60%
        // (still reads as disabled, still visible), unchecked/checked
        // are forced opaque so the box and check never wash out.
        button.setButtonTintList(new ColorStateList(
                new int[][]{
                        new int[]{-android.R.attr.state_enabled},
                        new int[]{android.R.attr.state_checked},
                        new int[]{android.R.attr.state_focused},
                        new int[]{}},
                new int[]{
                        withAlpha(tokens.colorOnSurfaceVariant(), 0x99),
                        opaque(tokens.colorPrimary()),
                        opaque(tokens.colorPrimary()),
                        opaque(tokens.colorOnSurfaceVariant())}));
        button.setTextColor(new ColorStateList(
                new int[][]{
                        new int[]{-android.R.attr.state_enabled},
                        new int[]{}},
                new int[]{
                        withAlpha(tokens.colorOnSurfaceVariant(), 0x99),
                        tokens.colorOnSurface()}));
    }

    /** 描边输入框：底/描边/字/提示成对；TextInputLayout 内只主题化盒子与字。 */
    public static void applyInputOutlined(EditText edit, ThemeTokens tokens) {
        if (edit == null || tokens == null) return;
        edit.setTextColor(tokens.colorOnSurface());
        edit.setHintTextColor(tokens.colorOnSurfaceVariant());
        if (edit.getParent() instanceof TextInputLayout layout) {
            layout.setBoxBackgroundColor(face(tokens.colorSurfaceContainerHighest()));
            layout.setBoxStrokeColorStateList(new ColorStateList(
                    new int[][]{
                            new int[]{android.R.attr.state_focused},
                            new int[]{}},
                    new int[]{tokens.colorPrimary(), readableOutline(tokens)}));
            layout.setHintTextColor(ColorStateList.valueOf(tokens.colorOnSurfaceVariant()));
            layout.setDefaultHintTextColor(ColorStateList.valueOf(tokens.colorOnSurfaceVariant()));
            return;
        }
        float radius = ResUtil.dp2px(8);
        GradientDrawable focused = new GradientDrawable();
        emboss(focused, face(tokens.colorSurfaceContainerHighest()));
        focused.setCornerRadius(radius);
        focused.setStroke(Math.max(1, Math.round(ResUtil.dp2px(1) * 1.5f)), tokens.colorPrimary());
        GradientDrawable normal = new GradientDrawable();
        emboss(normal, face(tokens.colorSurfaceContainerHighest()));
        normal.setCornerRadius(radius);
        normal.setStroke(ResUtil.dp2px(1), readableOutline(tokens));
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, normal);
        edit.setBackground(states);
    }

    /**
     * 固定浅色板写死字（#202124 一族）在主题底上的精确改写：只认已知字面量，
     * 按角色映射到 token；按钮/输入框/勾选框有自带底字配对，不碰。调用方须
     * 确认宿主底跟主题走（固定浅底上的成对文字不要套这个）。
     */
    public static void applyFixedTextTree(View root) {
        if (root == null) return;
        applyFixedTextTree(root, tokens());
    }

    private static void applyFixedTextTree(View view, ThemeTokens tokens) {
        if (view instanceof TextView text
                && !(view instanceof Button)
                && !(view instanceof EditText)
                && !(view instanceof CompoundButton)) {
            ColorStateList colors = text.getTextColors();
            int def = colors == null ? 0 : colors.getDefaultColor();
            int focused = colors == null ? def
                    : colors.getColorForState(new int[]{android.R.attr.state_focused}, def);
            Integer mapped = fixedTextRole(def, tokens);
            if (mapped != null) {
                if (focused != def && fixedTextRole(focused, tokens) != null) {
                    text.setTextColor(new ColorStateList(
                            new int[][]{
                                    new int[]{android.R.attr.state_focused},
                                    new int[]{android.R.attr.state_pressed},
                                    new int[]{}},
                            new int[]{fixedTextRole(focused, tokens),
                                    fixedTextRole(focused, tokens), mapped}));
                } else {
                    text.setTextColor(mapped);
                }
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                applyFixedTextTree(group.getChildAt(i), tokens);
            }
        }
    }

    private static Integer fixedTextRole(int color, ThemeTokens tokens) {
        return switch (color) {
            case 0xFF202124, 0xFF1A1C1E -> tokens.colorOnSurface();
            case 0xFF3C4043, 0xFF5F6368, 0xFF80868B, 0xFF44474F -> tokens.colorOnSurfaceVariant();
            case 0xFF174EA6, 0xFF0B57D0, 0xFF1A73E8 -> tokens.colorPrimary();
            case 0xFFB3261E, 0xFFC5221F -> tokens.colorError();
            case 0xFF146C2E, 0xFF137333 -> tokens.colorSuccess();
            default -> null;
        };
    }

    /**
     * 卡片行底（原 {@code selector_mpv_profile_card} 写死浅色）：10dp 圆角，
     * 常态 surface + outlineVariant 描边（muted 时 surfaceContainer），
     * 选中/聚焦 primaryContainer + 2dp focus 描边，字色由调用方配 onSurface。
     */
    public static void applyCard(View view, ThemeTokens tokens, boolean muted) {
        if (view == null || tokens == null) return;
        float radius = ResUtil.dp2px(10);
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(face(tokens.colorPrimaryContainer()));
        focused.setCornerRadius(radius);
        focused.setStroke(ResUtil.dp2px(2), tokens.colorFocus());
        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(face(tokens.colorPrimaryContainer()));
        pressed.setCornerRadius(radius);
        pressed.setStroke(ResUtil.dp2px(1), tokens.colorPrimary());
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(face(muted ? tokens.colorSurfaceContainer() : tokens.colorSurface()));
        normal.setCornerRadius(radius);
        normal.setStroke(ResUtil.dp2px(1), tokens.colorOutlineVariant());
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_selected}, focused);
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{}, normal);
        view.setBackground(states);
    }

    /**
     * 图标按钮（原 {@code selector_mpv_icon_button} 写死浅色焦点底 + 固定深色
     * 图标）：8dp 圆角，聚焦 primaryContainer 底 + 2dp focus 描边配
     * onPrimaryContainer 图标，常态透明底配 onSurfaceVariant 图标，成对走 token。
     */
    public static void applyIconButton(View view, ThemeTokens tokens) {
        if (view == null || tokens == null) return;
        float radius = ResUtil.dp2px(8);
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(face(tokens.colorPrimaryContainer()));
        focused.setCornerRadius(radius);
        focused.setStroke(ResUtil.dp2px(2), tokens.colorFocus());
        GradientDrawable normal = new GradientDrawable();
        // Glass on: bare icon buttons get a glass disc (translucent
        // surface face + 1dp rim) instead of floating icon-only;
        // off keeps the transparent face exactly as before.
        boolean glass = ThemeController.glassEnabled();
        emboss(normal, glass ? face(tokens.colorSurfaceContainer()) : 0x00000000);
        normal.setCornerRadius(radius);
        if (glass) normal.setStroke(ResUtil.dp2px(1), ThemeTokens.GLASS_OUTLINE);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        view.setBackground(states);
        view.setElevation(glass ? ResUtil.dp2px(3) : 0);
        if (view instanceof android.widget.ImageView image) {
            image.setImageTintList(new ColorStateList(
                    new int[][]{
                            new int[]{android.R.attr.state_focused},
                            new int[]{android.R.attr.state_pressed},
                            new int[]{}},
                    new int[]{tokens.colorOnPrimaryContainer(),
                            tokens.colorOnPrimaryContainer(), tokens.colorOnSurfaceVariant()}));
        }
    }

    /** 表头带底（原固定浅灰带）：surfaceContainer 实色无圆角，带内字配 onSurface。 */
    public static void applyBand(View view, ThemeTokens tokens) {
        if (view == null || tokens == null) return;
        GradientDrawable background = new GradientDrawable();
        background.setColor(face(tokens.colorSurfaceContainer()));
        view.setBackground(background);
    }

    /** 纯色分区底（如网页设置区）：surfaceContainer 实色 + 12dp 圆角，不再是静态色。 */
    public static void applySection(View section, ThemeTokens tokens) {
        if (section == null || tokens == null) return;
        GradientDrawable background = new GradientDrawable();
        background.setColor(face(tokens.colorSurfaceContainer()));
        background.setCornerRadius(ResUtil.dp2px(12));
        section.setBackground(background);
    }

    /** 分区内文字：主文字 onSurface、次要 onSurfaceVariant、链接色 primary。 */
    public static void applyText(TextView text, ThemeTokens tokens, boolean muted, boolean accent) {
        if (text == null || tokens == null) return;
        text.setTextColor(accent ? tokens.colorPrimary()
                : muted ? tokens.colorOnSurfaceVariant() : tokens.colorOnSurface());
    }

    /** 状态按钮的语义档（状态条 / 设备在线离线）：底、字、描边、图标成对。 */
    public enum StatusKind {
        NEUTRAL, SUCCESS, ERROR, INFO
    }

    /**
     * 弹窗按钮族（原 {@code R.color.dialog_*_button_*} 静态 selector）：selector
     * 里是基线 token 色，{@code ThemeBinder} 跳过状态 selector，自定义主题与
     * 系统明暗相反时 outlined 按钮浅字压白底 / 深字压深底。这里按当前主题
     * token 代码生成与 selector 同语义的 {@link ColorStateList}：底、字、
     * 描边、图标同一状态分支成对，默认主题下外观不变。描边宽度仍由调用方
     * 的工厂决定（close 类不设宽度则描边不画，与原来一致）。
     */
    public static void applyPrimaryButton(MaterialButton button, ThemeTokens tokens) {
        if (button == null || tokens == null) return;
        boolean glass = ThemeController.glassEnabled();
        button.setBackgroundTintList(bgStates(tokens.colorSurfaceContainerHighest(),
                tokens.colorPrimaryContainer(), tokens.colorPrimaryContainer(),
                glass ? tokens.colorPrimaryContainer() : tokens.colorPrimary()));
        setButtonTextAndIcon(button, buttonStates(tokens.colorOnSurfaceVariant(),
                tokens.colorOnPrimaryContainer(), tokens.colorOnPrimaryContainer(),
                glass ? tokens.colorOnPrimaryContainer() : tokens.colorOnPrimary()));
        applyGlassRim(button, null);
    }

    /**
     * Glass rim + soft lift shared by the whole dialog button family, same
     * treatment applyPrimaryButton always had. {@code focusedStroke} keeps a
     * semantic stroke (primary/error) on focused/pressed states so focus and
     * danger hierarchy survive; normal/disabled take the glass outline.
     * Glass off only clears the elevation this helper may have set earlier.
     */
    private static void applyGlassRim(MaterialButton button, Integer focusedStroke) {
        if (!ThemeController.glassEnabled()) {
            button.setElevation(0);
            return;
        }
        button.setStrokeColor(focusedStroke == null
                ? ColorStateList.valueOf(ThemeTokens.GLASS_OUTLINE)
                : buttonStates(ThemeTokens.GLASS_OUTLINE, focusedStroke, focusedStroke,
                        ThemeTokens.GLASS_OUTLINE));
        button.setStrokeWidth(ResUtil.dp2px(1));
        button.setElevation(ResUtil.dp2px(3));
    }

    /** tonal 按钮：常态 surfaceContainerHighest 底配 onSecondaryContainer 字，聚焦 secondaryContainer。 */
    public static void applyTonalButton(MaterialButton button, ThemeTokens tokens) {
        if (button == null || tokens == null) return;
        button.setBackgroundTintList(bgStates(tokens.colorSurfaceContainerHighest(),
                tokens.colorSecondaryContainer(), tokens.colorSecondaryContainer(),
                tokens.colorSurfaceContainerHighest()));
        setButtonTextAndIcon(button, buttonStates(tokens.colorOnSurfaceVariant(),
                tokens.colorOnSecondaryContainer(), tokens.colorOnSecondaryContainer(),
                tokens.colorOnSecondaryContainer()));
        applyGlassRim(button, tokens.colorPrimary());
        if (!ThemeController.glassEnabled()) button.setStrokeWidth(0);
    }

    /** outlined 按钮：常态透明底 + primary 字 + outline 描边，聚焦 primaryContainer 底 + primary 字 + primary 描边。 */
    public static void applyOutlinedButton(MaterialButton button, ThemeTokens tokens) {
        if (button == null || tokens == null) return;
        button.setBackgroundTintList(outlinedBackground(tokens));
        setButtonTextAndIcon(button, buttonStates(tokens.colorOnSurfaceVariant(),
                tokens.colorPrimary(), tokens.colorPrimary(), tokens.colorPrimary()));
        button.setStrokeColor(outlinedStroke(tokens));
        applyGlassRim(button, tokens.colorPrimary());
    }

    /**
     * segment / tab / 平台切换按钮（原写死 #0B57D0/#E8F0FE/#202124 一族）：
     * 选中 primary 底配 onPrimary 字，聚焦 primaryContainer 底配
     * onPrimaryContainer 字，常态 surface 底配 onSurface 字 + outlineVariant
     * 描边；状态次序与原 selector 一致（选中先于禁用）。
     */
    public static void applySegmentButton(MaterialButton button, ThemeTokens tokens) {
        if (button == null || tokens == null) return;
        boolean glass = ThemeController.glassEnabled();
        button.setBackgroundTintList(bgCheckedStates(
                glass ? tokens.colorPrimaryContainer() : tokens.colorPrimary(),
                tokens.colorSurfaceContainerHighest(), tokens.colorPrimaryContainer(),
                tokens.colorSurface()));
        setButtonTextAndIcon(button, checkedStates(
                glass ? tokens.colorOnPrimaryContainer() : tokens.colorOnPrimary(),
                tokens.colorOnSurfaceVariant(), tokens.colorOnPrimaryContainer(),
                tokens.colorOnSurface()));
        button.setStrokeColor(checkedStates(tokens.colorPrimary(),
                opaque(tokens.colorOutlineVariant()), tokens.colorPrimary(),
                opaque(tokens.colorOutlineVariant())));
    }

    /** danger 按钮：outlined 形态换 error 族，聚焦 errorContainer 底配 onErrorContainer 字。 */
    public static void applyDangerButton(MaterialButton button, ThemeTokens tokens) {
        if (button == null || tokens == null) return;
        button.setBackgroundTintList(bgStates(tokens.colorSurfaceContainerHighest(),
                tokens.colorErrorContainer(), tokens.colorErrorContainer(),
                ThemeController.glassEnabled() ? tokens.colorSurfaceContainer() : 0x00000000));
        setButtonTextAndIcon(button, buttonStates(tokens.colorOnSurfaceVariant(),
                tokens.colorOnErrorContainer(), tokens.colorOnErrorContainer(),
                tokens.colorError()));
        button.setStrokeColor(buttonStates(tokens.colorOutlineVariant(),
                tokens.colorError(), tokens.colorError(), tokens.colorError()));
        applyGlassRim(button, tokens.colorError());
    }

    /** close（×）按钮：outlined 底，字常态 onSurfaceVariant、聚焦 onPrimaryContainer。 */
    public static void applyCloseButton(MaterialButton button, ThemeTokens tokens) {
        if (button == null || tokens == null) return;
        button.setBackgroundTintList(outlinedBackground(tokens));
        setButtonTextAndIcon(button, buttonStates(
                withAlpha(tokens.colorOnSurfaceVariant(), 0x99),
                tokens.colorOnPrimaryContainer(), tokens.colorOnPrimaryContainer(),
                tokens.colorOnSurfaceVariant()));
        button.setStrokeColor(outlinedStroke(tokens));
        applyGlassRim(button, tokens.colorPrimary());
    }

    /** list 行按钮：outlined 底，字常态 onSurface、聚焦 onPrimaryContainer。 */
    public static void applyListButton(MaterialButton button, ThemeTokens tokens) {
        if (button == null || tokens == null) return;
        button.setBackgroundTintList(outlinedBackground(tokens));
        setButtonTextAndIcon(button, buttonStates(tokens.colorOnSurfaceVariant(),
                tokens.colorOnPrimaryContainer(), tokens.colorOnPrimaryContainer(),
                tokens.colorOnSurface()));
        button.setStrokeColor(outlinedStroke(tokens));
        applyGlassRim(button, tokens.colorPrimary());
    }

    /**
     * 状态按钮（状态条 / 设备行）：常态 container 底配 on*Container 字，
     * 聚焦翻实色配 on* 字（原写死色无聚焦态，TV 焦点无从分辨），
     * NEUTRAL 常态 surfaceContainerHighest 配 onSurfaceVariant、聚焦
     * secondaryContainer 配 onSecondaryContainer。
     */
    public static void applyStatusButton(MaterialButton button, ThemeTokens tokens, StatusKind kind) {
        if (button == null || tokens == null || kind == null) return;
        int normalBg;
        int normalFg;
        int focusedBg;
        int focusedFg;
        int stroke;
        switch (kind) {
            case SUCCESS -> {
                normalBg = tokens.colorSuccessContainer();
                normalFg = tokens.colorOnSuccessContainer();
                focusedBg = tokens.colorSuccess();
                focusedFg = tokens.colorOnSuccess();
                stroke = tokens.colorSuccess();
            }
            case ERROR -> {
                normalBg = tokens.colorErrorContainer();
                normalFg = tokens.colorOnErrorContainer();
                focusedBg = tokens.colorError();
                focusedFg = tokens.colorOnError();
                stroke = tokens.colorError();
            }
            case INFO -> {
                normalBg = tokens.colorPrimaryContainer();
                normalFg = tokens.colorOnPrimaryContainer();
                focusedBg = tokens.colorPrimary();
                focusedFg = tokens.colorOnPrimary();
                stroke = tokens.colorPrimary();
            }
            default -> {
                normalBg = tokens.colorSurfaceContainerHighest();
                normalFg = tokens.colorOnSurfaceVariant();
                focusedBg = tokens.colorSecondaryContainer();
                focusedFg = tokens.colorOnSecondaryContainer();
                stroke = tokens.colorOutlineVariant();
            }
        }
        button.setBackgroundTintList(bgStates(tokens.colorSurfaceContainerHighest(),
                focusedBg, focusedBg, normalBg));
        setButtonTextAndIcon(button, buttonStates(tokens.colorOnSurfaceVariant(),
                focusedFg, focusedFg, normalFg));
        button.setStrokeColor(buttonStates(tokens.colorOutlineVariant(),
                stroke, stroke, stroke));
        applyGlassRim(button, stroke);
    }

    /**
     * 文字链接按钮（如 ownerLink，原 #1967D2 + 固定浅色焦点底 selector）：
     * 字常态 primary、聚焦 onPrimaryContainer，底走 {@link #focusBackground}
     * 的 primaryContainer + focus 描边，底字成对。
     */
    public static void applyLinkButton(MaterialButton button, ThemeTokens tokens) {
        if (button == null || tokens == null) return;
        button.setBackground(focusBackground(tokens));
        setButtonTextAndIcon(button, buttonStates(tokens.colorOnSurfaceVariant(),
                tokens.colorOnPrimaryContainer(), tokens.colorOnPrimaryContainer(),
                tokens.colorPrimary()));
    }

    /**
     * 行内焦点底（原 {@code selector_git_cloud_inline_focus} 固定浅色）：
     * 聚焦 primaryContainer 底 + 2dp focus 描边、常态透明，与原 selector
     * 同几何；ImageView 另配图标色（常态 primary、聚焦 onPrimaryContainer）。
     * 宿主文字须已跟主题走，固定深字不要套这个。
     */
    public static void applyInlineFocus(View view, ThemeTokens tokens) {
        if (view == null || tokens == null) return;
        view.setBackground(focusBackground(tokens));
        if (view instanceof ImageView image) {
            image.setImageTintList(buttonStates(tokens.colorOnSurfaceVariant(),
                    tokens.colorOnPrimaryContainer(), tokens.colorOnPrimaryContainer(),
                    tokens.colorPrimary()));
        }
    }

    private static ColorStateList outlinedBackground(ThemeTokens tokens) {
        // Glass: normal face is the translucent surface container (tokens are
        // already glass-derived) instead of fully transparent, so the rim
        // reads as a glass capsule; off keeps the transparent outlined face.
        int normal = ThemeController.glassEnabled() ? tokens.colorSurfaceContainer() : 0x00000000;
        return bgStates(tokens.colorSurfaceContainerHighest(),
                tokens.colorPrimaryContainer(), tokens.colorPrimaryContainer(), normal);
    }

    private static ColorStateList outlinedStroke(ThemeTokens tokens) {
        return buttonStates(tokens.colorOutlineVariant(),
                tokens.colorPrimary(), tokens.colorPrimary(), tokens.colorOutline());
    }

    private static void setButtonTextAndIcon(MaterialButton button, ColorStateList colors) {
        button.setTextColor(colors);
        button.setIconTint(colors);
    }

    /** 按钮状态表：禁用 / 聚焦 / 按下 / 常态，与 dialog_*_button_* selector 同次序。 */
    private static ColorStateList buttonStates(int disabled, int focused, int pressed, int normal) {
        return new ColorStateList(
                new int[][]{
                        new int[]{-android.R.attr.state_enabled},
                        new int[]{android.R.attr.state_focused},
                        new int[]{android.R.attr.state_pressed},
                        new int[]{}},
                new int[]{disabled, focused, pressed, normal});
    }

    /** segment 状态表：选中 / 禁用 / 聚焦或按下 / 常态，与原 segment selector 同次序。 */
    private static ColorStateList checkedStates(int checked, int disabled, int focused, int normal) {
        return new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{-android.R.attr.state_enabled},
                        new int[]{android.R.attr.state_focused},
                        new int[]{android.R.attr.state_pressed},
                        new int[]{}},
                new int[]{checked, disabled, focused, focused, normal});
    }

    private static ColorStateList textColors(ThemeTokens tokens) {
        return new ColorStateList(
                new int[][]{
                        new int[]{-android.R.attr.state_enabled},
                        new int[]{android.R.attr.state_focused},
                        new int[]{android.R.attr.state_pressed},
                        new int[]{}},
                new int[]{
                        withAlpha(tokens.colorOnSurfaceVariant(), 0x99),
                        tokens.colorOnPrimaryContainer(),
                        tokens.colorOnPrimaryContainer(),
                        tokens.colorOnSurface()});
    }

    /**
     * Bare clickable icon (cast/episode/config/restore/ad-rule rows etc.):
     * clickable or focusable, small (<=56dp) and vector-drawn, so posters
     * and photos are never disc-backed or tinted by the tree walks above.
     */
    private static boolean isBareIcon(ImageView image) {
        if (!image.isClickable() && !image.isFocusable()) return false;
        // Leanback episode reverse sits on a fixed dark panel with a
        // white glyph + white focus ring; recolouring it to the theme
        // pair would vanish on that panel in light themes.
        try {
            if ("reverse".equals(image.getResources().getResourceEntryName(image.getId()))) return false;
        } catch (RuntimeException ignored) {
        }
        android.graphics.drawable.Drawable drawable = image.getDrawable();
        if (drawable == null) return false;
        int intrinsic = Math.max(drawable.getIntrinsicWidth(), drawable.getIntrinsicHeight());
        if (intrinsic > ResUtil.dp2px(56)) return false;
        android.view.ViewGroup.LayoutParams params = image.getLayoutParams();
        if (params != null && (params.width > ResUtil.dp2px(56) || params.height > ResUtil.dp2px(72))) return false;
        return drawable instanceof androidx.vectordrawable.graphics.drawable.VectorDrawableCompat
                || drawable instanceof android.graphics.drawable.VectorDrawable
                || drawable instanceof android.graphics.drawable.LayerDrawable
                || drawable instanceof android.graphics.drawable.StateListDrawable
                || drawable instanceof android.graphics.drawable.RippleDrawable;
    }

    /** 与原 selector 同几何：聚焦/按下 primaryContainer 底 + 2dp focus 描边；
     *  常态玻璃开时玻璃面 + rim（裸输入框/勾选框/行内图标不再无底），关时透明。 */
    private static StateListDrawable focusBackground(ThemeTokens tokens) {
        float radius = ResUtil.dp2px(7);
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(face(tokens.colorPrimaryContainer()));
        focused.setCornerRadius(radius);
        focused.setStroke(ResUtil.dp2px(2), tokens.colorFocus());
        GradientDrawable normal = new GradientDrawable();
        boolean glass = ThemeController.glassEnabled();
        emboss(normal, glass ? face(tokens.colorSurfaceContainer()) : 0x00000000);
        normal.setCornerRadius(radius);
        if (glass) normal.setStroke(ResUtil.dp2px(1), ThemeTokens.GLASS_OUTLINE);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }


    /**
     * Embossed glass face: vertical micro-gradient (lit top, shaded
     * foot) over the same floored tint, so buttons/capsules/inputs
     * read raised instead of flat. Alpha is preserved per stop; a
     * transparent face stays transparent (glass off zero change).
     */
    private static void emboss(GradientDrawable drawable, int color) {
        int alpha = (color >>> 24) & 0xFF;
        if (alpha == 0) {
            drawable.setColor(color);
            return;
        }
        drawable.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        drawable.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        drawable.setColors(new int[]{
                blend(color, 0xFFFFFFFF, 0.14f),
                color,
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
     * Control face on a glass panel: the token alpha is the
     * category composite target (panel/row/chip/selected from
     * ThemeTokens.glass), raised to at least chip so a
     * surface/container face still reads as a disc/card on the
     * panel; the painted alpha is solved from the panel alpha
     * (double-layer composite, no stacking toward opaque).
     * Glass off / translucency 0: opaque. A fully transparent
     * colour stays transparent (outlined normal state).
     */
    private static int face(int color) {
        int alpha = (color >>> 24) & 0xFF;
        if (alpha == 0) return color;
        if (!ThemeController.glassEnabled()) return color;
        float t = ThemeController.glassTranslucency();
        float composite = Math.max(alpha / 255f,
                ThemeTokens.alphaAt(ThemeTokens.CHIP_FULL_ALPHA, t));
        float panel = ThemeTokens.alphaAt(ThemeTokens.PANEL_FULL_ALPHA, t);
        return withAlpha(color,
                Math.round(255f * ThemeTokens.innerAlpha(composite, panel)));
    }

    private static int opaque(int color) {
        return color | 0xFF000000;
    }

    /** Outline that stays visible when the slot holds the glass sentinel. */
    private static int readableOutline(ThemeTokens tokens) {
        return (tokens.colorOutline() >>> 24) < 0xFF
                ? withAlpha(tokens.colorOnSurfaceVariant(), 0x99)
                : tokens.colorOutline();
    }

    /** buttonStates for background tints, with composite-solved face alpha. */
    private static ColorStateList bgStates(int disabled, int focused, int pressed, int normal) {
        return buttonStates(face(disabled), face(focused), face(pressed), face(normal));
    }

    /** checkedStates for background tints, with composite-solved face alpha. */
    private static ColorStateList bgCheckedStates(int checked, int disabled, int focused, int normal) {
        return checkedStates(face(checked), face(disabled), face(focused), face(normal));
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }
}
