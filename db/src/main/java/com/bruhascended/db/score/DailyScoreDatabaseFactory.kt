package com.bruhascended.db.score

import android.content.Context
import androidx.room.Room

class DailyScoreDatabaseFactory(private val context: Context) {

    companion object {
        @Volatile
        private var INSTANCE: DailyScoreDatabase? = null

        fun getInstance(context: Context): DailyScoreDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext, DailyScoreDatabase::class.java, "DailyScores"
                ).build()
                    .also { INSTANCE = it }
            }
        }
    }

    fun build(): DailyScoreDatabase = getInstance(context)
}
