package com.github.maoyingshi.osc.tv.ui.dialog;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;
import android.view.WindowManager;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.databinding.DialogSiteHealthBinding;
import com.github.maoyingshi.osc.tv.setting.Setting;
import com.github.maoyingshi.osc.tv.theme.UiStyleSwitchView;
import com.github.maoyingshi.osc.tv.theme.WebHtvAlertDialogBuilder;
import com.github.maoyingshi.osc.tv.utils.ResUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class SiteHealthDialog extends BaseAlertDialog {

    private DialogSiteHealthBinding binding;
    private Runnable callback;
    private boolean healthSort;
    private boolean dialogSort;

    public static void show(Fragment fragment, Runnable callback) {
        SiteHealthDialog dialog = new SiteHealthDialog();
        dialog.callback = callback;
        dialog.show(fragment.getChildFragmentManager(), null);
    }

    public static void show(FragmentActivity activity, Runnable callback) {
        SiteHealthDialog dialog = new SiteHealthDialog();
        dialog.callback = callback;
        dialog.show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogSiteHealthBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return new WebHtvAlertDialogBuilder(requireActivity(), R.style.ThemeOverlay_WebHTV_Dialog).setView(getBinding().getRoot());
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() == null) return;
        Window window = getDialog().getWindow();
        if (window == null) return;
        WindowManager.LayoutParams params = window.getAttributes();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.getDecorView().setPadding(0, 0, 0, 0);
        params.width = (int) (DialogSafeArea.width(requireActivity(), window) * (ResUtil.isLand(requireContext()) ? 0.44f : 0.92f));
        params.height = WindowManager.LayoutParams.WRAP_CONTENT;
        window.setAttributes(params);
        window.setLayout(params.width, params.height);
        binding.healthSort.requestFocus();
    }

    @Override
    protected void initView() {
        healthSort = Setting.isSiteHealthSort();
        dialogSort = Setting.isSiteHealthDialogSort();
        updateSwitch(binding.healthSort, healthSort);
        updateSwitch(binding.dialogSort, dialogSort);
    }

    @Override
    protected void initEvent() {
        binding.healthSort.setOnCheckedChangeListener((view, checked) -> healthSort = checked);
        binding.dialogSort.setOnCheckedChangeListener((view, checked) -> dialogSort = checked);
        binding.report.setOnClickListener(view -> SiteHealthReportDialog.show(requireActivity()));
        binding.negative.setOnClickListener(view -> dismiss());
        binding.positive.setOnClickListener(view -> onPositive());
    }

    private void updateSwitch(UiStyleSwitchView switchView, boolean enabled) {
        switchView.setChecked(enabled);
    }

    private void onPositive() {
        Setting.putSiteHealthSort(healthSort);
        Setting.putSiteHealthDialogSort(dialogSort);
        if (callback != null) callback.run();
        dismiss();
    }
}
