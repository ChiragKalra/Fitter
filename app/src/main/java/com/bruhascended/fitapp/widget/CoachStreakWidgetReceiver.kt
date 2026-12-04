package com.bruhascended.fitapp.widget

import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 * Manifest entry point for [CoachStreakWidget].
 *
 * Nothing is overridden. `updatePeriodMillis` is 0 in `res/xml/coach_streak_widget_info.xml`, so
 * the platform never ticks this on its own — every refresh is driven deliberately through
 * [CoachWidgetUpdater], which is both cheaper overnight and far faster than the 30-minute
 * platform floor when a workout has just landed.
 */
class CoachStreakWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CoachStreakWidget()
}
