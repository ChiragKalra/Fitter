package com.bruhascended.fitapp.coach

import kotlin.math.max
import kotlin.math.min

/** A Health Connect exercise session, reduced to what the weekly Coach needs. */
data class SessionInput(
    val id: String,
    val startMillis: Long,
    val endMillis: Long,
    val exerciseType: Int,
    val sourcePackage: String,
    val title: String? = null,
    /** False for sessions an app detected on its own, such as Google Fit's automatic walks. */
    val activelyRecorded: Boolean = true,
) {
    val durationMillis: Long get() = max(0L, endMillis - startMillis)
}

data class HrSample(val timeMillis: Long, val bpm: Int)

enum class SessionKind(val storageKey: String) {
    STRENGTH("strength"),
    CARDIO("cardio");

    companion object {
        fun fromStorageKey(key: String?): SessionKind =
            entries.firstOrNull { it.storageKey == key } ?: CARDIO
    }
}

/** What one session contributes, after overlaps with other sessions are removed. */
data class SessionVolume(
    val input: SessionInput,
    val kind: SessionKind,
    val countedMillis: Long,
    val overlapMillis: Long,
    /** Cardio only: counted time per bpm. */
    val histogram: HrHistogram,
    /** Cardio only: counted time no heart-rate sample covered. */
    val noHrMillis: Long,
    val hrSource: String?,
)

/**
 * Turns sessions and heart-rate samples into per-session strength time and heart-rate histograms.
 *
 * Three rules keep the totals honest:
 *
 * 1. NOTHING IS COUNTED TWICE. Garmin, Hevy and Google Fit can each log the same stretch of time
 *    (Fit auto-detects a walk in the middle of a Garmin run, say). Sessions claim time in priority
 *    order and a later session only gets what is still unclaimed. Strength claims first, so a walk
 *    Fit detects between sets never turns gym time into cardio.
 * 2. ONE HEART-RATE SOURCE PER SESSION. Google Fit mirrors Garmin's samples; merging the two would
 *    not double the time (time comes from the session) but would interleave two devices' readings.
 *    The source with the most samples inside the session is used on its own.
 * 3. A SAMPLE ONLY SPEAKS FOR THE NEXT [MAX_SAMPLE_GAP_MILLIS]. Workout recording is about one
 *    sample a second; all-day monitoring is far sparser. Time no sample covers is reported as
 *    "no heart rate", never guessed into a zone.
 */
object SessionVolumeCalculator {

    /** How long a single heart-rate sample is assumed to hold. */
    const val MAX_SAMPLE_GAP_MILLIS = 2L * 60L * 1000L

    /** Readings outside this range are sensor noise. */
    private const val MIN_VALID_BPM = 30
    private const val MAX_VALID_BPM = 240

    /** Health Connect `EXERCISE_TYPE_*` values that count as hypertrophy training. */
    val STRENGTH_TYPES: Set<Int> = setOf(
        13, // CALISTHENICS
        70, // STRENGTH_TRAINING
        81, // WEIGHTLIFTING
    )

    fun kindOf(exerciseType: Int): SessionKind =
        if (exerciseType in STRENGTH_TYPES) SessionKind.STRENGTH else SessionKind.CARDIO

    /**
     * @param hrBySource heart-rate samples per originating package, in any order.
     * @return one entry per input session, in the input order.
     */
    fun compute(
        sessions: List<SessionInput>,
        hrBySource: Map<String, List<HrSample>>,
    ): List<SessionVolume> {
        val samples = hrBySource.mapValues { (_, list) ->
            list.asSequence()
                .filter { it.bpm in MIN_VALID_BPM..MAX_VALID_BPM }
                .sortedBy { it.timeMillis }
                .toList()
        }.filterValues { it.isNotEmpty() }

        val claimed = IntervalSet()
        val byId = HashMap<SessionInput, SessionVolume>()
        for (session in sessions.sortedWith(PRIORITY)) {
            val kind = kindOf(session.exerciseType)
            val pieces = claimed.subtractFrom(session.startMillis, session.endMillis)
            claimed.addAll(pieces)
            val counted = pieces.sumOf { it.end - it.start }
            val overlap = session.durationMillis - counted

            if (kind == SessionKind.STRENGTH) {
                byId[session] = SessionVolume(
                    input = session,
                    kind = kind,
                    countedMillis = counted,
                    overlapMillis = overlap,
                    histogram = HrHistogram.EMPTY,
                    noHrMillis = 0L,
                    hrSource = null,
                )
                continue
            }

            val source = pickHrSource(session, samples)
            val acc = HashMap<Int, Long>()
            var covered = 0L
            if (source != null) {
                val list = samples.getValue(source)
                for (piece in pieces) covered += integrate(list, piece.start, piece.end, acc)
            }
            byId[session] = SessionVolume(
                input = session,
                kind = kind,
                countedMillis = counted,
                overlapMillis = overlap,
                histogram = HrHistogram(acc),
                noHrMillis = counted - covered,
                hrSource = source?.takeIf { covered > 0L },
            )
        }
        return sessions.map { byId.getValue(it) }
    }

