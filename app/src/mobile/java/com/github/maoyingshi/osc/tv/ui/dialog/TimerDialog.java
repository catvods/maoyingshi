package com.github.maoyingshi.osc.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.databinding.DialogTimerBinding;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;
import com.github.maoyingshi.osc.tv.utils.Timer;
import com.github.maoyingshi.osc.tv.utils.Util;

import java.util.Formatter;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public class TimerDialog extends BaseBottomSheetDialog implements Timer.Callback {

    private final StringBuilder builder;
    private final Formatter formatter;
    private DialogTimerBinding binding;

    public TimerDialog() {
        builder = new StringBuilder();
        formatter = new Formatter(builder, Locale.getDefault());
    }

    public static TimerDialog create() {
        return new TimerDialog();
    }

    public void show(FragmentActivity activity) {
        // activity 为空/正在结束、或 FragmentManager 已保存状态时 show 会抛
        // IllegalStateException（Can not perform this action after
        // onSaveInstanceState），此前无防护直接崩；与其它面板同款先检查。
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        androidx.fragment.app.FragmentManager manager =
                activity.getSupportFragmentManager();
        if (manager == null || manager.isStateSaved()) return;
        for (Fragment f : manager.getFragments()) if (f instanceof TimerDialog) return;
        try {
            show(manager, null);
        } catch (IllegalStateException ignored) {
            // 检查与 show 之间状态刚保存：放弃本次弹出，不崩。
        }
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogTimerBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        onTick(Timer.get().getTick());
        binding.list.setVisibility(Timer.get().isRunning() ? View.GONE : View.VISIBLE);
        binding.timer.setVisibility(Timer.get().isRunning() ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void initEvent() {
        // initEvent 在 bindDialogTheme 之后跑，显式主题色不会再被 ThemeBinder 改写。
        applyPanelTheme();
        Timer.get().setCallback(this);
        binding.delay.setOnClickListener(this::onDelay);
        binding.reset.setOnClickListener(this::onReset);
        binding.time1.setOnClickListener(this::setTimer);
        binding.time2.setOnClickListener(this::setTimer);
        binding.time3.setOnClickListener(this::setTimer);
        binding.time4.setOnClickListener(this::setTimer);
    }

    /**
     * 面板跟随主题：背景/标题/倒计时走 PlaybackPanelTheme，时长行与
     * 延时/取消按钮走 chip 底+字色（此前是写死的深蓝玻璃 + 壁纸白字）。
     * delay/reset 是 MaterialButton，换 chip 底前先清掉 XML 的
     * backgroundTint，否则 tint 会把 chip 底色染掉。
     */
    private void applyPanelTheme() {
        ThemeTokens tokens = PlaybackPanelTheme.tokens(requireContext());
        binding.getRoot().setBackground(PlaybackPanelTheme.sheetBackground(requireContext(), tokens));
        // 标题 TextView 在布局里没有 id：root 第一个子 view 是标题行，其第一个子 view 是标题。
        if (binding.getRoot() instanceof ViewGroup root && root.getChildCount() > 0
                && root.getChildAt(0) instanceof ViewGroup header && header.getChildCount() > 0
                && header.getChildAt(0) instanceof TextView title) {
            PlaybackPanelTheme.applyTitle(title, tokens);
        }
        PlaybackPanelTheme.applyChip(binding.time1, tokens);
        PlaybackPanelTheme.applyChip(binding.time2, tokens);
        PlaybackPanelTheme.applyChip(binding.time3, tokens);
        PlaybackPanelTheme.applyChip(binding.time4, tokens);
        PlaybackPanelTheme.applyTitle(binding.tick, tokens);
        binding.delay.setBackgroundTintList(null);
        PlaybackPanelTheme.applyChip(binding.delay, tokens);
        binding.reset.setBackgroundTintList(null);
        PlaybackPanelTheme.applyChip(binding.reset, tokens);
    }

    private void setTimer(View view) {
        int minutes = Integer.parseInt(view.getTag().toString());
        Timer.get().set(TimeUnit.MINUTES.toMillis(minutes));
        dismiss();
    }

    private void onDelay(View view) {
        Timer.get().delay();
    }

    private void onReset(View view) {
        Timer.get().reset();
        dismiss();
    }

    @Override
    public void onTick(long tick) {
        if (binding == null) return;
        binding.tick.setText(Util.format(builder, formatter, tick));
    }

    @Override
    public void onFinish() {
        Timer.get().setCallback(null);
        if (isAdded()) dismissAllowingStateLoss();
    }

    @Override
    protected boolean transparent() {
        return true;
    }

    @Override
    protected boolean stableOverlay() {
        return true;
    }

    @Override
    public void onDestroyView() {
        Timer.get().setCallback(null);
        binding = null;
        super.onDestroyView();
    }

    @Override
    public void dismiss() {
        Timer.get().setCallback(null);
        if (!isAdded()) return;
        if (isStateSaved()) super.dismissAllowingStateLoss();
        else super.dismiss();
    }

    @Override
    public void dismissAllowingStateLoss() {
        Timer.get().setCallback(null);
        if (!isAdded()) return;
        super.dismissAllowingStateLoss();
    }
}
