package com.bruhascended.fitapp.health

import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.activity.entities.DayEntry
import com.bruhascended.db.activity.types.ActivityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class ActivityImportMergeTest {

    private val day = 24 * 60 * 60 * 1000L
    private val hour = 60 * 60 * 1000L

    /** Days start on multiples of [day], which keeps the test off the JVM's time zone. */
    private val dayStartOf: (Long) -> Long = { it - Math.floorMod(it, day) }

    private val day1 = 100 * day
    private val day2 = 101 * day

    private fun manual(
        startTime: Long,
        calories: Int = 0,
        duration: Long? = null,
        distance: Double? = null,
        steps: Int? = null,
    ) = ActivityEntry(
        activity = ActivityType.Running,
        calories = calories,
        startTime = startTime,
        duration = duration,
        distance = distance,
        steps = steps,
        id = 1L,
    )

    @Test
    fun `a day with only manual rows gets its own entry`() {
        val result = ActivityImportMerge.mergeDays(
            hcDays = emptyList(),
            manualRows = listOf(manual(day1 + 9 * hour, calories = 300, duration = hour, distance = 5.0, steps = 6000)),
            dayStartOf = dayStartOf,
        )

        assertEquals(listOf(DayEntry(day1, 300f, hour, 5.0, 6000)), result)
    }

    @Test
    fun `a manual row adds onto the Health Connect day`() {
        val hcDay = DayEntry(day1, totalCalories = 2000f, totalDuration = 2 * hour, totalDistance = 3.5, totalSteps = 8000)

        val result = ActivityImportMerge.mergeDays(
            hcDays = listOf(hcDay),
            manualRows = listOf(manual(day1 + 18 * hour, calories = 250, duration = hour, distance = 2.0, steps = 1500)),
            dayStartOf = dayStartOf,
        )

        assertEquals(listOf(DayEntry(day1, 2250f, 3 * hour, 5.5, 9500)), result)
    }

    @Test
    fun `several manual rows on one day all count`() {
        val result = ActivityImportMerge.mergeDays(
            hcDays = listOf(DayEntry(day1, 1800f, 0L, 0.0, 4000)),
            manualRows = listOf(
                manual(day1 + 7 * hour, calories = 100, duration = hour, steps = 1000),
                manual(day1 + 12 * hour, calories = 200, duration = 2 * hour, distance = 1.5),
                manual(day1 + 20 * hour, calories = 50, duration = hour / 2, distance = 0.5, steps = 500),
            ),
            dayStartOf = dayStartOf,
        )

        assertEquals(listOf(DayEntry(day1, 2150f, 3 * hour + hour / 2, 2.0, 5500)), result)
    }

    @Test
    fun `days without manual rows pass through, and the result is sorted by day`() {
        val result = ActivityImportMerge.mergeDays(
            hcDays = listOf(DayEntry(day2, 1900f, 0L, 1.0, 3000), DayEntry(day1, 1700f, 0L, 0.0, 2000)),
            manualRows = listOf(manual(day2 + hour, calories = 100)),
            dayStartOf = dayStartOf,
        )

        assertEquals(
            listOf(DayEntry(day1, 1700f, 0L, 0.0, 2000), DayEntry(day2, 2000f, 0L, 1.0, 3000)),
            result,
        )
    }

    @Test
    fun `inputs are not mutated`() {
        val hcDay = DayEntry(day1, 2000f, hour, 3.0, 7000)
        val row = manual(day1 + hour, calories = 400, duration = hour, distance = 4.0, steps = 5000)

        val result = ActivityImportMerge.mergeDays(listOf(hcDay), listOf(row), dayStartOf)

        assertEquals(DayEntry(day1, 2000f, hour, 3.0, 7000), hcDay)
        assertEquals(manual(day1 + hour, calories = 400, duration = hour, distance = 4.0, steps = 5000), row)
        assertTrue(result.single() !== hcDay)
        assertEquals(DayEntry(day1, 2400f, 2 * hour, 7.0, 12000), result.single())
    }

    @Test
    fun `a manual row without steps, distance or duration adds only its calories`() {
        val result = ActivityImportMerge.mergeDays(
            hcDays = listOf(DayEntry(day1, 1500f, hour, 2.0, 3000)),
            manualRows = listOf(manual(day1 + hour, calories = 120)),
            dayStartOf = dayStartOf,
        )

        assertEquals(listOf(DayEntry(day1, 1620f, hour, 2.0, 3000)), result)
    }

    @Test
    fun `nothing in, nothing out`() {
        assertEquals(emptyList<DayEntry>(), ActivityImportMerge.mergeDays(emptyList(), emptyList(), dayStartOf))
    }

    @Test
    fun `the window starts at the local midnight of the day 120 days back`() {
        val kolkata = ZoneId.of("Asia/Kolkata")

        // 2026-06-01T10:15Z is 15:45 in Kolkata.
        assertEquals(
            Instant.parse("2026-05-31T18:30:00Z"),
            ActivityImportMerge.windowStart(Instant.parse("2026-09-29T10:15:00Z"), 120, kolkata),
        )
        // 2026-06-01T20:00Z is already 2026-06-02 01:30 in Kolkata, so the local day wins.
        assertEquals(
            Instant.parse("2026-06-01T18:30:00Z"),
            ActivityImportMerge.windowStart(Instant.parse("2026-09-29T20:00:00Z"), 120, kolkata),
        )
    }

    @Test
    fun `the window start is always a local midnight`() {
        val zone = ZoneId.of("America/New_York")
        val start = ActivityImportMerge.windowStart(Instant.parse("2026-11-01T12:34:56.789Z"), 120, zone)

        val local = start.atZone(zone)
        assertEquals(0, local.hour)
        assertEquals(0, local.minute)
        assertEquals(0, local.second)
        assertEquals(0, local.nano)
    }

    @Test
    fun `foreign origins drop Fitter and duplicates, keeping first-seen order`() {
        assertEquals(
            listOf("com.garmin", "com.hevy"),
            ActivityImportMerge.foreignOrigins(
                listOf("com.garmin", "com.bruhascended.fitapp", "com.hevy", "com.garmin"),
                ownPackage = "com.bruhascended.fitapp",
            ).toList(),
        )
    }

    @Test
    fun `foreign origins are empty when only Fitter wrote anything`() {
        assertTrue(
            ActivityImportMerge.foreignOrigins(
                listOf("com.bruhascended.fitapp", "com.bruhascended.fitapp"),
                ownPackage = "com.bruhascended.fitapp",
            ).isEmpty()
        )
        assertTrue(ActivityImportMerge.foreignOrigins(emptyList(), "com.bruhascended.fitapp").isEmpty())
    }
}
