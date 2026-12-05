package com.bruhascended.fitapp.coach

import com.bruhascended.db.coach.entities.CoachSession
import kotlin.math.max

/** One stored session, zoned and weighted. */
data class CountedSession(
    val row: CoachSession,
    val kind: SessionKind,
    val strengthMillis: Long,
    /** Time in each zone with heart rate known, index = zone. All zero for strength. */
    val zoneMillis: List<Long>,
    /** Cardio time with no heart rate; counted as zone 0. */
    val noHrMillis: Long,
    /** Weighted cardio load, including no-heart-rate time at the zone 0 weight. */
    val loadMillis: Long,
    val avgBpm: Int?,
    val peakBpm: Int?,
) {
    /** Entirely covered by another session, so it adds nothing. */
    val isDuplicate: Boolean get() = row.countedMillis <= 0L && row.overlapMillis > 0L
}

data class BucketProgress(
    val bucket: TrainingBucket,
    val doneMillis: Long,
    val targetMillis: Long,
) {
    val stretchMillis: Long get() = targetMillis * WeeklyTargets.STRETCH_MULTIPLIER
    val minimumMet: Boolean get() = doneMillis >= targetMillis
    val stretchMet: Boolean get() = doneMillis >= stretchMillis
    val remainingMillis: Long get() = max(0L, targetMillis - doneMillis)
    val bonusMillis: Long get() = max(0L, doneMillis - targetMillis)

    /** Progress along the whole 0 → 2× bar, clamped to 0..1. The minimum sits at 0.5. */
    val fractionOfStretch: Float
        get() = if (stretchMillis <= 0L) 1f else (doneMillis.toFloat() / stretchMillis).coerceIn(0f, 1f)
}

data class WeekProgress(
    val weekStartMillis: Long,
    val inProgress: Boolean,
    /** Days still ahead including today; 0 for a finished week. */
    val daysLeft: Int,
    val strength: BucketProgress,
    /** Done = weighted load. */
    val cardio: BucketProgress,
    /** Clock time in each zone with heart rate known. */
    val zoneMillis: List<Long>,
    /** Load contributed by each zone; zone 0 includes no-heart-rate time. Sums to cardio.doneMillis. */
    val zoneLoadMillis: List<Long>,
    /** Cardio time with no heart rate. */
    val noHrMillis: Long,
    /** Newest first. */
    val sessions: List<CountedSession>,
) {
    val buckets: List<BucketProgress> get() = listOf(strength, cardio)
    val metCount: Int get() = buckets.count { it.minimumMet }
    val allMet: Boolean get() = buckets.all { it.minimumMet }

    fun bucket(bucket: TrainingBucket): BucketProgress = when (bucket) {
        TrainingBucket.STRENGTH -> strength
        TrainingBucket.CARDIO -> cardio
    }
}

/** Everything the tab, widget, reminder and cloud copy show, computed once from the stored rows. */
data class CoachSnapshot(
    val nowMillis: Long,
    val targets: WeeklyTargets,
    val hrAccess: Boolean,
    val lastEvaluatedMillis: Long,
    /** Newest first; the first entry is always the current week. */
    val weeks: List<WeekProgress>,
    /** Weeks in a row with both minimums met. The current week joins only once it is met. */
    val streakWeeks: Int,
) {
    val currentWeek: WeekProgress get() = weeks.first()

    fun week(weekStartMillis: Long): WeekProgress? = weeks.firstOrNull { it.weekStartMillis == weekStartMillis }
}

object WeeklyCoach {

    /** History shown and kept, in weeks including the current one. */
    const val HISTORY_WEEKS = 26

    /** The "peak" of a session: ignores a few seconds of optical-sensor spikes. */
    const val PEAK_PERCENTILE = 0.98

