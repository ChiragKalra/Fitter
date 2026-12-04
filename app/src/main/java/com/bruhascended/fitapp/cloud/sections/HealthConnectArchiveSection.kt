package com.bruhascended.fitapp.cloud.sections

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import com.bruhascended.fitapp.cloud.CloudKeys
import com.bruhascended.fitapp.cloud.CloudSync
import com.bruhascended.fitapp.cloud.CloudSyncState
import com.bruhascended.fitapp.cloud.DayBatch
import com.bruhascended.fitapp.cloud.DaySection
import com.bruhascended.fitapp.cloud.UploadAware
import com.bruhascended.fitapp.coach.WeeklyCoach
import com.bruhascended.fitapp.health.HealthConnectPermissions
import com.bruhascended.fitapp.repository.coachRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.lang.reflect.Modifier
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.TreeMap
import kotlin.math.roundToLong
import kotlin.reflect.KClass

/**
 * The Health Connect archive at `days/{date}/hc`.
 *
 * - Exercise sessions, nutrition and weight are kept as FULL records.
 * - Steps, distance and calories become HOURLY totals, per source app and for Health Connect's own
 *   de-duplicated view. That's about 15 KB a day instead of the ~1,500 raw intervals (~680 KB) that
 *   an ordinary day produces (measured on this user's phone, 2026-09-26).
 *
 * The first upload for an account backfills [BACKFILL_DAYS]; afterwards each sync re-reads a
 * [ROLLING_DAYS] window, which catches watches and apps that sync late.
 *
 * Append-and-update only ([DayBatch.deleteMissing] = false): Health Connect can stop returning
 * older history to a new install, and treating that as deletion would erase the archive that a
 * reinstall relies on. For the same reason the oldest day of each window is not uploaded, since it
 * may sit on HC's read-history cutoff and come back partial.
 *
 * Restore is deliberately a no-op. Health Connect belongs to the apps that wrote into it (Garmin,
 * Hevy, Google Fit). Writing their records back as Fitter's would duplicate everything the moment
 * they re-sync. The archive stays readable in the cloud.
 */
internal object HealthConnectArchiveSection : DaySection, UploadAware {

    override val path = "hc"

    private const val TAG = "CloudHcArchive"
    private const val BACKFILL_DAYS = 120L
    private const val ROLLING_DAYS = 21L
    private const val SLICE_CHUNK_DAYS = 14L
    private const val PAGE_SIZE = 1000
    private const val FLAG_BACKFILLED = "hcBackfilled"

    /** RUNNING and RUNNING_TREADMILL: the only sessions whose distance and pace are archived. */
    private val RUN_TYPES = setOf(56, 57)

    /** Set while a backfill is in flight; committed by [onUploaded] once it has reached the cloud. */
    @Volatile
    private var pendingBackfillFor: String? = null

