package com.bruhascended.fitapp.ui.dashboard

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Card
import androidx.compose.material.Divider
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Text
import androidx.compose.material.TopAppBar
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.activity.entities.DayEntry as ActivityDayEntry
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.weight.entities.WeightEntry
import com.bruhascended.fitapp.repository.ActivityEntryRepository
import com.bruhascended.fitapp.repository.DailyScoreRepository
import com.bruhascended.fitapp.repository.FoodEntryRepository
import com.bruhascended.fitapp.repository.WeightEntryRepository
import com.bruhascended.fitapp.ui.score.ScoreCategory
import com.bruhascended.fitapp.ui.score.categoryValue
import com.bruhascended.fitapp.ui.theme.FitAppTheme
import com.bruhascended.fitapp.ui.theme.Blue500
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import com.bruhascended.fitapp.ui.theme.ThemeManager
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.food.entities.effectiveDisplayName
import com.bruhascended.db.food.types.QuantityType
import com.bruhascended.db.activity.types.ActivityType
import com.bruhascended.fitapp.repository.PreferencesRepository
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.IntrinsicSize
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI

class DashboardTrendActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val _isDark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        ThemeManager.applyTheme(this, _isDark)

        super.onCreate(savedInstanceState)
        val metric = DashboardTrendMetric.fromId(intent.getStringExtra(EXTRA_METRIC))
        val loader = DashboardTrendLoader(application)
        setContent {
            FitAppTheme {
                TrendScreen(
                    metric = metric,
                    loader = loader,
                    onBack = { finish() },
                )
            }
        }
    }

    companion object {
        private const val EXTRA_METRIC = "extra_dashboard_trend_metric"

        fun intent(context: Context, metric: DashboardTrendMetric): Intent =
            Intent(context, DashboardTrendActivity::class.java)
                .putExtra(EXTRA_METRIC, metric.id)
    }
}

private enum class TrendRange(val label: String) {
    WTD("WTD"),
    WEEK("Week"),
    MONTH("Month"),
    YTD("YTD"),
    YEAR("Year"),
    TWO_YEARS("2Y"),
    THREE_YEARS("3Y"),
    FIVE_YEARS("5Y");
}

internal data class TrendPoint(
    val time: Long,
    val value: Float,
)

private data class TrendUiModel(
    val metric: DashboardTrendMetric,
    val range: TrendRange,
    val primary: List<TrendPoint>,
    val smooth: List<TrendPoint>,
    val secondary: List<TrendPoint> = emptyList(),
    val absoluteWeights: List<TrendPoint> = emptyList(),
    val projectedAbsoluteWeights: List<TrendPoint> = emptyList(),
    val smoothAbsoluteWeights: List<TrendPoint> = emptyList(),
    val summary: List<Pair<String, String>>,
    val note: String,
    val insights: List<InsightSection> = emptyList(),
    val timeStart: Long = 0L,
    val timeEnd: Long = 0L,
)

private enum class InsightType { RANKED_LIST, DONUT_CHART, BAR_CHART, STAT_ROW }

private data class InsightItem(
    val label: String,
    val value: String,
    val fraction: Float = 0f,
)

private data class InsightSection(
    val title: String,
    val type: InsightType,
    val items: List<InsightItem> = emptyList(),
    val chartData: List<Pair<String, Float>> = emptyList(),
    val accentColor: Color = Color(0xFF00D5FF),
)

