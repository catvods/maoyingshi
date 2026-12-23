package com.github.maoyingshi.osc.tv.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.event.RefreshEvent;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.WebHtvAlertDialogBuilder;
import com.github.maoyingshi.osc.tv.utils.ResUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

public abstract class BaseAlertDialog extends DialogFragment {

    protected abstract ViewBinding getBinding();

    protected abstract MaterialAlertDialogBuilder getBuilder();

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Dialog dialog = getBuilder().create();
        initView();
        initEvent();
        // AlertController installs the custom view and the action buttons during
        // show(). Binding here only registers the binder root; the descendant-count
        // watcher re-walks the tree once those children appear. The dialog's own
        // OnShowListener is deliberately left untouched because
        // MaterialAlertDialogBuilder already owns it for its background insets.
        ThemeController.bindDialog(dialog);
        if (!EventBus.getDefault().isRegistered(this)) EventBus.getDefault().register(this);
        return dialog;
    }

    @Override
    public void onDestroyView() {
        if (EventBus.getDefault().isRegistered(this)) EventBus.getDefault().unregister(this);
        super.onDestroyView();
    }

    /**
     * Glass/theme toggled while this dialog is open (e.g. from the Flutter
     * settings host, which does not recreate): re-bind in place instead of
     * serving the open-time snapshot until reopened. Snapshot-style dialogs
     * override {@link #onThemeChanged()} to re-resolve their own palette.
     */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onThemeRefresh(Object event) {
        if (!(event instanceof RefreshEvent refresh)
                || refresh.getType() != RefreshEvent.Type.THEME) return;
        Dialog dialog = getDialog();
        if (dialog == null || !dialog.isShowing()) return;
        ThemeController.bindDialog(dialog);
        if (dialog.getWindow() != null)
            DialogControlTheme.applyOutlinedTree(dialog.getWindow().getDecorView());
        onThemeChanged();
    }

    protected void onThemeChanged() {
    }

    @Override
    public void onStart() {
        super.onStart();
        Dialog dialog = getDialog();
        if (dialog == null || dialog.getWindow() == null) return;
        // Header icons only become clickable in initEvent and rows bind
        // after layout; walk the tree once shown so bare icons/inputs in
        // every dialog take the glass face without per-dialog wiring.
        android.view.View decor = dialog.getWindow().getDecorView();
        decor.post(() -> DialogControlTheme.applyOutlinedTree(decor));
    }

    protected MaterialAlertDialogBuilder builder() {
        return new WebHtvAlertDialogBuilder(requireActivity(), R.style.ThemeOverlay_WebHTV_Dialog);
    }

    protected void initView() {
    }

    protected void initEvent() {
    }

    protected void setWidth(float factor) {
        if (getDialog() == null || getDialog().getWindow() == null) return;
        WindowManager.LayoutParams params = getDialog().getWindow().getAttributes();
        params.width = (int) (ResUtil.getScreenWidth() * factor);
        getDialog().getWindow().setAttributes(params);
    }
}
