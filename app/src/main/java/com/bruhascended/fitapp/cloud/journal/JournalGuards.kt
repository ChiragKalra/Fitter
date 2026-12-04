package com.bruhascended.fitapp.cloud.journal

import android.content.Context
import com.bruhascended.fitapp.cloud.CloudKeys
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.TimeZone

/**
 * Stops a local wipe of the food journal from being uploaded as "the user deleted everything".
 *
 * The full Health Connect nutrition import used to be exactly that: it ran `clearAllFoodData()`,
 * emptying the food journal and the whole catalogue, on every first sync, expired token or schema
 * bump. It now reconciles instead (`FoodEntryRepository.reconcileJournalWithHealthConnect`) and
 * never touches meals logged in Fitter. This guard stays as the safety net for any other wipe, since
 * the phone is the source of truth and the next upload would copy the loss into the cloud.
 *
 * The signal is the catalogue. Nothing in the app deletes a Food row except `clearAllFoodData()`;
 * deleting an entry leaves its food behind. So once a food logged in Fitter (a "sentinel") has
 * been seen, its disappearance means a wipe, never a user action.
 *
 * On a wipe, every day up to and including the day of the last collect before it is frozen. The
 * section stops uploading those days and stops deleting them, and the cloud keeps the journal as
 * it was. Later days upload as usual. The freeze is permanent for this install and account.
 */
internal object FoodWipeGuard {

    data class State(
        val sentinel: String? = null,
        val lastCollectAt: Long? = null,
        /** First date the food journal may upload, or null while nothing has been frozen. */
        val trustedFrom: String? = null,
    )

    data class Verdict(val state: State, val wipeDetected: Boolean)

    /** Evaluates the catalogue as it is now, at [now], and returns the state to keep. */
    fun evaluate(prev: State, foodNames: Set<String>, now: Long, zone: TimeZone = TimeZone.getDefault()): Verdict {
        val wiped = prev.sentinel != null && prev.sentinel !in foodNames
        val trustedFrom = if (wiped) {
            val lastGood = CloudKeys.day(prev.lastCollectAt ?: now, zone)
            JournalValues.laterDate(prev.trustedFrom, JournalValues.addDays(lastGood, 1, zone))
        } else {
            prev.trustedFrom
        }
        val sentinel = prev.sentinel?.takeIf { it in foodNames } ?: pickSentinel(foodNames)
        return Verdict(State(sentinel, now, trustedFrom), wiped)
    }

    /**
     * The state right after a restore. [present] are foods known to be on the phone when the
     * restore committed, so a wipe racing the restore is caught by the first collect after it.
     */
    fun seeded(prev: State, present: Set<String>, now: Long): State =
        State(sentinel = pickSentinel(present) ?: prev.sentinel, lastCollectAt = now, trustedFrom = prev.trustedFrom)

    /** A food logged in Fitter. Health Connect's one-off meal foods are recreated by every import. */
    fun pickSentinel(foodNames: Set<String>): String? =
        foodNames.filterNot(FoodCodec::isImportedFood).minOrNull()
}

/**
 * Stops Health Connect's trimming of old weights from being uploaded as deletions.
 *
 * A full weight import (`WeightEntryRepository.replaceFromHealthConnect`: the first sync of an
 * install, or an expired changes token) deletes EVERY Health Connect weight on the phone and
 * re-reads 120 days. Manual weights survive. So HC weights older than the window vanish from the
 * phone, including ones a restore just brought back, though they have not gone anywhere.
 *
 * The signal is the earliest HC weight on the phone moving later. Once it does, days before the
 * new earliest stay as they are in the cloud. That covers the day it is on, which may be cut
 * mid-day. A false alarm, such as the user deleting their oldest synced weight, only freezes
 * older days, which cannot lose anything.
 */
internal object WeightTrimGuard {

    data class State(
        /** Earliest Health Connect weight seen on the phone at the last look (epoch ms). */
        val earliestHc: Long? = null,
        val trustedFrom: String? = null,
    )

    data class Verdict(val state: State, val trimDetected: Boolean)

    fun evaluate(prev: State, earliestHcNow: Long?, now: Long, zone: TimeZone = TimeZone.getDefault()): Verdict {
        val base = prev.earliestHc
        val trimmed = base != null && (earliestHcNow == null || earliestHcNow > base)
        val trustedFrom = if (trimmed) {
            val boundary = earliestHcNow?.let { JournalValues.addDays(CloudKeys.day(it, zone), 1, zone) }
                ?: CloudKeys.day(now, zone)
            JournalValues.laterDate(prev.trustedFrom, boundary)
        } else {
            prev.trustedFrom
        }
        return Verdict(State(earliestHcNow, trustedFrom), trimmed)
    }

