package com.github.maoyingshi.osc.tv.ui.holder;

import android.content.Context;
import android.content.ContextWrapper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.github.maoyingshi.osc.tv.bean.Episode;
import com.github.maoyingshi.osc.tv.bean.TmdbEpisode;
import com.github.maoyingshi.osc.tv.databinding.AdapterEpisodeGridBinding;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;
import com.github.maoyingshi.osc.tv.ui.adapter.EpisodeAdapter;
import com.github.maoyingshi.osc.tv.ui.base.BaseEpisodeHolder;
import com.github.maoyingshi.osc.tv.ui.dialog.EpisodeDetailDialog;
import com.github.maoyingshi.osc.tv.ui.helper.EpisodeCardImagePolicy;
import com.github.maoyingshi.osc.tv.ui.helper.EpisodeCardPolicy;
import com.github.maoyingshi.osc.tv.ui.helper.TmdbEpisodeMatcher;
import com.github.maoyingshi.osc.tv.utils.ImgUtil;
import com.github.maoyingshi.osc.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class EpisodeGridHolder extends BaseEpisodeHolder {

    private final EpisodeAdapter.OnClickListener listener;
    private final AdapterEpisodeGridBinding binding;
    private boolean useTmdbCard;
    private boolean nativeGridExpanded;
    private boolean quadMode;
    private ThemeTokens panelTokens;
    private boolean nativeMultiLine;
    private Episode boundItem;
    private String fallbackStillUrl = "";
    private final int maxSingleWidth;
    private final int horizontalPadding;
    private final int cardMargin;
    private final int sideFileSizeMinWidth;
    private final int itemSpacing;
    private final ViewGroup recycler;

    public EpisodeGridHolder(@NonNull AdapterEpisodeGridBinding binding, EpisodeAdapter.OnClickListener listener) {
        this(binding, listener, null);
    }

    public EpisodeGridHolder(@NonNull AdapterEpisodeGridBinding binding, EpisodeAdapter.OnClickListener listener, ViewGroup recycler) {
        super(binding.getRoot());
        this.binding = binding;
        this.listener = listener;
        this.recycler = recycler;
        this.maxSingleWidth = ResUtil.getScreenWidth();
        this.horizontalPadding = ResUtil.dp2px(12);
        this.cardMargin = ResUtil.dp2px(6);
        // 徽标 96dp + 右内边距 + 至少 4 个字的标题空间，低于此宽度就改用纵向堆叠
        this.sideFileSizeMinWidth = ResUtil.dp2px(96 + 12 + 64);
        this.itemSpacing = ResUtil.dp2px(8);
    }

    @Override
    public void setUseTmdbCard(boolean useTmdbCard) {
        this.useTmdbCard = useTmdbCard;
    }

    @Override
    public void setFallbackStillUrl(String fallbackStillUrl) {
        this.fallbackStillUrl = TextUtils.isEmpty(fallbackStillUrl) ? "" : fallbackStillUrl;
    }

    @Override
    public void setNativeGridExpanded(boolean nativeGridExpanded) {
        this.nativeGridExpanded = nativeGridExpanded;
    }

    @Override
    public void setQuadMode(boolean quadMode) {
        this.quadMode = quadMode;
    }

    @Override
    public void setPanelTokens(ThemeTokens panelTokens) {
        this.panelTokens = panelTokens;
    }

    @Override
    public void initView(Episode item) {
        updateLayout();
        // 验证 TMDB 匹配：只有文件名有有效集号且与 TMDB 集号一致时才匹配
        TmdbEpisode episode = item.getTmdbEpisode();
        if (!TmdbEpisodeMatcher.shouldApply(item, episode)) {
            episode = null;
        }
        // 四个一行不用海报：纯集号格。
        if (!quadMode && EpisodeCardPolicy.shouldShowCard(useTmdbCard, episode != null, !TextUtils.isEmpty(fallbackStillUrl))) bindCard(item, episode);
        else bindText(item, episode);
    }

    private void bindText(Episode item, TmdbEpisode episode) {
        binding.card.setVisibility(View.GONE);
        binding.text.setVisibility(View.VISIBLE);
        setCardMarquee(false);
        binding.text.setActivated(item.isSelected());
        PlaybackPanelTheme.applyChip(binding.text, panelTokens);
        boundItem = item;
        applyNativeLayout(EpisodeAdapter.getNativeFileSize(item));
        // 文本模式也显示每集标题：TMDB 已匹配时用刮削标题（含集号），
        // 不再只剩源集名；简介在文本格放不下，长按详情与大卡模式可见。
        binding.text.setTextSize(quadMode ? 12f : 15f);
        binding.text.setText(quadMode
                ? EpisodeCardImagePolicy.episodeBadge(item, episode, getBindingAdapterPosition())
                : episode == null
                ? EpisodeAdapter.getNativeDisplayTitle(item)
                : EpisodeAdapter.getCardTitle(item, episode));
        // 首帧宽度为 0、或列数刚变过时估算可能失准，等布局落定后按真实宽度再纠正一次。
        // 复用后 boundItem 已经指向新 item，这里必须重新取值，不能捕获旧的 fileSize。
        binding.text.post(() -> {
            if (boundItem == null) return;
            applyNativeLayout(EpisodeAdapter.getNativeFileSize(boundItem));
            // applyNativeLayout 会重置 ellipsize，之后必须补回聚焦/选中态的跑马灯
            setNativeActive(binding.text.hasFocus() || binding.text.isActivated());
        });
        setNativeActive(binding.text.hasFocus() || item.isSelected());
        binding.text.setOnFocusChangeListener((view, hasFocus) -> setNativeActive(hasFocus || binding.text.isActivated()));
        binding.text.setOnClickListener(v -> listener.onItemClick(item));
        EpisodeAdapter.bindNativeTitlePopup(binding.getRoot(), item);
        EpisodeAdapter.bindNativeTitlePopup(binding.text, item);
    }

    private void bindCard(Episode item, TmdbEpisode episode) {
        binding.text.setVisibility(View.GONE);
        binding.nativeFileSize.setVisibility(View.GONE);
        binding.card.setVisibility(View.VISIBLE);
        binding.text.setActivated(false);
        // 置空，避免 bindText 挂起的 post 在卡片上重新显示原生徽标
        boundItem = null;
        // 卡片分支不走 configureNativeText，这里把原生按钮的多行/堆叠状态收干净，
        // 否则 holder 复用回原生按钮时会读到上一次的脏状态。
        nativeMultiLine = false;
        binding.text.setMinHeight(0);
        binding.text.setPadding(horizontalPadding, 0, horizontalPadding, 0);
        clearNativeActive();
        binding.card.setSelected(item.isSelected());
        bindCardActions(item, binding.getRoot(), binding.card, binding.imageFrame, binding.still, binding.textPanel, binding.cardTitle, binding.overview);

        String cardTitle = EpisodeAdapter.getCardTitle(item, episode);
        binding.cardTitle.setText(cardTitle);
        binding.cardTitle.setTextSize(quadMode ? 11f : 12f);
        binding.cardTitle.setEllipsize(quadMode ? TextUtils.TruncateAt.END : TextUtils.TruncateAt.MARQUEE);
        binding.cardTitle.setHorizontallyScrolling(!quadMode);
        int panelPad = ResUtil.dp2px(quadMode ? 6 : 10);
        binding.textPanel.setPadding(panelPad, ResUtil.dp2px(quadMode ? 8 : 18), panelPad, panelPad);
        // 四个一行小卡高度收紧；大卡恢复 XML 的 190dp（holder 会跨模式复用）。
        ViewGroup.LayoutParams cardParams = binding.card.getLayoutParams();
        int cardHeight = ResUtil.dp2px(quadMode ? 112 : 190);
        if (cardParams.height != cardHeight) {
            cardParams.height = cardHeight;
            binding.card.setLayoutParams(cardParams);
        }
        binding.cardTitle.setSelected(item.isSelected());

        String stillUrl = episode == null ? "" : episode.getStillUrl();
        boolean sharedFallback = TextUtils.isEmpty(stillUrl) && !TextUtils.isEmpty(fallbackStillUrl);
        String imageUrl = sharedFallback ? fallbackStillUrl : stillUrl;
        String errorImageUrl = TextUtils.isEmpty(stillUrl) ? "" : fallbackStillUrl;
        boolean hasStill = !TextUtils.isEmpty(imageUrl);
        binding.imageFrame.setVisibility(hasStill ? View.VISIBLE : View.GONE);
        binding.textPanel.setGravity(hasStill ? Gravity.NO_GRAVITY : Gravity.CENTER_VERTICAL);
        applyCardPlaceholder(hasStill);
        // 集号牌无图也显示（占位面上同样要能认集）；meta/fileSize 下移避让。
        int position = getBindingAdapterPosition();
        String badge = EpisodeCardImagePolicy.episodeBadge(item, episode, position);
        binding.episodeBadge.setText(badge);
        binding.episodeBadge.setVisibility(!badge.isEmpty() ? View.VISIBLE : View.GONE);
        shiftBadge(binding.meta, 40);
        if (!hasStill) {
            Glide.with(binding.still.getContext()).clear(binding.still);
            binding.still.setImageDrawable(null);
        } else {
            // 专属 still 原图；共享海报/backdrop 按集号种子裁切取景。
            ImgUtil.loadEpisodeStill(cardTitle, imageUrl, errorImageUrl, binding.still,
                    EpisodeCardImagePolicy.cropSeed(item, episode, position, sharedFallback));
        }

        String overview = EpisodeCardImagePolicy.episodeOverview(item, episode, cardTitle);
        binding.overview.setVisibility(quadMode || TextUtils.isEmpty(overview) ? View.GONE : View.VISIBLE);
        binding.overview.setText(overview);

        if (!quadMode && episode != null && episode.getVoteAverage() > 0) {
            binding.rating.setVisibility(View.VISIBLE);
            binding.rating.setText(String.format(Locale.US, "%.1f", episode.getVoteAverage()));
        } else {
            binding.rating.setVisibility(View.GONE);
        }

        String meta = quadMode || episode == null || !hasStill ? "" : getMeta(episode);
        boolean showMeta = !TextUtils.isEmpty(meta);
        binding.meta.setVisibility(showMeta ? View.VISIBLE : View.GONE);
        binding.meta.setText(meta);
        bindFileSize(quadMode ? "" : EpisodeAdapter.getCardFileSize(item, cardTitle), showMeta);
        setCardMarquee(true);
    }

    /**
     * 大卡占位面成对取色，治「白板」：无图/加载中时卡面与标题字必须同档——
     * 浅色 surfaceContainerHigh + 深字，深色 0xFF141A20 + 白字。
     * 此前卡面走全局 attr（浅色近白）、标题恒白，无图时白字压白板；
     * 加载中同样。明暗由 panelTokens（详情 token）判，null 时回落
     * 播放面板 token（全局）。有图时标题仍白字压黑渐变 overlay；
     * 无图隐藏黑渐变，不在占位面上留一块黑。
     */
    private void applyCardPlaceholder(boolean hasStill) {
        ThemeTokens tokens = panelTokens != null ? panelTokens
                : PlaybackPanelTheme.tokens(binding.getRoot().getContext());
        boolean light = isLightTokens(tokens);
        int placeholder = light
                ? withAlphaFloor(tokens.colorSurfaceContainerHigh(), 0xB3)
                : 0xFF141A20;
        binding.card.setCardBackgroundColor(placeholder);
        binding.still.setBackgroundColor(placeholder);
        binding.episodeOverlay.setVisibility(hasStill ? View.VISIBLE : View.GONE);
        if (hasStill) {
            binding.cardTitle.setTextColor(0xFFFFFFFF);
            binding.overview.setTextColor(0xE6FFFFFF);
        } else if (light) {
            binding.cardTitle.setTextColor(tokens.colorOnSurface());
            binding.overview.setTextColor(withAlpha(tokens.colorOnSurface(), 0xB3));
        } else {
            binding.cardTitle.setTextColor(0xFFFFFFFF);
            binding.overview.setTextColor(0xE6FFFFFF);
        }
    }

    private static boolean isLightTokens(ThemeTokens tokens) {
        int surface = tokens.colorSurface();
        int luminance = (int) (0.299 * ((surface >> 16) & 0xFF)
                + 0.587 * ((surface >> 8) & 0xFF)
                + 0.114 * (surface & 0xFF));
        return luminance >= 128;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private static int withAlphaFloor(int color, int floor) {
        return withAlpha(color, Math.max(floor, color >>> 24));
    }

    private void shiftBadge(View badge, int topMarginDp) {
        ViewGroup.LayoutParams params = badge.getLayoutParams();
        if (params instanceof ViewGroup.MarginLayoutParams marginParams
                && marginParams.topMargin != ResUtil.dp2px(topMarginDp)) {
            marginParams.topMargin = ResUtil.dp2px(topMarginDp);
            badge.setLayoutParams(marginParams);
        }
    }

    private String getMeta(TmdbEpisode episode) {
        List<String> values = new ArrayList<>();
        if (!TextUtils.isEmpty(episode.getDate())) values.add(episode.getDate());
        if (episode.getRuntime() > 0) values.add(episode.getRuntime() + "m");
        return TextUtils.join(" / ", values);
    }

    private void applyNativeLayout(String fileSize) {
        boolean stacked = !TextUtils.isEmpty(fileSize) && !hasRoomForSideFileSize();
        configureNativeText(stacked);
        bindNativeFileSize(fileSize, stacked);
    }

    private void bindNativeFileSize(String fileSize, boolean stacked) {
        boolean visible = !TextUtils.isEmpty(fileSize);
        binding.nativeFileSize.setText(fileSize);
        binding.nativeFileSize.setVisibility(visible ? View.VISIBLE : View.GONE);
        binding.nativeFileSize.setSelected(binding.text.isActivated() || binding.text.hasFocus());
        applyNativeFileSize(visible, stacked);
    }

    /**
     * 徽标横向占位需要 96dp，窄按钮（多列网格）放不下会把标题挤成 0 宽，
     * 这时改为徽标置顶、标题上方避让，保证集数和文件大小都能看到。
     */
    private void applyNativeFileSize(boolean visible, boolean stacked) {
        ViewGroup.LayoutParams params = binding.nativeFileSize.getLayoutParams();
        if (params instanceof FrameLayout.LayoutParams frameParams) {
            int gravity = Gravity.START | (stacked ? Gravity.TOP : Gravity.CENTER_VERTICAL);
            int topMargin = stacked ? ResUtil.dp2px(6) : 0;
            if (frameParams.gravity != gravity || frameParams.topMargin != topMargin) {
                frameParams.gravity = gravity;
                frameParams.topMargin = topMargin;
                binding.nativeFileSize.setLayoutParams(frameParams);
            }
        }
        if (stacked) binding.text.setPadding(horizontalPadding, ResUtil.dp2px(28), horizontalPadding, 0);
        else binding.text.setPadding(visible ? ResUtil.dp2px(96) : horizontalPadding, 0, horizontalPadding, 0);
        binding.text.setMinHeight(stacked ? ResUtil.dp2px(76) : nativeGridExpanded ? ResUtil.dp2px(64) : 0);
    }

    /**
     * 首帧 bind 时 item 还没被 addView，getWidth() 是 0（复用时还可能是上一种列数的旧宽度），
     * 所以以 onCreateViewHolder 传进来的 RecyclerView + 当前列数估算为准，
     * 只有估不出来时才退回自身实测宽度。否则第一屏标题会被徽标挤没。
     */
    private boolean hasRoomForSideFileSize() {
        int width = estimateItemWidth();
        if (width <= 0) width = binding.getRoot().getWidth();
        // 宽度未知时按“放不下”处理：多一帧的按钮高度可以接受，标题空白不行。
        // 真实宽度出来后 binding.text.post 的复检会把宽按钮恢复成横向排布。
        return width > 0 && width >= sideFileSizeMinWidth;
    }

    private int estimateItemWidth() {
        if (!(recycler instanceof RecyclerView view)) return 0;
        int available = view.getWidth() - view.getPaddingLeft() - view.getPaddingRight();
        if (available <= 0) return 0;
        RecyclerView.LayoutManager manager = view.getLayoutManager();
        int span = manager instanceof GridLayoutManager gridManager ? gridManager.getSpanCount() : 1;
        if (span <= 1) return available;
        // SpaceItemDecoration 每行横向吃掉 spacing*(span-1)，不减会高估单项宽度
        return Math.max(0, available - itemSpacing * (span - 1)) / span;
    }

    private void bindFileSize(String fileSize, boolean belowMeta) {
        binding.fileSize.setText(fileSize);
        binding.fileSize.setVisibility(TextUtils.isEmpty(fileSize) ? View.GONE : View.VISIBLE);
        ViewGroup.LayoutParams params = binding.fileSize.getLayoutParams();
        if (params instanceof ViewGroup.MarginLayoutParams marginParams) {
            // 集号徽标占左上第一档，meta 第二档，fileSize 随之下移。
            marginParams.topMargin = ResUtil.dp2px(belowMeta ? 68 : 40);
            binding.fileSize.setLayoutParams(marginParams);
        }
    }

    private void updateLayout() {
        ViewGroup.LayoutParams rootParams = binding.getRoot().getLayoutParams();
        if (rootParams instanceof ViewGroup.MarginLayoutParams marginParams) {
            int margin = useTmdbCard ? cardMargin : 0;
            if (marginParams.leftMargin != margin || marginParams.topMargin != margin
                    || marginParams.rightMargin != margin || marginParams.bottomMargin != margin) {
                marginParams.setMargins(margin, margin, margin, margin);
                binding.getRoot().setLayoutParams(marginParams);
            }
        }

        boolean single = getBindingAdapter() != null && getBindingAdapter().getItemCount() == 1;
        ViewGroup.LayoutParams params = binding.text.getLayoutParams();
        int width = single ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT;
        if (params.width != width) {
            params.width = width;
            binding.text.setLayoutParams(params);
        }
        binding.text.setMaxWidth(single ? maxSingleWidth : Integer.MAX_VALUE);
        // 内边距随后由 bindNativeFileSize 按徽标占位方式决定，这里不设，避免两处打架
    }

    private void configureNativeText(boolean stacked) {
        boolean multiLine = nativeGridExpanded || stacked;
        this.nativeMultiLine = multiLine;
        ViewGroup.LayoutParams params = binding.text.getLayoutParams();
        int height = multiLine ? ViewGroup.LayoutParams.WRAP_CONTENT : ResUtil.dp2px(40);
        if (params.height != height) {
            params.height = height;
            binding.text.setLayoutParams(params);
        }
        binding.text.setHorizontallyScrolling(!multiLine);
        if (multiLine) {
            binding.text.setSingleLine(false);
            binding.text.setMaxLines(2);
            binding.text.setEllipsize(TextUtils.TruncateAt.END);
        } else {
            binding.text.setSingleLine(true);
            binding.text.setMaxLines(1);
            // 自行收尾，不依赖调用方随后一定会执行 setNativeActive
            binding.text.setEllipsize(TextUtils.TruncateAt.START);
        }
    }

    private void clearNativeActive() {
        binding.text.setSelected(false);
        binding.nativeFileSize.setSelected(false);
    }
    private void setNativeActive(boolean focused) {
        // 两行模式靠 END 省略号收尾，跑马灯/START 截断会把它顶掉
        if (!nativeMultiLine) {
            binding.text.setEllipsize(focused ? TextUtils.TruncateAt.MARQUEE : TextUtils.TruncateAt.START);
        }
        binding.text.setSelected(focused);
        binding.nativeFileSize.setSelected(focused);
    }

    private void setCardMarquee(boolean active) {
        binding.cardTitle.setSelected(active);
        binding.meta.setSelected(active);
        binding.fileSize.setSelected(active);
    }

    private void bindDetailLongClick(Episode item, View... views) {
        View.OnLongClickListener longClickListener = view -> {
            FragmentActivity activity = getActivity(view);
            if (activity == null) return false;
            EpisodeDetailDialog.show(activity, item);
            return true;
        };
        for (View view : views) {
            if (view == null) continue;
            view.setOnTouchListener(null);
            view.setOnLongClickListener(longClickListener);
        }
    }

    private void bindCardActions(Episode item, View... views) {
        View.OnClickListener clickListener = view -> listener.onItemClick(item);
        for (View view : views) {
            if (view == null) continue;
            view.setOnClickListener(clickListener);
        }
        bindDetailLongClick(item, views);
    }

    private FragmentActivity getActivity(View view) {
        Context context = view.getContext();
        while (context instanceof ContextWrapper) {
            if (context instanceof FragmentActivity) return (FragmentActivity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }
}
