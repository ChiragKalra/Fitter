package com.bruhascended.fitapp.coach

import kotlin.math.roundToInt

/**
 * Garmin's default heart-rate zones, as a share of max HR: zone 1 is 50–60%, zone 2 60–70%,
 * zone 3 70–80% and so on. Only the two boundaries the Coach needs are kept.
 *
 * Rounded the way Garmin Connect shows them: with a max of 190, zone 2 starts at 114 bpm and zone 3
 * at 133 bpm.
 */
data class HrZones(val maxHr: Int) {

    val zone2FromBpm: Int = (maxHr * ZONE2_FLOOR).roundToInt()
    val zone3FromBpm: Int = (maxHr * ZONE3_FLOOR).roundToInt()

    fun bucketOf(bpm: Int): Zone = when {
        bpm >= zone3FromBpm -> Zone.ZONE3_PLUS
        bpm >= zone2FromBpm -> Zone.ZONE2
        else -> Zone.BELOW_ZONE2
    }

    enum class Zone { BELOW_ZONE2, ZONE2, ZONE3_PLUS }

    companion object {
        const val ZONE2_FLOOR = 0.60
        const val ZONE3_FLOOR = 0.70

        /** Used until any heart rate has been seen. A typical adult's age-predicted max. */
        const val DEFAULT_MAX_HR = 185

        /** Bounds for a typed max HR and for the estimate. */
        const val MIN_MAX_HR = 120
        const val MAX_MAX_HR = 230
    }
}

/**
 * Time spent at each heart rate, in milliseconds keyed by bpm.
 *
 * Stored instead of zone minutes so the zones can change after the fact: re-zoning a histogram is
 * arithmetic, while re-deriving zone minutes would mean reading months of samples from Health
 * Connect again.
 */
class HrHistogram(private val millisByBpm: Map<Int, Long>) {

    val totalMillis: Long = millisByBpm.values.sum()

    val isEmpty: Boolean get() = totalMillis <= 0L

    fun millisIn(zones: HrZones, zone: HrZones.Zone): Long =
        millisByBpm.entries.sumOf { (bpm, ms) -> if (zones.bucketOf(bpm) == zone) ms else 0L }

    /** Time-weighted mean heart rate, or null when empty. */
    fun averageBpm(): Int? {
        if (isEmpty) return null
        val weighted = millisByBpm.entries.sumOf { (bpm, ms) -> bpm.toDouble() * ms }
        return (weighted / totalMillis).roundToInt()
    }

    /**
     * The heart rate that [fraction] of the time was at or below. The 98th percentile is the
     * "peak" used for the max-HR estimate: it ignores a few seconds of optical-sensor spikes.
     */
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
