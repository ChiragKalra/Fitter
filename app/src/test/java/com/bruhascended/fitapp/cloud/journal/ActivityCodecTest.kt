package com.bruhascended.fitapp.cloud.journal

import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.activity.entities.DayEntry
import com.bruhascended.db.activity.types.ActivityType
import com.bruhascended.db.food.types.MealType
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.food.types.QuantityType
import com.bruhascended.db.weight.types.WeightType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityCodecTest {

    /** [ActivityEntry.equals] skips hcId and id, so compare every persisted field. */
    private fun assertRowEquals(expected: ActivityEntry, actual: ActivityEntry) {
        assertEquals(expected.activity, actual.activity)
        assertEquals(expected.calories, actual.calories)
        assertEquals(expected.startTime, actual.startTime)
        assertEquals(expected.duration, actual.duration)
        assertEquals(expected.distance, actual.distance)
        assertEquals(expected.steps, actual.steps)
        assertEquals(expected.intensity, actual.intensity)
        assertEquals(expected.hcId, actual.hcId)
        assertNull("Room ids are never restored", actual.id)
    }

    private fun roundTrip(a: ActivityEntry): ActivityEntry =
        ActivityCodec.parseEntry(FirebaseSim.roundTrip(ActivityCodec.entryPayload(a, IST)))!!

    @Test
    fun fitterWorkoutRoundTrips() {
        val a = ActivityEntry(ActivityType.Running, 412, 1727337130123L, duration = 2_400_000L, distance = 5.2, steps = 6100, intensity = 3, id = 77)
        assertRowEquals(a, roundTrip(a))
        val p = ActivityCodec.entryPayload(a, IST)
        assertEquals("fitter", p["source"])
        assertEquals("2024-09-26T13:22:10+05:30", p["start"])
        assertEquals("2024-09-26T14:02:10+05:30", p["end"])
    }

    @Test
    fun sparseWorkoutRoundTrips() {
        val a = ActivityEntry(ActivityType.Yoga, 0, 1727337130000L)
        assertRowEquals(a, roundTrip(a))
    }

    @Test
    fun healthConnectAndEstimateRowsRoundTripWithTheirSource() {
        val session = ActivityEntry(ActivityType.StrengthTraining, 250, 1727337130000L, duration = 3_600_000L, hcId = "b1c2:1727337130000")
        val passive = ActivityEntry(ActivityType.PassiveEnergy, 1650, 1727289000000L, hcId = "fitter-passive-energy:1727289000000")
        assertRowEquals(session, roundTrip(session))
        assertRowEquals(passive, roundTrip(passive))
        assertEquals("healthConnect", ActivityCodec.entryPayload(session)["source"])
        assertEquals("estimate", ActivityCodec.entryPayload(passive)["source"])
    }

    @Test
    fun everyActivityTypeIsStoredByNameAndMapsBack() {
        for (type in ActivityType.values()) {
            val a = ActivityEntry(type, 1, 1_000L)
            val p = ActivityCodec.entryPayload(a, UTC)
            assertEquals(type.name, p["type"])
            assertEquals(type, roundTrip(a).activity)
        }
    }

    @Test
    fun anOrdinalOrUnknownNameIsNeverAccepted() {
        val p = ActivityCodec.entryPayload(ActivityEntry(ActivityType.Running, 1, 1_000L), UTC).toMutableMap()
        p["type"] = ActivityType.Running.ordinal.toLong()
        assertNull(ActivityCodec.parseEntry(p))
        p["type"] = "Parkour"
        assertNull(ActivityCodec.parseEntry(p))
    }

    @Test
    fun everyOtherEnumMapsByName() {
        for (e in QuantityType.values()) assertEquals(e, JournalValues.enumByName<QuantityType>(e.name))
        for (e in NutrientType.values()) assertEquals(e, JournalValues.enumByName<NutrientType>(e.name))
        for (e in WeightType.values()) assertEquals(e, JournalValues.enumByName<WeightType>(e.name))
        for (e in MealType.values()) assertEquals(e, JournalValues.enumByName<MealType>(e.name))
        assertNull(JournalValues.enumByName<QuantityType>(0L))
        assertNull(JournalValues.enumByName<QuantityType>("gram"))
    }

    @Test
    fun dayTotalsRoundTripExactlyIncludingFloatKcal() {
        val d = DayEntry(startTime = 1727289000000L, totalCalories = 2345.6f, totalDuration = 5_400_000L, totalDistance = 7.25, totalSteps = 11234)
        val p = ActivityCodec.totalsPayload(d)!!
        assertEquals(2345.6, p["kcal"]) // stored readably, not as 2345.60009765625
        val back = ActivityCodec.parseTotals(FirebaseSim.roundTrip(p), d.startTime)!!
        assertEquals(d, back)
        assertNull(ActivityCodec.totalsPayload(DayEntry(startTime = 0L)))
    }

    @Test
    fun dayPayloadCarriesRowsAndTotalsAndParsesBack() {
        val day = 1727289000000L // 2024-09-26 00:00 IST
        val rows = listOf(
            ActivityEntry(ActivityType.Walking, 120, day + 3_600_000L, duration = 1_800_000L, steps = 3000),
            ActivityEntry(ActivityType.Walking, 120, day + 3_600_000L, duration = 1_800_000L, steps = 3000),
            ActivityEntry(ActivityType.PassiveEnergy, 1700, day, hcId = "fitter-passive-energy:$day"),
        )
        val totals = DayEntry(day, 1940f, 3_600_000L, 0.0, 6000)
        val onlyTotals = DayEntry(day + 86_400_000L, 1700f, 0L, 3.1, 4000)
        val payloads = ActivityCodec.dayPayloads(rows, listOf(totals, onlyTotals), IST)
        assertEquals(listOf("2024-09-26", "2024-09-27"), payloads.keys.toList())

        @Suppress("UNCHECKED_CAST")
        val keys = (payloads.getValue("2024-09-26")["entries"] as Map<String, Any>).keys
        assertEquals(setOf("t${day + 3_600_000L}", "t${day + 3_600_000L}-2", "hc-fitter-passive-energy:$day"), keys)

        val parsed = ActivityCodec.parseDay("2024-09-26", FirebaseSim.roundTrip(payloads.getValue("2024-09-26")), IST)
        assertEquals(3, parsed.rows.size)
        assertEquals(totals, parsed.totals)
        val second = ActivityCodec.parseDay("2024-09-27", FirebaseSim.roundTrip(payloads.getValue("2024-09-27")), IST)
        assertTrue(second.rows.isEmpty())
        assertEquals(onlyTotals, second.totals)
    }

    @Test
    fun activityWindowStartsTheDayAfterTheEarliestImportedRow() {
        assertNull(ActivityWindow.from(null, IST))
        // The importer's first day is cut at an instant, 23:10 here, so it is partial.
        assertEquals("2024-05-30", ActivityWindow.from(1717004400000L, IST)) // 2024-05-29T23:10+05:30
    }
}
