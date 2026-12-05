package com.bruhascended.fitapp.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bruhascended.db.coach.entities.CoachSession
import com.bruhascended.fitapp.coach.CoachTime
import com.bruhascended.fitapp.coach.HrHistogram
import com.bruhascended.fitapp.coach.SessionKind
import com.bruhascended.fitapp.coach.WeeklyCoach
import com.bruhascended.fitapp.coach.WeeklyTargets
import com.bruhascended.fitapp.ui.theme.AppColorTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Calendar

/**
 * Draws every widget state at every size, light and dark, and writes contact sheets to
 * `Android/data/<app>/files/widget-states/` for review.
 *
 * Each face goes through [GlanceRemoteViews] (the same translation a placed widget gets) and is
 * inflated with RemoteViews.apply, as a launcher does, then captured from a real window so
 * hardware-only effects (rounded clipping) show as they will on a home screen.
 */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@RunWith(AndroidJUnit4::class)
class CoachWidgetStatesTest {

    @get:Rule
    val compose = createComposeRule()

    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val min = 60_000L

    /** Each face at exactly its minimum height (the tightest it is ever drawn), wide and narrow. */
    private enum class Size(val dp: DpSize, val everyState: Boolean = false) {
        FULL_MIN(DpSize(320.dp, 200.dp), everyState = true),
        PLACED_4X2(DpSize(287.dp, 130.dp), everyState = true),
        FULL_TALL(DpSize(340.dp, 260.dp)),
        FULL_NARROW(DpSize(170.dp, 200.dp)),
        MEDIUM_MIN(DpSize(290.dp, 124.dp)),
        MEDIUM_TIGHT(DpSize(200.dp, 124.dp)),
        COMPACT_MIN(DpSize(320.dp, 90.dp)),
        COMPACT_TIGHT(DpSize(200.dp, 90.dp)),
        STRIP_MIN(DpSize(320.dp, 56.dp)),
        STRIP_TIGHT(DpSize(180.dp, 56.dp)),
    }

    private class Case(val name: String, val build: (Context) -> CoachWidgetState)

    // ---- the week of Mon 30 Nov 2026 ----

    private fun at(day: Int, hour: Int, month: Int = Calendar.DECEMBER): Long =
        Calendar.getInstance().apply { clear(); set(2026, month, day, hour, 0) }.timeInMillis

    private fun strength(id: String, start: Long, minutes: Long) = session(id, start, minutes, SessionKind.STRENGTH, null)

    private fun cardio(id: String, start: Long, bpmMinutes: Map<Int, Long>): CoachSession {
        val minutes = bpmMinutes.values.sum()
        return session(id, start, minutes, SessionKind.CARDIO, HrHistogram(bpmMinutes.mapValues { it.value * min }).serialize())
    }

    private fun session(id: String, start: Long, minutes: Long, kind: SessionKind, hist: String?) = CoachSession(
        hcId = id,
        startMillis = start,
        endMillis = start + minutes * min,
        dayMillis = CoachTime.dayStart(start),
        weekStartMillis = CoachTime.weekStart(start),
        exerciseType = if (kind == SessionKind.STRENGTH) 70 else 79,
        sourcePackage = "test",
        kind = kind.storageKey,
        countedMillis = minutes * min,
        overlapMillis = 0,
        hrHistogram = hist,
    )

    private fun case(name: String, now: Long, rows: List<CoachSession>, readAgo: Long = 10 * min) =
        Case(name) { ctx ->
            val week = WeeklyCoach.week(CoachTime.weekStart(now), rows, WeeklyTargets(), now)
            CoachWidgetStateLoader.build(ctx, week, now - readAgo, now, enabled = true)
        }

