package com.bruhascended.fitapp.ui.settings.costing

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bruhascended.db.food.entities.GeminiCallRecord
import com.bruhascended.fitapp.repository.FoodEntryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.util.Calendar
import java.util.TimeZone

class CostingDashboardViewModel(app: Application) : AndroidViewModel(app) {

    private val repo by FoodEntryRepository.Delegate(app)
    private val selectedFilter = MutableStateFlow(CostingDateFilter.LAST_7_DAYS)

    val uiState: StateFlow<CostingDashboardUiState> =
        combine(selectedFilter, repo.loadGeminiCallRecordsFlow()) { filter, records ->
            val now = System.currentTimeMillis()
            val filteredRecords = records.filter { filter.contains(it.timestamp, now) }
            CostingDashboardUiState(
                selectedFilter = filter,
                filteredRecords = filteredRecords,
                selectedStats = GeminiCostStats.from(filteredRecords),
                allTimeStats = GeminiCostStats.from(records),
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            CostingDashboardUiState(),
        )

    fun selectFilter(filter: CostingDateFilter) {
        selectedFilter.value = filter
    }
}

enum class CostingDateFilter(
    val chipLabel: String,
    val rangeLabel: String,
    private val calendarDays: Int?,
) {
    LAST_7_DAYS("7D", "Last 7 days", 7),
    LAST_MONTH("Month", "Last 30 days", 30),
    LAST_YEAR("Year", "Last 365 days", 365),
    ALL_TIME("All", "All time", null);

    fun contains(timestamp: Long, now: Long): Boolean {
        val start = startMillis(now) ?: return true
        return timestamp in start..now
    }

    private fun startMillis(now: Long): Long? {
        val days = calendarDays ?: return null
        return Calendar.getInstance(TimeZone.getDefault()).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, -(days - 1))
        }.timeInMillis
    }
}

data class CostingDashboardUiState(
    val selectedFilter: CostingDateFilter = CostingDateFilter.LAST_7_DAYS,
    val filteredRecords: List<GeminiCallRecord> = emptyList(),
    val selectedStats: GeminiCostStats = GeminiCostStats(),
    val allTimeStats: GeminiCostStats = GeminiCostStats(),
)

data class GeminiCostStats(
    val requestCount: Int = 0,
    val successCount: Int = 0,
    val failedCount: Int = 0,
    val fallbackCount: Int = 0,
    val braveSearchUsageCount: Int = 0,
    val totalCostUsd: Double = 0.0,
    val averageCostUsd: Double = 0.0,
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
) {
    val totalTokens: Long
        get() = inputTokens + outputTokens

    companion object {
        fun from(records: List<GeminiCallRecord>): GeminiCostStats {
            val requestCount = records.size
            // Cost rows represent Gemini token estimates only; Brave Search usage is free metadata.
            val totalCost = records.sumOf { it.costInUsd }
            return GeminiCostStats(
                requestCount = requestCount,
                successCount = records.count { it.status.equals("SUCCESS", ignoreCase = true) },
                failedCount = records.count { it.status.equals("FAILED", ignoreCase = true) },
                fallbackCount = records.count { it.isFallbackTriggered },
                braveSearchUsageCount = records.count { it.isBraveSearchUsed },
                totalCostUsd = totalCost,
                averageCostUsd = if (requestCount == 0) 0.0 else totalCost / requestCount,
                inputTokens = records.sumOf { (it.inputTokens ?: 0).toLong() },
                outputTokens = records.sumOf { (it.outputTokens ?: 0).toLong() },
            )
        }
    }
}
