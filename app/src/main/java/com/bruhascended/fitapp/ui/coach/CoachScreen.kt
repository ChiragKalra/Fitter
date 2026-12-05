package com.bruhascended.fitapp.ui.coach

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Card
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bruhascended.fitapp.R

/**
 * The Coach tab: two weekly minimums and the workouts behind them.
 *
 * Stateless; [CoachUiMapper] has already worded everything off the main thread. A plain scrolling
 * Column rather than a LazyColumn: the page is short and bounded (two bars, one week of workouts,
 * at most 26 compact history rows), and composing it once keeps flings free of re-composition.
 *
 * The app never calls `enableEdgeToEdge`, so the screen pads for the status bar itself, and the
 * floating bottom bar needs the nav-bar height plus slack at the bottom.
 */
@OptIn(ExperimentalMaterialApi::class)
@Composable
internal fun CoachScreen(state: CoachUiState, onEvent: (CoachEvent) -> Unit) {
    val pullState = rememberPullRefreshState(
        refreshing = state.isRefreshing,
        onRefresh = { onEvent(CoachEvent.Refresh) },
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .pullRefresh(pullState)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    PaddingValues(
                        start = 16.dp,
                        top = 12.dp,
                        end = 16.dp,
                        bottom = dimensionResource(R.dimen.main_bottom_nav_height) + 96.dp,
                    )
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TitleRow(onRefresh = { onEvent(CoachEvent.Refresh) })
            WeekNavigator(state, onEvent)
            if (!state.isLoading) {
                TargetsCard(state)
                if (state.askForHeartRate) HeartRateCard(onAllow = { onEvent(CoachEvent.AllowHeartRate) })
                state.widgetPrompt?.let { prompt ->
                    WidgetPromptCard(
                        prompt = prompt,
                        onAction = { onEvent(CoachEvent.WidgetPromptAction(prompt)) },
                        onDismiss = { onEvent(CoachEvent.DismissWidgetPrompt) },
                    )
                }
                state.uncounted.forEach { Caption(it) }

                SectionLabel(stringResource(R.string.coach_sessions))
                if (state.sessions.isEmpty()) {
                    Caption(stringResource(R.string.coach_sessions_empty))
                } else {
                    SessionsCard(state.sessions)
                }

                if (state.history.size > 1) {
                    SectionLabel(stringResource(R.string.coach_history))
                    HistoryCard(state.history, onSelect = { onEvent(CoachEvent.SelectWeek(it)) })
                }

                Footer(state, onOpenSettings = { onEvent(CoachEvent.OpenSettings) })
            }
        }
        PullRefreshIndicator(
            refreshing = state.isRefreshing,
            state = pullState,
            modifier = Modifier.align(Alignment.TopCenter),
            backgroundColor = MaterialTheme.colors.surface,
            contentColor = MaterialTheme.colors.primary,
        )
    }
}

@Composable
private fun TitleRow(onRefresh: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.coach),
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colors.onBackground,
            modifier = Modifier
                .weight(1f)
                .padding(bottom = 4.dp)
                .semantics { heading() },
        )
        IconButton(onClick = onRefresh, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = Icons.Filled.Refresh,
                contentDescription = stringResource(R.string.coach_refresh),
                tint = MaterialTheme.colors.onBackground.copy(alpha = 0.62f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun WeekNavigator(state: CoachUiState, onEvent: (CoachEvent) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = { onEvent(CoachEvent.PrevWeek) },
            enabled = state.canGoBack,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.coach_week_prev),
                tint = MaterialTheme.colors.onBackground.copy(alpha = if (state.canGoBack) 0.7f else 0.2f),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = state.weekTitle,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colors.onBackground,
            )
            if (state.weekRange.isNotEmpty()) {
                Text(
                    text = state.weekRange,
                    fontSize = 12.sp,
                    color = MaterialTheme.colors.onBackground.copy(alpha = 0.55f),
                )
            }
        }
        IconButton(
            onClick = { onEvent(CoachEvent.NextWeek) },
            enabled = state.canGoForward,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.coach_week_next),
                tint = MaterialTheme.colors.onBackground.copy(alpha = if (state.canGoForward) 0.7f else 0.2f),
            )
        }
    }
}

@Composable
private fun CoachCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(darkHairline(14.dp)),
        shape = RoundedCornerShape(14.dp),
        elevation = 2.dp,
        backgroundColor = MaterialTheme.colors.surface,
    ) { content() }
}

@Composable
private fun TargetsCard(state: CoachUiState) {
    CoachCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.summary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.allMet) coachCounted() else MaterialTheme.colors.onSurface,
                    )
                    state.daysLeft?.let {
                        Text(
                            text = it,
                            fontSize = 12.sp,
                            color = MaterialTheme.colors.onSurface.copy(alpha = 0.55f),
                        )
                    }
                }
                state.streak?.let { StreakChip(it) }
            }
            state.targets.forEach { TargetBlock(it) }
        }
    }
}

