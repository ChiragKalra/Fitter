package com.bruhascended.fitapp.ui.dashboard

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Card
import androidx.compose.material.Icon
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bruhascended.db.activity.entities.DayEntry
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.db.food.entities.DayEntry as FoodDayEntry
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.repository.PreferencesRepository
import com.bruhascended.fitapp.ui.dashboard.components.ConcentricCircles
import com.bruhascended.fitapp.ui.dashboard.components.NutrientCard
import com.bruhascended.fitapp.ui.dashboard.components.OverViewCard
import com.bruhascended.fitapp.ui.score.ScoreCategory
import com.bruhascended.fitapp.ui.score.WeeklyScoreBarChart
import com.bruhascended.fitapp.ui.score.categoryValue
import com.bruhascended.fitapp.ui.score.scoreColor
import com.bruhascended.fitapp.ui.theme.Blue100
import com.bruhascended.fitapp.ui.theme.Blue500
import com.bruhascended.fitapp.ui.theme.Green200
import com.bruhascended.fitapp.ui.theme.Purple200
import com.bruhascended.fitapp.ui.theme.Red200
import com.bruhascended.fitapp.ui.theme.Yellow500
import com.bruhascended.fitapp.util.BarGraphData
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

internal const val DASHBOARD_GREETING_KEY = "dashboard_greeting"
private const val ONE_DAY_MILLIS = 24 * 60 * 60 * 1000L


internal fun dashboardMetricFor(section: DashboardSection): DashboardTrendMetric? =
    section.trendMetric()

@Composable
internal fun DashboardGreetingCard(
    latestFoodLoggedAt: Long?,
    latestWeightLoggedAt: Long?,
    modifier: Modifier = Modifier,
) {
    val greeting = remember { dashboardGreeting() }
    val tip = remember(latestFoodLoggedAt, latestWeightLoggedAt) {
        dashboardConsistencyTip(daysSince(latestFoodLoggedAt), daysSince(latestWeightLoggedAt))
    }
    Column(
        modifier = modifier
            .height(112.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colors.surface)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text = greeting, color = MaterialTheme.colors.onSurface, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 30.sp, maxLines = 1)
        Text(text = tip, color = MaterialTheme.colors.onSurface.copy(alpha = 0.72f), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, modifier = Modifier.padding(top = 6.dp))
    }
}

private fun dashboardGreeting(now: Calendar = Calendar.getInstance(TimeZone.getDefault())): String =
    when (now.get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "What's up"
    }

private fun dashboardConsistencyTip(foodDays: Int?, weightDays: Int?): String =
    when {
        foodDays == null && weightDays == null -> "Log a meal and your weight today to start a clean baseline."
        foodDays == null -> "No food logged yet. Start with one meal today."
        weightDays == null -> "No weight logged yet. Add a quick weigh-in to start the trend."
        foodDays == 0 && weightDays == 0 -> "Food and weight are current today. Keep the streak clean."
        foodDays > 0 && weightDays > 0 -> "You haven't logged food in ${dayWord(foodDays)} or weight in ${dayWord(weightDays)}. Let's keep up the consistency."
        foodDays > 0 -> "You haven't logged food in ${dayWord(foodDays)}. A quick meal keeps the trend honest."
        else -> "You haven't logged weight in ${dayWord(weightDays)}. A quick weigh-in keeps the trend honest."
    }

private fun daysSince(timeMillis: Long?, nowMillis: Long = System.currentTimeMillis()): Int? {
    if (timeMillis == null) return null
    return ((dayStartMillis(nowMillis) - dayStartMillis(timeMillis)) / ONE_DAY_MILLIS).coerceAtLeast(0L).toInt()
}

private fun dayStartMillis(timeMillis: Long): Long =
    Calendar.getInstance(TimeZone.getDefault()).run {
        this.timeInMillis = timeMillis
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        this.timeInMillis
    }

private fun dayWord(days: Int?): String = if ((days ?: 0) == 1) "1 day" else "${days ?: 0} days"

