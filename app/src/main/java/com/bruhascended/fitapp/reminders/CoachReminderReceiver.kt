package com.bruhascended.fitapp.reminders

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.health.connect.client.HealthConnectClient
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.cloud.CloudSync
import com.bruhascended.fitapp.coach.CoachFormat
import com.bruhascended.fitapp.coach.WeeklyCoach
import com.bruhascended.fitapp.repository.coachRepository
import com.bruhascended.fitapp.ui.main.MainActivity
import com.bruhascended.fitapp.widget.CoachWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Thursday and Saturday evening: notifies only if a weekly minimum is behind an even pace.
 *
 * Re-reads Health Connect first when background reads are allowed, so a workout finished minutes
 * ago counts; otherwise it judges from the last stored week. Health Connect being unreadable is
 * never a reason to notify.
 */
internal class CoachReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != CoachReminderScheduler.ACTION_COACH_CHECK) return
        val app = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = app.coachRepository()
                if (!repo.isEnabledBlocking()) return@launch
                refreshQuietly(app)
                if (repo.lastEvaluatedBlocking() <= 0L) {
                    Log.i(TAG, "Health Connect never read; nothing to judge")
                    return@launch
                }
                val week = repo.snapshotBlocking().currentWeek
                val behind = WeeklyCoach.behindPace(week)
                if (behind.isEmpty()) {
                    Log.i(TAG, "On pace; no notice")
                    CoachReminderScheduler.dismissNotification(app)
                    return@launch
                }
                val left = behind.joinToString(" · ") {
                    app.getString(
                        R.string.coach_nudge_part,
                        CoachFormat.bucketInline(app, it.bucket),
                        CoachFormat.duration(app, it.remainingMillis),
                    )
                }
                val days = app.resources.getQuantityString(R.plurals.coach_days_left, week.daysLeft, week.daysLeft)
                show(app, app.getString(R.string.coach_nudge_text, left, days))
            } catch (e: Exception) {
                Log.e(TAG, "Coach check failed", e)
            } finally {
                // Always schedule the next check, even after a failure, or the chain stops here.
                runCatching { CoachReminderScheduler.rescheduleAll(app) }
                runCatching { CoachWidgetUpdater.requestRefresh(app) }
                pendingResult.finish()
            }
        }
    }

    /** Best effort: a background read may simply not be permitted. */
    private suspend fun refreshQuietly(context: Context) {
        if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) return
        try {
            context.coachRepository().refreshFromHealthConnect(HealthConnectClient.getOrCreate(context))
                ?.let { CloudSync.requestSync(context) }
        } catch (e: Exception) {
            Log.i(TAG, "Background Health Connect read unavailable; using the stored week", e)
        }
    }

    private fun show(context: Context, text: String) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        CoachNotificationChannels.ensureChannels(context)
        val open = PendingIntent.getActivity(
            context,
            CoachReminderScheduler.REQUEST_CODE_CHECK_CONTENT,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_COACH, true)
            },
            CoachReminderScheduler.immutableFlags(),
        )
        val notification = NotificationCompat.Builder(context, CoachNotificationChannels.COACH_NUDGE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_coach)
            .setContentTitle(context.getString(R.string.coach_nudge_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(CoachReminderScheduler.NOTIFICATION_ID_CHECK, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification permission not granted", e)
        }
    }

    private companion object {
        const val TAG = "CoachReminderReceiver"
    }
}
