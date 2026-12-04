package com.bruhascended.fitapp.cloud.journal

import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.food.types.QuantityType
import com.bruhascended.db.routine.entities.AutoRoutine
import com.bruhascended.db.routine.entities.AutoRoutineItem
import com.bruhascended.db.routine.entities.AutoRoutineWithItems
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.db.weight.entities.WeightEntry
import com.bruhascended.db.weight.types.WeightType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class JournalCodecsTest {

    // ---- weight ----

    private fun assertWeightEquals(expected: WeightEntry, actual: WeightEntry) {
        assertEquals(expected, actual) // weight, type, time, chest, waist
        assertEquals(expected.hcId, actual.hcId)
        assertEquals("Room ids are never restored", 0L, actual.id)
    }

    @Test
    fun manualWeightWithMeasurementsRoundTrips() {
        val w = WeightEntry(weight = 78.4, type = WeightType.Kilogram, timeInMillis = 1727337130123L, chest = 38.5, waist = 32.0, id = 9)
        val p = WeightCodec.entryPayload(w, "in", IST)
        assertEquals(78.4, p["kg"])
        assertEquals("fitter", p["source"])
        assertEquals("in", p["bodyUnit"])
        assertWeightEquals(w.copy(id = 0), WeightCodec.parseEntry(FirebaseSim.roundTrip(p))!!)
    }

    @Test
    fun healthConnectAndPoundWeightsRoundTrip() {
        val hc = WeightEntry(weight = 80.0, type = WeightType.Kilogram, timeInMillis = 1727337130000L, hcId = "garmin-rec-1")
        val lb = WeightEntry(weight = 172.5, type = WeightType.Pound, timeInMillis = 1727337130000L)
        assertWeightEquals(hc, WeightCodec.parseEntry(FirebaseSim.roundTrip(WeightCodec.entryPayload(hc, "cm", UTC)))!!)
        assertWeightEquals(lb, WeightCodec.parseEntry(FirebaseSim.roundTrip(WeightCodec.entryPayload(lb, "cm", UTC)))!!)
        val p = WeightCodec.entryPayload(hc, "cm", UTC)
        assertEquals("healthConnect", p["source"])
        assertFalse("no measurements, so no unit", p.containsKey("bodyUnit"))
        assertEquals(172.5 * 0.45359237, WeightCodec.entryPayload(lb, null, UTC)["kg"] as Double, 1e-12)
    }

    @Test
    fun weightDayRoundTrips() {
        val rows = listOf(
            WeightEntry(78.4, WeightType.Kilogram, 1727337130000L),
            WeightEntry(78.2, WeightType.Kilogram, 1727337130000L),
            WeightEntry(78.3, WeightType.Kilogram, 1727340000000L, hcId = "g/1"),
        )
        val payload = WeightCodec.dayPayloads(rows, "in", IST).values.single()
        val back = WeightCodec.parseDay(FirebaseSim.roundTrip(payload)).sortedWith(compareBy({ it.timeInMillis }, { it.weight }))
        assertEquals(rows.sortedWith(compareBy({ it.timeInMillis }, { it.weight })), back)
    }

    // ---- score ----

    @Test
    fun scoreRoundTripsOntoTheDateKey() {
        val midnight = 1727289000000L // 2024-09-26 00:00 IST
        val s = DailyScore(dateMillis = midnight, fitness = 4, diet = 2, productivity = 3, passion = 1, wellness = 0, note = "long run", id = 12)
        val p = ScoreCodec.payload(s)
        assertEquals(50, p["total"])
        val back = ScoreCodec.parse(FirebaseSim.roundTrip(p), "2024-09-26", IST)!!
        assertEquals(s.copy(id = 0), back)
    }

    @Test
    fun scoreKeepsItsDateAfterATimeZoneMove() {
        val istMidnight = 1727289000000L
        val back = ScoreCodec.parse(ScoreCodec.payload(DailyScore(dateMillis = istMidnight, fitness = 1)), "2024-09-26", UTC)!!
        assertEquals(1727308800000L, back.dateMillis) // 2024-09-26 00:00 UTC
    }

    @Test
    fun oneScorePerDayWithTheLaterWriteWinning() {
        val a = DailyScore(dateMillis = 1727289000000L, fitness = 1, id = 1)
        val b = DailyScore(dateMillis = 1727289000000L + 3_600_000L, fitness = 3, id = 2)
        val days = ScoreCodec.dayPayloads(listOf(b, a), IST)
        assertEquals(setOf("2024-09-26"), days.keys)
        assertEquals(3, days.getValue("2024-09-26")["fitness"])
    }

    // ---- routines ----

    private val breakfast = AutoRoutineWithItems(
        routine = AutoRoutine(id = 5, name = "Breakfast oats", hour = 8, minute = 5, daysOfWeek = 1 or 4 or 64, startDate = 1727289000000L, endDate = 1759000000000L, isEnabled = true),
        items = listOf(
            AutoRoutineItem(
                id = 11, routineId = 5, foodName = "Oats", calories = 3.8, entryCalories = 304, quantity = 80.0,
                quantityType = QuantityType.Gram, weightInfo = units(QuantityType.Gram to 1.0),
                nutrientInfo = nutrients(NutrientType.Carbs to 0.6), displayTitle = null,
            ),
            AutoRoutineItem(
                id = 12, routineId = 5, foodName = "hc:9", calories = 90.0, entryCalories = 90, quantity = 1.0,
                quantityType = QuantityType.Gram, weightInfo = units(QuantityType.Gram to 1.0),
                nutrientInfo = nutrients(), displayTitle = "Black coffee",
            ),
        ),
    )

    @Test
    fun routineRoundTripsWithItemsInOrder() {
        val p = RoutineCodec.payload(breakfast, IST)
        assertEquals("08:05", p["time"])
        assertEquals(listOf("Mon", "Wed", "Sun"), p["days"])
        val (routine, items) = RoutineCodec.parse(FirebaseSim.roundTrip(p))!!
        assertEquals(breakfast.routine.copy(id = null), routine)
        assertEquals(breakfast.items.map { it.copy(id = null, routineId = 0L) }, items)
    }

    @Test
    fun routinesAreKeyedByTimeAndName() {
        val all = RoutineCodec.allPayload(listOf(breakfast, breakfast.copy(routine = breakfast.routine.copy(id = 6, daysOfWeek = 2))), IST)
        assertEquals(setOf("0805 Breakfast oats", "0805 Breakfast oats-2"), all.keys)
        all.keys.forEach(FirebaseSim::requireLegalKey)
        assertEquals(2, RoutineCodec.parseAll(FirebaseSim.roundTrip(all)).size)
    }

    @Test
    fun firebaseListsComeBackAsListsOrMaps() {
        assertEquals(listOf("a", "b"), JournalValues.list(listOf("a", null, "b")))
        assertEquals(listOf("a", "b"), JournalValues.list(mapOf("3" to "b", "0" to "a")))
        assertEquals(emptyList<Any>(), JournalValues.list(null))
        assertEquals(2L, JournalValues.long(2.0))
        assertNull(JournalValues.long(2.5))
        assertNull(JournalValues.int(Long.MAX_VALUE))
    }
}
