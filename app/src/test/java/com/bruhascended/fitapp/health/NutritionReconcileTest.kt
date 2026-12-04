package com.bruhascended.fitapp.health

import com.bruhascended.db.food.entities.Entry
import com.bruhascended.db.food.entities.Food
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.food.types.QuantityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.EnumMap

class NutritionReconcileTest {

    // ---- export ----

    private val prefix = "salt_entry_"
    private val all = Long.MIN_VALUE..Long.MAX_VALUE

    private fun values(second: Long = 1_000L, name: String = "Dal", kcal: Int = 300, protein: Double? = 12.0) =
        NutritionExportValues(second, name, kcal, mealType = 2, proteinG = protein, carbsG = null, fatG = null, sugarG = null)

    private fun wanted(id: Long, v: NutritionExportValues = values(), time: Long = v.startEpochSecond * 1000L) =
        NutritionExportPlanner.Wanted(id, prefix + id, v, time)

    private fun legacy(recordId: String, v: NutritionExportValues = values()) =
        NutritionExportPlanner.Written(recordId, null, v)

    private fun managed(recordId: String, crid: String, v: NutritionExportValues = values()) =
        NutritionExportPlanner.Written(recordId, crid, v)

    private fun planExport(
        written: List<NutritionExportPlanner.Written>,
        wanted: List<NutritionExportPlanner.Wanted>,
        window: LongRange = all,
        referenced: Set<String> = emptySet(),
    ) = NutritionExportPlanner.plan(written, wanted, prefix, window, referenced)

    @Test
    fun `legacy copies of a journal meal are replaced by one managed record`() {
        val plan = planExport(listOf(legacy("r1"), legacy("r2"), legacy("r3")), listOf(wanted(7)))
        assertEquals(listOf(7L), plan.write)
        assertEquals(listOf("r1", "r2", "r3"), plan.deleteCovered)
        assertTrue(plan.deleteStale.isEmpty())
        assertTrue(plan.deleteOrphanCopies.isEmpty())
        assertEquals(0, plan.orphansKept)
    }

    @Test
    fun `an unchanged managed record is not rewritten, and legacy copies beside it go`() {
        val plan = planExport(
            listOf(managed("m", prefix + 7), legacy("r1")),
            listOf(wanted(7)),
        )
        assertTrue(plan.write.isEmpty())
        assertEquals(listOf("r1"), plan.deleteCovered)
    }

    @Test
    fun `a changed entry rewrites its managed record in place`() {
        val plan = planExport(
            listOf(managed("m", prefix + 7, values(protein = 10.0))),
            listOf(wanted(7, values(protein = 12.0))),
        )
        assertEquals(listOf(7L), plan.write)
        assertTrue(plan.deleteCovered.isEmpty())
        assertTrue(plan.deleteStale.isEmpty())
    }

    @Test
    fun `a record whose entry was deleted is stale`() {
        val plan = planExport(
            listOf(managed("m7", prefix + 7), managed("m8", prefix + 8, values(second = 2_000))),
            listOf(wanted(7)),
        )
        assertEquals(listOf("m8"), plan.deleteStale)
    }

    @Test
    fun `nothing is deleted as stale when the journal has no entries at all`() {
        val plan = planExport(listOf(managed("m8", prefix + 8)), emptyList())
        assertTrue(plan.deleteStale.isEmpty())
    }

    @Test
    fun `an orphaned meal keeps exactly one copy`() {
        val plan = planExport(listOf(legacy("r3"), legacy("r1"), legacy("r2")), emptyList())
        assertEquals(1, plan.orphansKept)
        assertEquals(listOf("r2", "r3"), plan.deleteOrphanCopies)
    }

    @Test
    fun `an orphan keeps the copy a journal row points at`() {
        val plan = planExport(
            listOf(legacy("r1"), legacy("r2"), legacy("r3")),
            emptyList(),
            referenced = setOf("r2"),
        )
        assertEquals(listOf("r1", "r3"), plan.deleteOrphanCopies)
    }

    @Test
    fun `orphans are grouped per meal`() {
        val lunch = values(second = 1_000, name = "Dal")
        val dinner = values(second = 5_000, name = "Rice")
        val plan = planExport(
            listOf(legacy("a1", lunch), legacy("a2", lunch), legacy("b1", dinner)),
            emptyList(),
        )
        assertEquals(2, plan.orphansKept)
        assertEquals(listOf("a2"), plan.deleteOrphanCopies)
    }

    @Test
    fun `a record from an earlier install is a copy when the journal has the meal`() {
        val plan = planExport(listOf(managed("old", "othersalt_entry_3")), listOf(wanted(7)))
        assertEquals(listOf("old"), plan.deleteCovered)
        assertTrue(plan.deleteStale.isEmpty())
    }

    @Test
    fun `an entry outside the window is not written when its record was not read`() {
        val plan = planExport(emptyList(), listOf(wanted(7, time = 10L)), window = 100L..200L)
        assertTrue(plan.write.isEmpty())
    }

    @Test
    fun `a full-history pass re-keys old meals that have copies, and adds none that don't`() {
        val copiedOld = values(second = 10, name = "Old dal")
        val neverExported = values(second = 20, name = "Old rice")
        val plan = NutritionExportPlanner.plan(
            written = listOf(legacy("r1", copiedOld), legacy("r2", copiedOld)),
            wanted = listOf(wanted(1, copiedOld), wanted(2, neverExported)),
            ownPrefix = prefix,
            writeWindow = 1_000_000L..2_000_000L,
            phoneReferenced = emptySet(),
            adoptCopies = true,
        )
        assertEquals(listOf(1L), plan.write)
        assertEquals(listOf("r1", "r2"), plan.deleteCovered)
    }

