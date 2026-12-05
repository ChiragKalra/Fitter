package com.bruhascended.fitapp.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * The one way anything else in the app asks the Coach widget to redraw, and the widget's hourly
 * refresh.
 *
 * `updatePeriodMillis` is 0: the platform's 30-minute floor can't be steered and wakes the app
 * even with no widget placed. Instead, [CoachWidgetRefreshWorker] runs hourly while a widget
 * exists, and MainActivity, the Coach tab and the reminder receiver redraw after each read.
 *
 * Every entry point is safe to call when no widget has been placed.
 */
object CoachWidgetUpdater {

    private const val TAG = "CoachWidgetUpdater"

    private const val WORK_PERIODIC = "coach-widget-refresh"

    fun hasWidgets(context: Context): Boolean = runCatching {
        AppWidgetManager.getInstance(context).getAppWidgetIds(provider(context)).isNotEmpty()
    }.getOrDefault(false)

    /** Whether the launcher can drop the widget onto the home screen from inside the app. */
    fun canPin(context: Context): Boolean = runCatching {
        AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported
    }.getOrDefault(false)

    /** Opens the launcher's "add widget" confirmation. False when the launcher refused. */
    fun requestPin(context: Context): Boolean = runCatching {
        AppWidgetManager.getInstance(context).requestPinAppWidget(provider(context), null, null)
    }.onFailure { Log.w(TAG, "Could not ask the launcher to pin the Coach widget", it) }
        .getOrDefault(false)

    /** Idempotent: keeps an already scheduled run where it is. */
    fun ensurePeriodic(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<CoachWidgetRefreshWorker>(1, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                    .build(),
            )
        }.onFailure { Log.w(TAG, "Could not schedule the Coach widget refresh", it) }
    }

    fun cancelPeriodic(context: Context) {
        runCatching { WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_PERIODIC) }
    }

    private fun provider(context: Context) =
        ComponentName(context.applicationContext, CoachStreakWidgetReceiver::class.java)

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
            Log.w(TAG, "Could not refresh the Coach widget", e)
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
        val component = provider(app)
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
