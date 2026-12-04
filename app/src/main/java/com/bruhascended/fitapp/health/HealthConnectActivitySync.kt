package com.bruhascended.fitapp.health

import android.content.Context
import android.util.Log
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.fitapp.repository.WeightEntryRepository
import com.bruhascended.fitapp.repository.PreferencesRepository
import com.bruhascended.fitapp.repository.PreferencesKeys
import com.bruhascended.fitapp.repository.FoodEntryRepository
import com.bruhascended.db.food.entities.DayEntry as FoodDayEntry
import java.util.Date
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.activity.entities.DayEntry
import com.bruhascended.db.activity.types.ActivityType
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.Period
import java.time.ZoneId
import kotlin.reflect.KClass

object HealthConnectActivitySync {

    private const val TAG = "HealthConnectActivity"

    data class ImportResult(
        val dayEntries: List<DayEntry>,
        val activityEntries: List<ActivityEntry>,
        /**
         * Local midnight the import window starts at, epoch ms. Health Connect was read from here
         * on only, so only local HC-derived data from here on may be replaced by this result.
         */
        val windowStartMillis: Long,
    )

    private data class DayAggregate(
        val calories: Float,
        val activeCalories: Float,
        val steps: Int,
        val distanceKm: Double,
    )

    private data class SessionSlice(
        val type: ActivityType,
        val start: Instant,
        val end: Instant,
        val hcId: String,
        val packageName: String,
    ) {
        val durationMillis: Long
            get() = Duration.between(start, end).toMillis().coerceAtLeast(0L)
    }