    @Test
    fun `two identical meals in the journal get a record each`() {
        val plan = planExport(listOf(legacy("r1"), legacy("r2")), listOf(wanted(7), wanted(8)))
        assertEquals(listOf(7L, 8L), plan.write)
        assertEquals(listOf("r1", "r2"), plan.deleteCovered)
    }

    @Test
    fun `planning again after applying a plan changes nothing`() {
        val orphan = values(second = 9_000, name = "Poha")
        val first = planExport(
            listOf(legacy("r1"), legacy("r2"), legacy("o1", orphan), legacy("o2", orphan)),
            listOf(wanted(7)),
        )
        val deleted = (first.deleteStale + first.deleteCovered + first.deleteOrphanCopies).toSet()
        val after = listOf(legacy("r1"), legacy("r2"), legacy("o1", orphan), legacy("o2", orphan))
            .filterNot { it.recordId in deleted } + first.write.map { managed("m$it", prefix + it) }
        val second = planExport(after, listOf(wanted(7)))
        assertTrue(second.write.isEmpty())
        assertTrue(second.deleteStale.isEmpty())
        assertTrue(second.deleteCovered.isEmpty())
        assertTrue(second.deleteOrphanCopies.isEmpty())
        assertEquals(1, second.orphansKept)
    }

    @Test
    fun `a record built from an entry reads back as the same meal`() {
        val food = Food(
            foodName = "Paneer tikka",
            calories = 2.6,
            weightInfo = EnumMap<QuantityType, Double>(QuantityType::class.java).apply {
                this[QuantityType.Gram] = 1.0
                this[QuantityType.Serving] = 180.0
            },
            nutrientInfo = EnumMap<NutrientType, Double>(NutrientType::class.java).apply {
                this[NutrientType.Protein] = 0.18
                this[NutrientType.Fat] = 0.2
                this[NutrientType.Carbs] = 0.05
            },
        )
        val fe = FoodEntry(Entry(470, 1.5, QuantityType.Serving, 1_727_337_130_123L, entryId = 41), food)
        val record = HealthConnectNutritionExport.buildNutritionRecord(fe, prefix + 41)
        assertEquals(prefix + 41, record.metadata.clientRecordId)
        assertEquals(
            HealthConnectNutritionExport.exportValuesOf(fe).fingerprint,
            HealthConnectNutritionExport.exportValuesOf(record).fingerprint,
        )
    }

    // ---- import ----

    private val window = 1_000L..100_000L

    private fun row(entryId: Long, hcId: String, time: Long = 5_000L, kcal: Int = 200) =
        FoodEntry(Entry(kcal, 1.0, QuantityType.Gram, time, hcId, entryId), hcFood(hcId, kcal))

    private fun incoming(hcId: String, time: Long = 5_000L, kcal: Int = 200) =
        hcFood(hcId, kcal) to Entry(kcal, 1.0, QuantityType.Gram, time, hcId)

    private fun hcFood(hcId: String, kcal: Int) = Food(
        foodName = "hc:$hcId",
        calories = kcal.toDouble(),
        weightInfo = EnumMap<QuantityType, Double>(QuantityType::class.java).apply { this[QuantityType.Gram] = 1.0 },
        displayTitle = "Oats",
    )

    @Test
    fun `an unchanged import is kept and a new one inserted`() {
        val plan = NutritionImportPlanner.plan(
            phoneImported = listOf(row(1, "a")),
            fetched = listOf(incoming("a"), incoming("b")),
            presentIds = setOf("a", "b"),
            deleteWindow = window,
        )
        assertTrue(plan.delete.isEmpty())
        assertEquals(listOf("b"), plan.insert.map { it.second.hcId })
    }

    @Test
    fun `a changed import is replaced`() {
        val plan = NutritionImportPlanner.plan(listOf(row(1, "a", kcal = 200)), listOf(incoming("a", kcal = 250)), setOf("a"), window)
        assertEquals(listOf(1L), plan.delete.map { it.entry.entryId })
        assertEquals(250, plan.insert.single().second.calories)
    }

    @Test
    fun `an import whose record is gone is removed only inside the window`() {
        val plan = NutritionImportPlanner.plan(
            phoneImported = listOf(row(1, "gone"), row(2, "old", time = 10L), row(3, "kept")),
            fetched = listOf(incoming("kept")),
            presentIds = setOf("kept"),
            deleteWindow = window,
        )
        assertEquals(listOf(1L), plan.delete.map { it.entry.entryId })
    }

    @Test
    fun `an echo of Fitter's own record is kept while the record exists`() {
        val plan = NutritionImportPlanner.plan(listOf(row(1, "fitterRecord")), emptyList(), setOf("fitterRecord"), window)
        assertTrue(plan.delete.isEmpty())
        assertTrue(plan.insert.isEmpty())
        assertEquals(1, plan.echoesKept)
    }

    @Test
    fun `an empty Health Connect deletes nothing`() {
        val plan = NutritionImportPlanner.plan(listOf(row(1, "a"), row(2, "b")), emptyList(), emptySet(), window)
        assertTrue(plan.deletesSkipped)
        assertTrue(plan.delete.isEmpty())
    }

    @Test
    fun `a second phone row for one record is dropped`() {
        val plan = NutritionImportPlanner.plan(listOf(row(5, "a"), row(2, "a")), listOf(incoming("a")), setOf("a"), window)
        assertEquals(listOf(5L), plan.delete.map { it.entry.entryId })
        assertTrue(plan.insert.isEmpty())
        assertFalse(plan.deletesSkipped)
    }
}
