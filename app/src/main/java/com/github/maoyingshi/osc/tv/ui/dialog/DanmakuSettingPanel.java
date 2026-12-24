package com.github.maoyingshi.osc.tv.ui.dialog;

import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.media3.ui.danmaku.DanmakuConfig;

import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.databinding.DialogDanmakuSettingBinding;
import com.github.maoyingshi.osc.tv.player.PlayerManager;
import com.github.maoyingshi.osc.tv.setting.DanmakuSetting;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;
import com.github.maoyingshi.osc.tv.utils.SliderUtil;
import com.github.maoyingshi.osc.tv.utils.Util;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.github.maoyingshi.osc.tv.theme.UiStyleSwitchView;
import com.google.android.material.slider.Slider;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntUnaryOperator;
import java.util.function.LongConsumer;

final class DanmakuSettingPanel {

    private final DialogDanmakuSettingBinding binding;
    @Nullable private final PlayerManager player;
    private final DanmakuFontSelector fontSelector;
    private final LongConsumer timeOffsetListener = this::onTimeOffsetChanged;
    private int currentTab;
    private boolean released;
    private final Runnable applyRichRatio = this::applyConfig;
    private boolean listenerRegistered;
    private boolean richRatioPending;

    DanmakuSettingPanel(DialogDanmakuSettingBinding binding, @Nullable PlayerManager player) {
        this(binding, player, null);
    }

    DanmakuSettingPanel(DialogDanmakuSettingBinding binding, @Nullable PlayerManager player, @Nullable DanmakuFontSelector fontSelector) {
        this.binding = binding;
        this.player = player;
        this.fontSelector = fontSelector != null ? fontSelector : new DanmakuFontSelector(null, this::onFontSelected);
    }

    void bind() {
        released = false;
        bindAppearance();
        bindTiming();
        bindDensity();
        bindDisplay();
        bindTabs();
        applySheetColors();
        showTab(0);
        binding.tabAppearance.requestFocus();
        binding.reset.setOnClickListener(this::onReset);
        binding.reset.setOnLongClickListener(this::onResetLong);
        if (isPlayerAvailable() && !listenerRegistered) {
            listenerRegistered = true;
            player.addDanmakuTimeOffsetListener(timeOffsetListener);
        }
    }

    void release() {
        if (released) return;
        if (richRatioPending) applyConfig();
        released = true;
        if (listenerRegistered && player != null) {
            listenerRegistered = false;
            player.removeDanmakuTimeOffsetListener(timeOffsetListener);
        }
        fontSelector.release();
    }

    void onFontSelected(String fontKey) {
        if (released) return;
        DanmakuSetting.putFontKey(fontKey);
        applyConfig();
    }

    private void bindAppearance() {
        var appearance = binding.appearance;
        setupSwitch(appearance.textBoldSwitch, DanmakuSetting.isTextBold(), DanmakuSetting::putTextBold);
        setupFloat(appearance.textSizeSlider, appearance.textSizeValue, DanmakuSetting.getTextScale(), "%.1f", DanmakuSetting::putTextScale);
        setupFloat(appearance.alphaSlider, appearance.alphaValue, DanmakuSetting.getTransparency(), "%.2f", DanmakuSetting::putTransparency);
        setupFloat(appearance.shadowAlphaSlider, appearance.shadowAlphaValue, DanmakuSetting.getShadowTransparency(), "%.2f", DanmakuSetting::putShadowTransparency);
        setupFloat(appearance.strokeWidthSlider, appearance.strokeWidthValue, DanmakuSetting.getStrokeWidthMultiplier(), "%.2f", DanmakuSetting::putStrokeWidthMultiplier);
        setupFloat(appearance.projectionOffsetXSlider, appearance.projectionOffsetXValue, DanmakuSetting.getProjectionOffsetX(), "%.2f", DanmakuSetting::putProjectionOffsetX);
        setupFloat(appearance.projectionOffsetYSlider, appearance.projectionOffsetYValue, DanmakuSetting.getProjectionOffsetY(), "%.2f", DanmakuSetting::putProjectionOffsetY);
        setupFloat(appearance.projectionAlphaSlider, appearance.projectionAlphaValue, DanmakuSetting.getProjectionTransparency(), "%.2f", DanmakuSetting::putProjectionTransparency);
        setupChoice(DanmakuSetting.getStyleMode(), this::styleChipForMode, this::styleModeForChip, this::onStyleModeChanged, appearance.styleNone, appearance.styleShadow, appearance.styleStroke, appearance.styleProjection);
        setupChoice(DanmakuSetting.getColorMode(), this::colorChipForMode, this::colorModeForChip, this::onColorModeChanged, appearance.colorDefault, appearance.colorColorful, appearance.colorGradient);
        setupSwitch(appearance.richStyleSwitch, DanmakuSetting.isRichStyleEnabled(), DanmakuSetting::putRichStyleEnabled, this::updateRichStyleControls);
        setupChoice(DanmakuSetting.getRichStyleStrength(), this::richStyleStrengthChipForMode, this::richStyleStrengthModeForChip, this::onRichStyleStrengthChanged, appearance.richStyleStrengthStatic, appearance.richStyleStrengthLocal, appearance.richStyleStrengthEnhanced);
        setupInt(appearance.richStyleRatioSlider, appearance.richStyleRatioValue, DanmakuSetting.getRichStyleRatio(), this::percentText, DanmakuSetting::putRichStyleRatio);
        updateStyleSubSettings(DanmakuSetting.getStyleMode());
        updateColorOverrideHint(DanmakuSetting.getColorMode());
        updateRichStyleControls();
        fontSelector.bind(appearance.fontGroup, DanmakuSetting.getFontKey());
    }

