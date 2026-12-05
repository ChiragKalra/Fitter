package com.bruhascended.fitapp.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 * Manifest entry point for [CoachStreakWidget].
 *
 * `updatePeriodMillis` is 0 in `res/xml/coach_streak_widget_info.xml`; freshness comes from
 * [CoachWidgetRefreshWorker], which lives exactly as long as a widget does. [onUpdate] runs when a
 * widget is placed, after boot and after an app update, so it is where the hourly run is ensured.
 */
class CoachStreakWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CoachStreakWidget()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        CoachWidgetUpdater.ensurePeriodic(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        CoachWidgetUpdater.cancelPeriodic(context)
    }
}
