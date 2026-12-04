package com.bruhascended.fitapp.reminders

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.bruhascended.fitapp.R

/**
 * The Coach's one notification channel: the quiet behind-pace check.
 *
 * Recreated on every post rather than cached behind a flag, matching [MealReminderChannels], so a
 * channel the user deleted in system settings comes back instead of the notice silently dropping.
 */
internal object CoachNotificationChannels {

    const val COACH_NUDGE_CHANNEL_ID = "coach_nudge"

    /** The retired daily streak's alarm-volume channel; removed so it no longer shows in settings. */
    private const val LEGACY_ALARM_CHANNEL_ID = "coach_alarm"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.deleteNotificationChannel(LEGACY_ALARM_CHANNEL_ID)
        manager.createNotificationChannel(
            NotificationChannel(
                COACH_NUDGE_CHANNEL_ID,
                context.getString(R.string.coach_nudge_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.coach_nudge_channel_description)
            }
        )
    }
}
