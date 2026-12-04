package com.bruhascended.fitapp.cloud.journal

import android.content.Context
import android.util.Log
import com.bruhascended.db.score.DailyScoreDatabaseFactory
import com.bruhascended.db.weight.WeightEntryDatabaseFactory
import com.bruhascended.fitapp.cloud.CloudKeys
import com.bruhascended.fitapp.cloud.CloudSync
import com.bruhascended.fitapp.cloud.DayBatch
import com.bruhascended.fitapp.cloud.DaySection
import com.bruhascended.fitapp.cloud.RootSection
import com.bruhascended.fitapp.reminders.AutoRoutineScheduler
import com.bruhascended.fitapp.reminders.WeightReminderScheduler
import com.bruhascended.fitapp.repository.AutoRoutineRepository
import com.bruhascended.fitapp.repository.PreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Weight and body measurements, at `days/{date}/journal/weight` (schema in [WeightCodec]).
 *
 * Upload: every day with a weight. Deletions cover from the phone's earliest one onward.
 * [WeightTrimGuard] freezes the days a full Health Connect import has trimmed.
 *
 * Restore: merges with [WeightDedupe], Health Connect rows included. The importer's incremental
 * path upserts by hcId, and a full import deletes only HC rows (then re-reads 120 days), so
 * restored manual weights are permanent. Restored HC weights last until the next full weight
 * import, which runs only when this install has no valid weight changes token. Fitter never writes
 * weight to Health Connect.
 */
internal object WeightDaySection : DaySection {

    override val path = "journal/weight"

    private const val TAG = "CloudJournalWeight"

    override suspend fun collect(context: Context): DayBatch = withContext(Dispatchers.IO) {
        val uid = CloudSync.currentUid() ?: error("signed out")
        val rows = WeightEntryDatabaseFactory(context).build().entryManager().loadAllSync()
        val local = JournalLocalState.get(context)
        val verdict = WeightTrimGuard.evaluate(
            local.weightGuard(uid),
            rows.filter { it.hcId != null }.minOfOrNull { it.timeInMillis },
            System.currentTimeMillis(),
        )
        local.putWeightGuard(uid, verdict.state)
        val trustedFrom = verdict.state.trustedFrom
        if (verdict.trimDetected) Log.i(TAG, "Health Connect weights were trimmed locally; days before $trustedFrom stay as they are in the cloud")

        val bodyUnit = if (PreferencesRepository(context).readBodyMeasurementUnit() == PreferencesRepository.UNIT_CENTIMETERS) "cm" else "in"
        val all = WeightCodec.dayPayloads(rows, bodyUnit)
        val byDate = if (trustedFrom == null) all else all.filterKeys { it >= trustedFrom }
        DayBatch(byDate, coveredFrom = trustedFrom ?: all.keys.minOrNull() ?: JournalValues.today())
    }

    override suspend fun restore(context: Context, byDate: Map<String, Any?>): Unit = withContext(Dispatchers.IO) {
        val cloud = byDate.values.flatMap(WeightCodec::parseDay)
        val db = WeightEntryDatabaseFactory(context).build()
        var added = 0
        var earliestHc: Long? = null
        db.runInTransaction {
            val phone = db.entryManager().loadAllSync()
            val toInsert = WeightDedupe.plan(phone, cloud)
            if (toInsert.isNotEmpty()) db.entryManager().insertAll(toInsert.map { it.copy(id = 0L) })
            added = toInsert.size
            earliestHc = (phone + toInsert).filter { it.hcId != null }.minOfOrNull { it.timeInMillis }
        }
        CloudSync.currentUid()?.let { uid ->
            val local = JournalLocalState.get(context)
            local.putWeightGuard(uid, WeightTrimGuard.seeded(local.weightGuard(uid), earliestHc))
        }
        // The weight reminder is anchored on the latest weight, which may just have changed.
        if (added > 0) runCatching { WeightReminderScheduler.rescheduleAll(context) }
        Log.i(TAG, "restored ${cloud.size} cloud weights: $added added")
        Unit
    }
}

/**
 * The daily score, at `days/{date}/journal/score` (schema in [ScoreCodec]).
 *
 * Upload: every scored day, full coverage (nothing but the user touches scores).
 * Restore: adds days the phone hasn't scored; a day it has keeps the phone's score.
 */
internal object ScoreDaySection : DaySection {

    override val path = "journal/score"

    private const val TAG = "CloudJournalScore"

    override suspend fun collect(context: Context): DayBatch = withContext(Dispatchers.IO) {
        DayBatch(ScoreCodec.dayPayloads(DailyScoreDatabaseFactory(context).build().scoreDao().loadAllSync()))
    }

    override suspend fun restore(context: Context, byDate: Map<String, Any?>): Unit = withContext(Dispatchers.IO) {
        val cloud = byDate.mapNotNull { (date, v) -> ScoreCodec.parse(v, date)?.let { date to it } }.toMap()
        val db = DailyScoreDatabaseFactory(context).build()
        val dao = db.scoreDao()
        var added = 0
        db.runInTransaction {
            val phoneDates = dao.loadAllSync().mapTo(HashSet()) { CloudKeys.day(it.dateMillis) }
            val toInsert = ScoreDedupe.plan(phoneDates, cloud)
            toInsert.forEach { dao.insert(it.copy(id = 0L)) }
            added = toInsert.size
        }
        Log.i(TAG, "restored ${cloud.size} cloud scores: $added added")
        Unit
    }
}

/**
 * The auto-add food routines, at `routines` (schema in [RoutineCodec]).
 *
 * Upload: every routine with its items and schedule. The phone is the source of truth, so a routine
 * deleted on the phone is deleted in the cloud.
 * Restore: adds routines the phone lacks ([RoutineDedupe]) and schedules the enabled ones, since
 * alarms don't survive a reinstall and each is keyed by the new routine id.
 */
internal object RoutinesSection : RootSection {

    override val path = "routines"

    private const val TAG = "CloudJournalRoutines"

    override suspend fun collect(context: Context): Any? = withContext(Dispatchers.IO) {
        RoutineCodec.allPayload(AutoRoutineRepository(context).getAllRoutinesSync()).ifEmpty { null }
    }

    override suspend fun restore(context: Context, value: Any?): Unit = withContext(Dispatchers.IO) {
        val cloud = RoutineCodec.parseAll(value)
        if (cloud.isEmpty()) return@withContext
        val repo = AutoRoutineRepository(context)
        val toInsert = RoutineDedupe.plan(repo.getAllRoutinesSync().map { it.routine }, cloud)
        for ((routine, items) in toInsert) {
            val id = repo.insertRoutine(routine.copy(id = null), items.map { it.copy(id = null, routineId = 0L) })
            if (routine.isEnabled) {
                runCatching { AutoRoutineScheduler.scheduleNext(context, routine.copy(id = id)) }
                    .onFailure { Log.w(TAG, "couldn't schedule restored routine $id", it) }
            }
        }
        Log.i(TAG, "restored ${cloud.size} cloud routines: ${toInsert.size} added")
        Unit
    }
}