    /** After a restore: the earliest HC weight known to be on the phone when it committed. */
    fun seeded(prev: State, earliestHc: Long?): State =
        State(earliestHc = listOfNotNull(prev.earliestHc, earliestHc).minOrNull(), trustedFrom = prev.trustedFrom)
}

/**
 * The journal sections' own bookkeeping, per account, in [Context.getNoBackupFilesDir]. It is kept
 * out of Android backup for the reason CloudSyncState is: restored onto a new phone, the wipe
 * guard would read the fresh, empty catalogue as a wipe and freeze the whole journal.
 *
 * - `foodGuard`: [FoodWipeGuard.State].
 * - `weightGuard`: [WeightTrimGuard.State].
 * - `catalogue`: the last catalogue collected, so a wipe can't shrink the cloud catalogue either
 *   (see FoodCatalogueSection).
 */
internal class JournalLocalState private constructor(private val file: File) {

    private val lock = Any()

    private fun read(): JSONObject = synchronized(lock) {
        runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }
    }

    private fun write(root: JSONObject) = synchronized(lock) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(root.toString())
        if (!tmp.renameTo(file)) {
            file.writeText(root.toString())
            tmp.delete()
        }
    }

    private fun update(uid: String, block: (JSONObject) -> Unit) = synchronized(lock) {
        val root = read()
        val acc = root.optJSONObject(uid) ?: JSONObject().also { root.put(uid, it) }
        block(acc)
        write(root)
    }

    fun foodGuard(uid: String): FoodWipeGuard.State {
        val o = read().optJSONObject(uid)?.optJSONObject(KEY_FOOD_GUARD) ?: return FoodWipeGuard.State()
        return FoodWipeGuard.State(
            sentinel = o.optString("sentinel").takeIf { o.has("sentinel") },
            lastCollectAt = o.optLong("lastCollectAt", 0L).takeIf { it > 0L },
            trustedFrom = o.optString("trustedFrom").takeIf { o.has("trustedFrom") },
        )
    }

    fun putFoodGuard(uid: String, s: FoodWipeGuard.State) = update(uid) { acc ->
        acc.put(KEY_FOOD_GUARD, JSONObject().apply {
            s.sentinel?.let { put("sentinel", it) }
            s.lastCollectAt?.let { put("lastCollectAt", it) }
            s.trustedFrom?.let { put("trustedFrom", it) }
        })
    }

    fun weightGuard(uid: String): WeightTrimGuard.State {
        val o = read().optJSONObject(uid)?.optJSONObject(KEY_WEIGHT_GUARD) ?: return WeightTrimGuard.State()
        return WeightTrimGuard.State(
            earliestHc = o.optLong("earliestHc", Long.MIN_VALUE).takeIf { o.has("earliestHc") },
            trustedFrom = o.optString("trustedFrom").takeIf { o.has("trustedFrom") },
        )
    }

    fun putWeightGuard(uid: String, s: WeightTrimGuard.State) = update(uid) { acc ->
        acc.put(KEY_WEIGHT_GUARD, JSONObject().apply {
            s.earliestHc?.let { put("earliestHc", it) }
            s.trustedFrom?.let { put("trustedFrom", it) }
        })
    }

    fun catalogue(uid: String): Map<String, Any> =
        read().optJSONObject(uid)?.optJSONObject(KEY_CATALOGUE)?.let(::toMap).orEmpty()

    fun putCatalogue(uid: String, catalogue: Map<String, Any>) = update(uid) { acc ->
        acc.put(KEY_CATALOGUE, fromValue(catalogue))
    }

    companion object {
        private const val KEY_FOOD_GUARD = "foodGuard"
        private const val KEY_CATALOGUE = "catalogue"
        private const val KEY_WEIGHT_GUARD = "weightGuard"

        @Volatile
        private var instance: JournalLocalState? = null

        fun get(context: Context): JournalLocalState = instance ?: synchronized(this) {
            instance ?: JournalLocalState(
                File(context.applicationContext.noBackupFilesDir, "cloud_journal_state.json")
            ).also { instance = it }
        }

        private fun fromValue(v: Any?): Any = when (v) {
            is Map<*, *> -> JSONObject().apply { v.forEach { (k, x) -> if (x != null) put(k.toString(), fromValue(x)) } }
            is List<*> -> JSONArray().apply { v.forEach { if (it != null) put(fromValue(it)) } }
            else -> v ?: JSONObject.NULL
        }

        private fun toMap(o: JSONObject): Map<String, Any> {
            val out = LinkedHashMap<String, Any>()
            for (k in o.keys()) toValue(o.get(k))?.let { out[k] = it }
            return out
        }

        private fun toValue(v: Any?): Any? = when (v) {
            is JSONObject -> toMap(v)
            is JSONArray -> (0 until v.length()).mapNotNull { toValue(v.get(it)) }
            is Int -> v.toLong()
            JSONObject.NULL, null -> null
            else -> v
        }
    }
}