    private void bindTiming() {
        var timing = binding.timing;
        setupTimeOffset(timing.timeOffsetSlider, timing.timeOffsetValue, getPlayerTimeOffsetMs());
        setupMs(timing.durationSlider, timing.durationValue, DanmakuSetting.getDurationMs(), DanmakuSetting::putDurationMs);
        setupMs(timing.fixedDurationSlider, timing.fixedDurationValue, DanmakuSetting.getFixedDurationMs(), DanmakuSetting::putFixedDurationMs);
    }

    private void setupTimeOffset(Slider slider, TextView label, long initialMs) {
        Function<Float, String> formatter = value -> String.format(Locale.getDefault(), "%.1fs", value / 1000f);
        float clamped = SliderUtil.snap(slider, initialMs);
        slider.clearOnChangeListeners();
        slider.setLabelFormatter(formatter::apply);
        SliderUtil.setValue(slider, clamped);
        label.setText(formatter.apply(clamped));
        slider.addOnChangeListener((source, value, fromUser) -> {
            if (!fromUser || released) return;
            label.setText(formatter.apply(value));
            if (isPlayerAvailable()) player.setDanmakuTimeOffsetMs((long) value);
        });
    }

    private void onTimeOffsetChanged(long offsetMs) {
        if (released) return;
        Slider slider = binding.timing.timeOffsetSlider;
        float clamped = SliderUtil.snap(slider, offsetMs);
        SliderUtil.setValue(slider, clamped);
        binding.timing.timeOffsetValue.setText(String.format(Locale.getDefault(), "%.1fs", clamped / 1000f));
    }

    private long getPlayerTimeOffsetMs() {
        return isPlayerAvailable() ? player.getDanmakuTimeOffsetMs() : 0L;
    }

    private boolean isPlayerAvailable() {
        return player != null && !player.isReleased();
    }

    private void bindDensity() {
        var density = binding.density;
        setupInt(density.maxOnScreenSlider, density.maxOnScreenValue, DanmakuSetting.getMaxOnScreen(), String::valueOf, DanmakuSetting::putMaxOnScreen);
        setupFloat(density.scrollAreaSlider, density.scrollAreaValue, DanmakuSetting.getScrollAreaRatio(), "%.2f", DanmakuSetting::putScrollAreaRatio);
        setupFloat(density.scrollGapSlider, density.scrollGapValue, DanmakuSetting.getScrollGapRatio(), "%.1f", DanmakuSetting::putScrollGapRatio);
        setupFloat(density.lineSpacingSlider, density.lineSpacingValue, DanmakuSetting.getLineSpacing(), "%.1f", DanmakuSetting::putLineSpacing);
        setupInt(density.maxScrollLinesSlider, density.maxScrollLinesValue, DanmakuSetting.getMaxScrollLines(), this::linesText, DanmakuSetting::putMaxScrollLines);
        setupInt(density.maxTopLinesSlider, density.maxTopLinesValue, DanmakuSetting.getMaxTopLines(), this::linesText, DanmakuSetting::putMaxTopLines);
        setupInt(density.maxBottomLinesSlider, density.maxBottomLinesValue, DanmakuSetting.getMaxBottomLines(), this::linesText, DanmakuSetting::putMaxBottomLines);
        updateDependentControls();
    }