@Composable
private fun StreakChip(text: String) {
    val accent = coachAccent()
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = accent,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(accent.copy(alpha = 0.12f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun TargetBlock(row: TargetRow) {
    Column(modifier = Modifier.clearAndSetSemantics { contentDescription = row.description }) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = row.label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colors.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = row.value,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colors.onSurface,
            )
        }
        Spacer(Modifier.height(6.dp))
        if (row.segments.isEmpty()) {
            TargetBar(fraction = row.fraction, minimumMet = row.minimumMet)
        } else {
            ZoneBar(segments = row.segments)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = row.caption,
            fontSize = 12.sp,
            color = if (row.minimumMet) coachCounted() else MaterialTheme.colors.onSurface.copy(alpha = 0.6f),
        )
        if (row.legend.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            ZoneLegendRow(row.legend)
        }
    }
}

/**
 * The cardio bar: 0 → 2× of the minimum, stacked by zone (zone 0 first, lightest), with the
 * minimum ticked at the middle. Segments are separated by a 2dp surface gap so neighbouring blues
 * never merge, and the whole bar is clipped to the rounded track.
 */
@Composable
private fun ZoneBar(segments: List<Float>) {
    val track = MaterialTheme.colors.onSurface.copy(alpha = 0.08f)
    val tick = MaterialTheme.colors.onSurface.copy(alpha = 0.45f)
    val colors = coachZoneColors()
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
    ) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        val gap = 2.dp.toPx()
        val clip = Path().apply {
            addRoundRect(RoundRect(Rect(Offset.Zero, size), r))
        }
        clipPath(clip) {
            drawRect(color = track)
            var x = 0f
            segments.forEachIndexed { zone, f ->
                val w = size.width * f
                if (w <= 0f) return@forEachIndexed
                drawRect(
                    color = colors[zone],
                    topLeft = Offset(x, 0f),
                    size = Size((w - gap).coerceAtLeast(1f), size.height),
                )
                x += w
            }
        }
        val mid = size.width * 0.5f
        drawLine(
            color = tick,
            start = Offset(mid, -2.dp.toPx()),
            end = Offset(mid, size.height + 2.dp.toPx()),
            strokeWidth = 2.dp.toPx(),
        )
    }
}

/** Swatch + text per zone. Text stays in the normal ink; the swatch alone carries the colour. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZoneLegendRow(items: List<ZoneLegend>) {
    val colors = coachZoneColors()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEach { item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.semantics { contentDescription = item.description },
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors[item.zone])
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = item.label,
                    fontSize = 11.sp,
                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.7f),
                )
            }
        }
    }
}

/**
 * 0 → 2× of the minimum, with the minimum marked at the middle. Up to the minimum the fill is the
 * accent; past it, the extra benefit is drawn in the "counted" green so a met minimum reads at a
 * glance even on a red-adjacent theme seed (the tick and the caption say it too).
 */
@Composable
private fun TargetBar(fraction: Float, minimumMet: Boolean) {
    val track = MaterialTheme.colors.onSurface.copy(alpha = 0.08f)
    val accent = coachAccent()
    val bonus = coachCounted()
    val tick = MaterialTheme.colors.onSurface.copy(alpha = 0.45f)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
    ) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(color = track, cornerRadius = r)
        val f = fraction.coerceIn(0f, 1f)
        if (f > 0f) {
            val firstHalf = minOf(f, 0.5f)
            drawRoundRect(
                color = if (minimumMet) bonus else accent,
                size = Size(width = size.width * firstHalf, height = size.height),
                cornerRadius = r,
            )
            if (f > 0.5f) {
                drawRoundRect(
                    color = bonus.copy(alpha = 0.55f),
                    topLeft = Offset(size.width * 0.5f - size.height / 2, 0f),
                    size = Size(width = size.width * (f - 0.5f) + size.height / 2, height = size.height),
                    cornerRadius = r,
                )
            }
        }
        val x = size.width * 0.5f
        drawLine(
            color = tick,
            start = Offset(x, -2.dp.toPx()),
            end = Offset(x, size.height + 2.dp.toPx()),
            strokeWidth = 2.dp.toPx(),
        )
    }
}

