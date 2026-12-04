package com.bruhascended.fitapp.ui.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for [ScoreCategory] and [scoreColor] domain logic.
 *
 * These are pure Kotlin tests — no Android context required.
 */
class ScoreCategoryTest {

    // ── ScoreCategory enum completeness ───────────────────────────────────────

    @Test
    fun allFiveCategoriesExist() {
        val names = ScoreCategory.entries.map { it.name }
        assertTrue(names.contains("FITNESS"))
        assertTrue(names.contains("DIET"))
        assertTrue(names.contains("PRODUCTIVITY"))
        assertTrue(names.contains("PASSION"))
        assertTrue(names.contains("WELLNESS"))
        assertEquals("There must be exactly 5 categories", 5, ScoreCategory.entries.size)
    }

    // ── levelLabels ───────────────────────────────────────────────────────────

    @Test
    fun eachCategoryHasExactlyFiveLevelLabels() {
        ScoreCategory.entries.forEach { cat ->
            assertEquals(
                "${cat.name} must have exactly 5 level labels (one per score 0–4)",
                5,
                cat.levelLabels.size,
            )
        }
    }

    @Test
    fun labelForReturnsCorrectLabelForEachScore() {
        ScoreCategory.entries.forEach { cat ->
            for (score in 0..4) {
                val label = cat.labelFor(score)
                assertNotNull("labelFor($score) must not be null for ${cat.name}", label)
                assertTrue(
                    "labelFor($score) must not be blank for ${cat.name}",
                    label.isNotBlank(),
                )
                assertEquals(
                    "labelFor($score) must equal levelLabels[$score] for ${cat.name}",
                    cat.levelLabels[score],
                    label,
                )
            }
        }
    }

    @Test
    fun labelForReturnsQuestionMarkForOutOfBoundsScore() {
        ScoreCategory.entries.forEach { cat ->
            assertEquals("?", cat.labelFor(-1))
            assertEquals("?", cat.labelFor(5))
            assertEquals("?", cat.labelFor(100))
        }
    }

    // ── icon and displayName ──────────────────────────────────────────────────

    @Test
    fun eachCategoryHasNonBlankDisplayName() {
        ScoreCategory.entries.forEach { cat ->
            assertTrue(
                "${cat.name} must have a non-blank displayName",
                cat.displayName.isNotBlank(),
            )
        }
    }

    @Test
    fun eachCategoryHasIconResource() {
        ScoreCategory.entries.forEach { cat ->
            assertTrue(
                "${cat.name} must have a drawable icon",
                cat.iconRes != 0,
            )
        }
    }

    // ── scoreColor tiers ──────────────────────────────────────────────────────

    @Test
    fun scoreColorTierBoundaries() {
        // 0–39 → Red, 40–59 → Yellow, 60–79 → Cyan, 80–100 → Green
        // We just verify the function doesn't crash and returns distinct colors per tier
        val red    = scoreColor(0)
        val red2   = scoreColor(39)
        val yellow = scoreColor(40)
        val yellow2 = scoreColor(59)
        val cyan   = scoreColor(60)
        val cyan2  = scoreColor(79)
        val green  = scoreColor(80)
        val green2 = scoreColor(100)

        assertEquals("0 and 39 must map to the same color (red tier)", red, red2)
        assertEquals("40 and 59 must map to the same color (yellow tier)", yellow, yellow2)
        assertEquals("60 and 79 must map to the same color (cyan tier)", cyan, cyan2)
        assertEquals("80 and 100 must map to the same color (green tier)", green, green2)

        // Each tier must be a different color
        val tiers = listOf(red, yellow, cyan, green)
        assertEquals(
            "All 4 score tiers must map to distinct colors",
            4,
            tiers.toSet().size,
        )
    }

    @Test
    fun scoreColorNeverThrowsForAnyIntInput() {
        // Boundary and out-of-range values must not throw
        listOf(Int.MIN_VALUE, -1, 0, 1, 39, 40, 59, 60, 79, 80, 99, 100, 101, Int.MAX_VALUE)
            .forEach { score ->
                val color = scoreColor(score) // must not throw
                assertNotNull("scoreColor($score) must not return null", color)
            }
    }
}
