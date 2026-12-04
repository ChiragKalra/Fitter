package com.bruhascended.fitapp.health

import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.grams
import androidx.health.connect.client.units.kilocalories
import androidx.health.connect.client.units.meters
import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.fitapp.repository.PreferencesRepository
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.reflect.KClass

object HealthConnectActivityExport {

    private const val TAG = "HealthConnectActExport"

    private const val PAGE_SIZE = 1_000

    /** What one [repairLegacyExports] pass found and did. */
    data class LegacyRepairReport(
        /** Fitter-origin sessions in Health Connect with no clientRecordId. */
        val legacySessionsFound: Int = 0,
        /** Legacy sessions deleted after their local row was re-exported with a clientRecordId. */
        val adopted: Int = 0,
        /** Legacy calorie, steps and distance records deleted along with an adopted session. */
        val siblingRecordsDeleted: Int = 0,
        /** Legacy sessions with no local manual row to adopt them. Left in Health Connect. */
        val orphansKept: Int = 0,
        /**
         * Health Connect calls that failed: the reads, a row's re-export, or a delete. Whatever a
         * failed call would have replaced or deleted is left as it was.
         */
        val failures: Int = 0,
    )

    suspend fun activityClientRecordId(preferencesRepository: PreferencesRepository, entryDbId: Long): String =
        "${preferencesRepository.getOrCreateActivityExportClientSalt()}_activity_$entryDbId"

    suspend fun caloriesClientRecordId(preferencesRepository: PreferencesRepository, entryDbId: Long): String =
        "${preferencesRepository.getOrCreateActivityExportClientSalt()}_calories_$entryDbId"

    suspend fun stepsClientRecordId(preferencesRepository: PreferencesRepository, entryDbId: Long): String =
        "${preferencesRepository.getOrCreateActivityExportClientSalt()}_steps_$entryDbId"

    suspend fun distanceClientRecordId(preferencesRepository: PreferencesRepository, entryDbId: Long): String =
        "${preferencesRepository.getOrCreateActivityExportClientSalt()}_distance_$entryDbId"

    suspend fun hasWriteActivity(client: HealthConnectClient): Boolean =
        client.permissionController.getGrantedPermissions()
            .contains(HealthPermission.getWritePermission(ExerciseSessionRecord::class))

    /**
     * Deletes every Health Connect record exported for local row [entryDbId], by clientRecordId.
     * Records written before [upsertExportedActivityEntry] set a clientRecordId cannot be matched
     * this way; [repairLegacyExports] handles those.
     */
    suspend fun purgeClientActivityRecords(
        client: HealthConnectClient,
        preferencesRepository: PreferencesRepository,
        entryDbId: Long,
    ) {
        if (!hasWriteActivity(client)) return
        val activityKey = activityClientRecordId(preferencesRepository, entryDbId)
        val caloriesKey = caloriesClientRecordId(preferencesRepository, entryDbId)
        val stepsKey = stepsClientRecordId(preferencesRepository, entryDbId)
        val distanceKey = distanceClientRecordId(preferencesRepository, entryDbId)

        deleteByClientRecordId(client, ExerciseSessionRecord::class, activityKey, "activity")
        deleteByClientRecordId(client, ActiveCaloriesBurnedRecord::class, caloriesKey, "calories")
        deleteByClientRecordId(client, StepsRecord::class, stepsKey, "steps")
        deleteByClientRecordId(client, DistanceRecord::class, distanceKey, "distance")
    }

