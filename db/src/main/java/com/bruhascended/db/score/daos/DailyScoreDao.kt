package com.bruhascended.db.score.daos

import androidx.lifecycle.LiveData
import androidx.paging.PagingSource
import androidx.room.*
import com.bruhascended.db.score.entities.DailyScore
import kotlinx.coroutines.flow.Flow

@Dao
interface DailyScoreDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(entry: DailyScore): Long

    @Delete
    fun delete(entry: DailyScore)

    @Query("DELETE FROM daily_score")
    fun deleteAll()

    @Query("SELECT * FROM daily_score WHERE id = :id LIMIT 1")
    fun findById(id: Long): DailyScore?

    /** Find the entry whose [DailyScore.dateMillis] matches the given day-start epoch ms. */
    @Query("SELECT * FROM daily_score WHERE dateMillis = :dayStartMillis LIMIT 1")
    fun findByDate(dayStartMillis: Long): DailyScore?

    @Query("SELECT * FROM daily_score ORDER BY dateMillis DESC")
    fun loadAllPaged(): PagingSource<Int, DailyScore>

    @Query("SELECT * FROM daily_score ORDER BY dateMillis DESC")
    fun loadAllLive(): LiveData<List<DailyScore>>

    @Query("SELECT * FROM daily_score ORDER BY dateMillis DESC")
    fun loadAllFlow(): Flow<List<DailyScore>>

    /** Every day's score, newest first. Blocking: call off the main thread. */
    @Query("SELECT * FROM daily_score ORDER BY dateMillis DESC")
    fun loadAllSync(): List<DailyScore>

    @Query("SELECT * FROM daily_score ORDER BY dateMillis DESC LIMIT 1")
    fun latestLive(): LiveData<DailyScore?>

    @Query("SELECT * FROM daily_score ORDER BY dateMillis DESC LIMIT 1")
    fun latestSync(): DailyScore?

    @Query("""
        SELECT * FROM daily_score
        WHERE dateMillis >= :startMillis AND dateMillis <= :endMillis
        ORDER BY dateMillis ASC
    """)
    fun getTimeRangeLive(startMillis: Long, endMillis: Long): LiveData<List<DailyScore>>

    @Query("""
        SELECT * FROM daily_score
        WHERE dateMillis >= :startMillis AND dateMillis <= :endMillis
        ORDER BY dateMillis ASC
    """)
    fun getTimeRangeFlow(startMillis: Long, endMillis: Long): Flow<List<DailyScore>>

    @Query("""
        SELECT * FROM daily_score
        WHERE dateMillis >= :startMillis AND dateMillis <= :endMillis
        ORDER BY dateMillis ASC
    """)
    fun getTimeRangeSync(startMillis: Long, endMillis: Long): List<DailyScore>

    @Query("SELECT COUNT(id) FROM daily_score")
    fun getLiveCount(): LiveData<Int>
}