    override suspend fun collect(context: Context): DayBatch = withContext(Dispatchers.IO) {
        val uid = CloudSync.currentUid() ?: error("signed out")
        check(HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE) {
            "Health Connect unavailable"
        }
        val client = HealthConnectClient.getOrCreate(context)
        val granted = client.permissionController.getGrantedPermissions()
        check(granted.containsAll(HealthConnectPermissions.readPermissions)) {
            "Health Connect read permission missing"
        }

        val zone = ZoneId.systemDefault()
        val backfilled = CloudSyncState.get(context).flag(uid, FLAG_BACKFILLED) != null
        val windowDays = if (backfilled) ROLLING_DAYS else BACKFILL_DAYS
        pendingBackfillFor = if (backfilled) null else uid

        val today = LocalDate.now(zone)
        val firstDay = today.minusDays(windowDays - 1)
        val uploadFrom = firstDay.plusDays(1).toString()
        val start = firstDay.atStartOfDay(zone).toInstant()
        val end = Instant.now()
        val range = TimeRangeFilter.between(start, end)

        val days = TreeMap<String, MutableMap<String, Any>>()
        fun dayOf(key: String) = days.getOrPut(key) { LinkedHashMap() }
        fun child(day: MutableMap<String, Any>, name: String): MutableMap<String, Any> {
            @Suppress("UNCHECKED_CAST")
            return day.getOrPut(name) { LinkedHashMap<String, Any>() } as MutableMap<String, Any>
        }

        // ---- sessions ----
        // How the weekly Coach counted each workout, under the zones in force right now.
        val coach = context.coachRepository().let { repo ->
            val setup = WeeklyCoach.zoneSetup(repo.manualMaxHrBlocking(), repo.allSessionsBlocking())
            repo.sessionsInRangeBlocking(start.toEpochMilli(), end.toEpochMilli())
                .associate { it.hcId to WeeklyCoach.count(it, setup.zones) }
        }
        for (s in client.readAll(ExerciseSessionRecord::class, range)) {
            val startMs = s.startTime.toEpochMilli()
            val key = CloudKeys.day(startMs)
            val endMs = s.endTime.toEpochMilli()
            val distanceM = if (s.exerciseType in RUN_TYPES) runDistanceMetres(client, s) else null
            val pace = distanceM?.takeIf { it > 0 && endMs > startMs }
                ?.let { Math.round((endMs - startMs) / 1000.0 / (it / 1000.0)).toInt() }
            child(dayOf(key), "sessions")[CloudKeys.safe(s.metadata.id)] = compact(
                "start" to startMs,
                "end" to s.endTime.toEpochMilli(),
                "startIso" to CloudKeys.iso(startMs),
                "endIso" to CloudKeys.iso(s.endTime.toEpochMilli()),
                "durationMin" to round1((endMs - startMs) / 60_000.0),
                "exerciseType" to s.exerciseType,
                "type" to exerciseTypeName(s.exerciseType),
                "source" to s.metadata.dataOrigin.packageName,
                "title" to s.title,
                "notes" to s.notes,
                "recordingMethod" to recordingMethodName(s.metadata.recordingMethod),
                "distanceM" to distanceM?.let { round1(it) },
                "paceSecPerKm" to pace,
                "segments" to s.segments.map {
                    compact(
                        "start" to it.startTime.toEpochMilli(),
                        "end" to it.endTime.toEpochMilli(),
                        "segmentType" to it.segmentType,
                        "repetitions" to it.repetitions,
                    )
                }.ifEmpty { null },
                "laps" to s.laps.map {
                    compact(
                        "start" to it.startTime.toEpochMilli(),
                        "end" to it.endTime.toEpochMilli(),
                        "lengthM" to it.length?.inMeters?.let(::round1),
                    )
                }.ifEmpty { null },
                "coach" to coach[s.metadata.id]?.let(CoachRootSection::contribution),
            )
        }

        // ---- nutrition ----
        for (n in client.readAll(NutritionRecord::class, range)) {
            val t = n.startTime.toEpochMilli()
            child(dayOf(CloudKeys.day(t)), "nutrition")[CloudKeys.safe(n.metadata.id)] = compact(
                "time" to t,
                "iso" to CloudKeys.iso(t),
                "end" to n.endTime.toEpochMilli(),
                "name" to n.name,
                "mealType" to mealTypeName(n.mealType),
                "nutrients" to nutrients(n),
                "source" to n.metadata.dataOrigin.packageName,
            )
        }

        // ---- weight ----
        for (w in client.readAll(WeightRecord::class, range)) {
            val t = w.time.toEpochMilli()
            child(dayOf(CloudKeys.day(t)), "weight")[CloudKeys.safe(w.metadata.id)] = compact(
                "time" to t,
                "iso" to CloudKeys.iso(t),
                "kg" to round3(w.weight.inKilograms),
                "source" to w.metadata.dataOrigin.packageName,
            )
        }

        // ---- steps / distance / calories, hourly ----
        hourly(client, firstDay, today, zone) { dayKey, hour, source, bucket ->
            val day = dayOf(dayKey)
            val hourNode = child(child(day, "hourly"), "%02d".format(Locale.US, hour))
            if (source == null) {
                hourNode["all"] = bucket
            } else {
                child(hourNode, "bySource")[CloudKeys.safe(source)] = bucket
            }
            val totals = child(day, "totals")
            val target = if (source == null) child(totals, "all") else child(child(totals, "bySource"), CloudKeys.safe(source))
            for ((k, v) in bucket) target[k] = sum(target[k], v)
        }

        val byDate = days.filterKeys { it >= uploadFrom }.mapValues { (_, v) -> v as Any }
        Log.i(TAG, "archive window ${windowDays}d: ${byDate.size} day(s) with data")
        DayBatch(byDate, coveredFrom = uploadFrom, coveredTo = today.toString(), deleteMissing = false)
    }