    /**
     * Reads the last [HealthConnectNutritionSync.DAYS_BACK] days of activity from Health Connect
     * into day aggregates and HC-derived journal rows.
     *
     * The window starts on a local midnight ([ImportResult.windowStartMillis]), so its oldest day
     * is read whole. Records Fitter wrote itself (origin [Context.getPackageName]) are dropped from
     * every read and from the day aggregates: they are exports of workouts logged in Fitter, which
     * already exist as local rows, and reading them back would echo each workout as an HC-derived
     * duplicate and count its calories, steps and distance twice.
     */
    suspend fun importActivity(client: HealthConnectClient, context: Context): ImportResult {
        val end = Instant.now()
        val zone = ZoneId.systemDefault()
        val start = ActivityImportMerge.windowStart(end, HealthConnectNutritionSync.DAYS_BACK, zone)
        val range = TimeRangeFilter.between(start, end)
        val ownPackage = context.packageName

        val weightRepo = WeightEntryRepository(context)
        val latestWeight = weightRepo.latestSync()
        val weightKg = latestWeight?.let { it.weight * it.type.conversionRatio } ?: 75.0

        val prefs = PreferencesRepository(context)
        val bmr = (prefs.getPreference(PreferencesKeys.PASSIVE_ENERGY_BMR) as? Long ?: 1600L).toFloat()
        val neet = (prefs.getPreference(PreferencesKeys.PASSIVE_ENERGY_NEET) as? Long ?: 100L).toFloat()

        val foodRepo = FoodEntryRepository(context.applicationContext as android.app.Application)
        val foodDays = foodRepo.loadFoodDayEntriesRangeSync(Date(start.toEpochMilli()), Date(end.toEpochMilli()))
        val foodDaysByDay = foodDays.associate {
            val f = it as FoodDayEntry
            f.day to f
        }

        val calorieRecords = client.readAllPaged(TotalCaloriesBurnedRecord::class, range)
            .excludingOrigin(ownPackage)
        val stepRecords = client.readAllPaged(StepsRecord::class, range).excludingOrigin(ownPackage)
        val distanceRecords = client.readAllPaged(DistanceRecord::class, range).excludingOrigin(ownPackage)
        val sessions = client.readAllPaged(ExerciseSessionRecord::class, range).excludingOrigin(ownPackage)
        val activeCalorieRecords = client.readAllPaged(ActiveCaloriesBurnedRecord::class, range)
            .excludingOrigin(ownPackage)

        Log.i(
            TAG,
            "read ${calorieRecords.size} calorie, ${stepRecords.size} step, " +
                "${distanceRecords.size} distance, ${sessions.size} session record(s), " +
                "${activeCalorieRecords.size} active calorie records, excluding origin $ownPackage, " +
                "from ${start.atZone(zone)}"
        )
        Log.i(
            TAG,
            "origins calories=${originCounts(calorieRecords)} steps=${originCounts(stepRecords)} " +
                "distance=${originCounts(distanceRecords)} sessions=${originCounts(sessions)}"
        )
        Log.i(
            TAG,
            "recording methods steps=${recordingMethodCounts(stepRecords)} " +
                "distance=${recordingMethodCounts(distanceRecords)} sessions=${recordingMethodCounts(sessions)}"
        )
        if (sessions.isEmpty()) {
            Log.w(
                TAG,
                "No ExerciseSessionRecord rows found. Activity Journal imports only real " +
                    "exercise/workout sessions; raw daily steps, distance, and calories are not " +
                    "converted into activity rows."
            )
        } else {
            sessions.take(10).forEach { s ->
                Log.i(
                    TAG,
                    "session sample id=${s.metadata.id} origin=${s.metadata.dataOrigin.packageName} " +
                        "type=${s.exerciseType} start=${s.startTime} end=${s.endTime} " +
                        "recordingMethod=${s.metadata.recordingMethod}"
                )
            }
        }

        val calByDay = mutableMapOf<Long, Float>()
        val stepsByDay = mutableMapOf<Long, Int>()
        val distByDay = mutableMapOf<Long, Double>()
        val sessionSlices = sessions.mapNotNull { session ->
            mapExerciseType(session.exerciseType)
                .takeUnless { it == ActivityType.Unknown || it == ActivityType.Still }
                ?.let { type -> splitSessionByDay(session, type, zone) }
        }.flatten()
        val durationByDay = sessionSlices.groupBy { startOfDayMillis(it.start, zone) }
            .mapValues { (_, slices) -> slices.sumOf { it.durationMillis } }

        for (r in calorieRecords) {
            val key = startOfDayMillis(r.startTime, zone)
            calByDay[key] = (calByDay[key] ?: 0f) + (r.energy?.inKilocalories?.toFloat() ?: 0f)
        }
        for (r in stepRecords) {
            val key = startOfDayMillis(r.startTime, zone)
            val c = r.count
            stepsByDay[key] = (stepsByDay[key] ?: 0) + c.toInt().coerceAtLeast(0)
        }
        for (r in distanceRecords) {
            val key = startOfDayMillis(r.startTime, zone)
            val km = (r.distance?.inMeters ?: 0.0) / 1000.0
            distByDay[key] = (distByDay[key] ?: 0.0) + km
        }
        val startLocal = start.atZone(zone).toLocalDate().atStartOfDay()
        val endLocal = end.atZone(zone).toLocalDate().plusDays(1).atStartOfDay()

        // Health Connect reads an empty origin filter as every origin, Fitter included. So the
        // aggregate is limited to the other apps actually seen above, and skipped when there are
        // none.
        val aggregateOrigins = ActivityImportMerge.foreignOrigins(
            listOf<List<Record>>(stepRecords, distanceRecords, calorieRecords, activeCalorieRecords, sessions)
                .flatten()
                .map { it.metadata.dataOrigin.packageName },
            ownPackage,
        )
        val periodResponse = if (aggregateOrigins.isEmpty()) {
            Log.i(TAG, "no activity records from other apps in window; day aggregates are zero")
            emptyList()
        } else {
            client.aggregateGroupByPeriod(
                AggregateGroupByPeriodRequest(
                    metrics = setOf(
                        TotalCaloriesBurnedRecord.ENERGY_TOTAL,
                        ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
                        StepsRecord.COUNT_TOTAL,
                        DistanceRecord.DISTANCE_TOTAL,
                    ),
                    timeRangeFilter = TimeRangeFilter.between(startLocal, endLocal),
                    timeRangeSlicer = Period.ofDays(1),
                    dataOriginFilter = aggregateOrigins.mapTo(mutableSetOf()) { DataOrigin(it) },
                )
            )
        }

        val aggregatesByDay = periodResponse.associate { group ->
            val k = group.startTime.atZone(zone).toInstant().toEpochMilli()
            val result = group.result
            k to DayAggregate(
                calories = result[TotalCaloriesBurnedRecord.ENERGY_TOTAL]
                    ?.inKilocalories
                    ?.toFloat()
                    ?: 0f,
                activeCalories = result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]
                    ?.inKilocalories
                    ?.toFloat()
                    ?: 0f,
                steps = (result[StepsRecord.COUNT_TOTAL] ?: 0L).toInt().coerceAtLeast(0),
                distanceKm = ((result[DistanceRecord.DISTANCE_TOTAL]?.inMeters ?: 0.0) / 1000.0)
                    .coerceAtLeast(0.0),
            )
        }

