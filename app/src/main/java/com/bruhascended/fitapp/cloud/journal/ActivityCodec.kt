package com.bruhascended.fitapp.cloud.journal

import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.activity.entities.DayEntry
import com.bruhascended.db.activity.types.ActivityType
import com.bruhascended.fitapp.cloud.CloudKeys
import com.bruhascended.fitapp.cloud.journal.JournalValues.compact
import com.bruhascended.fitapp.cloud.journal.JournalValues.dbl
import com.bruhascended.fitapp.cloud.journal.JournalValues.enumByName
import com.bruhascended.fitapp.cloud.journal.JournalValues.int
import com.bruhascended.fitapp.cloud.journal.JournalValues.long
import com.bruhascended.fitapp.cloud.journal.JournalValues.map
import com.bruhascended.fitapp.cloud.journal.JournalValues.str
import java.util.TimeZone

/**
 * Activity journal payloads, at `days/{date}/journal/activity`:
 * ```
 * entries/{key}
 *   type        String   ActivityType NAME (Room stores the ordinal; the cloud never does)
 *   kcal        Int
 *   startMs     Long     epoch ms
 *   start       String   ISO-8601
 *   durationMs  Long?
 *   end         String?  ISO-8601, when there is a duration
 *   distanceKm  Double?  kilometres, as the app stores them
 *   steps       Int?
 *   intensity   Int?
 *   source      String   "fitter" (logged in Fitter) | "healthConnect" (a Health Connect session)
 *                        | "estimate" (Fitter's energy breakdown rows: active, passive, TEF)
 *   hcId        String?  stable id of HC-derived rows
 * totals        the day aggregate, same fields as `journal/totals/activity`
 *   kcal        Double   total energy out, kcal
 *   durationMs  Long
 *   distanceKm  Double
 *   steps       Int
 * ```
 * The day aggregate is repeated here because it holds what the rows can't: steps and distance of
 * Health Connect days come from HC's daily aggregates, not from any row. Restore needs it.
 */
internal object ActivityCodec {

    const val SOURCE_FITTER = "fitter"
    const val SOURCE_HEALTH_CONNECT = "healthConnect"
    const val SOURCE_ESTIMATE = "estimate"

    fun source(a: ActivityEntry): String = when {
        a.hcId == null -> SOURCE_FITTER
        a.activity.isSystemEnergyBreakdown || a.hcId!!.startsWith("fitter-") -> SOURCE_ESTIMATE
        else -> SOURCE_HEALTH_CONNECT
    }

    fun entryPayload(a: ActivityEntry, zone: TimeZone = TimeZone.getDefault()): Map<String, Any> = compact(
        "type" to a.activity.name,
        "kcal" to a.calories,
        "startMs" to a.startTime,
        "start" to CloudKeys.iso(a.startTime, zone),
        "durationMs" to a.duration,
        "end" to a.duration?.let { CloudKeys.iso(a.startTime + it, zone) },
        "distanceKm" to a.distance,
        "steps" to a.steps,
        "intensity" to a.intensity,
        "source" to source(a),
        "hcId" to a.hcId,
    )

    /** The row, or null if unusable (e.g. an activity type this build doesn't know). */
    fun parseEntry(v: Any?): ActivityEntry? {
        val m = map(v) ?: return null
        return ActivityEntry(
            activity = enumByName<ActivityType>(m["type"]) ?: return null,
            calories = int(m["kcal"]) ?: 0,
            startTime = long(m["startMs"]) ?: return null,
            duration = long(m["durationMs"]),
            distance = dbl(m["distanceKm"]),
            steps = int(m["steps"]),
            hcId = str(m["hcId"]),
            intensity = int(m["intensity"]),
        )
    }

    fun totalsPayload(d: DayEntry): Map<String, Any>? {
        if (d.totalCalories == 0f && d.totalDuration == 0L && d.totalDistance == 0.0 && d.totalSteps == 0) return null
        return compact(
            "kcal" to d.totalCalories,
            "durationMs" to d.totalDuration,
            "distanceKm" to d.totalDistance,
            "steps" to d.totalSteps,
        )
    }

    fun parseTotals(v: Any?, dayStart: Long): DayEntry? {
        val m = map(v) ?: return null
        return DayEntry(
            startTime = dayStart,
            totalCalories = dbl(m["kcal"])?.toFloat() ?: 0f,
            totalDuration = long(m["durationMs"]) ?: 0L,
            totalDistance = dbl(m["distanceKm"]) ?: 0.0,
            totalSteps = int(m["steps"]) ?: 0,
        )
    }

    fun entryKeys(rows: List<ActivityEntry>): LinkedHashMap<String, ActivityEntry> = ItemKeys.assign(
        rows,
        base = { a -> a.hcId?.let(ItemKeys::hc) ?: ItemKeys.time(a.startTime) },
        tiebreak = compareBy<ActivityEntry>(
            { it.activity.name },
            { it.duration },
            { it.calories },
            { it.distance },
            { it.steps },
            { it.intensity },
            { it.hcId },
        ),
    )

    /** `{ date: { entries, totals } }` for every day with rows or a non-empty aggregate. */
    fun dayPayloads(
        rows: List<ActivityEntry>,
        dayEntries: List<DayEntry>,
        zone: TimeZone = TimeZone.getDefault(),
    ): Map<String, Map<String, Any>> {
        val rowsByDay = rows.groupBy { CloudKeys.day(it.startTime, zone) }
        val totalsByDay = dayEntries.associateBy { CloudKeys.day(it.startTime, zone) }
        val out = sortedMapOf<String, Map<String, Any>>()
        for (date in rowsByDay.keys + totalsByDay.keys) {
            val payload = compact(
                "entries" to rowsByDay[date]?.let { dayRows -> entryKeys(dayRows).mapValues { (_, a) -> entryPayload(a, zone) } },
                "totals" to totalsByDay[date]?.let(::totalsPayload),
            )
            if (payload.isNotEmpty()) out[date] = payload
        }
        return out
    }

    class CloudDay(val date: String, val rows: List<ActivityEntry>, val totals: DayEntry?)

    fun parseDay(date: String, v: Any?, zone: TimeZone = TimeZone.getDefault()): CloudDay {
        val m = map(v)
        val rows = map(m?.get("entries"))?.values?.mapNotNull(::parseEntry).orEmpty()
        val totals = CloudKeys.dayStart(date, zone)?.let { parseTotals(m?.get("totals"), it) }
        return CloudDay(date, rows, totals)
    }
}
