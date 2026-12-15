package com.github.maoyingshi.osc.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.media3.ui.SubtitleView;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.databinding.DialogSubtitleBinding;
import com.github.maoyingshi.osc.tv.player.PlayerManager;
import com.github.maoyingshi.osc.tv.setting.PlayerSetting;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;
import com.github.maoyingshi.osc.tv.utils.ResUtil;
import com.github.maoyingshi.osc.tv.utils.Util;

public final class SubtitleDialog extends BaseBottomSheetDialog {

    private static final float DEFAULT_TEXT_SIZE = 0.0533f;
    private static final float TEXT_STEP = 0.002f;
    private static final float POSITION_STEP = 0.005f;
    private static final float NATIVE_POSITION_STEP = 0.05f;

    private DialogSubtitleBinding binding;
    private SubtitleView subtitleView;
    private Runnable searchAction;
    private Runnable translateAction;
    private PlayerManager player;

    public static SubtitleDialog create() {
        return new SubtitleDialog();
    }

    public SubtitleDialog view(SubtitleView subtitleView) {
        this.subtitleView = subtitleView;
        return this;
    }

    public SubtitleDialog search(Runnable searchAction) {
        this.searchAction = searchAction;
        return this;
    }

    /** 播放器字幕菜单“AI 翻译本集字幕”（上游 9435fc86 #23）：未设置时该图标隐藏。 */
    public SubtitleDialog translate(Runnable translateAction) {
        this.translateAction = translateAction;
        return this;
    }

    public SubtitleDialog player(PlayerManager player) {
        this.player = player;
        return this;
    }

    public void show(FragmentActivity activity) {
        for (Fragment f : activity.getSupportFragmentManager().getFragments()) if (f instanceof SubtitleDialog) return;
        show(activity.getSupportFragmentManager(), null);
    }

    private boolean isFull() {
        return Util.isFullscreen(getActivity());
    }

    @Override
    protected boolean transparent() {
        return isFull();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogSubtitleBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        binding.search.setVisibility(searchAction == null ? View.GONE : View.VISIBLE);
        binding.aiTranslate.setVisibility(translateAction == null ? View.GONE : View.VISIBLE);
    }

    @Override
    protected void initEvent() {
        applyPanelTheme();
        binding.up.setOnClickListener(this::onUp);
        binding.down.setOnClickListener(this::onDown);
        binding.large.setOnClickListener(this::onLarge);
        binding.small.setOnClickListener(this::onSmall);
        binding.reset.setOnClickListener(this::onReset);
        binding.search.setOnClickListener(this::onSearch);
        binding.aiTranslate.setOnClickListener(this::onTranslate);
    }

    /**
     * 工具条跟随主题（此前底是写死的深蓝渐变 shape_dialog_glass_toolbar，
     * 图标只在全屏时染白、非全屏用 drawable 原色）：底走 panelBackground
     * （四角圆角跟风格，与原 22dp 圆角工具条同形态；toolbarBackground 是
     * 方角，会把圆角吃掉，故不用），图标统一 onSurface tint、不动底
     * （leanback 的 selector_subtitle 焦点底保留）。initEvent 在
     * bindDialogTheme 之后跑，显式颜色不会再被 ThemeBinder 改写。
     */
    private void applyPanelTheme() {
        ThemeTokens tokens = PlaybackPanelTheme.tokens(requireContext());
        binding.getRoot().setBackground(PlaybackPanelTheme.panelBackground(requireContext(), tokens));
        PlaybackPanelTheme.applyIcon(binding.large, tokens);
        PlaybackPanelTheme.applyIcon(binding.small, tokens);
        PlaybackPanelTheme.applyIcon(binding.up, tokens);
        PlaybackPanelTheme.applyIcon(binding.down, tokens);
        PlaybackPanelTheme.applyIcon(binding.reset, tokens);
        PlaybackPanelTheme.applyIcon(binding.search, tokens);
        PlaybackPanelTheme.applyIcon(binding.aiTranslate, tokens);
    }

    private void onUp(View view) {
        if (isNativeSubtitleStyle()) {
            setNativePosition(PlayerSetting.getSubtitlePosition() + NATIVE_POSITION_STEP);
            return;
        }
        if (subtitleView == null) return;
        subtitleView.addPosition(POSITION_STEP);
        PlayerSetting.putSubtitlePosition(subtitleView.getPosition());
    }

    private void onDown(View view) {
        if (isNativeSubtitleStyle()) {
            setNativePosition(PlayerSetting.getSubtitlePosition() - NATIVE_POSITION_STEP);
            return;
        }
        if (subtitleView == null) return;
        subtitleView.subPosition(POSITION_STEP);
        PlayerSetting.putSubtitlePosition(subtitleView.getPosition());
    }

    private void onLarge(View view) {
        if (isNativeSubtitleStyle()) {
            setNativeTextSize(currentTextSize() + TEXT_STEP);
            return;
        }
        if (subtitleView == null) return;
        subtitleView.addTextSize(TEXT_STEP);
        PlayerSetting.putSubtitleTextSize(subtitleView.getTextSize());
    }

    private void onSmall(View view) {
        if (isNativeSubtitleStyle()) {
            setNativeTextSize(currentTextSize() - TEXT_STEP);
            return;
        }
        if (subtitleView == null) return;
        subtitleView.subTextSize(TEXT_STEP);
        PlayerSetting.putSubtitleTextSize(subtitleView.getTextSize());
    }

    private void onReset(View view) {
        PlayerSetting.putSubtitleTextSize(0.0f);
        PlayerSetting.putSubtitlePosition(0.0f);
        if (isNativeSubtitleStyle()) {
            player.setSubtitleStyle(0.0f, 0.0f);
        } else if (subtitleView != null) {
            subtitleView.reset();
        }
    }

    private boolean isNativeSubtitleStyle() {
        return player != null && player.supportsSubtitleStyle();
    }

    private float currentTextSize() {
        float value = PlayerSetting.getSubtitleTextSize();
        return value <= 0 ? DEFAULT_TEXT_SIZE : value;
    }

    private void setNativeTextSize(float value) {
        value = Math.max(0.02f, Math.min(0.12f, value));
        PlayerSetting.putSubtitleTextSize(value);
        player.setSubtitleStyle(value, PlayerSetting.getSubtitlePosition());
    }

    private void setNativePosition(float value) {
        value = Math.max(-0.5f, Math.min(1.0f, value));
        PlayerSetting.putSubtitlePosition(value);
        player.setSubtitleStyle(PlayerSetting.getSubtitleTextSize(), value);
    }

    private void onSearch(View view) {
        if (searchAction == null) return;
        dismiss();
        App.post(searchAction::run, 100);
    }

    private void onTranslate(View view) {
        if (translateAction == null) return;
        dismiss();
        App.post(translateAction::run, 100);
    }

    @Override
    public void onResume() {
        super.onResume();
        getDialog().getWindow().setLayout(ResUtil.dp2px(isFull() ? 232 : 216), -1);
    }
}
