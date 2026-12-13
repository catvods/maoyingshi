package com.github.maoyingshi.osc.tv.db.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import com.github.maoyingshi.osc.tv.bean.HistoryDeletionEvent;
import java.util.List;

@Dao
public interface HistoryDeletionEventDao {
    @Query("SELECT * FROM HistoryDeletionEvent ORDER BY id") List<HistoryDeletionEvent> findAll();
    @Insert(onConflict = OnConflictStrategy.IGNORE) void insert(HistoryDeletionEvent event);
}
