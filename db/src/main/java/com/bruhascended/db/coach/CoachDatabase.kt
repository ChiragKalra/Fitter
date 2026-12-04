package com.bruhascended.db.coach

import androidx.room.Database
import androidx.room.RoomDatabase
import com.bruhascended.db.coach.daos.CoachSessionDao
import com.bruhascended.db.coach.entities.CoachSession

@Database(
    entities = [CoachSession::class],
    version = 1,
    exportSchema = false,
)
abstract class CoachDatabase : RoomDatabase() {
    abstract fun coachSessionDao(): CoachSessionDao

    fun clearAll() {
        runInTransaction { coachSessionDao().deleteAll() }
    }
}
