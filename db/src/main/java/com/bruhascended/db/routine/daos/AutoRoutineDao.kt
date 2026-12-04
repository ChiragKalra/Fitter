package com.bruhascended.db.routine.daos

import androidx.lifecycle.LiveData
import androidx.room.*
import com.bruhascended.db.routine.entities.AutoRoutine
import com.bruhascended.db.routine.entities.AutoRoutineItem
import com.bruhascended.db.routine.entities.AutoRoutineWithItems

@Dao
interface AutoRoutineDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertRoutine(routine: AutoRoutine): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertItems(items: List<AutoRoutineItem>)

    @Update
    fun updateRoutine(routine: AutoRoutine)

    @Delete
    fun deleteRoutine(routine: AutoRoutine)

    @Transaction
    @Query("SELECT * FROM auto_routines ORDER BY id DESC")
    fun getAllRoutinesLive(): LiveData<List<AutoRoutineWithItems>>

    @Transaction
    @Query("SELECT * FROM auto_routines ORDER BY id DESC")
    fun getAllRoutinesSync(): List<AutoRoutineWithItems>

    @Transaction
    @Query("SELECT * FROM auto_routines WHERE id = :id")
    fun getRoutineByIdSync(id: Long): AutoRoutineWithItems?

    @Transaction
    fun insertRoutineWithItems(routine: AutoRoutine, items: List<AutoRoutineItem>): Long {
        val routineId = insertRoutine(routine)
        val itemsWithId = items.map { it.copy(routineId = routineId) }
        insertItems(itemsWithId)
        return routineId
    }

    @Transaction
    fun updateRoutineWithItems(routine: AutoRoutine, items: List<AutoRoutineItem>) {
        updateRoutine(routine)
        deleteItemsByRoutineId(routine.id!!)
        val itemsWithId = items.map { it.copy(routineId = routine.id!!) }
        insertItems(itemsWithId)
    }

    @Query("DELETE FROM auto_routine_items WHERE routineId = :routineId")
    fun deleteItemsByRoutineId(routineId: Long)
}