    private void bindDisplay() {
        var display = binding.display;
        setupSwitch(display.showScrollSwitch, DanmakuSetting.isShowScroll(), DanmakuSetting::putShowScroll, this::updateDependentControls);
        setupSwitch(display.showTopSwitch, DanmakuSetting.isShowTop(), DanmakuSetting::putShowTop, this::updateDependentControls);
        setupSwitch(display.showBottomSwitch, DanmakuSetting.isShowBottom(), DanmakuSetting::putShowBottom, this::updateDependentControls);
        setupSwitch(display.showReverseSwitch, DanmakuSetting.isShowReverse(), DanmakuSetting::putShowReverse, this::updateDependentControls);
        setupSwitch(display.showPositionedSwitch, DanmakuSetting.isShowPositioned(), DanmakuSetting::putShowPositioned, null);
        setupSwitch(display.showSubtitleSwitch, DanmakuSetting.isShowSubtitle(), DanmakuSetting::putShowSubtitle, null);
        setupSwitch(display.showSpecialSwitch, DanmakuSetting.isShowSpecial(), DanmakuSetting::putShowSpecial, null);
    }

    private void bindTabs() {
        TextView[] tabs = {binding.tabAppearance, binding.tabTiming, binding.tabDensity, binding.tabDisplay};
        for (TextView tab : tabs) {
            checkOnFocus(tab);
        }
        for (int i = 0; i < tabs.length; i++) {
            int index = i;
            tabs[i].setOnClickListener(view -> showTab(index));
        }
    }

    /**
     * 面板内全部取色跟随主题（此前标签写死 white_90、滑杆写死蓝紫 0xCC6F86E8、
     * leanback 页签写死 0xFFB9C6FF/0x99FFFFFF，浅色主题下不可读）：标签/标题
     * onSurface，数值 primary（沿用 mobile XML 的 ?attr/colorPrimary 意图），
     * 覆盖提示 colorError（沿用 XML 的 ?attr/colorError），页签/重置/选项 chip 化，
     * 开关/滑杆 primary tint。根背景由 BottomSheet/SideSheet 各自按形态设置
     * （sheetBackground/drawerBackground），这里只管面板内部。
     * BottomSheet 在 initEvent 里会再调一次（bindDialogTheme 之后），幂等。
     */
    void applySheetColors() {
        ThemeTokens tokens = PlaybackPanelTheme.tokens(binding.getRoot().getContext());
        tintText(binding.getRoot(), tokens);
        for (TextView value : valueViews()) value.setTextColor(tokens.colorPrimary());
        binding.appearance.colorOverrideHint.setTextColor(tokens.colorError());
        applyTab(binding.tabAppearance, tokens);
        applyTab(binding.tabTiming, tokens);
        applyTab(binding.tabDensity, tokens);
        applyTab(binding.tabDisplay, tokens);
        applyTab(binding.reset, tokens);
        for (TextView choice : choiceViews()) applyChoice(choice, tokens);
        for (UiStyleSwitchView switchView : switchViews()) switchView.refreshStyle();
        tintSlider(binding.appearance.textSizeSlider, tokens);
        tintSlider(binding.appearance.alphaSlider, tokens);
        tintSlider(binding.appearance.shadowAlphaSlider, tokens);
        tintSlider(binding.appearance.strokeWidthSlider, tokens);
        tintSlider(binding.appearance.projectionOffsetXSlider, tokens);
        tintSlider(binding.appearance.projectionOffsetYSlider, tokens);
        tintSlider(binding.appearance.projectionAlphaSlider, tokens);
        tintSlider(binding.appearance.richStyleRatioSlider, tokens);
        tintSlider(binding.timing.timeOffsetSlider, tokens);
        tintSlider(binding.timing.durationSlider, tokens);
        tintSlider(binding.timing.fixedDurationSlider, tokens);
        tintSlider(binding.density.maxOnScreenSlider, tokens);
        tintSlider(binding.density.scrollAreaSlider, tokens);
        tintSlider(binding.density.scrollGapSlider, tokens);
        tintSlider(binding.density.lineSpacingSlider, tokens);
        tintSlider(binding.density.maxScrollLinesSlider, tokens);
        tintSlider(binding.density.maxTopLinesSlider, tokens);
        tintSlider(binding.density.maxBottomLinesSlider, tokens);
    }

