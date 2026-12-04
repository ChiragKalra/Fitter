package com.bruhascended.fitapp.coach

import com.bruhascended.db.coach.entities.CoachSession
import kotlin.math.max

enum class MaxHrSource { MANUAL, ESTIMATED, DEFAULT }

/** The zones in force, and where their max HR came from. */
data class ZoneSetup(
    val zones: HrZones,
    val source: MaxHrSource,
    /** The session whose peak set the estimate, when [source] is [MaxHrSource.ESTIMATED]. */
    val estimatedFrom: CoachSession? = null,
)

/** One stored session, re-zoned under the current [ZoneSetup]. */
data class CountedSession(
    val row: CoachSession,
    val kind: SessionKind,
    val strengthMillis: Long,
    val zone2Millis: Long,
    val zone3Millis: Long,
    val belowZone2Millis: Long,
    val noHrMillis: Long,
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
    val zone3: BucketProgress,
    val zone2: BucketProgress,
    /** Cardio time that was zoned but too easy to count. */
    val belowZone2Millis: Long,
    /** Cardio time with no heart rate to zone it. */
    val noHrMillis: Long,
    /** Newest first. */
    val sessions: List<CountedSession>,
) {
    val buckets: List<BucketProgress> get() = listOf(strength, zone3, zone2)
    val metCount: Int get() = buckets.count { it.minimumMet }
    val allMet: Boolean get() = buckets.all { it.minimumMet }

    fun bucket(bucket: TrainingBucket): BucketProgress = when (bucket) {
        TrainingBucket.STRENGTH -> strength
        TrainingBucket.ZONE3 -> zone3
        TrainingBucket.ZONE2 -> zone2
    }
}

/** Everything the tab, widget, reminder and cloud copy show, computed once from the stored rows. */
data class CoachSnapshot(
    val nowMillis: Long,
    val targets: WeeklyTargets,
    val zoneSetup: ZoneSetup,
    val hrAccess: Boolean,
    val lastEvaluatedMillis: Long,
    /** Newest first; the first entry is always the current week. */
    val weeks: List<WeekProgress>,
    /** Weeks in a row with every minimum met. The current week joins only once it is met. */
    val streakWeeks: Int,
) {
    val currentWeek: WeekProgress get() = weeks.first()

    fun week(weekStartMillis: Long): WeekProgress? = weeks.firstOrNull { it.weekStartMillis == weekStartMillis }
}

object WeeklyCoach {

    /** History shown and kept, in weeks including the current one. */
    const val HISTORY_WEEKS = 26

    /** A session needs this much zoned heart rate before its peak can set the max-HR estimate. */
    const val MIN_ESTIMATE_MILLIS = 10L * 60L * 1000L

    /** The "peak" of a session: ignores a few seconds of optical-sensor spikes. */
    const val PEAK_PERCENTILE = 0.98

    fun snapshot(
        sessions: List<CoachSession>,
        targets: WeeklyTargets,
        manualMaxHr: Int?,
        nowMillis: Long,
        hrAccess: Boolean,
        lastEvaluatedMillis: Long,
    ): CoachSnapshot {
        val setup = zoneSetup(manualMaxHr, sessions)
        val currentWeek = CoachTime.weekStart(nowMillis)
        val oldestAllowed = CoachTime.addWeeks(currentWeek, -(HISTORY_WEEKS - 1))
        val earliestWithData = sessions.minOfOrNull { it.weekStartMillis } ?: currentWeek
        val firstWeek = max(oldestAllowed, earliestWithData)

        val byWeek = sessions.groupBy { it.weekStartMillis }
        val weeks = mutableListOf<WeekProgress>()
        var cursor = currentWeek
        while (cursor >= firstWeek) {
            weeks += week(cursor, byWeek[cursor].orEmpty(), setup.zones, targets, nowMillis)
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
            zoneSetup = setup,
            hrAccess = hrAccess,
            lastEvaluatedMillis = lastEvaluatedMillis,
            weeks = weeks,
            streakWeeks = streak,
        )
    }

