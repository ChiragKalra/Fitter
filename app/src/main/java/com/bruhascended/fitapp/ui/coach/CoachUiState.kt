package com.bruhascended.fitapp.ui.coach

import androidx.compose.runtime.Immutable
import com.bruhascended.fitapp.coach.TrainingBucket

/** Everything the Coach tab draws, already worded and formatted off the main thread. */
@Immutable
internal data class CoachUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val weekTitle: String = "",
    val weekRange: String = "",
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val summary: String = "",
    val daysLeft: String? = null,
    val allMet: Boolean = false,
    val streak: String? = null,
    val targets: List<TargetRow> = emptyList(),
    /** Ask for heart-rate access: without it no cardio can be zoned. */
    val askForHeartRate: Boolean = false,
    /** Offer the home-screen widget, or the background reads that keep it current. */
    val widgetPrompt: WidgetPrompt? = null,
    val uncounted: List<String> = emptyList(),
    val sessions: List<SessionRow> = emptyList(),
    val history: List<HistoryRow> = emptyList(),
    val zonesLine: String = "",
    val weightsLine: String = "",
    val lastRead: String = "",
    val problem: String? = null,
)

@Immutable
internal data class TargetRow(
    val bucket: TrainingBucket,
    val label: String,
    val value: String,
    val caption: String,
    /** Position along the 0 → 2× bar; the minimum sits at 0.5. */
    val fraction: Float,
    val minimumMet: Boolean,
    val stretchMet: Boolean,
    val description: String,
    /**
     * Cardio only: each zone's share of the 0 → 2× bar, zone 0 first. When present the bar is
     * drawn stacked by zone instead of as one fill. Sums to [fraction].
     */
    val segments: List<Float> = emptyList(),
    /** Cardio only: zones with time this week. */
    val legend: List<ZoneLegend> = emptyList(),
)

@Immutable
internal data class ZoneLegend(
    val zone: Int,
    val label: String,
    val description: String,
)

@Immutable
internal data class SessionRow(
    val key: String,
    val day: String,
    val time: String,
    val title: String,
    val source: String,
    val duration: String,
    val detail: String,
    val isStrength: Boolean,
    /** Wholly covered by another workout, so it adds nothing. */
    val dimmed: Boolean,
)

@Immutable
internal data class HistoryRow(
    val weekStartMillis: Long,
    val label: String,
    /** Per target, progress toward the MINIMUM, 0..1; in [TrainingBucket] order. */
    val fractions: List<Float>,
    val met: List<Boolean>,
    val allMet: Boolean,
    val selected: Boolean,
    val description: String,
)

internal enum class WidgetPrompt {
    /** No widget on the home screen yet, and the launcher can add one from here. */
    ADD,

    /** A widget is placed but can only refresh when Fitter is opened. */
    BACKGROUND,
}

internal sealed interface CoachEvent {
    data object Refresh : CoachEvent
    data object PrevWeek : CoachEvent
    data object NextWeek : CoachEvent
    data class SelectWeek(val weekStartMillis: Long) : CoachEvent
    data object OpenSettings : CoachEvent
    data object AllowHeartRate : CoachEvent
    data class WidgetPromptAction(val prompt: WidgetPrompt) : CoachEvent
    data object DismissWidgetPrompt : CoachEvent
}
