package com.github.maoyingshi.osc.tv.ui.adapter;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.github.maoyingshi.osc.tv.bean.Vod;
import com.github.maoyingshi.osc.tv.databinding.AdapterQuickBinding;
import com.github.maoyingshi.osc.tv.setting.SiteHealthStore;
import com.github.maoyingshi.osc.tv.utils.ImgUtil;
import com.github.maoyingshi.osc.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.List;

public class QuickAdapter extends RecyclerView.Adapter<QuickAdapter.ViewHolder> {

    private final OnClickListener listener;
    private final List<Vod> mItems;
    private int itemNameColor;
    private int itemMetaColor;
    private int itemCardFill;
    private int itemCardStroke;
    private int itemRipple;
    private boolean itemThemeSet;

    public QuickAdapter(OnClickListener listener) {
        this.listener = listener;
        this.mItems = new ArrayList<>();
    }

    /** 浅色弹层里的卡片主题：XML 默认是半透明白底 + 白字（配深紫底），浅底下不可读，
     * 改成主题色；深色不调，用 XML 默认。 */
    public void setItemTheme(int nameColor, int metaColor, int cardFill, int cardStroke, int rippleColor) {
        itemNameColor = nameColor;
        itemMetaColor = metaColor;
        itemCardFill = cardFill;
        itemCardStroke = cardStroke;
        itemRipple = rippleColor;
        itemThemeSet = true;
        notifyDataSetChanged();
    }

    public interface OnClickListener {

        void onItemClick(Vod item);
    }

    public void clear() {
        mItems.clear();
        notifyDataSetChanged();
    }

    public void addAll(List<Vod> items) {
        int start = mItems.size();
        mItems.addAll(items);
        notifyItemRangeInserted(start, items.size());
    }

    public Vod get(int position) {
        return mItems.get(position);
    }

    public List<Vod> getItems() {
        return new ArrayList<>(mItems);
    }

    public int getBestPosition() {
        int position = 0;
        for (int i = 1; i < mItems.size(); i++) {
            if (SiteHealthStore.compareVods(mItems.get(i), mItems.get(position)) < 0) position = i;
        }
        return position;
    }

    public void remove(int position) {
        mItems.remove(position);
        notifyItemRemoved(position);
    }

    public boolean isEmpty() {
        return getItemCount() == 0;
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterQuickBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Vod item = mItems.get(position);
        holder.binding.name.setText(item.getName());
        holder.binding.site.setText(item.getSiteName());
        holder.binding.remark.setText(item.getRemarks());
        holder.binding.site.setVisibility(item.getSiteVisible());
        holder.binding.remark.setVisibility(item.getRemarkVisible());
        holder.binding.getRoot().setOnClickListener(v -> listener.onItemClick(item));
        ImgUtil.load(item.getName(), item.getPic(), holder.binding.image);
        if (itemThemeSet) applyItemTheme(holder);
    }

    private void applyItemTheme(ViewHolder holder) {
        holder.binding.name.setTextColor(itemNameColor);
        holder.binding.site.setTextColor(itemMetaColor);
        holder.binding.remark.setTextColor(itemMetaColor);
        GradientDrawable content = new GradientDrawable();
        content.setColor(itemCardFill);
        content.setCornerRadius(ResUtil.dp2px(8));
        content.setStroke(ResUtil.dp2px(1), itemCardStroke);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(ResUtil.dp2px(8));
        holder.binding.getRoot().setBackground(new RippleDrawable(
                ColorStateList.valueOf(itemRipple), content, mask));
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        Glide.with(holder.binding.image).clear(holder.binding.image);
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterQuickBinding binding;

        ViewHolder(@NonNull AdapterQuickBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
