package com.bruhascended.fitapp.ui.dashboard

import androidx.annotation.DrawableRes
import com.bruhascended.fitapp.R

@DrawableRes
fun DashboardSection.listPreviewIcon(): Int =
    when (this) {
        DashboardSection.SUMMARY_RING -> R.drawable.ic_dashboard
        DashboardSection.TODAY_STATS -> R.drawable.ic_journal
        DashboardSection.SUBSTANCE_USAGE -> R.drawable.ic_substance
        DashboardSection.WEEKLY_SCORE -> R.drawable.ic_score
        DashboardSection.SCORE_FITNESS_TODAY,
        DashboardSection.SCORE_FITNESS_WEEK,
            -> R.drawable.ic_lucide_dumbbell
        DashboardSection.SCORE_DIET_TODAY,
        DashboardSection.SCORE_DIET_WEEK,
            -> R.drawable.ic_lucide_salad
        DashboardSection.SCORE_PRODUCTIVITY_TODAY,
        DashboardSection.SCORE_PRODUCTIVITY_WEEK,
            -> R.drawable.ic_lucide_briefcase
        DashboardSection.SCORE_PASSION_TODAY,
        DashboardSection.SCORE_PASSION_WEEK,
            -> R.drawable.ic_lucide_flame
        DashboardSection.SCORE_WELLNESS_TODAY,
        DashboardSection.SCORE_WELLNESS_WEEK,
            -> R.drawable.ic_lucide_sparkles
        DashboardSection.STEPS_WEEK -> R.drawable.ic_steps
        DashboardSection.ENERGY_WEEK -> R.drawable.ic_energy_burn
        DashboardSection.ACTIVE_ENERGY -> R.drawable.ic_workout
        DashboardSection.CALORIE_BALANCE -> R.drawable.ic_trending_down
        DashboardSection.WEIGHT_DELTA,
        DashboardSection.WEIGHT_PROJECTION,
            -> R.drawable.ic_monitor_weight
        DashboardSection.NUTRIENTS -> R.drawable.ic_consumed
        DashboardSection.NUTRIENT_PROTEIN,
        DashboardSection.NUTRIENT_CARBS,
        DashboardSection.NUTRIENT_FAT,
        DashboardSection.NUTRIENT_ADDED_SUGAR,
            -> R.drawable.ic_consumed
    }
