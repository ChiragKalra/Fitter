package com.bruhascended.fitapp.ui.score

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import com.bruhascended.db.score.DailyScoreDatabaseFactory
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.fitapp.ui.theme.FitAppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/**
 * Compose UI instrumented tests for the Score feature.
 *
 * Uses a real in-memory Room database (matching the project's existing test pattern).
 *
 * Tests cover:
 *  - [LogScoreScreenForTest] renders all 5 categories
 *  - Total score starts at 0/100
 *  - 0-4 selectors update the live total
 *  - Tapping all max values gives 100
 *  - Pre-fill from existing entry
 *  - Empty state renders and button is clickable
 *  - [TodayScoreCardForTest] shows "Tap to log" when no entry
 *  - [TodayScoreCardForTest] shows score when entry exists and is tappable
 *  - [MiniBarChartForTest] renders without crash for various inputs
 */
@RunWith(AndroidJUnit4::class)
class LogScoreUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var db: com.bruhascended.db.score.DailyScoreDatabase

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = DailyScoreDatabaseFactory(context).build()
    }

    @After
    @Throws(IOException::class)
    fun closeDb() {
        db.clearAll()
        db.close()
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private fun todayMillis() = DailyScore.dayStartMillis(System.currentTimeMillis())

    private fun makeRepo(): com.bruhascended.fitapp.repository.DailyScoreRepository {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        return object : com.bruhascended.fitapp.repository.DailyScoreRepository(app) {
            override suspend fun findByDate(dayStartMillis: Long): DailyScore? = withContext(Dispatchers.IO) {
                db.scoreDao().findByDate(dayStartMillis)
            }

            override suspend fun writeEntry(score: DailyScore): Long = withContext(Dispatchers.IO) {
                db.scoreDao().insert(score)
            }
        }
    }

    // ── LogScoreScreen: initial state ─────────────────────────────────────────

    @Test
    fun logScoreScreen_showsAllFiveCategories() {
        composeTestRule.setContent {
            FitAppTheme {
                LogScoreScreenForTest(repo = makeRepo(), dateMillis = todayMillis())
            }
        }

        composeTestRule.onNodeWithText("Fitness").assertIsDisplayed()
        composeTestRule.onNodeWithText("Diet").assertIsDisplayed()
        composeTestRule.onNodeWithText("Productivity").assertIsDisplayed()
        composeTestRule.onNodeWithText("Passion").assertIsDisplayed()
        composeTestRule.onNodeWithText("Wellness").assertIsDisplayed()
    }

    @Test
    fun logScoreScreen_initialTotalScoreIsZero() {
        composeTestRule.setContent {
            FitAppTheme {
                LogScoreScreenForTest(repo = makeRepo(), dateMillis = todayMillis())
            }
        }

        composeTestRule.onNodeWithText("0").assertIsDisplayed()
        composeTestRule.onNodeWithText("/ 100").assertIsDisplayed()
    }

    @Test
    fun logScoreScreen_showsSaveButton() {
        composeTestRule.setContent {
            FitAppTheme {
                LogScoreScreenForTest(repo = makeRepo(), dateMillis = todayMillis())
            }
        }

        composeTestRule.onNodeWithText("Save  0 / 100").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun logScoreScreen_showsNoteField() {
        composeTestRule.setContent {
            FitAppTheme {
                LogScoreScreenForTest(repo = makeRepo(), dateMillis = todayMillis())
            }
        }

        composeTestRule.onNodeWithText("Note (optional)").assertIsDisplayed()
    }

    // ── LogScoreScreen: selector interaction ──────────────────────────────────

    @Test
    fun logScoreScreen_tappingDotUpdatesTotalScore() {
        composeTestRule.setContent {
            FitAppTheme {
                LogScoreScreenForTest(repo = makeRepo(), dateMillis = todayMillis())
            }
        }

        // Tap value "4" (contributes 20) in the first category row (Fitness)
        composeTestRule.onAllNodesWithText("4").onFirst().performClick()
        composeTestRule.waitForIdle()

        // fitness=4, rest=0 → (4)*5 = 20
        composeTestRule.onNodeWithText("20").assertIsDisplayed()
        composeTestRule.onNodeWithText("Save  20 / 100").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun logScoreScreen_tappingAllMaxDotsGives100() {
        composeTestRule.setContent {
            FitAppTheme {
                LogScoreScreenForTest(repo = makeRepo(), dateMillis = todayMillis())
            }
        }

        // Each category row has a max "4" selector. Click all 5.
        val maxNodes = composeTestRule.onAllNodesWithText("4")
        val count = maxNodes.fetchSemanticsNodes().size
        for (i in 0 until count) {
            composeTestRule.onAllNodesWithText("4")[i].performClick()
            composeTestRule.waitForIdle()
        }

        composeTestRule.onNodeWithText("100").assertIsDisplayed()
        composeTestRule.onNodeWithText("Save  100 / 100").performScrollTo().assertIsDisplayed()
    }

    // ── LogScoreScreen: pre-fill from existing entry ──────────────────────────

    @Test
    fun logScoreScreen_prefillsFromExistingEntry() {
        val today = todayMillis()
        // Insert an existing entry into the test db
        val existing = DailyScore(
            dateMillis = today,
            fitness = 3, diet = 2, productivity = 1, passion = 4, wellness = 2,
            note = "Felt good",
        )
        db.scoreDao().insert(existing)
        // (3+2+1+4+2)*5 = 60

        composeTestRule.setContent {
            FitAppTheme {
                LogScoreScreenForTest(repo = makeRepo(), dateMillis = today)
            }
        }

        composeTestRule.waitForIdle()
        // After pre-fill, total should be 60
        composeTestRule.onNodeWithText("60").assertIsDisplayed()
        composeTestRule.onNodeWithText("Save  60 / 100").performScrollTo().assertIsDisplayed()
    }

    // ── Empty state ───────────────────────────────────────────────────────────

    @Test
    fun scoreScreen_emptyStateShowsPrompt() {
        composeTestRule.setContent {
            FitAppTheme {
                EmptyStateForTest(onLogScore = {})
            }
        }

        composeTestRule.onNodeWithText("No scores yet").assertIsDisplayed()
        composeTestRule.onNodeWithText("Log today's score").assertIsDisplayed()
    }

    @Test
    fun scoreScreen_emptyStateButtonIsClickable() {
        var clicked = false
        composeTestRule.setContent {
            FitAppTheme {
                EmptyStateForTest(onLogScore = { clicked = true })
            }
        }

        composeTestRule.onNodeWithText("Log today's score").performClick()
        composeTestRule.waitForIdle()
        assert(clicked) { "Empty state button must invoke onLogScore callback" }
    }

    // ── TodayScoreCard ────────────────────────────────────────────────────────

    @Test
    fun todayScoreCard_showsTapToLogWhenNoEntry() {
        composeTestRule.setContent {
            FitAppTheme {
                TodayScoreCardForTest(entry = null, onTap = {})
            }
        }

        composeTestRule.onNodeWithText("Today").assertIsDisplayed()
        composeTestRule.onNodeWithText("Tap to log your score").assertIsDisplayed()
        composeTestRule.onNodeWithText("—").assertIsDisplayed()
    }

    @Test
    fun todayScoreCard_showsScoreWhenEntryExists() {
        val entry = DailyScore(
            dateMillis = todayMillis(),
            fitness = 4, diet = 4, productivity = 4, passion = 4, wellness = 4,
        )
        composeTestRule.setContent {
            FitAppTheme {
                TodayScoreCardForTest(entry = entry, onTap = {})
            }
        }

        composeTestRule.onNodeWithText("100").assertIsDisplayed()
        composeTestRule.onNodeWithText("/100").assertIsDisplayed()
    }

    @Test
    fun todayScoreCard_isTappable() {
        var tapped = false
        composeTestRule.setContent {
            FitAppTheme {
                TodayScoreCardForTest(entry = null, onTap = { tapped = true })
            }
        }

        composeTestRule.onNodeWithText("Today").performClick()
        composeTestRule.waitForIdle()
        assert(tapped) { "TodayScoreCard must invoke onTap when clicked" }
    }

    // ── MiniBarChart ──────────────────────────────────────────────────────────

    @Test
    fun miniBarChart_rendersWithEmptyList() {
        composeTestRule.setContent {
            FitAppTheme { MiniBarChartForTest(scores = emptyList()) }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun miniBarChart_rendersWithSingleEntry() {
        val scores = listOf(
            DailyScore(dateMillis = todayMillis(), fitness = 2, diet = 2, productivity = 2, passion = 2, wellness = 2),
        )
        composeTestRule.setContent {
            FitAppTheme { MiniBarChartForTest(scores = scores) }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun miniBarChart_rendersWithSevenEntries() {
        val scores = (0..6).map { i ->
            DailyScore(
                dateMillis = DailyScore.dayStartMillis(System.currentTimeMillis() - i * 86_400_000L),
                fitness = i % 5, diet = (i + 1) % 5, productivity = (i + 2) % 5,
                passion = (i + 3) % 5, wellness = (i + 4) % 5,
            )
        }
        composeTestRule.setContent {
            FitAppTheme { MiniBarChartForTest(scores = scores) }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun miniBarChart_rendersZeroScoreWithoutCrash() {
        val scores = listOf(
            DailyScore(dateMillis = todayMillis(), fitness = 0, diet = 0, productivity = 0, passion = 0, wellness = 0),
        )
        composeTestRule.setContent {
            FitAppTheme { MiniBarChartForTest(scores = scores) }
        }
        composeTestRule.waitForIdle()
    }
}
