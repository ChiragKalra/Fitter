package com.bruhascended.fitapp.ui.score

import com.bruhascended.db.score.entities.DailyScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import com.bruhascended.fitapp.util.GeminiErrorSanitizer


/**
 * JVM unit tests for [DailyScore] computed properties and helpers.
 *
 * No Android context required — pure Kotlin.
 */
class DailyScoreLogicTest {

    // ── totalScore ────────────────────────────────────────────────────────────

    @Test
    fun totalScoreIsZeroWhenAllCategoriesAreZero() {
        val score = DailyScore(dateMillis = 0L, fitness = 0, diet = 0, productivity = 0, passion = 0, wellness = 0)
        assertEquals(0, score.totalScore)
    }

    @Test
    fun totalScoreIs100WhenAllCategoriesAreMax() {
        val score = DailyScore(dateMillis = 0L, fitness = 4, diet = 4, productivity = 4, passion = 4, wellness = 4)
        assertEquals(100, score.totalScore)
    }

    @Test
    fun totalScoreIsCorrectForMixedValues() {
        // (1+2+3+4+0) * 5 = 10 * 5 = 50
        val score = DailyScore(dateMillis = 0L, fitness = 1, diet = 2, productivity = 3, passion = 4, wellness = 0)
        assertEquals(50, score.totalScore)
    }

    @Test
    fun totalScoreMultiplierIsFive() {
        // Each unit of each category contributes exactly 5 to the total
        for (value in 0..4) {
            val score = DailyScore(
                dateMillis = 0L,
                fitness = value,
                diet = 0,
                productivity = 0,
                passion = 0,
                wellness = 0,
            )
            assertEquals(
                "fitness=$value should contribute ${value * 5} to totalScore",
                value * 5,
                score.totalScore,
            )
        }
    }

    @Test
    fun totalScoreRangeIsAlways0To100ForValidInputs() {
        // Exhaustive check over all valid combinations
        for (f in 0..4) for (d in 0..4) for (p in 0..4) for (pa in 0..4) for (w in 0..4) {
            val score = DailyScore(dateMillis = 0L, fitness = f, diet = d, productivity = p, passion = pa, wellness = w)
            assertTrue("totalScore must be >= 0, got ${score.totalScore}", score.totalScore >= 0)
            assertTrue("totalScore must be <= 100, got ${score.totalScore}", score.totalScore <= 100)
        }
    }

    @Test
    fun totalScoreIsAlwaysMultipleOfFiveForValidInputs() {
        for (f in 0..4) for (d in 0..4) for (p in 0..4) for (pa in 0..4) for (w in 0..4) {
            val score = DailyScore(dateMillis = 0L, fitness = f, diet = d, productivity = p, passion = pa, wellness = w)
            assertEquals(
                "totalScore must be a multiple of 5 for f=$f d=$d p=$p pa=$pa w=$w",
                0,
                score.totalScore % 5,
            )
        }
    }

    // ── categoryValue extension ───────────────────────────────────────────────

    @Test
    fun categoryValueReturnsCorrectFieldForEachCategory() {
        val score = DailyScore(
            dateMillis = 0L,
            fitness = 1,
            diet = 2,
            productivity = 3,
            passion = 4,
            wellness = 0,
        )
        assertEquals(1, score.categoryValue(ScoreCategory.FITNESS))
        assertEquals(2, score.categoryValue(ScoreCategory.DIET))
        assertEquals(3, score.categoryValue(ScoreCategory.PRODUCTIVITY))
        assertEquals(4, score.categoryValue(ScoreCategory.PASSION))
        assertEquals(0, score.categoryValue(ScoreCategory.WELLNESS))
    }

    // ── DailyScore.dayStartMillis ─────────────────────────────────────────────

