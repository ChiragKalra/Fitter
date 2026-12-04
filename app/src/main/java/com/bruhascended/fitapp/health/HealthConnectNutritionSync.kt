@file:OptIn(androidx.health.connect.client.ExperimentalDeduplicationApi::class)

package com.bruhascended.fitapp.health

import android.util.Log
import androidx.health.connect.client.ExperimentalDeduplicationApi
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.bruhascended.db.food.entities.Entry
import com.bruhascended.db.food.entities.Food
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.food.types.QuantityType
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.EnumMap
import java.util.UUID
import kotlin.math.roundToInt

object HealthConnectNutritionSync {

    private const val TAG = "HealthConnectNutrition"
    const val DAYS_BACK = 120L
    private const val PAGE_SIZE = 5000

    /**
     * What a full nutrition import sees: other apps' meals, mapped to journal rows, and the id of
     * every record read (Fitter's own included, so the journal can tell an echo of an old export
     * whose record still exists from a row whose record is gone).
     */
    data class ImportSnapshot(
        val fetched: List<Pair<Food, Entry>>,
        val presentIds: Set<String>,
        val ownRecords: Int,
        /** Rows in here whose record is gone may be deleted; see [NutritionImportPlanner]. */
        val deleteWindow: LongRange,
    )

    suspend fun fetchImportSnapshot(client: HealthConnectClient, ownPackage: String): ImportSnapshot {
        val now = Instant.now()
        val start = now.minus(DAYS_BACK, ChronoUnit.DAYS)
        // Meals can be logged a little ahead; reading past now keeps them from looking deleted.
        val end = now.plus(2, ChronoUnit.DAYS)
        val timeRangeFilter = TimeRangeFilter.between(start, end)

        /** Dedupe overlaps/pagination quirks: same HC `metadata.id` must not become two Room rows. */
        val mergedByHcId = linkedMapOf<String, Pair<Food, Entry>>()
        val presentIds = HashSet<String>()
        var ownRecords = 0
        var skippedNoId = 0
        var pageToken: String? = null
        var pageIndex = 0
        do {
            val request = ReadRecordsRequest(
                recordType = NutritionRecord::class,
                timeRangeFilter = timeRangeFilter,
                dataOriginFilter = emptySet<DataOrigin>(),
                ascendingOrder = true,
                pageSize = PAGE_SIZE,
                pageToken = pageToken,
                // Health Connect merges overlapping nutrition rows unless disabled (see HC dedupe strategy 0).
                deduplicateStrategy = 0,
            )
            val response = client.readRecords(request)
            pageIndex++
            if (response.records.isNotEmpty()) {
                Log.d(TAG, "Page $pageIndex: ${response.records.size} raw nutrition record(s) (dedupe off)")
            }
            response.records.forEach { record ->
                val id = record.metadata.id
                if (id.isBlank()) {
                    skippedNoId++
                    return@forEach
                }
                presentIds += id
                // Fitter's own exports: the journal already has these meals as the entries that
                // were exported. Importing them made a second, stripped-down copy of each.
                if (record.metadata.dataOrigin.packageName == ownPackage) {
                    ownRecords++
                    return@forEach
                }
                try {
                    mergedByHcId[id] = mapSingleNutrition(record)
                } catch (e: Exception) {
                    Log.w(TAG, "Skip record: ${e.message}")
                }
            }
            pageToken = response.pageToken.takeUnless { it.isNullOrBlank() }
        } while (pageToken != null)

        Log.i(
            TAG,
            "Fetched ${mergedByHcId.size} meal(s) from other apps, $ownRecords of Fitter's own " +
                "skipped, $skippedNoId without an id, across $pageIndex page(s)",
        )
        val deleteFrom = start.plus(1, ChronoUnit.DAYS).toEpochMilli()
        val deleteTo = now.plus(1, ChronoUnit.DAYS).toEpochMilli()
        return ImportSnapshot(mergedByHcId.values.toList(), presentIds, ownRecords, deleteFrom..deleteTo)
    }

    fun mapSingleNutrition(record: NutritionRecord): Pair<Food, Entry> {
        val hcKeySuffix = hcRecordStableSuffix(record.metadata.id)
        val foodNameKey = "hc:$hcKeySuffix"
        val energyKcal = record.energy?.inKilocalories?.roundToInt() ?: 0
        val displayTitle = nutritionDisplayLabelFromHcFields(
            rawName = record.name,
            energyKcal = energyKcal.takeIf { it > 0 },
        )
        val nutrients = EnumMap<NutrientType, Double>(NutrientType::class.java)
        record.protein?.inGrams?.let { nutrients[NutrientType.Protein] = it }
        record.totalCarbohydrate?.inGrams?.let { nutrients[NutrientType.Carbs] = it }
        record.totalFat?.inGrams?.let { nutrients[NutrientType.Fat] = it }
        val weightInfo =
            EnumMap<QuantityType, Double>(QuantityType::class.java).apply {
                this[QuantityType.Gram] = 1.0
            }
        val food = Food(
            foodName = foodNameKey,
            calories = energyKcal.toDouble(),
            weightInfo = weightInfo,
            nutrientInfo = nutrients,
            displayTitle = displayTitle,
        )
        val entry = Entry(
            calories = energyKcal,
            quantity = 1.0,
            quantityType = QuantityType.Gram,
            timeInMillis = record.startTime.toEpochMilli(),
            hcId = record.metadata.id,
        )
        return food to entry
    }

    private fun hcRecordStableSuffix(metadataId: String): String =
        if (metadataId.isNotBlank()) {
            metadataId
        } else {
            "no-id-${UUID.randomUUID()}"
        }
}
