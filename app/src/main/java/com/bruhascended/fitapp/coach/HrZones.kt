package com.bruhascended.fitapp.coach

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Six fixed heart-rate zones, 20 bpm apart, and how much each minute in them is worth.
 *
 * Fixed bpm bands rather than a share of max HR: the user chose simple, stable bands over
 * personalised ones, so no max HR has to be estimated or set.
 *
 * | zone | bpm      | one hour counts as |
 * |------|----------|--------------------|
 * | 0    | < 100    | 15 min (×¼)        |
 * | 1    | 100–119  | 30 min (×½)        |
 * | 2    | 120–139  | 1 h                |
 * | 3    | 140–159  | 2 h                |
 * | 4    | 160–179  | 3 h                |
 * | 5    | ≥ 180    | 4 h                |
 *
 * Zone 3 at twice zone 2 matches the WHO guideline that vigorous minutes are worth two moderate
 * ones; the steeper top end rewards hard work as load. Cardio time with no heart rate is counted
 * as zone 0: whatever it was, it was at least that.
 */
object CardioZones {

    const val COUNT = 6

    /** Lower bound of zones 1..5, in bpm. Zone 0 is everything below the first. */
    val FLOORS: List<Int> = listOf(100, 120, 140, 160, 180)

    /** Load per minute in each zone. */
    val WEIGHTS: List<Double> = listOf(0.25, 0.5, 1.0, 2.0, 3.0, 4.0)

    /** The zone a heart rate falls in, 0..5. */
    fun zoneOf(bpm: Int): Int = FLOORS.count { bpm >= it }

    fun weightedMillis(zone: Int, millis: Long): Long = (millis * WEIGHTS[zone]).roundToLong()

    /** Highest bpm in [zone], or null for the open-ended top zone. */
    fun ceilingOf(zone: Int): Int? = FLOORS.getOrNull(zone)?.minus(1)

    fun floorOf(zone: Int): Int? = if (zone == 0) null else FLOORS[zone - 1]
}

/**
 * Time spent at each heart rate, in milliseconds keyed by bpm.
 *
 * Stored instead of zone minutes so the zones and weights can change after the fact: re-zoning a
 * histogram is arithmetic, while re-deriving it would mean reading months of samples from Health
 * Connect again.
 */
class HrHistogram(private val millisByBpm: Map<Int, Long>) {

    val totalMillis: Long = millisByBpm.values.sum()

    val isEmpty: Boolean get() = totalMillis <= 0L

    /** Time in each of the [CardioZones], index = zone. */
    fun millisByZone(): List<Long> {
        val out = LongArray(CardioZones.COUNT)
        for ((bpm, ms) in millisByBpm) out[CardioZones.zoneOf(bpm)] += ms
        return out.toList()
    }

    /** Time-weighted mean heart rate, or null when empty. */
    fun averageBpm(): Int? {
        if (isEmpty) return null
        val weighted = millisByBpm.entries.sumOf { (bpm, ms) -> bpm.toDouble() * ms }
        return (weighted / totalMillis).roundToInt()
    }

    /** The heart rate that [fraction] of the time was at or below; 0.98 ignores brief sensor spikes. */
    fun percentileBpm(fraction: Double): Int? {
        if (isEmpty) return null
        val threshold = totalMillis * fraction
        var acc = 0L
        for (bpm in millisByBpm.keys.sorted()) {
            acc += millisByBpm.getValue(bpm)
            if (acc >= threshold) return bpm
        }
        return millisByBpm.keys.maxOrNull()
    }

    fun serialize(): String = millisByBpm.entries
        .filter { it.value > 0L }
        .sortedBy { it.key }
        .joinToString(",") { "${it.key}:${it.value}" }

    companion object {
        val EMPTY = HrHistogram(emptyMap())

        /** Lenient: a malformed pair is skipped rather than failing the whole session. */
        fun parse(raw: String?): HrHistogram {
            if (raw.isNullOrBlank()) return EMPTY
            val out = HashMap<Int, Long>()
            for (pair in raw.split(',')) {
                val colon = pair.indexOf(':')
                if (colon <= 0) continue
                val bpm = pair.substring(0, colon).toIntOrNull() ?: continue
                val ms = pair.substring(colon + 1).toLongOrNull() ?: continue
                out[bpm] = (out[bpm] ?: 0L) + ms
            }
            return HrHistogram(out)
        }
    }
}
