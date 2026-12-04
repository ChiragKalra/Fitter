package com.bruhascended.db.food.daos

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.bruhascended.db.food.entities.GeminiCallRecord
import kotlinx.coroutines.flow.Flow

@Dao
interface GeminiCallRecordDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(record: GeminiCallRecord): Long

    @Query("SELECT * FROM gemini_call_records ORDER BY timestamp DESC")
    fun loadAllLive(): LiveData<List<GeminiCallRecord>>

    @Query("SELECT * FROM gemini_call_records ORDER BY timestamp DESC")
    fun loadAllFlow(): Flow<List<GeminiCallRecord>>

    @Query("SELECT * FROM gemini_call_records ORDER BY timestamp DESC")
    fun loadAllSync(): List<GeminiCallRecord>

    @Query("DELETE FROM gemini_call_records")
    fun deleteAll()
}
