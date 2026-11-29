package com.github.maoyingshi.osc.tv.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.WindowCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.bean.Vod;
import com.github.maoyingshi.osc.tv.databinding.DialogQuickSearchBinding;
import com.github.maoyingshi.osc.tv.setting.Setting;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeSeed;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.adapter.QuickAdapter;
import com.github.maoyingshi.osc.tv.utils.ResUtil;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.List;

public class QuickSearchDialog extends BaseBottomSheetDialog implements QuickAdapter.OnClickListener {

    private final List<Vod> pending;
    private DialogQuickSearchBinding binding;
    private QuickAdapter.OnClickListener listener;
    private OnSearchListener searchListener;
    private OnDismissListener dismissListener;
    private QuickAdapter adapter;
    private String keyword;
    private String title;
    private boolean lightTheme;

    public QuickSearchDialog() {
        this.pending = new ArrayList<>();
    }

    public static QuickSearchDialog create() {
        return new QuickSearchDialog();
    }

    public interface OnSearchListener {
        void onSearch(String keyword);
    }

    public interface OnDismissListener {
        void onDismiss();
    }

    public QuickSearchDialog title(String title) {
        this.title = title;
        return this;
    }

    public QuickSearchDialog keyword(String keyword) {
        this.keyword = keyword;
        return this;
    }

    /** 详情页亮/暗（VideoActivity.currentVideoDetailLight），弹层底色与文字跟它走。 */
    public QuickSearchDialog lightTheme(boolean light) {
        this.lightTheme = light;
        return this;
    }

    public QuickSearchDialog listener(QuickAdapter.OnClickListener listener) {
        this.listener = listener;
        return this;
    }

    public QuickSearchDialog searchListener(OnSearchListener listener) {
        this.searchListener = listener;
        return this;
    }

    public QuickSearchDialog dismissListener(OnDismissListener listener) {
        this.dismissListener = listener;
        return this;
    }

    public QuickSearchDialog items(List<Vod> items) {
        pending.addAll(items);
        return this;
    }

    public void show(FragmentActivity activity) {
        for (Fragment fragment : activity.getSupportFragmentManager().getFragments()) if (fragment instanceof QuickSearchDialog) return;
        show(activity.getSupportFragmentManager(), null);
    }

    public boolean isActive() {
        return isAdded() && !isRemoving();
    }

    public void clear() {
        pending.clear();
        if (adapter != null) adapter.clear();
        if (binding != null) binding.empty.setVisibility(View.GONE);
    }

    public void addAll(List<Vod> items) {
        if (items == null || items.isEmpty()) return;
        if (adapter == null) pending.addAll(items);
        else adapter.addAll(items);
        updateEmpty();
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
        return binding = DialogQuickSearchBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        binding.title.setText(title);
        binding.keyword.setText(keyword);
        binding.keyword.setSelection(binding.keyword.length());
        binding.search.setOnClickListener(view -> submitSearch());
        binding.keyword.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEARCH) return false;
            submitSearch();
            return true;
        });
        binding.recycler.setHasFixedSize(true);
        binding.recycler.setAdapter(adapter = new QuickAdapter(this));
        if (!pending.isEmpty()) adapter.addAll(pending);
        binding.empty.setVisibility(View.GONE);
    }

    @Override
    protected void initEvent() {
        applySheetTheme();
    }

    /** 快搜弹层跟详情页底色走同一口径：主题 surface 三段渐变 + 主题 onSurface 文字。
     * 旧底是写死紫渐变（shape_quick_search_panel），与简介弹层同一份色值，
     * ThemeBinder 只改写基线角色色、碰不到它，所以这里运行时覆盖（initEvent 在
     * bindDialogTheme 之后跑，显式颜色不会再被改写）。文字用的
     * ?attr/webhtvColorOnWallpaper 是壁纸白字，浅底下不可读，一并改成 onSurface；
     * 浅色下搜索框、搜索按钮与结果卡片也换成主题容器色（深色沿用 XML 的半透明白，配深底正好）。 */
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
        binding.keyword.setTextColor(tokens.colorOnSurface());
        binding.keyword.setHintTextColor(tokens.colorOnSurfaceVariant());
        binding.search.setImageTintList(ColorStateList.valueOf(tokens.colorOnSurface()));
        if (lightTheme) {
            binding.keyword.setBackground(sheetFieldBackground(tokens));
            binding.search.setBackground(sheetFieldBackground(tokens));
            if (adapter != null) adapter.setItemTheme(tokens.colorOnSurface(), tokens.colorOnSurfaceVariant(),
                    tokens.colorSurfaceContainerHigh(), withAlpha(tokens.colorOutline(), 0x66),
                    withAlpha(tokens.colorOnSurface(), 0x1A));
        }
    }

    /** 搜索框/搜索按钮的浅色底：主题容器色 + 描边，6dp 圆角（沿用 XML 形状）。 */
    private GradientDrawable sheetFieldBackground(ThemeTokens tokens) {
        GradientDrawable field = new GradientDrawable();
        field.setColor(tokens.colorSurfaceContainer());
        field.setCornerRadius(ResUtil.dp2px(6));
        field.setStroke(ResUtil.dp2px(1), withAlpha(tokens.colorOutline(), 0x66));
        return field;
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
        if (ResUtil.isLand(requireContext())) return Math.max(ResUtil.dp2px(260), Math.min(ResUtil.dp2px(430), Math.round(screen * 0.78f)));
        return Math.max(ResUtil.dp2px(360), Math.min(ResUtil.dp2px(560), Math.round(screen * 0.58f)));
    }

    private void updateEmpty() {
        if (binding == null || adapter == null) return;
        binding.empty.setVisibility(adapter.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void submitSearch() {
        if (binding == null) return;
        String value = binding.keyword.getText() == null ? "" : binding.keyword.getText().toString().trim();
        if (TextUtils.isEmpty(value)) return;
        keyword = value;
        binding.title.setText(getString(R.string.detail_search, value));
        hideKeyboard();
        clear();
        if (searchListener != null) searchListener.onSearch(value);
    }

    private void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager != null) manager.hideSoftInputFromWindow(binding.keyword.getWindowToken(), 0);
        binding.keyword.clearFocus();
    }

    @Override
    public void onItemClick(Vod item) {
        if (listener != null) listener.onItemClick(item);
        dismiss();
    }

    @Override
    public void onDismiss(@NonNull android.content.DialogInterface dialog) {
        super.onDismiss(dialog);
        if (dismissListener != null) dismissListener.onDismiss();
    }
}
