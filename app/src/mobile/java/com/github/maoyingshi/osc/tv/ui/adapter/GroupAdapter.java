package com.github.maoyingshi.osc.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.bean.Group;
import com.github.maoyingshi.osc.tv.databinding.AdapterGroupBinding;
import com.github.maoyingshi.osc.tv.setting.LiveSetting;
import com.github.maoyingshi.osc.tv.theme.LiveTvTheme;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;

import java.util.ArrayList;
import java.util.List;

public class GroupAdapter extends RecyclerView.Adapter<GroupAdapter.ViewHolder> {

    private static final Object PAYLOAD_SELECTED = new Object();

    private final OnClickListener listener;
    private final List<Group> mItems;
    private boolean menuOverlay;

    public GroupAdapter(OnClickListener listener) {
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

        void setWidth(Group item);

        void onItemClick(Group item);
    }

    public void clear() {
        mItems.clear();
        notifyDataSetChanged();
    }

    public void addAll(List<Group> items) {
        mItems.clear();
        mItems.addAll(items);
        notifyDataSetChanged();
    }

    public void add(Group item) {
        mItems.add(item);
        notifyItemInserted(getItemCount() - 1);
    }

    public Group get(int position) {
        return mItems.get(position);
    }

    public int getPosition() {
        for (int i = 0; i < mItems.size(); i++) if (mItems.get(i).isSelected()) return i;
        return 0;
    }

    public int indexOf(Group group) {
        return mItems.indexOf(group);
    }

    public void setSelected(Group group) {
        setSelected(indexOf(group));
    }

    public void setSelected(int position) {
        if (position < 0 || position >= mItems.size()) return;
        for (int i = 0; i < mItems.size(); i++) {
            Group item = mItems.get(i);
            boolean selected = i == position;
            if (item.isSelected() == selected) continue;
            item.setSelected(selected);
            notifyItemChanged(i, PAYLOAD_SELECTED);
        }
        listener.setWidth(mItems.get(position));
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterGroupBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Group item = mItems.get(position);
        holder.binding.name.setText(item.getDisplayName());
        setListStyle(holder);
        holder.binding.getRoot().setSelected(item.isSelected());
        holder.binding.getRoot().setOnClickListener(view -> listener.onItemClick(item));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (payloads.isEmpty()) {
            super.onBindViewHolder(holder, position, payloads);
        } else {
            holder.binding.getRoot().setSelected(mItems.get(position).isSelected());
        }
    }

    private void setListStyle(ViewHolder holder) {
        boolean classic = LiveSetting.isListStyleClassic();
        if (menuOverlay) {
            holder.binding.name.setBackgroundResource(classic ? R.drawable.shape_live_classic : R.drawable.shape_live);
            holder.binding.name.setTextColor(ContextCompat.getColorStateList(holder.binding.name.getContext(), classic ? R.color.selector_live_text_classic : R.color.selector_live_text));
            return;
        }
        ThemeTokens tokens = ThemeController.current();
        holder.binding.name.setBackground(LiveTvTheme.rowBackground(holder.binding.name.getContext(), tokens, classic));
        holder.binding.name.setTextColor(LiveTvTheme.rowTextColors(tokens));
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterGroupBinding binding;

        ViewHolder(@NonNull AdapterGroupBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