@Composable
internal fun SectionContent(
    section: DashboardSection,
    outerCircleDiameter: Dp,
    todayActivityData: DayEntry,
    todayNutrientData: com.bruhascended.db.food.entities.DayEntry,
    activityGoals: PreferencesRepository.ActivityPreferences,
    nutrientGoals: PreferencesRepository.NutritionPreferences,
    stepsList: List<BarGraphData>,
    energyExpList: List<BarGraphData>,
    activeEnergyWeekList: List<BarGraphData>,
    calorieBalanceWeekList: List<BarGraphData>,
    weightDeltaWeekList: List<BarGraphData>,
    projectedWeightWeekList: List<BarGraphData>,
    proteinWeekList: List<BarGraphData>,
    carbsWeekList: List<BarGraphData>,
    fatWeekList: List<BarGraphData>,
    sugarWeekList: List<BarGraphData>,
    weeklyScoreList: List<DailyScore> = emptyList(),
    substanceWeekEntries: List<FoodDayEntry> = emptyList(),
    context: Context,
) {
    when (section) {
        DashboardSection.SUMMARY_RING -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            ConcentricCircles(outerCircleDiameter, todayActivityData, todayNutrientData, activityGoals, nutrientGoals)
        }
        DashboardSection.TODAY_STATS -> CurrentDayStats(todayActivityData, todayNutrientData, Modifier.fillMaxSize())
        DashboardSection.SUBSTANCE_USAGE -> SubstanceUsageCard(substanceWeekEntries, Modifier.fillMaxSize())
        DashboardSection.WEEKLY_SCORE -> WeeklyScoreCard(weeklyScoreList, Modifier.fillMaxSize())
        DashboardSection.SCORE_FITNESS_TODAY -> DailyScoreCategoryTodayCard(ScoreCategory.FITNESS, weeklyScoreList, Modifier.fillMaxSize())
        DashboardSection.SCORE_DIET_TODAY -> DailyScoreCategoryTodayCard(ScoreCategory.DIET, weeklyScoreList, Modifier.fillMaxSize())
        DashboardSection.SCORE_PRODUCTIVITY_TODAY -> DailyScoreCategoryTodayCard(ScoreCategory.PRODUCTIVITY, weeklyScoreList, Modifier.fillMaxSize())
        DashboardSection.SCORE_PASSION_TODAY -> DailyScoreCategoryTodayCard(ScoreCategory.PASSION, weeklyScoreList, Modifier.fillMaxSize())
        DashboardSection.SCORE_WELLNESS_TODAY -> DailyScoreCategoryTodayCard(ScoreCategory.WELLNESS, weeklyScoreList, Modifier.fillMaxSize())
        DashboardSection.SCORE_FITNESS_WEEK -> DailyScoreCategoryWeekCard(ScoreCategory.FITNESS, weeklyScoreList, Modifier.fillMaxSize())
        DashboardSection.SCORE_DIET_WEEK -> DailyScoreCategoryWeekCard(ScoreCategory.DIET, weeklyScoreList, Modifier.fillMaxSize())
        DashboardSection.SCORE_PRODUCTIVITY_WEEK -> DailyScoreCategoryWeekCard(ScoreCategory.PRODUCTIVITY, weeklyScoreList, Modifier.fillMaxSize())
        DashboardSection.SCORE_PASSION_WEEK -> DailyScoreCategoryWeekCard(ScoreCategory.PASSION, weeklyScoreList, Modifier.fillMaxSize())
        DashboardSection.SCORE_WELLNESS_WEEK -> DailyScoreCategoryWeekCard(ScoreCategory.WELLNESS, weeklyScoreList, Modifier.fillMaxSize())
        DashboardSection.STEPS_WEEK -> TappableOverviewCard(stepsList, context, "Steps", "steps", activityGoals.steps, Blue500)
        DashboardSection.ENERGY_WEEK -> TappableOverviewCard(energyExpList, context, "Total expenditure", "Cal", activityGoals.calories, Red200)
        DashboardSection.ACTIVE_ENERGY -> TappableOverviewCard(activeEnergyWeekList, context, "Active energy", "kcal", activityGoals.calories, Color(0xFFFFA24A))
        DashboardSection.CALORIE_BALANCE -> TappableOverviewCard(calorieBalanceWeekList, context, "Calories in - TDEE", "kcal", maxOf(activityGoals.calories, nutrientGoals.calories), Color(0xFF2DD4BF))
        DashboardSection.WEIGHT_DELTA -> TappableOverviewCard(weightDeltaWeekList, context, "Net weight change", "kg", 1L, Color(0xFFA3E635))
        DashboardSection.WEIGHT_PROJECTION -> TappableOverviewCard(projectedWeightWeekList, context, "Projected weight change", "kg", 1L, Color(0xFFE879F9))
        DashboardSection.NUTRIENTS -> NutrientCard(todayNutrientData, modifier = Modifier.fillMaxSize())
        DashboardSection.NUTRIENT_PROTEIN -> TappableOverviewCard(proteinWeekList, context, context.getString(DashboardSection.NUTRIENT_PROTEIN.titleRes), "g", nutrientGoals.proteins, Purple200)
        DashboardSection.NUTRIENT_CARBS -> TappableOverviewCard(carbsWeekList, context, context.getString(DashboardSection.NUTRIENT_CARBS.titleRes), "g", nutrientGoals.carbs, Yellow500)
        DashboardSection.NUTRIENT_FAT -> TappableOverviewCard(fatWeekList, context, context.getString(DashboardSection.NUTRIENT_FAT.titleRes), "g", nutrientGoals.fats, Blue100)
        DashboardSection.NUTRIENT_ADDED_SUGAR -> TappableOverviewCard(sugarWeekList, context, context.getString(DashboardSection.NUTRIENT_ADDED_SUGAR.titleRes), "g", nutrientGoals.addedSugar, Blue500)
    }
}

