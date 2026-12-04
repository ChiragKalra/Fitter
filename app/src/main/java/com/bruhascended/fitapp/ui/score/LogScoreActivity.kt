package com.bruhascended.fitapp.ui.score

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Divider
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Scaffold
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.TextFieldDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import android.app.DatePickerDialog
import java.util.Calendar
import com.bruhascended.fitapp.util.GeminiErrorSanitizer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.fitapp.reminders.ScoreReminderScheduler
import com.bruhascended.fitapp.repository.DailyScoreRepository
import com.bruhascended.fitapp.ui.theme.FitAppTheme
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import com.bruhascended.fitapp.ui.theme.ThemeManager

class LogScoreActivity : ComponentActivity() {

    companion object {
        const val EXTRA_DATE_MILLIS = "extra_date_millis"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val _isDark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        ThemeManager.applyTheme(this, _isDark)

        super.onCreate(savedInstanceState)

        val repo = DailyScoreRepository.getInstance(application)
        val autoScorer = DailyScoreAutoScorer(application)
        val dateMillis = intent.getLongExtra(
            EXTRA_DATE_MILLIS,
            DailyScore.dayStartMillis(System.currentTimeMillis()),
        )

        setContent {
            FitAppTheme {
                LogScoreScreen(
                    repo = repo,
                    autoScorer = autoScorer,
                    dateMillis = dateMillis,
                    onSaved = {
                        ScoreReminderScheduler.rescheduleAll(this@LogScoreActivity)
                        finish()
                    },
                    onCancel = { finish() },
                    onOpenUsageAccess = {
                        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    },
                )
            }
        }
    }
}

