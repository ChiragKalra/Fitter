package com.bruhascended.fitapp.widget

import android.content.Context
import com.bruhascended.db.coach.entities.CoachSession
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.coach.BucketProgress
import com.bruhascended.fitapp.coach.CoachFormat
import com.bruhascended.fitapp.coach.Pace
import com.bruhascended.fitapp.coach.TrainingBucket
import com.bruhascended.fitapp.coach.WeekProgress
import com.bruhascended.fitapp.coach.WeeklyCoach
import com.bruhascended.fitapp.repository.coachRepository

/** The widget face, worded. Built off the main thread from Room, never from Health Connect. */
internal data class CoachWidgetState(
    val title: String,
    /** "5h ago" once the last Health Connect read is old enough to doubt; otherwise null. */
    val age: String?,
    /** "3 days left", "Last day" or "All done"; null before the first read. */
    val chip: String?,
    val allMet: Boolean,
    val rows: List<Row>,
    /** Shown instead of the rows when the week has never been read. */
    val emptyMessage: String?,
) {
    data class Row(
        val bucket: TrainingBucket,
        val label: String,
        /** For one-line rows on a narrow widget. */
        val shortLabel: String,
        /** The big figure: what's left to the minimum, then to 2×, then what was done. */
        val hero: String,
        val heroSuffix: String,
        /** "1h 14m of 2h" */
        val detail: String,
        val status: String,
        val pace: Pace,
        /** Along the 0 → 2× bar, 0..1. The minimum sits at 0.5. */
        val fill: Float,
        /** Cardio only: each zone's share of the 0 → 2× bar, zone 0 first. Sums to [fill]. */
        val zoneShares: List<Float>,
        /** Where an even pace would have the bar at the start of today, along 0 → 2×. */
        val paceFraction: Float,
        val description: String,
    )

    companion object {
        fun empty(context: Context) = CoachWidgetState(
            title = context.getString(R.string.coach_widget_title),
            age = null,
            chip = null,
            allMet = false,
            rows = emptyList(),
            emptyMessage = context.getString(R.string.coach_widget_empty),
        )
    }
}

internal object CoachWidgetStateLoader {

    /** The age is shown once the numbers are this old: the hourly refresh has clearly not run. */
    private const val SHOW_AGE_AFTER_MILLIS = 3 * 60 * 60_000L

    /** Blocking: Room and DataStore. Call on IO. */
    fun load(context: Context, nowMillis: Long = System.currentTimeMillis()): CoachWidgetState =
        load(context, context.coachRepository().allSessionsBlocking(), nowMillis)

    /** Same as [load] for rows the caller already holds, such as a Room Flow emission. */
    fun load(context: Context, sessions: List<CoachSession>, nowMillis: Long): CoachWidgetState {
        val repo = context.coachRepository()
        val lastRead = repo.lastEvaluatedBlocking()
        val week = if (lastRead > 0L) repo.snapshotOf(sessions, nowMillis).currentWeek else null
        return build(context, week, lastRead, nowMillis, enabled = repo.isEnabledBlocking())
    }

    /**
     * The face for [week], with no I/O: everything that varies is a parameter, so every state can
     * be drawn on demand. [week] is null before Health Connect has ever been read.
     */
    fun build(
        context: Context,
        week: WeekProgress?,
        lastReadMillis: Long,
        nowMillis: Long,
        enabled: Boolean,
    ): CoachWidgetState {
        if (!enabled) return CoachWidgetState.empty(context).copy(emptyMessage = context.getString(R.string.coach_widget_off))
        if (week == null || lastReadMillis <= 0L) return CoachWidgetState.empty(context)
        return CoachWidgetState(
            title = context.getString(R.string.coach_widget_title),
            age = age(context, nowMillis - lastReadMillis),
            chip = if (week.allMet) {
                context.getString(R.string.coach_widget_all_done)
            } else {
                context.resources.getQuantityString(R.plurals.coach_days_left, week.daysLeft, week.daysLeft)
            },
            allMet = week.allMet,
            rows = week.buckets.map { row(context, week, it) },
            emptyMessage = null,
        )
    }

    private fun age(context: Context, millis: Long): String? {
        if (millis < SHOW_AGE_AFTER_MILLIS) return null
        val hours = millis / (60 * 60_000L)
        return if (hours < 48) {
            context.getString(R.string.coach_widget_age_hours, hours.toInt())
        } else {
            context.getString(R.string.coach_widget_age_days, (hours / 24).toInt())
        }
    }

    private fun row(context: Context, week: WeekProgress, b: BucketProgress): CoachWidgetState.Row {
        fun fmt(millis: Long) = CoachFormat.duration(context, millis)
        val pace = WeeklyCoach.pace(b, week.daysLeft)
        val (hero, suffix) = when (pace) {
            Pace.BEHIND, Pace.ON_PACE -> fmt(b.remainingMillis) to R.string.coach_widget_to_go
            Pace.MET -> fmt(b.stretchMillis - b.doneMillis) to R.string.coach_widget_to_stretch
            Pace.MAXED -> fmt(b.doneMillis) to R.string.coach_widget_done
        }
        val status = context.getString(
            when (pace) {
                Pace.BEHIND -> R.string.coach_widget_behind
                Pace.ON_PACE -> R.string.coach_widget_on_pace
                Pace.MET -> R.string.coach_widget_met
                Pace.MAXED -> R.string.coach_widget_maxed
            }
        )
        val label = context.getString(
            when (b.bucket) {
                TrainingBucket.STRENGTH -> R.string.coach_widget_strength
                TrainingBucket.CARDIO -> R.string.coach_widget_cardio
            }
        )
        val detail = context.getString(R.string.coach_widget_detail, fmt(b.doneMillis), fmt(b.targetMillis))
        val heroSuffix = context.getString(suffix)
        return CoachWidgetState.Row(
            bucket = b.bucket,
            label = label,
            shortLabel = context.getString(
                when (b.bucket) {
                    TrainingBucket.STRENGTH -> R.string.coach_widget_strength_short
                    TrainingBucket.CARDIO -> R.string.coach_widget_cardio_short
                }
            ),
            hero = hero,
            heroSuffix = heroSuffix,
            detail = detail,
            status = status,
            pace = pace,
            fill = b.fractionOfStretch,
            zoneShares = if (b.bucket == TrainingBucket.CARDIO) zoneShares(week, b) else emptyList(),
            paceFraction = if (b.stretchMillis <= 0L) 0f else
                (WeeklyCoach.paceMillis(b, week.daysLeft).toFloat() / b.stretchMillis).coerceIn(0f, 0.5f),
            description = context.getString(R.string.coach_widget_row_a11y, label, detail, hero, heroSuffix, status),
        )
    }

    /** As on the Coach tab: past 2× the bar is full, so the zones shrink together and keep their proportions. */
    private fun zoneShares(week: WeekProgress, b: BucketProgress): List<Float> {
        val stretch = b.stretchMillis.toFloat()
        if (stretch <= 0f) return emptyList()
        val raw = week.zoneLoadMillis.map { it / stretch }
        val total = raw.sum()
        return if (total > 1f) raw.map { it / total } else raw
    }
}
