package com.bruhascended.fitapp.cloud.journal

import com.bruhascended.fitapp.cloud.CloudKeys
import java.security.MessageDigest
import java.util.Calendar
import java.util.EnumMap
import java.util.TimeZone
import kotlin.math.roundToLong

/**
 * Helpers for building journal payloads and for reading them back.
 *
 * Reading is lenient on purpose. Firebase returns every whole number as Long, so a Double written
 * as 2.0 comes back as 2L. It returns a map keyed "0", "1", ... as a List. It drops nulls and empty
 * maps. Nothing in this file touches Android, so the codecs that use it run as plain JVM tests.
 */
internal object JournalValues {

    /** A map without null values (Firebase treats null as delete), non-finite numbers or empty children. */
    fun compact(vararg pairs: Pair<String, Any?>): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for ((k, v) in pairs) {
            when (v) {
                null -> Unit
                is Double -> CloudKeys.num(v)?.let { out[k] = it }
                is Float -> floatToDouble(v)?.let { out[k] = it }
                is Map<*, *> -> if (v.isNotEmpty()) out[k] = v
                is List<*> -> if (v.isNotEmpty()) out[k] = v
                else -> out[k] = v
            }
        }
        return out
    }

    /**
     * A Float as the Double with the same shortest decimal form, so 2345.6f is stored as 2345.6 and
     * not as 2345.60009765625. It still converts back to exactly the same Float.
     */
    fun floatToDouble(v: Float): Double? = v.takeIf { it.isFinite() }?.toString()?.toDouble()

    @Suppress("UNCHECKED_CAST")
    fun map(v: Any?): Map<String, Any?>? = v as? Map<String, Any?>

    fun str(v: Any?): String? = v as? String

    fun long(v: Any?): Long? = when (v) {
        is Long -> v
        is Int -> v.toLong()
        is Short -> v.toLong()
        is Byte -> v.toLong()
        is Number -> v.toDouble().takeIf { it.isFinite() && it == Math.floor(it) }?.toLong()
        else -> null
    }

    fun int(v: Any?): Int? = long(v)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()

    fun dbl(v: Any?): Double? = (v as? Number)?.toDouble()?.takeIf { it.isFinite() }

    fun bool(v: Any?): Boolean? = v as? Boolean

    /** A Firebase list, whether it comes back as a List (possibly with null holes) or as a sparse Map. */
    fun list(v: Any?): List<Any> = when (v) {
        is List<*> -> v.filterNotNull()
        is Map<*, *> -> v.entries
            .sortedBy { (it.key as? String)?.toIntOrNull() ?: Int.MAX_VALUE }
            .mapNotNull { it.value }
        else -> emptyList()
    }

    /**
     * Enums are stored by NAME, never by ordinal. Room persists several of them by ordinal, so the
     * cloud copy must not depend on declaration order. An unknown name gives null.
     */
    inline fun <reified E : Enum<E>> enumByName(v: Any?): E? {
        val name = v as? String ?: return null
        return enumValues<E>().firstOrNull { it.name == name }
    }

    /** An enum-keyed map as `{ "Name": value }`, without non-finite values. */
    fun <E : Enum<E>> enumMapPayload(m: Map<E, Double>, round: Boolean = false): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for ((k, v) in m) {
            val value = CloudKeys.num(v) ?: continue
            out[k.name] = if (round) round3(value) else value
        }
        return out
    }

    /** Reads [enumMapPayload] back, skipping names this build does not know. */
    inline fun <reified E : Enum<E>> enumMapOf(v: Any?): EnumMap<E, Double> {
        val out = EnumMap<E, Double>(E::class.java)
        map(v)?.forEach { (k, x) ->
            val e = enumByName<E>(k) ?: return@forEach
            dbl(x)?.let { out[e] = it }
        }
        return out
    }

    /** Rounds a derived quantity for readability. Never used on a value that is read back. */
    fun round3(v: Double): Double = if (!v.isFinite() || kotlin.math.abs(v) > 1e12) v else (v * 1000.0).roundToLong() / 1000.0

    /** [days] after the local date [key], as a date key, or null if [key] is malformed. DST-safe. */
    fun addDays(key: String, days: Int, zone: TimeZone = TimeZone.getDefault()): String? {
        val start = CloudKeys.dayStart(key, zone) ?: return null
        val cal = Calendar.getInstance(zone).apply {
            timeInMillis = start
            add(Calendar.DAY_OF_MONTH, days)
        }
        return CloudKeys.day(cal.timeInMillis, zone)
    }

    /** Local midnight of the day that contains [epochMillis]. */
    fun startOfDay(epochMillis: Long, zone: TimeZone = TimeZone.getDefault()): Long =
        Calendar.getInstance(zone).apply {
            timeInMillis = epochMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    /** Local midnight of the day after the one that starts at [dayStart]. */
    fun nextDayStart(dayStart: Long, zone: TimeZone = TimeZone.getDefault()): Long =
        Calendar.getInstance(zone).apply {
            timeInMillis = dayStart
            add(Calendar.DAY_OF_MONTH, 1)
        }.timeInMillis

    fun today(zone: TimeZone = TimeZone.getDefault()): String = CloudKeys.day(System.currentTimeMillis(), zone)

    /** The later of two date keys (they sort lexicographically); null only if both are. */
    fun laterDate(a: String?, b: String?): String? = when {
        a == null -> b
        b == null -> a
        else -> maxOf(a, b)
    }

    fun shortHash(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(6).joinToString("") { "%02x".format(it) }
}

/**
 * Stable keys for the items of one day.
 *
 * Room ids are never used. [com.bruhascended.db.activity.entities.ActivityEntry.id] is reassigned
 * on every full Health Connect resync, and every id changes after a reinstall. Keys come from
 * content instead, so the same journal always yields the same keys and a restore reproduces them:
 * - `hc-{hcId}` for rows imported from Health Connect (the HC record id is stable);
 * - `t{epochMs}` for rows logged in Fitter, with `-2`, `-3`, ... when several share a millisecond.
 */
internal object ItemKeys {

    fun hc(hcId: String): String = "hc-" + CloudKeys.safe(hcId)

    fun time(epochMillis: Long): String = "t$epochMillis"

    /**
     * Keys [rows] by [base]. Rows that share a base are ordered by [tiebreak] and numbered, so the
     * result does not depend on the order the rows came in.
     */
    fun <T> assign(rows: List<T>, base: (T) -> String, tiebreak: Comparator<in T>): LinkedHashMap<String, T> {
        val out = LinkedHashMap<String, T>()
        rows.groupBy(base).toSortedMap().forEach { (b, group) ->
            group.sortedWith(tiebreak).forEachIndexed { i, row ->
                var key = if (i == 0) b else "$b-${i + 1}"
                var n = i + 1
                while (out.containsKey(key)) key = "$b-${++n}"
                out[key] = row
            }
        }
        return out
    }
}

/** A counted set: [remove] succeeds as many times as the key was added. */
internal class Multiset(keys: Iterable<String> = emptyList()) {
    private val counts = HashMap<String, Int>()

    init {
        keys.forEach(::add)
    }

    fun add(key: String) {
        counts[key] = (counts[key] ?: 0) + 1
    }

    /** Takes one [key] out; false if there was none left. */
    fun remove(key: String): Boolean {
        val c = counts[key] ?: return false
        if (c <= 1) counts.remove(key) else counts[key] = c - 1
        return true
    }
}