    /**
     * Strength first; then sessions a person started over ones an app guessed; then the longer
     * one, so a full run keeps its time and a short auto-walk inside it gets the remainder.
     */
    private val PRIORITY = compareBy<SessionInput>(
        { kindOf(it.exerciseType) != SessionKind.STRENGTH },
        { !it.activelyRecorded },
        { -it.durationMillis },
        { it.startMillis },
        { it.id },
    )

    /** The source with the most samples inside the session; the session's own app wins a tie. */
    private fun pickHrSource(session: SessionInput, samples: Map<String, List<HrSample>>): String? {
        var best: String? = null
        var bestCount = 0
        for ((pkg, list) in samples) {
            val count = countInRange(list, session.startMillis, session.endMillis)
            if (count == 0) continue
            if (count > bestCount || (count == bestCount && pkg == session.sourcePackage)) {
                best = pkg
                bestCount = count
            }
        }
        return best
    }

    private fun countInRange(list: List<HrSample>, from: Long, to: Long): Int =
        lowerBound(list, to) - lowerBound(list, from)

    /** Index of the first sample at or after [time]. */
    private fun lowerBound(list: List<HrSample>, time: Long): Int {
        var lo = 0
        var hi = list.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (list[mid].timeMillis < time) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /**
     * Adds the time each sample holds inside `[from, to)` to [acc]; returns the time covered.
     * A sample holds until the next one, or for [MAX_SAMPLE_GAP_MILLIS], whichever comes first.
     */
    private fun integrate(list: List<HrSample>, from: Long, to: Long, acc: MutableMap<Int, Long>): Long {
        var covered = 0L
        var i = lowerBound(list, from - MAX_SAMPLE_GAP_MILLIS)
        while (i < list.size && list[i].timeMillis < to) {
            val sample = list[i]
            val next = if (i + 1 < list.size) list[i + 1].timeMillis else Long.MAX_VALUE
            val segStart = max(sample.timeMillis, from)
            val segEnd = min(min(next, sample.timeMillis + MAX_SAMPLE_GAP_MILLIS), to)
            if (segEnd > segStart) {
                val ms = segEnd - segStart
                acc[sample.bpm] = (acc[sample.bpm] ?: 0L) + ms
                covered += ms
            }
            i++
        }
        return covered
    }

    /** Half-open `[start, end)`. */
    private data class Span(val start: Long, val end: Long)

    /** Disjoint spans, sorted. Sessions per refresh number in the tens, so a list is plenty. */
    private class IntervalSet {
        private val items = mutableListOf<Span>()

        /** Parts of `[start, end)` not yet in the set. */
        fun subtractFrom(start: Long, end: Long): List<Span> {
            if (end <= start) return emptyList()
            val out = mutableListOf<Span>()
            var cursor = start
            for (r in items) {
                if (r.end <= cursor) continue
                if (r.start >= end) break
                if (r.start > cursor) out += Span(cursor, r.start)
                cursor = max(cursor, r.end)
                if (cursor >= end) break
            }
            if (cursor < end) out += Span(cursor, end)
            return out
        }

        fun addAll(spans: List<Span>) {
            if (spans.isEmpty()) return
            items.addAll(spans)
            items.sortBy { it.start }
            val merged = mutableListOf<Span>()
            for (r in items) {
                val last = merged.lastOrNull()
                if (last != null && r.start <= last.end) {
                    merged[merged.size - 1] = Span(last.start, max(last.end, r.end))
                } else {
                    merged += r
                }
            }
            items.clear()
            items.addAll(merged)
        }
    }
}
