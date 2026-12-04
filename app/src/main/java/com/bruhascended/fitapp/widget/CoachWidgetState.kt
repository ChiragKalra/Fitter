package com.bruhascended.fitapp.widget

import android.content.Context
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.coach.CoachFormat
import com.bruhascended.fitapp.coach.TrainingBucket
import com.bruhascended.fitapp.repository.coachRepository

/** The widget face, worded. Built off the main thread from Room, never from Health Connect. */
internal data class CoachWidgetState(
    val title: String,
    /** "3 days left", "All done", or null. */
    val status: String?,
    val statusDone: Boolean,
    val rows: List<Row>,
    /** Shown instead of the rows when the week has never been read. */
    val emptyMessage: String?,
) {
    data class Row(
        val label: String,
        val value: String,
        /** Along the 0 → 2× bar; the minimum sits at the middle tick. */
        val fraction: Float,
        val minimumMet: Boolean,
    )

    companion object {
        fun empty(context: Context) = CoachWidgetState(
            title = context.getString(R.string.coach_widget_title),
            status = null,
            statusDone = false,
            rows = emptyList(),
            emptyMessage = context.getString(R.string.coach_widget_empty),
        )
    }
}

internal object CoachWidgetStateLoader {

    /** Blocking: Room and DataStore. Call on IO. */
    fun load(context: Context): CoachWidgetState {
        val repo = context.coachRepository()
        if (repo.lastEvaluatedBlocking() <= 0L) return CoachWidgetState.empty(context)
        val week = repo.snapshotBlocking().currentWeek
        return CoachWidgetState(
            title = context.getString(R.string.coach_widget_title),
            status = if (week.allMet) {
                context.getString(R.string.coach_widget_all_done)
            } else {
                context.resources.getQuantityString(R.plurals.coach_days_left, week.daysLeft, week.daysLeft)
            },
            statusDone = week.allMet,
            rows = week.buckets.map { b ->
                CoachWidgetState.Row(
                    label = context.getString(
                        when (b.bucket) {
                            TrainingBucket.STRENGTH -> R.string.coach_widget_strength
                            TrainingBucket.ZONE3 -> R.string.coach_widget_zone3
                            TrainingBucket.ZONE2 -> R.string.coach_widget_zone2
                        }
                    ),
                    value = context.getString(
                        R.string.coach_widget_value,
                        CoachFormat.duration(context, b.doneMillis),
                        CoachFormat.duration(context, b.targetMillis),
                    ),
                    fraction = b.fractionOfStretch,
                    minimumMet = b.minimumMet,
                )
            },
            emptyMessage = null,
        )
    }
}
