package com.bruhascended.fitapp.ui.journal

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.asLiveData
import androidx.lifecycle.viewModelScope
import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.activity.entities.DayEntry as ActivityDayEntry
import com.bruhascended.db.food.entities.DayEntry as FoodDayEntry
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.db.weight.entities.WeightEntry
import com.bruhascended.fitapp.health.HealthConnectWeightSync

import com.bruhascended.fitapp.repository.ActivityEntryRepository
import com.bruhascended.fitapp.repository.DailyScoreRepository
import com.bruhascended.fitapp.repository.FoodEntryRepository
import com.bruhascended.fitapp.repository.WeightEntryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Date

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class JournalViewModel(
    mApp: Application,
) : AndroidViewModel(mApp) {

    private val foodEntryRepository by FoodEntryRepository.Delegate(mApp)
    private val activityEntryRepository by ActivityEntryRepository.Delegate(mApp)
    private val weightEntryRepository by WeightEntryRepository.Delegate(mApp)
    private val dailyScoreRepository by DailyScoreRepository.Delegate(mApp)

    /** Everything the list is derived from, so the six sources settle into one rebuild. */
    private data class Sources(
        val foodEntries: List<FoodEntry>,
        val activityEntries: List<ActivityEntry>,
        val weightEntries: List<WeightEntry>,
        val scoreEntries: List<DailyScore>,
        val foodDayEntries: List<FoodDayEntry>,
        val activityDayEntries: List<ActivityDayEntry> = emptyList(),
    )

    private val expandedDays = MutableStateFlow(setOf(dayStartOf(System.currentTimeMillis())))

    /**
     * The six sources each emit independently, and every emission used to trigger a full O(N)
     * rebuild on the main thread — six of them back to back on first activation alone. They are
     * now combined into one value, allowed to settle, and transformed off the UI thread.
     */
    val journalItems: LiveData<List<JournalItem>> =
        combine(
            combine(
                foodEntryRepository.loadFoodEntriesFlow(),
                activityEntryRepository.loadActivityEntriesRangeFlow(START_DATE, END_DATE),
                weightEntryRepository.loadEntriesRangeFlow(START_DATE, END_DATE),
                dailyScoreRepository.loadAllFlow(),
                foodEntryRepository.loadFoodDayEntriesRangeFlow(START_DATE, END_DATE),
            ) { food, activity, weight, scores, foodDays ->
                Sources(food, activity, weight, scores, foodDays)
            },
            activityEntryRepository.loadRangeDayEntriesFlow(START_DATE, END_DATE),
            expandedDays,
        ) { sources, activityDayEntries, expanded ->
            sources.copy(activityDayEntries = activityDayEntries) to expanded
        }
            .debounce(SETTLE_MILLIS)
            .mapLatest { (sources, expanded) -> buildJournalItems(sources, expanded) }
            .flowOn(Dispatchers.Default)
            .asLiveData()

    fun deleteFoodEntry(foodEntry: FoodEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            foodEntryRepository.deleteEntry(foodEntry)
        }
    }

    fun deleteWeightEntry(weightEntry: WeightEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            weightEntryRepository.deleteEntry(weightEntry)
            HealthConnectWeightSync.exportNow(getApplication(), weightEntryRepository.loadAllSync())
        }
    }

    fun toggleDayExpanded(dayStartMillis: Long) {
        expandedDays.update { current ->
            if (dayStartMillis in current) current - dayStartMillis else current + dayStartMillis
        }
    }

    private fun buildJournalItems(
        sources: Sources,
        expandedDays: Set<Long>,
    ): List<JournalItem> {
        // One Calendar for the whole pass. This used to be Calendar.getInstance() per row —
        // a fresh GregorianCalendar cloning the default TimeZone and doing a Locale lookup,
        // then recomputing its fields twice, to derive a value used as a map key.
        val dayCalendar = Calendar.getInstance()
        fun dayStart(millis: Long): Long {
            dayCalendar.timeInMillis = millis
            dayCalendar.set(Calendar.HOUR_OF_DAY, 0)
            dayCalendar.set(Calendar.MINUTE, 0)
            dayCalendar.set(Calendar.SECOND, 0)
            dayCalendar.set(Calendar.MILLISECOND, 0)
            return dayCalendar.timeInMillis
        }

        val foodDays = sources.foodDayEntries.associateBy { dayStart(it.day) }
        val activityDays = sources.activityDayEntries.associateBy { dayStart(it.startTime) }
        val entryItems = buildList {
            sources.foodEntries.mapTo(this) { JournalItem.Food(it) }
            sources.activityEntries.mapTo(this) { JournalItem.Activity(it) }
            sources.weightEntries.mapTo(this) { JournalItem.Weight(it) }
            sources.scoreEntries.mapTo(this) { JournalItem.Score(it) }
        }
        val entriesByDay = entryItems.groupBy { dayStart(it.timeInMillis) }
        val days = buildSet {
            addAll(entriesByDay.keys)
            addAll(foodDays.keys)
            addAll(activityDays.keys)
        }

        return days
            .sortedDescending()
            .flatMap { day ->
                val foodDay = foodDays[day]
                val activityDay = activityDays[day]
                // Net weight from calorie balance: (intake - TDEE) / 7700 kcal per kg where TDEE = activityDay.totalCalories (fallback 2000.0)
                val netWeightChangeKg = if (foodDay != null) {
                    val outtake = activityDay?.totalCalories?.toDouble()?.takeIf { it > 0.0 } ?: 2000.0
                    (foodDay.calories.toDouble() - outtake) / KCAL_PER_KG
                } else {
                    null
                }

                val isExpanded = expandedDays.contains(day)

                buildList {
                    add(
                        JournalItem.DaySummary(
                            dayStartMillis = day,
                            foodDayEntry = foodDay,
                            activityDayEntry = activityDay,
                            netWeightChangeKg = netWeightChangeKg,
                            isExpanded = isExpanded,
                        )
                    )
                    if (isExpanded) {
                        entriesByDay[day]
                            ?.sortedWith(
                                compareByDescending<JournalItem> { it.timeInMillis }
                                    .thenBy { it.viewOrder }
                            )
                            ?.let(::addAll)
                    }
                }
            }
    }

    private val JournalItem.viewOrder: Int
        get() = when (this) {
            is JournalItem.Food -> 0
            is JournalItem.Activity -> 1
            is JournalItem.Weight -> 2
            is JournalItem.Score -> 3
            is JournalItem.DaySummary -> 4
        }

    companion object {
        private const val KCAL_PER_KG = 7700.0

        /**
         * How long the six sources are allowed to settle before a rebuild. Long enough to
         * collapse the startup burst and a multi-table sync into one pass, short enough to be
         * imperceptible on an expand/collapse tap.
         */
        private const val SETTLE_MILLIS = 50L

        private val START_DATE = Date(0L)
        private val END_DATE = Date(253402300799999L)

        private fun dayStartOf(timeInMillis: Long): Long =
            Calendar.getInstance().apply {
                this.timeInMillis = timeInMillis
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
    }
}
