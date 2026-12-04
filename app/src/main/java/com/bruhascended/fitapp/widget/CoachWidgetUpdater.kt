package com.bruhascended.fitapp.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CancellationException

/**
 * The one way anything else in the app asks the streak widget to redraw.
 *
 * There is no background sync and `updatePeriodMillis` is 0, so the widget is only ever as fresh
 * as the last thing that called in here. The intended callers are MainActivity (on resume and
 * after a successful Health Connect refresh) and the Coach reminder receiver (after each alert
 * fires, and on the midnight date rollover).
 *
 * Both entry points are safe to call when no widget has been placed — they are no-ops then.
 */
object CoachWidgetUpdater {

    private const val TAG = "CoachWidgetUpdater"

    /**
     * Redraws every placed instance. Suspending, because the redraw re-reads Room.
     *
     * Failures are swallowed: a widget that could not repaint must never take down the caller's
     * sync, and the stale face already says how old it is.
     */
    suspend fun refresh(context: Context) {
        try {
            CoachStreakWidget().updateAll(context.applicationContext)
        } catch (e: CancellationException) {
            // Cancellation is the caller going away, not a widget failure. Rethrow it, or the
            // enclosing scope never learns it was cancelled.
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not refresh the Coach streak widget", e)
        }
    }

    /**
     * Fire-and-forget variant for callers with no coroutine scope, such as a BroadcastReceiver
     * that is about to return.
     *
     * Broadcasts APPWIDGET_UPDATE to our own receiver rather than launching a detached coroutine,
     * so the work happens inside the system's own widget-update path with no scope to leak.
     */
    fun requestRefresh(context: Context) {
        val app = context.applicationContext
        val component = ComponentName(app, CoachStreakWidgetReceiver::class.java)
        val ids = runCatching {
            AppWidgetManager.getInstance(app).getAppWidgetIds(component)
        }.getOrNull() ?: return
        if (ids.isEmpty()) return

        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
            this.component = component
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
        }
        runCatching { app.sendBroadcast(intent) }
            .onFailure { Log.w(TAG, "Could not broadcast a Coach widget update", it) }
    }
}
