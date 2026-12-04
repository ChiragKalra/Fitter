package com.bruhascended.db.food.daos

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.bruhascended.db.food.entities.CaptureHistoryRecord

@Dao
interface CaptureHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(record: CaptureHistoryRecord): Long

    @Query("UPDATE capture_history SET status = :status, errorMessage = :errorMessage WHERE id = :id")
    fun updateStatus(id: Long, status: String, errorMessage: String? = null)

    @Query("SELECT * FROM capture_history ORDER BY timestamp DESC")
    fun loadAllLive(): LiveData<List<CaptureHistoryRecord>>

    @Query("SELECT * FROM capture_history ORDER BY timestamp DESC LIMIT :limit")
    fun loadRecentSync(limit: Int = 50): List<CaptureHistoryRecord>

    @Query("DELETE FROM capture_history WHERE id = :id")
    fun deleteById(id: Long)

    @Query("DELETE FROM capture_history")
    fun deleteAll()
}
