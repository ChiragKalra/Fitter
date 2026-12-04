package com.bruhascended.db.weight

import android.content.Context
import androidx.room.Room

class WeightEntryDatabaseFactory (
    private val mContext: Context
) {
    private var mainThread = false

    fun allowMainThreadOperations (bool: Boolean): WeightEntryDatabaseFactory {
        mainThread = bool
        return this
    }

    companion object {
        @Volatile
        private var INSTANCE: WeightEntryDatabase? = null

        fun getInstance(context: Context, allowMainThread: Boolean): WeightEntryDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext, WeightEntryDatabase::class.java, "WeightEntries"
                ).apply {
                    addMigrations(
                        WeightEntryDatabase.MIGRATION_1_2,
                        WeightEntryDatabase.MIGRATION_2_3,
                        WeightEntryDatabase.MIGRATION_3_4,
                    )
                    if (allowMainThread) allowMainThreadQueries()
                }.build().also { INSTANCE = it }
            }
        }
    }

    fun build(): WeightEntryDatabase = getInstance(mContext, mainThread)
}