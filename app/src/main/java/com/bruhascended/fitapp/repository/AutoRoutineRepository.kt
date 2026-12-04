package com.bruhascended.fitapp.repository

import android.content.Context
import androidx.lifecycle.LiveData
import com.bruhascended.db.routine.RoutineDatabaseFactory
import com.bruhascended.db.routine.entities.AutoRoutine
import com.bruhascended.db.routine.entities.AutoRoutineItem
import com.bruhascended.db.routine.entities.AutoRoutineWithItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AutoRoutineRepository(context: Context) {
    private val db = RoutineDatabaseFactory(context).build()
    private val dao = db.autoRoutineDao()

    fun getAllRoutinesLive(): LiveData<List<AutoRoutineWithItems>> = dao.getAllRoutinesLive()

    suspend fun getAllRoutinesSync(): List<AutoRoutineWithItems> = withContext(Dispatchers.IO) {
        dao.getAllRoutinesSync()
    }

    suspend fun getRoutineByIdSync(id: Long): AutoRoutineWithItems? = withContext(Dispatchers.IO) {
        dao.getRoutineByIdSync(id)
    }

    suspend fun insertRoutine(routine: AutoRoutine, items: List<AutoRoutineItem>): Long = withContext(Dispatchers.IO) {
        dao.insertRoutineWithItems(routine, items)
    }

    suspend fun updateRoutine(routine: AutoRoutine, items: List<AutoRoutineItem>) = withContext(Dispatchers.IO) {
        dao.updateRoutineWithItems(routine, items)
    }

    suspend fun updateRoutineMetadata(routine: AutoRoutine) = withContext(Dispatchers.IO) {
        dao.updateRoutine(routine)
    }

    suspend fun deleteRoutine(routine: AutoRoutine) = withContext(Dispatchers.IO) {
        dao.deleteRoutine(routine)
    }
}