@Composable
private fun SubstanceUsageCard(entries: List<FoodDayEntry>, modifier: Modifier = Modifier) {
    val points = remember(entries) { weeklySubstancePoints(entries) }
    val today = points.lastOrNull()
    val weekThc = points.sumOf { it.thcMg }
    val weekAlcohol = points.sumOf { it.alcoholMl }
    val usedDays = points.count { it.thcMg > 0.0 || it.alcoholMl > 0.0 }
    val thcColor = Color(0xFF22C55E)
    val alcoholColor = Color(0xFF38BDF8)

    Card(
        elevation = 6.dp,
        backgroundColor = MaterialTheme.colors.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colors.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_substance),
                        contentDescription = null,
                        tint = MaterialTheme.colors.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Substance usage",
                        fontSize = 14.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colors.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = "$usedDays days this week",
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.56f),
                        maxLines = 1,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                SubstanceAmountStat(
                    label = "THC",
                    todayValue = today?.thcMg ?: 0.0,
                    weekValue = weekThc,
                    unit = "mg",
                    color = thcColor,
                )
                SubstanceAmountStat(
                    label = "Alcohol",
                    todayValue = today?.alcoholMl ?: 0.0,
                    weekValue = weekAlcohol,
                    unit = "ml",
                    color = alcoholColor,
                    modifier = Modifier.wrapContentWidth(Alignment.End),
                )
            }

            SubstanceUsageChart(
                points = points,
                thcColor = thcColor,
                alcoholColor = alcoholColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun SubstanceAmountStat(
    label: String,
    todayValue: Double,
    weekValue: Double,
    unit: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontSize = 10.sp,
            color = MaterialTheme.colors.onSurface.copy(alpha = 0.52f),
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = formatSubstanceAmount(todayValue),
                fontSize = 20.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
                color = if (todayValue > 0.0) color else MaterialTheme.colors.onSurface.copy(alpha = 0.35f),
            )
            Text(
                text = " $unit",
                fontSize = 10.sp,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.48f),
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
        Text(
            text = "7d ${formatSubstanceAmount(weekValue)} $unit",
            fontSize = 10.sp,
            color = MaterialTheme.colors.onSurface.copy(alpha = 0.5f),
            maxLines = 1,
        )
    }
}

