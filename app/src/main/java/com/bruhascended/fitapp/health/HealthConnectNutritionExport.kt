@file:OptIn(androidx.health.connect.client.ExperimentalDeduplicationApi::class)

package com.bruhascended.fitapp.health

import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.grams
import androidx.health.connect.client.units.kilocalories
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.food.entities.effectiveDisplayName
import com.bruhascended.db.food.types.MealType
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.food.types.QuantityType
import com.bruhascended.fitapp.repository.PreferencesRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * Writes meals logged in Fitter (never ones imported from Health Connect, which carry an hcId) to
 * Health Connect, one record per entry under a stable client record id
 * ([nutritionClientRecordId]). Writing an entry again updates its record in place.
 */
object HealthConnectNutritionExport {

    private const val TAG = "HealthConnectNutExport"
    private const val HC_PAGE_SIZE = 500
    private const val DELETE_CHUNK = 49
    private const val INSERT_CHUNK = 100

    suspend fun nutritionClientRecordId(preferencesRepository: PreferencesRepository, entryDbId: Long): String =
        "${clientRecordIdPrefix(preferencesRepository)}$entryDbId"

    private suspend fun clientRecordIdPrefix(preferencesRepository: PreferencesRepository): String =
        "${preferencesRepository.getOrCreateNutritionExportClientSalt()}_entry_"

    suspend fun hasWriteNutrition(client: HealthConnectClient): Boolean =
        client.permissionController.getGrantedPermissions()
            .contains(HealthPermission.getWritePermission(NutritionRecord::class))

    /** Deletes the record written for [entryDbId], if there is one. */
    suspend fun purgeClientNutritionRecords(
        client: HealthConnectClient,
        preferencesRepository: PreferencesRepository,
        entryDbId: Long,
    ) {
        if (!hasWriteNutrition(client)) return
        val key = nutritionClientRecordId(preferencesRepository, entryDbId)
        runCatching {
            client.deleteRecords(NutritionRecord::class, emptyList(), listOf(key))
        }.onFailure { Log.w(TAG, "purge by clientRecordId '$key': ${it.message}") }
    }

    /** Writes one entry; Health Connect replaces the entry's earlier record, if any. */
    suspend fun upsertExportedFoodEntry(
        client: HealthConnectClient,
        preferencesRepository: PreferencesRepository,
        foodEntry: FoodEntry,
    ) {
        if (!hasWriteNutrition(client)) return
        val entry = foodEntry.entry
        val entryId = entry.entryId ?: return
        // Never duplicate Samsung / HC-imported meals as Fitter-author rows.
        if (entry.hcId != null) return

        val record = buildNutritionRecord(foodEntry, nutritionClientRecordId(preferencesRepository, entryId))
        runCatching {
            client.insertRecords(listOf(record))
        }.onFailure { Log.e(TAG, "upsert entry $entryId failed", it) }
    }

    data class ReconcileReport(
        /** Fitter's records in the window before, and how many had no client record id. */
        val found: Int,
        val foundLegacy: Int,
        val wrote: Int,
        val deletedStale: Int,
        val deletedCopies: Int,
        val orphansKept: Int,
        /** Extra copies left in place because a write failed; retried next time. */
        val copiesDeferred: Int,
        val failures: Int,
    ) {
        val deleted: Int get() = deletedStale + deletedCopies
    }

