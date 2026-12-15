package com.github.maoyingshi.osc.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.github.maoyingshi.osc.tv.bean.Track;
import com.github.maoyingshi.osc.tv.databinding.AdapterTrackBinding;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class TrackAdapter extends RecyclerView.Adapter<TrackAdapter.ViewHolder> {

    private final OnClickListener listener;
    private final List<Track> mItems;
    private ThemeTokens panelTokens;

    public TrackAdapter(OnClickListener listener) {
        this.listener = listener;
        this.mItems = new ArrayList<>();
    }

    public interface OnClickListener {

        void onItemClick(Track item);
    }

    /** 播放器轨道面板的主题 token；null（其他入口）保持 XML 原样。 */
    public void setPanelTokens(ThemeTokens panelTokens) {
        this.panelTokens = panelTokens;
        // dialog 在 initEvent（数据已入 adapter）才挂 token，已绑定的行要重绑换色。
        if (!mItems.isEmpty()) notifyDataSetChanged();
    }

    public TrackAdapter addAll(List<Track> items) {
        mItems.addAll(items);
        notifyDataSetChanged();
        return this;
    }

    public void prependSelected(Track item) {
        if (item == null) return;
        for (Track existing : mItems) existing.setSelected(false);
        for (int i = 0; i < mItems.size(); i++) {
            if (!sameTrack(mItems.get(i), item)) continue;
            mItems.remove(i);
            break;
        }
        item.setSelected(true);
        mItems.add(0, item);
        notifyDataSetChanged();
    }

    private boolean sameTrack(Track first, Track second) {
        return first != null && second != null && Objects.equals(first.getName(), second.getName()) && Objects.equals(first.getFormat(), second.getFormat());
    }

    public void replaceAll(List<Track> items) {
        mItems.clear();
        mItems.addAll(items);
        notifyDataSetChanged();
    }

    public int getSelected() {
        for (int i = 0; i < mItems.size(); i++) if (mItems.get(i).isSelected()) return i;
        return 0;
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterTrackBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Track item = mItems.get(position);
        holder.binding.text.setText(item.getName());
        holder.binding.text.setActivated(item.isSelected());
        PlaybackPanelTheme.applyChip(holder.binding.text, panelTokens);
    }

    public class ViewHolder extends RecyclerView.ViewHolder implements View.OnClickListener {

        private final AdapterTrackBinding binding;

        public ViewHolder(@NonNull AdapterTrackBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            itemView.setOnClickListener(this);
        }

        @Override
        public void onClick(View view) {
            listener.onItemClick(mItems.get(getLayoutPosition()).toggle());
        }
    }
}
