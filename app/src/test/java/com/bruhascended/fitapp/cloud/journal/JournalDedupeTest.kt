package com.bruhascended.fitapp.cloud.journal

import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.kilocalories
import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.activity.entities.DayEntry
import com.bruhascended.db.activity.types.ActivityType
import com.bruhascended.db.food.entities.Entry
import com.bruhascended.db.food.entities.Food
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.food.entities.effectiveDisplayName
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.food.types.QuantityType
import com.bruhascended.db.routine.entities.AutoRoutine
import com.bruhascended.db.routine.entities.AutoRoutineItem
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.db.weight.entities.WeightEntry
import com.bruhascended.db.weight.types.WeightType
import com.bruhascended.fitapp.health.HealthConnectNutritionSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

class JournalDedupeTest {

    // ---- food ----

    private val dal = Food("Dal makhani", 1.3, units(QuantityType.Gram to 1.0, QuantityType.Cup to 240.0), nutrients(NutrientType.Protein to 0.06))
    private val t = 1727337130123L

    private fun fitter(food: Food = dal, time: Long = t, kcal: Int = 312, qty: Double = 1.0) =
        food to Entry(kcal, qty, QuantityType.Cup, time)

    private fun imported(hcId: String, time: Long, kcal: Int, title: String) =
        Food("hc:$hcId", kcal.toDouble(), units(QuantityType.Gram to 1.0), nutrients(), title) to
            Entry(kcal, 1.0, QuantityType.Gram, time, hcId = hcId)

    private fun onPhone(vararg rows: Pair<Food, Entry>) = rows.mapIndexed { i, (f, e) -> FoodEntry(e.copy(entryId = i + 1L), f) }

    /** Builds the NutritionRecord exactly as HealthConnectNutritionExport does, then runs the real importer on it. */
    private fun echoOf(food: Food, entry: Entry, hcId: String): Pair<Food, Entry> {
        val start = Instant.ofEpochMilli(entry.timeInMillis).truncatedTo(ChronoUnit.SECONDS)
        val record = NutritionRecord(
            startTime = start,
            startZoneOffset = ZoneOffset.ofHoursMinutes(5, 30),
            endTime = start.plus(1, ChronoUnit.MINUTES),
            endZoneOffset = ZoneOffset.ofHoursMinutes(5, 30),
            energy = entry.calories.toDouble().kilocalories,
            name = food.effectiveDisplayName().take(200),
            mealType = 1,
            // As the exporter does; this sets the record id (see the dedupe KDoc on why that matters).
            metadata = Metadata.manualEntryWithId(hcId),
        )
        return HealthConnectNutritionSync.mapSingleNutrition(record)
    }

    @Test
    fun echoKeyPredictsTheImportersCopyOfFittersOwnExport() {
        for (name in listOf("Dal makhani", "Breakfast", "Rice; dal • salad", "x".repeat(300))) {
            val food = dal.copy(foodName = name)
            val (row, entry) = fitter(food)
            val (echoFood, echoEntry) = echoOf(food, entry, "rec-$name".take(20))
            assertEquals(name, FoodDedupe.importKey(echoFood, echoEntry), FoodDedupe.echoKey(row, entry))
        }
    }

    @Test
    fun fitterEntryAlreadyOnThePhoneIsSkippedButDuplicatesAreCounted() {
        val one = fitter()
        val plan = FoodDedupe.plan(onPhone(one), listOf(one, fitter()))
        assertEquals("the second identical cloud entry is a real second portion", 1, plan.insert.size)
        assertTrue(plan.deleteEchoes.isEmpty())
    }

    @Test
    fun cloudEntryReplacesEveryHealthConnectEchoOfItOnThePhone() {
        val original = fitter()
        val other = imported("X", t, 312, "Something else") // same second and kcal, different title
        val phone = onPhone(echoOf(original.first, original.second, "echo-1"), echoOf(original.first, original.second, "echo-1b"), other)
        val plan = FoodDedupe.plan(phone, listOf(original))
        assertEquals(listOf(original), plan.insert)
        assertEquals(phone.take(2), plan.deleteEchoes)
        plan.deleteEchoes.zip(phone.take(2)).forEach { (a, b) -> assertSame(b, a) }
    }

    @Test
    fun echoesOfAnEntryAlreadyOnThePhoneAreCleanedUpToo() {
        val original = fitter()
        val echo = FoodEntry(echoOf(original.first, original.second, "e").second.copy(entryId = 9), echoOf(original.first, original.second, "e").first)
        val plan = FoodDedupe.plan(onPhone(original) + echo, listOf(original))
        assertTrue(plan.insert.isEmpty())
        assertSame(echo, plan.deleteEchoes.single())
    }

