package com.github.maoyingshi.osc.tv.bean;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity
public class HistoryDeletionEvent {
    @NonNull @PrimaryKey public String id = "";
    @NonNull public String sourceId = "";
    public int configType;
    @NonNull public String scope = "item";
    @NonNull public String historyKey = "";
    @NonNull public String siteKey = "";
    @NonNull public String vodId = "";
    public long deletedAt;
}