@Composable
private fun HeartRateCard(onAllow: () -> Unit) {
    CoachCard {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.coach_hr_missing_title),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colors.onSurface,
                )
                Text(
                    text = stringResource(R.string.coach_hr_missing_body),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.65f),
                )
            }
            TextButton(onClick = onAllow) {
                Text(
                    text = stringResource(R.string.coach_hr_allow),
                    color = coachAccent(),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/** Gets the home-screen widget placed, then keeps it current. "Not now" retires the card for good. */
@Composable
private fun WidgetPromptCard(prompt: WidgetPrompt, onAction: () -> Unit, onDismiss: () -> Unit) {
    val (title, body, action) = when (prompt) {
        WidgetPrompt.ADD -> Triple(
            R.string.coach_widget_add_title, R.string.coach_widget_add_body, R.string.coach_widget_add_action,
        )
        WidgetPrompt.BACKGROUND -> Triple(
            R.string.coach_widget_bg_title, R.string.coach_widget_bg_body, R.string.coach_widget_bg_action,
        )
    }
    CoachCard {
        Column(modifier = Modifier.padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 4.dp)) {
            Text(
                text = stringResource(title),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colors.onSurface,
                modifier = Modifier.padding(end = 8.dp),
            )
            Text(
                text = stringResource(body),
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.65f),
                modifier = Modifier.padding(top = 2.dp, end = 8.dp),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.coach_widget_prompt_dismiss),
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.62f),
                    )
                }
                TextButton(onClick = onAction) {
                    Text(
                        text = stringResource(action),
                        color = coachAccent(),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionsCard(sessions: List<SessionRow>) {
    CoachCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            sessions.forEachIndexed { i, s ->
                if (i > 0) Divider()
                SessionItem(s)
            }
        }
    }
}

@Composable
private fun Divider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colors.onSurface.copy(alpha = 0.06f))
    )
}

@Composable
private fun SessionItem(s: SessionRow) {
    val alpha = if (s.dimmed) 0.45f else 1f
    val onSurface = MaterialTheme.colors.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.width(52.dp)) {
            Text(text = s.day, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = onSurface.copy(alpha = 0.8f * alpha))
            Text(text = s.time, fontSize = 11.sp, color = onSurface.copy(alpha = 0.5f * alpha))
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = s.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = onSurface.copy(alpha = alpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    text = " · " + s.source,
                    fontSize = 12.sp,
                    color = onSurface.copy(alpha = 0.5f * alpha),
                    maxLines = 1,
                )
            }
            if (s.detail.isNotEmpty()) {
                Text(
                    text = s.detail,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = onSurface.copy(alpha = 0.62f * alpha),
                )
            }
        }
        Text(
            text = s.duration,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = onSurface.copy(alpha = alpha),
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun HistoryCard(rows: List<HistoryRow>, onSelect: (Long) -> Unit) {
    CoachCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            rows.forEach { HistoryItem(it, onSelect) }
        }
    }
}

@Composable
private fun HistoryItem(row: HistoryRow, onSelect: (Long) -> Unit) {
    val onSurface = MaterialTheme.colors.onSurface
    val accent = coachAccent()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { onSelect(row.weekStartMillis) }
            .background(if (row.selected) accent.copy(alpha = 0.08f) else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 9.dp)
            .clearAndSetSemantics { contentDescription = row.description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.label,
            fontSize = 13.sp,
            fontWeight = if (row.selected) FontWeight.SemiBold else FontWeight.Normal,
            color = onSurface.copy(alpha = 0.85f),
            modifier = Modifier.weight(1f),
        )
        row.fractions.forEachIndexed { i, f ->
            MiniBar(fraction = f, met = row.met[i])
            if (i < row.fractions.lastIndex) Spacer(Modifier.width(6.dp))
        }
    }
}

/** Progress toward one minimum: full and green once met. */
@Composable
private fun MiniBar(fraction: Float, met: Boolean) {
    val track = MaterialTheme.colors.onSurface.copy(alpha = 0.08f)
    val fill = if (met) coachCounted() else coachAccent().copy(alpha = 0.75f)
    Canvas(
        modifier = Modifier
            .width(36.dp)
            .height(6.dp)
    ) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(color = track, cornerRadius = r)
        if (fraction > 0f) {
            drawRoundRect(
                color = fill,
                size = Size(size.width * fraction.coerceIn(0f, 1f), size.height),
                cornerRadius = r,
            )
        }
    }
}

@Composable
private fun Footer(state: CoachUiState, onOpenSettings: () -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Caption(state.zonesLine)
        Caption(state.weightsLine)
        TextButton(onClick = onOpenSettings, contentPadding = PaddingValues(0.dp)) {
            Text(
                text = stringResource(R.string.coach_open_settings),
                color = coachAccent(),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        state.problem?.let {
            Text(text = it, fontSize = 12.sp, color = coachMiss())
        }
        Caption(state.lastRead, alpha = 0.4f)
    }
}

@Composable
private fun Caption(text: String, alpha: Float = 0.55f) {
    Text(
        text = text,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = MaterialTheme.colors.onBackground.copy(alpha = alpha),
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        color = MaterialTheme.colors.onBackground.copy(alpha = 0.55f),
        modifier = Modifier
            .padding(start = 4.dp, top = 4.dp)
            .semantics { heading() },
    )
}
