package com.bruhascended.fitapp.coach

import com.bruhascended.db.coach.entities.CoachSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class WeeklyCoachTest {

    private val min = 60_000L
    private lateinit var originalTz: TimeZone

    @Before
    fun setUp() {
        originalTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
    }

    @After
    fun tearDown() = TimeZone.setDefault(originalTz)

    /** Local time on a date in the week of Mon 2026-11-30. */
    private fun at(day: Int, hour: Int, month: Int = Calendar.DECEMBER, year: Int = 2026): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month, day, hour, 0)
        }.timeInMillis

    private fun row(
        id: String,
        start: Long,
        minutes: Long,
        kind: SessionKind,
        histogram: Map<Int, Long> = emptyMap(),
        noHrMin: Long = 0,
    ) = CoachSession(
        hcId = id,
        startMillis = start,
        endMillis = start + minutes * min,
        dayMillis = CoachTime.dayStart(start),
        weekStartMillis = CoachTime.weekStart(start),
        exerciseType = if (kind == SessionKind.STRENGTH) 70 else 56,
        sourcePackage = "pkg",
        kind = kind.storageKey,
        countedMillis = minutes * min,
        overlapMillis = 0,
        hrHistogram = if (kind == SessionKind.CARDIO) HrHistogram(histogram).serialize() else null,
        noHrMillis = noHrMin * min,
    )

    private fun snap(rows: List<CoachSession>, now: Long, targets: WeeklyTargets = WeeklyTargets()) =
        WeeklyCoach.snapshot(rows, targets, now, hrAccess = true, lastEvaluatedMillis = 0)

    @Test
    fun `zones are fixed 20 bpm bands from 100`() {
        assertEquals(0, CardioZones.zoneOf(99))
        assertEquals(1, CardioZones.zoneOf(100))
        assertEquals(1, CardioZones.zoneOf(119))
        assertEquals(2, CardioZones.zoneOf(120))
        assertEquals(3, CardioZones.zoneOf(159))
        assertEquals(4, CardioZones.zoneOf(160))
        assertEquals(5, CardioZones.zoneOf(180))
        assertEquals(5, CardioZones.zoneOf(205))
    }

    @Test
    fun `an hour in each zone counts a quarter, half, 1, 2, 3 and 4 hours`() {
        val hour = 60 * min
        assertEquals(
            listOf(15 * min, 30 * min, 60 * min, 120 * min, 180 * min, 240 * min),
            (0 until CardioZones.COUNT).map { CardioZones.weightedMillis(it, hour) },
        )
    }

    @Test
    fun `weeks start on Monday and count days left including today`() {
        val thursdayEvening = at(3, 19)
        assertEquals(at(30, 0, Calendar.NOVEMBER), CoachTime.weekStart(thursdayEvening))
        assertEquals(4, CoachTime.daysLeft(CoachTime.weekStart(thursdayEvening), thursdayEvening))
        assertEquals(1, CoachTime.daysLeft(at(30, 0, Calendar.NOVEMBER), at(6, 10)))
        assertEquals(0, CoachTime.daysLeft(at(23, 0, Calendar.NOVEMBER), at(6, 10)))
    }

    @Test
    fun `the cardio bar is weighted load and no heart rate counts as zone 0`() {
        val rows = listOf(
            row("gym", at(1, 7), 130, SessionKind.STRENGTH),
            // 30 min Z2 (30) + 15 min Z3 (30) + 20 min Z1 (10) + 8 min Z0 (2)
            row("run", at(2, 18), 73, SessionKind.CARDIO, mapOf(125 to 30 * min, 150 to 15 * min, 110 to 20 * min, 90 to 8 * min)),
            // 40 min with no heart rate counts as zone 0: 10
            row("walk", at(3, 18), 40, SessionKind.CARDIO, noHrMin = 40),
        )
        val week = snap(rows, at(4, 20)).currentWeek
        assertEquals(130 * min, week.strength.doneMillis)
        assertTrue(week.strength.minimumMet)
        assertEquals(10 * min, week.strength.bonusMillis)

        assertEquals(82 * min, week.cardio.doneMillis)
        assertEquals(listOf(8 * min, 20 * min, 30 * min, 15 * min, 0L, 0L), week.zoneMillis)
        assertEquals(listOf(12 * min, 10 * min, 30 * min, 30 * min, 0L, 0L), week.zoneLoadMillis)
        assertEquals(40 * min, week.noHrMillis)
        assertFalse(week.cardio.minimumMet)
        assertEquals(1, week.metCount)
        assertEquals(82f / 720f, week.cardio.fractionOfStretch, 0.0001f)

        val run = week.sessions.first { it.row.hcId == "run" }
        assertEquals(72 * min, run.loadMillis)
    }

    @Test
    fun `the old 4 hours of zone 2 plus 1 hour of zone 3 meets the 6 hour cardio minimum exactly`() {
        val rows = listOf(row("c", at(1, 7), 300, SessionKind.CARDIO, mapOf(130 to 240 * min, 150 to 60 * min)))
        val cardio = snap(rows, at(6, 20)).currentWeek.cardio
        assertEquals(360 * min, cardio.doneMillis)
        assertTrue(cardio.minimumMet)
    }

    @Test
    fun `the streak counts full weeks and adds the current one only once it is met`() {
        fun fullWeek(prefix: String, monday: Long) = listOf(
            row("$prefix-g", monday, 120, SessionKind.STRENGTH),
            row("$prefix-c", monday + 3 * 3_600_000L, 300, SessionKind.CARDIO,
                mapOf(130 to 240 * min, 150 to 60 * min)),
        )
        val thisWeek = at(30, 6, Calendar.NOVEMBER)
        val lastWeek = CoachTime.addWeeks(CoachTime.weekStart(thisWeek), -1) + 6 * 3_600_000L
        val twoAgo = CoachTime.addWeeks(CoachTime.weekStart(thisWeek), -2) + 6 * 3_600_000L
        val threeAgo = CoachTime.addWeeks(CoachTime.weekStart(thisWeek), -3) + 6 * 3_600_000L
        val history = fullWeek("w1", lastWeek) + fullWeek("w2", twoAgo) +
            row("w3", threeAgo, 30, SessionKind.STRENGTH)

        val inProgress = snap(history, at(2, 12))
        assertEquals(2, inProgress.streakWeeks)
        assertEquals(4, inProgress.weeks.size)

        assertEquals(3, snap(history + fullWeek("w0", thisWeek), at(2, 12)).streakWeeks)
    }

    @Test
    fun `behind pace compares against an even share of each minimum`() {
        val rows = listOf(
            row("gym", at(1, 7), 70, SessionKind.STRENGTH), // 70 of 120: ahead of 4/7 (68.6)
            row("run", at(2, 18), 60, SessionKind.CARDIO, mapOf(150 to 60 * min)), // load 120 of 360
        )
        val thursday = snap(rows, at(3, 19)).currentWeek
        assertEquals(listOf(TrainingBucket.CARDIO), WeeklyCoach.behindPace(thursday).map { it.bucket })

        val saturday = snap(rows, at(5, 19)).currentWeek
        assertEquals(
            listOf(TrainingBucket.STRENGTH, TrainingBucket.CARDIO),
            WeeklyCoach.behindPace(saturday).map { it.bucket },
        )
    }

    @Test
    fun `the widget's pace holds only the days already gone against you`() {
        // Monday morning, nothing done: today is not over, so nothing is behind yet.
        val monday = snap(emptyList(), at(30, 8, Calendar.NOVEMBER)).currentWeek
        assertEquals(0L, WeeklyCoach.paceMillis(monday.strength, monday.daysLeft))
        assertEquals(Pace.ON_PACE, WeeklyCoach.pace(monday.strength, monday.daysLeft))

        // Thursday: three full days gone, so 3/7 of each minimum is expected.
        val rows = listOf(
            row("gym", at(1, 7), 52, SessionKind.STRENGTH), // 52 of 120: ahead of 3/7 (51.4)
            row("run", at(2, 18), 60, SessionKind.CARDIO, mapOf(150 to 60 * min)), // load 120 of 360
        )
        val thursday = snap(rows, at(3, 8)).currentWeek
        assertEquals(120 * min * 3 / 7, WeeklyCoach.paceMillis(thursday.strength, thursday.daysLeft))
        assertEquals(Pace.ON_PACE, WeeklyCoach.pace(thursday.strength, thursday.daysLeft))
        assertEquals(Pace.BEHIND, WeeklyCoach.pace(thursday.cardio, thursday.daysLeft))

        // Met and maxed win over pace.
        val done = listOf(
            row("gym1", at(1, 7), 120, SessionKind.STRENGTH),
            row("run1", at(2, 18), 180, SessionKind.CARDIO, mapOf(150 to 180 * min)), // load 360
            row("run2", at(3, 18), 180, SessionKind.CARDIO, mapOf(150 to 180 * min)), // load 720 = 2×
        )
        val week = snap(done, at(4, 20)).currentWeek
        assertEquals(Pace.MET, WeeklyCoach.pace(week.strength, week.daysLeft))
        assertEquals(Pace.MAXED, WeeklyCoach.pace(week.cardio, week.daysLeft))
    }
}