    /**
     * Makes Fitter's own records between [from] and [to] match [entries]; see
     * [NutritionExportPlanner] for the rules. [phoneReferencedIds] are the hcIds phone rows point
     * at, so an orphaned meal keeps the copy the journal still shows. New records are written
     * only from [writeFrom] on, plus, with [adoptCopies], for older entries Health Connect already
     * holds a copy of. Returns null without write permission.
     */
    suspend fun reconcileExports(
        client: HealthConnectClient,
        preferencesRepository: PreferencesRepository,
        entries: List<FoodEntry>,
        from: Instant,
        to: Instant,
        ownPackage: String,
        phoneReferencedIds: Set<String>,
        writeFrom: Instant = from,
        adoptCopies: Boolean = false,
    ): ReconcileReport? {
        if (!hasWriteNutrition(client)) return null
        val prefix = clientRecordIdPrefix(preferencesRepository)
        val records = readOwnRecords(client, ownPackage, from, to)

        val wanted = entries.filter { it.entry.entryId != null && it.entry.hcId == null }
        val wantedById = wanted.associateBy { it.entry.entryId!! }
        val plan = NutritionExportPlanner.plan(
            written = records.map {
                NutritionExportPlanner.Written(it.metadata.id, it.metadata.clientRecordId, exportValuesOf(it))
            },
            wanted = wanted.map {
                NutritionExportPlanner.Wanted(
                    entryId = it.entry.entryId!!,
                    clientRecordId = prefix + it.entry.entryId,
                    values = exportValuesOf(it),
                    timeMillis = it.entry.timeInMillis,
                )
            },
            ownPrefix = prefix,
            writeWindow = maxOf(from, writeFrom).toEpochMilli()..to.toEpochMilli(),
            phoneReferenced = phoneReferencedIds,
            adoptCopies = adoptCopies,
        )

        var failures = deleteByIds(client, plan.deleteStale)
        var writeFailed = false
        plan.write.chunked(INSERT_CHUNK).forEach { ids ->
            val chunk = ids.mapNotNull { id -> wantedById[id]?.let { buildNutritionRecord(it, prefix + id) } }
            runCatching {
                client.insertRecords(chunk)
            }.onFailure {
                writeFailed = true
                failures++
                Log.w(TAG, "Batch insert (${chunk.size}) failed: ${it.message}")
            }
        }
        val coveredFailures = if (writeFailed) 0 else deleteByIds(client, plan.deleteCovered)
        failures += coveredFailures + deleteByIds(client, plan.deleteOrphanCopies)

        return ReconcileReport(
            found = records.size,
            foundLegacy = records.count { it.metadata.clientRecordId == null },
            wrote = plan.write.size,
            deletedStale = plan.deleteStale.size,
            deletedCopies = (if (writeFailed) 0 else plan.deleteCovered.size) + plan.deleteOrphanCopies.size,
            orphansKept = plan.orphansKept,
            copiesDeferred = if (writeFailed) plan.deleteCovered.size else 0,
            failures = failures,
        )
    }

    /**
     * Writes every one of Fitter's records between [from] and [to] to a JSON file in [dir], with
     * every field the export sets, so records deleted by a repair can be rebuilt by hand. Returns
     * the file and the record count.
     */
    suspend fun backupOwnRecords(
        client: HealthConnectClient,
        ownPackage: String,
        from: Instant,
        to: Instant,
        dir: File,
    ): Pair<File, Int> {
        val records = readOwnRecords(client, ownPackage, from, to)
        val rows = JSONArray()
        for (r in records) {
            rows.put(JSONObject().apply {
                put("id", r.metadata.id)
                put("clientRecordId", r.metadata.clientRecordId ?: JSONObject.NULL)
                put("clientRecordVersion", r.metadata.clientRecordVersion)
                put("lastModifiedTime", r.metadata.lastModifiedTime.toString())
                put("startTime", r.startTime.toString())
                put("startZoneOffset", r.startZoneOffset?.toString() ?: JSONObject.NULL)
                put("endTime", r.endTime.toString())
                put("endZoneOffset", r.endZoneOffset?.toString() ?: JSONObject.NULL)
                put("name", r.name ?: JSONObject.NULL)
                put("mealType", r.mealType)
                put("energyKcal", r.energy?.inKilocalories ?: JSONObject.NULL)
                put("proteinG", r.protein?.inGrams ?: JSONObject.NULL)
                put("totalCarbohydrateG", r.totalCarbohydrate?.inGrams ?: JSONObject.NULL)
                put("totalFatG", r.totalFat?.inGrams ?: JSONObject.NULL)
                put("sugarG", r.sugar?.inGrams ?: JSONObject.NULL)
            })
        }
        dir.mkdirs()
        val file = File(dir, "fitter_nutrition_backup_${System.currentTimeMillis()}.json")
        file.writeText(
            JSONObject()
                .put("package", ownPackage)
                .put("takenAt", Instant.now().toString())
                .put("records", rows)
                .toString(1)
        )
        return file to records.size
    }

    /** Fitter's records between [from] and [to]: total, and how many have no client record id. */
    suspend fun countOwnRecords(
        client: HealthConnectClient,
        ownPackage: String,
        from: Instant,
        to: Instant,
    ): Pair<Int, Int> {
        val records = readOwnRecords(client, ownPackage, from, to)
        return records.size to records.count { it.metadata.clientRecordId == null }
    }

