package com.bruhascended.fitapp.ui.settings.fragments

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.viewModelScope
import com.bruhascended.db.routine.entities.AutoRoutine
import com.bruhascended.db.routine.entities.AutoRoutineItem
import com.bruhascended.db.routine.entities.AutoRoutineWithItems
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.fitapp.repository.AutoRoutineRepository
import com.bruhascended.fitapp.repository.FoodEntryRepository
import com.bruhascended.fitapp.reminders.AutoRoutineScheduler
import kotlinx.coroutines.launch

class RoutinesViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = AutoRoutineRepository(application)
    private val foodRepo = FoodEntryRepository(application)

    val routines: LiveData<List<AutoRoutineWithItems>> = repo.getAllRoutinesLive()
    val foodHistory: LiveData<List<FoodEntry>> = foodRepo.loadLiveFoodEntries()

    fun insertRoutine(routine: AutoRoutine, items: List<AutoRoutineItem>) {
        viewModelScope.launch {
            val id = repo.insertRoutine(routine, items)
            val inserted = routine.copy(id = id)
            if (inserted.isEnabled) {
                AutoRoutineScheduler.scheduleNext(getApplication(), inserted)
            }
        }
    }

    fun updateRoutine(routine: AutoRoutine, items: List<AutoRoutineItem>) {
        viewModelScope.launch {
            repo.updateRoutine(routine, items)
            if (routine.isEnabled) {
                AutoRoutineScheduler.scheduleNext(getApplication(), routine)
            } else {
                AutoRoutineScheduler.cancel(getApplication(), routine.id!!)
            }
        }
    }

    fun toggleRoutine(routine: AutoRoutine, isEnabled: Boolean) {
        viewModelScope.launch {
            val updated = routine.copy(isEnabled = isEnabled)
            repo.updateRoutineMetadata(updated)
            if (isEnabled) {
                AutoRoutineScheduler.scheduleNext(getApplication(), updated)
            } else {
                AutoRoutineScheduler.cancel(getApplication(), updated.id!!)
            }
        }
    }

    fun deleteRoutine(routine: AutoRoutine) {
        viewModelScope.launch {
            repo.deleteRoutine(routine)
            AutoRoutineScheduler.cancel(getApplication(), routine.id!!)
        }
    }
}