    override fun onUploaded(context: Context) {
        val uid = pendingBackfillFor ?: return
        CloudSyncState.get(context).setFlag(uid, FLAG_BACKFILLED, System.currentTimeMillis())
        pendingBackfillFor = null
    }

    /** Health Connect is the source of truth for its own data; see the class KDoc. */
    override suspend fun restore(context: Context, byDate: Map<String, Any?>) = Unit

    // ---- hourly aggregation ----

    private val METRICS = setOf(
        StepsRecord.COUNT_TOTAL,
        DistanceRecord.DISTANCE_TOTAL,
        TotalCaloriesBurnedRecord.ENERGY_TOTAL,
        ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
    )

    /**
     * Hourly buckets through Health Connect's aggregation API rather than raw records: one request
     * per source per [SLICE_CHUNK_DAYS] instead of reading ~1,500 intervals a day.
     *
     * The unfiltered pass gives Health Connect's de-duplicated total ("all"): it resolves overlaps
     * between apps by the user's data-source priority, which makes it the best single "real" number.
     * The per-source passes keep each app's own account. Slices start at local midnight, so they
     * fall on local hours. Empty hours are skipped.
     */
    private suspend fun hourly(
        client: HealthConnectClient,
        firstDay: LocalDate,
        lastDay: LocalDate,
        zone: ZoneId,
        emit: (dayKey: String, hour: Int, source: String?, bucket: Map<String, Any>) -> Unit,
    ) {
        var chunkStart = firstDay
        while (!chunkStart.isAfter(lastDay)) {
            val chunkEnd = minOf(chunkStart.plusDays(SLICE_CHUNK_DAYS), lastDay.plusDays(1))
            val filter = TimeRangeFilter.between(
                chunkStart.atStartOfDay(zone).toInstant(),
                minOf(chunkEnd.atStartOfDay(zone).toInstant(), Instant.now()),
            )
            val merged = client.aggregateGroupByDuration(
                AggregateGroupByDurationRequest(METRICS, filter, Duration.ofHours(1))
            )
            val origins = merged.flatMap { it.result.dataOrigins }.toSet()
            merged.forEach { g -> bucketOf(g.result)?.let { emit(key(g.startTime, zone), hour(g.startTime, zone), null, it) } }
            for (origin in origins) {
                client.aggregateGroupByDuration(
                    AggregateGroupByDurationRequest(METRICS, filter, Duration.ofHours(1), setOf(origin))
                ).forEach { g ->
                    bucketOf(g.result)?.let {
                        emit(key(g.startTime, zone), hour(g.startTime, zone), origin.packageName, it)
                    }
                }
            }
            chunkStart = chunkEnd
        }
    }