    private TextView[] valueViews() {
        var appearance = binding.appearance;
        var timing = binding.timing;
        var density = binding.density;
        return new TextView[]{
                appearance.textSizeValue, appearance.alphaValue, appearance.shadowAlphaValue,
                appearance.strokeWidthValue, appearance.projectionOffsetXValue,
                appearance.projectionOffsetYValue, appearance.projectionAlphaValue, appearance.richStyleRatioValue,
                timing.timeOffsetValue, timing.durationValue, timing.fixedDurationValue,
                density.maxOnScreenValue, density.scrollAreaValue, density.scrollGapValue,
                density.lineSpacingValue, density.maxScrollLinesValue,
                density.maxTopLinesValue, density.maxBottomLinesValue};
    }

    private TextView[] choiceViews() {
        var appearance = binding.appearance;
        return new TextView[]{appearance.styleNone, appearance.styleShadow,
                appearance.styleStroke, appearance.styleProjection,
                appearance.colorDefault, appearance.colorColorful, appearance.colorGradient,
                appearance.richStyleStrengthStatic, appearance.richStyleStrengthLocal,
                appearance.richStyleStrengthEnhanced};
    }

    private UiStyleSwitchView[] switchViews() {
        var display = binding.display;
        return new UiStyleSwitchView[]{binding.appearance.textBoldSwitch, binding.appearance.richStyleSwitch,
                display.showScrollSwitch, display.showTopSwitch, display.showBottomSwitch,
                display.showReverseSwitch, display.showPositionedSwitch,
                display.showSubtitleSwitch, display.showSpecialSwitch};
    }

