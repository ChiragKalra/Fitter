package com.bruhascended.fitapp.cloud.journal

import android.content.Context
import android.util.Log
import com.bruhascended.db.activity.ActivityEntryDatabaseFactory
import com.bruhascended.db.food.FoodEntryDatabaseFactory
import com.bruhascended.fitapp.cloud.CloudKeys
import com.bruhascended.fitapp.cloud.CloudSync
import com.bruhascended.fitapp.cloud.DayBatch
import com.bruhascended.fitapp.cloud.DaySection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.TimeZone

/**
 * Which days the phone's activity journal can vouch for.
 *
 * The old full resync wiped the activity journal and rebuilt Health Connect's last 120 days from an
 * instant, so the phone's earliest HC-derived row marked where that rebuild began: its day was
 * partial, and anything older was gone from the phone but not gone in fact. A resync now rebuilds
 * only its own window (from a local midnight) and keeps older rows, so that earliest row stays put
 * and the window only grows. It still starts the day after that row, which skips the partial day an
 * old import may have left. It is read from the data, not from LAST_ACTIVITY_SYNC_TIME, because
 * preferences can come back from Android backup onto an install that has never imported.
 */
internal object ActivityWindow {
    fun from(earliestImportedStart: Long?, zone: TimeZone = TimeZone.getDefault()): String? =
        earliestImportedStart?.let { JournalValues.addDays(CloudKeys.day(it, zone), 1, zone) }
}

/**
 * Every activity-journal row and the day aggregate, at `days/{date}/journal/activity` (schema in
 * [ActivityCodec]).
 *
 * Upload: once the phone holds a Health Connect import, only days inside [ActivityWindow] are sent
 * or deleted. Older cloud days are kept as they are. Before any import, every day is sent.
 *
 * Restore: writes through the DAOs, never through AddWorkoutActivity's export path, so nothing goes
 * to Health Connect. Workouts logged in Fitter are merged with [ActivityDedupe]. HC-derived rows are
 * restored only if this install holds no Health Connect import yet: otherwise the phone's own import
 * stands. Day aggregates are then updated with [ActivityDayTotals].
 */
internal object ActivityDaySection : DaySection {

    override val path = "journal/activity"

    private const val TAG = "CloudJournalActivity"

    override suspend fun collect(context: Context): DayBatch = withContext(Dispatchers.IO) {
        val db = ActivityEntryDatabaseFactory(context).build()
        val rows = db.entryManager().loadAllSync()
        val all = ActivityCodec.dayPayloads(rows, db.dayEntryManager().loadAllSync())
        val from = ActivityWindow.from(rows.filter { it.hcId != null }.minOfOrNull { it.startTime })
        val byDate = if (from == null) all else all.filterKeys { it >= from }
        DayBatch(byDate, coveredFrom = from ?: all.keys.minOrNull() ?: JournalValues.today())
    }

    override suspend fun restore(context: Context, byDate: Map<String, Any?>): Unit = withContext(Dispatchers.IO) {
        val cloudDays = byDate.map { (date, v) -> ActivityCodec.parseDay(date, v) }
        val cloudRows = cloudDays.flatMap { it.rows }
        val cloudByDayStart = cloudDays.associateBy { CloudKeys.dayStart(it.date) }
        val db = ActivityEntryDatabaseFactory(context).build()
        var added = 0
        var restoreDerived = false
        db.runInTransaction {
            val phone = db.entryManager().loadAllSync()
            restoreDerived = phone.none { it.hcId != null }
            val toInsert = ActivityDedupe.plan(phone, cloudRows, restoreDerived)
            val existing = db.dayEntryManager().loadAllSync().associateBy { it.startTime }
            if (toInsert.isNotEmpty()) db.entryManager().insertAll(toInsert.map { it.copy(id = null) })

            val inserted = ActivityDayTotals.identitySet(toInsert)
            for ((dayStart, dayInserted) in toInsert.groupBy { JournalValues.startOfDay(it.startTime) }) {
                val cloudDay = cloudByDayStart[dayStart]
                val wholeDay = cloudDay != null && cloudDay.rows.all {
                    it in inserted && JournalValues.startOfDay(it.startTime) == dayStart
                }
                val rowsAfter = db.entryManager().getTimeRangeSync(dayStart, JournalValues.nextDayStart(dayStart))
                db.dayEntryManager().insert(
                    ActivityDayTotals.merge(dayStart, existing[dayStart], rowsAfter, dayInserted, cloudDay?.totals, wholeDay)
                )
            }
            // A Health Connect day with an aggregate but no rows, on a phone that has none of its own.
            if (restoreDerived) {
                for (day in cloudDays) {
                    val totals = day.totals ?: continue
                    if (day.rows.isEmpty() && db.dayEntryManager().findByStartTime(totals.startTime) == null) {
                        db.dayEntryManager().insert(totals)
                    }
                }
            }
            added = toInsert.size
        }
        Log.i(TAG, "restored ${cloudRows.size} cloud rows: $added added (Health Connect rows ${if (restoreDerived) "included" else "skipped"})")
        Unit
    }
}

/**
 * The day aggregates, at `days/{date}/journal/totals`, for other apps' convenience:
 * ```
 * food      { kcal: Int, nutrientsG: { NutrientType name: grams } }   the food DayEntry
 * activity  { kcal: Double, durationMs: Long, distanceKm: Double, steps: Int }   the activity DayEntry
 * ```
 * Upload is limited to days both journals vouch for: from the later of [FoodWipeGuard]'s frozen
 * boundary and [ActivityWindow]. Restore is a no-op. The food aggregate is rebuilt by
 * [FoodDaySection]'s restore through `insertEntry`, and the activity aggregate by
 * [ActivityDaySection]'s restore from its own copy.
 */
internal object JournalTotalsSection : DaySection {

    override val path = "journal/totals"

    override suspend fun collect(context: Context): DayBatch = withContext(Dispatchers.IO) {
        val uid = CloudSync.currentUid() ?: error("signed out")
        val zone = TimeZone.getDefault()
        val foodDays = FoodEntryDatabaseFactory(context).build()
            .getDayEntriesInRangeSync(Date(Long.MIN_VALUE), Date(Long.MAX_VALUE))
            .associateBy { CloudKeys.day(it.day, zone) }
        val activityDb = ActivityEntryDatabaseFactory(context).build()
        val activityDays = activityDb.dayEntryManager().loadAllSync().associateBy { CloudKeys.day(it.startTime, zone) }

        val all = sortedMapOf<String, Any>()
        for (date in foodDays.keys + activityDays.keys) {
            val payload = JournalValues.compact(
                "food" to foodDays[date]?.let(FoodCodec::dayTotalsPayload),
                "activity" to activityDays[date]?.let(ActivityCodec::totalsPayload),
            )
            if (payload.isNotEmpty()) all[date] = payload
        }
        // FoodDaySection collects first, so its guard state is current for this upload.
        val from = JournalValues.laterDate(
            JournalLocalState.get(context).foodGuard(uid).trustedFrom,
            ActivityWindow.from(activityDb.entryManager().earliestImportedStartSync(), zone),
        )
        val byDate = if (from == null) all else all.filterKeys { it >= from }
        DayBatch(byDate, coveredFrom = from ?: all.keys.minOrNull() ?: JournalValues.today())
    }

    override suspend fun restore(context: Context, byDate: Map<String, Any?>) = Unit
}
