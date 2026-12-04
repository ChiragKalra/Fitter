package com.bruhascended.fitapp.health

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Mass
import java.time.ZoneId
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.bruhascended.db.weight.entities.WeightEntry
import com.bruhascended.db.weight.types.WeightType
import java.time.Instant
import java.time.temporal.ChronoUnit

object HealthConnectWeightSync {

    private const val TAG = "HealthConnectWeight"

    suspend fun importWeights(client: HealthConnectClient, ownPackage: String): List<WeightEntry> {
        // Whole history, not the 120-day window used for meals/activity: weigh-ins are sparse.
        val end = Instant.now().plus(2, ChronoUnit.DAYS)
        val start = Instant.parse("2015-01-01T00:00:00Z")
        val range = TimeRangeFilter.between(start, end)
        // Skip Fitter's own exported records, otherwise they come back as duplicate imports.
        val records = mutableListOf<WeightRecord>()
        var pageToken: String? = null
        do {
            val resp = client.readRecords(
                ReadRecordsRequest(WeightRecord::class, timeRangeFilter = range, pageSize = 1000, pageToken = pageToken)
            )
            records += resp.records.filter { it.metadata.dataOrigin.packageName != ownPackage }
            pageToken = resp.pageToken
        } while (pageToken != null)
        val entries = records.map { r ->
            WeightEntry(
                weight = r.weight.inKilograms,
                type = WeightType.Kilogram,
                timeInMillis = r.time.toEpochMilli(),
                id = 0L,
                hcId = r.metadata.id,
            )
        }.sortedBy { it.timeInMillis }
        Log.i(TAG, "import ${entries.size} weight samples")
        return entries
    }

    fun mapSingleWeight(r: WeightRecord): WeightEntry {
        return WeightEntry(
            weight = r.weight.inKilograms,
            type = WeightType.Kilogram,
            timeInMillis = r.time.toEpochMilli(),
            id = 0L,
            hcId = r.metadata.id,
        )
    }

    private const val CLIENT_ID_PREFIX = "fitter_weight_"

    suspend fun hasWriteWeight(client: HealthConnectClient): Boolean =
        client.permissionController.getGrantedPermissions()
            .contains(HealthPermission.getWritePermission(WeightRecord::class))

    suspend fun exportNow(context: Context, entries: List<WeightEntry>): Int? {
        val appContext = context.applicationContext
        if (HealthConnectClient.getSdkStatus(appContext) != HealthConnectClient.SDK_AVAILABLE) return null
        return runCatching {
            exportWeights(
                HealthConnectClient.getOrCreate(appContext),
                appContext.packageName,
                entries,
            )
        }.onFailure { Log.w(TAG, "exportNow failed: ${it.message}") }.getOrNull()
    }

    /**
     * Makes Fitter's records in Health Connect match the manually logged weights ([entries] with
     * no hcId): writes any new or changed entry under a stable client record id (an upsert) and
     * deletes records whose entry no longer exists. Returns the number written, or null without
     * write permission.
     */
    suspend fun exportWeights(
        client: HealthConnectClient,
        ownPackage: String,
        entries: List<WeightEntry>,
    ): Int? {
        if (!hasWriteWeight(client)) return null
        val manual = entries.filter { it.hcId == null }
        val own = readOwnRecords(client, ownPackage)
        val existingByClientId = own.mapNotNull { r ->
            r.metadata.clientRecordId?.let { it to r }
        }.toMap()

        val version = System.currentTimeMillis()
        val toWrite = manual.mapNotNull { e ->
            val clientId = CLIENT_ID_PREFIX + e.id
            val at = Instant.ofEpochMilli(e.timeInMillis)
            val kg = e.weight * e.type.conversionRatio
            val existing = existingByClientId[clientId]
            val unchanged = existing != null &&
                existing.time == at &&
                kotlin.math.abs(existing.weight.inKilograms - kg) < 1e-4
            if (unchanged) {
                null
            } else {
                WeightRecord(
                    time = at,
                    zoneOffset = ZoneId.systemDefault().rules.getOffset(at),
                    weight = Mass.kilograms(kg),
                    metadata = Metadata.manualEntry(
                        clientRecordId = clientId,
                        clientRecordVersion = version,
                    ),
                )
            }
        }
        toWrite.chunked(100).forEach { client.insertRecords(it) }

        val wantedIds = manual.map { CLIENT_ID_PREFIX + it.id }.toSet()
        val stale = own.mapNotNull { it.metadata.clientRecordId }
            .filter { it.startsWith(CLIENT_ID_PREFIX) && it !in wantedIds }
        if (stale.isNotEmpty()) {
            client.deleteRecords(WeightRecord::class, emptyList(), stale)
        }
        Log.i(TAG, "exported ${toWrite.size} weight(s) (${manual.size} total), deleted ${stale.size} stale")
        return toWrite.size
    }

    private suspend fun readOwnRecords(
        client: HealthConnectClient,
        ownPackage: String,
    ): List<WeightRecord> {
        val out = mutableListOf<WeightRecord>()
        var pageToken: String? = null
        val range = TimeRangeFilter.between(
            Instant.parse("2015-01-01T00:00:00Z"),
            Instant.now().plus(2, ChronoUnit.DAYS),
        )
        do {
            val resp = client.readRecords(
                ReadRecordsRequest(
                    WeightRecord::class,
                    timeRangeFilter = range,
                    dataOriginFilter = setOf(DataOrigin(ownPackage)),
                    pageSize = 1000,
                    pageToken = pageToken,
                )
            )
            out += resp.records
            pageToken = resp.pageToken
        } while (pageToken != null)
        return out
    }
}
