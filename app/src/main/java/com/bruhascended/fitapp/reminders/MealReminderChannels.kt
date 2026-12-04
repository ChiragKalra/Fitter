package com.bruhascended.fitapp.reminders

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.bruhascended.fitapp.R

internal object MealReminderChannels {
    const val MEAL_REMINDERS_CHANNEL_ID = "meal_logging_reminders"
    const val WEIGHT_REMINDERS_CHANNEL_ID = "weight_logging_reminders"
    const val SCORE_REMINDERS_CHANNEL_ID = "score_logging_reminders"
    const val ROUTINES_CHANNEL_ID = "auto_routines"

    // Deliberately not cached behind a "created once" flag: MealReminderReceiver and
    // AutoRoutineReceiver call this immediately before posting, so that a channel the user
    // deleted in system settings is restored rather than the notification being dropped.
    // The cost is now off the main thread anyway — see MainActivity.rescheduleReminders.
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val mealChannel = NotificationChannel(
            MEAL_REMINDERS_CHANNEL_ID,
            context.getString(R.string.meal_reminders_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.meal_reminders_channel_description)
        }
        val weightChannel = NotificationChannel(
            WEIGHT_REMINDERS_CHANNEL_ID,
            context.getString(R.string.weight_reminders_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.weight_reminders_channel_description)
        }
        val routinesChannel = NotificationChannel(
            ROUTINES_CHANNEL_ID,
            "Auto-Add Routines",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Notifications when a daily routine is triggered and items are added."
        }
        manager.createNotificationChannels(listOf(mealChannel, weightChannel, scoreChannel(context), routinesChannel))
    }

    fun ensureScoreChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(scoreChannel(context))
    }

    private fun scoreChannel(context: Context): NotificationChannel =
        NotificationChannel(
            SCORE_REMINDERS_CHANNEL_ID,
            context.getString(R.string.score_reminders_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.score_reminders_channel_description)
        }
}
