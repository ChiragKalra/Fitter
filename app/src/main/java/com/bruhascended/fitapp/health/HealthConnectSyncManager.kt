package com.bruhascended.fitapp.health

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.datastore.preferences.core.Preferences
import com.bruhascended.fitapp.cloud.journal.FoodDedupe
import com.bruhascended.fitapp.repository.ActivityEntryRepository
import com.bruhascended.fitapp.repository.FoodEntryRepository
import com.bruhascended.fitapp.repository.PreferencesKeys
import com.bruhascended.fitapp.repository.PreferencesRepository
import com.bruhascended.fitapp.repository.WeightEntryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean

class HealthConnectSyncManager(
    private val context: Context,
    /** Set for user-initiated syncs (Settings, permission grant), which must never be throttled. */
    private val forceFullResync: Boolean = false,
) {
    private val TAG = "HCSyncManager"
    private val preferencesRepository = PreferencesRepository(context)
    private val activityRepo = ActivityEntryRepository(context)
    private val foodRepo = FoodEntryRepository(context.applicationContext as Application)
    private val weightRepo = WeightEntryRepository(context)
    private var status: HealthConnectSyncStatus? = null

    private fun note(text: String) {
        status?.note(text)
    }

    suspend fun sync(client: HealthConnectClient) = withContext(Dispatchers.IO) {
        // MainActivity kicks off a sync from both onCreate and onResume, so two can be in flight
        // at once. Without this they each read the pre-sync throttle timestamp, both decide a full
        // resync is due, and duplicate every push. Skipping outright (rather than queueing) is
        // right: a run that is already underway will pick up the same changes.
        if (!syncInFlight.compareAndSet(false, true)) {
            Log.i(TAG, "Sync already in progress, skipping this request")
            return@withContext
        }
        val status = HealthConnectSyncStatus(context)
        this@HealthConnectSyncManager.status = status
        try {
            // Each stage runs on its own: before, a failing activity import skipped the rest.
            status.stage("permissions") { logPermissions(client) }
            status.stage("activity") { syncActivity(client) }
            status.stage("nutrition") { syncNutrition(client) }
            status.stage("weight") { syncWeight(client) }
            status.stage("exportRepair") { repairExportsOnce(client) }
            status.stage("weightExport") {
                HealthConnectWeightSync.exportWeights(client, context.packageName, weightRepo.loadAllSync())
            }
            status.stage("nutritionExport") { pushLocalNutritionExports(client) }
        } finally {
            status.write()
            syncInFlight.set(false)
        }
    }

    /**
     * A changes token, or null when there is none. Health Connect has returned an EMPTY next token
     * (seen after a factory-reset restore). Saved, it was read back as a real token: every sync
     * asked for changes since "", got none, and the activity journal stopped updating for 11 days
     * without an error. A blank token is treated as missing, so the next sync does a full import.
     */
    private fun savedToken(key: Preferences.Key<String>): String? =
        preferencesRepository.getPreference(key)?.takeIf { it.isNotBlank() }

    private fun saveToken(key: Preferences.Key<String>, token: String?) {
        if (token.isNullOrBlank()) {
            note("Health Connect returned a blank changes token; dropped")
            preferencesRepository.removePreference(key)
        } else {
            preferencesRepository.updatePreference(key, token)
        }
    }

    private suspend fun logPermissions(client: HealthConnectClient) {
        val granted = client.permissionController.getGrantedPermissions()
        val missingRead = HealthConnectPermissions.readPermissions - granted
        Log.i(
            TAG,
            "HC permissions readGranted=${missingRead.isEmpty()} missingRead=$missingRead " +
                "writeNutritionGranted=${HealthConnectPermissions.writePermissions.all { it in granted }}"
        )
    }

    /**
     * Keeps the last [EXPORT_WINDOW_DAYS] of meals logged in Fitter in Health Connect, once each.
     * Unchanged meals are not rewritten, so a sync with nothing new writes nothing.
     */
    private suspend fun pushLocalNutritionExports(client: HealthConnectClient) {
        if (!HealthConnectNutritionExport.hasWriteNutrition(client)) return
        val now = Instant.now()
        val from = now.minus(EXPORT_WINDOW_DAYS, ChronoUnit.DAYS)
        val to = now.plus(2, ChronoUnit.DAYS)
        // A day of margin before the window, so an entry right at its edge still claims its record.
        val rows = foodRepo.loadFoodEntriesRangeSync(
            Date(from.minus(1, ChronoUnit.DAYS).toEpochMilli()),
            Date(to.toEpochMilli()),
        )
        val report = HealthConnectNutritionExport.reconcileExports(
            client = client,
            preferencesRepository = preferencesRepository,
            entries = rows,
            from = from,
            to = to,
            ownPackage = context.packageName,
            phoneReferencedIds = rows.mapNotNullTo(HashSet()) { it.entry.hcId },
        ) ?: return
        Log.i(TAG, "Nutrition export: $report")
    }

    /**
     * One pass over ALL of Fitter's own records in Health Connect, not just the export window,
     * to clear out what the old exporter left: up to 20 copies of every meal, none with a client
     * record id. Each meal in the journal that Health Connect holds ends up with exactly one
     * record; a meal only Health Connect still has keeps one copy. Older meals Health Connect never
     * had are not added. Manual workouts get the same treatment. Retried on every
     * sync until it completes without a failure.
     */
    private suspend fun repairExportsOnce(client: HealthConnectClient) {
        val done = preferencesRepository.getPreference(PreferencesKeys.HC_EXPORT_REPAIR) ?: 0
        if (done >= EXPORT_REPAIR_CURRENT) return
        if (!HealthConnectNutritionExport.hasWriteNutrition(client)) return

        val from = Instant.EPOCH
        val to = Instant.now().plus(2, ChronoUnit.DAYS)
        val own = context.packageName
        val entries = foodRepo.loadAllFoodEntriesSync()
        val (ownEntries, imported) = entries.partition { it.entry.hcId == null }
        val journalCopies = ownEntries
            .groupingBy { FoodDedupe.fitterKey(it.food, it.entry) }
            .eachCount()
            .values.sumOf { it - 1 }
        Log.i(
            TAG,
            "Export repair: journal has ${ownEntries.size} Fitter meal(s) " +
                "($journalCopies identical repeat(s), left as logged) and ${imported.size} imported row(s)",
        )

        val (beforeTotal, beforeLegacy) = HealthConnectNutritionExport.countOwnRecords(client, own, from, to)
        // Deleting from Health Connect can't be undone, so nothing is deleted without a copy.
        val backup = runCatching {
            HealthConnectNutritionExport.backupOwnRecords(
                client, own, from, to,
                // App-private and outside Android backup; `adb shell run-as` can still pull it.
                File(context.noBackupFilesDir, "hc_repair_backups"),
            )
        }.getOrElse {
            Log.w(TAG, "Export repair skipped: couldn't back up Fitter's nutrition records", it)
            return
        }
        Log.i(TAG, "Export repair: backed up ${backup.second} record(s) to ${backup.first}")

        val nutrition = HealthConnectNutritionExport.reconcileExports(
            client = client,
            preferencesRepository = preferencesRepository,
            entries = entries,
            from = from,
            to = to,
            ownPackage = own,
            phoneReferencedIds = imported.mapNotNullTo(HashSet()) { it.entry.hcId },
            // Fitter only ever keeps the export window in Health Connect. Older meals are rewritten
            // only where an old copy is being replaced, never added fresh.
            writeFrom = Instant.now().minus(EXPORT_WINDOW_DAYS, ChronoUnit.DAYS),
            adoptCopies = true,
        ) ?: return
        val (afterTotal, afterLegacy) = HealthConnectNutritionExport.countOwnRecords(client, own, from, to)
        Log.i(
            TAG,
            "Export repair, nutrition: Fitter records $beforeTotal ($beforeLegacy without client id) -> " +
                "$afterTotal ($afterLegacy without client id); $nutrition",
        )

        val activity = HealthConnectActivityExport.repairLegacyExports(
            client = client,
            prefs = preferencesRepository,
            manualRows = activityRepo.loadManualEntriesSync(),
            ownPackage = own,
        )
        Log.i(TAG, "Export repair, activity: $activity")

        if (nutrition.failures == 0 && nutrition.copiesDeferred == 0 && activity.failures == 0) {
            preferencesRepository.updatePreference(PreferencesKeys.HC_EXPORT_REPAIR, EXPORT_REPAIR_CURRENT)
        }
    }

    /**
     * A full activity re-import is only worth doing every [FULL_RESYNC_INTERVAL_MILLIS]. The first
     * sync of an install has no token and must run regardless.
     */
    private fun isFullResyncDue(): Boolean {
        if (forceFullResync) return true
        val last = preferencesRepository.getPreference(PreferencesKeys.LAST_ACTIVITY_SYNC_TIME) as? Long
            ?: return true
        val elapsed = System.currentTimeMillis() - last
        // A clock rollback would otherwise wedge this closed until the clock caught up.
        return elapsed !in 0 until FULL_RESYNC_INTERVAL_MILLIS
    }

    private fun markFullResyncCompleted() {
        preferencesRepository.updatePreference(
            PreferencesKeys.LAST_ACTIVITY_SYNC_TIME,
            System.currentTimeMillis(),
        )
    }

    private suspend fun syncActivity(client: HealthConnectClient) {
        ensureActivityImporterSchemaBump()
        val savedToken = savedToken(PreferencesKeys.HC_CHANGES_TOKEN_ACTIVITY)
        if (savedToken == null) {
            Log.i(TAG, "No activity token found, performing full sync")
            note("no token: full import")
            activityRepo.replaceFromHealthConnect(client)
            markFullResyncCompleted()
            val newToken = client.getChangesToken(ChangesTokenRequest(ACTIVITY_RECORD_TYPES))
            saveToken(PreferencesKeys.HC_CHANGES_TOKEN_ACTIVITY, newToken)
        } else {
            try {
                var nextToken = savedToken.toString()
                var hasMore = true
                while (hasMore) {
                    val response = client.getChanges(nextToken)
                    var needsFullActivityResync = false
                    for (change in response.changes) {
                        when (change) {
                            is UpsertionChange -> {
                                if (change.record.metadata.dataOrigin.packageName != context.packageName) {
                                    when (val record = change.record) {
                                        is ExerciseSessionRecord,
                                        is ActiveCaloriesBurnedRecord,
                                        is TotalCaloriesBurnedRecord,
                                        is StepsRecord,
                                        is DistanceRecord,
                                        -> needsFullActivityResync = true
                                    }
                                }
                            }
                            is DeletionChange -> needsFullActivityResync = true
                        }
                    }
                    nextToken = response.nextChangesToken
                    hasMore = response.hasMore
                    if (needsFullActivityResync) {
                        // A full resync wipes and re-imports 120 days. The phone's own step
                        // counter writes continuously, so without this nearly every resume —
                        // screen-on, notification tap, return from any child screen — takes
                        // this path. Deferring deliberately leaves the saved token untouched,
                        // so the same changes are re-reported and applied on the next run
                        // rather than being dropped.
                        if (!isFullResyncDue()) {
                            note("changes seen, full import throttled")
                            Log.i(TAG, "Activity resync due but throttled; token left unadvanced")
                            return
                        }
                        Log.i(TAG, "Activity aggregate record changed, performing full activity resync")
                        note("changes seen: full import")
                        activityRepo.replaceFromHealthConnect(client)
                        markFullResyncCompleted()
                        val newToken = client.getChangesToken(ChangesTokenRequest(ACTIVITY_RECORD_TYPES))
                        saveToken(PreferencesKeys.HC_CHANGES_TOKEN_ACTIVITY, newToken)
                        return
                    }
                }
                saveToken(PreferencesKeys.HC_CHANGES_TOKEN_ACTIVITY, nextToken)
                note("no activity changes")
            } catch (e: Exception) {
                Log.w(TAG, "Activity token expired or invalid, performing full sync: ${e.message}")
                note("token rejected (${e.javaClass.simpleName}: ${e.message}): full import")
                activityRepo.replaceFromHealthConnect(client)
                markFullResyncCompleted()
                val newToken = client.getChangesToken(ChangesTokenRequest(ACTIVITY_RECORD_TYPES))
                saveToken(PreferencesKeys.HC_CHANGES_TOKEN_ACTIVITY, newToken)
            }
        }
    }

    private suspend fun syncNutrition(client: HealthConnectClient) {
        ensureNutritionImporterSchemaBump()
        val savedToken = savedToken(PreferencesKeys.HC_CHANGES_TOKEN_NUTRITION)
        if (savedToken == null) {
            Log.i(TAG, "No nutrition token found, performing full sync")
            foodRepo.reconcileJournalWithHealthConnect(client)
            val newToken = client.getChangesToken(ChangesTokenRequest(setOf(NutritionRecord::class)))
            saveToken(PreferencesKeys.HC_CHANGES_TOKEN_NUTRITION, newToken)
        } else {
            try {
                var nextToken = savedToken.toString()
                var hasMore = true
                while (hasMore) {
                    val response = client.getChanges(nextToken)
                    for (change in response.changes) {
                        when (change) {
                            is UpsertionChange -> {
                                if (change.record is NutritionRecord && change.record.metadata.dataOrigin.packageName != context.packageName) {
                                    val pair = HealthConnectNutritionSync.mapSingleNutrition(change.record as NutritionRecord)
                                    foodRepo.upsertFromHcRecord(pair.first, pair.second)
                                }
                            }
                            is DeletionChange -> {
                                foodRepo.deleteByHcId(change.recordId)
                            }
                        }
                    }
                    nextToken = response.nextChangesToken
                    hasMore = response.hasMore
                }
                saveToken(PreferencesKeys.HC_CHANGES_TOKEN_NUTRITION, nextToken)
            } catch (e: Exception) {
                Log.w(TAG, "Nutrition token expired or invalid, performing full sync: ${e.message}")
                foodRepo.reconcileJournalWithHealthConnect(client)
                val newToken = client.getChangesToken(ChangesTokenRequest(setOf(NutritionRecord::class)))
                saveToken(PreferencesKeys.HC_CHANGES_TOKEN_NUTRITION, newToken)
            }
        }
    }

    /**
     * When nutrition import semantics change, drop the HC changes token once so history is
     * re-read via a full [FoodEntryRepository.reconcileJournalWithHealthConnect] on the next sync.
     */
    private fun ensureNutritionImporterSchemaBump() {
        val raw = preferencesRepository.getPreference(PreferencesKeys.HC_NUTRITION_IMPORT_SCHEMA)
        val current = raw as? Int ?: 0
        if (current >= NUTRITION_IMPORT_SCHEMA_CURRENT) return
        Log.i(TAG, "HC nutrition import schema ${current}->$NUTRITION_IMPORT_SCHEMA_CURRENT — full nutrition resync")
        preferencesRepository.removePreference(PreferencesKeys.HC_CHANGES_TOKEN_NUTRITION)
        preferencesRepository.updatePreference(
            PreferencesKeys.HC_NUTRITION_IMPORT_SCHEMA,
            NUTRITION_IMPORT_SCHEMA_CURRENT,
        )
    }

    /**
     * The activity importer stores Health Connect's deduped daily aggregates. Older builds summed
     * raw step/distance/calorie records from every origin, which double-counted overlapping sources.
     */
    private fun ensureActivityImporterSchemaBump() {
        val raw = preferencesRepository.getPreference(PreferencesKeys.HC_ACTIVITY_IMPORT_SCHEMA)
        val current = raw as? Int ?: 0
        if (current >= ACTIVITY_IMPORT_SCHEMA_CURRENT) return
        Log.i(TAG, "HC activity import schema ${current}->$ACTIVITY_IMPORT_SCHEMA_CURRENT - full activity resync")
        preferencesRepository.removePreference(PreferencesKeys.HC_CHANGES_TOKEN_ACTIVITY)
        preferencesRepository.updatePreference(
            PreferencesKeys.HC_ACTIVITY_IMPORT_SCHEMA,
            ACTIVITY_IMPORT_SCHEMA_CURRENT,
        )
    }

    private suspend fun syncWeight(client: HealthConnectClient) {
        val fullDone = (preferencesRepository.getPreference(PreferencesKeys.HC_WEIGHT_FULL_IMPORT) ?: 0) >= 2
        val savedToken = if (fullDone) savedToken(PreferencesKeys.HC_CHANGES_TOKEN_WEIGHT) else null
        if (savedToken == null) {
            preferencesRepository.updatePreference(PreferencesKeys.HC_WEIGHT_FULL_IMPORT, 2)
            Log.i(TAG, "No weight token found, performing full sync")
            weightRepo.replaceFromHealthConnect(client)
            val newToken = client.getChangesToken(ChangesTokenRequest(setOf(WeightRecord::class)))
            saveToken(PreferencesKeys.HC_CHANGES_TOKEN_WEIGHT, newToken)
        } else {
            try {
                var nextToken = savedToken.toString()
                var hasMore = true
                while (hasMore) {
                    val response = client.getChanges(nextToken)
                    for (change in response.changes) {
                        when (change) {
                            is UpsertionChange -> {
                                if (change.record is WeightRecord && change.record.metadata.dataOrigin.packageName != context.packageName) {
                                    val entry = HealthConnectWeightSync.mapSingleWeight(change.record as WeightRecord)
                                    weightRepo.upsertFromHcRecord(entry)
                                }
                            }
                            is DeletionChange -> {
                                weightRepo.deleteByHcId(change.recordId)
                            }
                        }
                    }
                    nextToken = response.nextChangesToken
                    hasMore = response.hasMore
                }
                saveToken(PreferencesKeys.HC_CHANGES_TOKEN_WEIGHT, nextToken)
            } catch (e: Exception) {
                Log.w(TAG, "Weight token expired or invalid, performing full sync: ${e.message}")
                weightRepo.replaceFromHealthConnect(client)
                val newToken = client.getChangesToken(ChangesTokenRequest(setOf(WeightRecord::class)))
                saveToken(PreferencesKeys.HC_CHANGES_TOKEN_WEIGHT, newToken)
            }
        }
    }

    private companion object {
        /** Process-wide: callers construct their own manager, so this cannot be an instance field. */
        private val syncInFlight = AtomicBoolean(false)

        private val ACTIVITY_RECORD_TYPES = setOf(
            ActiveCaloriesBurnedRecord::class,
            TotalCaloriesBurnedRecord::class,
            StepsRecord::class,
            DistanceRecord::class,
            ExerciseSessionRecord::class,
        )

        /**
         * Minimum gap between full activity re-imports. Short enough that a workout logged in
         * another app still lands within a few minutes, long enough that rapid resume churn
         * (screen-on, notification tap, returning from a child screen) collapses into one.
         */
        private const val FULL_RESYNC_INTERVAL_MILLIS = 5 * 60 * 1000L

        /** Bumped when importer must wipe [PreferencesKeys.HC_CHANGES_TOKEN_ACTIVITY]. */
        private const val ACTIVITY_IMPORT_SCHEMA_CURRENT = 10

        /**
         * Bumped when importer must wipe [PreferencesKeys.HC_CHANGES_TOKEN_NUTRITION].
         * 4: the full import reconciles instead of wiping the journal and no longer imports
         * Fitter's own records. One full pass also drops imported rows whose record is gone.
         */
        private const val NUTRITION_IMPORT_SCHEMA_CURRENT = 4

        /** How far back meals logged in Fitter are kept in Health Connect on every sync. */
        private const val EXPORT_WINDOW_DAYS = 30L

        /** Bumped to run [repairExportsOnce] again. */
        private const val EXPORT_REPAIR_CURRENT = 1
    }
}
