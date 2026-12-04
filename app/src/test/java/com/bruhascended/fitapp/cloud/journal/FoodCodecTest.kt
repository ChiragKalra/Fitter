package com.bruhascended.fitapp.cloud.journal

import com.bruhascended.db.food.entities.DayEntry
import com.bruhascended.db.food.entities.Entry
import com.bruhascended.db.food.entities.Food
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.food.types.MealType
import com.bruhascended.db.food.types.NutrientType.Carbs
import com.bruhascended.db.food.types.NutrientType.Fat
import com.bruhascended.db.food.types.NutrientType.Protein
import com.bruhascended.db.food.types.NutrientType.Sodium
import com.bruhascended.db.food.types.QuantityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodCodecTest {

    private val oats = Food(
        foodName = "Oats with milk",
        calories = 3.8,
        weightInfo = units(QuantityType.Gram to 1.0, QuantityType.Cup to 80.0),
        nutrientInfo = nutrients(Carbs to 0.6, Protein to 0.13, Fat to 0.07, Sodium to 0.002),
    )

    private fun assertEntryEquals(expected: Entry, actual: Entry) {
        assertEquals(expected.calories, actual.calories)
        assertEquals(expected.quantity, actual.quantity, 0.0)
        assertEquals(expected.quantityType, actual.quantityType)
        assertEquals(expected.timeInMillis, actual.timeInMillis)
        assertEquals(expected.hcId, actual.hcId)
        assertNull("Room ids are never restored", actual.entryId)
    }

    private fun roundTrip(fe: FoodEntry): Pair<Food, Entry> =
        FoodCodec.parseEntry(FirebaseSim.roundTrip(FoodCodec.entryPayload(fe, IST)))!!

    @Test
    fun fitterEntryRoundTrips() {
        val entry = Entry(calories = 304, quantity = 1.0, quantityType = QuantityType.Cup, timeInMillis = 1727337130123L, entryId = 42)
        val (food, back) = roundTrip(FoodEntry(entry, oats))
        assertEquals(oats, food)
        assertEntryEquals(entry, back)
    }

    @Test
    fun importedEntryRoundTrips() {
        val food = Food(
            foodName = "hc:3f2a-11",
            calories = 512.0,
            weightInfo = units(QuantityType.Gram to 1.0),
            nutrientInfo = nutrients(Protein to 31.5),
            displayTitle = "Chicken rice bowl",
        )
        val entry = Entry(calories = 512, quantity = 1.0, quantityType = QuantityType.Gram, timeInMillis = 1727330000000L, hcId = "3f2a-11")
        val (f, e) = roundTrip(FoodEntry(entry, food))
        assertEquals(food, f)
        assertEntryEquals(entry, e)
    }

    @Test
    fun fractionalQuantityAndWholeDoublesSurviveFirebaseNumberCoercion() {
        // 2.0 is stored by Firebase as the integer 2 and read back as Long.
        val food = oats.copy(calories = 4.0, weightInfo = units(QuantityType.Serving to 150.0))
        val entry = Entry(calories = 600, quantity = 2.0, quantityType = QuantityType.Serving, timeInMillis = 1L)
        val (f, e) = roundTrip(FoodEntry(entry, food))
        assertEquals(food, f)
        assertEntryEquals(entry, e)
    }

    @Test
    fun payloadIsReadable() {
        val entry = Entry(calories = 304, quantity = 1.0, quantityType = QuantityType.Cup, timeInMillis = 1727337130123L)
        val p = FoodCodec.entryPayload(FoodEntry(entry, oats), IST)
        assertEquals("Oats with milk", p["name"])
        assertEquals("Cup", p["unit"])
        assertEquals(304, p["kcal"])
        assertEquals("fitter", p["source"])
        assertEquals("2024-09-26T13:22:10+05:30", p["time"])
        assertEquals(MealType.getMealTypeAt(entry.timeInMillis).name, p["meal"])
        @Suppress("UNCHECKED_CAST")
        val grams = p["nutrientsG"] as Map<String, Any>
        assertEquals(48.0, grams["Carbs"])   // 0.6 g per gram * 80 g
        assertEquals(10.4, grams["Protein"])
        assertEquals(0.16, grams["Sodium"])
        assertFalse(p.containsKey("hcId"))
    }

    @Test
    fun nonFiniteNumbersAreDroppedNotUploaded() {
        val food = oats.copy(nutrientInfo = nutrients(Carbs to Double.NaN, Protein to 0.1), calories = Double.POSITIVE_INFINITY)
        val entry = Entry(calories = 10, quantity = 1.0, quantityType = QuantityType.Gram, timeInMillis = 5L)
        val stored = FirebaseSim.roundTrip(FoodCodec.entryPayload(FoodEntry(entry, food), UTC))
        val (f, _) = FoodCodec.parseEntry(stored)!!
        assertFalse(f.nutrientInfo.containsKey(Carbs))
        assertEquals(0.1, f.nutrientInfo[Protein]!!, 0.0)
    }

    @Test
    fun unknownUnitMakesEntryUnreadableInsteadOfGuessing() {
        val entry = Entry(calories = 1, quantity = 1.0, quantityType = QuantityType.Gram, timeInMillis = 5L)
        val p = FoodCodec.entryPayload(FoodEntry(entry, oats), UTC).toMutableMap()
        p["unit"] = "Bushel"
        assertNull(FoodCodec.parseEntry(p))
        p["unit"] = QuantityType.Gram.ordinal.toLong() // an ordinal is never accepted
        assertNull(FoodCodec.parseEntry(p))
    }

    @Test
    fun dayKeysAreStableUniqueAndIndependentOfOrder() {
        val t = 1727337130123L
        val a = FoodEntry(Entry(100, 1.0, QuantityType.Gram, t, entryId = 1), oats)
        val b = FoodEntry(Entry(200, 2.0, QuantityType.Gram, t, entryId = 2), oats.copy(foodName = "Banana"))
        val c = FoodEntry(Entry(50, 1.0, QuantityType.Gram, t + 1, hcId = "id/with.dots", entryId = 3), oats.copy(foodName = "hc:x"))
        val one = FoodCodec.dayPayloads(listOf(a, b, c), IST)
        val two = FoodCodec.dayPayloads(listOf(c, b, a).map { it.copy(entry = it.entry.copy(entryId = (it.entry.entryId ?: 0) + 100)) }, IST)
        assertEquals("Room ids must not affect keys", one, two)

        @Suppress("UNCHECKED_CAST")
        val entries = one.getValue("2024-09-26")["entries"] as Map<String, Map<String, Any>>
        assertEquals(setOf("t$t", "t$t-2", "hc-id%2Fwith%2Edots"), entries.keys)
        assertEquals("Banana", entries.getValue("t$t")["name"])
        entries.keys.forEach(FirebaseSim::requireLegalKey)
        FirebaseSim.roundTrip(one)
    }

    @Test
    fun dayRoundTripsEveryEntry() {
        val rows = (0 until 5).map { i ->
            FoodEntry(Entry(100 + i, 1.0 + i, QuantityType.Gram, 1727337130000L + i * 60_000L), oats)
        }
        val payload = FoodCodec.dayPayloads(rows, IST).values.single()
        val back = FoodCodec.parseDay(FirebaseSim.roundTrip(payload)).sortedBy { it.second.timeInMillis }
        assertEquals(5, back.size)
        rows.zip(back).forEach { (fe, pair) ->
            assertEquals(fe.food, pair.first)
            assertEntryEquals(fe.entry.copy(entryId = null), pair.second)
        }
    }

    @Test
    fun catalogueRoundTripsAndLeavesOutImportedMealFoods() {
        val custom = Food("My shake", 1.2, units(QuantityType.Serving to 1.0), nutrients(Protein to 0.25), null)
        val titled = Food("Paneer tikka", 2.9, units(QuantityType.Gram to 1.0, QuantityType.Serving to 120.0), nutrients(Fat to 0.2), "Paneer tikka (restaurant)")
        val imported = Food("hc:abc", 400.0, units(QuantityType.Gram to 1.0), nutrients(), "Imported meal")
        val payload = FoodCodec.cataloguePayload(listOf(custom, titled, imported))
        assertEquals(2, payload.size)
        val back = FoodCodec.parseCatalogue(FirebaseSim.roundTrip(payload)).sortedBy { it.foodName }
        assertEquals(listOf(custom, titled), back)
    }

    @Test
    fun catalogueKeysAreLegalAndDistinctEvenForHostileNames() {
        val names = listOf("a.b", "a/b", "a#b", "a\$b", "a[b]", "%", "", "x".repeat(2000), "x".repeat(1999) + "y", "दाल मखनी")
        val keys = names.map(FoodCodec::catalogueKey)
        keys.forEach(FirebaseSim::requireLegalKey)
        assertEquals(names.size, keys.toSet().size)
    }

    @Test
    fun dayTotalsSkipEmptyDaysAndRoundNutrients() {
        val empty = DayEntry(day = 0L, calories = 0, nutrientInfo = nutrients(Carbs to -1.0e-15))
        assertNull(FoodCodec.dayTotalsPayload(empty))
        val day = DayEntry(day = 0L, calories = 1800, nutrientInfo = nutrients(Protein to 92.123456, Carbs to 0.0))
        val p = FoodCodec.dayTotalsPayload(day)!!
        assertEquals(1800, p["kcal"])
        assertEquals(mapOf("Protein" to 92.123), p["nutrientsG"])
    }

    @Test
    fun importedFoodPrefixMatchesTheImporter() {
        assertTrue(FoodCodec.isImportedFood("hc:123"))
        assertFalse(FoodCodec.isImportedFood("hcl"))
        assertNotEquals(FoodCodec.catalogueKey("a"), FoodCodec.catalogueKey("A"))
    }
}
