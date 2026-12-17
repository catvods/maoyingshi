package com.github.maoyingshi.osc.tv.ui.dialog;

import android.content.Context;
import android.view.ViewGroup;

import com.github.maoyingshi.osc.tv.databinding.DialogDanmakuContentBinding;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;
import com.google.android.material.card.MaterialCardView;

/**
 * 字幕内容浏览 / 弹幕内容浏览共用布局（dialog_danmaku_content）的主题取色。
 * 两族此前整面写死深色（shape_danmaku_content_panel #171A20 +
 * selector_danmaku_content_row 深蓝选中 + 白字），从已接主题的轨道面板
 * 点进来浅色主题下跳纯黑面板。现与播放器浮层同一套 PlaybackPanelTheme：
 * 面板半透明 surface 渐变（弹窗模糊不被不透明底盖住）、圆角跟界面风格，
 * 标题 onSurface、计数/空态 onSurfaceVariant、跟随按钮与搜索框走
 * applyChip/inputBackground 状态色，清除图标 onSurface tint。
 * 行级取色在两个 Adapter 的 setPanelTokens 里。
 */
final class ContentPanelTheme {

    private ContentPanelTheme() {
    }

    /** 套主题并返回 tokens（给 Adapter 用）。 */
    static ThemeTokens apply(DialogDanmakuContentBinding binding) {
        Context context = binding.getRoot().getContext();
        ThemeTokens tokens = PlaybackPanelTheme.tokens(context);
        binding.getRoot().setBackground(PlaybackPanelTheme.sheetBackground(context, tokens));
        // 顶部拖拽把手（布局里无 id 的 MaterialCardView）跟 outlineVariant。
        if (binding.getRoot() instanceof ViewGroup root && root.getChildCount() > 0
                && root.getChildAt(0) instanceof MaterialCardView handle) {
            handle.setCardBackgroundColor(tokens.colorOutlineVariant());
        }
        PlaybackPanelTheme.applyTitle(binding.title, tokens);
        PlaybackPanelTheme.applyMuted(binding.count, tokens);
        PlaybackPanelTheme.applyChip(binding.current, tokens);
        binding.keyword.setBackground(PlaybackPanelTheme.inputBackground(context, tokens));
        binding.keyword.setTextColor(tokens.colorOnSurface());
        binding.keyword.setHintTextColor(tokens.colorOnSurfaceVariant());
        PlaybackPanelTheme.applyIconButton(binding.clear, tokens);
        PlaybackPanelTheme.applyMuted(binding.empty, tokens);
        return tokens;
    }
}