    private suspend fun readOwnRecords(
        client: HealthConnectClient,
        ownPackage: String,
        from: Instant,
        to: Instant,
    ): List<NutritionRecord> {
        val out = LinkedHashMap<String, NutritionRecord>()
        var pageToken: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = NutritionRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(from, to),
                    dataOriginFilter = setOf(DataOrigin(ownPackage)),
                    ascendingOrder = true,
                    pageSize = HC_PAGE_SIZE,
                    pageToken = pageToken,
                    // Every copy, not Health Connect's merged view: the copies are what we delete.
                    deduplicateStrategy = 0,
                )
            )
            response.records.forEach { out[it.metadata.id] = it }
            pageToken = response.pageToken.takeUnless { it.isNullOrBlank() }
        } while (pageToken != null)
        return out.values.toList()
    }

    /** Deletes by record id; returns how many chunks failed. */
    private suspend fun deleteByIds(client: HealthConnectClient, ids: List<String>): Int {
        var failures = 0
        ids.distinct().chunked(DELETE_CHUNK).forEach { chunk ->
            runCatching {
                client.deleteRecords(NutritionRecord::class, chunk, emptyList())
            }.onFailure {
                failures++
                Log.w(TAG, "Delete (${chunk.size}) failed: ${it.message}")
            }
        }
        return failures
    }

    internal fun exportValuesOf(foodEntry: FoodEntry): NutritionExportValues {
        val entry = foodEntry.entry
        val food = foodEntry.food
        val gramsPortion =
            entry.quantity *
                (
                    food.weightInfo[entry.quantityType]
                        ?: when (entry.quantityType) {
                            QuantityType.Gram -> 1.0
                            else -> 1.0
                        }
                    ).coerceAtLeast(0.0)

        fun macroGram(type: NutrientType): Double? {
            val perUnit = food.nutrientInfo[type] ?: return null
            val total = perUnit * gramsPortion
            return total.takeIf { it > 0.0 }
        }

        return NutritionExportValues(
            startEpochSecond = Math.floorDiv(entry.timeInMillis, 1000L),
            name = food.effectiveDisplayName().take(200),
            kcal = entry.calories,
            mealType = MealType.getMealTypeAt(entry.timeInMillis).toHealthConnectMealTypeInt(),
            proteinG = macroGram(NutrientType.Protein),
            carbsG = macroGram(NutrientType.Carbs),
            fatG = macroGram(NutrientType.Fat),
            sugarG = macroGram(NutrientType.AddedSugar),
        )
    }

    internal fun exportValuesOf(record: NutritionRecord) = NutritionExportValues(
        startEpochSecond = record.startTime.epochSecond,
        name = record.name.orEmpty(),
        kcal = record.energy?.inKilocalories?.roundToInt() ?: 0,
        mealType = record.mealType,
        proteinG = record.protein?.inGrams,
        carbsG = record.totalCarbohydrate?.inGrams,
        fatG = record.totalFat?.inGrams,
        sugarG = record.sugar?.inGrams,
    )

    internal fun buildNutritionRecord(foodEntry: FoodEntry, clientRecordId: String): NutritionRecord {
        val values = exportValuesOf(foodEntry)
        val start = Instant.ofEpochSecond(values.startEpochSecond)
        val end = start.plus(1, ChronoUnit.MINUTES)
        val offset = ZoneId.systemDefault().rules.getOffset(start)

        // A client record id is what makes the insert an upsert. The old manualEntryWithId set
        // it as the record id instead, which Health Connect ignores on insert.
        val metadata = Metadata.manualEntry(
            clientRecordId = clientRecordId,
            clientRecordVersion = System.currentTimeMillis(),
        )

        return NutritionRecord(
            biotin = null,
            caffeine = null,
            calcium = null,
            energy = values.kcal.toDouble().kilocalories,
            energyFromFat = null,
            chloride = null,
            cholesterol = null,
            chromium = null,
            copper = null,
            dietaryFiber = null,
            folate = null,
            folicAcid = null,
            iodine = null,
            iron = null,
            magnesium = null,
            manganese = null,
            molybdenum = null,
            monounsaturatedFat = null,
            niacin = null,
            pantothenicAcid = null,
            phosphorus = null,
            polyunsaturatedFat = null,
            potassium = null,
            protein = values.proteinG?.grams,
            riboflavin = null,
            saturatedFat = null,
            selenium = null,
            sodium = null,
            sugar = values.sugarG?.grams,
            thiamin = null,
            totalCarbohydrate = values.carbsG?.grams,
            totalFat = values.fatG?.grams,
            transFat = null,
            unsaturatedFat = null,
            vitaminA = null,
            vitaminB12 = null,
            vitaminB6 = null,
            vitaminC = null,
            vitaminD = null,
            vitaminE = null,
            vitaminK = null,
            zinc = null,
            name = values.name,
            mealType = values.mealType,
            startTime = start,
            startZoneOffset = offset,
            endTime = end,
            endZoneOffset = offset,
            metadata = metadata,
        )
    }

    private fun MealType.toHealthConnectMealTypeInt(): Int =
        when (this) {
            MealType.Breakfast, MealType.Brunch -> 1
            MealType.Lunch -> 2
            MealType.Dinner -> 3
            MealType.EveningSnack, MealType.LateNightSnack -> 4
            MealType.Other -> 0
        }
}