    @Test
    fun cloudEchoOfAFitterEntryIsDropped() {
        val original = fitter()
        val echo = echoOf(original.first, original.second, "echo-2")
        // Old phone held both; the fresh phone holds neither.
        assertEquals(listOf(original), FoodDedupe.plan(emptyList(), listOf(echo, original)).insert)
        // Fresh phone already holds the original.
        assertTrue(FoodDedupe.plan(onPhone(original), listOf(echo)).insert.isEmpty())
    }

    @Test
    fun importedEntryIsMatchedByHcIdOrByContentUnderANewId() {
        val a = imported("A", t, 450, "Samsung breakfast")
        val sameUnderNewId = imported("A2", t, 450, "Samsung breakfast")
        val other = imported("B", t + 60_000, 450, "Samsung breakfast")
        val plan = FoodDedupe.plan(onPhone(a), listOf(a, sameUnderNewId, other, other))
        assertEquals(listOf(other), plan.insert)
    }

    @Test
    fun foodPlanIsIdempotent() {
        val original = fitter()
        val cloud = listOf(original, fitter(), fitter(time = t + 1), imported("C", t, 100, "Tea"), echoOf(original.first, original.second, "e"))
        val phone = onPhone(echoOf(original.first, original.second, "e"), imported("D", t, 200, "Toast"))
        val first = FoodDedupe.plan(phone, cloud)
        assertEquals(1, first.deleteEchoes.size)
        val deleted = first.deleteEchoes.map { it.entry.entryId }.toSet()
        val after = phone.filterNot { it.entry.entryId in deleted } +
            onPhone(*first.insert.toTypedArray()).map { it.copy(entry = it.entry.copy(entryId = it.entry.entryId!! + 100)) }
        val second = FoodDedupe.plan(after, cloud)
        assertTrue(second.insert.isEmpty())
        assertTrue(second.deleteEchoes.isEmpty())
    }

    @Test
    fun fitterKeyDistinguishesPortionAndFood() {
        val (f, e) = fitter()
        assertNotEquals(FoodDedupe.fitterKey(f, e), FoodDedupe.fitterKey(f, e.copy(quantity = 2.0)))
        assertNotEquals(FoodDedupe.fitterKey(f, e), FoodDedupe.fitterKey(f.copy(foodName = "Dal"), e))
        assertNotEquals(FoodDedupe.fitterKey(f, e), FoodDedupe.fitterKey(f, e.copy(timeInMillis = t + 1)))
        assertEquals(FoodDedupe.fitterKey(f, e), FoodDedupe.fitterKey(f, e.copy(entryId = 99)))
    }

    // ---- activity ----

    private val run = ActivityEntry(ActivityType.Kickboxing, 400, 1727337130123L, duration = 3_000_000L, distance = 0.0, steps = 900, intensity = 4)

    /** What the importer makes of Fitter's export of [a]: truncated start, re-estimated kcal, type mapped. */
    private fun echoOf(a: ActivityEntry, sliceMillis: Long = a.duration!!, type: ActivityType = ActivityType.MartialArts): ActivityEntry {
        val start = Math.floorDiv(a.startTime, 1000L) * 1000L
        return ActivityEntry(type, 377, start, duration = sliceMillis, hcId = "sess-1:$start")
    }

    @Test
    fun fitterWorkoutIsSkippedWhenItOrItsEchoIsOnThePhone() {
        assertTrue(ActivityDedupe.plan(listOf(run.copy(id = 1)), listOf(run), restoreDerived = false).isEmpty())
        assertTrue(ActivityDedupe.plan(listOf(echoOf(run)), listOf(run), restoreDerived = false).isEmpty())
        // A session split at midnight: the first slice is shorter than the workout.
        assertTrue(ActivityDedupe.plan(listOf(echoOf(run, sliceMillis = 600_000L)), listOf(run), restoreDerived = false).isEmpty())
        // Another app's session a second later is not an echo.
        val other = echoOf(run).copy(startTime = echoOf(run).startTime + 1000)
        assertEquals(listOf(run), ActivityDedupe.plan(listOf(other), listOf(run), restoreDerived = false))
    }

    @Test
    fun workoutWithoutDurationHasNoEcho() {
        val noDuration = run.copy(duration = null)
        assertTrue(!ActivityDedupe.isEcho(echoOf(run), noDuration))
    }

    @Test
    fun derivedRowsAreRestoredOnlyOntoAPhoneWithoutAnImport() {
        val passive = ActivityEntry(ActivityType.PassiveEnergy, 1650, 1727289000000L, hcId = "fitter-passive-energy:1727289000000")
        val session = echoOf(run)
        val cloud = listOf(run, passive, session)
        assertEquals(listOf(run), ActivityDedupe.plan(emptyList(), cloud, restoreDerived = false))
        // Restoring derived rows too: the session is the echo of the cloud's own workout, so only one copy.
        assertEquals(listOf(run, passive), ActivityDedupe.plan(emptyList(), cloud, restoreDerived = true))
        assertEquals(listOf(run), ActivityDedupe.plan(listOf(passive.copy(id = 3)), cloud, restoreDerived = true))
    }

