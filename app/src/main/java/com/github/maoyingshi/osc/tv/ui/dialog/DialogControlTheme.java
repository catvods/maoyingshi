package com.github.maoyingshi.osc.tv.ui.dialog;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.TextView;

import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.utils.ResUtil;
import com.google.android.material.checkbox.MaterialCheckBox;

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
final class DialogControlTheme {

    private DialogControlTheme() {
    }

    static ThemeTokens tokens() {
        return ThemeController.current();
    }

    /** 遍历弹窗视图树：勾选框全套主题色；inputs 为真时输入框一并处理。 */
    static void applyToTree(View root, boolean inputs) {
        if (root == null) return;
        ThemeTokens tokens = tokens();
        applyToTree(root, tokens, inputs);
    }

    private static void applyToTree(View view, ThemeTokens tokens, boolean inputs) {
        if (view instanceof MaterialCheckBox box) applyCheckBox(box, tokens);
        else if (inputs && view instanceof EditText edit) applyInput(edit, tokens);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                applyToTree(group.getChildAt(i), tokens, inputs);
            }
        }
    }

    /** 勾选框/单选钮：勾选色、焦点底、字色成对走主题 token。 */
    static void applyCheckBox(CompoundButton button, ThemeTokens tokens) {
        if (button == null || tokens == null) return;
        button.setButtonTintList(new ColorStateList(
                new int[][]{
                        new int[]{-android.R.attr.state_enabled},
                        new int[]{android.R.attr.state_checked},
                        new int[]{android.R.attr.state_focused},
                        new int[]{}},
                new int[]{
                        tokens.colorOutlineVariant(),
                        tokens.colorPrimary(),
                        tokens.colorPrimary(),
                        tokens.colorOnSurfaceVariant()}));
        button.setTextColor(textColors(tokens));
        button.setBackground(focusBackground(tokens));
    }

    /** 输入框：焦点底 primaryContainer 配 onPrimaryContainer 字，常态透明底配 onSurface。 */
    static void applyInput(EditText edit, ThemeTokens tokens) {
        if (edit == null || tokens == null) return;
        edit.setBackground(focusBackground(tokens));
        edit.setTextColor(textColors(tokens));
        edit.setHintTextColor(tokens.colorOnSurfaceVariant());
    }

    /** 纯色分区底（如网页设置区）：surfaceContainer 实色 + 12dp 圆角，不再是静态色。 */
    static void applySection(View section, ThemeTokens tokens) {
        if (section == null || tokens == null) return;
        GradientDrawable background = new GradientDrawable();
        background.setColor(tokens.colorSurfaceContainer());
        background.setCornerRadius(ResUtil.dp2px(12));
        section.setBackground(background);
    }

    /** 分区内文字：主文字 onSurface、次要 onSurfaceVariant、链接色 primary。 */
    static void applyText(TextView text, ThemeTokens tokens, boolean muted, boolean accent) {
        if (text == null || tokens == null) return;
        text.setTextColor(accent ? tokens.colorPrimary()
                : muted ? tokens.colorOnSurfaceVariant() : tokens.colorOnSurface());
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

    /** 与原 selector 同几何：聚焦/按下 primaryContainer 底 + 2dp focus 描边，常态透明。 */
    private static StateListDrawable focusBackground(ThemeTokens tokens) {
        float radius = ResUtil.dp2px(7);
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(tokens.colorPrimaryContainer());
        focused.setCornerRadius(radius);
        focused.setStroke(ResUtil.dp2px(2), tokens.colorFocus());
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(0x00000000);
        normal.setCornerRadius(radius);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }
}