        val dayKeys = aggregatesByDay.keys + calByDay.keys + stepsByDay.keys + distByDay.keys +
            durationByDay.keys
        val rawDayEntries = dayKeys.map { k ->
            val aggregate = aggregatesByDay[k] ?: DayAggregate(0f, 0f, 0, 0.0)
            val calories = aggregate.calories
            val steps = aggregate.steps
            val distanceKm = aggregate.distanceKm

            val rawSteps = stepsByDay[k] ?: 0
            val rawDistance = distByDay[k] ?: 0.0
            val rawCalories = calByDay[k] ?: 0f
            if (
                rawSteps != steps ||
                rawDistance != distanceKm ||
                rawCalories != calories
            ) {
                Log.i(
                    TAG,
                    "day aggregate ${Instant.ofEpochMilli(k).atZone(zone).toLocalDate()} " +
                        "raw steps=$rawSteps distanceKm=$rawDistance calories=$rawCalories -> " +
                        "deduped steps=$steps distanceKm=$distanceKm " +
                        "calories=$calories"
                )
            }
            DayEntry(
                startTime = k,
                totalCalories = calories,
                totalDuration = durationByDay[k] ?: 0L,
                totalDistance = distanceKm,
                totalSteps = steps,
            )
        }.sortedBy { it.startTime }

