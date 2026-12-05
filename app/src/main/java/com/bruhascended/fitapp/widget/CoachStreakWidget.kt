package com.bruhascended.fitapp.widget

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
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
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.coach.Pace
import com.bruhascended.fitapp.repository.coachRepository
import com.bruhascended.fitapp.ui.main.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.math.min

/**
 * The home-screen week: one meter per weekly minimum, each led by a big "what's left" figure.
 *
 * Each bar runs 0 → 2× with the minimum ticked at the middle. A darker stretch of track shows
 * where an even pace would have the bar by today, so falling behind is visible before any words.
 * The cardio bar is stacked by heart-rate zone, as on the Coach tab.
 *
 * Exact sizing, so the bars are drawn in real dp and fill whatever the launcher gives. Four faces
 * by height (see [Face]); narrower widths drop words, never figures.
 *
 * The class keeps its old name (and [CoachStreakWidgetReceiver] its manifest entry) so a widget
 * already on the home screen survives every redesign.
 */
class CoachStreakWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    /** Null on purpose: Room already owns the state, and a per-widget DataStore could drift from it. */
    override val stateDefinition: GlanceStateDefinition<*>? = null

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val started = SystemClock.elapsedRealtime()
        val (initial, providers, palette) = withContext(Dispatchers.IO) {
            Triple(
                loadSafely(context) { CoachWidgetStateLoader.load(context) },
                CoachWidgetTheme.colorProviders(context),
                CoachWidgetColors.resolve(context),
            )
        }
        // Everything above is local (Room, DataStore, resources); this says how long it took.
        Log.d(TAG, "read the week in ${SystemClock.elapsedRealtime() - started}ms")
        // Glance recomposes a session that is still alive instead of calling provideGlance again,
        // so a refresh that lands while one is open must reach it through Room.
        val updates = context.coachRepository().sessionsFlow()
            .map { rows ->
                loadSafely(context) { CoachWidgetStateLoader.load(context, rows, System.currentTimeMillis()) }
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)
        provideContent {
            val state by updates.collectAsState(initial = initial)
            GlanceTheme(colors = providers) {
                WeekFace(state = state, palette = palette)
            }
        }
    }

    private inline fun loadSafely(context: Context, load: () -> CoachWidgetState): CoachWidgetState =
        try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the Coach week; drawing the empty face", e)
            CoachWidgetState.empty(context)
        }

    private companion object {
        const val TAG = "CoachWidget"
    }
}

/**
 * The faces, tallest first. Each minimum height is what that face's content measures (checked by
 * CoachWidgetStatesTest at exactly these sizes), so a face is only used where it fits whole.
 */
private enum class Face { FULL, MEDIUM, COMPACT, STRIP }

/** Header, then per target: label and status, the big figure, the bar. */
private val FULL_MIN_HEIGHT = 200.dp

/** Header, then per target: label and figure on one line over the bar. */
private val MEDIUM_MIN_HEIGHT = 124.dp

/** Header over one line per target. Below this, the lines alone. */
private val COMPACT_MIN_HEIGHT = 90.dp

/** Narrower than this, status words and the "of" detail drop; the icons stay. */
private val NARROW_WIDTH = 290.dp

/** Narrower than this, the figure's "to go" drops too, so the figure itself never truncates. */
private val TIGHT_WIDTH = 230.dp

