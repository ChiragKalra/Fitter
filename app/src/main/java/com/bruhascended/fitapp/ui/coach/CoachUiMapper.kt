package com.bruhascended.fitapp.ui.coach

import android.content.Context
import android.text.format.DateUtils
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.coach.BucketProgress
import com.bruhascended.fitapp.coach.CardioZones
import com.bruhascended.fitapp.coach.CoachFormat
import com.bruhascended.fitapp.coach.CoachSnapshot
import com.bruhascended.fitapp.coach.CoachTime
import com.bruhascended.fitapp.coach.CountedSession
import com.bruhascended.fitapp.coach.SessionKind
import com.bruhascended.fitapp.coach.WeekProgress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** [CoachSnapshot] → [CoachUiState]. Pure apart from string lookups; runs off the main thread. */
internal object CoachUiMapper {

    /** Below this a zone or note is noise and is not shown. */
    private const val SHOW_FROM_MILLIS = 30_000L

    fun map(
        ctx: Context,
        snap: CoachSnapshot,
        selectedWeek: Long,
        isRefreshing: Boolean,
        problem: String?,
    ): CoachUiState {
        val week = snap.week(selectedWeek) ?: snap.currentWeek
        val current = snap.currentWeek.weekStartMillis
        val oldest = snap.weeks.last().weekStartMillis
        val dayMonth = SimpleDateFormat("d MMM", Locale.getDefault())
        val range = ctx.getString(
            R.string.coach_week_range,
            dayMonth.format(Date(week.weekStartMillis)),
            dayMonth.format(Date(CoachTime.addDays(week.weekStartMillis, 6))),
        )
        val title = when (week.weekStartMillis) {
            current -> ctx.getString(R.string.coach_week_this)
            CoachTime.addWeeks(current, -1) -> ctx.getString(R.string.coach_week_last)
            else -> range
        }

        return CoachUiState(
            isLoading = false,
            isRefreshing = isRefreshing,
            weekTitle = title,
            weekRange = if (title == range) "" else range,
            canGoBack = week.weekStartMillis > oldest,
            canGoForward = week.weekStartMillis < current,
            summary = summary(ctx, week),
            daysLeft = week.daysLeft.takeIf { week.inProgress && !week.allMet }
                ?.let { ctx.resources.getQuantityString(R.plurals.coach_days_left, it, it) },
            allMet = week.allMet,
            streak = snap.streakWeeks.takeIf { it > 0 }
                ?.let { ctx.resources.getQuantityString(R.plurals.coach_streak_weeks, it, it) },
            targets = listOf(
                target(ctx, week.strength, week.inProgress),
                cardioTarget(ctx, week),
            ),
            askForHeartRate = !snap.hrAccess,
            // Without access every cardio minute is "no heart rate"; the banner already says why.
            uncounted = listOfNotNull(
                week.noHrMillis.takeIf { snap.hrAccess && it >= 60_000L }
                    ?.let { ctx.getString(R.string.coach_uncounted_no_hr, CoachFormat.duration(ctx, it)) }
            ),
            sessions = week.sessions.map { session(ctx, it) },
            history = snap.weeks.map {
                history(ctx, it, dayMonth, selected = it.weekStartMillis == week.weekStartMillis)
            },
            zonesLine = ctx.getString(R.string.coach_zones_line),
            weightsLine = ctx.getString(R.string.coach_zones_weights),
            lastRead = if (snap.lastEvaluatedMillis <= 0L) {
                ctx.getString(R.string.coach_never_read)
            } else {
                ctx.getString(
                    R.string.coach_last_read,
                    DateUtils.getRelativeTimeSpanString(
                        snap.lastEvaluatedMillis, snap.nowMillis, DateUtils.MINUTE_IN_MILLIS,
                    ).toString().lowercase(Locale.getDefault()),
                )
            },
            problem = problem,
        )
    }

    private fun summary(ctx: Context, week: WeekProgress): String = when {
        week.allMet && week.inProgress -> ctx.getString(R.string.coach_summary_all_met)
        week.allMet -> ctx.getString(R.string.coach_summary_past_all_met)
        week.inProgress -> ctx.getString(R.string.coach_summary_progress, week.metCount)
        else -> {
            val missed = week.buckets.filterNot { it.minimumMet }.map { CoachFormat.bucketInline(ctx, it.bucket) }
            val joined = if (missed.size == 1) missed[0] else ctx.getString(R.string.coach_and, missed[0], missed[1])
            ctx.getString(R.string.coach_summary_past_missed, joined)
        }
    }

    private fun target(ctx: Context, b: BucketProgress, inProgress: Boolean): TargetRow {
        val label = CoachFormat.bucketLabel(ctx, b.bucket)
        val done = CoachFormat.duration(ctx, b.doneMillis)
        val min = CoachFormat.duration(ctx, b.targetMillis)
        val caption = when {
            b.stretchMet -> ctx.getString(R.string.coach_bucket_stretch_done)
            b.bonusMillis >= 60_000L -> ctx.getString(R.string.coach_bucket_bonus, CoachFormat.duration(ctx, b.bonusMillis))
            b.minimumMet -> ctx.getString(R.string.coach_bucket_min_done)
            inProgress -> ctx.getString(R.string.coach_bucket_to_go, CoachFormat.duration(ctx, b.remainingMillis))
            else -> ctx.getString(R.string.coach_bucket_short, CoachFormat.duration(ctx, b.remainingMillis))
        }
        return TargetRow(
            bucket = b.bucket,
            label = label,
            value = ctx.getString(R.string.coach_bucket_value, done, min),
            caption = caption,
            fraction = b.fractionOfStretch,
            minimumMet = b.minimumMet,
            stretchMet = b.stretchMet,
            description = ctx.getString(R.string.coach_bucket_a11y, label, done, min, caption),
        )
    }

