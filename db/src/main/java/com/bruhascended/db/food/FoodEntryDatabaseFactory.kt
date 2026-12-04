package com.bruhascended.db.food

import android.content.Context
import androidx.room.Room

class FoodEntryDatabaseFactory (
    private val mContext: Context
) {
    private var mainThread = false

    fun allowMainThreadOperations (bool: Boolean): FoodEntryDatabaseFactory {
        mainThread = bool
        return this
    }

    companion object {
        @Volatile
        private var INSTANCE: FoodEntryDatabase? = null

        fun getInstance(context: Context, allowMainThread: Boolean): FoodEntryDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext, FoodEntryDatabase::class.java, "FoodEntries"
                ).apply {
                    addMigrations(
                        FoodEntryDatabase.MIGRATION_1_2,
                        FoodEntryDatabase.MIGRATION_2_3,
                        FoodEntryDatabase.MIGRATION_3_4,
                        FoodEntryDatabase.MIGRATION_4_5,
                        FoodEntryDatabase.MIGRATION_5_6,
                        FoodEntryDatabase.MIGRATION_6_7,
                    )
                    if (allowMainThread) allowMainThreadQueries()
                }.build().also { INSTANCE = it }
            }
        }
    }

    fun build(): FoodEntryDatabase = getInstance(mContext, mainThread)
}
