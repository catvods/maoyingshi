package com.github.maoyingshi.osc.tv.ui.dialog;

import android.content.DialogInterface;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.databinding.DialogTranslationServicesBinding;
import com.github.maoyingshi.osc.tv.databinding.ItemTranslationServiceBinding;
import com.github.maoyingshi.osc.tv.setting.SubtitleTranslationSetting;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;
import com.github.maoyingshi.osc.tv.setting.SubtitleTranslationSetting.Option;
import com.github.maoyingshi.osc.tv.setting.SubtitleTranslationSetting.Service;
import com.github.maoyingshi.osc.tv.utils.Util;

import java.util.List;

public final class TranslationServicesDialog extends BaseBottomSheetDialog {

    public static final String RESULT = "translation_services_changed";
    private static final String TAG = "translation_services";

    private DialogTranslationServicesBinding binding;
    private boolean changed;

    public static void show(FragmentManager manager) {
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) new TranslationServicesDialog().show(manager, TAG);
    }

    @Override
    public void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        changed = state != null && state.getBoolean(RESULT);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(RESULT, changed);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        binding = DialogTranslationServicesBinding.inflate(inflater, container, false);
        // 面板跟随主题（此前整面写死深色 #171A20 系）。
        ThemeTokens tokens = PlaybackPanelTheme.tokens(requireContext());
        binding.getRoot().setBackground(PlaybackPanelTheme.sheetBackground(requireContext(), tokens));
        PlaybackPanelTheme.applyTitle(binding.title, tokens);
        PlaybackPanelTheme.applyMuted(binding.hint, tokens);
        return binding;
    }

    @Override
    protected boolean transparent() {
        return !Util.isLeanback();
    }

    @Override
    protected void initView() {
        refresh(null);
    }

    @Override
    protected void initEvent() {
        getChildFragmentManager().setFragmentResultListener(TranslationServiceDialog.RESULT, getViewLifecycleOwner(), (key, result) -> onServiceChanged(result));
    }

    private void onServiceChanged(Bundle result) {
        changed = true;
        refresh(TranslationServiceDialog.getService(result));
    }

    private void refresh(@Nullable Service focus) {
        binding.services.removeAllViews();
        List<Option> options = SubtitleTranslationSetting.getOptions();
        for (int i = 0; i < options.size(); i++) {
            addService(options.get(i), i, options.size(), focus);
        }
    }

    private void addService(Option option, int index, int count, @Nullable Service focus) {
        ItemTranslationServiceBinding row = ItemTranslationServiceBinding.inflate(getLayoutInflater(), binding.services, false);
        ThemeTokens tokens = PlaybackPanelTheme.tokens(requireContext());
        PlaybackPanelTheme.applyRow(row.serviceRow, tokens);
        PlaybackPanelTheme.applyRow(row.serviceItem, tokens);
        PlaybackPanelTheme.applyTitle(row.serviceName, tokens);
        PlaybackPanelTheme.applyMuted(row.serviceStatus, tokens);
        PlaybackPanelTheme.applyIconButton(row.moveUp, tokens);
        PlaybackPanelTheme.applyIconButton(row.moveDown, tokens);
        row.serviceName.setText(option.service().label);
        row.serviceStatus.setText(getStatus(option));
        row.serviceItem.setOnClickListener(view -> TranslationServiceDialog.show(getChildFragmentManager(), option.service()));
        boolean canUp = index > 0;
        boolean canDown = index < count - 1;
        row.moveUp.setEnabled(canUp);
        row.moveUp.setAlpha(canUp ? 1f : 0.35f);
        row.moveUp.setOnClickListener(view -> moveService(option.service(), -1));
        row.moveDown.setEnabled(canDown);
        row.moveDown.setAlpha(canDown ? 1f : 0.35f);
        row.moveDown.setOnClickListener(view -> moveService(option.service(), 1));
        binding.services.addView(row.getRoot());
        if (option.service() == focus || (focus == null && Util.isLeanback() && index == 0)) {
            row.serviceItem.post(row.serviceItem::requestFocus);
        }
    }

    private void moveService(Service service, int delta) {
        SubtitleTranslationSetting.move(service, delta);
        changed = true;
        refresh(service);
    }

    public static int getStatus(Option option) {
        if (!option.enabled()) return R.string.translation_service_status_disabled;
        return option.isReady() ? R.string.translation_service_status_ready : R.string.translation_service_status_needs_setup;
    }

    @Override
    public void onDismiss(@NonNull DialogInterface dialog) {
        if (changed && isAdded()) getParentFragmentManager().setFragmentResult(RESULT, Bundle.EMPTY);
        super.onDismiss(dialog);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