@Composable
private fun LogScoreScreen(
    repo: DailyScoreRepository,
    autoScorer: DailyScoreAutoScorer,
    dateMillis: Long,
    onSaved: () -> Unit,
    onCancel: () -> Unit,
    onOpenUsageAccess: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    var currentDateMillis by remember { mutableStateOf(dateMillis) }

    var fitness by remember { mutableIntStateOf(0) }
    var diet by remember { mutableIntStateOf(0) }
    var productivity by remember { mutableIntStateOf(0) }
    var passion by remember { mutableIntStateOf(0) }
    var wellness by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf("") }
    var automation by remember { mutableStateOf<DailyScoreAutomationResult?>(null) }
    var automationError by remember { mutableStateOf<String?>(null) }
    var isScoring by remember { mutableStateOf(false) }
    var userEditedScores by remember { mutableStateOf(false) }

    fun setCategoryValue(category: ScoreCategory, value: Int) {
        when (category) {
            ScoreCategory.FITNESS -> fitness = value
            ScoreCategory.DIET -> diet = value
            ScoreCategory.PRODUCTIVITY -> productivity = value
            ScoreCategory.PASSION -> passion = value
            ScoreCategory.WELLNESS -> wellness = value
        }
    }

    fun selectedFor(category: ScoreCategory): Int =
        when (category) {
            ScoreCategory.FITNESS -> fitness
            ScoreCategory.DIET -> diet
            ScoreCategory.PRODUCTIVITY -> productivity
            ScoreCategory.PASSION -> passion
            ScoreCategory.WELLNESS -> wellness
        }

    fun applyAutomated(result: DailyScoreAutomationResult) {
        result.estimates.forEach { (category, estimate) ->
            setCategoryValue(category, estimate.value)
        }
    }

    fun rerunAutomation(applyResult: Boolean) {
        scope.launch {
            isScoring = true
            automationError = null
            runCatching { autoScorer.scoreDay(currentDateMillis) }
                .onSuccess { result ->
                    automation = result
                    automationError = result.aiError
                    if (applyResult) applyAutomated(result)
                }
                .onFailure { e ->
                    automationError = e.message ?: "Could not score this day"
                }
            isScoring = false
        }
    }

    LaunchedEffect(currentDateMillis) {
        val existing = repo.findByDate(currentDateMillis)
        if (existing != null) {
            fitness = existing.fitness
            diet = existing.diet
            productivity = existing.productivity
            passion = existing.passion
            wellness = existing.wellness
            note = existing.note.orEmpty()
        } else {
            fitness = 0
            diet = 0
            productivity = 0
            passion = 0
            wellness = 0
            note = ""
            userEditedScores = false
            automation = null
        }

        isScoring = true
        automationError = null
        runCatching { autoScorer.scoreDay(currentDateMillis) }
            .onSuccess { result ->
                automation = result
                automationError = result.aiError
                if (existing == null && !userEditedScores) applyAutomated(result)
            }
            .onFailure { e ->
                automationError = e.message ?: "Could not score this day"
            }
        isScoring = false
    }

    val categories = ScoreCategory.entries
    val total = (fitness + diet + productivity + passion + wellness) * 5
    val totalColor by animateColorAsState(
        targetValue = if (total == 0) MaterialTheme.colors.primary else scoreColor(total),
        label = "score_color",
    )

    Scaffold(
        backgroundColor = MaterialTheme.colors.background,
        bottomBar = {
            SaveScoreBar(
                total = total,
                totalColor = totalColor,
                onSave = {
                    scope.launch {
                        repo.writeEntry(
                            DailyScore(
                                dateMillis = currentDateMillis,
                                fitness = fitness,
                                diet = diet,
                                productivity = productivity,
                                passion = passion,
                                wellness = wellness,
                                note = note.trim().ifEmpty { null },
                            ),
                        )
                        onSaved()
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Header(
                currentDateMillis = currentDateMillis,
                onDateSelected = { currentDateMillis = it },
                onCancel = onCancel
            )
            ScorePreview(total = total, totalColor = totalColor)

            categories.forEach { category ->
                val selected = selectedFor(category)
                ScoreStepCard(
                    category = category,
                    selected = selected,
                    estimate = automation?.estimates?.get(category),
                    automation = automation,
                    isScoring = isScoring,
                    automationError = automationError,
                    onOpenUsageAccess = onOpenUsageAccess,
                    onRerunAutomation = { rerunAutomation(applyResult = false) },
                    onApplyEstimate = {
                        automation?.estimates?.get(category)?.let { estimate ->
                            userEditedScores = true
                            setCategoryValue(category, estimate.value)
                        }
                    },
                    onSelect = { value ->
                        if (value != selected) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            userEditedScores = true
                        }
                        setCategoryValue(category, value)
                    },
                )
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Note") },
                placeholder = { Text("Optional context") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 4,
                shape = RoundedCornerShape(8.dp),
                colors = TextFieldDefaults.outlinedTextFieldColors(
                    focusedBorderColor = totalColor,
                    focusedLabelColor = totalColor,
                ),
            )
        }
    }
}

@Composable
private fun Header(
    currentDateMillis: Long,
    onDateSelected: (Long) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    var dropdownExpanded by remember { mutableStateOf(false) }

    val today = remember {
        val cal = Calendar.getInstance()
        DailyScore.dayStartMillis(cal.timeInMillis)
    }
    val yesterday = remember {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -1)
        DailyScore.dayStartMillis(cal.timeInMillis)
    }
    val dayBeforeYesterday = remember {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -2)
        DailyScore.dayStartMillis(cal.timeInMillis)
    }

    val dateLabel = remember(currentDateMillis) {
        SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(currentDateMillis))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Daily Score",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colors.onBackground,
            )
            Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { dropdownExpanded = true }
                ) {
                    Text(
                        text = dateLabel,
                        fontSize = 13.sp,
                        color = MaterialTheme.colors.primary,
                        fontWeight = FontWeight.Medium,
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = "Select Date",
                        tint = MaterialTheme.colors.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                DropdownMenu(
                    expanded = dropdownExpanded,
                    onDismissRequest = { dropdownExpanded = false }
                ) {
                    DropdownMenuItem(
                        onClick = {
                            onDateSelected(today)
                            dropdownExpanded = false
                        }
                    ) {
                        Text("Today")
                    }
                    DropdownMenuItem(
                        onClick = {
                            onDateSelected(yesterday)
                            dropdownExpanded = false
                        }
                    ) {
                        Text("Yesterday")
                    }
                    DropdownMenuItem(
                        onClick = {
                            onDateSelected(dayBeforeYesterday)
                            dropdownExpanded = false
                        }
                    ) {
                        Text("Day before yesterday")
                    }
                    DropdownMenuItem(
                        onClick = {
                            dropdownExpanded = false
                            val calendar = Calendar.getInstance().apply { timeInMillis = currentDateMillis }
                            DatePickerDialog(
                                context,
                                { _, year, month, dayOfMonth ->
                                    val newCal = Calendar.getInstance().apply {
                                        set(Calendar.YEAR, year)
                                        set(Calendar.MONTH, month)
                                        set(Calendar.DAY_OF_MONTH, dayOfMonth)
                                    }
                                    onDateSelected(DailyScore.dayStartMillis(newCal.timeInMillis))
                                },
                                calendar.get(Calendar.YEAR),
                                calendar.get(Calendar.MONTH),
                                calendar.get(Calendar.DAY_OF_MONTH)
                            ).show()
                        }
                    ) {
                        Text("Custom historic date...")
                    }
                }
            }
        }
        IconButton(onClick = onCancel) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Close",
                tint = MaterialTheme.colors.onBackground.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun ScorePreview(total: Int, totalColor: Color) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colors.surface,
        border = BorderStroke(1.dp, MaterialTheme.colors.onSurface.copy(alpha = 0.08f)),
        elevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "$total",
                    fontSize = 42.sp,
                    lineHeight = 42.sp,
                    fontWeight = FontWeight.Bold,
                    color = totalColor,
                )
                Text(
                    text = " / 100",
                    fontSize = 18.sp,
                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.55f),
                    modifier = Modifier.padding(bottom = 5.dp),
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = scoreTierLabel(total),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = totalColor,
                    modifier = Modifier.padding(bottom = 7.dp),
                )
            }
            LinearProgressIndicator(
                progress = total / 100f,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(8.dp)),
                color = totalColor,
                backgroundColor = MaterialTheme.colors.onSurface.copy(alpha = 0.08f),
            )
        }
    }
}

