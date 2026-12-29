package com.github.maoyingshi.osc.tv.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.WindowCompat;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.event.RefreshEvent;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.utils.ResUtil;
import com.github.maoyingshi.osc.tv.utils.Util;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

public abstract class BaseBottomSheetDialog extends BottomSheetDialogFragment {

    protected abstract ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container);

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        dialog.setOnShowListener(d -> {
            if (!isAdded() || getContext() == null) return;
            setBehavior(dialog);
        });
        Window window = dialog.getWindow();
        if (window == null) return dialog;
        // Sheet windows are never intentionally translucent; pin
        // alpha so no theme/animation state can leave the panel
        // see-through at translucency 0.
        WindowManager.LayoutParams attrs = window.getAttributes();
        attrs.alpha = 1f;
        window.setAttributes(attrs);
        if (stableOverlay()) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_FULLSCREEN);
            window.setDimAmount(0f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
            WindowCompat.setDecorFitsSystemWindows(window, true);
        } else {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            if (Util.isFullscreen(getActivity())) window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }
        return dialog;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return getBinding(inflater, container).getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        initView();
        bindDialogTheme();
        initEvent();
        if (!org.greenrobot.eventbus.EventBus.getDefault().isRegistered(this))
            org.greenrobot.eventbus.EventBus.getDefault().register(this);
    }

    @Override
    public void onDestroyView() {
        if (org.greenrobot.eventbus.EventBus.getDefault().isRegistered(this))
            org.greenrobot.eventbus.EventBus.getDefault().unregister(this);
        super.onDestroyView();
    }

    /** Glass/theme toggled while open: re-bind in place (see BaseAlertDialog). */
    @org.greenrobot.eventbus.Subscribe(threadMode = org.greenrobot.eventbus.ThreadMode.MAIN)
    public void onThemeRefresh(Object event) {
        if (!(event instanceof RefreshEvent refresh)
                || refresh.getType() != RefreshEvent.Type.THEME) return;
        Dialog dialog = getDialog();
        if (dialog == null || !dialog.isShowing()) return;
        bindDialogTheme();
        if (dialog.getWindow() != null)
            DialogControlTheme.applyOutlinedTree(dialog.getWindow().getDecorView());
        onThemeChanged();
    }

    protected void onThemeChanged() {
    }

    private void bindDialogTheme() {
        Dialog dialog = getDialog();
        if (dialog == null) return;
        ThemeController.bindDialog(dialog);
    }

    @Override
    public void onStart() {
        super.onStart();
        // Sheet container exists by now; re-bind so its themed background
        // (Widget.WebHTV.BottomSheet surfaceContainerHigh) turns glass too.
        bindDialogTheme();
        Dialog dialog = getDialog();
        if (dialog != null && dialog.getWindow() != null) {
            android.view.View decor = dialog.getWindow().getDecorView();
            decor.post(() -> DialogControlTheme.applyOutlinedTree(decor));
        }
    }

    protected void initView() {
    }

    protected void initEvent() {
    }

    protected boolean transparent() {
        return false;
    }

    protected boolean stableOverlay() {
        return false;
    }

    /**
     * Sheet container face, exactly one panel layer: when the
     * content root already draws the panel (sheetBackground /
     * panelBackground / XML shape), the container stays
     * transparent under glass so two panel alphas do not stack
     * toward opaque (0.30 over 0.30 would composite to 0.51 at
     * translucency 100%); when the root has no background, the
     * container carries the single panel face. Glass off is
     * opaque either way. Anti-ghosting is scrim + minimum blur
     * (ThemeController.applyGlassWindowEffects).
     */
    protected void underlaySheet(FrameLayout sheet) {
        underlaySheet(sheet, false);
    }

    protected void underlaySheet(FrameLayout sheet, boolean drawer) {
        if (sheet == null) return;
        sheet.setAlpha(1f);
        boolean rootHasPanel = sheet.getChildCount() > 0
                && sheet.getChildAt(0).getBackground() != null;
        if (rootHasPanel && ThemeController.glassEnabled()) {
            sheet.setBackground(null);
            return;
        }
        android.content.Context context = sheet.getContext();
        sheet.setBackground(drawer
                ? com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme.drawerBackground(
                        context, com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme.tokens(context))
                : com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme.sheetBackground(
                        context, com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme.tokens(context)));
    }

    protected void setBehavior(BottomSheetDialog dialog) {
        FrameLayout sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet == null) return;
        sheet.setClickable(true);
        sheet.setFocusable(true);
        if (!transparent()) underlaySheet(sheet);
        if (transparent()) {
            int color = ResUtil.getColor(R.color.transparent);
            sheet.setBackgroundColor(color);
            if (sheet.getParent() instanceof View) ((View) sheet.getParent()).setBackgroundColor(color);
            Window window = dialog.getWindow();
            if (window != null) window.setBackgroundDrawableResource(android.R.color.transparent);
        }
        BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(sheet);
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        behavior.setSkipCollapsed(true);
    }
}
