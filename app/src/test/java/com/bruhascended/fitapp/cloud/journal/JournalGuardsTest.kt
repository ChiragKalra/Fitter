package com.bruhascended.fitapp.cloud.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JournalGuardsTest {

    private val monday = 1727337130000L          // 2024-09-26 13:22 IST
    private val tuesday = monday + 86_400_000L
    private val later = monday + 5 * 86_400_000L

    @Test
    fun firstLookPicksAFitterFoodAsSentinelAndTrustsEverything() {
        val v = FoodWipeGuard.evaluate(FoodWipeGuard.State(), setOf("hc:1", "Oats", "Apple"), monday, IST)
        assertFalse(v.wipeDetected)
        assertEquals("Apple", v.state.sentinel)
        assertNull(v.state.trustedFrom)
        assertEquals(monday, v.state.lastCollectAt)
    }

    @Test
    fun importedMealFoodsAreNeverSentinels() {
        assertNull(FoodWipeGuard.evaluate(FoodWipeGuard.State(), setOf("hc:1", "hc:2"), monday, IST).state.sentinel)
    }

    @Test
    fun sentinelStillPresentMeansNoWipe() {
        val prev = FoodWipeGuard.State("Apple", monday, null)
        val v = FoodWipeGuard.evaluate(prev, setOf("Apple", "Banana"), tuesday, IST)
        assertFalse(v.wipeDetected)
        assertEquals("Apple", v.state.sentinel)
        assertNull(v.state.trustedFrom)
    }

    @Test
    fun vanishedSentinelFreezesEveryDayUpToTheLastGoodCollect() {
        val prev = FoodWipeGuard.State("Apple", monday, null)
        val v = FoodWipeGuard.evaluate(prev, setOf("hc:9", "Toast"), later, IST)
        assertTrue(v.wipeDetected)
        assertEquals("2024-09-27", v.state.trustedFrom)
        assertEquals("Toast", v.state.sentinel)
    }

    @Test
    fun freezeNeverMovesBackwards() {
        val prev = FoodWipeGuard.State("Apple", monday, trustedFrom = "2024-12-01")
        assertEquals("2024-12-01", FoodWipeGuard.evaluate(prev, emptySet(), later, IST).state.trustedFrom)
        val none = FoodWipeGuard.State(null, monday, trustedFrom = "2024-12-01")
        assertEquals("2024-12-01", FoodWipeGuard.evaluate(none, setOf("A"), later, IST).state.trustedFrom)
    }

    @Test
    fun wipeRacingARestoreIsCaughtByTheFirstCollect() {
        val seeded = FoodWipeGuard.seeded(FoodWipeGuard.State(), setOf("Oats", "hc:1"), monday)
        assertEquals("Oats", seeded.sentinel)
        // The Health Connect import emptied the catalogue right after the restore committed.
        val v = FoodWipeGuard.evaluate(seeded, setOf("hc:1"), monday + 60_000L, IST)
        assertTrue(v.wipeDetected)
        assertEquals("2024-09-27", v.state.trustedFrom)
    }

    // ---- weight ----

    private val jan1 = 1704047400000L  // 2024-01-01 00:00 IST
    private val jun1 = 1717180200000L  // 2024-06-01 00:00 IST

    @Test
    fun firstLookAtWeightsRecordsTheEarliestAndFreezesNothing() {
        val v = WeightTrimGuard.evaluate(WeightTrimGuard.State(), jan1, later, IST)
        assertFalse(v.trimDetected)
        assertEquals(jan1, v.state.earliestHc)
        assertNull(v.state.trustedFrom)
    }

    @Test
    fun olderOrUnchangedHistoryIsNotATrim() {
        val prev = WeightTrimGuard.State(earliestHc = jun1)
        assertFalse(WeightTrimGuard.evaluate(prev, jun1, later, IST).trimDetected)
        val older = WeightTrimGuard.evaluate(prev, jan1, later, IST)
        assertFalse(older.trimDetected)
        assertEquals(jan1, older.state.earliestHc)
    }

    @Test
    fun fullImportThatDropsOldWeightsFreezesThemInTheCloud() {
        val prev = WeightTrimGuard.State(earliestHc = jan1)
        val v = WeightTrimGuard.evaluate(prev, jun1 + 3_600_000L, later, IST)
        assertTrue(v.trimDetected)
        assertEquals("2024-06-02", v.state.trustedFrom) // the new earliest day may be cut mid-day
        assertEquals(jun1 + 3_600_000L, v.state.earliestHc)
        // Nothing further: the boundary stays, and the next look is quiet.
        val next = WeightTrimGuard.evaluate(v.state, jun1 + 3_600_000L, later, IST)
        assertFalse(next.trimDetected)
        assertEquals("2024-06-02", next.state.trustedFrom)
    }

    @Test
    fun allHealthConnectWeightsGoneFreezesUpToToday() {
        val v = WeightTrimGuard.evaluate(WeightTrimGuard.State(earliestHc = jan1), null, monday, IST)
        assertTrue(v.trimDetected)
        assertEquals("2024-09-26", v.state.trustedFrom)
        assertFalse(WeightTrimGuard.evaluate(v.state, null, tuesday, IST).trimDetected)
    }

    @Test
    fun restoreSeedsTheEarliestSoAnImmediateTrimIsCaught() {
        val seeded = WeightTrimGuard.seeded(WeightTrimGuard.State(), jan1)
        assertTrue(WeightTrimGuard.evaluate(seeded, jun1, later, IST).trimDetected)
    }

    @Test
    fun itemKeysNeverCollide() {
        val keys = ItemKeys.assign(listOf("a", "a", "a-2"), base = { it }, tiebreak = naturalOrder())
        assertEquals(3, keys.size)
        assertEquals(setOf("a", "a-2", "a-2-2"), keys.keys)
    }

    @Test
    fun dateArithmeticIsLocal() {
        assertEquals("2024-03-01", JournalValues.addDays("2024-02-29", 1, UTC))
        assertEquals("2024-11-04", JournalValues.addDays("2024-11-03", 1, java.util.TimeZone.getTimeZone("America/New_York")))
        assertNull(JournalValues.addDays("2024-13-01", 1, UTC))
        assertEquals("2024-09-27", JournalValues.laterDate("2024-09-27", null))
        assertEquals("2024-10-01", JournalValues.laterDate("2024-09-27", "2024-10-01"))
    }
}
