package com.github.maoyingshi.osc.tv.ui.dialog;

import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.media3.common.C;

import com.github.maoyingshi.osc.tv.databinding.DialogOffsetBinding;
import com.github.maoyingshi.osc.tv.player.PlayerManager;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;
import com.google.android.material.slider.Slider;

import java.util.Locale;
import java.util.function.LongConsumer;

final class OffsetPanel {

    private static final long OFFSET_STEP_MS = 100;

    private final DialogOffsetBinding binding;
    private final PlayerManager player;
    private final int type;

    OffsetPanel(DialogOffsetBinding binding, PlayerManager player, int type) {
        this.binding = binding;
        this.player = player;
        this.type = type;
    }

    void bind() {
        setupOffset(binding.audioSlider, binding.audioValue, player.getAudioOffsetMs(), player::setAudioOffsetMs);
        setupOffset(binding.textSlider, binding.textValue, player.getTextOffsetMs(), player::setTextOffsetMs);
        binding.reset.setOnClickListener(this::onReset);
        getSection().setVisibility(View.VISIBLE);
        getSlider().requestFocus();
    }

    /**
     * 面板内容跟随主题（root 背景由 OffsetDialog 按 BottomSheet/SideSheet 选）：
     * 标题/分区标签 onSurface、偏移值 onSurfaceVariant、重置走 chip、
     * slider 激活段/滑块 primary、未激活段 surfaceContainerHighest
     * （此前标题/标签是壁纸白字、值是写死 muted 色，slider 走主题 attr）。
     * reset 是 MaterialButton，换 chip 底前先清掉 XML 的 backgroundTint。
     */
    void applyTheme(ThemeTokens tokens) {
        // 标题与分区标签 TextView 在布局里没有 id，按布局结构取：
        // root 第一个子 view 是标题行，section 第一个子 view 是标签行。
        if (binding.getRoot() instanceof ViewGroup root && root.getChildCount() > 0
                && root.getChildAt(0) instanceof ViewGroup header && header.getChildCount() > 0
                && header.getChildAt(0) instanceof TextView title) {
            PlaybackPanelTheme.applyTitle(title, tokens);
        }
        applySectionLabel(binding.audioSection, tokens);
        applySectionLabel(binding.textSection, tokens);
        PlaybackPanelTheme.applyMuted(binding.audioValue, tokens);
        PlaybackPanelTheme.applyMuted(binding.textValue, tokens);
        binding.reset.setBackgroundTintList(null);
        PlaybackPanelTheme.applyChip(binding.reset, tokens);
        applySliderTheme(binding.audioSlider, tokens);
        applySliderTheme(binding.textSlider, tokens);
    }

    private void applySectionLabel(ViewGroup section, ThemeTokens tokens) {
        if (section.getChildCount() > 0
                && section.getChildAt(0) instanceof ViewGroup row && row.getChildCount() > 0
                && row.getChildAt(0) instanceof TextView label) {
            PlaybackPanelTheme.applyTitle(label, tokens);
        }
    }

    private void applySliderTheme(Slider slider, ThemeTokens tokens) {
        slider.setTrackActiveTintList(ColorStateList.valueOf(tokens.colorPrimary()));
        slider.setTrackInactiveTintList(ColorStateList.valueOf(tokens.colorSurfaceContainerHighest()));
        slider.setThumbTintList(ColorStateList.valueOf(tokens.colorPrimary()));
        slider.setHaloTintList(ColorStateList.valueOf(tokens.colorPrimary()));
    }

    private ViewGroup getSection() {
        return type == C.TRACK_TYPE_AUDIO ? binding.audioSection : binding.textSection;
    }

    private Slider getSlider() {
        return type == C.TRACK_TYPE_AUDIO ? binding.audioSlider : binding.textSlider;
    }

    private TextView getLabel() {
        return type == C.TRACK_TYPE_AUDIO ? binding.audioValue : binding.textValue;
    }

    private void onReset(View view) {
        getSlider().setValue(0);
        getLabel().setText(format(0));
        if (type == C.TRACK_TYPE_TEXT) player.setTextOffsetMs(0);
        if (type == C.TRACK_TYPE_AUDIO) player.setAudioOffsetMs(0);
    }

    private void setupOffset(Slider slider, TextView label, long valueMs, LongConsumer setter) {
        float clamped = Math.max(slider.getValueFrom(), Math.min(slider.getValueTo(), valueMs));
        slider.clearOnChangeListeners();
        slider.setLabelFormatter(this::format);
        slider.setValue(clamped);
        label.setText(format(clamped));
        slider.addOnChangeListener((source, value, fromUser) -> {
            if (!fromUser) return;
            setter.accept(Math.round(value / OFFSET_STEP_MS) * OFFSET_STEP_MS);
            label.setText(format(value));
        });
    }

    private String format(float value) {
        return String.format(Locale.getDefault(), "%+.1fs", value / 1000f);
    }
}
