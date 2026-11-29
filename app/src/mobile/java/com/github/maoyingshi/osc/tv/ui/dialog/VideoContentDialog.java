package com.github.maoyingshi.osc.tv.ui.dialog;

import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.WindowCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.databinding.DialogVideoContentBinding;
import com.github.maoyingshi.osc.tv.setting.Setting;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeSeed;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.utils.ResUtil;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

public class VideoContentDialog extends BaseBottomSheetDialog {

    private DialogVideoContentBinding binding;
    private CharSequence content;
    private boolean lightTheme;

    public static VideoContentDialog create() {
        return new VideoContentDialog();
    }

    public VideoContentDialog content(CharSequence content) {
        this.content = content;
        return this;
    }

    /** 详情页亮/暗（VideoActivity.currentVideoDetailLight），弹层底色与文字跟它走。 */
    public VideoContentDialog lightTheme(boolean light) {
        this.lightTheme = light;
        return this;
    }

    public void show(FragmentActivity activity) {
        if (TextUtils.isEmpty(content)) return;
        for (Fragment fragment : activity.getSupportFragmentManager().getFragments()) if (fragment instanceof VideoContentDialog) return;
        show(activity.getSupportFragmentManager(), null);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        Dialog dialog = super.onCreateDialog(savedInstanceState);
        configureWindow(dialog);
        return dialog;
    }

    @Override
    public void onStart() {
        super.onStart();
        configureWindow(getDialog());
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogVideoContentBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        binding.content.setText(content);
        binding.scroll.post(() -> binding.scroll.scrollTo(0, 0));
    }

    @Override
    protected void initEvent() {
        applySheetTheme();
    }

    /** 简介弹层跟详情页底色走同一口径：主题 surface 三段渐变 + 主题 onSurface 文字。
     * 旧底是写死紫渐变（shape_player_child_sheet_panel），ThemeBinder 只改写基线角色色、碰不到它，
     * 所以这里运行时覆盖（initEvent 在 bindDialogTheme 之后跑，显式颜色不会再被改写）。
     * 文字用的 ?attr/webhtvColorOnWallpaper 是壁纸白字，浅底下不可读，一并改成 onSurface。 */
    private void applySheetTheme() {
        if (binding == null) return;
        ThemeTokens tokens = detailThemeTokens(lightTheme);
        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{withAlpha(tokens.colorSurfaceContainer(), 0xE6), withAlpha(tokens.colorSurface(), 0xD6), withAlpha(tokens.colorSurfaceContainer(), 0xCC)});
        float radius = ResUtil.dp2px(22);
        background.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        background.setStroke(ResUtil.dp2px(1), withAlpha(tokens.colorOutline(), 0x66));
        binding.getRoot().setBackground(background);
        binding.title.setTextColor(tokens.colorOnSurface());
        binding.content.setTextColor(tokens.colorOnSurface());
    }

    private ThemeTokens detailThemeTokens(boolean light) {
        int themeColor = Setting.getThemeColor();
        ThemeSeed seed = themeColor == -1 ? ThemeSeed.NONE
                : (themeColor == 0 ? ThemeSeed.WALLPAPER : ThemeSeed.EXPLICIT);
        int explicit = themeColor == 0 ? 0 : themeColor;
        return ThemeController.tokensForDetail(ThemeController.activeProfile(), seed,
                explicit, Setting.getWallColor(), !light);
    }

    /** Replaces only the alpha of an opaque theme colour. */
    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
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
    protected void setBehavior(BottomSheetDialog dialog) {
        FrameLayout sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet == null) return;
        sheet.setBackgroundColor(ResUtil.getColor(R.color.transparent));
        int height = getPanelHeight();
        ViewGroup.LayoutParams params = sheet.getLayoutParams();
        params.height = height;
        sheet.setLayoutParams(params);
        BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(sheet);
        behavior.setPeekHeight(height);
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        behavior.setSkipCollapsed(true);
        behavior.setDraggable(false);
    }

    private void configureWindow(Dialog dialog) {
        if (dialog == null || dialog.getWindow() == null) return;
        Window window = dialog.getWindow();
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        window.setDimAmount(0f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        WindowCompat.setDecorFitsSystemWindows(window, true);
    }

    private int getPanelHeight() {
        int screen = ResUtil.getScreenHeight(requireContext());
        if (ResUtil.isLand(requireContext())) return Math.max(ResUtil.dp2px(240), Math.min(ResUtil.dp2px(400), Math.round(screen * 0.70f)));
        return Math.max(ResUtil.dp2px(280), Math.min(ResUtil.dp2px(500), Math.round(screen * 0.50f)));
    }
}