    fun snapshot(
        sessions: List<CoachSession>,
        targets: WeeklyTargets,
        nowMillis: Long,
        hrAccess: Boolean,
        lastEvaluatedMillis: Long,
    ): CoachSnapshot {
        val currentWeek = CoachTime.weekStart(nowMillis)
        val oldestAllowed = CoachTime.addWeeks(currentWeek, -(HISTORY_WEEKS - 1))
        val earliestWithData = sessions.minOfOrNull { it.weekStartMillis } ?: currentWeek
        val firstWeek = max(oldestAllowed, earliestWithData)

        val byWeek = sessions.groupBy { it.weekStartMillis }
        val weeks = mutableListOf<WeekProgress>()
        var cursor = currentWeek
        while (cursor >= firstWeek) {
            weeks += week(cursor, byWeek[cursor].orEmpty(), targets, nowMillis)
            cursor = CoachTime.addWeeks(cursor, -1)
        }

        var streak = if (weeks.first().allMet) 1 else 0
        for (w in weeks.drop(1)) {
            if (!w.allMet) break
            streak++
        }

        return CoachSnapshot(
            nowMillis = nowMillis,
            targets = targets,
            hrAccess = hrAccess,
            lastEvaluatedMillis = lastEvaluatedMillis,
            weeks = weeks,
            streakWeeks = streak,
        )
    }

    fun week(
        weekStartMillis: Long,
        rows: List<CoachSession>,
        targets: WeeklyTargets,
        nowMillis: Long,
    ): WeekProgress {
        val counted = rows.sortedByDescending { it.startMillis }.map(::count)
        val zoneMillis = (0 until CardioZones.COUNT).map { z -> counted.sumOf { it.zoneMillis[z] } }
        val noHr = counted.sumOf { it.noHrMillis }
        val zoneLoad = zoneMillis.mapIndexed { z, ms ->
            CardioZones.weightedMillis(z, if (z == 0) ms + noHr else ms)
        }
        return WeekProgress(
            weekStartMillis = weekStartMillis,
            inProgress = nowMillis < CoachTime.weekEnd(weekStartMillis),
            daysLeft = CoachTime.daysLeft(weekStartMillis, nowMillis),
            strength = BucketProgress(
                TrainingBucket.STRENGTH,
                counted.sumOf { it.strengthMillis },
                targets.millisFor(TrainingBucket.STRENGTH),
            ),
            cardio = BucketProgress(TrainingBucket.CARDIO, zoneLoad.sum(), targets.millisFor(TrainingBucket.CARDIO)),
            zoneMillis = zoneMillis,
            zoneLoadMillis = zoneLoad,
            noHrMillis = noHr,
            sessions = counted,
        )
    }

    fun count(row: CoachSession): CountedSession {
        val kind = SessionKind.fromStorageKey(row.kind)
        if (kind == SessionKind.STRENGTH) {
            return CountedSession(row, kind, row.countedMillis, List(CardioZones.COUNT) { 0L }, 0L, 0L, null, null)
        }
        val hist = HrHistogram.parse(row.hrHistogram)
        val zones = hist.millisByZone()
        val load = zones.mapIndexed { z, ms -> CardioZones.weightedMillis(z, if (z == 0) ms + row.noHrMillis else ms) }.sum()
        return CountedSession(
            row = row,
            kind = kind,
            strengthMillis = 0L,
            zoneMillis = zones,
            noHrMillis = row.noHrMillis,
            loadMillis = load,
            avgBpm = hist.averageBpm(),
            peakBpm = hist.percentileBpm(PEAK_PERCENTILE),
        )
    }

    /**
     * Targets behind an even pace through the week: by Thursday evening, four sevenths of each
     * minimum should be done. Empty when on pace, and always empty for a finished week.
     */
    fun behindPace(week: WeekProgress): List<BucketProgress> {
        if (!week.inProgress) return emptyList()
        val daysElapsed = (8 - week.daysLeft).coerceIn(1, 7)
        return week.buckets.filter { b ->
            !b.minimumMet && b.doneMillis * 7 < b.targetMillis * daysElapsed
        }
    }

    /**
     * Where an even pace puts [bucket] at the START of today: the minimum's share for the days
     * already behind you. Today is never held against you, so nothing is behind on a Monday.
     *
     * One day gentler than [behindPace] on purpose. The reminder judges at 19:00, when the day is
     * all but over; the widget is looked at all day long.
     */
    fun paceMillis(bucket: BucketProgress, daysLeft: Int): Long =
        bucket.targetMillis * (7 - daysLeft).coerceIn(0, 7) / 7

    fun pace(bucket: BucketProgress, daysLeft: Int): Pace = when {
        bucket.stretchMet -> Pace.MAXED
        bucket.minimumMet -> Pace.MET
        bucket.doneMillis < paceMillis(bucket, daysLeft) -> Pace.BEHIND
        else -> Pace.ON_PACE
    }
}

/** One target's standing this week, as the widget words it. */
enum class Pace { BEHIND, ON_PACE, MET, MAXED }
