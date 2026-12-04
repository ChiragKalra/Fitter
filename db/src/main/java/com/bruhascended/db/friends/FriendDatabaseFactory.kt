package com.bruhascended.db.friends

import android.content.Context
import androidx.room.Room

class FriendDatabaseFactory (
    private val mContext: Context
) {
    private var mainThread = false

    fun allowMainThreadOperations (bool: Boolean): FriendDatabaseFactory {
        mainThread = bool
        return this
    }

    companion object {
        @Volatile
        private var INSTANCE: FriendDatabase? = null

        fun getInstance(context: Context, allowMainThread: Boolean): FriendDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext, FriendDatabase::class.java, "Friends"
                ).apply {
                    if (allowMainThread) allowMainThreadQueries()
                }.build().also { INSTANCE = it }
            }
        }
    }

    fun build(): FriendDatabase = getInstance(mContext, mainThread)
}
