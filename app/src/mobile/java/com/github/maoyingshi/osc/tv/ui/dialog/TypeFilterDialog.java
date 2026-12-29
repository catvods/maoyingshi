package com.github.maoyingshi.osc.tv.ui.dialog;

import android.app.Dialog;
import android.os.Build;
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
import androidx.fragment.app.Fragment;
import androidx.viewbinding.ViewBinding;

import com.github.maoyingshi.osc.tv.bean.Class;
import com.github.maoyingshi.osc.tv.bean.Filter;
import com.github.maoyingshi.osc.tv.databinding.DialogTypeFilterBinding;
import com.github.maoyingshi.osc.tv.impl.FilterListener;
import com.github.maoyingshi.osc.tv.setting.Setting;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.adapter.FilterAdapter;
import com.github.maoyingshi.osc.tv.ui.adapter.TypeAdapter;
import com.github.maoyingshi.osc.tv.ui.adapter.TypeDialogAdapter;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;
import com.github.maoyingshi.osc.tv.utils.ResUtil;
import com.google.android.flexbox.FlexDirection;
import com.google.android.flexbox.FlexWrap;
import com.google.android.flexbox.FlexboxLayoutManager;

import java.util.List;

/**
 * 首页浏览面板：全部分类 + 筛选合成一个底部面板。
 * 上半是分类 chips（旧 TypeDialog 的内容），下半是筛选组（旧 FilterDialog 的内容）。
 * 点分类不关闭面板：切页后就地刷新高亮与筛选区；点筛选项原样应用（可连选多组）。
 */
public class TypeFilterDialog extends BaseBottomSheetDialog implements TypeAdapter.OnClickListener {

    /** 切分类后取新分类筛选条件的来源，由 VodFragment 提供。 */
    public interface FilterProvider {
        List<Filter> getFilters(int position);
    }

    private DialogTypeFilterBinding binding;
    private TypeAdapter.OnClickListener typeListener;
    private FilterListener filterListener;
    private FilterProvider filterProvider;
    private List<Class> items;
    private List<Filter> filter;
    private TypeDialogAdapter typeAdapter;
    private FilterAdapter filterAdapter;

    public static TypeFilterDialog create() {
        return new TypeFilterDialog();
    }

    public TypeFilterDialog items(List<Class> items) {
        this.items = items;
        return this;
    }

    public TypeFilterDialog filter(List<Filter> filter) {
        this.filter = filter;
        return this;
    }

    public TypeFilterDialog filterProvider(FilterProvider filterProvider) {
        this.filterProvider = filterProvider;
        return this;
    }

    public void show(Fragment fragment) {
        for (Fragment child : fragment.getChildFragmentManager().getFragments()) if (child instanceof TypeFilterDialog) return;
        this.typeListener = (TypeAdapter.OnClickListener) fragment;
        this.filterListener = (FilterListener) fragment;
        show(fragment.getChildFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogTypeFilterBinding.inflate(inflater, container, false);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        Dialog dialog = super.onCreateDialog(savedInstanceState);
        configureWindow(dialog.getWindow());
        return dialog;
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() != null) configureWindow(getDialog().getWindow());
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
    protected void setBehavior(com.google.android.material.bottomsheet.BottomSheetDialog dialog) {
        super.setBehavior(dialog);
        configureWindow(dialog.getWindow());
        FrameLayout sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet != null) sheet.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
    }

    @Override
    protected void initView() {
        applyPanelTheme();
        boolean land = ResUtil.isLand(requireContext());
        int typeRatio = land ? 32 : 40;
        int filterRatio = land ? 32 : 40;
        binding.typeRecycler.setMaxHeight(ResUtil.getScreenHeight(requireContext()) * typeRatio / 100);
        binding.filterRecycler.setMaxHeight(ResUtil.getScreenHeight(requireContext()) * filterRatio / 100);
        binding.typeRecycler.setHasFixedSize(false);
        binding.typeRecycler.setItemAnimator(null);
        FlexboxLayoutManager manager = new FlexboxLayoutManager(requireContext(), FlexDirection.ROW);
        manager.setFlexWrap(FlexWrap.WRAP);
        binding.typeRecycler.setLayoutManager(manager);
        binding.typeRecycler.setAdapter(typeAdapter = new TypeDialogAdapter(this, items));
        binding.filterRecycler.setHasFixedSize(true);
        binding.filterRecycler.setItemAnimator(null);
        refreshFilterSection(filter);
    }

