package com.bruhascended.fitapp.cloud.journal

import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.food.types.QuantityType
import java.util.EnumMap
import java.util.TimeZone

/**
 * What Firebase Realtime Database hands back after storing a value, so codec tests read their
 * payloads the way a restore will:
 * - every whole number comes back as Long, even one written as the Double 2.0;
 * - a list is stored as a map keyed "0", "1", ... and returned as a List, and so is any map whose
 *   keys look like array indices;
 * - nulls and empty maps are not stored.
 *
 * Throws if the value is not a legal Firebase value or a key is illegal, so the round trip also
 * checks the payload is storable.
 */
object FirebaseSim {

    private val FORBIDDEN = setOf('.', '#', '$', '[', ']', '/')
    private val INDEX = Regex("0|[1-9][0-9]*")

    fun roundTrip(v: Any?): Any? = when (v) {
        null -> null
        is String, is Boolean -> v
        is Int, is Long, is Short, is Byte -> (v as Number).toLong()
        is Double -> {
            require(v.isFinite()) { "non-finite number $v" }
            if (v == Math.floor(v) && kotlin.math.abs(v) < 9.007199254740992E15) v.toLong() else v
        }
        is Map<*, *> -> fromMap(v.entries.associate { (k, x) -> (k as String) to x })
        is List<*> -> fromMap(v.withIndex().associate { (i, x) -> i.toString() to x })
        else -> throw IllegalArgumentException("not a Firebase value: ${v::class.java.name} ($v)")
    }

    fun requireLegalKey(key: String) {
        require(key.isNotEmpty()) { "empty key" }
        require(key.none { it in FORBIDDEN || it.code < 0x20 || it.code == 0x7F }) { "illegal key '$key'" }
        require(key.toByteArray().size <= 768) { "key longer than 768 bytes" }
    }

    private fun fromMap(m: Map<String, Any?>): Any? {
        val out = LinkedHashMap<String, Any>()
        for ((k, x) in m) {
            requireLegalKey(k)
            val stored = roundTrip(x) ?: continue
            if (stored is Map<*, *> && stored.isEmpty()) continue
            out[k] = stored
        }
        if (out.isEmpty()) return null
        if (out.keys.all { INDEX.matches(it) }) {
            val max = out.keys.maxOf { it.toInt() }
            if (max < 2 * out.size) return (0..max).map { out[it.toString()] }
        }
        return out
    }
}

internal val UTC: TimeZone = TimeZone.getTimeZone("UTC")
internal val IST: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

internal fun units(vararg pairs: Pair<QuantityType, Double>): EnumMap<QuantityType, Double> =
    EnumMap<QuantityType, Double>(QuantityType::class.java).apply { pairs.forEach { (k, v) -> put(k, v) } }

internal fun nutrients(vararg pairs: Pair<NutrientType, Double>): EnumMap<NutrientType, Double> =
    EnumMap<NutrientType, Double>(NutrientType::class.java).apply { pairs.forEach { (k, v) -> put(k, v) } }
