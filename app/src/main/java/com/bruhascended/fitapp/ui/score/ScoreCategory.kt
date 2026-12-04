package com.bruhascended.fitapp.ui.score

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.ui.theme.Cyan500
import com.bruhascended.fitapp.ui.theme.Green500
import com.bruhascended.fitapp.ui.theme.Pink500
import com.bruhascended.fitapp.ui.theme.Red500
import com.bruhascended.fitapp.ui.theme.Yellow500

enum class ScoreCategory(
    val displayName: String,
    @DrawableRes val iconRes: Int,
    val color: Color,
    val levelLabels: List<String>,
) {
    FITNESS(
        displayName = "Fitness",
        iconRes = R.drawable.ic_lucide_dumbbell,
        color = Green500,
        levelLabels = listOf("Sedentary", "Light", "Active", "Strong", "Peak"),
    ),
    DIET(
        displayName = "Diet",
        iconRes = R.drawable.ic_lucide_salad,
        color = Cyan500,
        levelLabels = listOf("Poor", "Fair", "Good", "Great", "Optimal"),
    ),
    PRODUCTIVITY(
        displayName = "Productivity",
        iconRes = R.drawable.ic_lucide_briefcase,
        color = Pink500,
        levelLabels = listOf("Idle", "Minimal", "Moderate", "Focused", "Flow"),
    ),
    PASSION(
        displayName = "Passion",
        iconRes = R.drawable.ic_lucide_flame,
        color = Red500,
        levelLabels = listOf("Drained", "Low", "Engaged", "Inspired", "On Fire"),
    ),
    WELLNESS(
        displayName = "Wellness",
        iconRes = R.drawable.ic_lucide_sparkles,
        color = Yellow500,
        levelLabels = listOf("Rough", "Tired", "Okay", "Calm", "Ascended"),
    ),
    ;

    fun labelFor(score: Int): String = levelLabels.getOrElse(score) { "?" }
}

/** Returns a color representing the total score tier. */
fun scoreColor(total: Int): Color = when {
    total >= 80 -> Green500
    total >= 60 -> Cyan500
    total >= 40 -> Yellow500
    else -> Red500
}

/** Helper to get a category's raw value (0-4) from a DailyScore. */
fun DailyScore.categoryValue(cat: ScoreCategory): Int = when (cat) {
    ScoreCategory.FITNESS -> fitness
    ScoreCategory.DIET -> diet
    ScoreCategory.PRODUCTIVITY -> productivity
    ScoreCategory.PASSION -> passion
    ScoreCategory.WELLNESS -> wellness
}