    /** 刷新筛选区：有条件就显示并换数据，没有就整段隐藏，不留空白。 */
    private void refreshFilterSection(List<Filter> filters) {
        boolean visible = filters != null && !filters.isEmpty();
        binding.filterDivider.setVisibility(visible ? View.VISIBLE : View.GONE);
        binding.filterTitle.setVisibility(visible ? View.VISIBLE : View.GONE);
        binding.filterRecycler.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) return;
        binding.filterRecycler.setAdapter(filterAdapter = new FilterAdapter(filterListener, filters));
    }

    @Override
    public void onItemClick(int position, Class item) {
        typeListener.onItemClick(position, item);
        typeAdapter.notifyDataSetChanged();
        if (filterProvider != null) refreshFilterSection(filterProvider.getFilters(position));
    }

    /**
     * 面板跟随主题：底、筛选标题、分隔线成对走 token（与直播/选集等
     * 浮层面板同一套 PlaybackPanelTheme）。此前底是写死的半透明深蓝
     * 渐变（shape_dialog_type_filter_wallpaper，约 60% 不透明，布局里
     * 只作首帧兜底），主题盖不住它，海报标题透出来与 chip 字叠字；
     * chip 本身在 TypeDialogAdapter/ValueAdapter 里同样接 token。
     * 玻璃（液态或全局任一开）时底保留高 tint 透光 + 窗口真模糊，
     * 关时全不透明，浅/深/自定义与系统明暗相反都可读。
     */
    private void applyPanelTheme() {
        ThemeTokens tokens = PlaybackPanelTheme.tokens(requireContext());
        boolean glassOn = Setting.isLiquidGlass() || Setting.isGlassGlobal();
        binding.getRoot().setBackground(
                PlaybackPanelTheme.filterSheetBackground(requireContext(), tokens, glassOn));
        PlaybackPanelTheme.applyTitle(binding.filterTitle, tokens);
        binding.filterDivider.setBackgroundColor(tokens.colorOutlineVariant());
    }

    private void configureWindow(Window window) {
        if (window == null) return;
        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        // 全局玻璃开时 scrim 随通透度加深（与播放设置弹窗同
        // 口径），面板 alpha 跟滑杆（filterSheetBackground）
        // 时海报标题不透出来叠字；关时无 dim 原样。
        WindowManager.LayoutParams params = window.getAttributes();
        if (Setting.isGlassGlobal()) {
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            params.dimAmount = 0.18f
                    + 0.34f * (Setting.getGlassGlobalTranslucency() / 100f);
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            params.dimAmount = 0f;
        }
        window.setAttributes(params);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        WindowCompat.setDecorFitsSystemWindows(window, true);
        applyPanelBlur(window);
    }

    /**
     * 窗口背景真模糊（API 31+）：液态玻璃与全局玻璃任一开都模糊，
     * 半径取已开那套的模糊设置（两套都开取大者），下限 12dp——
     * 面板压在海报网格上，半径太小身后标题仍可辨、与 chip 字叠字；
     * scrim 随通透度加深是另一道保证，低版本无窗口模糊时
     * 靠它压字。两套玻璃都关则明确清零，面板全不透明。
     * ThemeController.bindDialog 只按液态玻璃设半径且在 initView
     * 之后跑，这里在 setBehavior（show 时）再设一次覆盖它。
     */
    private void applyPanelBlur(Window window) {
        if (window == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S || getContext() == null) return;
        int radiusDp = 0;
        if (Setting.isLiquidGlass()) radiusDp = Math.max(radiusDp, Setting.getGlassBlur());
        if (Setting.isGlassGlobal()) {
            // 模糊半径随通透度放大（0.4x->1.6x，下限 6+26t dp，
            // 与 ThemeController 同口径）：面板越透，身后海报字
            // 糊得越狠，不叠字且滑杆全程可见变化。
            float t = Setting.getGlassGlobalTranslucency() / 100f;
            // Minimum blur 12t dp even at blur setting 0: the
            // panel is truly translucent now (0.30 at 100%), so
            // poster titles behind must stay frosted, not readable
            // ghost text. At t=0 the panel is opaque, floor is 0.
            radiusDp = Math.max(radiusDp, Math.round(Math.min(48f,
                    Math.max(Setting.getGlassGlobalBlur() * (0.4f + 1.2f * t),
                            12f * t))));
        }
        float density = getContext().getResources().getDisplayMetrics().density;
        int radiusPx = Math.round(radiusDp * density);
        // onCreateDialog 时 decorView 还没建，PhoneWindow.setBackgroundBlurRadius
        // 内部对 null decor 调方法直接 NPE（Realme Android 16 真机实锤）。
        // decor 未就绪就 post 到 decor 队列等它建好再设；任何厂商实现
        // 不支持窗口模糊时吞掉异常，回落高 tint 面（filterSheetBackground
        // 本就保证可读），绝不因模糊崩弹窗。
        View decor = window.peekDecorView();
        if (decor == null) {
            window.getDecorView().post(() -> setBlurRadiusQuietly(window, radiusPx));
        } else {
            setBlurRadiusQuietly(window, radiusPx);
        }
    }

    private void setBlurRadiusQuietly(Window window, int radiusPx) {
        try {
            if (window.peekDecorView() != null) window.setBackgroundBlurRadius(radiusPx);
        } catch (RuntimeException ignored) {
            // 窗口模糊不可用：保持高 tint 面，不崩。
        }
    }
}