@Composable
private fun SubstanceUsageChart(
    points: List<SubstanceDayUsage>,
    thcColor: Color,
    alcoholColor: Color,
    modifier: Modifier = Modifier,
) {
    val dayFmt = remember { SimpleDateFormat("EEE", Locale.getDefault()) }
    val maxThc = maxOf(points.maxOfOrNull { it.thcMg } ?: 0.0, 1.0)
    val maxAlcohol = maxOf(points.maxOfOrNull { it.alcoholMl } ?: 0.0, 1.0)
    val placeholderColor = MaterialTheme.colors.onSurface.copy(alpha = 0.1f)

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        points.forEach { point ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        SubstanceUsageBar(
                            fraction = (point.thcMg / maxThc).toFloat().coerceIn(0f, 1f),
                            color = thcColor,
                            placeholderColor = placeholderColor,
                            modifier = Modifier.weight(1f),
                        )
                        SubstanceUsageBar(
                            fraction = (point.alcoholMl / maxAlcohol).toFloat().coerceIn(0f, 1f),
                            color = alcoholColor,
                            placeholderColor = placeholderColor,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    text = dayFmt.format(Date(point.dateMillis)).take(1),
                    fontSize = 9.sp,
                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.5f),
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun SubstanceUsageBar(
    fraction: Float,
    color: Color,
    placeholderColor: Color,
    modifier: Modifier = Modifier,
) {
    val visibleFraction = if (fraction > 0f) fraction else 0.05f
    Box(
        modifier = modifier
            .fillMaxHeight(visibleFraction)
            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
            .background(if (fraction > 0f) color else placeholderColor),
    )
}

private data class SubstanceDayUsage(
    val dateMillis: Long,
    val thcMg: Double,
    val alcoholMl: Double,
)

private fun weeklySubstancePoints(entries: List<FoodDayEntry>): List<SubstanceDayUsage> {
    val byDay = entries.associateBy { it.day }
    val calendar = Calendar.getInstance(TimeZone.getDefault()).apply {
        timeInMillis = dayStartMillis(System.currentTimeMillis())
        add(Calendar.DAY_OF_YEAR, -6)
    }
    return (0 until 7).map {
        val day = calendar.timeInMillis
        val dayEntry = byDay[day]
        calendar.add(Calendar.DAY_OF_YEAR, 1)
        SubstanceDayUsage(
            dateMillis = day,
            thcMg = dayEntry?.nutrientInfo?.get(NutrientType.Thc) ?: 0.0,
            alcoholMl = dayEntry?.nutrientInfo?.get(NutrientType.Alcohol) ?: 0.0,
        )
    }
}

private fun formatSubstanceAmount(value: Double): String {
    val rounded = if (value < 0.05) 0.0 else value
    val whole = floor(rounded) == rounded || rounded >= 100.0
    val pattern = if (whole) "%.0f" else "%.1f"
    return String.format(Locale.getDefault(), pattern, rounded)
}

@Composable
private fun TappableOverviewCard(data: List<BarGraphData>, context: Context, title: String, unit: String, goal: Long, color: Color) {
    Box(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))) {
        OverViewCard(data = data, context = context, s = title, unit = unit, repo = goal, color = color, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun CurrentDayStats(todayData: DayEntry, todayNutrientData: com.bruhascended.db.food.entities.DayEntry, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            CurrentDayItem("Cal", stringFormatter(todayData.totalCalories.toInt()), painterResource(id = R.drawable.ic_energy_burn), Red200, "Energy Burned")
            CurrentDayItem("", stringFormatter(todayData.totalSteps), painterResource(id = R.drawable.ic_steps), Blue500, "Steps")
            CurrentDayItem("Cal", stringFormatter(todayNutrientData.calories), painterResource(id = R.drawable.ic_consumed), Green200, "Energy Consumed")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            CurrentDayItem("km", stringFormatter(todayData.totalDistance.toFloat()), painterResource(id = R.drawable.ic_distance), MaterialTheme.colors.onSurface, "Distance")
            CurrentDayItem("min", stringFormatter(todayData.totalDuration / 60000f), painterResource(id = R.drawable.ic_duration), MaterialTheme.colors.onSurface, "Duration")
        }
    }
}

private fun stringFormatter(data: Any): String {
    val str = String.format("%.1f", data.toString().toFloat())
    val num = str.toFloat()
    return if (ceil(num) == floor(num)) num.toInt().toString() else str
}

@Composable
internal fun CurrentDayItem(unit: String = "", data: String, painter: Painter, color: Color, description: String) {
    Column(verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(painter = painter, tint = color, contentDescription = description, modifier = Modifier.size(24.dp).padding(bottom = 4.dp))
        Text(text = "$data $unit", color = MaterialTheme.colors.onSurface, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun WeeklyScoreCard(scores: List<DailyScore>, modifier: Modifier = Modifier) {
    val todayScore = remember(scores) { scoreForToday(scores) }
    val displayScore = todayScore ?: scores.lastOrNull()
    val total = displayScore?.totalScore ?: 0
    val color = if (displayScore != null) scoreColor(total) else MaterialTheme.colors.onSurface.copy(alpha = 0.3f)

    Card(
        elevation = 6.dp,
        backgroundColor = MaterialTheme.colors.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Daily Score",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colors.onSurface,
                    )
                    Text(
                        text = when {
                            todayScore != null -> "Today"
                            displayScore != null -> "Latest"
                            else -> "Last 7 days"
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.56f),
                    )
                }
                Text(
                    text = if (displayScore != null) "$total / 100" else "-",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = color,
                )
            }
            if (scores.isNotEmpty()) {
                WeeklyScoreBarChart(
                    scores = scores,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(top = 8.dp),
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No scores this week",
                        fontSize = 12.sp,
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.4f),
                    )
                }
            }
        }
    }
}

