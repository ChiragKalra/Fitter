package com.bruhascended.db.coach.daos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.bruhascended.db.coach.entities.CoachSession
import kotlinx.coroutines.flow.Flow

@Dao
interface CoachSessionDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAll(sessions: List<CoachSession>)

    @Query("DELETE FROM coach_session")
    fun deleteAll()

    @Query("DELETE FROM coach_session WHERE startMillis >= :startMillis")
    fun deleteStartingFrom(startMillis: Long)

    /**
     * Replaces every session that starts at or after [startMillis] with [sessions], atomically, so
     * a session deleted from Health Connect disappears here too and a reader never sees a
     * half-written window.
     */
    @Transaction
    fun replaceFrom(startMillis: Long, sessions: List<CoachSession>) {
        deleteStartingFrom(startMillis)
        insertAll(sessions)
    }

    @Query("SELECT * FROM coach_session ORDER BY startMillis DESC")
    fun loadAllFlow(): Flow<List<CoachSession>>

    @Query("SELECT * FROM coach_session ORDER BY startMillis DESC")
    fun loadAllSync(): List<CoachSession>

    @Query(
        """
        SELECT * FROM coach_session
        WHERE startMillis >= :startMillis AND startMillis < :endMillis
        ORDER BY startMillis ASC
        """
    )
    fun getRangeSync(startMillis: Long, endMillis: Long): List<CoachSession>

    @Query("SELECT MIN(startMillis) FROM coach_session")
    fun earliestStartSync(): Long?
}
