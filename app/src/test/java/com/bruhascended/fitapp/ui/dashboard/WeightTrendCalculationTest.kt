package com.bruhascended.fitapp.ui.dashboard

import com.bruhascended.db.weight.entities.WeightEntry
import com.bruhascended.db.weight.types.WeightType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class WeightTrendCalculationTest {

    private val oneDay = 24 * 60 * 60 * 1000L

    @Test
    fun testEmptyWeightsReturnsEmpty() {
        val rangeStart = 1780000000000L
        val days = listOf(rangeStart, rangeStart + oneDay, rangeStart + 2 * oneDay)

        val deltas = TrendDataCalculator.realWeightDelta(days, emptyList())
        val absolutes = TrendDataCalculator.realWeightAbsolute(days, emptyList())

        assertTrue(deltas.isEmpty())
        assertTrue(absolutes.isEmpty())
    }

    @Test
    fun testBaselineWithWeightLoggedOnFirstDay() {
        val rangeStart = 1780000000000L
        val days = listOf(rangeStart, rangeStart + oneDay, rangeStart + 2 * oneDay, rangeStart + 3 * oneDay)

        val weights = listOf(
            WeightEntry(90.0, WeightType.Kilogram, rangeStart - 5 * oneDay, id = 1),
            WeightEntry(88.0, WeightType.Kilogram, rangeStart, id = 2), // Logged on first day of range
            WeightEntry(87.0, WeightType.Kilogram, rangeStart + 2 * oneDay, id = 3)
        )

        val deltas = TrendDataCalculator.realWeightDelta(days, weights)
        val absolutes = TrendDataCalculator.realWeightAbsolute(days, weights)

        // Baseline weight should be the one logged on rangeStart (88.0 kg)
        // inRange weights are rangeStart (88.0) and rangeStart + 2 days (87.0)
        assertEquals(2, deltas.size)
        assertEquals(2, absolutes.size)

        // Point 1: first day
        assertEquals(rangeStart, absolutes[0].time)
        assertEquals(88.0f, absolutes[0].value, 0.01f)
        assertEquals(rangeStart, deltas[0].time)
        assertEquals(0.0f, deltas[0].value, 0.01f)

        // Point 2: third day
        assertEquals(rangeStart + 2 * oneDay, absolutes[1].time)
        assertEquals(87.0f, absolutes[1].value, 0.01f)
        assertEquals(rangeStart + 2 * oneDay, deltas[1].time)
        assertEquals(-1.0f, deltas[1].value, 0.01f)
    }

    @Test
    fun testBaselineWithWeightLoggedBeforeFirstDay() {
        val rangeStart = 1780000000000L
        val days = listOf(rangeStart, rangeStart + oneDay, rangeStart + 2 * oneDay)

        val weights = listOf(
            WeightEntry(90.0, WeightType.Kilogram, rangeStart - 2 * oneDay, id = 1),
            WeightEntry(88.0, WeightType.Kilogram, rangeStart + 2 * oneDay, id = 2)
        )

        val deltas = TrendDataCalculator.realWeightDelta(days, weights)
        val absolutes = TrendDataCalculator.realWeightAbsolute(days, weights)

        // Baseline weight should be 90.0 kg (latest logged before or on rangeStart)
        // Only rangeStart + 2 days (88.0) is in range
        assertEquals(1, deltas.size)
        assertEquals(1, absolutes.size)

        assertEquals(rangeStart + 2 * oneDay, absolutes[0].time)
        assertEquals(88.0f, absolutes[0].value, 0.01f)
        assertEquals(rangeStart + 2 * oneDay, deltas[0].time)
        assertEquals(-2.0f, deltas[0].value, 0.01f)
    }

    @Test
    fun testDeltasAlwaysMatchAbsoluteMinusBaseline() {
        val rangeStart = 1780000000000L
        val days = (0 until 30).map { rangeStart + it * oneDay }

        val weights = listOf(
            WeightEntry(85.0, WeightType.Kilogram, rangeStart - 10 * oneDay, id = 1),
            WeightEntry(84.0, WeightType.Kilogram, rangeStart + 5 * oneDay, id = 2),
            WeightEntry(86.5, WeightType.Kilogram, rangeStart + 12 * oneDay, id = 3),
            WeightEntry(83.0, WeightType.Kilogram, rangeStart + 25 * oneDay, id = 4)
        )

        val deltas = TrendDataCalculator.realWeightDelta(days, weights)
        val absolutes = TrendDataCalculator.realWeightAbsolute(days, weights)

        val baseline = 85.0f // Weight on rangeStart - 10 days is chosen as baseline because it is the latest before rangeStart

        assertEquals(3, deltas.size)
        assertEquals(3, absolutes.size)

        for (i in deltas.indices) {
            val delta = deltas[i].value
            val absolute = absolutes[i].value
            assertEquals(absolute - baseline, delta, 0.001f)
        }
    }
}
