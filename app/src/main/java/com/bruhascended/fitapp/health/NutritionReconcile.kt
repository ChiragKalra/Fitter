package com.bruhascended.fitapp.health

import com.bruhascended.db.food.entities.Entry
import com.bruhascended.db.food.entities.Food
import com.bruhascended.db.food.entities.FoodEntry
import java.util.Locale

/*
 * Pure planning for the two directions of nutrition sync, so every rule is unit-tested without
 * Health Connect or Room. Both plans are idempotent: planning again against the state a plan
 * produced changes nothing.
 */

/**
 * What one exported meal looks like in Health Connect. Built the same way from a local entry
 * (what the export would write) and from a record read back, so the two compare equal when
 * Health Connect already holds exactly what Fitter would write.
 */
internal data class NutritionExportValues(
    val startEpochSecond: Long,
    val name: String,
    val kcal: Int,
    val mealType: Int,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val sugarG: Double?,
) {
    /** The meal itself: the same meal logged again, or copied by an old export, has this key. */
    val content: String get() = "$startEpochSecond|$kcal|$name"

    /** Everything the export writes. A change here means the record must be rewritten. */
    val fingerprint: String
        get() = listOf(content, mealType.toString(), g(proteinG), g(carbsG), g(fatG), g(sugarG))
            .joinToString("|")

    private fun g(v: Double?): String = v?.let { String.format(Locale.ROOT, "%.3f", it) } ?: "-"
}

/**
 * Decides which of Fitter's own NutritionRecords to write and which to delete, so every meal
 * logged in Fitter is in Health Connect exactly once, under its client record id.
 *
 * Health Connect held up to 20 copies of each meal: the old export set the client key as the
 * record id, which Health Connect ignores on insert, so the delete-by-client-id before each
 * re-export never matched. Those "legacy" copies have no client record id.
 *
 * - A local entry with a current record (same client record id) is rewritten only if it changed.
 *   Without one, it is written (Health Connect updates in place by client record id).
 * - A record with this install's client id prefix that no local entry claims is stale: its entry
 *   was deleted. It is deleted, unless there are no local entries at all.
 * - Any other record holding the same meal as a local entry is an extra copy, deleted. The
 *   executor only deletes these once the writes have succeeded, so a meal is never left with
 *   no copy at all.
 * - A meal Fitter no longer has (orphan: from an earlier install, or lost by the old destructive
 *   import) keeps one copy, preferring one a phone row still points at; the rest are deleted.
 */
internal object NutritionExportPlanner {

    data class Written(
        val recordId: String,
        val clientRecordId: String?,
        val values: NutritionExportValues,
    )

    data class Wanted(
        val entryId: Long,
        val clientRecordId: String,
        val values: NutritionExportValues,
        val timeMillis: Long,
    )

    data class Plan(
        /** Entry ids to write. */
        val write: List<Long>,
        val deleteStale: List<String>,
        val deleteCovered: List<String>,
        val deleteOrphanCopies: List<String>,
        val orphansKept: Int,
    )

    /**
     * [written] are all of Fitter's records in the window read; [wanted] the local Fitter-logged
     * entries. Entries are only newly written inside [writeWindow], which must lie inside the
     * window [written] covers, since a record outside it would not have been seen. With
     * [adoptCopies], an entry outside [writeWindow] is also written when Health Connect already
     * holds a copy of it, so the copy's replacement carries a client record id; entries Health
     * Connect never had stay out of it. [phoneReferenced] are the Health Connect ids phone rows
     * point at.
     */
    fun plan(
        written: List<Written>,
        wanted: List<Wanted>,
        ownPrefix: String,
        writeWindow: LongRange,
        phoneReferenced: Set<String>,
        adoptCopies: Boolean = false,
    ): Plan {
        val copied = if (adoptCopies) written.mapTo(HashSet()) { it.values.content } else emptySet()
        val current = HashMap<String, Written>()
        for (w in written.sortedBy { it.recordId }) {
            val crid = w.clientRecordId ?: continue
            current.putIfAbsent(crid, w)
        }

        val claimed = HashSet<String>()
        val covered = HashSet<String>()
        val write = ArrayList<Long>()
        for (w in wanted) {
            covered += w.values.content
            val existing = current[w.clientRecordId]
            if (existing != null) {
                claimed += existing.recordId
                if (existing.values.fingerprint != w.values.fingerprint) write += w.entryId
            } else if (w.timeMillis in writeWindow || w.values.content in copied) {
                write += w.entryId
            }
        }

        val deleteStale = ArrayList<String>()
        val deleteCovered = ArrayList<String>()
        val orphans = LinkedHashMap<String, MutableList<Written>>()
        for (w in written.sortedBy { it.recordId }) {
            if (w.recordId in claimed) continue
            when {
                w.clientRecordId?.startsWith(ownPrefix) == true -> {
                    // No local entries at all is far more likely a journal that failed to load
                    // than a user who deleted every meal; deleting on it would empty Health Connect.
                    if (wanted.isNotEmpty()) deleteStale += w.recordId
                }
                w.values.content in covered -> deleteCovered += w.recordId
                else -> orphans.getOrPut(w.values.content) { ArrayList() } += w
            }
        }

        val deleteOrphanCopies = ArrayList<String>()
        for (group in orphans.values) {
            val keep = group.firstOrNull { it.recordId in phoneReferenced }
                ?: group.firstOrNull { it.clientRecordId != null }
                ?: group.first()
            group.filter { it !== keep }.mapTo(deleteOrphanCopies) { it.recordId }
        }

        return Plan(write, deleteStale, deleteCovered, deleteOrphanCopies, orphans.size)
    }
}

