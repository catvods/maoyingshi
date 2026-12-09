package com.github.maoyingshi.osc.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.bean.EpgData;
import com.github.maoyingshi.osc.tv.databinding.AdapterEpgDataBinding;
import com.github.maoyingshi.osc.tv.setting.LiveSetting;
import com.github.maoyingshi.osc.tv.theme.LiveTvTheme;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;

import java.util.ArrayList;
import java.util.List;

public class EpgDataAdapter extends RecyclerView.Adapter<EpgDataAdapter.ViewHolder> {

    private final OnClickListener listener;
    private final List<EpgData> mItems;
    private boolean menuOverlay;

    public EpgDataAdapter(OnClickListener listener) {
        this.listener = listener;
        this.mItems = new ArrayList<>();
    }

    /**
     * 菜单是否浮在视频上。浮层时行压在视频画面上，保持黑底白字的老样子；
     * 嵌入时行压在主题表面上，走 {@link LiveTvTheme}。由宿主在
     * {@code applyLiveListStyle()} 里随横竖屏切换同步。
     */
    public void setMenuOverlay(boolean overlay) {
        menuOverlay = overlay;
    }

    public interface OnClickListener {

        void onItemClick(EpgData item);
    }

    public void clear() {
        mItems.clear();
        notifyDataSetChanged();
    }

    public void addAll(List<EpgData> items) {
        mItems.clear();
        mItems.addAll(items);
        notifyDataSetChanged();
    }

    public void setSelected(EpgData item) {
        setSelected(mItems.indexOf(item));
    }

    public void setSelected(int position) {
        for (int i = 0; i < mItems.size(); i++) mItems.get(i).setSelected(i == position);
        notifyItemRangeChanged(0, getItemCount());
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterEpgDataBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        EpgData item = mItems.get(position);
        holder.binding.time.setText(item.getTime());
        holder.binding.title.setText(item.getTitle());
        setListStyle(holder);
        holder.binding.getRoot().setSelected(item.isSelected());
        holder.binding.getRoot().setOnClickListener(view -> {
            if (!item.isFuture()) listener.onItemClick(item);
        });
    }

    private void setListStyle(ViewHolder holder) {
        boolean classic = LiveSetting.isListStyleClassic();
        if (menuOverlay) {
            holder.binding.getRoot().setBackgroundResource(classic ? R.drawable.shape_live_classic : R.drawable.shape_live);
            holder.binding.title.setTextColor(ContextCompat.getColorStateList(holder.binding.title.getContext(), classic ? R.color.selector_live_text_classic : R.color.selector_live_text));
            holder.binding.time.setTextColor(ContextCompat.getColorStateList(holder.binding.time.getContext(), classic ? R.color.selector_live_text_classic : R.color.selector_live_text));
            return;
        }
        ThemeTokens tokens = ThemeController.current();
        holder.binding.getRoot().setBackground(LiveTvTheme.rowBackground(holder.binding.getRoot().getContext(), tokens, classic));
        holder.binding.title.setTextColor(LiveTvTheme.rowTextColors(tokens));
        holder.binding.time.setTextColor(LiveTvTheme.rowTextColors(tokens));
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterEpgDataBinding binding;

        ViewHolder(@NonNull AdapterEpgDataBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