@Composable
private fun ScoreStepCard(
    category: ScoreCategory,
    selected: Int,
    estimate: ScoreEstimate?,
    automation: DailyScoreAutomationResult?,
    isScoring: Boolean,
    automationError: String?,
    onOpenUsageAccess: () -> Unit,
    onRerunAutomation: () -> Unit,
    onApplyEstimate: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colors.surface,
        border = BorderStroke(1.dp, MaterialTheme.colors.onSurface.copy(alpha = 0.08f)),
        elevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(category.color.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(category.iconRes),
                        contentDescription = null,
                        tint = category.color,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = category.displayName,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colors.onSurface,
                    )
                    Text(
                        text = if (category.isAutomated()) "Automated estimate, editable" else "Manual entry",
                        fontSize = 12.sp,
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.56f),
                    )
                }
                Text(
                    text = "+${selected * 5}",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = category.color,
                )
            }

            if (category.isAutomated()) {
                AutomatedScorePanel(
                    category = category,
                    estimate = estimate,
                    automation = automation,
                    isScoring = isScoring,
                    automationError = automationError,
                    onOpenUsageAccess = onOpenUsageAccess,
                    onRerunAutomation = onRerunAutomation,
                    onApplyEstimate = onApplyEstimate,
                )
            } else {
                ManualScorePanel(category)
            }

            Text(
                text = category.labelFor(selected),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.68f),
            )
            ScoreValueTrack(
                selected = selected,
                color = category.color,
                onSelect = onSelect,
            )
        }
    }
}

