package com.bruhascended.fitapp.coach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionVolumeCalculatorTest {

    private val min = 60_000L
    private val garmin = "com.garmin.android.apps.connectmobile"
    private val fit = "com.google.android.apps.fitness"
    private val hevy = "com.hevy"

    private fun session(
        id: String,
        startMin: Long,
        endMin: Long,
        type: Int,
        pkg: String,
        active: Boolean = true,
    ) = SessionInput(id, startMin * min, endMin * min, type, pkg, activelyRecorded = active)

    /** One sample per second from [startMin] (inclusive) to [endMin] (exclusive) at [bpm]. */
    private fun everySecond(startMin: Long, endMin: Long, bpm: Int) =
        (startMin * 60 until endMin * 60).map { HrSample(it * 1000L, bpm) }

    @Test
    fun `strength counts its whole duration and ignores heart rate`() {
        val out = SessionVolumeCalculator.compute(
            listOf(session("gym", 0, 65, 70, hevy)),
            mapOf(garmin to everySecond(0, 65, 150)),
        ).single()
        assertEquals(SessionKind.STRENGTH, out.kind)
        assertEquals(65 * min, out.countedMillis)
        assertEquals(0L, out.overlapMillis)
        assertEquals(true, out.histogram.isEmpty)
    }

    @Test
    fun `cardio time is split by the heart rate held at each moment`() {
        val hr = everySecond(0, 20, 120) + everySecond(20, 30, 150)
        val out = SessionVolumeCalculator.compute(
            listOf(session("run", 0, 30, 56, garmin)),
            mapOf(garmin to hr),
        ).single()
        val zones = HrZones(190) // zone 2 from 114, zone 3 from 133
        assertEquals(20 * min, out.histogram.millisIn(zones, HrZones.Zone.ZONE2))
        assertEquals(10 * min, out.histogram.millisIn(zones, HrZones.Zone.ZONE3_PLUS))
        assertEquals(0L, out.noHrMillis)
        assertEquals(garmin, out.hrSource)
    }

    @Test
    fun `a walk detected inside a run is not counted twice`() {
        val out = SessionVolumeCalculator.compute(
            listOf(
                session("walk", 10, 25, 79, fit, active = false),
                session("run", 0, 40, 56, garmin),
            ),
            mapOf(garmin to everySecond(0, 40, 125)),
        )
        val walk = out[0]
        val run = out[1]
        assertEquals(40 * min, run.countedMillis)
        assertEquals(0L, walk.countedMillis)
        assertEquals(15 * min, walk.overlapMillis)
    }

    @Test
    fun `partially overlapping sessions split the time between them`() {
        val out = SessionVolumeCalculator.compute(
            listOf(
                session("long", 0, 60, 56, garmin),
                session("tail", 50, 80, 79, garmin),
            ),
            mapOf(garmin to everySecond(0, 80, 125)),
        )
        assertEquals(60 * min, out[0].countedMillis)
        assertEquals(30 * min, out[1].countedMillis + out[1].overlapMillis)
        assertEquals(20 * min, out[1].countedMillis)
        val zones = HrZones(190)
        assertEquals(20 * min, out[1].histogram.millisIn(zones, HrZones.Zone.ZONE2))
    }

    @Test
    fun `strength claims time before an overlapping cardio session`() {
        val out = SessionVolumeCalculator.compute(
            listOf(
                session("walk", 0, 60, 79, fit, active = false),
                session("gym", 10, 70, 70, hevy),
            ),
            mapOf(garmin to everySecond(0, 70, 120)),
        )
        assertEquals(60 * min, out[1].countedMillis)
        assertEquals(10 * min, out[0].countedMillis)
    }

    @Test
    fun `the densest heart-rate source wins and sources are never mixed`() {
        val sparseFit = (0 until 30 step 5).map { HrSample(it * min, 170) }
        val out = SessionVolumeCalculator.compute(
            listOf(session("run", 0, 30, 56, fit)),
            mapOf(garmin to everySecond(0, 30, 120), fit to sparseFit),
        ).single()
        assertEquals(garmin, out.hrSource)
        assertEquals(30 * min, out.histogram.millisIn(HrZones(190), HrZones.Zone.ZONE2))
    }

    @Test
    fun `a sparse sample only covers the gap limit and the rest is no heart rate`() {
        val samples = listOf(HrSample(0, 120), HrSample(10 * min, 120))
        val out = SessionVolumeCalculator.compute(
            listOf(session("walk", 0, 20, 79, garmin)),
            mapOf(garmin to samples),
        ).single()
        val covered = 2 * SessionVolumeCalculator.MAX_SAMPLE_GAP_MILLIS
        assertEquals(covered, out.histogram.totalMillis)
        assertEquals(20 * min - covered, out.noHrMillis)
    }

    @Test
    fun `cardio without any heart rate is all no heart rate`() {
        val out = SessionVolumeCalculator.compute(
            listOf(session("run", 0, 45, 56, garmin)),
            emptyMap(),
        ).single()
        assertEquals(45 * min, out.noHrMillis)
        assertNull(out.hrSource)
    }

    @Test
    fun `implausible readings are dropped`() {
        val out = SessionVolumeCalculator.compute(
            listOf(session("run", 0, 10, 56, garmin)),
            mapOf(garmin to everySecond(0, 10, 255)),
        ).single()
        assertEquals(10 * min, out.noHrMillis)
    }

    @Test
    fun `histogram survives a round trip through storage`() {
        val hist = HrHistogram(mapOf(118 to 61_000L, 140 to 30_000L))
        val back = HrHistogram.parse(hist.serialize())
        assertEquals("118:61000,140:30000", back.serialize())
        assertEquals(91_000L, back.totalMillis)
        assertEquals(HrHistogram.EMPTY.totalMillis, HrHistogram.parse("garbage,1:x").totalMillis)
    }
}
