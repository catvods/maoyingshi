package com.github.maoyingshi.osc.tv.ui.dialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.databinding.DialogSubtitleSourcesBinding;
import com.github.maoyingshi.osc.tv.databinding.ItemSubtitleServiceBinding;
import com.github.maoyingshi.osc.tv.setting.SubtitleServiceSetting;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;
import com.github.maoyingshi.osc.tv.setting.SubtitleServiceSetting.Option;
import com.github.maoyingshi.osc.tv.setting.SubtitleServiceSetting.Service;
import com.github.maoyingshi.osc.tv.utils.Util;

import java.util.List;

public final class SubtitleSourcesDialog extends BaseBottomSheetDialog {

    static final String RESULT = "subtitle_source_selected";
    static final String RESULT_MANAGE = "subtitle_source_manage";

    private static final String TAG = "subtitle_sources";
    private static final String SOURCE = "source";

    private DialogSubtitleSourcesBinding binding;

    static void show(FragmentManager manager, @Nullable Service selected) {
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        SubtitleSourcesDialog dialog = new SubtitleSourcesDialog();
        Bundle args = new Bundle();
        putSource(args, selected);
        dialog.setArguments(args);
        dialog.show(manager, TAG);
    }

    @Nullable
    static Service getSource(Bundle bundle) {
        String name = bundle.getString(SOURCE);
        return name == null ? null : Service.valueOf(name);
    }

    static void putSource(Bundle bundle, @Nullable Service service) {
        if (service != null) bundle.putString(SOURCE, service.name());
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        binding = DialogSubtitleSourcesBinding.inflate(inflater, container, false);
        // 面板跟随主题（此前写死深色底 + 白字，与字幕服务列表同族）。
        ThemeTokens tokens = PlaybackPanelTheme.tokens(requireContext());
        binding.getRoot().setBackground(PlaybackPanelTheme.sheetBackground(requireContext(), tokens));
        PlaybackPanelTheme.applyTitle(binding.title, tokens);
        PlaybackPanelTheme.applyMuted(binding.manage, tokens);
        PlaybackPanelTheme.applyMuted(binding.empty, tokens);
        return binding;
    }

    @Override
    protected boolean transparent() {
        return !Util.isLeanback();
    }

    @Override
    protected void initView() {
        List<Option> options = SubtitleServiceSetting.getReadyOptions();
        Service source = getSource(requireArguments());
        Service selected = options.stream().anyMatch(option -> option.service() == source) ? source : null;
        binding.empty.setVisibility(options.isEmpty() ? View.VISIBLE : View.GONE);
        addSource(null, selected);
        for (Option option : options) addSource(option.service(), selected);
    }

    @Override
    protected void initEvent() {
        binding.manage.setOnClickListener(view -> {
            getParentFragmentManager().setFragmentResult(RESULT_MANAGE, Bundle.EMPTY);
            dismiss();
        });
    }

    private void addSource(@Nullable Service service, @Nullable Service selected) {
        int label = service == null ? R.string.subtitle_source_all : service.label;
        ItemSubtitleServiceBinding row = ItemSubtitleServiceBinding.inflate(getLayoutInflater(), binding.services, false);
        ThemeTokens tokens = PlaybackPanelTheme.tokens(requireContext());
        PlaybackPanelTheme.applyRow(row.getRoot(), tokens);
        row.getRoot().setSelected(service == selected);
        row.serviceName.setDuplicateParentStateEnabled(true);
        row.serviceStatus.setDuplicateParentStateEnabled(true);
        PlaybackPanelTheme.applyRowText(row.serviceName, tokens, false);
        PlaybackPanelTheme.applyRowText(row.serviceStatus, tokens, true);
        row.serviceName.setText(label);
        row.serviceStatus.setText(service == selected ? "✓" : "");
        row.getRoot().setOnClickListener(view -> selectSource(service));
        binding.services.addView(row.getRoot());
        if (service == selected) row.getRoot().post(row.getRoot()::requestFocus);
    }

    private void selectSource(@Nullable Service service) {
        Bundle result = new Bundle();
        putSource(result, service);
        getParentFragmentManager().setFragmentResult(RESULT, result);
        dismiss();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