        val sessionSlicesByDay = sessionSlices.groupBy { startOfDayMillis(it.start, zone) }
        val adjustedDayEntries = mutableListOf<DayEntry>()
        val activityEntries = buildList {
            for (day in rawDayEntries) {
                val daySessions = sessionSlicesByDay[day.startTime].orEmpty()
                val rawActiveCalories = aggregatesByDay[day.startTime]?.activeCalories ?: 0f
                val foodDay = foodDaysByDay[day.startTime]
                val tef = calculateMacroTEF(foodDay)
                val dayPassiveCalories = bmr + neet + tef
                val bmrPerMs = dayPassiveCalories / (24 * 60 * 60 * 1000f)

                var activeCaloriesInSessions = 0f
                val sessionDetailsForBreakdown = daySessions.map { slice ->
                    val activeEst = getActiveCaloriesForSlice(
                        slice,
                        calorieRecords,
                        activeCalorieRecords,
                        bmrPerMs,
                        weightKg
                    )
                    activeCaloriesInSessions += activeEst
                    DailyEnergyBreakdown.Session(slice.hcId, slice.durationMillis, activeEst)
                }

                var dayActiveCalories = if (rawActiveCalories > 0f) {
                    rawActiveCalories
                } else {
                    (day.totalCalories - dayPassiveCalories).coerceAtLeast(0f)
                }

                if (activeCaloriesInSessions > dayActiveCalories) {
                    dayActiveCalories = activeCaloriesInSessions
                }
                val dayTotalCalories = dayPassiveCalories + dayActiveCalories

                adjustedDayEntries.add(
                    day.copy(totalCalories = dayTotalCalories)
                )

                val breakdown = DailyEnergyBreakdown.allocate(
                    totalCalories = dayTotalCalories,
                    activeCalories = dayActiveCalories,
                    activeCaloriesInSessions = activeCaloriesInSessions,
                    sessions = sessionDetailsForBreakdown,
                )

                daySessions.forEach { slice ->
                    add(
                        ActivityEntry(
                            activity = slice.type,
                            calories = breakdown.caloriesBySessionId.getValue(slice.hcId),
                            startTime = slice.start.toEpochMilli(),
                            duration = slice.durationMillis,
                            distance = null,
                            steps = null,
                            hcId = slice.hcId,
                        )
                    )
                }
                if (breakdown.untrackedActiveCalories > 0) {
                    add(
                        ActivityEntry(
                            activity = ActivityType.ActiveEnergy,
                            calories = breakdown.untrackedActiveCalories,
                            startTime = day.startTime,
                            hcId = "fitter-active-energy:${day.startTime}",
                        )
                    )
                }
                if (breakdown.passiveCalories > 0) {
                    // Split passive calories into BMR+NEET and TEF proportionally
                    val bmrNeet = bmr + neet
                    val passiveTotal = bmrNeet + tef
                    val tefShare = if (passiveTotal > 0f) {
                        (breakdown.passiveCalories * (tef / passiveTotal)).toInt()
                    } else 0
                    val bmrNeetShare = breakdown.passiveCalories - tefShare

                    if (bmrNeetShare > 0) {
                        add(
                            ActivityEntry(
                                activity = ActivityType.PassiveEnergy,
                                calories = bmrNeetShare,
                                startTime = day.startTime,
                                hcId = "fitter-passive-energy:${day.startTime}",
                            )
                        )
                    }
                    if (tefShare > 0) {
                        add(
                            ActivityEntry(
                                activity = ActivityType.ThermicEffectOfFood,
                                calories = tefShare,
                                startTime = day.startTime,
                                hcId = "fitter-tef:${day.startTime}",
                            )
                        )
                    }
                }
            }
        }

