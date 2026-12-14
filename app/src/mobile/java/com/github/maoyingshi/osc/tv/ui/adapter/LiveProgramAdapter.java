package com.github.maoyingshi.osc.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.bean.Epg;
import com.github.maoyingshi.osc.tv.bean.EpgData;
import com.github.maoyingshi.osc.tv.databinding.AdapterLiveProgramItemBinding;

import java.util.ArrayList;
import java.util.List;

public class LiveProgramAdapter extends RecyclerView.Adapter<LiveProgramAdapter.ViewHolder> {

    private final OnClickListener listener;
    private final List<EpgData> items;

    private com.github.maoyingshi.osc.tv.theme.ThemeTokens panelTokens;

    /** 直播浮层面板的主题 token；null 保持 XML 原样。 */
    public void setPanelTokens(com.github.maoyingshi.osc.tv.theme.ThemeTokens panelTokens) {
        this.panelTokens = panelTokens;
    }

    public LiveProgramAdapter(OnClickListener listener) {
        this.listener = listener;
        this.items = new ArrayList<>();
    }

    public interface OnClickListener {

        void onProgramClick(EpgData item);
    }

    public void setEpg(Epg epg) {
        items.clear();
        items.addAll(epg.getList());
        notifyDataSetChanged();
    }

    public int getSelected() {
        for (int i = 0; i < items.size(); i++) if (items.get(i).isSelected()) return i;
        return -1;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterLiveProgramItemBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        EpgData item = items.get(position);
        if (panelTokens != null) {
            com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme.applyRow(holder.binding.getRoot(), panelTokens);
            com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme.applyRowText(holder.binding.time, panelTokens, true);
            com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme.applyRowText(holder.binding.title, panelTokens, false);
            com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme.applyRowText(holder.binding.status, panelTokens, true);
        }
        holder.binding.time.setText(item.getTime());
        holder.binding.title.setText(item.getTitle());
        holder.binding.status.setVisibility(item.isSelected() ? View.VISIBLE : View.GONE);
        holder.binding.status.setText(holder.itemView.getContext().getString(R.string.live_program_current));
        holder.binding.getRoot().setSelected(item.isSelected());
        holder.binding.getRoot().setOnClickListener(view -> {
            if (!item.isFuture()) listener.onProgramClick(item);
        });
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterLiveProgramItemBinding binding;

        ViewHolder(@NonNull AdapterLiveProgramItemBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
