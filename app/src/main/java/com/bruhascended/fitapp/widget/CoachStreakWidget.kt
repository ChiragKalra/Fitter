package com.bruhascended.fitapp.widget

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.bruhascended.fitapp.ui.main.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The home-screen week: the two weekly minimums (hypertrophy and cardio load) as bars running 0 → 2×, with the minimum ticked
 * at the middle. A bar turns green once its minimum is met.
 *
 * The class keeps its old name (and [CoachStreakWidgetReceiver] its manifest entry) so a widget
 * already on the home screen survives the switch from the daily streak to weekly minimums.
 */
class CoachStreakWidget : GlanceAppWidget() {

    /** Full face, a narrower face, and a one-row strip that drops the header. */
    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(250.dp, 110.dp),
            DpSize(180.dp, 110.dp),
            DpSize(180.dp, 56.dp),
        )
    )

    /** Null on purpose: Room already owns the state, and a per-widget DataStore could drift from it. */
    override val stateDefinition: GlanceStateDefinition<*>? = null

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val (state, providers, palette) = withContext(Dispatchers.IO) {
            val state = try {
                CoachWidgetStateLoader.load(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not read the Coach week; drawing the empty face", e)
                CoachWidgetState.empty(context)
            }
            Triple(state, CoachWidgetTheme.colorProviders(context), CoachWidgetColors.resolve(context))
        }
        provideContent {
            GlanceTheme(colors = providers) {
                WeekFace(state = state, palette = palette)
            }
        }
    }

    private companion object {
        const val TAG = "CoachWidget"
    }
}

@Composable
private fun WeekFace(state: CoachWidgetState, palette: CoachWidgetColors) {
    val context = LocalContext.current
    val size = LocalSize.current
    val compact = size.height < 90.dp
    val openCoach = Intent(context, MainActivity::class.java).apply {
        putExtra(MainActivity.EXTRA_OPEN_COACH, true)
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(GlanceTheme.colors.surface)
            .cornerRadius(16.dp)
            .padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 10.dp)
            .clickable(actionStartActivity(openCoach)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!compact) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = state.title,
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                )
                state.status?.let {
                    Text(
                        text = it,
                        maxLines = 1,
                        style = TextStyle(
                            color = if (state.statusDone) palette.counted else palette.dim,
                            fontSize = 12.sp,
                            fontWeight = if (state.statusDone) FontWeight.Medium else FontWeight.Normal,
                        ),
                    )
                }
            }
            Spacer(GlanceModifier.defaultWeight())
        }

        val empty = state.emptyMessage
        if (empty != null) {
            Text(text = empty, maxLines = 2, style = TextStyle(color = palette.dim, fontSize = 12.sp))
            if (!compact) Spacer(GlanceModifier.defaultWeight())
            return@Column
        }

        state.rows.forEachIndexed { i, row ->
            if (i > 0) Spacer(GlanceModifier.height(if (compact) 3.dp else 6.dp))
            TargetRow(row = row, palette = palette, compact = compact)
        }
        if (!compact) Spacer(GlanceModifier.defaultWeight())
    }
}

@Composable
private fun TargetRow(row: CoachWidgetState.Row, palette: CoachWidgetColors, compact: Boolean) {
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = row.label,
            maxLines = 1,
            modifier = GlanceModifier.width(if (compact) 64.dp else 76.dp),
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = if (compact) 10.sp else 12.sp),
        )
        Box(
            modifier = GlanceModifier.defaultWeight().height(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            LinearProgressIndicator(
                progress = row.fraction,
                modifier = GlanceModifier.fillMaxWidth().height(6.dp).cornerRadius(3.dp),
                color = if (row.minimumMet) palette.counted else GlanceTheme.colors.primary,
                backgroundColor = palette.track,
            )
            // Two equal weights put the tick exactly at the minimum (the middle of 0 → 2×).
            Row(modifier = GlanceModifier.fillMaxWidth().height(8.dp)) {
                Spacer(GlanceModifier.defaultWeight())
                Box(modifier = GlanceModifier.width(2.dp).height(8.dp).background(palette.faint)) {}
                Spacer(GlanceModifier.defaultWeight())
            }
        }
        Text(
            text = row.value,
            maxLines = 1,
            modifier = GlanceModifier.width(if (compact) 76.dp else 84.dp).padding(start = 8.dp),
            style = TextStyle(
                color = if (row.minimumMet) palette.counted else GlanceTheme.colors.onSurface,
                fontSize = if (compact) 10.sp else 12.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
}
