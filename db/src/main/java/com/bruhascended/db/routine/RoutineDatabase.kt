package com.bruhascended.db.routine

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.bruhascended.db.food.FoodEntryConverters
import com.bruhascended.db.routine.daos.AutoRoutineDao
import com.bruhascended.db.routine.entities.AutoRoutine
import com.bruhascended.db.routine.entities.AutoRoutineItem

@Database(
    entities = [
        AutoRoutine::class,
        AutoRoutineItem::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(FoodEntryConverters::class)
abstract class RoutineDatabase : RoomDatabase() {
    abstract fun autoRoutineDao(): AutoRoutineDao
}
