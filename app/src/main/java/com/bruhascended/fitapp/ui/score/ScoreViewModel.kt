package com.bruhascended.fitapp.ui.score

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.fitapp.repository.DailyScoreRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.util.Calendar
import java.util.TimeZone

class ScoreViewModel(app: Application) : AndroidViewModel(app) {

    private val repo by DailyScoreRepository.Delegate(app)

    // ── paged history list ────────────────────────────────────────────────────
    val pagedScores: Flow<PagingData<DailyScore>> =
        repo.loadAllPaged().cachedIn(viewModelScope)

    // ── last 30 days for the trend chart ─────────────────────────────────────
    val last30DaysFlow: Flow<List<DailyScore>> = run {
        val (start, end) = last30DayRange()
        repo.loadTimeRangeFlow(start, end)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    // ── last 7 days for the dashboard card ───────────────────────────────────
    val last7DaysFlow: Flow<List<DailyScore>> = run {
        val (start, end) = last7DayRange()
        repo.loadTimeRangeFlow(start, end)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    // ── today's entry as StateFlow ────────────────────────────────────────────
    val todayEntry: Flow<DailyScore?> = run {
        val todayStart = DailyScore.dayStartMillis(System.currentTimeMillis())
        repo.loadTimeRangeFlow(todayStart, todayStart)
            .map { it.firstOrNull() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    private fun last30DayRange(): Pair<Long, Long> {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.set(Calendar.HOUR_OF_DAY, 23); cal.set(Calendar.MINUTE, 59)
        cal.set(Calendar.SECOND, 59); cal.set(Calendar.MILLISECOND, 999)
        val end = cal.timeInMillis
        cal.add(Calendar.DAY_OF_YEAR, -29)
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis to end
    }

    private fun last7DayRange(): Pair<Long, Long> {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.set(Calendar.HOUR_OF_DAY, 23); cal.set(Calendar.MINUTE, 59)
        cal.set(Calendar.SECOND, 59); cal.set(Calendar.MILLISECOND, 999)
        val end = cal.timeInMillis
        cal.add(Calendar.DAY_OF_YEAR, -6)
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis to end
    }
}
