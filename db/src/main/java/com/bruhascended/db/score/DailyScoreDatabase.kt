package com.bruhascended.db.score

import androidx.room.Database
import androidx.room.RoomDatabase
import com.bruhascended.db.score.daos.DailyScoreDao
import com.bruhascended.db.score.entities.DailyScore

@Database(
    entities = [DailyScore::class],
    version = 1,
    exportSchema = false,
)
abstract class DailyScoreDatabase : RoomDatabase() {
    abstract fun scoreDao(): DailyScoreDao

    fun clearAll() {
        runInTransaction { scoreDao().deleteAll() }
    }
}
