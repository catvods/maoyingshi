package com.github.maoyingshi.osc.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.media3.common.MediaEdition;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.databinding.DialogTitleBinding;
import com.github.maoyingshi.osc.tv.player.PlayerManager;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.adapter.TitleAdapter;
import com.github.maoyingshi.osc.tv.ui.custom.SpaceItemDecoration;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;
import com.github.maoyingshi.osc.tv.utils.Util;

public final class TitleDialog extends BaseBottomSheetDialog implements TitleAdapter.OnClickListener {

    private final TitleAdapter adapter;
    private DialogTitleBinding binding;
    private PlayerManager player;

    public static TitleDialog create() {
        return new TitleDialog();
    }

    public TitleDialog() {
        this.adapter = new TitleAdapter(this);
    }

    public TitleDialog player(PlayerManager player) {
        this.player = player;
        return this;
    }

    public void show(FragmentActivity activity) {
        for (Fragment f : activity.getSupportFragmentManager().getFragments()) if (f instanceof TitleDialog) return;
        show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogTitleBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        binding.recycler.setItemAnimator(null);
        binding.recycler.setHasFixedSize(true);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(1, 16));
        binding.recycler.setAdapter(adapter.addAll(player.getCurrentMediaEditions()));
        binding.recycler.post(() -> binding.recycler.scrollToPosition(adapter.getSelected()));
        binding.recycler.setVisibility(adapter.getItemCount() == 0 ? View.GONE : View.VISIBLE);
    }

    @Override
    protected void initEvent() {
        // initEvent 在 bindDialogTheme 之后跑，显式主题色不会再被 ThemeBinder 改写。
        ThemeTokens tokens = PlaybackPanelTheme.tokens(requireContext());
        binding.getRoot().setBackground(PlaybackPanelTheme.sheetBackground(requireContext(), tokens));
        PlaybackPanelTheme.applyTitle(binding.title, tokens);
        adapter.setPanelTokens(tokens);
    }

    @Override
    public void onItemClick(MediaEdition item) {
        player.setTitle(item);
        dismiss();
    }

    @Override
    protected boolean transparent() {
        return !Util.isLeanback();
    }

    @Override
    protected boolean stableOverlay() {
        return !Util.isLeanback();
    }
}