/** Internal, not private, only so CoachWidgetStatesTest can draw every state. */
@Composable
internal fun WeekFace(state: CoachWidgetState, palette: CoachWidgetColors) {
    val context = LocalContext.current
    val size = LocalSize.current
    val face = when {
        size.height >= FULL_MIN_HEIGHT -> Face.FULL
        size.height >= MEDIUM_MIN_HEIGHT -> Face.MEDIUM
        size.height >= COMPACT_MIN_HEIGHT -> Face.COMPACT
        else -> Face.STRIP
    }
    val narrow = size.width < NARROW_WIDTH
    val tight = size.width < TIGHT_WIDTH
    val hPad = if (face == Face.FULL || face == Face.MEDIUM) 16.dp else 14.dp
    val vPad = when (face) {
        Face.FULL -> 12.dp
        Face.MEDIUM, Face.COMPACT -> 8.dp
        Face.STRIP -> 6.dp
    }
    val inner = (size.width - hPad * 2).coerceAtLeast(0.dp)
    val openCoach = Intent(context, MainActivity::class.java).apply {
        putExtra(MainActivity.EXTRA_OPEN_COACH, true)
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(palette.surface)
            .widgetCorners()
            .padding(horizontal = hPad, vertical = vPad)
            .clickable(actionStartActivity(openCoach)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val empty = state.emptyMessage
        if (empty != null) {
            if (face != Face.STRIP) Header(state, palette, compact = face != Face.FULL, tight = tight)
            Spacer(GlanceModifier.defaultWeight())
            Text(text = empty, maxLines = 2, style = TextStyle(color = palette.dim, fontSize = 13.sp))
            Spacer(GlanceModifier.defaultWeight())
            return@Column
        }
        when (face) {
            Face.FULL -> {
                Header(state, palette, compact = false, tight = tight)
                Spacer(GlanceModifier.defaultWeight())
                state.rows.forEachIndexed { i, row ->
                    if (i > 0) Spacer(GlanceModifier.height(10.dp))
                    FullRow(row, palette, inner, narrow)
                }
            }
            Face.MEDIUM -> {
                Header(state, palette, compact = true, tight = tight)
                Spacer(GlanceModifier.defaultWeight())
                state.rows.forEachIndexed { i, row ->
                    if (i > 0) Spacer(GlanceModifier.height(6.dp))
                    MediumRow(row, palette, inner, narrow, tight)
                }
            }
            Face.COMPACT -> {
                Header(state, palette, compact = true, tight = tight)
                Spacer(GlanceModifier.defaultWeight())
                state.rows.forEachIndexed { i, row ->
                    if (i > 0) Spacer(GlanceModifier.height(4.dp))
                    StripRow(row, palette, inner, narrow, tight)
                }
            }
            Face.STRIP -> {
                state.rows.forEachIndexed { i, row ->
                    if (i > 0) Spacer(GlanceModifier.height(6.dp))
                    StripRow(row, palette, inner, narrow, tight)
                }
            }
        }
    }
}

/** Matches the launcher's own widget corners where the platform publishes them. */
private fun GlanceModifier.widgetCorners(): GlanceModifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        cornerRadius(android.R.dimen.system_app_widget_background_radius)
    } else {
        cornerRadius(16.dp)
    }

@Composable
private fun Header(state: CoachWidgetState, palette: CoachWidgetColors, compact: Boolean, tight: Boolean) {
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // Too tight for both: the chip ("2 days left", "All done") already says it's this week.
        if (!tight || state.chip == null) {
            Text(
                text = state.title,
                maxLines = 1,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = if (compact) 13.sp else 15.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
        state.age?.let {
            Text(
                text = if (tight && state.chip != null) it else "  $it",
                maxLines = 1,
                style = TextStyle(color = palette.faint, fontSize = 11.sp),
            )
        }
        Spacer(GlanceModifier.defaultWeight())
        state.chip?.let { Chip(text = it, done = state.allMet, palette = palette, compact = compact) }
    }
}

/** Days left, or "All done" with the tick. */
@Composable
private fun Chip(text: String, done: Boolean, palette: CoachWidgetColors, compact: Boolean) {
    Row(
        modifier = GlanceModifier
            .background(palette.track)
            .cornerRadius(12.dp)
            .padding(horizontal = 9.dp, vertical = if (compact) 2.dp else 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (done) {
            StatusIcon(R.drawable.widget_coach_ic_met, 12.dp)
            Spacer(GlanceModifier.width(4.dp))
        }
        Text(
            text = text,
            maxLines = 1,
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = if (compact) 11.sp else 12.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
}

/**
 * Label and status on top, the big figure with its detail below, then the bar.
 *
 *     Hypertrophy                    ⚠ Behind pace
 *     46m to go                       1h 14m of 2h
 *     [██████████▒▒▒░░░░░░░░░|░░░░░░░░░░░░░░░░░░]
 */
@Composable
private fun FullRow(row: CoachWidgetState.Row, palette: CoachWidgetColors, width: Dp, narrow: Boolean) {
    Column(modifier = GlanceModifier.fillMaxWidth().semantics { contentDescription = row.description }) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = row.label,
                maxLines = 1,
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium),
            )
            Spacer(GlanceModifier.defaultWeight())
            Status(row, palette, fontSize = 12.sp, iconSize = 13.dp, withText = !narrow)
        }
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Hero(row, palette, heroSize = 24.sp, suffixSize = 13.sp, suffixLift = 4.dp, withSuffix = true)
            Spacer(GlanceModifier.defaultWeight())
            if (!narrow) {
                Text(
                    text = row.detail,
                    maxLines = 1,
                    modifier = GlanceModifier.padding(bottom = 4.dp),
                    style = TextStyle(color = palette.dim, fontSize = 12.sp),
                )
            }
        }
        Spacer(GlanceModifier.height(2.dp))
        MeterBar(row, palette, width, barHeight = 12.dp, overhang = 2.dp)
    }
}

