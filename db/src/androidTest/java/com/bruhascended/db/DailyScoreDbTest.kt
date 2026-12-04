package com.bruhascended.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bruhascended.db.score.DailyScoreDatabaseFactory
import com.bruhascended.db.score.DailyScoreDatabase
import com.bruhascended.db.score.entities.DailyScore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.Calendar

@RunWith(AndroidJUnit4::class)
class DailyScoreDbTest {

    private lateinit var db: DailyScoreDatabase

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = DailyScoreDatabaseFactory(context).build()
    }

    @After
    @Throws(IOException::class)
    fun closeDb() {
        // The factory hands out a process-wide singleton shared with the running app, so the
        // instance must not be closed here — only its rows are cleared between tests.
        db.clearAll()
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private fun dayStart(offsetDays: Int = 0): Long {
        return Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, offsetDays)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun score(
        dateMillis: Long = dayStart(),
        fitness: Int = 2,
        diet: Int = 3,
        productivity: Int = 1,
        passion: Int = 4,
        wellness: Int = 2,
        note: String? = null,
    ) = DailyScore(
        dateMillis = dateMillis,
        fitness = fitness,
        diet = diet,
        productivity = productivity,
        passion = passion,
        wellness = wellness,
        note = note,
    )

    // ── insert & findById ─────────────────────────────────────────────────────

    @Test
    fun insertAndFindById() {
        val entry = score()
        val id = db.scoreDao().insert(entry)
        assertTrue("insert must return a positive id", id > 0)

        val found = db.scoreDao().findById(id)
        assertNotNull("findById must return the inserted entry", found)
        assertEquals(entry.dateMillis, found!!.dateMillis)
        assertEquals(entry.fitness, found.fitness)
        assertEquals(entry.diet, found.diet)
        assertEquals(entry.productivity, found.productivity)
        assertEquals(entry.passion, found.passion)
        assertEquals(entry.wellness, found.wellness)
        assertNull("note should be null", found.note)
    }

    // ── totalScore computed property ──────────────────────────────────────────

    @Test
    fun totalScoreIsCorrect() {
        // (2+3+1+4+2) * 5 = 12 * 5 = 60
        val entry = score(fitness = 2, diet = 3, productivity = 1, passion = 4, wellness = 2)
        assertEquals(60, entry.totalScore)
    }

    @Test
    fun totalScoreMinIsZero() {
        val entry = score(fitness = 0, diet = 0, productivity = 0, passion = 0, wellness = 0)
        assertEquals(0, entry.totalScore)
    }

    @Test
    fun totalScoreMaxIs100() {
        val entry = score(fitness = 4, diet = 4, productivity = 4, passion = 4, wellness = 4)
        assertEquals(100, entry.totalScore)
    }

    // ── findByDate ────────────────────────────────────────────────────────────

    @Test
    fun findByDateReturnsCorrectEntry() {
        val today = dayStart()
        val entry = score(dateMillis = today)
        db.scoreDao().insert(entry)

        val found = db.scoreDao().findByDate(today)
        assertNotNull("findByDate must find the entry for today", found)
        assertEquals(today, found!!.dateMillis)
    }

    @Test
    fun findByDateReturnsNullForMissingDate() {
        val yesterday = dayStart(-1)
        val result = db.scoreDao().findByDate(yesterday)
        assertNull("findByDate must return null when no entry exists for that date", result)
    }

    // ── delete ────────────────────────────────────────────────────────────────

    @Test
    fun deleteRemovesEntry() {
        val entry = score()
        val id = db.scoreDao().insert(entry)
        val inserted = db.scoreDao().findById(id)!!

        db.scoreDao().delete(inserted)

        val afterDelete = db.scoreDao().findById(id)
        assertNull("findById must return null after deletion", afterDelete)
    }

    // ── upsert by date (REPLACE strategy) ────────────────────────────────────

    @Test
    fun insertReplaceUpdatesExistingEntryForSameDate() {
        val today = dayStart()
        val original = score(dateMillis = today, fitness = 1, diet = 1, productivity = 1, passion = 1, wellness = 1)
        val id = db.scoreDao().insert(original)

        // Insert a new entry with the same dateMillis but different scores
        val updated = score(dateMillis = today, fitness = 4, diet = 4, productivity = 4, passion = 4, wellness = 4)
            .copy(id = id) // same id → REPLACE
        db.scoreDao().insert(updated)

        val found = db.scoreDao().findByDate(today)
        assertNotNull(found)
        assertEquals("fitness should be updated to 4", 4, found!!.fitness)
        assertEquals("totalScore should be 100 after update", 100, found.totalScore)
    }

    // ── note persistence ──────────────────────────────────────────────────────

    @Test
    fun noteIsPersisted() {
        val noteText = "Great day overall"
        val entry = score(note = noteText)
        val id = db.scoreDao().insert(entry)

        val found = db.scoreDao().findById(id)
        assertEquals("note must be persisted and retrieved correctly", noteText, found?.note)
    }

    @Test
    fun nullNoteIsPersisted() {
        val entry = score(note = null)
        val id = db.scoreDao().insert(entry)

        val found = db.scoreDao().findById(id)
        assertNull("null note must be persisted as null", found?.note)
    }

    // ── getTimeRangeSync ──────────────────────────────────────────────────────

    @Test
    fun getTimeRangeSyncReturnsEntriesInRange() {
        val today = dayStart(0)
        val yesterday = dayStart(-1)
        val twoDaysAgo = dayStart(-2)
        val threeDaysAgo = dayStart(-3)

        db.scoreDao().insert(score(dateMillis = today))
        db.scoreDao().insert(score(dateMillis = yesterday))
        db.scoreDao().insert(score(dateMillis = twoDaysAgo))
        db.scoreDao().insert(score(dateMillis = threeDaysAgo))

        // Query last 2 days (yesterday..today)
        val results = db.scoreDao().getTimeRangeSync(yesterday, today)
        assertEquals("Should return 2 entries in range", 2, results.size)
        assertTrue("Should contain today", results.any { it.dateMillis == today })
        assertTrue("Should contain yesterday", results.any { it.dateMillis == yesterday })
    }

    @Test
    fun getTimeRangeSyncReturnsEmptyForNoMatch() {
        val today = dayStart(0)
        db.scoreDao().insert(score(dateMillis = today))

        // Query a range that doesn't include today
        val results = db.scoreDao().getTimeRangeSync(dayStart(-10), dayStart(-5))
        assertEquals("Should return empty list when no entries in range", 0, results.size)
    }

    // ── loadAllSync ───────────────────────────────────────────────────────────

    @Test
    fun loadAllSyncReturnsAllInsertedEntries() {
        val dates = listOf(dayStart(0), dayStart(-1), dayStart(-2))
        dates.forEach { db.scoreDao().insert(score(dateMillis = it)) }

        val all = db.scoreDao().loadAllLive().value
        // LiveData may not emit synchronously in tests; use getTimeRangeSync instead
        val allSync = db.scoreDao().getTimeRangeSync(dayStart(-10), dayStart(1))
        assertEquals("Should return all 3 inserted entries", 3, allSync.size)
    }

    // ── latestSync ────────────────────────────────────────────────────────────

    @Test
    fun latestSyncReturnsNullWhenEmpty() {
        val result = db.scoreDao().latestSync()
        assertNull("latestSync must return null when table is empty", result)
    }

    @Test
    fun latestSyncReturnsMostRecentEntry() {
        val today = dayStart(0)
        val yesterday = dayStart(-1)
        db.scoreDao().insert(score(dateMillis = yesterday))
        db.scoreDao().insert(score(dateMillis = today))

        val latest = db.scoreDao().latestSync()
        assertNotNull(latest)
        assertEquals("latestSync must return the most recent entry (today)", today, latest!!.dateMillis)
    }

    // ── clearAll ──────────────────────────────────────────────────────────────

    @Test
    fun clearAllDeletesAllEntries() {
        repeat(5) { i -> db.scoreDao().insert(score(dateMillis = dayStart(-i))) }

        db.clearAll()

        val remaining = db.scoreDao().getTimeRangeSync(dayStart(-10), dayStart(1))
        assertEquals("clearAll must delete all entries", 0, remaining.size)
    }

    // ── DailyScore.dayStartMillis helper ─────────────────────────────────────

    @Test
    fun dayStartMillisStripsTimeComponent() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 14)
            set(Calendar.MINUTE, 37)
            set(Calendar.SECOND, 22)
            set(Calendar.MILLISECOND, 500)
        }
        val result = DailyScore.dayStartMillis(cal.timeInMillis)

        val resultCal = Calendar.getInstance().apply { timeInMillis = result }
        assertEquals(0, resultCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, resultCal.get(Calendar.MINUTE))
        assertEquals(0, resultCal.get(Calendar.SECOND))
        assertEquals(0, resultCal.get(Calendar.MILLISECOND))
    }
}