    /**
     * Writes a workout logged in Fitter to Health Connect: a session and its active calories, plus
     * steps and distance when the row has them.
     *
     * Every record carries a stable clientRecordId and a clientRecordVersion of the save time, so
     * exporting the same row again updates its records in place rather than adding copies. Nothing
     * is purged first. Only a sibling type this save no longer writes (steps or distance cleared by
     * an edit) is deleted, after the insert succeeds. Deleting on every save would log a
     * DeletionChange each time, and the sync manager answers any DeletionChange with a full
     * activity resync.
     *
     * @return true if the records were written, or if the row is not one Fitter exports (no Room
     * id yet, or imported from another app). false if the exercise write permission is missing or
     * the write failed.
     */
    suspend fun upsertExportedActivityEntry(
        client: HealthConnectClient,
        preferencesRepository: PreferencesRepository,
        activityEntry: ActivityEntry,
    ): Boolean {
        if (!hasWriteActivity(client)) return false
        val entryId = activityEntry.id ?: return true
        val hcId = activityEntry.hcId
        if (hcId != null && !hcId.startsWith(preferencesRepository.getOrCreateActivityExportClientSalt())) {
            // Sourced from external HC import, do not export back
            return true
        }

        val activityKey = activityClientRecordId(preferencesRepository, entryId)
        val caloriesKey = caloriesClientRecordId(preferencesRepository, entryId)
        val stepsKey = stepsClientRecordId(preferencesRepository, entryId)
        val distanceKey = distanceClientRecordId(preferencesRepository, entryId)
        // One version per save, so the whole set supersedes whatever the previous save wrote.
        val version = System.currentTimeMillis()

        // Null when this save writes no record of that type.
        val steps = activityEntry.steps?.takeIf { it > 0 }
        val distance = activityEntry.distance?.takeIf { it > 0.0 }

        val inserted = runCatching {
            val start = Instant.ofEpochMilli(activityEntry.startTime).truncatedTo(ChronoUnit.SECONDS)
            val duration = activityEntry.duration ?: 0L
            val end = start.plusMillis(duration)
            val offset = ZoneId.systemDefault().rules.getOffset(start)

            val exerciseType = mapActivityTypeToHealthConnect(activityEntry.activity)

            val notes = if (activityEntry.intensity != null) "Intensity: ${activityEntry.intensity}" else null

            val sessionRecord = ExerciseSessionRecord(
                startTime = start,
                startZoneOffset = offset,
                endTime = end,
                endZoneOffset = offset,
                exerciseType = exerciseType,
                title = activityEntry.activity.name,
                notes = notes,
                metadata = manualMetadata(activityKey, version)
            )

            val records = mutableListOf<Record>(sessionRecord)

            records += ActiveCaloriesBurnedRecord(
                startTime = start,
                startZoneOffset = offset,
                endTime = end,
                endZoneOffset = offset,
                energy = activityEntry.calories.toDouble().kilocalories,
                metadata = manualMetadata(caloriesKey, version)
            )

            if (steps != null) {
                records += StepsRecord(
                    startTime = start,
                    startZoneOffset = offset,
                    endTime = end,
                    endZoneOffset = offset,
                    count = steps.toLong(),
                    metadata = manualMetadata(stepsKey, version)
                )
            }

            if (distance != null) {
                records += DistanceRecord(
                    startTime = start,
                    startZoneOffset = offset,
                    endTime = end,
                    endZoneOffset = offset,
                    distance = (distance * 1000.0).meters,
                    metadata = manualMetadata(distanceKey, version)
                )
            }

            client.insertRecords(records)
            Log.i(TAG, "Successfully exported manual workout $entryId to Health Connect.")
        }.onFailure { Log.e(TAG, "upsert manual workout $entryId failed", it) }.isSuccess
        if (!inserted) return false

        if (steps == null) deleteByClientRecordId(client, StepsRecord::class, stepsKey, "steps")
        if (distance == null) deleteByClientRecordId(client, DistanceRecord::class, distanceKey, "distance")
        return true
    }

