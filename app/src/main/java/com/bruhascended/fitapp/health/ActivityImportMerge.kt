package com.bruhascended.fitapp.health

import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.activity.entities.DayEntry
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Pure rules for folding a Health Connect activity import into the local journal. Kept free of
 * Health Connect and Room types so they run as plain JVM tests.
 */
internal object ActivityImportMerge {

    /**
     * Start of the import window: [daysBack] days before [now], moved back to that local day's
     * midnight in [zone]. Starting on a day boundary means the oldest day in the window is read
     * whole, so its aggregate can replace the stored one outright.
     */
    fun windowStart(now: Instant, daysBack: Long, zone: ZoneId): Instant =
        now.minus(daysBack, ChronoUnit.DAYS)
            .atZone(zone)
            .toLocalDate()
            .atStartOfDay(zone)
            .toInstant()

    /**
     * Distinct [origins] other than [ownPackage], in first-seen order. These become the aggregate
     * request's data origin filter. An empty result must mean "skip the aggregate": Health Connect
     * reads an empty filter as every origin, which would count Fitter's own exports again.
     */
    fun foreignOrigins(origins: Iterable<String>, ownPackage: String): Set<String> =
        origins.filterTo(linkedSetOf()) { it != ownPackage }

    /**
     * Day aggregates for the window: [hcDays] plus each of [manualRows] (workouts logged in
     * Fitter) added onto its local day, keyed by [dayStartOf]. A day with only manual rows gets a
     * new entry. Calories and duration add up like [ActivityEntry] rows do everywhere else, and
     * steps and distance are added on top of Health Connect's totals, which is how
     * `ActivityEntryRepository.writeEntry` accounts a manual row.
     *
     * Neither input is mutated. The result is sorted by day.
     */
    fun mergeDays(
        hcDays: List<DayEntry>,
        manualRows: List<ActivityEntry>,
        dayStartOf: (Long) -> Long,
    ): List<DayEntry> {
        val byDay = LinkedHashMap<Long, DayEntry>()
        // DayEntry's fields are vars, so work on copies.
        hcDays.forEach { byDay[it.startTime] = it.copy() }
        for (row in manualRows) {
            val key = dayStartOf(row.startTime)
            val day = byDay.getOrPut(key) { DayEntry(startTime = key) }
            day += row
        }
        return byDay.values.sortedBy { it.startTime }
    }
}

/**
 * Which local rows can adopt a session Fitter exported before its records carried a
 * clientRecordId. See [HealthConnectActivityExport.repairLegacyExports].
 */
internal object LegacyExportMatch {

    /** Logged in Fitter (not imported), saved to Room, and long enough to export as a session. */
    fun isAdoptable(row: ActivityEntry): Boolean =
        row.hcId == null && row.id != null && (row.duration ?: 0L) > 0L

    /** The old exporter wrote a session's start as its row's start truncated to whole seconds. */
    fun exportedStartSecond(rowStartMillis: Long): Long = rowStartMillis.floorDiv(1000L)

    /** Adoptable [rows], grouped by the session start second their old export carried. */
    fun rowsByStartSecond(rows: List<ActivityEntry>): Map<Long, List<ActivityEntry>> =
        rows.filter(::isAdoptable).groupBy { exportedStartSecond(it.startTime) }
}