    private fun bucketOf(r: androidx.health.connect.client.aggregate.AggregationResult): Map<String, Any>? {
        val b = compact(
            "steps" to r[StepsRecord.COUNT_TOTAL]?.takeIf { it > 0 },
            "distanceM" to r[DistanceRecord.DISTANCE_TOTAL]?.inMeters?.takeIf { it > 0.0 }?.let(::round1),
            "totalKcal" to r[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories?.takeIf { it > 0.0 }?.let(::round1),
            "activeKcal" to r[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories?.takeIf { it > 0.0 }?.let(::round1),
        )
        return b.ifEmpty { null }
    }

    private fun key(t: Instant, zone: ZoneId) = t.atZone(zone).toLocalDate().toString()
    private fun hour(t: Instant, zone: ZoneId) = t.atZone(zone).hour

    /**
     * A run's distance from its own app, falling back to Health Connect's de-duplicated total, which
     * never double-counts the Fit-mirrors-Garmin overlap the way summing raw records does.
     */
    private suspend fun runDistanceMetres(client: HealthConnectClient, s: ExerciseSessionRecord): Double? {
        val filter = TimeRangeFilter.between(s.startTime, s.endTime)
        suspend fun agg(origins: Set<DataOrigin>) = runCatching {
            client.aggregate(AggregateRequest(setOf(DistanceRecord.DISTANCE_TOTAL), filter, origins))[
                DistanceRecord.DISTANCE_TOTAL
            ]?.inMeters
        }.getOrNull()?.takeIf { it > 0.0 }
        return agg(setOf(s.metadata.dataOrigin)) ?: agg(emptySet())
    }

    // ---- record helpers ----

    /** Every nutrient Health Connect holds, by reflection so none is silently dropped (no R8 here). */
    private fun nutrients(n: NutritionRecord): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for (m in NutritionRecord::class.java.methods) {
            if (Modifier.isStatic(m.modifiers) || m.parameterCount != 0 || !m.name.startsWith("get")) continue
            val v = runCatching { m.invoke(n) }.getOrNull() ?: continue
            val name = m.name.removePrefix("get").replaceFirstChar { it.lowercaseChar() }
            when (v) {
                is Mass -> v.inGrams.takeIf { it > 0.0 }?.let { out["${name}G"] = round3(it) }
                is Energy -> v.inKilocalories.takeIf { it > 0.0 }?.let { out["${name}Kcal"] = round1(it) }
            }
        }
        return out
    }

    private val EXERCISE_TYPE_NAMES: Map<Int, String> by lazy {
        ExerciseSessionRecord::class.java.fields
            .filter { Modifier.isStatic(it.modifiers) && it.name.startsWith("EXERCISE_TYPE_") && it.type == Int::class.javaPrimitiveType }
            .associate { it.getInt(null) to it.name.removePrefix("EXERCISE_TYPE_").lowercase(Locale.US) }
    }

    private fun exerciseTypeName(t: Int) = EXERCISE_TYPE_NAMES[t] ?: "type_$t"

    private fun mealTypeName(t: Int) = when (t) {
        1 -> "breakfast"
        2 -> "lunch"
        3 -> "dinner"
        4 -> "snack"
        else -> "unknown"
    }

    private fun recordingMethodName(m: Int) = when (m) {
        Metadata.RECORDING_METHOD_ACTIVELY_RECORDED -> "active"
        Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED -> "automatic"
        Metadata.RECORDING_METHOD_MANUAL_ENTRY -> "manual"
        else -> "unknown"
    }

    private fun sum(a: Any?, b: Any): Any = when {
        a == null -> b
        a is Long && b is Long -> a + b
        else -> round1((a as Number).toDouble() + (b as Number).toDouble())
    }

    private fun round1(v: Double) = (v * 10.0).roundToLong() / 10.0
    private fun round3(v: Double) = (v * 1000.0).roundToLong() / 1000.0

    private suspend fun <T : Record> HealthConnectClient.readAll(type: KClass<T>, filter: TimeRangeFilter): List<T> {
        val out = mutableListOf<T>()
        var token: String? = null
        do {
            val resp = readRecords(ReadRecordsRequest(type, filter, pageSize = PAGE_SIZE, pageToken = token))
            out += resp.records
            token = resp.pageToken?.takeIf { it.isNotBlank() }
        } while (token != null)
        return out
    }
}