        Log.i(TAG, "import ${adjustedDayEntries.size} day aggregates, ${activityEntries.size} sessions")
        return ImportResult(adjustedDayEntries, activityEntries, windowStartMillis = start.toEpochMilli())
    }

    private fun splitSessionByDay(
        session: ExerciseSessionRecord,
        type: ActivityType,
        zone: ZoneId,
    ): List<SessionSlice> {
        if (!session.endTime.isAfter(session.startTime)) return emptyList()

        val slices = mutableListOf<SessionSlice>()
        var sliceStart = session.startTime
        while (sliceStart.isBefore(session.endTime)) {
            val nextDayStart = sliceStart.atZone(zone).toLocalDate().plusDays(1)
                .atStartOfDay(zone)
                .toInstant()
            val sliceEnd = if (nextDayStart.isBefore(session.endTime)) nextDayStart else session.endTime
            slices += SessionSlice(
                type = type,
                start = sliceStart,
                end = sliceEnd,
                hcId = "${session.metadata.id}:${sliceStart.toEpochMilli()}",
                packageName = session.metadata.dataOrigin.packageName,
            )
            sliceStart = sliceEnd
        }
        return slices
    }

    private fun getMetValue(type: ActivityType): Double {
        return when (type) {
            ActivityType.StrengthTraining,
            ActivityType.Weightlifting,
            ActivityType.Calisthenics -> 5.0

            ActivityType.Running,
            ActivityType.RunningTreadMill,
            ActivityType.Jogging -> 10.0

            ActivityType.Walking,
            ActivityType.FitnessWalking,
            ActivityType.WalkingNordic,
            ActivityType.WalkingStroller,
            ActivityType.WalkingTreadMill -> 3.5

            ActivityType.Biking,
            ActivityType.BikingHand,
            ActivityType.BikingMountain,
            ActivityType.BikingRoad,
            ActivityType.BikingSpinning,
            ActivityType.BikingStationary,
            ActivityType.BikingUtility,
            ActivityType.Cycling -> 7.0

            ActivityType.Swimming -> 8.0

            ActivityType.Yoga,
            ActivityType.Pilates -> 2.5
            ActivityType.Meditation -> 1.0

            ActivityType.HighIntensityIntervalTraining,
            ActivityType.IntervalTraining,
            ActivityType.CircuitTraining,
            ActivityType.CrossFit -> 8.0

            ActivityType.Aerobics,
            ActivityType.Dancing,
            ActivityType.Zumba -> 6.0

            ActivityType.Boxing,
            ActivityType.Kickboxing,
            ActivityType.MixedMartialArts,
            ActivityType.MartialArts -> 8.0

            ActivityType.BasketBall,
            ActivityType.Football,
            ActivityType.HandBall,
            ActivityType.Hockey,
            ActivityType.Rugby,
            ActivityType.VolleyBall,
            ActivityType.WaterPolo,
            ActivityType.TeamSports -> 7.0

            ActivityType.Tennis,
            ActivityType.Badminton,
            ActivityType.Squash,
            ActivityType.RacquetBall -> 6.0

            ActivityType.Hiking -> 6.0
            ActivityType.RockClimbing -> 8.0

            ActivityType.Rowing,
            ActivityType.RowingMachine,
            ActivityType.ErgoMeter -> 6.0

            ActivityType.JumpRope -> 10.0

            ActivityType.Gardening,
            ActivityType.HouseWork -> 3.0

            else -> 5.0
        }
    }

    private fun estimateCaloriesFromMET(slice: SessionSlice, weightKg: Double): Float {
        val met = getMetValue(slice.type)
        val durationMin = slice.durationMillis / 60000.0
        return (met * 3.5 * weightKg / 200.0 * durationMin).toFloat()
    }

    private fun getActiveCaloriesForSlice(
        slice: SessionSlice,
        calorieRecords: List<TotalCaloriesBurnedRecord>,
        activeCalorieRecords: List<ActiveCaloriesBurnedRecord>,
        bmrPerMs: Float,
        weightKg: Double,
    ): Float {
        val activeRecordsFromPkg = activeCalorieRecords.filter {
            it.metadata.dataOrigin.packageName == slice.packageName &&
                it.startTime.isBefore(slice.end) && it.endTime.isAfter(slice.start)
        }
        if (activeRecordsFromPkg.isNotEmpty()) {
            var sum = 0.0
            for (r in activeRecordsFromPkg) {
                val overlapStart = if (r.startTime.isAfter(slice.start)) r.startTime else slice.start
                val overlapEnd = if (r.endTime.isBefore(slice.end)) r.endTime else slice.end
                val overlapDuration = Duration.between(overlapStart, overlapEnd).toMillis()
                val totalDuration = Duration.between(r.startTime, r.endTime).toMillis()
                if (totalDuration > 0) {
                    sum += r.energy.inKilocalories * (overlapDuration.toDouble() / totalDuration)
                }
            }
            if (sum > 0.0) return sum.toFloat()
        }

        val totalRecordsFromPkg = calorieRecords.filter {
            it.metadata.dataOrigin.packageName == slice.packageName &&
                it.startTime.isBefore(slice.end) && it.endTime.isAfter(slice.start)
        }
        if (totalRecordsFromPkg.isNotEmpty()) {
            var sum = 0.0
            for (r in totalRecordsFromPkg) {
                val overlapStart = if (r.startTime.isAfter(slice.start)) r.startTime else slice.start
                val overlapEnd = if (r.endTime.isBefore(slice.end)) r.endTime else slice.end
                val overlapDuration = Duration.between(overlapStart, overlapEnd).toMillis()
                val totalDuration = Duration.between(r.startTime, r.endTime).toMillis()
                if (totalDuration > 0) {
                    val rawEnergy = r.energy?.inKilocalories ?: 0.0
                    sum += rawEnergy * (overlapDuration.toDouble() / totalDuration)
                }
            }
            val durationMs = Duration.between(slice.start, slice.end).toMillis()
            val activeEst = (sum - bmrPerMs * durationMs).coerceAtLeast(0.0)
            if (activeEst > 0.0) return activeEst.toFloat()
        }

        val otherActiveRecords = activeCalorieRecords.filter {
            it.startTime.isBefore(slice.end) && it.endTime.isAfter(slice.start)
        }
        if (otherActiveRecords.isNotEmpty()) {
            var sum = 0.0
            for (r in otherActiveRecords) {
                val overlapStart = if (r.startTime.isAfter(slice.start)) r.startTime else slice.start
                val overlapEnd = if (r.endTime.isBefore(slice.end)) r.endTime else slice.end
                val overlapDuration = Duration.between(overlapStart, overlapEnd).toMillis()
                val totalDuration = Duration.between(r.startTime, r.endTime).toMillis()
                if (totalDuration > 0) {
                    sum += r.energy.inKilocalories * (overlapDuration.toDouble() / totalDuration)
                }
            }
            if (sum > 0.0) return sum.toFloat()
        }

        val otherTotalRecords = calorieRecords.filter {
            it.startTime.isBefore(slice.end) && it.endTime.isAfter(slice.start)
        }
        if (otherTotalRecords.isNotEmpty()) {
            val packages = otherTotalRecords.map { it.metadata.dataOrigin.packageName }.distinct()
            var maxOtherSum = 0.0
            for (pkg in packages) {
                var pkgSum = 0.0
                val pkgRecords = otherTotalRecords.filter { it.metadata.dataOrigin.packageName == pkg }
                for (r in pkgRecords) {
                    val overlapStart = if (r.startTime.isAfter(slice.start)) r.startTime else slice.start
                    val overlapEnd = if (r.endTime.isBefore(slice.end)) r.endTime else slice.end
                    val overlapDuration = Duration.between(overlapStart, overlapEnd).toMillis()
                    val totalDuration = Duration.between(r.startTime, r.endTime).toMillis()
                    if (totalDuration > 0) {
                        val rawEnergy = r.energy?.inKilocalories ?: 0.0
                        pkgSum += rawEnergy * (overlapDuration.toDouble() / totalDuration)
                    }
                }
                if (pkgSum > maxOtherSum) {
                    maxOtherSum = pkgSum
                }
            }
            val durationMs = Duration.between(slice.start, slice.end).toMillis()
            val activeEst = (maxOtherSum - bmrPerMs * durationMs).coerceAtLeast(0.0)
            if (activeEst > 0.0) return activeEst.toFloat()
        }

        return estimateCaloriesFromMET(slice, weightKg)
    }

    private fun startOfDayMillis(instant: Instant, zone: ZoneId): Long =
        instant.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()

    /**
     * Estimates the Thermic Effect of Food (TEF) in kcal from daily macro totals.
     *
     * TEF = 4 × 0.06 × (C − S)         // regular carbs at 6%
     *     + 4 × 0.04 × S               // added sugar at 4%
     *     + 4 × 0.25 × P               // protein at 25%
     *     + 9 × 0.025 × (F − SF)       // unsaturated fat at 2.5%
     *     + 9 × 0.015 × SF             // saturated fat at 1.5%
     *
     * All macro values are in grams. If a nutrient is missing from the day's
     * data, it defaults to 0.
     */
    private fun calculateMacroTEF(foodDay: FoodDayEntry?): Float {
        if (foodDay == null) return 0f
        val nutrients = foodDay.nutrientInfo

        val carbs = (nutrients[NutrientType.Carbs] ?: 0.0).coerceAtLeast(0.0)
        val addedSugar = (nutrients[NutrientType.AddedSugar] ?: 0.0).coerceAtLeast(0.0)
        val protein = (nutrients[NutrientType.Protein] ?: 0.0).coerceAtLeast(0.0)
        val fat = (nutrients[NutrientType.Fat] ?: 0.0).coerceAtLeast(0.0)
        val saturatedFat = (nutrients[NutrientType.SaturatedFat] ?: 0.0).coerceAtLeast(0.0)

        // Guard against added sugar exceeding total carbs, or sat fat exceeding total fat
        val regularCarbs = (carbs - addedSugar).coerceAtLeast(0.0)
        val unsaturatedFat = (fat - saturatedFat).coerceAtLeast(0.0)

        val tef = 4.0 * 0.06 * regularCarbs +
                  4.0 * 0.04 * addedSugar +
                  4.0 * 0.25 * protein +
                  9.0 * 0.025 * unsaturatedFat +
                  9.0 * 0.015 * saturatedFat

        return tef.toFloat()
    }

    private fun <T : Record> List<T>.excludingOrigin(packageName: String): List<T> =
        filter { it.metadata.dataOrigin.packageName != packageName }

    private fun <T : Record> originCounts(records: List<T>): Map<String, Int> =
        records.groupingBy { it.metadata.dataOrigin.packageName }.eachCount()

    private fun <T : Record> recordingMethodCounts(records: List<T>): Map<Int, Int> =
        records.groupingBy { it.metadata.recordingMethod }.eachCount()

    private suspend fun <T : Record> HealthConnectClient.readAllPaged(
        type: KClass<T>,
        filter: TimeRangeFilter,
    ): List<T> {
        val out = mutableListOf<T>()
        var pageToken: String? = null
        do {
            val response = readRecords(
                ReadRecordsRequest(
                    recordType = type,
                    timeRangeFilter = filter,
                    dataOriginFilter = emptySet(),
                    ascendingOrder = true,
                    pageSize = PAGE_SIZE,
                    pageToken = pageToken,
                )
            )
            @Suppress("UNCHECKED_CAST")
            out.addAll(response.records as List<T>)
            pageToken = response.pageToken.takeUnless { it.isNullOrBlank() }
        } while (pageToken != null)
        return out
    }

    private fun mapExerciseType(type: Int): ActivityType = when (type) {
        ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT -> ActivityType.Other
        ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON -> ActivityType.Badminton
        ExerciseSessionRecord.EXERCISE_TYPE_BASEBALL -> ActivityType.BaseBall
        ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL -> ActivityType.BasketBall
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING -> ActivityType.Biking
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> ActivityType.BikingStationary
        ExerciseSessionRecord.EXERCISE_TYPE_BOOT_CAMP -> ActivityType.CrossFit
        ExerciseSessionRecord.EXERCISE_TYPE_BOXING -> ActivityType.Boxing
        ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS -> ActivityType.Calisthenics
        ExerciseSessionRecord.EXERCISE_TYPE_CRICKET -> ActivityType.Cricket
        ExerciseSessionRecord.EXERCISE_TYPE_DANCING -> ActivityType.Dancing
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> ActivityType.Elliptical
        ExerciseSessionRecord.EXERCISE_TYPE_EXERCISE_CLASS -> ActivityType.Aerobics
        ExerciseSessionRecord.EXERCISE_TYPE_FENCING -> ActivityType.Fencing
        ExerciseSessionRecord.EXERCISE_TYPE_FOOTBALL_AMERICAN -> ActivityType.Football
        ExerciseSessionRecord.EXERCISE_TYPE_FOOTBALL_AUSTRALIAN -> ActivityType.Football
        ExerciseSessionRecord.EXERCISE_TYPE_FRISBEE_DISC -> ActivityType.Frisbee
        ExerciseSessionRecord.EXERCISE_TYPE_GOLF -> ActivityType.Golf
        ExerciseSessionRecord.EXERCISE_TYPE_GUIDED_BREATHING -> ActivityType.GuidedBreathing
        ExerciseSessionRecord.EXERCISE_TYPE_GYMNASTICS -> ActivityType.Gymnastics
        ExerciseSessionRecord.EXERCISE_TYPE_HANDBALL -> ActivityType.HandBall
        ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING ->
            ActivityType.HighIntensityIntervalTraining
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> ActivityType.Hiking
        ExerciseSessionRecord.EXERCISE_TYPE_ICE_HOCKEY -> ActivityType.Hockey
        ExerciseSessionRecord.EXERCISE_TYPE_ICE_SKATING -> ActivityType.IceSkating
        ExerciseSessionRecord.EXERCISE_TYPE_MARTIAL_ARTS -> ActivityType.MartialArts
        ExerciseSessionRecord.EXERCISE_TYPE_PADDLING -> ActivityType.Kayaking
        ExerciseSessionRecord.EXERCISE_TYPE_PARAGLIDING -> ActivityType.ParaGliding
        ExerciseSessionRecord.EXERCISE_TYPE_PILATES -> ActivityType.Pilates
        ExerciseSessionRecord.EXERCISE_TYPE_RACQUETBALL -> ActivityType.RacquetBall
        ExerciseSessionRecord.EXERCISE_TYPE_ROCK_CLIMBING -> ActivityType.RockClimbing
        ExerciseSessionRecord.EXERCISE_TYPE_ROLLER_HOCKEY -> ActivityType.Hockey
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING -> ActivityType.Rowing
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> ActivityType.RowingMachine
        ExerciseSessionRecord.EXERCISE_TYPE_RUGBY -> ActivityType.Rugby
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING -> ActivityType.Running
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> ActivityType.RunningTreadMill
        ExerciseSessionRecord.EXERCISE_TYPE_SAILING -> ActivityType.Sailing
        ExerciseSessionRecord.EXERCISE_TYPE_SCUBA_DIVING -> ActivityType.ScubaDiving
        ExerciseSessionRecord.EXERCISE_TYPE_SKATING -> ActivityType.Skating
        ExerciseSessionRecord.EXERCISE_TYPE_SKIING -> ActivityType.Skiing
        ExerciseSessionRecord.EXERCISE_TYPE_SNOWBOARDING -> ActivityType.SnowBoarding
        ExerciseSessionRecord.EXERCISE_TYPE_SNOWSHOEING -> ActivityType.SnowShoeing
        ExerciseSessionRecord.EXERCISE_TYPE_SOCCER -> ActivityType.Football
        ExerciseSessionRecord.EXERCISE_TYPE_SOFTBALL -> ActivityType.SoftBall
        ExerciseSessionRecord.EXERCISE_TYPE_SQUASH -> ActivityType.Squash
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING,
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE,
        -> ActivityType.StairClimbing
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING -> ActivityType.StrengthTraining
        ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING -> ActivityType.Pilates
        ExerciseSessionRecord.EXERCISE_TYPE_SURFING -> ActivityType.Surfing
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER,
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL,
        -> ActivityType.Swimming
        ExerciseSessionRecord.EXERCISE_TYPE_TABLE_TENNIS -> ActivityType.TableTennis
        ExerciseSessionRecord.EXERCISE_TYPE_TENNIS -> ActivityType.Tennis
        ExerciseSessionRecord.EXERCISE_TYPE_VOLLEYBALL -> ActivityType.VolleyBall
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> ActivityType.Walking
        ExerciseSessionRecord.EXERCISE_TYPE_WATER_POLO -> ActivityType.WaterPolo
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> ActivityType.Weightlifting
        ExerciseSessionRecord.EXERCISE_TYPE_WHEELCHAIR -> ActivityType.WheelChair
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> ActivityType.Yoga
        else -> ActivityType.Other
    }

    private const val PAGE_SIZE = 1_000
}
