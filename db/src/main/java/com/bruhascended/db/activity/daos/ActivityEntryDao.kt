package com.bruhascended.db.activity.daos

import androidx.lifecycle.LiveData
import androidx.paging.PagingSource
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import com.bruhascended.db.activity.entities.ActivityEntry

@Dao
interface ActivityEntryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert (activity_entry: ActivityEntry): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAll(entries: List<ActivityEntry>): List<Long>

    @Delete
    fun delete (activity_entry: ActivityEntry)

    @Query("SELECT * FROM activity_entry WHERE id LIKE :id")
    fun findById (id: Long): ActivityEntry?

    @Query("SELECT * FROM activity_entry WHERE startTime LIKE :timeInMillis")
    fun findByStartTime (timeInMillis: Long): ActivityEntry?

    @Query("SELECT * FROM activity_entry WHERE id LIKE :id")
    fun loadLive (id: Long): LiveData<ActivityEntry?>

    @Query("SELECT * FROM activity_entry ORDER BY startTime DESC")
    fun loadAllPaged(): PagingSource<Int, ActivityEntry>

    @Query("SELECT * FROM activity_entry ORDER BY startTime DESC")
    fun loadAllSync(): List<ActivityEntry>

    @Query("SELECT * FROM activity_entry ORDER BY startTime DESC")
    fun loadAllLive(): LiveData<List<ActivityEntry>>

    @Query("""
        SELECT *
        FROM activity_entry
        WHERE startTime >= :startTime AND startTime < :endTime
        ORDER BY startTime ASC
    """)
    fun getTimeRangeSync(startTime: Long, endTime: Long): List<ActivityEntry>

    @Query("""
        SELECT *
        FROM activity_entry
        WHERE startTime >= :startTime AND startTime < :endTime
        ORDER BY startTime ASC
    """)
    fun getTimeRangeLive(startTime: Long, endTime: Long): LiveData<List<ActivityEntry>>

    @Query("""
        SELECT *
        FROM activity_entry
        WHERE startTime >= :startTime AND startTime < :endTime
        ORDER BY startTime ASC
    """)
    fun getTimeRangeFlow(startTime: Long, endTime: Long): Flow<List<ActivityEntry>>

    @Query("DELETE FROM activity_entry")
    fun deleteAll()

    @Query("SELECT COUNT(id) FROM activity_entry")
    fun getLiveCount(): LiveData<Int>

    @Query("SELECT * FROM activity_entry WHERE hcId LIKE :hcId LIMIT 1")
    fun findByHcId(hcId: String): ActivityEntry?

    /** Start of the earliest row imported from Health Connect, or null if there is none. */
    @Query("SELECT MIN(startTime) FROM activity_entry WHERE hcId IS NOT NULL")
    fun earliestImportedStartSync(): Long?

    @Query("DELETE FROM activity_entry WHERE hcId LIKE :hcId")
    fun deleteByHcId(hcId: String)

    /** Deletes rows imported from Health Connect that start at or after [from]. Manual rows stay. */
    @Query("DELETE FROM activity_entry WHERE hcId IS NOT NULL AND startTime >= :from")
    fun deleteImportedFromSync(from: Long)

    /** Rows logged in Fitter (not imported from Health Connect) that start at or after [from]. */
    @Query("SELECT * FROM activity_entry WHERE hcId IS NULL AND startTime >= :from ORDER BY startTime ASC")
    fun loadManualFromSync(from: Long): List<ActivityEntry>

    /** Every row logged in Fitter rather than imported from Health Connect. */
    @Query("SELECT * FROM activity_entry WHERE hcId IS NULL ORDER BY startTime ASC")
    fun loadManualSync(): List<ActivityEntry>
}
