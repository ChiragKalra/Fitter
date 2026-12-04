package com.bruhascended.db.coach

import android.content.Context
import androidx.room.Room

class CoachDatabaseFactory(private val context: Context) {

    companion object {
        private const val NAME = "CoachWeekly"

        /**
         * The retired daily-streak Coach's database. Its rows were derived from Health Connect
         * under rules that no longer exist, so it is deleted rather than migrated.
         */
        private const val LEGACY_NAME = "CoachDays"

        @Volatile
        private var INSTANCE: CoachDatabase? = null

        fun getInstance(context: Context): CoachDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val app = context.applicationContext
                    if (app.getDatabasePath(LEGACY_NAME).exists()) app.deleteDatabase(LEGACY_NAME)
                    // A pure cache of Health Connect: any future schema change can simply rebuild it.
                    Room.databaseBuilder(app, CoachDatabase::class.java, NAME)
                        .enableMultiInstanceInvalidation()
                        .fallbackToDestructiveMigration(dropAllTables = true)
                        .build()
                }.also { INSTANCE = it }
            }
        }
    }

    fun build(): CoachDatabase = getInstance(context)
}