@Composable
private fun DailyScoreCategoryTodayCard(
    category: ScoreCategory,
    scores: List<DailyScore>,
    modifier: Modifier = Modifier,
) {
    val todayScore = remember(scores) { scoreForToday(scores) }
    val value = todayScore?.categoryValue(category)
    val points = value?.times(5)
    val progress = (value ?: 0) / 4f

    Card(
        elevation = 6.dp,
        backgroundColor = MaterialTheme.colors.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            ScoreCategoryHeader(category = category, subtitle = "Today")
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = points?.let { "+$it" } ?: "-",
                    fontSize = 32.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (points != null) category.color else MaterialTheme.colors.onSurface.copy(alpha = 0.32f),
                )
                Text(
                    text = " / 20",
                    fontSize = 13.sp,
                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.55f),
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
            Text(
                text = value?.let { category.labelFor(it) } ?: "Not logged",
                fontSize = 12.sp,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.62f),
                maxLines = 1,
            )
            LinearProgressIndicator(
                progress = progress,
                color = category.color,
                backgroundColor = MaterialTheme.colors.onSurface.copy(alpha = 0.08f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(7.dp)),
            )
        }
    }
}

@Composable
private fun DailyScoreCategoryWeekCard(
    category: ScoreCategory,
    scores: List<DailyScore>,
    modifier: Modifier = Modifier,
) {
    val points = remember(scores, category) { weeklyCategoryPoints(scores, category) }
    val loggedValues = points.mapNotNull { it.value }
    val todayPoints = points.lastOrNull()?.value?.times(5)
    val averagePoints = loggedValues
        .takeIf { it.isNotEmpty() }
        ?.map { it * 5 }
        ?.average()
        ?.roundToInt()

    Card(
        elevation = 6.dp,
        backgroundColor = MaterialTheme.colors.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            ScoreCategoryHeader(category = category, subtitle = "Last 7 days")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                ScoreSmallStat(label = "Today", value = todayPoints?.toString() ?: "-", color = category.color)
                ScoreSmallStat(label = "Avg", value = averagePoints?.toString() ?: "-", color = MaterialTheme.colors.onSurface)
            }
            CategoryScoreBarChart(
                points = points,
                color = category.color,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun ScoreCategoryHeader(category: ScoreCategory, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(category.color.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(category.iconRes),
                contentDescription = null,
                tint = category.color,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = category.displayName,
                fontSize = 14.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colors.onSurface,
                maxLines = 1,
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.56f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ScoreSmallStat(label: String, value: String, color: Color) {
    Column {
        Text(
            text = label,
            fontSize = 10.sp,
            color = MaterialTheme.colors.onSurface.copy(alpha = 0.52f),
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                fontSize = 18.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
                color = color,
            )
            Text(
                text = if (value == "-") "" else " pts",
                fontSize = 10.sp,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.48f),
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
    }
}

@Composable
private fun CategoryScoreBarChart(
    points: List<CategoryScorePoint>,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val dayFmt = remember { SimpleDateFormat("EEE", Locale.getDefault()) }
    val placeholderColor = MaterialTheme.colors.onSurface.copy(alpha = 0.1f)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        points.forEach { point ->
            val rawValue = point.value?.coerceIn(0, 4)
            val fraction = ((rawValue ?: 0) / 4f).takeIf { it > 0f } ?: 0.05f
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(fraction)
                            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                            .background(if (rawValue != null) color else placeholderColor),
                    )
                }
                Text(
                    text = dayFmt.format(Date(point.dateMillis)).take(1),
                    fontSize = 9.sp,
                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.5f),
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

private data class CategoryScorePoint(
    val dateMillis: Long,
    val value: Int?,
)

private fun scoreForToday(scores: List<DailyScore>): DailyScore? {
    val todayStart = DailyScore.dayStartMillis(System.currentTimeMillis())
    return scores.firstOrNull { DailyScore.dayStartMillis(it.dateMillis) == todayStart }
}

private fun weeklyCategoryPoints(
    scores: List<DailyScore>,
    category: ScoreCategory,
): List<CategoryScorePoint> {
    val byDay = scores.associateBy { DailyScore.dayStartMillis(it.dateMillis) }
    val calendar = Calendar.getInstance(TimeZone.getDefault()).apply {
        timeInMillis = DailyScore.dayStartMillis(System.currentTimeMillis())
        add(Calendar.DAY_OF_YEAR, -6)
    }
    return (0 until 7).map {
        val day = calendar.timeInMillis
        val score = byDay[day]
        calendar.add(Calendar.DAY_OF_YEAR, 1)
        CategoryScorePoint(day, score?.categoryValue(category))
    }
}
