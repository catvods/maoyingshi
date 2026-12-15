package com.github.maoyingshi.osc.tv.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.media3.mpvplayer.MpvPlayer;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.databinding.DialogDiscMenuBinding;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;
import com.github.maoyingshi.osc.tv.utils.ResUtil;
import com.github.maoyingshi.osc.tv.utils.Util;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

public final class DiscMenuDialog extends BaseBottomSheetDialog {

    private static final String TAG = "disc-menu-controls";

    private DialogDiscMenuBinding binding;
    private MpvPlayer player;

    public static void show(FragmentActivity activity, MpvPlayer player) {
        if (activity.getSupportFragmentManager().isStateSaved()
                || activity.getSupportFragmentManager().findFragmentByTag(TAG) != null) return;
        DiscMenuDialog dialog = new DiscMenuDialog();
        dialog.player = player;
        dialog.show(activity.getSupportFragmentManager(), TAG);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogDiscMenuBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        applyPanelTheme();
        if (player == null || !player.isDiscMenuAvailable()) {
            dismiss();
            return;
        }
        binding.up.setOnClickListener(view -> player.sendDiscNav("up"));
        binding.down.setOnClickListener(view -> player.sendDiscNav("down"));
        binding.left.setOnClickListener(view -> player.sendDiscNav("left"));
        binding.right.setOnClickListener(view -> player.sendDiscNav("right"));
        binding.select.setOnClickListener(view -> activate("select"));
        binding.rootMenu.setOnClickListener(view -> activate("menu"));
        binding.popup.setOnClickListener(view -> activate("popup"));
        binding.previous.setOnClickListener(view -> activate("prev"));
        binding.close.setOnClickListener(view -> dismiss());
    }

    /**
     * 面板跟随主题（此前 dialog_disc_menu.xml 是写死深色 panel +
     * DiscMenuButton 写死 #3A414E 底白字）：root 走主题 panel 背景
     * （悬浮底栏形态，四角圆角），标题 onSurface、提示
     * onSurfaceVariant、关闭图标 onSurface tint，方向/菜单按钮
     * chip 化。标题与提示在布局里没有 id，按 root 子 view 顺序取
     * （首行首个子 view 为标题、root 第二个子 view 为提示）。
     * MaterialButton 须先清 backgroundTint，否则样式里的写死 tint
     * 会染到 chip 的状态 drawable 上。
     */
    private void applyPanelTheme() {
        ThemeTokens tokens = PlaybackPanelTheme.tokens(requireContext());
        binding.getRoot().setBackground(PlaybackPanelTheme.panelBackground(requireContext(), tokens));
        if (binding.getRoot() instanceof ViewGroup group) {
            if (group.getChildCount() > 0 && group.getChildAt(0) instanceof ViewGroup header
                    && header.getChildCount() > 0 && header.getChildAt(0) instanceof TextView title) {
                PlaybackPanelTheme.applyTitle(title, tokens);
            }
            if (group.getChildCount() > 1 && group.getChildAt(1) instanceof TextView hint) {
                PlaybackPanelTheme.applyMuted(hint, tokens);
            }
        }
        PlaybackPanelTheme.applyIcon(binding.close, tokens);
        for (MaterialButton button : new MaterialButton[]{binding.up, binding.down, binding.left,
                binding.right, binding.select, binding.rootMenu, binding.popup, binding.previous}) {
            button.setBackgroundTintList(null);
            PlaybackPanelTheme.applyChip(button, tokens);
        }
    }

    private void activate(String action) {
        if (player.sendDiscNav(action)) dismiss();
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        Dialog dialog = super.onCreateDialog(savedInstanceState);
        Window window = dialog.getWindow();
        if (window != null) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0f);
        }
        return dialog;
    }

    @Override
    protected void setBehavior(BottomSheetDialog dialog) {
        super.setBehavior(dialog);
        FrameLayout sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet != null) {
            sheet.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            ViewGroup.LayoutParams params = sheet.getLayoutParams();
            params.width = Math.min(ResUtil.dp2px(384),
                    getResources().getDisplayMetrics().widthPixels - ResUtil.dp2px(24));
            if (params instanceof CoordinatorLayout.LayoutParams layout) {
                layout.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                layout.bottomMargin = ResUtil.dp2px(8);
            }
            sheet.setLayoutParams(params);
        }
        Window window = dialog.getWindow();
        if (window != null && getActivity() != null && Util.isFullscreen(getActivity()))
            Util.hideSystemUI(window);
    }
}