/** One line of words over a thinner bar: label and status left, the figure right. */
@Composable
private fun MediumRow(
    row: CoachWidgetState.Row,
    palette: CoachWidgetColors,
    width: Dp,
    narrow: Boolean,
    tight: Boolean,
) {
    Column(modifier = GlanceModifier.fillMaxWidth().semantics { contentDescription = row.description }) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(
                text = row.label,
                maxLines = 1,
                modifier = GlanceModifier.padding(bottom = 2.dp),
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium),
            )
            Spacer(GlanceModifier.width(8.dp))
            Box(modifier = GlanceModifier.padding(bottom = 2.dp)) {
                Status(row, palette, fontSize = 11.sp, iconSize = 12.dp, withText = !narrow)
            }
            Spacer(GlanceModifier.defaultWeight())
            Hero(row, palette, heroSize = 18.sp, suffixSize = 11.sp, suffixLift = 2.dp, withSuffix = !tight)
        }
        Spacer(GlanceModifier.height(2.dp))
        MeterBar(row, palette, width, barHeight = 10.dp, overhang = 2.dp)
    }
}

/**
 * Label, bar, status icon and figure on a single line. Narrow drops "to go"; tight also swaps in
 * the short label and drops the icon, so the widths below always add up to the space there is.
 */
@Composable
private fun StripRow(row: CoachWidgetState.Row, palette: CoachWidgetColors, width: Dp, narrow: Boolean, tight: Boolean) {
    val labelWidth = when {
        tight -> 46.dp
        narrow -> 70.dp
        else -> 76.dp
    }
    val valueWidth = when {
        tight -> 52.dp
        narrow -> 56.dp
        else -> 84.dp
    }
    val iconSlot = if (tight) 4.dp else 12.dp + 6.dp
    val gap = 8.dp
    val barWidth = (width - labelWidth - gap - iconSlot - valueWidth).coerceAtLeast(0.dp)
    Row(
        modifier = GlanceModifier.fillMaxWidth().semantics { contentDescription = row.description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (tight) row.shortLabel else row.label,
            maxLines = 1,
            modifier = GlanceModifier.width(labelWidth),
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 11.sp, fontWeight = FontWeight.Medium),
        )
        MeterBar(row, palette, barWidth, barHeight = 8.dp, overhang = 3.dp)
        Spacer(GlanceModifier.width(gap))
        Box(modifier = GlanceModifier.width(iconSlot), contentAlignment = Alignment.CenterStart) {
            if (!tight) statusIcon(row.pace)?.let { StatusIcon(it, 12.dp) }
        }
        Text(
            text = if (narrow) row.hero else "${row.hero} ${row.heroSuffix}",
            maxLines = 1,
            modifier = GlanceModifier.width(valueWidth),
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
            ),
        )
    }
}

/** "46m to go": the figure in bold ink, its suffix dim and lifted toward the figure's baseline. */
@Composable
private fun Hero(
    row: CoachWidgetState.Row,
    palette: CoachWidgetColors,
    heroSize: TextUnit,
    suffixSize: TextUnit,
    suffixLift: Dp,
    withSuffix: Boolean,
) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = row.hero,
            maxLines = 1,
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = heroSize, fontWeight = FontWeight.Bold),
        )
        if (withSuffix) Text(
            text = " ${row.heroSuffix}",
            maxLines = 1,
            modifier = GlanceModifier.padding(bottom = suffixLift),
            style = TextStyle(color = palette.dim, fontSize = suffixSize),
        )
    }
}

/**
 * Icon plus words, never colour alone: amber triangle for behind, green tick for met. The words
 * stay in text ink; "On pace" is dim and iconless because it asks nothing of you.
 */