@Composable
private fun AutomatedScorePanel(
    category: ScoreCategory,
    estimate: ScoreEstimate?,
    automation: DailyScoreAutomationResult?,
    isScoring: Boolean,
    automationError: String?,
    onOpenUsageAccess: () -> Unit,
    onRerunAutomation: () -> Unit,
    onApplyEstimate: () -> Unit,
) {
    val background = category.color.copy(alpha = 0.08f)
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val status = when {
            isScoring -> "Scoring from today's data..."
            estimate?.source == ScoreEstimateSource.AI -> "AI estimate"
            estimate != null -> "Local fallback estimate"
            else -> "Waiting for estimate"
        }
        Text(
            text = status,
            color = category.color,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = estimate?.reason ?: summaryFor(category, automation) ?: "Collecting food, activity, and phone usage signals.",
            color = MaterialTheme.colors.onSurface.copy(alpha = 0.72f),
            fontSize = 13.sp,
            lineHeight = 18.sp,
        )
        summaryFor(category, automation)?.let { summary ->
            Text(
                text = summary,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.54f),
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
        if (automationError != null && estimate?.source != ScoreEstimateSource.AI) {
            val friendlyError = GeminiErrorSanitizer.sanitize(automationError)
            Text(
                text = "AI unavailable: $friendlyError",
                color = MaterialTheme.colors.error,
                fontSize = 12.sp,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onRerunAutomation, enabled = !isScoring) {
                Text("Refresh all")
            }
            if (estimate != null) {
                TextButton(onClick = onApplyEstimate) {
                    Text("Apply +${estimate.value * 5}")
                }
            }
            if (category == ScoreCategory.PRODUCTIVITY && automation?.usageAccessGranted == false) {
                TextButton(onClick = onOpenUsageAccess) {
                    Text("Usage access")
                }
            }
        }
    }
}

@Composable
private fun ManualScorePanel(category: ScoreCategory) {
    val text = when (category) {
        ScoreCategory.PASSION -> "Passion needs your own read: energy, creative pull, and whether the day felt personally meaningful."
        ScoreCategory.WELLNESS -> "Wellness needs your own read: sleep, stress, mood, recovery, and how your body feels."
        else -> "Manual entry"
    }
    Text(
        text = text,
        color = MaterialTheme.colors.onSurface.copy(alpha = 0.68f),
        fontSize = 13.sp,
        lineHeight = 19.sp,
    )
}

private fun summaryFor(category: ScoreCategory, automation: DailyScoreAutomationResult?): String? =
    when (category) {
        ScoreCategory.FITNESS -> automation?.activitySummary
        ScoreCategory.DIET -> automation?.foodSummary
        ScoreCategory.PRODUCTIVITY -> automation?.usageSummary
        else -> null
    }

private fun ScoreCategory.isAutomated(): Boolean =
    this == ScoreCategory.FITNESS ||
        this == ScoreCategory.DIET ||
        this == ScoreCategory.PRODUCTIVITY

