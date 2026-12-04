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

    @Test
    fun `zones match Garmin's default boundaries`() {
        val z = HrZones(190)
        assertEquals(114, z.zone2FromBpm)
        assertEquals(133, z.zone3FromBpm)
        assertEquals(HrZones.Zone.BELOW_ZONE2, z.bucketOf(113))
        assertEquals(HrZones.Zone.ZONE2, z.bucketOf(132))
        assertEquals(HrZones.Zone.ZONE3_PLUS, z.bucketOf(133))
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
    fun `a week totals each bucket and knows which minimums are met`() {
        val rows = listOf(
            row("gym1", at(1, 7), 70, SessionKind.STRENGTH),
            row("gym2", at(3, 7), 60, SessionKind.STRENGTH),
            row("run", at(2, 18), 50, SessionKind.CARDIO, mapOf(120 to 30 * min, 150 to 15 * min, 100 to 5 * min)),
            row("walk", at(4, 18), 30, SessionKind.CARDIO, noHrMin = 30),
        )
        val snap = WeeklyCoach.snapshot(rows, WeeklyTargets(), manualMaxHr = 190, nowMillis = at(4, 20),
            hrAccess = true, lastEvaluatedMillis = 0)
        val week = snap.currentWeek
        assertEquals(130 * min, week.strength.doneMillis)
        assertEquals(15 * min, week.zone3.doneMillis)
        assertEquals(30 * min, week.zone2.doneMillis)
        assertEquals(5 * min, week.belowZone2Millis)
        assertEquals(30 * min, week.noHrMillis)
        assertTrue(week.strength.minimumMet)
        assertEquals(10 * min, week.strength.bonusMillis)
        assertFalse(week.zone2.minimumMet)
        assertEquals(1, week.metCount)
        assertEquals(30f / 480f, week.zone2.fractionOfStretch, 0.0001f)
    }

    @Test
    fun `the streak counts full weeks and adds the current one only once it is met`() {
        fun fullWeek(prefix: String, monday: Long) = listOf(
            row("$prefix-g", monday, 120, SessionKind.STRENGTH),
            row("$prefix-c", monday + 3 * 3_600_000L, 300, SessionKind.CARDIO,
                mapOf(120 to 240 * min, 150 to 60 * min)),
        )
        val thisWeek = at(30, 6, Calendar.NOVEMBER)
        val lastWeek = CoachTime.addWeeks(CoachTime.weekStart(thisWeek), -1) + 6 * 3_600_000L
        val twoAgo = CoachTime.addWeeks(CoachTime.weekStart(thisWeek), -2) + 6 * 3_600_000L
        val threeAgo = CoachTime.addWeeks(CoachTime.weekStart(thisWeek), -3) + 6 * 3_600_000L
        val history = fullWeek("w1", lastWeek) + fullWeek("w2", twoAgo) +
            row("w3", threeAgo, 30, SessionKind.STRENGTH)

        val inProgress = WeeklyCoach.snapshot(history, WeeklyTargets(), 190, at(2, 12), true, 0)
        assertEquals(2, inProgress.streakWeeks)
        assertEquals(4, inProgress.weeks.size)

        val met = WeeklyCoach.snapshot(history + fullWeek("w0", thisWeek), WeeklyTargets(), 190, at(2, 12), true, 0)
        assertEquals(3, met.streakWeeks)
    }

    @Test
    fun `behind pace compares against an even share of each minimum`() {
        val rows = listOf(
            row("gym", at(1, 7), 70, SessionKind.STRENGTH), // 70 of 120: ahead of 4/7 (68.6)
            row("run", at(2, 18), 60, SessionKind.CARDIO, mapOf(150 to 40 * min, 120 to 20 * min)),
        )
        val thursday = WeeklyCoach.snapshot(rows, WeeklyTargets(), 190, at(3, 19), true, 0).currentWeek
        val behind = WeeklyCoach.behindPace(thursday).map { it.bucket }
        assertEquals(listOf(TrainingBucket.ZONE2), behind)

        val saturday = WeeklyCoach.snapshot(rows, WeeklyTargets(), 190, at(5, 19), true, 0).currentWeek
        // By Saturday evening six sevenths are due: 40 of 60 zone 3+ minutes is now behind too.
        assertEquals(
            listOf(TrainingBucket.STRENGTH, TrainingBucket.ZONE3, TrainingBucket.ZONE2),
            WeeklyCoach.behindPace(saturday).map { it.bucket },
        )
    }

    @Test
    fun `max HR is typed, else the higher of the default and the hardest peak`() {
        val easy = row("easy", at(1, 7), 40, SessionKind.CARDIO, mapOf(150 to 40 * min))
        val hard = row("hard", at(2, 7), 40, SessionKind.CARDIO, mapOf(150 to 20 * min, 192 to 20 * min))
        val blip = row("blip", at(3, 7), 5, SessionKind.CARDIO, mapOf(210 to 5 * min))

        assertEquals(MaxHrSource.MANUAL, WeeklyCoach.zoneSetup(178, listOf(hard)).source)
        assertEquals(178, WeeklyCoach.zoneSetup(178, listOf(hard)).zones.maxHr)

        val fromDefault = WeeklyCoach.zoneSetup(null, listOf(easy, blip))
        assertEquals(MaxHrSource.DEFAULT, fromDefault.source)
        assertEquals(HrZones.DEFAULT_MAX_HR, fromDefault.zones.maxHr)

        val estimated = WeeklyCoach.zoneSetup(null, listOf(easy, hard, blip))
        assertEquals(MaxHrSource.ESTIMATED, estimated.source)
        assertEquals(192, estimated.zones.maxHr)
        assertEquals("hard", estimated.estimatedFrom?.hcId)
    }

    @Test
    fun `changing max HR re-zones stored history`() {
        val rows = listOf(row("run", at(2, 18), 60, SessionKind.CARDIO, mapOf(130 to 60 * min)))
        val at190 = WeeklyCoach.snapshot(rows, WeeklyTargets(), 190, at(4, 20), true, 0).currentWeek
        val at180 = WeeklyCoach.snapshot(rows, WeeklyTargets(), 180, at(4, 20), true, 0).currentWeek
        assertEquals(60 * min, at190.zone2.doneMillis)
        assertEquals(60 * min, at180.zone3.doneMillis)
    }
}
