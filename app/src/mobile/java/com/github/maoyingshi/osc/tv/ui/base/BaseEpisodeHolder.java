package com.github.maoyingshi.osc.tv.ui.base;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.github.maoyingshi.osc.tv.bean.Episode;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;

public abstract class BaseEpisodeHolder extends RecyclerView.ViewHolder {

    public BaseEpisodeHolder(@NonNull View itemView) {
        super(itemView);
    }

    public void setUseTmdbCard(boolean useTmdbCard) {
    }

    public void setFallbackStillUrl(String fallbackStillUrl) {
    }

    public void setNativeGridExpanded(boolean nativeGridExpanded) {
    }

    /** 四个一行小卡模式。 */
    public void setQuadMode(boolean quadMode) {
    }

    /** 播放器选集面板的主题 token；null（详情页）保持 XML 原样。 */
    public void setPanelTokens(ThemeTokens panelTokens) {
    }

    public abstract void initView(Episode item);
}
