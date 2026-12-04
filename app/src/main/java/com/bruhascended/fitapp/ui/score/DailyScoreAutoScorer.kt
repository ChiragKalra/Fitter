package com.bruhascended.fitapp.ui.score

import android.app.AppOpsManager
import android.app.Application
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import com.bruhascended.api.BuildConfig
import com.bruhascended.api.gemini.GeminiGroundingClient
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.fitapp.repository.ActivityEntryRepository
import com.bruhascended.fitapp.repository.FoodEntryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private const val ONE_DAY_MILLIS = 24 * 60 * 60 * 1000L

enum class ScoreEstimateSource {
    AI,
    LOCAL,
}

data class ScoreEstimate(
    val category: ScoreCategory,
    val value: Int,
    val reason: String,
    val source: ScoreEstimateSource,
)

data class DailyScoreAutomationResult(
    val estimates: Map<ScoreCategory, ScoreEstimate>,
    val foodSummary: String,
    val activitySummary: String,
    val usageSummary: String,
    val usageAccessGranted: Boolean,
    val aiError: String? = null,
)

class DailyScoreAutoScorer(
    private val app: Application,
) {
    private val foodRepo = FoodEntryRepository(app)
    private val activityRepo = ActivityEntryRepository(app)

    suspend fun scoreDay(dateMillis: Long): DailyScoreAutomationResult =
        withContext(Dispatchers.IO) {
            val start = DailyScore.dayStartMillis(dateMillis)
            val end = start + ONE_DAY_MILLIS
            val startDate = Date(start)
            val endDate = Date(end)

            val foodDay = foodRepo.loadFoodDayEntriesRangeSync(startDate, endDate)
                .firstOrNull { DailyScore.dayStartMillis(it.day) == start }
            val foodEntries = foodRepo.loadAllFoodEntriesSync()
                .filter { it.entry.timeInMillis in start until end }
                .sortedBy { it.entry.timeInMillis }
            val activityDay = activityRepo.loadRangeDayEntriesSync(startDate, endDate)
                .firstOrNull { DailyScore.dayStartMillis(it.startTime) == start }
            val activityEntries = activityRepo.loadActivityEntriesRangeSync(startDate, endDate)
                .filter { it.startTime in start until end }
                .filterNot { it.activity.isSystemEnergyBreakdown }
                .sortedBy { it.startTime }
            val usage = loadPhoneUsage(start, end)

            val local = localEstimates(foodDay, foodEntries.size, activityDay, activityEntries.size, usage)
            val aiAttempt = if (BuildConfig.GEMINI_API_KEY.isNotBlank()) {
                runCatching {
                    requestAiEstimates(
                        foodSummary = foodSummary(foodDay, foodEntries.size),
                        activitySummary = activitySummary(activityDay, activityEntries.size),
                        usageSummary = usage.summaryText,
                        foodContext = foodContextJson(foodDay, foodEntries.size),
                        activityContext = activityContextJson(activityDay, activityEntries.size),
                        usageContext = usage.toJson(),
                    )
                }
            } else {
                Result.failure(IllegalStateException("No Gemini API key configured"))
            }

            val aiEstimates = aiAttempt.getOrNull().orEmpty()
            val merged = AUTOMATED_CATEGORIES.associateWith { category ->
                aiEstimates[category] ?: local.getValue(category)
            }

            DailyScoreAutomationResult(
                estimates = merged,
                foodSummary = foodSummary(foodDay, foodEntries.size),
                activitySummary = activitySummary(activityDay, activityEntries.size),
                usageSummary = usage.summaryText,
                usageAccessGranted = usage.hasAccess,
                aiError = aiAttempt.exceptionOrNull()?.message
                    ?.takeIf { BuildConfig.GEMINI_API_KEY.isNotBlank() },
            )
        }

    fun hasUsageAccess(): Boolean {
        val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            app.packageName,
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun requestAiEstimates(
        foodSummary: String,
        activitySummary: String,
        usageSummary: String,
        foodContext: JSONObject,
        activityContext: JSONObject,
        usageContext: JSONObject,
    ): Map<ScoreCategory, ScoreEstimate> {
        val context = JSONObject()
            .put("food_summary", foodSummary)
            .put("activity_summary", activitySummary)
            .put("phone_usage_summary", usageSummary)
            .put("food", foodContext)
            .put("activity", activityContext)
            .put("phone_usage", usageContext)

        val prompt = """
            You score one day of a personal habit tracker.

            Categories:
            - fitness: based on activity, steps, exercise minutes, active calories, distance, workouts.
            - diet: based on logged food intake, calories, protein, carbs, fat, added sugar, and whether food was logged.
            - productivity: based on phone usage patterns and the apps used that day.

            Use 0..4 only:
            0 = no evidence or clearly poor day
            1 = weak
            2 = okay
            3 = strong
            4 = excellent

            Passion and wellness are manual and must not be scored.

            Make exactly one combined decision for all three automated sections.
            Do not split this into separate category decisions or omit any automated section.

            Return ONLY valid JSON with this exact shape:
            {
              "fitness": {"score": 0, "reason": "short reason"},
              "diet": {"score": 0, "reason": "short reason"},
              "productivity": {"score": 0, "reason": "short reason"}
            }

            Context:
            ${context}
        """.trimIndent()

        val response = GeminiGroundingClient.generateTextWithoutGoogleSearch(
            apiKey = BuildConfig.GEMINI_API_KEY,
            model = GeminiGroundingClient.DEFAULT_GROUNDING_MODEL,
            textPrompt = prompt,
            maxRetries = 0,
        )
        return parseAiEstimates(response)
    }

    private fun parseAiEstimates(response: String): Map<ScoreCategory, ScoreEstimate> {
        val json = response.substringAfter('{', "")
            .substringBeforeLast('}', "")
            .takeIf { it.isNotBlank() }
            ?.let { "{$it}" }
            ?: response
        val root = JSONObject(json)
        return mapOf(
            "fitness" to ScoreCategory.FITNESS,
            "diet" to ScoreCategory.DIET,
            "productivity" to ScoreCategory.PRODUCTIVITY,
        ).mapNotNull { (key, category) ->
            val obj = root.optJSONObject(key) ?: return@mapNotNull null
            val score = obj.optInt("score", -1)
            if (score !in 0..4) return@mapNotNull null
            category to ScoreEstimate(
                category = category,
                value = score,
                reason = obj.optString("reason", "AI estimate").take(180),
                source = ScoreEstimateSource.AI,
            )
        }.toMap()
    }

    private fun localEstimates(
        foodDay: com.bruhascended.db.food.entities.DayEntry?,
        foodEntryCount: Int,
        activityDay: com.bruhascended.db.activity.entities.DayEntry?,
        activityEntryCount: Int,
        usage: PhoneUsageSummary,
    ): Map<ScoreCategory, ScoreEstimate> =
        mapOf(
            ScoreCategory.FITNESS to localFitness(activityDay, activityEntryCount),
            ScoreCategory.DIET to localDiet(foodDay, foodEntryCount),
            ScoreCategory.PRODUCTIVITY to localProductivity(usage),
        )

    private fun localFitness(
        activityDay: com.bruhascended.db.activity.entities.DayEntry?,
        activityEntryCount: Int,
    ): ScoreEstimate {
        val steps = activityDay?.totalSteps ?: 0
        val activeMinutes = ((activityDay?.totalDuration ?: 0L) / 60_000L).toInt()
        val calories = activityDay?.totalCalories ?: 0f
        val value = when {
            steps >= 10_000 || activeMinutes >= 60 || calories >= 600f -> 4
            steps >= 7_500 || activeMinutes >= 45 || calories >= 400f -> 3
            steps >= 5_000 || activeMinutes >= 25 || calories >= 250f -> 2
            steps >= 2_000 || activeMinutes >= 10 || calories >= 100f -> 1
            else -> 0
        }
        return ScoreEstimate(
            category = ScoreCategory.FITNESS,
            value = value,
            reason = if (activityEntryCount > 0) {
                "$steps steps, $activeMinutes active min, ${calories.roundToInt()} kcal activity"
            } else {
                "No meaningful activity logged for this day"
            },
            source = ScoreEstimateSource.LOCAL,
        )
    }

    private fun localDiet(
        foodDay: com.bruhascended.db.food.entities.DayEntry?,
        foodEntryCount: Int,
    ): ScoreEstimate {
        val calories = foodDay?.calories ?: 0
        val protein = foodDay?.nutrientInfo?.get(NutrientType.Protein) ?: 0.0
        val addedSugar = foodDay?.nutrientInfo?.get(NutrientType.AddedSugar) ?: 0.0
        var value = when {
            foodEntryCount == 0 || calories <= 0 -> 0
            calories in 1..1199 -> 1
            calories in 1200..3400 -> 2
            else -> 1
        }
        if (protein >= 60.0) value += 1
        if (addedSugar <= 50.0 && foodEntryCount > 0) value += 1
        if (addedSugar > 90.0) value -= 1
        return ScoreEstimate(
            category = ScoreCategory.DIET,
            value = value.coerceIn(0, 4),
            reason = if (foodEntryCount > 0) {
                "$calories Cal, ${protein.roundToInt()}g protein, ${addedSugar.roundToInt()}g added sugar"
            } else {
                "No food logged for this day"
            },
            source = ScoreEstimateSource.LOCAL,
        )
    }

    private fun localProductivity(usage: PhoneUsageSummary): ScoreEstimate {
        if (!usage.hasAccess) {
            return ScoreEstimate(
                category = ScoreCategory.PRODUCTIVITY,
                value = 0,
                reason = "Usage access is off, so app patterns cannot be checked",
                source = ScoreEstimateSource.LOCAL,
            )
        }
        val total = usage.totalTimeMillis.takeIf { it > 0L } ?: return ScoreEstimate(
            category = ScoreCategory.PRODUCTIVITY,
            value = 2,
            reason = "Very little phone usage recorded",
            source = ScoreEstimateSource.LOCAL,
        )
        val productive = usage.apps.filter { it.isProductive() }.sumOf { it.timeMillis }
        val distracting = usage.apps.filter { it.isDistracting() }.sumOf { it.timeMillis }
        val productiveShare = productive.toFloat() / total
        val distractingShare = distracting.toFloat() / total
        val value = when {
            distractingShare >= 0.65f -> 0
            distractingShare >= 0.45f -> 1
            productiveShare >= 0.45f && distractingShare <= 0.25f -> 4
            productiveShare >= 0.30f && distractingShare <= 0.35f -> 3
            else -> 2
        }
        return ScoreEstimate(
            category = ScoreCategory.PRODUCTIVITY,
            value = value,
            reason = "${formatMinutes(total)} screen time; top apps: ${usage.topAppsLabel()}",
            source = ScoreEstimateSource.LOCAL,
        )
    }

    private fun loadPhoneUsage(start: Long, end: Long): PhoneUsageSummary {
        if (!hasUsageAccess()) {
            return PhoneUsageSummary(
                hasAccess = false,
                totalTimeMillis = 0L,
                apps = emptyList(),
                summaryText = "Usage access is off. Open Usage Access settings to score productivity from app patterns.",
            )
        }
        val manager = app.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val aggregate = manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)
            .orEmpty()
            .filter { it.packageName != app.packageName && it.totalTimeInForeground > 0L }
            .groupBy { it.packageName }
            .map { (packageName, stats) ->
                UsageAppSummary(
                    packageName = packageName,
                    label = appLabel(packageName),
                    timeMillis = stats.sumOf { it.totalTimeInForeground },
                )
            }
            .sortedByDescending { it.timeMillis }
        val total = aggregate.sumOf { it.timeMillis }
        val top = aggregate.take(8)
        return PhoneUsageSummary(
            hasAccess = true,
            totalTimeMillis = total,
            apps = top,
            summaryText = if (total > 0L) {
                "${formatMinutes(total)} screen time. Top apps: ${top.joinToString { "${it.label} ${formatMinutes(it.timeMillis)}" }}"
            } else {
                "No app foreground usage recorded for this day."
            },
        )
    }

    private fun appLabel(packageName: String): String =
        runCatching {
            val info = app.packageManager.getApplicationInfo(packageName, 0)
            app.packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(packageName)

    private fun foodSummary(
        foodDay: com.bruhascended.db.food.entities.DayEntry?,
        foodEntryCount: Int,
    ): String {
        if (foodEntryCount == 0 || foodDay == null) return "No food logged for this day."
        val protein = foodDay.nutrientInfo[NutrientType.Protein]?.roundToInt() ?: 0
        val carbs = foodDay.nutrientInfo[NutrientType.Carbs]?.roundToInt() ?: 0
        val fat = foodDay.nutrientInfo[NutrientType.Fat]?.roundToInt() ?: 0
        val sugar = foodDay.nutrientInfo[NutrientType.AddedSugar]?.roundToInt() ?: 0
        return "${foodDay.calories} Cal across $foodEntryCount entries; ${protein}g protein, ${carbs}g carbs, ${fat}g fat, ${sugar}g added sugar."
    }

    private fun activitySummary(
        activityDay: com.bruhascended.db.activity.entities.DayEntry?,
        activityEntryCount: Int,
    ): String {
        if (activityDay == null) return "No activity logged for this day."
        val minutes = activityDay.totalDuration / 60_000L
        return "${activityDay.totalSteps} steps, ${activityDay.totalCalories.roundToInt()} Cal, $minutes active min, $activityEntryCount sessions."
    }

    private fun foodContextJson(
        foodDay: com.bruhascended.db.food.entities.DayEntry?,
        foodEntryCount: Int,
    ): JSONObject =
        JSONObject()
            .put("entries", foodEntryCount)
            .put("calories", foodDay?.calories ?: 0)
            .put("protein_g", foodDay?.nutrientInfo?.get(NutrientType.Protein) ?: 0.0)
            .put("carbs_g", foodDay?.nutrientInfo?.get(NutrientType.Carbs) ?: 0.0)
            .put("fat_g", foodDay?.nutrientInfo?.get(NutrientType.Fat) ?: 0.0)
            .put("added_sugar_g", foodDay?.nutrientInfo?.get(NutrientType.AddedSugar) ?: 0.0)

    private fun activityContextJson(
        activityDay: com.bruhascended.db.activity.entities.DayEntry?,
        activityEntryCount: Int,
    ): JSONObject =
        JSONObject()
            .put("sessions", activityEntryCount)
            .put("steps", activityDay?.totalSteps ?: 0)
            .put("total_calories", activityDay?.totalCalories ?: 0f)
            .put("duration_minutes", (activityDay?.totalDuration ?: 0L) / 60_000L)
            .put("distance_km", activityDay?.totalDistance ?: 0.0)

    private data class PhoneUsageSummary(
        val hasAccess: Boolean,
        val totalTimeMillis: Long,
        val apps: List<UsageAppSummary>,
        val summaryText: String,
    ) {
        fun toJson(): JSONObject =
            JSONObject()
                .put("has_usage_access", hasAccess)
                .put("total_minutes", totalTimeMillis / 60_000L)
                .put(
                    "top_apps",
                    JSONArray().apply {
                        apps.forEach { app ->
                            put(
                                JSONObject()
                                    .put("label", app.label)
                                    .put("package", app.packageName)
                                    .put("minutes", app.timeMillis / 60_000L)
                            )
                        }
                    },
                )

        fun topAppsLabel(): String =
            apps.take(3).joinToString { it.label }.ifBlank { "none" }
    }

    private data class UsageAppSummary(
        val packageName: String,
        val label: String,
        val timeMillis: Long,
    ) {
        private val searchable: String
            get() = "${label.lowercase(Locale.US)} ${packageName.lowercase(Locale.US)}"

        fun isProductive(): Boolean =
            PRODUCTIVE_APP_TERMS.any { searchable.contains(it) }

        fun isDistracting(): Boolean =
            DISTRACTING_APP_TERMS.any { searchable.contains(it) }
    }

    private fun formatMinutes(millis: Long): String {
        val minutes = millis / 60_000L
        val hours = minutes / 60
        val remainder = minutes % 60
        return if (hours > 0) "${hours}h ${remainder}m" else "${minutes}m"
    }

    companion object {
        private val AUTOMATED_CATEGORIES = listOf(
            ScoreCategory.FITNESS,
            ScoreCategory.DIET,
            ScoreCategory.PRODUCTIVITY,
        )

        private val PRODUCTIVE_APP_TERMS = listOf(
            "calendar", "gmail", "mail", "docs", "sheets", "slides", "drive", "notion",
            "slack", "teams", "zoom", "meet", "classroom", "coursera", "udemy", "studio",
            "code", "notes", "tasks", "keep",
        )
        private val DISTRACTING_APP_TERMS = listOf(
            "instagram", "tiktok", "youtube", "shorts", "facebook", "snapchat", "reddit",
            "twitter", "x ", "netflix", "prime video", "hotstar", "game", "games",
            "discord", "telegram",
        )
    }
}