    /**
     * One-off cleanup for sessions exported before records carried a clientRecordId. Those could
     * never be matched by [purgeClientActivityRecords], so every edit left the old copy behind and
     * added a new one.
     *
     * Reads every Fitter-origin session with no clientRecordId. When its start second matches a
     * row of [manualRows] (logged in Fitter, saved, with a duration; see [LegacyExportMatch]),
     * that row is re-exported through [upsertExportedActivityEntry]. Only if that succeeds is the
     * legacy session deleted, along with the Fitter-origin, clientRecordId-less calorie, steps and
     * distance records spanning exactly its interval. Legacy sessions with no matching row are
     * left alone and counted as orphans. Needs the exercise write permission; without it nothing
     * is read and the report is all zeros.
     *
     * @param ownPackage Fitter's package name, the data origin its exports carry.
     */
    suspend fun repairLegacyExports(
        client: HealthConnectClient,
        prefs: PreferencesRepository,
        manualRows: List<ActivityEntry>,
        ownPackage: String,
    ): LegacyRepairReport {
        if (!hasWriteActivity(client)) {
            Log.i(TAG, "legacy repair skipped: exercise write permission missing")
            return LegacyRepairReport()
        }
        val own = setOf(DataOrigin(ownPackage))
        val range = TimeRangeFilter.between(Instant.EPOCH, Instant.now().plus(1, ChronoUnit.DAYS))

        // Everything is read before anything changes: a session must not be deleted while its
        // sibling records are unknown.
        val legacy = runCatching {
            LegacyRecords(
                sessions = client.readLegacyOwn(ExerciseSessionRecord::class, range, own),
                siblings = mapOf(
                    ActiveCaloriesBurnedRecord::class to
                        client.readLegacyOwn(ActiveCaloriesBurnedRecord::class, range, own)
                            .map { Sibling(it.metadata.id, it.startTime, it.endTime) },
                    StepsRecord::class to client.readLegacyOwn(StepsRecord::class, range, own)
                        .map { Sibling(it.metadata.id, it.startTime, it.endTime) },
                    DistanceRecord::class to client.readLegacyOwn(DistanceRecord::class, range, own)
                        .map { Sibling(it.metadata.id, it.startTime, it.endTime) },
                ),
            )
        }.getOrElse {
            Log.w(TAG, "legacy repair aborted: reading Fitter's records failed: ${it.message}")
            return LegacyRepairReport(failures = 1)
        }

        val rowsBySecond = LegacyExportMatch.rowsByStartSecond(manualRows)
        var adopted = 0
        var siblingsDeleted = 0
        var orphans = 0
        var failures = 0

        for ((second, sessions) in legacy.sessions.groupBy { it.startTime.epochSecond }) {
            val rows = rowsBySecond[second]
            if (rows.isNullOrEmpty()) {
                orphans += sessions.size
                continue
            }
            val failedExports = rows.count { !upsertExportedActivityEntry(client, prefs, it) }
            if (failedExports > 0) {
                failures += failedExports
                continue
            }
            val sessionsDeleted = runCatching {
                client.deleteRecords(ExerciseSessionRecord::class, sessions.map { it.metadata.id }, emptyList())
            }.onFailure {
                Log.w(TAG, "legacy repair: deleting session(s) at second $second failed: ${it.message}")
            }.isSuccess
            if (!sessionsDeleted) {
                failures++
                continue
            }
            adopted += sessions.size

            val intervals = sessions.mapTo(hashSetOf()) { it.startTime to it.endTime }
            for ((type, records) in legacy.siblings) {
                val ids = records.filter { (it.start to it.end) in intervals }.map { it.id }
                if (ids.isEmpty()) continue
                runCatching { client.deleteRecords(type, ids, emptyList()) }
                    .onSuccess { siblingsDeleted += ids.size }
                    .onFailure {
                        failures++
                        Log.w(TAG, "legacy repair: deleting ${ids.size} sibling(s) at second $second failed: ${it.message}")
                    }
            }
        }

        val report = LegacyRepairReport(
            legacySessionsFound = legacy.sessions.size,
            adopted = adopted,
            siblingRecordsDeleted = siblingsDeleted,
            orphansKept = orphans,
            failures = failures,
        )
        Log.i(
            TAG,
            "legacy repair: found=${report.legacySessionsFound} adopted=${report.adopted} " +
                "siblingsDeleted=${report.siblingRecordsDeleted} orphansKept=${report.orphansKept} " +
                "failures=${report.failures}"
        )
        return report
    }

    private class LegacyRecords(
        val sessions: List<ExerciseSessionRecord>,
        val siblings: Map<KClass<out Record>, List<Sibling>>,
    )

    /** A legacy calorie, steps or distance record, reduced to what matching and deleting need. */
    private data class Sibling(val id: String, val start: Instant, val end: Instant)