    @Test
    fun dayStartMillisStripsHoursMinutesSecondsMillis() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 15)
            set(Calendar.MINUTE, 42)
            set(Calendar.SECOND, 17)
            set(Calendar.MILLISECOND, 999)
        }
        val result = DailyScore.dayStartMillis(cal.timeInMillis)
        val resultCal = Calendar.getInstance().apply { timeInMillis = result }

        assertEquals(0, resultCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, resultCal.get(Calendar.MINUTE))
        assertEquals(0, resultCal.get(Calendar.SECOND))
        assertEquals(0, resultCal.get(Calendar.MILLISECOND))
    }

    @Test
    fun dayStartMillisPreservesDateComponent() {
        val cal = Calendar.getInstance().apply {
            set(2025, Calendar.JUNE, 15, 23, 59, 59)
            set(Calendar.MILLISECOND, 999)
        }
        val result = DailyScore.dayStartMillis(cal.timeInMillis)
        val resultCal = Calendar.getInstance().apply { timeInMillis = result }

        assertEquals(2025, resultCal.get(Calendar.YEAR))
        assertEquals(Calendar.JUNE, resultCal.get(Calendar.MONTH))
        assertEquals(15, resultCal.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun dayStartMillisIsIdempotent() {
        val now = System.currentTimeMillis()
        val once = DailyScore.dayStartMillis(now)
        val twice = DailyScore.dayStartMillis(once)
        assertEquals("dayStartMillis must be idempotent", once, twice)
    }

    // ── DailyScore.forToday ───────────────────────────────────────────────────

    @Test
    fun forTodayHasZeroScoresAndNullNote() {
        val today = DailyScore.forToday()
        assertEquals(0, today.fitness)
        assertEquals(0, today.diet)
        assertEquals(0, today.productivity)
        assertEquals(0, today.passion)
        assertEquals(0, today.wellness)
        assertEquals(null, today.note)
        assertEquals(0, today.totalScore)
    }

    @Test
    fun forTodayDateMillisIsTodayMidnight() {
        val today = DailyScore.forToday()
        val expectedMidnight = DailyScore.dayStartMillis(System.currentTimeMillis())
        assertEquals(expectedMidnight, today.dateMillis)
    }

    // ── ScoreReminderScheduler.clampMinutes ───────────────────────────────────

    @Test
    fun clampMinutesKeepsValidValues() {
        assertEquals(0, com.bruhascended.fitapp.reminders.ScoreReminderScheduler.clampMinutes(0))
        assertEquals(60, com.bruhascended.fitapp.reminders.ScoreReminderScheduler.clampMinutes(60))
        assertEquals(23 * 60, com.bruhascended.fitapp.reminders.ScoreReminderScheduler.clampMinutes((23 * 60).toLong()))
        assertEquals(23 * 60 + 59, com.bruhascended.fitapp.reminders.ScoreReminderScheduler.clampMinutes((23 * 60 + 59).toLong()))
    }

    @Test
    fun clampMinutesClampsBelowZero() {
        assertEquals(0, com.bruhascended.fitapp.reminders.ScoreReminderScheduler.clampMinutes(-1))
        assertEquals(0, com.bruhascended.fitapp.reminders.ScoreReminderScheduler.clampMinutes(-1000))
    }

    @Test
    fun clampMinutesClampsAboveMax() {
        val max = 23 * 60 + 59
        assertEquals(max, com.bruhascended.fitapp.reminders.ScoreReminderScheduler.clampMinutes((max + 1).toLong()))
        assertEquals(max, com.bruhascended.fitapp.reminders.ScoreReminderScheduler.clampMinutes(9999))
    }

    @Test
    fun defaultReminderTimeIs11PM() {
        assertEquals(
            "Default reminder must be 23:00 (1380 minutes)",
            23 * 60,
            com.bruhascended.fitapp.reminders.ScoreReminderScheduler.DEFAULT_MINUTES,
        )
    }

    // ── GeminiErrorSanitizer ───────────────────────────────────────────────

    @Test
    fun geminiErrorSanitizerSanitizesRateLimits() {
        val raw = "Gemini HTTP 429: { \"error\": { \"code\": 429, \"status\": \"RESOURCE_EXHAUSTED\" } }"
        assertEquals(
            "AI estimation is temporarily unavailable due to rate limits. Please try again later.",
            GeminiErrorSanitizer.sanitize(raw)
        )
        assertTrue(GeminiErrorSanitizer.sanitize("quota exceeded").contains("rate limits"))
    }

    @Test
    fun geminiErrorSanitizerSanitizesConnectionErrors() {
        val raw = "java.net.UnknownHostException: Unable to resolve host \"generativelanguage.googleapis.com\""
        assertEquals(
            "Could not connect to service. Please check your internet connection.",
            GeminiErrorSanitizer.sanitize(raw)
        )
        assertTrue(GeminiErrorSanitizer.sanitize("timeout").contains("internet connection"))
        assertTrue(GeminiErrorSanitizer.sanitize("SocketTimeoutException").contains("internet connection"))
    }

    @Test
    fun geminiErrorSanitizerSanitizesConfigErrors() {
        val raw = "IllegalStateException: No Gemini API key configured"
        assertEquals(
            "AI features are not configured. Please check your API key.",
            GeminiErrorSanitizer.sanitize(raw)
        )
    }

    @Test
    fun geminiErrorSanitizerHandlesNullOrBlank() {
        assertEquals("AI service is temporarily unavailable.", GeminiErrorSanitizer.sanitize(null))
        assertEquals("AI service is temporarily unavailable.", GeminiErrorSanitizer.sanitize(""))
    }
}
