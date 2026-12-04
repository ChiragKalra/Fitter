package com.bruhascended.fitapp.health

import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.activity.types.ActivityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyExportMatchTest {

    private fun row(
        startTime: Long,
        duration: Long? = 30 * 60 * 1000L,
        hcId: String? = null,
        id: Long? = 7L,
    ) = ActivityEntry(
        activity = ActivityType.Rowing,
        calories = 200,
        startTime = startTime,
        duration = duration,
        hcId = hcId,
        id = id,
    )

    @Test
    fun `only saved manual rows with a duration can adopt a legacy session`() {
        assertTrue(LegacyExportMatch.isAdoptable(row(1_000L)))
        assertFalse(LegacyExportMatch.isAdoptable(row(1_000L, hcId = "abc:123")))
        assertFalse(LegacyExportMatch.isAdoptable(row(1_000L, id = null)))
        assertFalse(LegacyExportMatch.isAdoptable(row(1_000L, duration = null)))
        assertFalse(LegacyExportMatch.isAdoptable(row(1_000L, duration = 0L)))
    }

    @Test
    fun `the exported start second truncates milliseconds like Instant truncatedTo`() {
        assertEquals(1_790_000_000L, LegacyExportMatch.exportedStartSecond(1_790_000_000_999L))
        assertEquals(1_790_000_000L, LegacyExportMatch.exportedStartSecond(1_790_000_000_000L))
        assertEquals(-1L, LegacyExportMatch.exportedStartSecond(-1L))
        assertEquals(
            java.time.Instant.ofEpochMilli(-1_500L).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).epochSecond,
            LegacyExportMatch.exportedStartSecond(-1_500L),
        )
    }

    @Test
    fun `rows are grouped by start second and non-adoptable rows are left out`() {
        val a = row(1_790_000_000_100L, id = 1L)
        val b = row(1_790_000_000_900L, id = 2L)
        val c = row(1_790_000_001_000L, id = 3L)
        val imported = row(1_790_000_000_500L, hcId = "garmin:1", id = 4L)
        val zeroLength = row(1_790_000_002_000L, duration = 0L, id = 5L)

        val grouped = LegacyExportMatch.rowsByStartSecond(listOf(a, b, c, imported, zeroLength))

        assertEquals(setOf(1_790_000_000L, 1_790_000_001L), grouped.keys)
        assertEquals(listOf(1L, 2L), grouped.getValue(1_790_000_000L).map { it.id })
        assertEquals(listOf(3L), grouped.getValue(1_790_000_001L).map { it.id })
    }
}
