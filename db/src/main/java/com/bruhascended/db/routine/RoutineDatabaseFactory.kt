package com.bruhascended.db.routine

import android.content.Context
import androidx.room.Room

class RoutineDatabaseFactory(private val mContext: Context) {
    private var mainThread = false

    fun allowMainThreadOperations(bool: Boolean): RoutineDatabaseFactory {
        mainThread = bool
        return this
    }

    companion object {
        @Volatile
        private var INSTANCE: RoutineDatabase? = null

        fun getInstance(context: Context, allowMainThread: Boolean): RoutineDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext, RoutineDatabase::class.java, "RoutineEntries"
                ).apply {
                    if (allowMainThread) allowMainThreadQueries()
                }.build().also { INSTANCE = it }
            }
        }
    }

    fun build(): RoutineDatabase = getInstance(mContext, mainThread)
}