@Composable
private fun Status(
    row: CoachWidgetState.Row,
    palette: CoachWidgetColors,
    fontSize: TextUnit,
    iconSize: Dp,
    withText: Boolean,
) {
    val icon = statusIcon(row.pace)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) StatusIcon(icon, iconSize)
        if (withText) {
            if (icon != null) Spacer(GlanceModifier.width(4.dp))
            Text(
                text = row.status,
                maxLines = 1,
                style = TextStyle(
                    color = if (row.pace == Pace.ON_PACE) palette.dim else GlanceTheme.colors.onSurface,
                    fontSize = fontSize,
                    fontWeight = if (row.pace == Pace.BEHIND) FontWeight.Medium else FontWeight.Normal,
                ),
            )
        }
    }
}

@DrawableRes
private fun statusIcon(pace: Pace): Int? = when (pace) {
    Pace.BEHIND -> R.drawable.widget_coach_ic_behind
    Pace.MET, Pace.MAXED -> R.drawable.widget_coach_ic_met
    Pace.ON_PACE -> null
}

@Composable
private fun StatusIcon(@DrawableRes icon: Int, size: Dp) {
    Image(provider = ImageProvider(icon), contentDescription = null, modifier = GlanceModifier.size(size))
}

/**
 * 0 → 2× of the minimum, the minimum ticked at the middle.
 *
 * Layers, back to front: the track; the pace stretch (track darkened up to where an even pace
 * would have the bar by the start of today); the fill. The tick sits outside the clipped track so
 * it can overhang it.
 */
@Composable
private fun MeterBar(
    row: CoachWidgetState.Row,
    palette: CoachWidgetColors,
    width: Dp,
    barHeight: Dp,
    overhang: Dp,
) {
    Box(
        modifier = GlanceModifier.width(width).height(barHeight + overhang * 2),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = GlanceModifier
                .width(width)
                .height(barHeight)
                .cornerRadius(barHeight / 2)
                .background(palette.track),
        ) {
            val paceWidth = width * row.paceFraction
            if (paceWidth >= 1.dp) {
                Box(modifier = GlanceModifier.width(paceWidth).fillMaxHeight().background(palette.pace)) {}
            }
            Fill(row, palette, width)
        }
        Row(modifier = GlanceModifier.width(width).fillMaxHeight()) {
            Spacer(GlanceModifier.width(width / 2 - 1.dp))
            Box(modifier = GlanceModifier.width(2.dp).fillMaxHeight().background(palette.faint)) {}
        }
    }
}

/**
 * Cardio: one block per zone, lightest first. Hypertrophy: the theme accent up to the minimum;
 * once met, the minimum turns green and anything past it is a softer green. Neighbouring blocks
 * keep a 2dp gap so they never merge.
 */
@Composable
private fun Fill(row: CoachWidgetState.Row, palette: CoachWidgetColors, width: Dp) {
    val gap = 2.dp
    Row(modifier = GlanceModifier.fillMaxHeight()) {
        if (row.zoneShares.isNotEmpty()) {
            val parts = row.zoneShares
                .mapIndexed { zone, share -> zone to width * share }
                .filter { (_, w) -> w >= 1.dp }
            parts.forEachIndexed { i, (zone, w) ->
                Segment(w, gapAfter = if (i < parts.lastIndex) gap else 0.dp, color = palette.zones[zone])
            }
        } else {
            val met = row.pace == Pace.MET || row.pace == Pace.MAXED
            val first = width * min(row.fill, 0.5f)
            val bonus = width * (row.fill - 0.5f).coerceAtLeast(0f)
            if (!met) {
                if (first >= 1.dp) Segment(first, gapAfter = 0.dp, color = GlanceTheme.colors.primary)
            } else {
                val hasBonus = bonus >= 1.dp
                Segment(first, gapAfter = if (hasBonus) gap else 0.dp, color = palette.counted)
                if (hasBonus) Segment(bonus, gapAfter = 0.dp, color = palette.countedSoft)
            }
        }
    }
}

/** A block [width] wide whose last [gapAfter] is left empty, so the next block starts after a gap. */
@Composable
private fun Segment(width: Dp, gapAfter: Dp, color: ColorProvider) {
    if (gapAfter <= 0.dp) {
        Box(modifier = GlanceModifier.width(width).fillMaxHeight().background(color)) {}
    } else {
        Box(modifier = GlanceModifier.width(width).fillMaxHeight()) {
            Box(
                modifier = GlanceModifier
                    .width((width - gapAfter).coerceAtLeast(0.dp))
                    .fillMaxHeight()
                    .background(color),
            ) {}
        }
    }
}