    /**
     * 遍历标签/标题统一 onSurface。页签/重置/选项/开关在 applySheetColors 里
     * 单独接（状态色），字体 chip 由 DanmakuFontSelector 自己接（它会异步
     * 重渲染，这里染了也留不住），故都跳过；数值/提示随后覆盖。
     */
    private void tintText(View view, ThemeTokens tokens) {
        if (view == binding.reset || view == binding.tabAppearance || view == binding.tabTiming || view == binding.tabDensity || view == binding.tabDisplay || view == binding.appearance.fontGroup) return;
        if (view instanceof MaterialButton || view instanceof CompoundButton) return;
        if (view instanceof TextView) PlaybackPanelTheme.applyTitle((TextView) view, tokens);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) tintText(group.getChildAt(i), tokens);
        }
    }

    /**
     * 页签/重置：mobile 是普通 TextView，走 applyChip（选中态靠 state_selected）；
     * leanback 是 MaterialButton（页签在 ToggleGroup 里、重置是 TonalButton），
     * 不能用 setBackground 覆盖它的背景体系，改走 backgroundTint/描边/字色的
     * 状态表（checked 与 selected 都算选中，焦点切换页签时 ToggleGroup 未必
     * 已 check，靠 showTab 的 setSelected 兜底）。
     */
    private void applyTab(TextView tab, ThemeTokens tokens) {
        if (!(tab instanceof MaterialButton button)) {
            PlaybackPanelTheme.applyChip(tab, tokens);
            return;
        }
        int[][] states = chipStates();
        button.setBackgroundTintList(new ColorStateList(states, new int[]{
                tokens.colorSurfaceContainerHigh(), tokens.colorPrimaryContainer(),
                tokens.colorPrimaryContainer(), tokens.colorSurfaceContainerHighest(),
                tokens.colorSurfaceContainerHighest(), tokens.colorSurfaceContainerHigh()}));
        button.setTextColor(new ColorStateList(states, chipTextColors(tokens)));
        button.setStrokeColor(new ColorStateList(states, new int[]{
                tokens.colorOutlineVariant(), tokens.colorPrimary(), tokens.colorPrimary(),
                tokens.colorPrimary(), tokens.colorPrimary(), tokens.colorOutlineVariant()}));
        button.setRippleColor(ColorStateList.valueOf(withAlpha(tokens.colorOnSurface(), 0x33)));
    }

    /**
     * 样式/颜色选项：mobile 是普通 TextView，走 applyChip；leanback 是
     * Material Chip，走 chipBackground/chipStroke/字色状态表（选中靠
     * state_checked，setChoiceSelected 同时 setSelected+setChecked）。
     */
    private void applyChoice(TextView choice, ThemeTokens tokens) {
        if (!(choice instanceof Chip chip)) {
            PlaybackPanelTheme.applyChip(choice, tokens);
            return;
        }
        int[][] states = chipStates();
        chip.setChipBackgroundColor(new ColorStateList(states, new int[]{
                tokens.colorSurfaceContainerHigh(), tokens.colorPrimaryContainer(),
                tokens.colorPrimaryContainer(), tokens.colorSurfaceContainerHighest(),
                tokens.colorSurfaceContainerHighest(), tokens.colorSurfaceContainerHigh()}));
        chip.setChipStrokeColor(new ColorStateList(states, new int[]{
                tokens.colorOutlineVariant(), tokens.colorPrimary(), tokens.colorPrimary(),
                tokens.colorPrimary(), tokens.colorPrimary(), tokens.colorOutlineVariant()}));
        chip.setTextColor(new ColorStateList(states, chipTextColors(tokens)));
        chip.setCheckedIconTint(ColorStateList.valueOf(tokens.colorOnPrimaryContainer()));
        chip.setRippleColor(ColorStateList.valueOf(withAlpha(tokens.colorOnSurface(), 0x33)));
    }

    private int[][] chipStates() {
        return new int[][]{
                new int[]{-android.R.attr.state_enabled},
                new int[]{android.R.attr.state_checked},
                new int[]{android.R.attr.state_selected},
                new int[]{android.R.attr.state_focused},
                new int[]{android.R.attr.state_pressed},
                new int[]{}};
    }

    private int[] chipTextColors(ThemeTokens tokens) {
        return new int[]{
                withAlpha(tokens.colorOnSurfaceVariant(), 0x99),
                tokens.colorOnPrimaryContainer(), tokens.colorOnPrimaryContainer(),
                tokens.colorOnSurface(), tokens.colorOnSurface(), tokens.colorOnSurface()};
    }

    private void tintSlider(Slider slider, ThemeTokens tokens) {
        slider.setTrackActiveTintList(ColorStateList.valueOf(tokens.colorPrimary()));
        slider.setTrackInactiveTintList(ColorStateList.valueOf(tokens.colorSurfaceContainerHighest()));
        slider.setThumbTintList(ColorStateList.valueOf(tokens.colorPrimary()));
        slider.setHaloTintList(ColorStateList.valueOf(withAlpha(tokens.colorPrimary(), 0x22)));
        slider.setTickActiveTintList(ColorStateList.valueOf(tokens.colorOnPrimary()));
        slider.setTickInactiveTintList(ColorStateList.valueOf(tokens.colorOutlineVariant()));
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private void checkOnFocus(TextView button) {
        button.setOnFocusChangeListener((v, focused) -> {
            if (!focused) return;
            if (button == binding.tabAppearance) showTab(0);
            else if (button == binding.tabTiming) showTab(1);
            else if (button == binding.tabDensity) showTab(2);
            else if (button == binding.tabDisplay) showTab(3);
        });
    }

    private boolean onResetLong(View view) {
        resetAll();
        return true;
    }

    private void onReset(View view) {
        switch (currentTab) {
            case 0 -> resetAppearance();
            case 1 -> resetTiming();
            case 2 -> resetDensity();
            case 3 -> resetDisplay();
        }
    }

    private void resetAppearance() {
        DanmakuSetting.resetAppearance();
        bindAppearance();
        applyConfig();
    }

    private void resetTiming() {
        DanmakuSetting.resetTiming();
        if (isPlayerAvailable()) player.setDanmakuTimeOffsetMs(0L);
        bindTiming();
        applyConfig();
    }

    private void resetDensity() {
        DanmakuSetting.resetDensity();
        bindDensity();
        applyConfig();
    }

    private void resetDisplay() {
        DanmakuSetting.resetDisplay();
        bindDisplay();
        updateDependentControls();
        applyConfig();
    }

    private void resetAll() {
        DanmakuSetting.resetAppearance();
        DanmakuSetting.resetTiming();
        if (isPlayerAvailable()) player.setDanmakuTimeOffsetMs(0L);
        DanmakuSetting.resetDensity();
        DanmakuSetting.resetDisplay();
        bindAppearance();
        bindTiming();
        bindDensity();
        bindDisplay();
        updateDependentControls();
        applyConfig();
    }

    private void showTab(int index) {
        View[] roots = {binding.appearance.getRoot(), binding.timing.getRoot(), binding.density.getRoot(), binding.display.getRoot()};
        TextView[] tabs = {binding.tabAppearance, binding.tabTiming, binding.tabDensity, binding.tabDisplay};
        for (int i = 0; i < roots.length; i++) roots[i].setVisibility(visibleIf(index == i));
        // 选中态字色/底色由 applyTab 的状态表跟随 state_selected（mobile applyChip
        // 与 leanback MaterialButton 状态表都含 selected），不再写死 leanback 页签色。
        for (int i = 0; i < tabs.length; i++) tabs[i].setSelected(index == i);
        binding.reset.setNextFocusDownId(tabs[currentTab = index].getId());
    }

    private void updateStyleSubSettings(int mode) {
        var appearance = binding.appearance;
        applyVisible(mode == DanmakuConfig.STYLE_SHADOW, appearance.shadowAlphaRow, appearance.shadowAlphaSlider);
        applyVisible(mode == DanmakuConfig.STYLE_STROKE, appearance.strokeWidthRow, appearance.strokeWidthSlider);
        applyVisible(mode == DanmakuConfig.STYLE_PROJECTION, appearance.projectionOffsetXRow, appearance.projectionOffsetXSlider, appearance.projectionOffsetYRow, appearance.projectionOffsetYSlider, appearance.projectionAlphaRow, appearance.projectionAlphaSlider);
    }

    private void applyVisible(boolean visible, View... views) {
        int visibility = visibleIf(visible);
        for (View view : views) view.setVisibility(visibility);
    }

    private void updateColorOverrideHint(int mode) {
        binding.appearance.colorOverrideHint.setVisibility(visibleIf(mode != DanmakuConfig.COLOR_MODE_DEFAULT));
    }

    private void onStyleModeChanged(int mode) {
        DanmakuSetting.putStyleMode(mode);
        updateStyleSubSettings(mode);
    }

    private void onColorModeChanged(int mode) {
        DanmakuSetting.putColorMode(mode);
        updateColorOverrideHint(mode);
    }

    private void updateRichStyleControls() {
        var appearance = binding.appearance;
        boolean enabled = DanmakuSetting.isRichStyleEnabled();
        float alpha = enabled ? 1f : 0.38f;
        if (!enabled && (appearance.richStyleStrengthGroup.hasFocus() || appearance.richStyleRatioSlider.hasFocus())) {
            appearance.richStyleSwitch.requestFocus();
        }
        appearance.richStyleStrengthLabel.setAlpha(alpha);
        appearance.richStyleStrengthGroup.setAlpha(alpha);
        appearance.richStyleStrengthGroup.setEnabled(enabled);
        appearance.richStyleStrengthGroup.setDescendantFocusability(enabled ? ViewGroup.FOCUS_AFTER_DESCENDANTS : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        applyChoiceEnabled(enabled, appearance.richStyleStrengthStatic, appearance.richStyleStrengthLocal, appearance.richStyleStrengthEnhanced);
        appearance.richStyleRatioRow.setAlpha(alpha);
        appearance.richStyleRatioSlider.setAlpha(alpha);
        appearance.richStyleRatioSlider.setEnabled(enabled);
        appearance.richStyleRatioSlider.setFocusable(enabled);
        appearance.richStyleRatioSlider.setFocusableInTouchMode(enabled && Util.isLeanback());
        updateRichStyleFocusNavigation();
    }

    private void updateRichStyleFocusNavigation() {
        if (!Util.isLeanback()) return;
        var appearance = binding.appearance;
        int switchId = appearance.richStyleSwitch.getId();
        appearance.colorDefault.setNextFocusDownId(switchId);
        appearance.colorColorful.setNextFocusDownId(switchId);
        appearance.colorGradient.setNextFocusDownId(switchId);
        appearance.richStyleSwitch.setNextFocusUpId(appearance.colorDefault.getId());
        appearance.richStyleStrengthStatic.setNextFocusUpId(switchId);
        appearance.richStyleStrengthLocal.setNextFocusUpId(switchId);
        appearance.richStyleStrengthEnhanced.setNextFocusUpId(switchId);
        int nextFocusDownId = DanmakuSetting.isRichStyleEnabled()
                ? richStyleStrengthChipForMode(DanmakuSetting.getRichStyleStrength()) : View.NO_ID;
        appearance.richStyleSwitch.setNextFocusDownId(nextFocusDownId);
    }

    private void onRichStyleStrengthChanged(int strength) {
        DanmakuSetting.putRichStyleStrength(strength);
        updateRichStyleFocusNavigation();
    }

    private void applyChoiceEnabled(boolean enabled, TextView... choices) {
        for (TextView choice : choices) {
            choice.setEnabled(enabled);
            choice.setClickable(enabled);
            choice.setFocusable(enabled);
            choice.setFocusableInTouchMode(false);
        }
    }

    private void updateDependentControls() {
        var density = binding.density;
        applyEnabled(density.maxScrollLinesRow, density.maxScrollLinesSlider, DanmakuSetting.isShowScroll() || DanmakuSetting.isShowReverse());
        applyEnabled(density.maxTopLinesRow, density.maxTopLinesSlider, DanmakuSetting.isShowTop());
        applyEnabled(density.maxBottomLinesRow, density.maxBottomLinesSlider, DanmakuSetting.isShowBottom());
    }

    private void applyEnabled(View row, Slider slider, boolean enabled) {
        row.setAlpha(enabled ? 1f : 0.38f);
        slider.setEnabled(enabled);
    }

    private void applyConfig() {
        if (richRatioPending) {
            binding.appearance.richStyleRatioSlider.removeCallbacks(applyRichRatio);
            richRatioPending = false;
        }
        if (isPlayerAvailable()) player.setDanmakuConfig(DanmakuSetting.getConfig());
    }

    private int styleChipForMode(int mode) {
        var appearance = binding.appearance;
        if (mode == DanmakuConfig.STYLE_NONE) return appearance.styleNone.getId();
        if (mode == DanmakuConfig.STYLE_SHADOW) return appearance.styleShadow.getId();
        if (mode == DanmakuConfig.STYLE_PROJECTION) return appearance.styleProjection.getId();
        return appearance.styleStroke.getId();
    }

    private int styleModeForChip(int chipId) {
        var appearance = binding.appearance;
        if (chipId == appearance.styleNone.getId()) return DanmakuConfig.STYLE_NONE;
        if (chipId == appearance.styleShadow.getId()) return DanmakuConfig.STYLE_SHADOW;
        if (chipId == appearance.styleProjection.getId()) return DanmakuConfig.STYLE_PROJECTION;
        return DanmakuConfig.STYLE_STROKE;
    }

    private int colorChipForMode(int mode) {
        var appearance = binding.appearance;
        if (mode == DanmakuConfig.COLOR_MODE_COLORFUL) return appearance.colorColorful.getId();
        if (mode == DanmakuConfig.COLOR_MODE_GRADIENT) return appearance.colorGradient.getId();
        return appearance.colorDefault.getId();
    }

    private int colorModeForChip(int chipId) {
        var appearance = binding.appearance;
        if (chipId == appearance.colorColorful.getId()) return DanmakuConfig.COLOR_MODE_COLORFUL;
        if (chipId == appearance.colorGradient.getId()) return DanmakuConfig.COLOR_MODE_GRADIENT;
        return DanmakuConfig.COLOR_MODE_DEFAULT;
    }

    private int richStyleStrengthChipForMode(int strength) {
        var appearance = binding.appearance;
        if (strength == DanmakuConfig.RICH_STRENGTH_STATIC) return appearance.richStyleStrengthStatic.getId();
        if (strength == DanmakuConfig.RICH_STRENGTH_ENHANCED) return appearance.richStyleStrengthEnhanced.getId();
        return appearance.richStyleStrengthLocal.getId();
    }

    private int richStyleStrengthModeForChip(int chipId) {
        var appearance = binding.appearance;
        if (chipId == appearance.richStyleStrengthStatic.getId()) return DanmakuConfig.RICH_STRENGTH_STATIC;
        if (chipId == appearance.richStyleStrengthEnhanced.getId()) return DanmakuConfig.RICH_STRENGTH_ENHANCED;
        return DanmakuConfig.RICH_STRENGTH_LOCAL_MOTION;
    }

    private void setupFloat(Slider slider, TextView label, float value, String format, FloatSetter setter) {
        setupSlider(slider, label, value, sliderValue -> String.format(Locale.getDefault(), format, sliderValue), setter::set);
    }

    private void setupInt(Slider slider, TextView label, int value, IntFunction<String> formatter, IntConsumer setter) {
        setupSlider(slider, label, value, sliderValue -> formatter.apply(sliderValue.intValue()), sliderValue -> setter.accept(sliderValue.intValue()));
    }

    private void setupMs(Slider slider, TextView label, long valueMs, LongConsumer setter) {
        setupSlider(slider, label, valueMs, sliderValue -> String.format(Locale.getDefault(), "%.1fs", sliderValue / 1000f), sliderValue -> setter.accept(sliderValue.longValue()));
    }

    private void setupSlider(Slider slider, TextView label, float initial, Function<Float, String> formatter, Consumer<Float> setter) {
        float clamped = SliderUtil.snap(slider, initial);
        slider.clearOnChangeListeners();
        slider.setLabelFormatter(formatter::apply);
        SliderUtil.setValue(slider, clamped);
        label.setText(formatter.apply(clamped));
        slider.addOnChangeListener((source, value, fromUser) -> {
            if (!fromUser || released || !source.isEnabled()) return;
            setter.accept(value);
            label.setText(formatter.apply(value));
            // Persist every step, but coalesce continuous scrubbing to one reflow per frame.
            if (source == binding.appearance.richStyleRatioSlider && source.isAttachedToWindow()) {
                if (!richRatioPending) source.postOnAnimation(applyRichRatio);
                richRatioPending = true;
            } else {
                applyConfig();
            }
        });
    }

    private void setupSwitch(UiStyleSwitchView button, boolean value, Consumer<Boolean> setter, Runnable after) {
        button.setOnCheckedChangeListener(null);
        button.setChecked(value);
        button.setOnCheckedChangeListener((source, checked) -> {
            if (released) return;
            setter.accept(checked);
            if (after != null) after.run();
            applyConfig();
        });
    }

    private void setupSwitch(UiStyleSwitchView button, boolean value, Consumer<Boolean> setter) {
        setupSwitch(button, value, setter, null);
    }

    private void setupChoice(int initialMode, IntUnaryOperator viewForMode, IntUnaryOperator modeForView, IntConsumer onChange, TextView... choices) {
        int selectedId = viewForMode.applyAsInt(initialMode);
        for (TextView choice : choices) {
            setChoiceSelected(choice, choice.getId() == selectedId);
            choice.setOnClickListener(view -> {
                if (released || !view.isEnabled()) return;
                for (TextView item : choices) setChoiceSelected(item, item == view);
                onChange.accept(modeForView.applyAsInt(view.getId()));
                applyConfig();
            });
        }
    }

    private void setChoiceSelected(TextView choice, boolean selected) {
        choice.setSelected(selected);
        if (choice instanceof CompoundButton button) button.setChecked(selected);
    }

    private String linesText(int value) {
        return value == 0 ? binding.getRoot().getContext().getString(R.string.danmaku_auto) : String.valueOf(value);
    }

    private String percentText(int value) {
        return String.format(Locale.getDefault(), "%d%%", value);
    }

    private int visibleIf(boolean condition) {
        return condition ? View.VISIBLE : View.GONE;
    }

    @FunctionalInterface
    private interface FloatSetter {
        void set(float value);
    }
}