    private val cases = listOf(
        // Today's real week: Saturday, 74m of hypertrophy, 31m of cardio load, both behind.
        case(
            "behind-both", at(5, 21),
            listOf(
                strength("g1", at(3, 22), 54), strength("g2", at(4, 21), 20),
                cardio("w1", at(4, 21), mapOf(90 to 109L, 110 to 8L)),
            ),
        ),
        case("monday-nothing-yet", at(30, 8, Calendar.NOVEMBER), emptyList()),
        case(
            "on-pace-both", at(2, 9),
            listOf(strength("g1", at(1, 7), 60), cardio("r1", at(1, 18), mapOf(150 to 60L))),
        ),
        case(
            "strength-met-cardio-behind", at(4, 20),
            listOf(strength("g1", at(1, 7), 70), strength("g2", at(3, 7), 60), cardio("r1", at(2, 18), mapOf(150 to 60L))),
        ),
        case(
            "all-met", at(5, 12),
            listOf(strength("g1", at(1, 7), 150), cardio("r1", at(2, 7), mapOf(150 to 180L))),
        ),
        case(
            "both-maxed", at(6, 12),
            listOf(
                strength("g1", at(1, 7), 120), strength("g2", at(3, 7), 125),
                cardio("r1", at(2, 7), mapOf(150 to 180L)), cardio("r2", at(4, 7), mapOf(150 to 185L)),
            ),
        ),
        case(
            "last-day-behind", at(6, 10),
            listOf(strength("g1", at(2, 7), 90), cardio("r1", at(3, 7), mapOf(150 to 100L))),
        ),
        case(
            "all-six-zones", at(5, 12),
            listOf(
                strength("g1", at(1, 7), 60),
                cardio("r1", at(2, 7), mapOf(95 to 60L, 110 to 60L, 130 to 60L, 150 to 30L, 170 to 20L, 185 to 10L)),
            ),
        ),
        case(
            "stale-5h", at(3, 14),
            listOf(strength("g1", at(1, 7), 60), cardio("r1", at(2, 18), mapOf(150 to 60L))),
            readAgo = 5 * 60 * min,
        ),
        Case("never-read") { ctx -> CoachWidgetStateLoader.build(ctx, null, 0L, at(5, 12), enabled = true) },
        Case("coach-off") { ctx -> CoachWidgetStateLoader.build(ctx, null, 0L, at(5, 12), enabled = false) },
    )

    private fun themed(night: Boolean): Context {
        val config = Configuration(app.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        return app.createConfigurationContext(config)
    }

    @Test
    fun drawEveryState() {
        val out = File(app.getExternalFilesDir(null), "widget-states").apply { deleteRecursively(); mkdirs() }
        var face by mutableStateOf<Pair<android.view.View, DpSize>?>(null)
        compose.setContent {
            val current = face ?: return@setContent
            Box(
                Modifier
                    .testTag("frame")
                    .background(androidx.compose.ui.graphics.Color(0xFF5F7A80))
                    .padding(8.dp)
            ) {
                // Keyed: AndroidView only calls its factory once, and every case is a new view.
                key(current.first) {
                    AndroidView(
                        factory = { current.first },
                        modifier = Modifier.size(current.second.width, current.second.height),
                    )
                }
            }
        }

        val sheets = mutableMapOf<String, MutableList<Pair<String, Bitmap>>>()
        for (night in listOf(false, true)) {
            val ctx = themed(night)
            val providers = CoachWidgetTheme.colorProviders(ctx, AppColorTheme.LIME.seed)
            val palette = CoachWidgetColors.resolve(ctx)
            val mode = if (night) "dark" else "light"
            for (size in Size.values()) {
                // Every state at the two sizes people actually use; the edge sizes get a spread.
                val chosen = if (size.everyState) cases else cases.filter {
                    it.name in setOf("behind-both", "strength-met-cardio-behind", "both-maxed", "all-six-zones", "never-read")
                }
                for (case in chosen) {
                    val state = case.build(ctx)
                    val remoteViews = runBlocking {
                        GlanceRemoteViews().compose(ctx, size.dp) {
                            GlanceTheme(colors = providers) { WeekFace(state, palette) }
                        }.remoteViews
                    }
                    val view = remoteViews.apply(ctx, FrameLayout(ctx))
                    compose.runOnIdle { face = view to size.dp }
                    compose.waitForIdle()
                    val bmp = compose.onNodeWithTag("frame").captureToImage().asAndroidBitmap()
                    sheets.getOrPut("$mode-${size.name.lowercase()}") { mutableListOf() } += case.name to bmp
                }
            }
        }
        sheets.forEach { (name, shots) -> writeSheet(File(out, "$name.png"), shots) }
        assertTrue(out.listFiles().orEmpty().isNotEmpty())
    }

    /** Captions above each capture, in a grid two wide. */
    private fun writeSheet(file: File, shots: List<Pair<String, Bitmap>>) {
        val cols = 2
        val caption = 44
        val gap = 24
        val cellW = shots.maxOf { it.second.width }
        val cellH = shots.maxOf { it.second.height } + caption
        val rows = (shots.size + cols - 1) / cols
        val sheet = Bitmap.createBitmap(cols * cellW + (cols + 1) * gap, rows * cellH + (rows + 1) * gap, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(Color.rgb(40, 40, 40)) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 32f }
        shots.forEachIndexed { i, (label, bmp) ->
            val x = gap + (i % cols) * (cellW + gap)
            val y = gap + (i / cols) * (cellH + gap)
            canvas.drawText(label, x.toFloat(), (y + 32).toFloat(), paint)
            canvas.drawBitmap(bmp, x.toFloat(), (y + caption).toFloat(), null)
        }
        file.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
