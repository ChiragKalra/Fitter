package com.bruhascended.fitapp.health

import org.junit.Assert.assertEquals
import org.junit.Test

class DailyEnergyBreakdownTest {

    @Test
    fun `partitions the displayed daily total exactly`() {
        val result = DailyEnergyBreakdown.allocate(
            totalCalories = 2176.8f,
            activeCalories = 600.9f,
            activeCaloriesInSessions = 300.9f,
            sessions = listOf(
                DailyEnergyBreakdown.Session("run", 60 * 60 * 1000L),
                DailyEnergyBreakdown.Session("walk", 30 * 60 * 1000L),
            ),
        )

        assertEquals(2176, result.totalCalories)
        assertEquals(300, result.caloriesBySessionId.values.sum())
        assertEquals(300, result.untrackedActiveCalories)
        assertEquals(1576, result.passiveCalories)
    }

    @Test
    fun `keeps all active energy visible when no workout session exists`() {
        val result = DailyEnergyBreakdown.allocate(
            totalCalories = 2176f,
            activeCalories = 421f,
            activeCaloriesInSessions = 0f,
            sessions = emptyList(),
        )

        assertEquals(2176, result.totalCalories)
        assertEquals(421, result.untrackedActiveCalories)
        assertEquals(1755, result.passiveCalories)
    }

    @Test
    fun `never lets session allocations exceed active energy`() {
        val result = DailyEnergyBreakdown.allocate(
            totalCalories = 100f,
            activeCalories = 35f,
            activeCaloriesInSessions = 72f,
            sessions = listOf(
                DailyEnergyBreakdown.Session("a", 1L),
                DailyEnergyBreakdown.Session("b", 1L),
            ),
        )

        assertEquals(35, result.caloriesBySessionId.values.sum())
        assertEquals(65, result.passiveCalories)
        assertEquals(100, result.totalCalories)
    }
}