    /** The cardio bar, stacked by zone, with a legend of the clock time behind each segment. */
    private fun cardioTarget(ctx: Context, week: WeekProgress): TargetRow {
        val base = target(ctx, week.cardio, week.inProgress)
        val stretch = week.cardio.stretchMillis.toFloat()
        val raw = week.zoneLoadMillis.map { if (stretch <= 0f) 0f else it / stretch }
        val total = raw.sum()
        // Past 2× the bar is full; scale the segments down so their proportions survive.
        val segments = if (total > 1f) raw.map { it / total } else raw
        val legend = (0 until CardioZones.COUNT).mapNotNull { z ->
            // Zone 0 includes cardio with no heart rate, which is counted there.
            val time = week.zoneMillis[z] + if (z == 0) week.noHrMillis else 0L
            if (time < SHOW_FROM_MILLIS) return@mapNotNull null
            val timeText = CoachFormat.duration(ctx, time)
            ZoneLegend(
                zone = z,
                label = ctx.getString(R.string.coach_zone_legend, z, timeText),
                description = ctx.getString(
                    R.string.coach_zone_a11y, z, timeText, CoachFormat.duration(ctx, week.zoneLoadMillis[z]),
                ),
            )
        }
        // The block's semantics are merged into one node, so the zones are spoken as part of it.
        val description = (listOf(base.description) + legend.map { it.description }).joinToString(". ")
        return base.copy(segments = segments, legend = legend, description = description)
    }

    private fun session(ctx: Context, s: CountedSession): SessionRow {
        val row = s.row
        val dayFmt = SimpleDateFormat("EEE d", Locale.getDefault())
        val timeFmt = android.text.format.DateFormat.getTimeFormat(ctx)
        val detail = when {
            s.isDuplicate -> ctx.getString(R.string.coach_session_duplicate)
            s.kind == SessionKind.STRENGTH ->
                ctx.getString(R.string.coach_session_strength, CoachFormat.duration(ctx, s.strengthMillis))
            else -> buildList {
                add(ctx.getString(R.string.coach_session_load, CoachFormat.duration(ctx, s.loadMillis)))
                s.zoneMillis.forEachIndexed { z, ms ->
                    if (ms >= SHOW_FROM_MILLIS) add(ctx.getString(R.string.coach_session_zone, z, CoachFormat.duration(ctx, ms)))
                }
                if (s.noHrMillis >= SHOW_FROM_MILLIS) {
                    add(ctx.getString(R.string.coach_session_no_hr, CoachFormat.duration(ctx, s.noHrMillis)))
                }
                s.avgBpm?.let { add(ctx.getString(R.string.coach_session_avg_hr, it)) }
            }.joinToString(" · ")
        }
        val overlapNote = if (!s.isDuplicate && row.overlapMillis >= 60_000L) {
            ctx.getString(R.string.coach_session_overlap, CoachFormat.duration(ctx, row.overlapMillis))
        } else {
            null
        }
        return SessionRow(
            key = row.hcId,
            day = dayFmt.format(Date(row.startMillis)),
            time = timeFmt.format(Date(row.startMillis)),
            title = CoachFormat.sessionName(ctx, row.title, row.exerciseType),
            source = CoachFormat.sourceName(row.sourcePackage),
            duration = CoachFormat.duration(ctx, row.countedMillis),
            detail = listOfNotNull(detail.ifEmpty { null }, overlapNote).joinToString("\n"),
            isStrength = s.kind == SessionKind.STRENGTH,
            dimmed = s.isDuplicate,
        )
    }

    private fun history(ctx: Context, w: WeekProgress, dayMonth: SimpleDateFormat, selected: Boolean): HistoryRow {
        val label = ctx.getString(
            R.string.coach_week_range,
            dayMonth.format(Date(w.weekStartMillis)),
            dayMonth.format(Date(CoachTime.addDays(w.weekStartMillis, 6))),
        )
        return HistoryRow(
            weekStartMillis = w.weekStartMillis,
            label = label,
            fractions = w.buckets.map {
                if (it.targetMillis <= 0L) 1f else (it.doneMillis.toFloat() / it.targetMillis).coerceIn(0f, 1f)
            },
            met = w.buckets.map { it.minimumMet },
            allMet = w.allMet,
            selected = selected,
            description = "$label. " + w.buckets.joinToString(". ") {
                CoachFormat.bucketLabel(ctx, it.bucket) + " " + ctx.getString(
                    R.string.coach_bucket_value,
                    CoachFormat.duration(ctx, it.doneMillis),
                    CoachFormat.duration(ctx, it.targetMillis),
                )
            },
        )
    }
}