/**
 * Reconciles the journal's Health Connect imports with what Health Connect holds now, touching
 * nothing else. It replaces the old full import, which deleted Fitter's own records from Health
 * Connect and then wiped the whole journal, meals logged in Fitter included.
 *
 * - Rows logged in Fitter (no hcId) are never touched.
 * - An imported row whose record is unchanged is kept; a changed one is replaced.
 * - An imported row whose record is gone is deleted, but only inside [deleteWindow], the part of
 *   the read window Health Connect is sure to have returned in full. When Health Connect returns
 *   nothing at all while the phone holds imported rows in that window, nothing is deleted: that is
 *   Health Connect being empty or mid-restore, not every meal being deleted.
 * - A phone row pointing at one of Fitter's own records (an echo of an old export) is kept while
 *   that record exists; no new echoes are created, because [fetched] excludes Fitter's records.
 * - A second phone row for the same record is a duplicate and is deleted.
 */
internal object NutritionImportPlanner {

    data class Plan(
        val delete: List<FoodEntry>,
        val insert: List<Pair<Food, Entry>>,
        val echoesKept: Int,
        val deletesSkipped: Boolean,
    )

    /**
     * [phoneImported]: every phone row with an hcId. [fetched]: other apps' records, keyed by
     * hcId. [presentIds]: the ids of every record read, Fitter's own included.
     */
    fun plan(
        phoneImported: List<FoodEntry>,
        fetched: List<Pair<Food, Entry>>,
        presentIds: Set<String>,
        deleteWindow: LongRange,
    ): Plan {
        val delete = ArrayList<FoodEntry>()
        val byHcId = LinkedHashMap<String, FoodEntry>()
        for (row in phoneImported.sortedBy { it.entry.entryId ?: Long.MAX_VALUE }) {
            val id = row.entry.hcId ?: continue
            if (byHcId.putIfAbsent(id, row) != null) delete += row
        }

        val fetchedById = LinkedHashMap<String, Pair<Food, Entry>>()
        for (pair in fetched) {
            val id = pair.second.hcId?.takeIf { it.isNotBlank() } ?: continue
            fetchedById[id] = pair
        }

        val skipDeletes = presentIds.isEmpty() &&
            byHcId.values.any { it.entry.timeInMillis in deleteWindow }
        val insert = ArrayList<Pair<Food, Entry>>()
        var echoes = 0
        for ((id, row) in byHcId) {
            val incoming = fetchedById[id]
            when {
                incoming != null -> if (!sameContent(row, incoming)) {
                    delete += row
                    insert += incoming
                }
                id in presentIds -> echoes++
                row.entry.timeInMillis in deleteWindow && !skipDeletes -> delete += row
            }
        }
        for ((id, pair) in fetchedById) {
            if (id !in byHcId) insert += pair
        }
        return Plan(delete, insert, echoes, skipDeletes)
    }

    private fun sameContent(row: FoodEntry, incoming: Pair<Food, Entry>): Boolean {
        val (food, entry) = incoming
        return row.food == food &&
            row.entry.timeInMillis == entry.timeInMillis &&
            row.entry.calories == entry.calories &&
            row.entry.quantity == entry.quantity &&
            row.entry.quantityType == entry.quantityType
    }
}