    @Test
    fun activityPlanIsIdempotentAndCountsDuplicates() {
        val cloud = listOf(run, run.copy(), run.copy(startTime = run.startTime + 5_000_000L))
        val first = ActivityDedupe.plan(emptyList(), cloud, restoreDerived = false)
        assertEquals(3, first.size)
        assertTrue(ActivityDedupe.plan(first.mapIndexed { i, a -> a.copy(id = i.toLong()) }, cloud, restoreDerived = false).isEmpty())
    }

    @Test
    fun dayAggregateFollowsWriteEntryWhenThePhoneHadOne() {
        val day = 1727289000000L
        val existing = DayEntry(day, totalCalories = 2100f, totalDuration = 3_600_000L, totalDistance = 8.0, totalSteps = 12000)
        val phoneRows = listOf(ActivityEntry(ActivityType.PassiveEnergy, 1700, day, hcId = "p"), ActivityEntry(ActivityType.Walking, 400, day + 1, duration = 3_600_000L, hcId = "w"))
        val merged = ActivityDayTotals.merge(day, existing, phoneRows + run, listOf(run), cloud = null, restoredWholeCloudDay = false)
        assertEquals(DayEntry(day, 2500f, 6_600_000L, 8.0, 12900), merged)
    }

    @Test
    fun dayAggregateComesFromTheCloudOnlyForAWholeRestoredDay() {
        val day = 1727289000000L
        val cloudTotals = DayEntry(day, 2500f, 6_600_000L, 9.3, 15000)
        assertEquals(cloudTotals, ActivityDayTotals.merge(day, null, listOf(run), listOf(run), cloudTotals, restoredWholeCloudDay = true))
        assertEquals(
            DayEntry(day, 400f, 3_000_000L, 0.0, 900),
            ActivityDayTotals.merge(day, null, listOf(run), listOf(run), cloudTotals, restoredWholeCloudDay = false),
        )
    }

    // ---- weight, score, routines, catalogue ----

    @Test
    fun weightIsMatchedByHcIdOrByInstantAndKilograms() {
        val garmin = WeightEntry(80.1, WeightType.Kilogram, 1727337130000L, hcId = "g1")
        val manual = WeightEntry(79.9, WeightType.Kilogram, 1727340000000L)
        val phone = listOf(garmin.copy(id = 1), manual.copy(id = 2))
        val cloud = listOf(
            garmin,
            garmin.copy(hcId = "g1-new-id"),         // same sample under a new Health Connect id
            manual, manual.copy(),                    // a genuine second manual entry at that instant
            WeightEntry(80.3, WeightType.Kilogram, 1727400000000L, hcId = "g2"),
        )
        val plan = WeightDedupe.plan(phone, cloud)
        assertEquals(listOf(manual, cloud.last()), plan)
        assertTrue(WeightDedupe.plan(phone + plan, cloud).isEmpty())
        assertEquals(WeightDedupe.key(WeightEntry(1.0, WeightType.Pound, 5L)), WeightDedupe.key(WeightEntry(0.45359237, WeightType.Kilogram, 5L)))
    }

    @Test
    fun scoreOnThePhoneWins() {
        val cloud = mapOf(
            "2024-09-26" to DailyScore(dateMillis = 1L, fitness = 4),
            "2024-09-27" to DailyScore(dateMillis = 2L, fitness = 2),
        )
        assertEquals(listOf(cloud.getValue("2024-09-27")), ScoreDedupe.plan(setOf("2024-09-26"), cloud))
    }

    @Test
    fun routineIsMatchedByNameTimeAndDays() {
        val r = AutoRoutine(id = 1, name = "Breakfast ", hour = 8, minute = 0, daysOfWeek = 31, startDate = 0L, endDate = 1L)
        val cloud = listOf(
            r.copy(id = null, name = "breakfast") to emptyList<AutoRoutineItem>(),
            r.copy(id = null, hour = 9) to emptyList<AutoRoutineItem>(),
            r.copy(id = null, hour = 9, startDate = 5L) to emptyList<AutoRoutineItem>(),
        )
        val plan = RoutineDedupe.plan(listOf(r), cloud)
        assertEquals(listOf(cloud[1]), plan)
        assertTrue(RoutineDedupe.plan(listOf(r, plan.single().first), cloud).isEmpty())
    }

    @Test
    fun catalogueKeepsThePhonesDefinition() {
        val cloud = listOf(dal, dal.copy(foodName = "Paneer"), dal.copy(foodName = "hc:1"))
        assertEquals(listOf(cloud[1]), CatalogueDedupe.plan(setOf("Dal makhani"), cloud))
    }
}