    fun week(
        weekStartMillis: Long,
        rows: List<CoachSession>,
        zones: HrZones,
        targets: WeeklyTargets,
        nowMillis: Long,
    ): WeekProgress {
        val counted = rows.sortedByDescending { it.startMillis }.map { count(it, zones) }
        val strength = counted.sumOf { it.strengthMillis }
        val zone3 = counted.sumOf { it.zone3Millis }
        val zone2 = counted.sumOf { it.zone2Millis }
        return WeekProgress(
            weekStartMillis = weekStartMillis,
            inProgress = nowMillis < CoachTime.weekEnd(weekStartMillis),
            daysLeft = CoachTime.daysLeft(weekStartMillis, nowMillis),
            strength = BucketProgress(TrainingBucket.STRENGTH, strength, targets.millisFor(TrainingBucket.STRENGTH)),
            zone3 = BucketProgress(TrainingBucket.ZONE3, zone3, targets.millisFor(TrainingBucket.ZONE3)),
            zone2 = BucketProgress(TrainingBucket.ZONE2, zone2, targets.millisFor(TrainingBucket.ZONE2)),
            belowZone2Millis = counted.sumOf { it.belowZone2Millis },
            noHrMillis = counted.sumOf { it.noHrMillis },
            sessions = counted,
        )
    }

    fun count(row: CoachSession, zones: HrZones): CountedSession {
        val kind = SessionKind.fromStorageKey(row.kind)
        if (kind == SessionKind.STRENGTH) {
            return CountedSession(row, kind, row.countedMillis, 0L, 0L, 0L, 0L, null, null)
        }
        val hist = HrHistogram.parse(row.hrHistogram)
        return CountedSession(
            row = row,
            kind = kind,
            strengthMillis = 0L,
            zone2Millis = hist.millisIn(zones, HrZones.Zone.ZONE2),
            zone3Millis = hist.millisIn(zones, HrZones.Zone.ZONE3_PLUS),
            belowZone2Millis = hist.millisIn(zones, HrZones.Zone.BELOW_ZONE2),
            noHrMillis = row.noHrMillis,
            avgBpm = hist.averageBpm(),
            peakBpm = hist.percentileBpm(PEAK_PERCENTILE),
        )
    }

    /**
     * A typed max HR wins. Otherwise the higher of [HrZones.DEFAULT_MAX_HR] and the hardest
     * session's peak — the same way a watch starts from an age-based default and raises it when it
     * sees more. Taking the observed peak alone would make anyone who never trains flat out look
     * like they have a low max, and hand zone 3 credit for easy running.
     */
    fun zoneSetup(manualMaxHr: Int?, sessions: List<CoachSession>): ZoneSetup {
        manualMaxHr?.takeIf { it in HrZones.MIN_MAX_HR..HrZones.MAX_MAX_HR }?.let {
            return ZoneSetup(HrZones(it), MaxHrSource.MANUAL)
        }
        var best: CoachSession? = null
        var bestPeak = 0
        for (row in sessions) {
            if (SessionKind.fromStorageKey(row.kind) != SessionKind.CARDIO) continue
            val hist = HrHistogram.parse(row.hrHistogram)
            if (hist.totalMillis < MIN_ESTIMATE_MILLIS) continue
            val peak = hist.percentileBpm(PEAK_PERCENTILE) ?: continue
            if (peak > bestPeak) {
                bestPeak = peak
                best = row
            }
        }
        return if (best != null && bestPeak > HrZones.DEFAULT_MAX_HR) {
            ZoneSetup(HrZones(bestPeak.coerceAtMost(HrZones.MAX_MAX_HR)), MaxHrSource.ESTIMATED, best)
        } else {
            ZoneSetup(HrZones(HrZones.DEFAULT_MAX_HR), MaxHrSource.DEFAULT)
        }
    }

    /**
     * Targets that are behind an even pace through the week: by Thursday evening, four sevenths of
     * each minimum should be done. Empty when on pace, and always empty for a finished week.
     */
    fun behindPace(week: WeekProgress): List<BucketProgress> {
        if (!week.inProgress) return emptyList()
        val daysElapsed = (8 - week.daysLeft).coerceIn(1, 7)
        return week.buckets.filter { b ->
            !b.minimumMet && b.doneMillis * 7 < b.targetMillis * daysElapsed
        }
    }
}
