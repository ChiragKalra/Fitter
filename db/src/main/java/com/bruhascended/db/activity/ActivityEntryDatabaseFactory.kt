package com.bruhascended.db.activity

import android.content.Context
import androidx.room.Room

class ActivityEntryDatabaseFactory (
    private val mContext: Context
) {
    private var mainThread = false

    fun allowMainThreadOperations (bool: Boolean): ActivityEntryDatabaseFactory {
        mainThread = bool
        return this
    }

    companion object {
        @Volatile
        private var INSTANCE: ActivityEntryDatabase? = null

        fun getInstance(context: Context, allowMainThread: Boolean): ActivityEntryDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext, ActivityEntryDatabase::class.java, "ActivityEntries"
                ).apply {
                    enableMultiInstanceInvalidation()
                    addMigrations(
                        ActivityEntryDatabase.MIGRATION_1_2,
                        ActivityEntryDatabase.MIGRATION_2_3,
                        ActivityEntryDatabase.MIGRATION_3_4,
                    )
                    if (allowMainThread) allowMainThreadQueries()
                }.build().also { INSTANCE = it }
            }
        }
    }

    fun build(): ActivityEntryDatabase = getInstance(mContext, mainThread)
}