@Composable
private fun ScoreValueTrack(
    selected: Int,
    color: Color,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val latestOnSelect by rememberUpdatedState(onSelect)
    var isDragging by remember { mutableStateOf(false) }
    val thumbPosition = remember { Animatable(selected / 4f) }
    val magnetSpring = remember {
        spring<Float>(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMediumLow,
        )
    }
    val thumbFraction = thumbPosition.value
    val trackColor = MaterialTheme.colors.onSurface.copy(alpha = 0.12f)
    val tickColor = MaterialTheme.colors.onSurface.copy(alpha = 0.34f)

    LaunchedEffect(selected, isDragging) {
        if (!isDragging) {
            thumbPosition.animateTo(selected / 4f, animationSpec = magnetSpring)
        }
    }

    fun fractionForX(x: Float, width: Int): Float {
        if (width <= 0) return selected / 4f
        val slotWidth = width / 5f
        val startX = slotWidth / 2f
        val endX = width - slotWidth / 2f
        return ((x - startX) / max(1f, endX - startX)).coerceIn(0f, 1f)
    }

    fun valueForFraction(fraction: Float): Int {
        return (fraction * 4f).roundToInt().coerceIn(0, 4)
    }

    fun magnetizedFraction(rawFraction: Float): Float {
        val magnet = valueForFraction(rawFraction) / 4f
        val distance = rawFraction - magnet
        val magnetRadius = 0.115f
        val pulledDistance = if (abs(distance) < magnetRadius) distance * 0.35f else distance
        return (magnet + pulledDistance).coerceIn(0f, 1f)
    }

    fun updateFromPointer(x: Float, width: Int) {
        val rawFraction = fractionForX(x, width)
        latestOnSelect(valueForFraction(rawFraction))
        scope.launch {
            thumbPosition.snapTo(magnetizedFraction(rawFraction))
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(66.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    latestOnSelect(valueForFraction(fractionForX(offset.x, size.width)))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset: Offset ->
                        isDragging = true
                        scope.launch { thumbPosition.stop() }
                        updateFromPointer(offset.x, size.width)
                    },
                    onDragEnd = {
                        latestOnSelect(valueForFraction(thumbPosition.value))
                        isDragging = false
                    },
                    onDragCancel = {
                        isDragging = false
                    },
                    onHorizontalDrag = { change, _ ->
                        updateFromPointer(change.position.x, size.width)
                    },
                )
            },
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val slotWidth = size.width / 5f
            val startX = slotWidth / 2f
            val endX = size.width - slotWidth / 2f
            val trackWidth = max(1f, endX - startX)
            val selectedX = startX + trackWidth * thumbFraction
            val centerY = size.height * 0.54f
            val trackHeight = 10.dp.toPx()
            val trackTop = centerY - trackHeight / 2f

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(startX, trackTop),
                size = Size(trackWidth, trackHeight),
                cornerRadius = CornerRadius(trackHeight, trackHeight),
            )

            drawRoundRect(
                color = color.copy(alpha = 0.28f),
                topLeft = Offset(startX, trackTop),
                size = Size(selectedX - startX, trackHeight),
                cornerRadius = CornerRadius(trackHeight, trackHeight),
            )

            (0..4).forEach { index ->
                val x = startX + trackWidth * (index / 4f)
                val isSelected = index == selected
                drawCircle(
                    color = if (isSelected) color.copy(alpha = 0.18f) else trackColor,
                    radius = if (isSelected) 15.dp.toPx() else 10.dp.toPx(),
                    center = Offset(x, centerY),
                )
                drawCircle(
                    color = if (isSelected) color else tickColor,
                    radius = if (isSelected) 7.dp.toPx() else 3.dp.toPx(),
                    center = Offset(x, centerY),
                )
            }

            drawCircle(
                color = color,
                radius = 18.dp.toPx(),
                center = Offset(selectedX, centerY),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.92f),
                radius = 5.dp.toPx(),
                center = Offset(selectedX - 5.dp.toPx(), centerY - 5.dp.toPx()),
            )
        }

        Row(
            modifier = Modifier.matchParentSize(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            (0..4).forEach { value ->
                Box(
                    modifier = Modifier.size(width = 44.dp, height = 66.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Text(
                        text = "$value",
                        color = if (value == selected) color else MaterialTheme.colors.onSurface.copy(alpha = 0.54f),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(bottom = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SaveScoreBar(
    total: Int,
    totalColor: Color,
    onSave: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colors.background,
        elevation = 10.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Divider(color = MaterialTheme.colors.onSurface.copy(alpha = 0.07f))
            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Score",
                        fontSize = 12.sp,
                        color = MaterialTheme.colors.onBackground.copy(alpha = 0.56f),
                    )
                    Text(
                        text = "$total / 100",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = totalColor,
                    )
                }
                Button(
                    onClick = onSave,
                    modifier = Modifier.height(48.dp),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp),
                    colors = ButtonDefaults.buttonColors(backgroundColor = totalColor),
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Save",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

private fun scoreTierLabel(total: Int): String = when {
    total >= 80 -> "Excellent"
    total >= 60 -> "Strong"
    total >= 40 -> "Steady"
    total > 0 -> "Low"
    else -> "Not scored"
}
