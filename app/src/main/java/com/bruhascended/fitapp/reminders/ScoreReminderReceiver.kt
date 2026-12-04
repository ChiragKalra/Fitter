package com.bruhascended.fitapp.reminders

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.ui.score.LogScoreActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal class ScoreReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ScoreReminderScheduler.ACTION_SCORE_ALARM) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (ScoreReminderScheduler.hasScoreLoggedToday(context.applicationContext)) {
                    Log.i("ScoreReminderReceiver", "Score already logged today; skipping notification")
                    ScoreReminderScheduler.rescheduleAll(context.applicationContext)
                    return@launch
                }

                MealReminderChannels.ensureScoreChannel(context)
                showNotification(context)
                ScoreReminderScheduler.rescheduleAll(context.applicationContext)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun showNotification(context: Context) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val tapIntent = Intent(context, LogScoreActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val tapPending = PendingIntent.getActivity(context, 7_800, tapIntent, flags)

        val notification = NotificationCompat.Builder(context, MealReminderChannels.SCORE_REMINDERS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_score)
            .setContentTitle(context.getString(R.string.score_reminder_notify_title))
            .setContentText(context.getString(R.string.score_reminder_notify_text))
            .setStyle(NotificationCompat.BigTextStyle()
                .bigText(context.getString(R.string.score_reminder_notify_text)))
            .setContentIntent(tapPending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(7_800, notification)
        } catch (e: SecurityException) {
            Log.w("ScoreReminderReceiver", "Notification permission not granted", e)
        }
    }
}
