package com.bruhascended.fitapp.cloud.journal

import android.content.Context
import android.util.Log
import com.bruhascended.db.food.FoodEntryDatabaseFactory
import com.bruhascended.db.food.entities.Entry
import com.bruhascended.db.food.entities.Food
import com.bruhascended.fitapp.cloud.CloudSync
import com.bruhascended.fitapp.cloud.DayBatch
import com.bruhascended.fitapp.cloud.DaySection
import com.bruhascended.fitapp.cloud.RootSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Every food journal entry, at `days/{date}/journal/food` (schema in [FoodCodec]).
 *
 * Upload: every day with entries. Deletions cover from the phone's earliest day onward, so a phone
 * holding only Health Connect's 120-day window never erases older days. [FoodWipeGuard] freezes the
 * days before a detected wipe.
 *
 * Restore: merges with [FoodDedupe]. Writes go straight to [com.bruhascended.db.food.FoodEntryDatabase],
 * never through `FoodEntryRepository.writeEntry`, which would export each meal to Health Connect.
 * `insertEntry` keeps the day aggregates in step. A food the phone already has keeps the phone's
 * definition, and a new one takes its newest entry's.
 */
internal object FoodDaySection : DaySection {

    override val path = "journal/food"

    private const val TAG = "CloudJournalFood"

    override suspend fun collect(context: Context): DayBatch = withContext(Dispatchers.IO) {
        val uid = CloudSync.currentUid() ?: error("signed out")
        val db = FoodEntryDatabaseFactory(context).build()
        val entries = db.loadFoodEntry().allSync()
        val names = db.foodManager().loadAllSync().mapTo(HashSet()) { it.foodName }

        val local = JournalLocalState.get(context)
        val verdict = FoodWipeGuard.evaluate(local.foodGuard(uid), names, System.currentTimeMillis())
        local.putFoodGuard(uid, verdict.state)
        val trustedFrom = verdict.state.trustedFrom
        if (verdict.wipeDetected) {
            Log.w(TAG, "food catalogue was wiped locally (full Health Connect re-import?); days before $trustedFrom stay as they are in the cloud")
        }

        val all = FoodCodec.dayPayloads(entries)
        val byDate = if (trustedFrom == null) all else all.filterKeys { it >= trustedFrom }
        DayBatch(byDate, coveredFrom = trustedFrom ?: all.keys.minOrNull() ?: JournalValues.today())
    }

    override suspend fun restore(context: Context, byDate: Map<String, Any?>): Unit = withContext(Dispatchers.IO) {
        // Newest first: the first insert of a food the phone lacks sets its definition.
        val cloud = byDate.values.flatMap(FoodCodec::parseDay).sortedByDescending { it.second.timeInMillis }
        val db = FoodEntryDatabaseFactory(context).build()
        var present: Set<String> = emptySet()
        var inserted = 0
        var replaced = 0
        db.runInTransaction {
            val plan = FoodDedupe.plan(db.loadFoodEntry().allSync(), cloud)
            val foods = db.foodManager().loadAllSync().associateByTo(HashMap()) { it.foodName }

            fun put(food: Food, entry: Entry) {
                val keep = foods[food.foodName]
                // insertEntry adds the entry to the day aggregate using this food, then REPLACEs the
                // food row; put the phone's definition back afterwards.
                db.insertEntry(food, entry.copy(entryId = null))
                if (keep != null) db.foodManager().insert(keep) else foods[food.foodName] = food
            }

            plan.deleteEchoes.forEach { db.deleteEntry(it) }
            for ((food, entry) in plan.insert) put(food, entry)
            present = foods.keys.toHashSet()
            inserted = plan.insert.size
            replaced = plan.deleteEchoes.size
        }
        CloudSync.currentUid()?.let { uid ->
            val local = JournalLocalState.get(context)
            local.putFoodGuard(uid, FoodWipeGuard.seeded(local.foodGuard(uid), present, System.currentTimeMillis()))
        }
        Log.i(TAG, "restored ${cloud.size} cloud entries: $inserted added, $replaced Health Connect echoes of them removed")
        Unit
    }
}

/**
 * The food catalogue at `foods` (schema in [FoodCodec]): every food the user has logged or created,
 * custom foods included. Health Connect's one-off `hc:` meal foods are left out, since each lives
 * in its entry.
 *
 * Upload: the phone's catalogue merged over the last one collected. Only `clearAllFoodData()`
 * deletes a food, so in normal use the merge changes nothing. It stops a local wipe from shrinking
 * the cloud catalogue.
 *
 * Restore: adds foods the phone lacks. A food it has keeps the phone's definition.
 */
internal object FoodCatalogueSection : RootSection {

    override val path = "foods"

    private const val TAG = "CloudJournalFoods"

    override suspend fun collect(context: Context): Any? = withContext(Dispatchers.IO) {
        val uid = CloudSync.currentUid() ?: error("signed out")
        val phone = FoodCodec.cataloguePayload(FoodEntryDatabaseFactory(context).build().foodManager().loadAllSync())
        val local = JournalLocalState.get(context)
        val merged = sortedMapOf<String, Any>().apply {
            putAll(local.catalogue(uid))
            putAll(phone)
        }
        local.putCatalogue(uid, merged)
        merged.ifEmpty { null }
    }

    override suspend fun restore(context: Context, value: Any?): Unit = withContext(Dispatchers.IO) {
        val cloud = FoodCodec.parseCatalogue(value)
        val db = FoodEntryDatabaseFactory(context).build()
        var present: Set<String> = emptySet()
        var added = 0
        db.runInTransaction {
            val names = db.foodManager().loadAllSync().mapTo(HashSet()) { it.foodName }
            val add = CatalogueDedupe.plan(names, cloud)
            add.forEach { db.foodManager().insert(it) }
            present = names + add.map { it.foodName }
            added = add.size
        }
        CloudSync.currentUid()?.let { uid ->
            val local = JournalLocalState.get(context)
            JournalValues.map(value)?.let { cloudMap ->
                val carry = sortedMapOf<String, Any>().apply { putAll(local.catalogue(uid)) }
                cloudMap.forEach { (k, v) -> if (v != null) carry[k] = v }
                local.putCatalogue(uid, carry)
            }
            local.putFoodGuard(uid, FoodWipeGuard.seeded(local.foodGuard(uid), present, System.currentTimeMillis()))
        }
        Log.i(TAG, "restored catalogue: ${cloud.size} in the cloud, $added added")
        Unit
    }
}
