package com.github.maoyingshi.osc.tv.ui.dialog;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.databinding.DialogDisplayBinding;
import com.github.maoyingshi.osc.tv.setting.PlayerSetting;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;
import com.github.maoyingshi.osc.tv.utils.ResUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class DisplayDialog extends BaseAlertDialog {

    private static final float DIALOG_WIDTH_LANDSCAPE = 0.42f;
    private static final float DIALOG_WIDTH_PORTRAIT = 0.92f;

    private DialogDisplayBinding binding;
    private Runnable callback;
    private Mode mode = Mode.DISPLAY;

    public static void show(FragmentActivity activity, Runnable callback) {
        for (Fragment fragment : activity.getSupportFragmentManager().getFragments()) if (fragment instanceof DisplayDialog) return;
        new DisplayDialog().callback(callback).show(activity.getSupportFragmentManager(), null);
    }

    public static void showPlayerOsd(FragmentActivity activity, Runnable callback) {
        for (Fragment fragment : activity.getSupportFragmentManager().getFragments()) if (fragment instanceof DisplayDialog) return;
        new DisplayDialog().mode(Mode.PLAYER_OSD).callback(callback).show(activity.getSupportFragmentManager(), null);
    }

    private DisplayDialog callback(Runnable callback) {
        this.callback = callback;
        return this;
    }

    private DisplayDialog mode(Mode mode) {
        this.mode = mode;
        return this;
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogDisplayBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return builder().setView(getBinding().getRoot());
    }

    @Override
    protected void initView() {
        applyPanelTheme();
        if (mode == Mode.PLAYER_OSD) {
            initPlayerOsdView();
            return;
        }
        initDisplayView();
    }

    /**
     * 面板跟随主题（此前 dialog_display.xml 是写死深色 panel +
     * DisplayControl 写死底/字色）：root 走主题 panel 背景，
     * 标题 onSurface，选项 chip 化（选中 primaryContainer）。
     * 标题在布局里没有 id，取 root 首个子 view（即标题行）。
     */
    private void applyPanelTheme() {
        ThemeTokens tokens = PlaybackPanelTheme.tokens(requireContext());
        binding.getRoot().setBackground(PlaybackPanelTheme.panelBackground(requireContext(), tokens));
        if (binding.getRoot() instanceof ViewGroup group && group.getChildCount() > 0
                && group.getChildAt(0) instanceof TextView title) {
            PlaybackPanelTheme.applyTitle(title, tokens);
        }
        PlaybackPanelTheme.applyChip(binding.displayTime, tokens);
        PlaybackPanelTheme.applyChip(binding.displayTraffic, tokens);
        PlaybackPanelTheme.applyChip(binding.displaySize, tokens);
        PlaybackPanelTheme.applyChip(binding.displayProgress, tokens);
        PlaybackPanelTheme.applyChip(binding.displayMini, tokens);
        PlaybackPanelTheme.applyChip(binding.displayTitle, tokens);
        PlaybackPanelTheme.applyChip(binding.displayParams, tokens);
        PlaybackPanelTheme.applyChip(binding.displayMediaBadges, tokens);
    }

    private void initDisplayView() {
        binding.displayTime.setSelected(PlayerSetting.isDisplayTime());
        binding.displayTraffic.setSelected(PlayerSetting.isDisplayTraffic());
        binding.displaySize.setSelected(PlayerSetting.isDisplaySize());
        binding.displayProgress.setSelected(PlayerSetting.isDisplayProgress());
        binding.displayMini.setSelected(PlayerSetting.isDisplayMini());
        binding.displayTitle.setSelected(PlayerSetting.isDisplayTitle());
    }

    private void initPlayerOsdView() {
        initDisplayView();
        binding.displayParams.setVisibility(View.VISIBLE);
        binding.displayParams.setSelected(PlayerSetting.isOsdDiagnostics());
        binding.displayMediaBadges.setVisibility(View.VISIBLE);
        binding.displayMediaBadges.setSelected(PlayerSetting.isDisplayMediaBadges() && PlayerSetting.isDisplayMediaBadgesPersistent());
    }

    @Override
    protected void initEvent() {
        if (mode == Mode.PLAYER_OSD) {
            initPlayerOsdEvent();
            return;
        }
        initDisplayEvent();
    }

    private void initDisplayEvent() {
        binding.displayTime.setOnClickListener(v -> setDisplay(binding.displayTime, Display.TIME));
        binding.displayTraffic.setOnClickListener(v -> setDisplay(binding.displayTraffic, Display.TRAFFIC));
        binding.displaySize.setOnClickListener(v -> setDisplay(binding.displaySize, Display.SIZE));
        binding.displayProgress.setOnClickListener(v -> setDisplay(binding.displayProgress, Display.PROGRESS));
        binding.displayMini.setOnClickListener(v -> setDisplay(binding.displayMini, Display.MINI));
        binding.displayTitle.setOnClickListener(v -> setDisplay(binding.displayTitle, Display.TITLE));
    }

    private void initPlayerOsdEvent() {
        initDisplayEvent();
        binding.displayParams.setOnClickListener(v -> {
            boolean selected = !binding.displayParams.isSelected();
            binding.displayParams.setSelected(selected);
            PlayerSetting.putOsdDiagnostics(selected);
            if (callback != null) callback.run();
        });
        binding.displayMediaBadges.setOnClickListener(v -> setDisplay(binding.displayMediaBadges, Display.MEDIA_BADGES));
    }

    private void setDisplay(TextView view, Display display) {
        boolean selected = !view.isSelected();
        view.setSelected(selected);
        switch (display) {
            case TIME:
                PlayerSetting.putDisplayTime(selected);
                break;
            case TRAFFIC:
                PlayerSetting.putDisplayTraffic(selected);
                break;
            case SIZE:
                PlayerSetting.putDisplaySize(selected);
                break;
            case PROGRESS:
                PlayerSetting.putDisplayProgress(selected);
                break;
            case MINI:
                PlayerSetting.putDisplayMini(selected);
                break;
            case TITLE:
                PlayerSetting.putDisplayTitle(selected);
                break;
            case MEDIA_BADGES:
                // 勾上 = 打开总开关并常驻；取消 = 只取消常驻（唤醒控制栏时仍可见）
                if (selected) PlayerSetting.putDisplayMediaBadges(true);
                PlayerSetting.putDisplayMediaBadgesPersistent(selected);
                break;
        }
        if (callback != null) callback.run();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() != null && getDialog().getWindow() != null) getDialog().getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        setWidth(ResUtil.isLand(requireContext()) ? DIALOG_WIDTH_LANDSCAPE : DIALOG_WIDTH_PORTRAIT);
    }

    private enum Display {
        TIME, TRAFFIC, SIZE, PROGRESS, MINI, TITLE, MEDIA_BADGES
    }

    private enum Mode {
        DISPLAY, PLAYER_OSD
    }
}