    /**
     * Metadata with a clientRecordId, which is what makes [HealthConnectClient.insertRecords] an
     * upsert. `Metadata.manualEntryWithId` sets the record id instead, which Health Connect
     * ignores on insert.
     */
    private fun manualMetadata(clientRecordId: String, version: Long): Metadata =
        Metadata.manualEntry(clientRecordId = clientRecordId, clientRecordVersion = version)

    private suspend fun deleteByClientRecordId(
        client: HealthConnectClient,
        type: KClass<out Record>,
        clientRecordId: String,
        label: String,
    ) {
        runCatching {
            client.deleteRecords(type, emptyList(), listOf(clientRecordId))
        }.onFailure { Log.w(TAG, "delete $label by clientRecordId failed: ${it.message}") }
    }

    /** Records of [type] from [origins] with no clientRecordId, across every page. */
    private suspend fun <T : Record> HealthConnectClient.readLegacyOwn(
        type: KClass<T>,
        filter: TimeRangeFilter,
        origins: Set<DataOrigin>,
    ): List<T> {
        val out = mutableListOf<T>()
        var pageToken: String? = null
        do {
            val response = readRecords(
                ReadRecordsRequest(
                    recordType = type,
                    timeRangeFilter = filter,
                    dataOriginFilter = origins,
                    ascendingOrder = true,
                    pageSize = PAGE_SIZE,
                    pageToken = pageToken,
                )
            )
            response.records.filterTo(out) { it.metadata.clientRecordId == null }
            pageToken = response.pageToken.takeUnless { it.isNullOrBlank() }
        } while (pageToken != null)
        return out
    }

    private fun mapActivityTypeToHealthConnect(type: com.bruhascended.db.activity.types.ActivityType): Int {
        return when (type) {
            com.bruhascended.db.activity.types.ActivityType.Walking -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
            com.bruhascended.db.activity.types.ActivityType.Running -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
            com.bruhascended.db.activity.types.ActivityType.Cycling -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
            com.bruhascended.db.activity.types.ActivityType.Weightlifting -> ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING
            com.bruhascended.db.activity.types.ActivityType.Rowing -> ExerciseSessionRecord.EXERCISE_TYPE_ROWING
            com.bruhascended.db.activity.types.ActivityType.Swimming -> ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL
            com.bruhascended.db.activity.types.ActivityType.Yoga -> ExerciseSessionRecord.EXERCISE_TYPE_YOGA
            com.bruhascended.db.activity.types.ActivityType.Pilates -> ExerciseSessionRecord.EXERCISE_TYPE_PILATES
            com.bruhascended.db.activity.types.ActivityType.CrossFit -> ExerciseSessionRecord.EXERCISE_TYPE_BOOT_CAMP
            com.bruhascended.db.activity.types.ActivityType.HighIntensityIntervalTraining -> ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING
            com.bruhascended.db.activity.types.ActivityType.Aerobics -> ExerciseSessionRecord.EXERCISE_TYPE_EXERCISE_CLASS
            com.bruhascended.db.activity.types.ActivityType.Dancing -> ExerciseSessionRecord.EXERCISE_TYPE_DANCING
            com.bruhascended.db.activity.types.ActivityType.Boxing -> ExerciseSessionRecord.EXERCISE_TYPE_BOXING
            com.bruhascended.db.activity.types.ActivityType.Kickboxing -> ExerciseSessionRecord.EXERCISE_TYPE_MARTIAL_ARTS
            com.bruhascended.db.activity.types.ActivityType.BasketBall -> ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL
            com.bruhascended.db.activity.types.ActivityType.Football -> ExerciseSessionRecord.EXERCISE_TYPE_FOOTBALL_AMERICAN
            com.bruhascended.db.activity.types.ActivityType.Tennis -> ExerciseSessionRecord.EXERCISE_TYPE_TENNIS
            com.bruhascended.db.activity.types.ActivityType.Badminton -> ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON
            com.bruhascended.db.activity.types.ActivityType.Hiking -> ExerciseSessionRecord.EXERCISE_TYPE_HIKING
            com.bruhascended.db.activity.types.ActivityType.StrengthTraining -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
            else -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        }
    }
}
