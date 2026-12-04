package com.bruhascended.fitapp.coach

import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.bruhascended.db.coach.entities.CoachSession
import com.bruhascended.fitapp.health.HealthConnectPermissions
import java.time.Instant
import kotlin.reflect.KClass

/**
 * Reads exercise sessions and heart rate from Health Connect and turns them into [CoachSession]
 * rows through [SessionVolumeCalculator].
 *
 * Reads Health Connect directly rather than `activity_entry`, which keeps neither the originating
 * app nor anything about heart rate, and is rebuilt wholesale on every full resync.
 */
object CoachHealthReader {

    private const val TAG = "CoachHealthReader"
    private const val PAGE_SIZE = 1000

    suspend fun hasHeartRateAccess(client: HealthConnectClient): Boolean =
        HealthConnectPermissions.heartRatePermission in client.permissionController.getGrantedPermissions()

    /**
     * Every session that STARTS in `[fromMillis, toMillis)`, counted.
     *
     * Read one week at a time so a 12-week backfill never holds months of one-second heart-rate
     * samples in memory at once. Overlaps are resolved within each week; a session straddling
     * Sunday midnight is the only case that crosses, and it is credited to the week it started in.
     *
     * @param excludePackage Fitter's own package. Fitter exports manually added workouts, plus its
     *   own phantom 30-minute "Rowing" blocks, into Health Connect, and they must not count.
     */
    suspend fun read(
        client: HealthConnectClient,
        fromMillis: Long,
        toMillis: Long,
        excludePackage: String,
        withHeartRate: Boolean,
        nowMillis: Long,
    ): List<CoachSession> {
        val out = mutableListOf<CoachSession>()
        var chunkStart = fromMillis
        while (chunkStart < toMillis) {
            val chunkEnd = minOf(CoachTime.weekEnd(CoachTime.weekStart(chunkStart)), toMillis)
            out += readChunk(client, chunkStart, chunkEnd, excludePackage, withHeartRate, nowMillis)
            chunkStart = chunkEnd
        }
        return out
    }

    private suspend fun readChunk(
        client: HealthConnectClient,
        fromMillis: Long,
        toMillis: Long,
        excludePackage: String,
        withHeartRate: Boolean,
        nowMillis: Long,
    ): List<CoachSession> {
        val range = TimeRangeFilter.between(Instant.ofEpochMilli(fromMillis), Instant.ofEpochMilli(toMillis))
        val inputs = readAllPaged(client, ExerciseSessionRecord::class, range)
            .asSequence()
            .filter { it.metadata.dataOrigin.packageName != excludePackage }
            .filter { it.startTime.toEpochMilli() in fromMillis until toMillis }
            .filter { it.endTime.isAfter(it.startTime) }
            .map { s ->
                SessionInput(
                    id = s.metadata.id,
                    startMillis = s.startTime.toEpochMilli(),
                    endMillis = s.endTime.toEpochMilli(),
                    exerciseType = s.exerciseType,
                    sourcePackage = s.metadata.dataOrigin.packageName,
                    title = s.title?.takeIf { it.isNotBlank() },
                    activelyRecorded = s.metadata.recordingMethod != Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED,
                )
            }
            .toList()
        if (inputs.isEmpty()) return emptyList()

        val hr = if (withHeartRate && inputs.any { SessionVolumeCalculator.kindOf(it.exerciseType) == SessionKind.CARDIO }) {
            readHeartRate(client, inputs)
        } else {
            emptyMap()
        }

        return SessionVolumeCalculator.compute(inputs, hr).map { v -> v.toRow(nowMillis) }
    }

    /**
     * Heart-rate samples per source, kept only where a cardio session can use them. All-day
     * monitoring adds thousands of samples a day that no session covers.
     */
    private suspend fun readHeartRate(
        client: HealthConnectClient,
        inputs: List<SessionInput>,
    ): Map<String, List<HrSample>> {
        val cardio = inputs.filter { SessionVolumeCalculator.kindOf(it.exerciseType) == SessionKind.CARDIO }
        val from = cardio.minOf { it.startMillis } - SessionVolumeCalculator.MAX_SAMPLE_GAP_MILLIS
        val to = cardio.maxOf { it.endMillis }
        val windows = cardio.map { (it.startMillis - SessionVolumeCalculator.MAX_SAMPLE_GAP_MILLIS) to it.endMillis }
        val range = TimeRangeFilter.between(Instant.ofEpochMilli(from), Instant.ofEpochMilli(to))

        val out = HashMap<String, MutableList<HrSample>>()
        for (record in readAllPaged(client, HeartRateRecord::class, range)) {
            val pkg = record.metadata.dataOrigin.packageName
            for (sample in record.samples) {
                val t = sample.time.toEpochMilli()
                if (windows.none { (a, b) -> t in a until b }) continue
                out.getOrPut(pkg) { mutableListOf() } += HrSample(t, sample.beatsPerMinute.toInt())
            }
        }
        Log.i(TAG, "heart rate: ${out.mapValues { it.value.size }} sample(s) across ${cardio.size} cardio session(s)")
        return out
    }

    private fun SessionVolume.toRow(nowMillis: Long): CoachSession {
        val day = CoachTime.dayStart(input.startMillis)
        return CoachSession(
            hcId = input.id,
            startMillis = input.startMillis,
            endMillis = input.endMillis,
            dayMillis = day,
            weekStartMillis = CoachTime.weekStart(day),
            exerciseType = input.exerciseType,
            sourcePackage = input.sourcePackage,
            title = input.title,
            kind = kind.storageKey,
            countedMillis = countedMillis,
            overlapMillis = overlapMillis,
            hrHistogram = if (kind == SessionKind.CARDIO) histogram.serialize().ifEmpty { null } else null,
            noHrMillis = noHrMillis,
            hrSource = hrSource,
            evaluatedAtMillis = nowMillis,
        )
    }

    private suspend fun <T : Record> readAllPaged(
        client: HealthConnectClient,
        type: KClass<T>,
        filter: TimeRangeFilter,
    ): List<T> {
        val out = mutableListOf<T>()
        var pageToken: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = type,
                    timeRangeFilter = filter,
                    ascendingOrder = true,
                    pageSize = PAGE_SIZE,
                    pageToken = pageToken,
                )
            )
            out.addAll(response.records)
            pageToken = response.pageToken.takeUnless { it.isNullOrBlank() }
        } while (pageToken != null)
        return out
    }
}
