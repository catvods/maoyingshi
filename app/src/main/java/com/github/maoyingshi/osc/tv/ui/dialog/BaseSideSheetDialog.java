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
import androidx.appcompat.app.AppCompatDialogFragment;
import androidx.core.view.WindowCompat;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.event.RefreshEvent;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.utils.Util;
import com.google.android.material.sidesheet.SideSheetDialog;

public abstract class BaseSideSheetDialog extends AppCompatDialogFragment {

    private boolean fullscreen;

    protected abstract ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container);

    protected abstract int getWidth();

    protected boolean edgeToEdgeOnFullscreen() {
        return false;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        SideSheetDialog dialog = new SideSheetDialog(requireContext());
        dialog.getBehavior().setDraggable(false);
        Window window = dialog.getWindow();
        if (window == null) return dialog;
        fullscreen = Util.isFullscreen(getActivity());
        if (fullscreen) {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            Util.hideSystemUI(window);
            if (edgeToEdgeOnFullscreen()) WindowCompat.setDecorFitsSystemWindows(window, false);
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

    protected void initView() {
    }

    protected void initEvent() {
    }

    @Override
    public void onStart() {
        super.onStart();
        applyWindow();
        // Sheet container exists by now; re-bind so its background (and any
        // view initEvent added) reaches the binder too.
        bindDialogTheme();
        Dialog dialog = getDialog();
        if (dialog != null && dialog.getWindow() != null) {
            android.view.View decor = dialog.getWindow().getDecorView();
            decor.post(() -> DialogControlTheme.applyOutlinedTree(decor));
        }
        FrameLayout sheet = getDialog().findViewById(com.google.android.material.R.id.m3_side_sheet);
        if (sheet == null) return;
        if (edgeToEdgeOnFullscreen() && fullscreen) {
            if (sheet.getParent() instanceof ViewGroup) ((ViewGroup) sheet.getParent()).setPadding(0, 0, 0, 0);
            sheet.setPadding(0, 0, 0, 0);
        }
        ViewGroup.LayoutParams params = sheet.getLayoutParams();
        params.width = getWidth();
        if (edgeToEdgeOnFullscreen() && fullscreen && params instanceof ViewGroup.MarginLayoutParams) {
            ((ViewGroup.MarginLayoutParams) params).setMargins(0, 0, 0, 0);
        }
        sheet.setLayoutParams(params);
    }

    private void applyWindow() {
        if (!fullscreen || getDialog() == null || getDialog().getWindow() == null) return;
        Window window = getDialog().getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Util.hideSystemUI(window);
        if (!edgeToEdgeOnFullscreen()) return;
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
    }
}