@Composable
private fun TrendScreen(
    metric: DashboardTrendMetric,
    loader: DashboardTrendLoader,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { PreferencesRepository(context) }
    var range by remember(metric) {
        val savedName = prefs.getTrendRange(metric.id)
        val initialRange = TrendRange.entries.firstOrNull { it.name == savedName } ?: TrendRange.MONTH
        mutableStateOf(initialRange)
    }
    var expanded by remember { mutableStateOf(false) }
    var model by remember { mutableStateOf<TrendUiModel?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var refreshTrigger by remember { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTrigger++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(metric, range, refreshTrigger) {
        model = withContext(Dispatchers.IO) { loader.load(metric, range) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colors.background)
            .statusBarsPadding(),
    ) {
        TopAppBar(
            title = { Text(metric.title) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            backgroundColor = MaterialTheme.colors.surface,
            contentColor = MaterialTheme.colors.onSurface,
            elevation = 0.dp,
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                top = 12.dp,
                end = 16.dp,
                bottom = 28.dp,
            ),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = model?.note ?: "Loading trend",
                            color = MaterialTheme.colors.onSurface.copy(alpha = 0.72f),
                            fontSize = 13.sp,
                        )
                        Text(
                            text = "Smoothed trend + raw daily data",
                            color = MaterialTheme.colors.onSurface.copy(alpha = 0.55f),
                            fontSize = 12.sp,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Box {
                        OutlinedButton(
                            onClick = { expanded = true },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                start = 12.dp,
                                top = 8.dp,
                                end = 8.dp,
                                bottom = 8.dp
                            )
                        ) {
                            Text(
                                text = range.label,
                                style = MaterialTheme.typography.button.copy(
                                    fontWeight = FontWeight.Medium
                                )
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false },
                            modifier = Modifier
                                .background(MaterialTheme.colors.surface)
                                .clip(RoundedCornerShape(12.dp))
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.08f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                        ) {
                            TrendRange.entries.forEach { option ->
                                val isSelected = range == option
                                DropdownMenuItem(
                                    onClick = {
                                        range = option
                                        expanded = false
                                        prefs.updateTrendRange(metric.id, option.name)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (isSelected) {
                                                MaterialTheme.colors.primary.copy(alpha = 0.12f)
                                            } else {
                                                Color.Transparent
                                            }
                                        ),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                        horizontal = 16.dp,
                                        vertical = 12.dp
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = option.label,
                                            style = MaterialTheme.typography.body2.copy(
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (isSelected) MaterialTheme.colors.primary else MaterialTheme.colors.onSurface
                                            )
                                        )
                                        if (isSelected) {
                                            Spacer(modifier = Modifier.width(16.dp))
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = "Selected",
                                                tint = MaterialTheme.colors.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            model?.let { trend ->
                item {
                    TrendChartCard(trend)
                }
                item {
                    SummaryGrid(trend.summary)
                }
                trend.insights.forEach { insight ->
                    item(key = insight.title) {
                        InsightCard(insight)
                    }
                }
            } ?: item {
                Text(
                    text = "Loading...",
                    color = MaterialTheme.colors.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun TrendChartCard(model: TrendUiModel) {
    if (model.metric == DashboardTrendMetric.WEIGHT_PROJECTION) {
        Column {
            TrendChartCardInternal(
                model = model,
                title = "Weight change deltas",
                includeZero = true,
            )
            Spacer(Modifier.height(16.dp))
            TrendChartCardInternal(
                model = model.copy(
                    primary = model.absoluteWeights,
                    smooth = model.smoothAbsoluteWeights,
                    secondary = emptyList()
                ),
                title = "Absolute logged weight",
                includeZero = false,
            )
        }
    } else {
        TrendChartCardInternal(model, model.metric.title)
    }
}

@Composable
private fun TrendChartCardInternal(
    model: TrendUiModel,
    title: String,
    includeZero: Boolean = true,
) {
    var selectedPointIndex by remember(model) { mutableStateOf<Int?>(null) }

    Card(
        backgroundColor = MaterialTheme.colors.surface,
        shape = RoundedCornerShape(12.dp),
        elevation = 4.dp,
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = title,
                        color = MaterialTheme.colors.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                    )
                    if (selectedPointIndex != null) {
                        val idx = selectedPointIndex!!
                        val point = model.primary.getOrNull(idx)
                        if (point != null) {
                            val dateStr = formatSelectedDate(point.time, model.range)
                            val valStr = fmt(point.value, model.metric.unit)
                            val smoothPoint = model.smooth.getOrNull(idx)
                            val smoothStr = smoothPoint?.let { fmt(it.value, model.metric.unit) }
                            Text(
                                text = buildString {
                                    append(dateStr)
                                    append(": ")
                                    append(valStr)
                                    if (smoothStr != null) {
                                        append(" (Trend: ")
                                        append(smoothStr)
                                        append(")")
                                    }
                                },
                                color = Blue500,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp,
                            )
                        }
                    } else {
                        Text(
                            text = "Hold & drag to inspect values",
                            color = MaterialTheme.colors.onSurface.copy(alpha = 0.4f),
                            fontSize = 12.sp,
                        )
                    }
                }
                Legend(model)
            }
            Spacer(Modifier.height(14.dp))
            TrendChart(
                model = model,
                selectedPointIndex = selectedPointIndex,
                onSelectedPointChange = { selectedPointIndex = it },
                includeZero = includeZero,
            )
        }
    }
}

@Composable
private fun Legend(model: TrendUiModel) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LegendDot(Blue500)
        Text("Trend", fontSize = 11.sp, color = MaterialTheme.colors.onSurface.copy(alpha = 0.72f))
        if (model.secondary.isNotEmpty()) {
            Spacer(Modifier.width(10.dp))
            LegendDot(Color(0xFFF97316))
            Text("Logged", fontSize = 11.sp, color = MaterialTheme.colors.onSurface.copy(alpha = 0.72f))
        }
    }
}

@Composable
private fun LegendDot(color: Color) {
    Box(
        modifier = Modifier
            .padding(end = 4.dp)
            .size(8.dp)
            .background(color, RoundedCornerShape(8.dp)),
    )
}

@Composable
private fun TrendChart(
    model: TrendUiModel,
    selectedPointIndex: Int?,
    onSelectedPointChange: (Int?) -> Unit,
    includeZero: Boolean = true,
) {
    val onSurface = MaterialTheme.colors.onSurface
    val grid = onSurface.copy(alpha = 0.14f)
    val allValues = (model.primary + model.smooth + model.secondary).map { it.value }
    val minValue = (allValues.minOrNull() ?: 0f).let { if (includeZero) min(it, 0f) else it }
    val maxValue = (allValues.maxOrNull() ?: 0f).let { if (includeZero) max(it, 0f) else it }
    val span = (maxValue - minValue).takeIf { it > 0.0001f } ?: 1f
    val paddedMin = minValue - span * 0.12f
    val paddedMax = maxValue + span * 0.12f
    val paddedSpan = paddedMax - paddedMin

    val textMeasurer = rememberTextMeasurer()

    val timeStart = model.timeStart.takeIf { it != 0L } ?: (model.primary.firstOrNull()?.time ?: 0L)
    val timeEnd = model.timeEnd.takeIf { it != 0L } ?: (model.primary.lastOrNull()?.time ?: 1L)
    val timeSpan = (timeEnd - timeStart).coerceAtLeast(1L)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(280.dp)
            .pointerInput(model.primary) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val changes = event.changes
                        val down = changes.any { it.pressed }
                        if (down) {
                            val position = changes.first().position
                            val count = model.primary.size
                            if (count > 0) {
                                val chartLeftPx = 45.dp.toPx()
                                val chartRightPx = size.width.toFloat() - 16.dp.toPx()
                                val chartWidthPx = chartRightPx - chartLeftPx
                                
                                var closestIndex = 0
                                var minDiff = Float.MAX_VALUE
                                for (i in 0 until count) {
                                    val ptX = chartLeftPx + chartWidthPx * (model.primary[i].time - timeStart) / timeSpan
                                    val diff = abs(ptX - position.x)
                                    if (diff < minDiff) {
                                        minDiff = diff
                                        closestIndex = i
                                    }
                                }
                                onSelectedPointChange(closestIndex)
                            }
                        } else {
                            onSelectedPointChange(null)
                        }
                    }
                }
            }
            .padding(vertical = 4.dp),
    ) {
        val chartLeft = 45.dp.toPx()
        val chartRight = size.width - 16.dp.toPx()
        val chartTop = 16.dp.toPx()
        val chartBottom = size.height - 30.dp.toPx()
        val chartWidth = chartRight - chartLeft
        val chartHeight = chartBottom - chartTop

        fun x(time: Long): Float =
            if (timeSpan == 0L) chartLeft else chartLeft + chartWidth * (time - timeStart) / timeSpan

        fun y(value: Float): Float =
            chartBottom - ((value - paddedMin) / paddedSpan) * chartHeight

        // Draw grid lines
        repeat(5) { i ->
            val yy = chartTop + chartHeight * i / 4f
            drawLine(grid, Offset(chartLeft, yy), Offset(chartRight, yy), strokeWidth = 1f)
            
            val gridValue = paddedMax - (paddedSpan * i / 4f)
            val labelText = formatYValue(gridValue, model.metric.unit)
            val textLayoutResult = textMeasurer.measure(
                text = labelText,
                style = androidx.compose.ui.text.TextStyle(
                    color = onSurface.copy(alpha = 0.55f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                )
            )
            drawText(
                textLayoutResult = textLayoutResult,
                topLeft = Offset(
                    x = chartLeft - textLayoutResult.size.width - 6.dp.toPx(),
                    y = yy - textLayoutResult.size.height / 2f
                )
            )
        }

        // Draw bottom axis line
        drawLine(
            color = grid,
            start = Offset(chartLeft, chartBottom),
            end = Offset(chartRight, chartBottom),
            strokeWidth = 1.5f
        )

        // Draw zero line
        if (0f in paddedMin..paddedMax) {
            val zero = y(0f)
            drawLine(onSurface.copy(alpha = 0.28f), Offset(chartLeft, zero), Offset(chartRight, zero), strokeWidth = 1.5f)
        }

        // Draw X-axis labels
        val count = model.primary.size
        if (count > 0) {
            val xLabelStep = when {
                count <= 7 -> 1
                count <= 14 -> 2
                count <= 31 -> 6
                count <= 100 -> 20
                count <= 365 -> 60
                else -> count / 5
            }
            for (index in 0 until count step xLabelStep) {
                val point = model.primary[index]
                val xx = x(point.time)
                val labelText = when (model.range) {
                    TrendRange.WTD, TrendRange.WEEK -> {
                        val sdf = SimpleDateFormat("EEE", Locale.getDefault())
                        sdf.format(Date(point.time))
                    }
                    TrendRange.MONTH -> {
                        val sdf = SimpleDateFormat("d MMM", Locale.getDefault())
                        sdf.format(Date(point.time))
                    }
                    TrendRange.YTD, TrendRange.YEAR -> {
                        val sdf = SimpleDateFormat("MMM", Locale.getDefault())
                        sdf.format(Date(point.time))
                    }
                    else -> {
                        val sdf = SimpleDateFormat("MMM ''yy", Locale.getDefault())
                        sdf.format(Date(point.time))
                    }
                }
                
                val textLayoutResult = textMeasurer.measure(
                    text = labelText,
                    style = androidx.compose.ui.text.TextStyle(
                        color = onSurface.copy(alpha = 0.55f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
                drawText(
                    textLayoutResult = textLayoutResult,
                    topLeft = Offset(
                        x = xx - textLayoutResult.size.width / 2f,
                        y = chartBottom + 6.dp.toPx()
                    )
                )
            }
        }

        if (model.metric == DashboardTrendMetric.ACTIVE_ENERGY ||
            model.metric == DashboardTrendMetric.CALORIE_BALANCE
        ) {
            val barWidth = (chartWidth / max(count, 1)).coerceIn(2f, 12.dp.toPx())
            model.primary.forEachIndexed { index, point ->
                val base = y(0f)
                val top = y(point.value)
                val left = x(point.time) - barWidth / 2f
                drawRect(
                    color = Blue500.copy(alpha = 0.34f),
                    topLeft = Offset(left, min(base, top)),
                    size = androidx.compose.ui.geometry.Size(barWidth, abs(base - top)),
                )
            }
        }

        drawSeries(
            points = model.primary,
            color = onSurface.copy(alpha = 0.24f),
            strokeWidth = 1.2f,
            x = { p -> x(p.time) },
            y = { v -> y(v) },
        )
        drawSeries(
            points = model.smooth,
            color = Blue500,
            strokeWidth = 3.2f,
            x = { p -> x(p.time) },
            y = { v -> y(v) },
        )
        if (model.secondary.isNotEmpty()) {
            drawSeries(
                points = model.secondary,
                color = Color(0xFFF97316),
                strokeWidth = 2.2f,
                x = { p -> x(p.time) },
                y = { v -> y(v) },
            )
            model.secondary.forEach { point ->
                drawCircle(
                    color = Color(0xFFF97316),
                    radius = 4.dp.toPx(),
                    center = Offset(x(point.time), y(point.value)),
                )
            }
        }

        // Draw interactive hover indicators
        if (selectedPointIndex != null && selectedPointIndex in 0 until count) {
            val idx = selectedPointIndex
            val xx = x(model.primary[idx].time)
            
            drawLine(
                color = onSurface.copy(alpha = 0.45f),
                start = Offset(xx, chartTop),
                end = Offset(xx, chartBottom),
                strokeWidth = 1.5f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
            )

            drawCircle(
                color = Blue500,
                radius = 6.dp.toPx(),
                center = Offset(xx, y(model.primary[idx].value))
            )
            drawCircle(
                color = Color.White,
                radius = 3.dp.toPx(),
                center = Offset(xx, y(model.primary[idx].value))
            )

            val smoothPt = model.smooth.getOrNull(idx)
            if (smoothPt != null) {
                drawCircle(
                    color = Blue500,
                    radius = 5.dp.toPx(),
                    center = Offset(xx, y(smoothPt.value))
                )
            }

            if (model.secondary.isNotEmpty()) {
                val targetTime = model.primary[idx].time
                val secPt = model.secondary.find { abs(it.time - targetTime) < ONE_DAY_MS }
                if (secPt != null) {
                    drawCircle(
                        color = Color(0xFFF97316),
                        radius = 6.dp.toPx(),
                        center = Offset(xx, y(secPt.value))
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 3.dp.toPx(),
                        center = Offset(xx, y(secPt.value))
                    )
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSeries(
    points: List<TrendPoint>,
    color: Color,
    strokeWidth: Float,
    x: (TrendPoint) -> Float,
    y: (Float) -> Float,
) {
    if (points.isEmpty()) return
    val path = Path()
    points.forEachIndexed { index, point ->
        val xx = x(point)
        val yy = y(point.value)
        if (index == 0) path.moveTo(xx, yy) else path.lineTo(xx, yy)
    }
    drawPath(path, color, style = Stroke(width = strokeWidth))
}

private const val ONE_DAY_MS = 24 * 60 * 60 * 1000L

private fun formatSelectedDate(timeMillis: Long, range: TrendRange): String {
    val sdf = when (range) {
        TrendRange.WTD, TrendRange.WEEK -> SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault())
        TrendRange.MONTH -> SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault())
        TrendRange.YTD, TrendRange.YEAR -> SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        else -> SimpleDateFormat("d MMM yyyy", Locale.getDefault())
    }
    return sdf.format(Date(timeMillis))
}

private fun formatYValue(value: Float, unit: String): String {
    val absVal = abs(value)
    return when {
        unit == "pts" -> String.format(Locale.getDefault(), "%.0f", value)
        unit == "kg" -> String.format(Locale.getDefault(), "%.1f", value)
        absVal >= 1000 -> String.format(Locale.getDefault(), "%.0f", value)
        absVal >= 100 -> String.format(Locale.getDefault(), "%.0f", value)
        absVal >= 10 -> String.format(Locale.getDefault(), "%.1f", value)
        else -> String.format(Locale.getDefault(), "%.1f", value)
    }
}

@Composable
private fun SummaryGrid(summary: List<Pair<String, String>>) {
    Card(
        backgroundColor = MaterialTheme.colors.surface,
        shape = RoundedCornerShape(12.dp),
        elevation = 3.dp,
    ) {
        Column(Modifier.padding(16.dp)) {
            summary.chunked(2).forEachIndexed { index, row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { item ->
                        SummaryCell(item.first, item.second, Modifier.weight(1f))
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
                if (index != summary.chunked(2).lastIndex) {
                    Divider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colors.onSurface.copy(alpha = 0.08f))
                }
            }
        }
    }
}

@Composable
private fun SummaryCell(label: String, value: String, modifier: Modifier) {
    Column(modifier.padding(end = 12.dp)) {
        Text(label, fontSize = 11.sp, color = MaterialTheme.colors.onSurface.copy(alpha = 0.55f))
        Text(
            value,
            color = MaterialTheme.colors.onSurface,
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp,
        )
    }
}

@Composable
private fun InsightCard(section: InsightSection) {
    Card(
        backgroundColor = MaterialTheme.colors.surface,
        shape = RoundedCornerShape(12.dp),
        elevation = 3.dp,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = section.title,
                color = MaterialTheme.colors.onSurface,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
            )
            Spacer(Modifier.height(12.dp))
            when (section.type) {
                InsightType.RANKED_LIST -> RankedListContent(section)
                InsightType.DONUT_CHART -> DonutChartContent(section)
                InsightType.BAR_CHART -> DayBarChartContent(section)
                InsightType.STAT_ROW -> StatRowContent(section)
            }
        }
    }
}

@Composable
private fun RankedListContent(section: InsightSection) {
    val maxFraction = section.items.maxOfOrNull { it.fraction } ?: 1f
    section.items.forEachIndexed { index, item ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${index + 1}",
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.4f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(22.dp),
            )
            Column(Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = item.label,
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.85f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = item.value,
                        color = section.accentColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(3.dp))
                val barFraction = if (maxFraction > 0f) item.fraction / maxFraction else 0f
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(
                            MaterialTheme.colors.onSurface.copy(alpha = 0.06f),
                            RoundedCornerShape(2.dp),
                        ),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(barFraction.coerceIn(0f, 1f))
                            .height(4.dp)
                            .background(
                                section.accentColor.copy(alpha = 0.7f),
                                RoundedCornerShape(2.dp),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun DonutChartContent(section: InsightSection) {
    val totalValue = section.chartData.sumOf { it.second.toDouble() }.toFloat()
    val onSurface = MaterialTheme.colors.onSurface
    val donutColors = listOf(
        section.accentColor,
        Color(0xFFF97316),
        Color(0xFFA3E635),
        Color(0xFFE879F9),
        Color(0xFF38BDF8),
        Color(0xFFFBBF24),
        Color(0xFF34D399),
        Color(0xFFF472B6),
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(
            modifier = Modifier
                .size(120.dp)
                .padding(8.dp),
        ) {
            val strokeWidth = 24.dp.toPx()
            var startAngle = -90f
            section.chartData.forEachIndexed { index, (_, value) ->
                val sweep = if (totalValue > 0f) (value / totalValue) * 360f else 0f
                drawArc(
                    color = donutColors[index % donutColors.size],
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = androidx.compose.ui.graphics.StrokeCap.Butt),
                    topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f),
                    size = androidx.compose.ui.geometry.Size(
                        size.width - strokeWidth,
                        size.height - strokeWidth,
                    ),
                )
                startAngle += sweep
            }
        }
        Spacer(Modifier.width(16.dp))
        Column {
            section.chartData.forEachIndexed { index, (label, value) ->
                Row(
                    modifier = Modifier.padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(
                                donutColors[index % donutColors.size],
                                RoundedCornerShape(2.dp),
                            ),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = label,
                        color = onSurface.copy(alpha = 0.72f),
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                    )
                    val pct = if (totalValue > 0f) (value / totalValue * 100).roundToInt() else 0
                    Text(
                        text = "$pct%",
                        color = onSurface.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun DayBarChartContent(section: InsightSection) {
    val maxVal = section.chartData.maxOfOrNull { it.second } ?: 1f
    val onSurface = MaterialTheme.colors.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(100.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Bottom,
    ) {
        section.chartData.forEach { (label, value) ->
            val barHeight = if (maxVal > 0f) (value / maxVal) else 0f
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = fmt(value, section.items.firstOrNull()?.value ?: ""),
                    color = onSurface.copy(alpha = 0.6f),
                    fontSize = 9.sp,
                )
                if (barHeight < 1f) {
                    Spacer(Modifier.weight((1f - barHeight).coerceAtLeast(0.01f)))
                }
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .width(20.dp)
                        .weight(barHeight.coerceAtLeast(0.02f))
                        .background(
                            section.accentColor.copy(alpha = 0.65f),
                            RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp),
                        ),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = label,
                    color = onSurface.copy(alpha = 0.55f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun StatRowContent(section: InsightSection) {
    val chunked = section.items.chunked(3)
    chunked.forEachIndexed { index, row ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            row.forEach { item ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 6.dp),
                ) {
                    Text(
                        text = item.value,
                        color = section.accentColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                    )
                    Text(
                        text = item.label,
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.55f),
                        fontSize = 11.sp,
                    )
                }
            }
            if (row.size < 3) {
                repeat(3 - row.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
        if (index < chunked.lastIndex) {
            Divider(
                Modifier.padding(vertical = 6.dp),
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.08f),
            )
        }
    }
}

private class DashboardTrendLoader(
    private val app: Application,
) {
    private val activityRepo = ActivityEntryRepository(app)
    private val foodRepo = FoodEntryRepository(app)
    private val weightRepo = WeightEntryRepository(app)
    private val scoreRepo = DailyScoreRepository(app)

    fun load(metric: DashboardTrendMetric, range: TrendRange): TrendUiModel {
        val end = if (range == TrendRange.WEEK) {
            Calendar.getInstance(TimeZone.getDefault()).apply {
                time = endOfToday()
                val currentDayOfWeek = get(Calendar.DAY_OF_WEEK)
                add(Calendar.DAY_OF_YEAR, Calendar.SATURDAY - currentDayOfWeek)
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }.time
        } else {
            endOfToday()
        }
        val start = startFor(range, end)
        val activityDays = activityRepo.loadRangeDayEntriesSync(start, end)
        val activityEntries = activityRepo.loadActivityEntriesRangeSync(start, end)
        val foodDays = foodRepo.loadFoodDayEntriesRangeSync(start, end)
        val weights = weightRepo.loadAllSync()
        val scores = if (metric.usesDailyScoreData()) {
            scoreRepo.loadTimeRangeSync(start.time, end.time)
        } else {
            emptyList()
        }
        val days = dayStarts(start, end)

        val primary = when (metric) {
            DashboardTrendMetric.ACTIVE_ENERGY -> activeEnergy(days, activityEntries)
            DashboardTrendMetric.CALORIE_BALANCE -> TrendDataCalculator.calorieBalance(days, foodDays, activityDays)
            DashboardTrendMetric.NET_WEIGHT -> TrendDataCalculator.realWeightDelta(days, weights)
            DashboardTrendMetric.WEIGHT_PROJECTION -> TrendDataCalculator.projectedWeightDelta(days, foodDays, activityDays)
            DashboardTrendMetric.STEPS -> steps(days, activityDays)
            DashboardTrendMetric.ENERGY_BURNED -> energyBurned(days, activityDays)
            DashboardTrendMetric.PROTEIN -> nutrient(days, foodDays, NutrientType.Protein)
            DashboardTrendMetric.CARBS -> nutrient(days, foodDays, NutrientType.Carbs)
            DashboardTrendMetric.FAT -> nutrient(days, foodDays, NutrientType.Fat)
            DashboardTrendMetric.ADDED_SUGAR -> nutrient(days, foodDays, NutrientType.AddedSugar)
            DashboardTrendMetric.DAILY_SCORE -> dailyScoreTotal(days, scores)
            DashboardTrendMetric.SCORE_FITNESS -> dailyScoreCategory(days, scores, ScoreCategory.FITNESS)
            DashboardTrendMetric.SCORE_DIET -> dailyScoreCategory(days, scores, ScoreCategory.DIET)
            DashboardTrendMetric.SCORE_PRODUCTIVITY -> dailyScoreCategory(days, scores, ScoreCategory.PRODUCTIVITY)
            DashboardTrendMetric.SCORE_PASSION -> dailyScoreCategory(days, scores, ScoreCategory.PASSION)
            DashboardTrendMetric.SCORE_WELLNESS -> dailyScoreCategory(days, scores, ScoreCategory.WELLNESS)
        }
        val secondary = if (metric == DashboardTrendMetric.WEIGHT_PROJECTION) {
            TrendDataCalculator.realWeightDelta(days, weights).filter { it.value != 0f || weights.isNotEmpty() }
        } else {
            emptyList()
        }
        val smooth = TrendDataCalculator.smooth(primary)
        val foodEntries = if (metric.needsFoodEntries()) {
            val cappedStart = if (days.size > 365) {
                Date(days[days.size - 365])
            } else start
            foodRepo.loadFoodEntriesRangeSync(cappedStart, end)
        } else emptyList()
        val prefs = PreferencesRepository(app)
        val insights = computeInsights(
            metric, days, primary, foodDays, foodEntries, activityEntries, weights, scores, prefs,
        )
        val absoluteWeights = if (metric == DashboardTrendMetric.WEIGHT_PROJECTION) {
            TrendDataCalculator.realWeightAbsolute(days, weights).filter { it.value != 0f || weights.isNotEmpty() }
        } else {
            emptyList()
        }
        val projectedAbsolute = if (metric == DashboardTrendMetric.WEIGHT_PROJECTION) {
            TrendDataCalculator.projectedWeightAbsolute(days, foodDays, activityDays, weights)
        } else {
            emptyList()
        }
        val smoothAbsolute = TrendDataCalculator.smooth(absoluteWeights)
        return TrendUiModel(
            metric = metric,
            range = range,
            primary = primary,
            smooth = smooth,
            secondary = secondary,
            absoluteWeights = absoluteWeights,
            projectedAbsoluteWeights = projectedAbsolute,
            smoothAbsoluteWeights = smoothAbsolute,
            summary = summary(metric, primary, secondary),
            note = note(metric, start, end),
            insights = insights,
            timeStart = days.firstOrNull() ?: 0L,
            timeEnd = days.lastOrNull() ?: 1L,
        )
    }

    private fun activeEnergy(days: List<Long>, entries: List<ActivityEntry>): List<TrendPoint> {
        val byDay = entries.filterNot { it.activity.isPassiveEnergy }
            .groupBy { dayStart(it.startTime) }
        return days.map { day ->
            TrendPoint(day, byDay[day]?.sumOf { it.calories }?.toFloat() ?: 0f)
        }
    }



    private fun steps(days: List<Long>, activityDays: List<ActivityDayEntry>): List<TrendPoint> {
        val byDay = activityDays.associateBy { it.startTime }
        return days.map { day ->
            TrendPoint(day, byDay[day]?.totalSteps?.toFloat() ?: 0f)
        }
    }

    private fun energyBurned(days: List<Long>, activityDays: List<ActivityDayEntry>): List<TrendPoint> {
        val byDay = activityDays.associateBy { it.startTime }
        return days.map { day ->
            TrendPoint(day, byDay[day]?.totalCalories ?: 0f)
        }
    }

    private fun nutrient(days: List<Long>, foodDays: List<com.bruhascended.db.food.entities.DayEntry>, type: NutrientType): List<TrendPoint> {
        val byDay = foodDays.associateBy { it.day }
        return days.map { day ->
            TrendPoint(day, byDay[day]?.nutrientInfo?.get(type)?.toFloat() ?: 0f)
        }
    }

    private fun dailyScoreTotal(days: List<Long>, scores: List<DailyScore>): List<TrendPoint> {
        val byDay = scores.associateBy { dayStart(it.dateMillis) }
        return days.map { day ->
            TrendPoint(day, byDay[day]?.totalScore?.toFloat() ?: 0f)
        }
    }

    private fun dailyScoreCategory(
        days: List<Long>,
        scores: List<DailyScore>,
        category: ScoreCategory,
    ): List<TrendPoint> {
        val byDay = scores.associateBy { dayStart(it.dateMillis) }
        return days.map { day ->
            TrendPoint(day, (byDay[day]?.categoryValue(category) ?: 0) * 5f)
        }
    }



    private fun summary(
        metric: DashboardTrendMetric,
        primary: List<TrendPoint>,
        secondary: List<TrendPoint>,
    ): List<Pair<String, String>> {
        val values = primary.map { it.value }
        val total = values.sum()
        val latest = values.lastOrNull() ?: 0f
        val avg = values.average().takeUnless { it.isNaN() }?.toFloat() ?: 0f
        val min = values.minOrNull() ?: 0f
        val max = values.maxOrNull() ?: 0f
        val delta = latest - (values.firstOrNull() ?: 0f)
        val unit = metric.unit
        val base = mutableListOf(
            "Current" to fmt(latest, unit),
            "Range delta" to fmt(delta, unit),
            "Daily average" to fmt(avg, unit),
            "Low / high" to "${fmt(min, unit)} / ${fmt(max, unit)}",
        )
        if (metric == DashboardTrendMetric.ACTIVE_ENERGY ||
            metric == DashboardTrendMetric.CALORIE_BALANCE
        ) {
            base += "Cumulative" to fmt(total, unit)
        }
        if (secondary.isNotEmpty()) {
            base += "Logged weight delta" to fmt(secondary.last().value, unit)
        }
        return base
    }

    private fun note(metric: DashboardTrendMetric, start: Date, end: Date): String {
        val fmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        val source = when (metric) {
            DashboardTrendMetric.ACTIVE_ENERGY -> "activity sessions only"
            DashboardTrendMetric.CALORIE_BALANCE -> "food calories minus daily expenditure"
            DashboardTrendMetric.NET_WEIGHT -> "logged weight readings"
            DashboardTrendMetric.WEIGHT_PROJECTION -> "cumulative calorie balance"
            DashboardTrendMetric.STEPS -> "device step counter"
            DashboardTrendMetric.ENERGY_BURNED -> "basal metabolism + activity"
            DashboardTrendMetric.PROTEIN, DashboardTrendMetric.CARBS, DashboardTrendMetric.FAT, DashboardTrendMetric.ADDED_SUGAR -> "logged food items"
            DashboardTrendMetric.DAILY_SCORE,
            DashboardTrendMetric.SCORE_FITNESS,
            DashboardTrendMetric.SCORE_DIET,
            DashboardTrendMetric.SCORE_PRODUCTIVITY,
            DashboardTrendMetric.SCORE_PASSION,
            DashboardTrendMetric.SCORE_WELLNESS,
                -> "logged Daily Score entries"
        }
        return "$source • ${fmt.format(start)} - ${fmt.format(end)}"
    }

    private fun startFor(range: TrendRange, end: Date): Date =
        Calendar.getInstance(TimeZone.getDefault()).apply {
            time = end
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            when (range) {
                TrendRange.WTD -> add(Calendar.DAY_OF_YEAR, -6)
                TrendRange.WEEK -> {
                    val currentDayOfWeek = get(Calendar.DAY_OF_WEEK)
                    add(Calendar.DAY_OF_YEAR, -(currentDayOfWeek - Calendar.SUNDAY))
                }
                TrendRange.MONTH -> add(Calendar.MONTH, -1)
                TrendRange.YTD -> {
                    set(Calendar.MONTH, Calendar.JANUARY)
                    set(Calendar.DAY_OF_MONTH, 1)
                }
                TrendRange.YEAR -> add(Calendar.YEAR, -1)
                TrendRange.TWO_YEARS -> add(Calendar.YEAR, -2)
                TrendRange.THREE_YEARS -> add(Calendar.YEAR, -3)
                TrendRange.FIVE_YEARS -> add(Calendar.YEAR, -5)
            }
        }.time

    private fun endOfToday(): Date =
        Calendar.getInstance(TimeZone.getDefault()).apply {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.time

    private fun dayStarts(start: Date, end: Date): List<Long> {
        val out = mutableListOf<Long>()
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            time = start
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        while (cal.timeInMillis <= end.time) {
            out += cal.timeInMillis
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return out
    }

    private fun dayStart(timeInMillis: Long): Long =
        Calendar.getInstance(TimeZone.getDefault()).run {
            this.timeInMillis = timeInMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            this.timeInMillis
        }

    private fun WeightEntry.kg(): Double = weight * type.conversionRatio


    private fun DashboardTrendMetric.needsFoodEntries(): Boolean =
        this in listOf(
            DashboardTrendMetric.PROTEIN,
            DashboardTrendMetric.CARBS,
            DashboardTrendMetric.FAT,
            DashboardTrendMetric.ADDED_SUGAR,
            DashboardTrendMetric.CALORIE_BALANCE,
        )

    private fun computeInsights(
        metric: DashboardTrendMetric,
        days: List<Long>,
        primary: List<TrendPoint>,
        foodDays: List<com.bruhascended.db.food.entities.DayEntry>,
        foodEntries: List<FoodEntry>,
        activityEntries: List<ActivityEntry>,
        weights: List<WeightEntry>,
        scores: List<DailyScore>,
        prefs: PreferencesRepository,
    ): List<InsightSection> {
        return when (metric) {
            DashboardTrendMetric.PROTEIN -> nutrientInsights(foodEntries, foodDays, NutrientType.Protein, "g", prefs.nutritionGoalsFlow.proteins, Color(0xFFFF9AD5))
            DashboardTrendMetric.CARBS -> nutrientInsights(foodEntries, foodDays, NutrientType.Carbs, "g", prefs.nutritionGoalsFlow.carbs, Color(0xFFCDDC39))
            DashboardTrendMetric.FAT -> nutrientInsights(foodEntries, foodDays, NutrientType.Fat, "g", prefs.nutritionGoalsFlow.fats, Color(0xFFB9F8FF))
            DashboardTrendMetric.ADDED_SUGAR -> nutrientInsights(foodEntries, foodDays, NutrientType.AddedSugar, "g", prefs.nutritionGoalsFlow.addedSugar, Color(0xFF00D5FF))
            DashboardTrendMetric.CALORIE_BALANCE -> calorieBalanceInsights(foodEntries, foodDays, primary, prefs)
            DashboardTrendMetric.ACTIVE_ENERGY -> activeEnergyInsights(activityEntries, primary)
            DashboardTrendMetric.STEPS -> stepsInsights(primary)
            DashboardTrendMetric.ENERGY_BURNED -> energyBurnedInsights(primary, activityEntries)
            DashboardTrendMetric.NET_WEIGHT -> weightInsights(weights, primary, days)
            DashboardTrendMetric.WEIGHT_PROJECTION -> weightInsights(weights, primary, days)
            DashboardTrendMetric.DAILY_SCORE -> scoreInsights(scores, primary, null)
            DashboardTrendMetric.SCORE_FITNESS -> scoreInsights(scores, primary, ScoreCategory.FITNESS)
            DashboardTrendMetric.SCORE_DIET -> scoreInsights(scores, primary, ScoreCategory.DIET)
            DashboardTrendMetric.SCORE_PRODUCTIVITY -> scoreInsights(scores, primary, ScoreCategory.PRODUCTIVITY)
            DashboardTrendMetric.SCORE_PASSION -> scoreInsights(scores, primary, ScoreCategory.PASSION)
            DashboardTrendMetric.SCORE_WELLNESS -> scoreInsights(scores, primary, ScoreCategory.WELLNESS)
            else -> emptyList()
        }
    }

    private fun nutrientInsights(
        foodEntries: List<FoodEntry>,
        foodDays: List<com.bruhascended.db.food.entities.DayEntry>,
        nutrientType: NutrientType,
        unit: String,
        goalPerDay: Long,
        color: Color,
    ): List<InsightSection> {
        val result = mutableListOf<InsightSection>()

        // Top sources
        val sourceMap = mutableMapOf<String, Double>()
        for (fe in foodEntries) {
            val nutrientPerUnit = fe.food.nutrientInfo[nutrientType] ?: continue
            val conversionFactor = fe.food.weightInfo[fe.entry.quantityType] ?: 1.0
            val totalNutrient = nutrientPerUnit * fe.entry.quantity * conversionFactor
            if (totalNutrient > 0.01) {
                val name = fe.food.effectiveDisplayName()
                sourceMap[name] = (sourceMap[name] ?: 0.0) + totalNutrient
            }
        }
        val topSources = sourceMap.entries.sortedByDescending { it.value }.take(8)
        if (topSources.isNotEmpty()) {
            val maxVal = topSources.first().value
            result += InsightSection(
                title = "Top Sources",
                type = InsightType.RANKED_LIST,
                items = topSources.map { (name, total) ->
                    InsightItem(
                        label = name.replaceFirstChar { it.uppercase() },
                        value = "${String.format("%.1f", total)} $unit",
                        fraction = (total / maxVal).toFloat(),
                    )
                },
                accentColor = color,
            )
        }

        // Daily pattern
        val dayOfWeekNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        val dayOfWeekTotals = FloatArray(7)
        val dayOfWeekCounts = IntArray(7)
        val cal = Calendar.getInstance(TimeZone.getDefault())
        for (fd in foodDays) {
            cal.timeInMillis = fd.day
            val dow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Mon=0 .. Sun=6
            val nutrientVal = fd.nutrientInfo[nutrientType]?.toFloat() ?: 0f
            dayOfWeekTotals[dow] += nutrientVal
            dayOfWeekCounts[dow]++
        }
        val dayOfWeekAvg = dayOfWeekTotals.mapIndexed { i, total ->
            if (dayOfWeekCounts[i] > 0) total / dayOfWeekCounts[i] else 0f
        }
        if (dayOfWeekAvg.any { it > 0f }) {
            result += InsightSection(
                title = "Daily Pattern",
                type = InsightType.BAR_CHART,
                chartData = dayOfWeekNames.zip(dayOfWeekAvg),
                items = listOf(InsightItem("", unit)),
                accentColor = color,
            )
        }

        // Goal comparison
        if (goalPerDay > 0 && foodDays.isNotEmpty()) {
            val avgIntake = foodDays.mapNotNull { it.nutrientInfo[nutrientType]?.toFloat() }.average().toFloat()
            val pct = (avgIntake / goalPerDay * 100).roundToInt()
            result += InsightSection(
                title = "Goal Comparison",
                type = InsightType.STAT_ROW,
                items = listOf(
                    InsightItem("Daily avg", "${String.format("%.1f", avgIntake)} $unit"),
                    InsightItem("Goal", "$goalPerDay $unit"),
                    InsightItem("Achievement", "$pct%"),
                ),
                accentColor = color,
            )
        }

        return result
    }

    private fun calorieBalanceInsights(
        foodEntries: List<FoodEntry>,
        foodDays: List<com.bruhascended.db.food.entities.DayEntry>,
        primary: List<TrendPoint>,
        prefs: PreferencesRepository,
    ): List<InsightSection> {
        val result = mutableListOf<InsightSection>()
        val color = Color(0xFF2DD4BF)

        // Macro breakdown (average daily)
        if (foodDays.isNotEmpty()) {
            val avgProtein = foodDays.mapNotNull { it.nutrientInfo[NutrientType.Protein]?.toFloat() }.average().toFloat()
            val avgCarbs = foodDays.mapNotNull { it.nutrientInfo[NutrientType.Carbs]?.toFloat() }.average().toFloat()
            val avgFat = foodDays.mapNotNull { it.nutrientInfo[NutrientType.Fat]?.toFloat() }.average().toFloat()
            if (avgProtein + avgCarbs + avgFat > 0f) {
                result += InsightSection(
                    title = "Average Daily Macros",
                    type = InsightType.DONUT_CHART,
                    chartData = listOf(
                        "Protein (${String.format("%.0f", avgProtein)}g)" to avgProtein * 4f,
                        "Carbs (${String.format("%.0f", avgCarbs)}g)" to avgCarbs * 4f,
                        "Fat (${String.format("%.0f", avgFat)}g)" to avgFat * 9f,
                    ),
                    accentColor = color,
                )
            }
        }

        // Top calorie sources
        val sourceMap = mutableMapOf<String, Int>()
        for (fe in foodEntries) {
            val name = fe.food.effectiveDisplayName()
            sourceMap[name] = (sourceMap[name] ?: 0) + fe.entry.calories
        }
        val topCalSources = sourceMap.entries.sortedByDescending { it.value }.take(8)
        if (topCalSources.isNotEmpty()) {
            val maxVal = topCalSources.first().value
            result += InsightSection(
                title = "Top Calorie Sources",
                type = InsightType.RANKED_LIST,
                items = topCalSources.map { (name, cals) ->
                    InsightItem(
                        label = name.replaceFirstChar { it.uppercase() },
                        value = "$cals kcal",
                        fraction = cals.toFloat() / maxVal,
                    )
                },
                accentColor = color,
            )
        }

        // Surplus/deficit streak
        if (primary.isNotEmpty()) {
            var currentStreak = 0
            var currentType = ""
            var longestDeficit = 0
            var longestSurplus = 0
            for (pt in primary.reversed()) {
                val type = if (pt.value <= 0) "deficit" else "surplus"
                if (type == currentType) {
                    currentStreak++
                } else {
                    currentType = type
                    currentStreak = 1
                }
                if (type == "deficit") longestDeficit = maxOf(longestDeficit, currentStreak)
                else longestSurplus = maxOf(longestSurplus, currentStreak)
            }
            val recentType = if (primary.last().value <= 0) "deficit" else "surplus"
            var recentStreak = 0
            for (pt in primary.reversed()) {
                if ((pt.value <= 0) == (recentType == "deficit")) recentStreak++ else break
            }
            result += InsightSection(
                title = "Streak Analysis",
                type = InsightType.STAT_ROW,
                items = listOf(
                    InsightItem("Current", "$recentStreak days $recentType"),
                    InsightItem("Best deficit", "$longestDeficit days"),
                    InsightItem("Best surplus", "$longestSurplus days"),
                ),
                accentColor = color,
            )
        }

        return result
    }

    private fun activeEnergyInsights(
        activityEntries: List<ActivityEntry>,
        primary: List<TrendPoint>,
    ): List<InsightSection> {
        val result = mutableListOf<InsightSection>()
        val color = Color(0xFFFFA24A)

        // Activity breakdown
        if (activityEntries.isNotEmpty()) {
            val byType = activityEntries.groupBy { it.activity }
                .map { (type, entries) -> type.name to entries.sumOf { it.calories }.toFloat() }
                .sortedByDescending { it.second }
                .take(8)
            if (byType.isNotEmpty()) {
                result += InsightSection(
                    title = "Activity Breakdown",
                    type = InsightType.DONUT_CHART,
                    chartData = byType.map { (name, cals) ->
                        name.lowercase().replaceFirstChar { it.uppercase() }.replace('_', ' ') to cals
                    },
                    accentColor = color,
                )
            }

            // Session stats
            val totalSessions = activityEntries.size
            val avgCalPerSession = activityEntries.sumOf { it.calories } / totalSessions
            val avgDuration = activityEntries.mapNotNull { it.duration }.average().toLong()
            val longestDuration = activityEntries.mapNotNull { it.duration }.maxOrNull() ?: 0L
            result += InsightSection(
                title = "Session Stats",
                type = InsightType.STAT_ROW,
                items = listOf(
                    InsightItem("Total sessions", "$totalSessions"),
                    InsightItem("Avg cal/session", "$avgCalPerSession"),
                    InsightItem("Avg duration", formatDuration(avgDuration)),
                    InsightItem("Longest session", formatDuration(longestDuration)),
                ),
                accentColor = color,
            )
        }

        // Most active day of week
        if (primary.isNotEmpty()) {
            val dayOfWeekNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            val dayOfWeekTotals = FloatArray(7)
            val dayOfWeekCounts = IntArray(7)
            val cal = Calendar.getInstance(TimeZone.getDefault())
            for (pt in primary) {
                cal.timeInMillis = pt.time
                val dow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
                dayOfWeekTotals[dow] += pt.value
                dayOfWeekCounts[dow]++
            }
            val dayAvg = dayOfWeekTotals.mapIndexed { i, total ->
                if (dayOfWeekCounts[i] > 0) total / dayOfWeekCounts[i] else 0f
            }
            if (dayAvg.any { it > 0f }) {
                result += InsightSection(
                    title = "Energy by Day of Week",
                    type = InsightType.BAR_CHART,
                    chartData = dayOfWeekNames.zip(dayAvg),
                    items = listOf(InsightItem("", "kcal")),
                    accentColor = color,
                )
            }
        }

        return result
    }

    private fun stepsInsights(
        primary: List<TrendPoint>,
    ): List<InsightSection> {
        val result = mutableListOf<InsightSection>()
        val color = Color(0xFF00D5FF)

        if (primary.isEmpty()) return result

        // Daily pattern
        val dayOfWeekNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        val dayOfWeekTotals = FloatArray(7)
        val dayOfWeekCounts = IntArray(7)
        val cal = Calendar.getInstance(TimeZone.getDefault())
        for (pt in primary) {
            cal.timeInMillis = pt.time
            val dow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
            dayOfWeekTotals[dow] += pt.value
            dayOfWeekCounts[dow]++
        }
        val dayAvg = dayOfWeekTotals.mapIndexed { i, total ->
            if (dayOfWeekCounts[i] > 0) total / dayOfWeekCounts[i] else 0f
        }
        if (dayAvg.any { it > 0f }) {
            result += InsightSection(
                title = "Steps by Day of Week",
                type = InsightType.BAR_CHART,
                chartData = dayOfWeekNames.zip(dayAvg),
                items = listOf(InsightItem("", "steps")),
                accentColor = color,
            )
        }

        // Streak: days with 10,000+ steps
        val threshold = 10_000f
        var currentStreak = 0
        var longestStreak = 0
        var activeStreak = 0
        for (pt in primary) {
            if (pt.value >= threshold) {
                currentStreak++
                longestStreak = maxOf(longestStreak, currentStreak)
            } else {
                currentStreak = 0
            }
        }
        // Current streak from the end
        for (pt in primary.reversed()) {
            if (pt.value >= threshold) activeStreak++ else break
        }
        val daysAbove = primary.count { it.value >= threshold }
        result += InsightSection(
            title = "10K Step Challenge",
            type = InsightType.STAT_ROW,
            items = listOf(
                InsightItem("Current streak", "$activeStreak days"),
                InsightItem("Best streak", "$longestStreak days"),
                InsightItem("Days at 10K+", "$daysAbove / ${primary.size}"),
            ),
            accentColor = color,
        )

        // Best and worst days
        val sorted = primary.sortedByDescending { it.value }
        val best = sorted.firstOrNull()
        val worst = sorted.lastOrNull()
        if (best != null && worst != null) {
            val dateFmt = SimpleDateFormat("d MMM", Locale.getDefault())
            result += InsightSection(
                title = "Highlights",
                type = InsightType.STAT_ROW,
                items = listOf(
                    InsightItem("Best day (${dateFmt.format(Date(best.time))})", "${String.format("%.0f", best.value)} steps"),
                    InsightItem("Worst day (${dateFmt.format(Date(worst.time))})", "${String.format("%.0f", worst.value)} steps"),
                ),
                accentColor = color,
            )
        }

        return result
    }

    private fun energyBurnedInsights(
        primary: List<TrendPoint>,
        activityEntries: List<ActivityEntry>,
    ): List<InsightSection> {
        val result = mutableListOf<InsightSection>()
        val color = Color(0xFF00D5FF)

        // Daily pattern
        if (primary.isNotEmpty()) {
            val dayOfWeekNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            val dayOfWeekTotals = FloatArray(7)
            val dayOfWeekCounts = IntArray(7)
            val cal = Calendar.getInstance(TimeZone.getDefault())
            for (pt in primary) {
                cal.timeInMillis = pt.time
                val dow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
                dayOfWeekTotals[dow] += pt.value
                dayOfWeekCounts[dow]++
            }
            val dayAvg = dayOfWeekTotals.mapIndexed { i, total ->
                if (dayOfWeekCounts[i] > 0) total / dayOfWeekCounts[i] else 0f
            }
            if (dayAvg.any { it > 0f }) {
                result += InsightSection(
                    title = "Expenditure by Day of Week",
                    type = InsightType.BAR_CHART,
                    chartData = dayOfWeekNames.zip(dayAvg),
                    items = listOf(InsightItem("", "Cal")),
                    accentColor = color,
                )
            }
        }

        // Active vs passive estimate
        if (primary.isNotEmpty() && activityEntries.isNotEmpty()) {
            val totalExpenditure = primary.sumOf { it.value.toDouble() }.toFloat()
            val totalActive = activityEntries.filterNot { it.activity.isPassiveEnergy }
                .sumOf { it.calories }
                .toFloat()
            val totalPassive = (totalExpenditure - totalActive).coerceAtLeast(0f)
            result += InsightSection(
                title = "Active vs Passive Burn",
                type = InsightType.DONUT_CHART,
                chartData = listOf(
                    "Active (${String.format("%.0f", totalActive)} Cal)" to totalActive,
                    "Passive / BMR (${String.format("%.0f", totalPassive)} Cal)" to totalPassive,
                ),
                accentColor = color,
            )
        }

        return result
    }

    private fun weightInsights(
        weights: List<WeightEntry>,
        primary: List<TrendPoint>,
        days: List<Long>,
    ): List<InsightSection> {
        val result = mutableListOf<InsightSection>()
        val color = Color(0xFFA3E635)

        if (weights.isEmpty() || primary.size < 2) return result

        // Rate of change
        val sorted = weights.sortedBy { it.timeInMillis }
        val firstWeight = sorted.first().kg()
        val lastWeight = sorted.last().kg()
        val totalDays = ((sorted.last().timeInMillis - sorted.first().timeInMillis).toDouble() / ONE_DAY_MILLIS).coerceAtLeast(1.0)
        val ratePerWeek = (lastWeight - firstWeight) / totalDays * 7.0

        result += InsightSection(
            title = "Weight Trends",
            type = InsightType.STAT_ROW,
            items = listOf(
                InsightItem("Rate / week", "${String.format("%+.2f", ratePerWeek)} kg"),
                InsightItem("Total change", "${String.format("%+.2f", lastWeight - firstWeight)} kg"),
                InsightItem("Readings", "${sorted.size}"),
            ),
            accentColor = color,
        )

        // Logging consistency
        val daysWithWeight = sorted.map { dayStart(it.timeInMillis) }.toSet().size
        val totalRangeDays = days.size
        val consistencyPct = if (totalRangeDays > 0) (daysWithWeight * 100 / totalRangeDays) else 0
        result += InsightSection(
            title = "Logging Consistency",
            type = InsightType.STAT_ROW,
            items = listOf(
                InsightItem("Days logged", "$daysWithWeight / $totalRangeDays"),
                InsightItem("Consistency", "$consistencyPct%"),
                InsightItem("Current weight", "${String.format("%.1f", lastWeight)} kg"),
            ),
            accentColor = color,
        )

        return result
    }

    private fun scoreInsights(
        scores: List<DailyScore>,
        primary: List<TrendPoint>,
        category: ScoreCategory?,
    ): List<InsightSection> {
        val result = mutableListOf<InsightSection>()
        val color = category?.color ?: Color(0xFF00D5FF)

        if (scores.isEmpty()) return result

        if (category == null) {
            // Category breakdown for total score
            val avgFitness = scores.map { it.fitness }.average().toFloat() * 5f
            val avgDiet = scores.map { it.diet }.average().toFloat() * 5f
            val avgProductivity = scores.map { it.productivity }.average().toFloat() * 5f
            val avgPassion = scores.map { it.passion }.average().toFloat() * 5f
            val avgWellness = scores.map { it.wellness }.average().toFloat() * 5f
            result += InsightSection(
                title = "Category Averages",
                type = InsightType.DONUT_CHART,
                chartData = listOf(
                    "Fitness (${String.format("%.1f", avgFitness / 5f)}/4)" to avgFitness,
                    "Diet (${String.format("%.1f", avgDiet / 5f)}/4)" to avgDiet,
                    "Productivity (${String.format("%.1f", avgProductivity / 5f)}/4)" to avgProductivity,
                    "Passion (${String.format("%.1f", avgPassion / 5f)}/4)" to avgPassion,
                    "Wellness (${String.format("%.1f", avgWellness / 5f)}/4)" to avgWellness,
                ),
                accentColor = color,
            )

            // Best and worst days
            val sortedScores = scores.filter { it.totalScore > 0 }.sortedByDescending { it.totalScore }
            val dateFmt = SimpleDateFormat("d MMM", Locale.getDefault())
            val bestItems = sortedScores.take(3).map { s ->
                InsightItem(
                    label = dateFmt.format(Date(s.dateMillis)),
                    value = "${s.totalScore} pts",
                    fraction = s.totalScore / 100f,
                )
            }
            val worstItems = sortedScores.takeLast(3).reversed().map { s ->
                InsightItem(
                    label = dateFmt.format(Date(s.dateMillis)),
                    value = "${s.totalScore} pts",
                    fraction = s.totalScore / 100f,
                )
            }
            if (bestItems.isNotEmpty()) {
                result += InsightSection(
                    title = "Best Days",
                    type = InsightType.RANKED_LIST,
                    items = bestItems,
                    accentColor = Color(0xFF34D399),
                )
            }
            if (worstItems.isNotEmpty()) {
                result += InsightSection(
                    title = "Lowest Days",
                    type = InsightType.RANKED_LIST,
                    items = worstItems,
                    accentColor = Color(0xFFF97316),
                )
            }
        } else {
            // Insights for specific score category
            val avgCatScore = scores.map { it.categoryValue(category) }.average().toFloat()
            result += InsightSection(
                title = "${category.displayName} Score Stats",
                type = InsightType.STAT_ROW,
                items = listOf(
                    InsightItem("Average", "${String.format("%.2f", avgCatScore)} / 4.0"),
                    InsightItem("Level", category.labelFor(avgCatScore.roundToInt())),
                    InsightItem("Days scored", "${scores.size}"),
                ),
                accentColor = color,
            )

            // Best/worst days for this category
            val sortedCat = scores.sortedByDescending { it.categoryValue(category) }
            val dateFmt = SimpleDateFormat("d MMM", Locale.getDefault())
            val bestItems = sortedCat.take(3).map { s ->
                val valCat = s.categoryValue(category)
                InsightItem(
                    label = dateFmt.format(Date(s.dateMillis)) + (s.note?.let { " - $it" } ?: ""),
                    value = "$valCat/4",
                    fraction = valCat / 4f,
                )
            }
            if (bestItems.isNotEmpty()) {
                result += InsightSection(
                    title = "Highest Scored Days",
                    type = InsightType.RANKED_LIST,
                    items = bestItems,
                    accentColor = color,
                )
            }
        }

        // Consistency
        val scoredDays = scores.size
        val totalDays = primary.size
        val consistencyPct = if (totalDays > 0) (scoredDays * 100 / totalDays) else 0
        val avgTotal = scores.map { it.totalScore }.average()
        result += InsightSection(
            title = "Scoring Consistency",
            type = InsightType.STAT_ROW,
            items = listOf(
                InsightItem("Days scored", "$scoredDays / $totalDays"),
                InsightItem("Consistency", "$consistencyPct%"),
                InsightItem("Avg total score", "${String.format("%.0f", avgTotal)} pts"),
            ),
            accentColor = color,
        )

        return result
    }

    private fun formatDuration(millis: Long): String {
        val totalMinutes = millis / 60_000
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
    }

    private fun DashboardTrendMetric.usesDailyScoreData(): Boolean =
        when (this) {
            DashboardTrendMetric.DAILY_SCORE,
            DashboardTrendMetric.SCORE_FITNESS,
            DashboardTrendMetric.SCORE_DIET,
            DashboardTrendMetric.SCORE_PRODUCTIVITY,
            DashboardTrendMetric.SCORE_PASSION,
            DashboardTrendMetric.SCORE_WELLNESS,
                -> true
            else -> false
        }

    companion object {
        private const val ONE_DAY_MILLIS = 24 * 60 * 60 * 1000L
        private const val KCAL_PER_KG = 7700f
    }
}

private fun fmt(value: Float, unit: String): String {
    val absValue = abs(value)
    val decimals = when {
        unit == "pts" -> 0
        unit == "kg" -> 2
        absValue >= 100 -> 0
        else -> 1
    }
    val pattern = if (decimals == 0) "%.0f" else "%.${decimals}f"
    val rendered = String.format(Locale.getDefault(), pattern, value)
    return "$rendered $unit"
}

internal object TrendDataCalculator {
    private const val ONE_DAY_MILLIS = 24 * 60 * 60 * 1000L
    private const val KCAL_PER_KG = 7700f

    fun realWeightDelta(days: List<Long>, weights: List<WeightEntry>): List<TrendPoint> {
        if (weights.isEmpty()) return emptyList()
        val sorted = weights.sortedBy { it.timeInMillis }
        val rangeStart = days.firstOrNull() ?: 0L
        val rangeEnd = days.lastOrNull() ?: 0L
        val baseline = sorted.lastOrNull { it.timeInMillis < rangeStart + ONE_DAY_MILLIS }?.kg()
            ?: sorted.firstOrNull()?.kg()
            ?: 0.0
        val inRange = sorted.filter { it.timeInMillis >= rangeStart && it.timeInMillis < rangeEnd + ONE_DAY_MILLIS }
        return inRange.map { entry ->
            TrendPoint(entry.timeInMillis, (entry.kg() - baseline).toFloat())
        }
    }

    fun realWeightAbsolute(days: List<Long>, weights: List<WeightEntry>): List<TrendPoint> {
        if (weights.isEmpty()) return emptyList()
        val sorted = weights.sortedBy { it.timeInMillis }
        val rangeStart = days.firstOrNull() ?: 0L
        val rangeEnd = days.lastOrNull() ?: 0L
        val inRange = sorted.filter { it.timeInMillis >= rangeStart && it.timeInMillis < rangeEnd + ONE_DAY_MILLIS }
        return inRange.map { entry ->
            TrendPoint(entry.timeInMillis, entry.kg().toFloat())
        }
    }

    fun projectedWeightAbsolute(
        days: List<Long>,
        foodDays: List<com.bruhascended.db.food.entities.DayEntry>,
        activityDays: List<ActivityDayEntry>,
        weights: List<WeightEntry>,
    ): List<TrendPoint> {
        if (weights.isEmpty()) return days.map { TrendPoint(it, 0f) }
        val sorted = weights.sortedBy { it.timeInMillis }
        val rangeStart = days.firstOrNull() ?: 0L
        val baseline = sorted.lastOrNull { it.timeInMillis < rangeStart + ONE_DAY_MILLIS }?.kg()
            ?: sorted.firstOrNull()?.kg()
            ?: 0.0
        val deltas = projectedWeightDelta(days, foodDays, activityDays)
        return deltas.map { point ->
            TrendPoint(point.time, (point.value + baseline).toFloat())
        }
    }

    fun projectedWeightDelta(
        days: List<Long>,
        foodDays: List<com.bruhascended.db.food.entities.DayEntry>,
        activityDays: List<ActivityDayEntry>,
    ): List<TrendPoint> {
        var cumulative = 0f
        return calorieBalance(days, foodDays, activityDays).map { point ->
            cumulative += point.value
            TrendPoint(point.time, cumulative / KCAL_PER_KG)
        }
    }

    fun calorieBalance(
        days: List<Long>,
        foodDays: List<com.bruhascended.db.food.entities.DayEntry>,
        activityDays: List<ActivityDayEntry>,
    ): List<TrendPoint> {
        val foodByDay = foodDays.associateBy { it.day }
        val expenditureByDay = activityDays.associateBy { it.startTime }
        return days.map { day ->
            val expenditure = expenditureByDay[day]?.totalCalories ?: 0f
            val consumed = foodByDay[day]?.calories?.toFloat() ?: expenditure
            TrendPoint(day, consumed - expenditure)
        }
    }

    fun smooth(points: List<TrendPoint>): List<TrendPoint> {
        if (points.size < 3) return points
        val window = when {
            points.size > 730 -> 45
            points.size > 365 -> 30
            points.size > 120 -> 14
            points.size > 45 -> 7
            else -> 3
        }
        return points.mapIndexed { index, point ->
            val from = (index - window + 1).coerceAtLeast(0)
            val slice = points.subList(from, index + 1)
            TrendPoint(point.time, slice.map { it.value }.average().toFloat())
        }
    }

    private fun WeightEntry.kg(): Double = weight * type.conversionRatio
}
