package com.bruhascended.fitapp.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.bruhascended.fitapp.repository.PreferencesKeys
import com.bruhascended.fitapp.repository.PreferencesRepository
import java.util.Calendar

/**
 * Schedules the Coach's behind-pace check: Thursday and Saturday evening only. The receiver
 * decides whether anything is actually behind, so most of the time nothing is shown.
 *
 * Inexact on purpose. Nothing here is urgent, and a few minutes' drift costs nothing.
 */
object CoachReminderScheduler {

    internal const val ACTION_COACH_CHECK = "com.bruhascended.fitapp.action.COACH_CHECK"

    private const val TAG = "CoachReminderScheduler"

    // 8_400 block. 6001-6004, 6100-6101, 7_700-7_701, 7_800, 26_001-26_004, 77_100-77_101 and
    // 77_200 are taken by the meal, weight and score reminders.
    private const val REQUEST_CODE_CHECK = 8_400
    internal const val REQUEST_CODE_CHECK_CONTENT = 8_402
    internal const val NOTIFICATION_ID_CHECK = 8_400

    // The retired daily streak's two alarms; cancelled so an install upgraded from it goes quiet.
    private const val LEGACY_ACTION_NUDGE = "com.bruhascended.fitapp.action.COACH_NUDGE"
    private const val LEGACY_ACTION_ALARM = "com.bruhascended.fitapp.action.COACH_ALARM"
    private const val LEGACY_REQUEST_CODE_ALARM = 8_401
    private const val LEGACY_NOTIFICATION_ID_ALARM = 8_401

    /** 19:00. */
    const val DEFAULT_MINUTES = 19 * 60

    /** The evenings the check runs on. */
    val CHECK_DAYS = setOf(Calendar.THURSDAY, Calendar.SATURDAY)

    fun clampMinutes(raw: Long): Int = raw.toInt().coerceIn(0, 23 * 60 + 59)

    fun rescheduleAll(context: Context) {
        val app = context.applicationContext
        cancelLegacy(app)

        val prefs = PreferencesRepository(app)
        val coachEnabled = prefs.getPreference(PreferencesKeys.COACH_ENABLED) as? Boolean ?: true
        val reminderEnabled = prefs.getPreference(PreferencesKeys.COACH_REMINDER_ENABLED) as? Boolean ?: true
        if (!coachEnabled || !reminderEnabled ||
            !NotificationManagerCompat.from(app).areNotificationsEnabled()
        ) {
            cancelAll(app)
            Log.i(TAG, "Coach check off (coach=$coachEnabled, reminder=$reminderEnabled)")
            return
        }

        CoachNotificationChannels.ensureChannels(app)
        val minutes = clampMinutes(
            prefs.getPreference(PreferencesKeys.COACH_NUDGE_MINUTES) as? Long ?: DEFAULT_MINUTES.toLong()
        )
        val triggerAt = nextTrigger(System.currentTimeMillis(), minutes)
        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, checkIntent(app))
        Log.i(TAG, "Scheduled coach check at $triggerAt")
    }

    /** The next Thursday or Saturday at [minutesSinceMidnight], strictly after [nowMillis]. */
    fun nextTrigger(nowMillis: Long, minutesSinceMidnight: Int): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, minutesSinceMidnight / 60)
            set(Calendar.MINUTE, minutesSinceMidnight % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        repeat(8) {
            if (cal.timeInMillis > nowMillis && cal.get(Calendar.DAY_OF_WEEK) in CHECK_DAYS) {
                return cal.timeInMillis
            }
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun cancelAll(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(checkIntent(context))
    }

    /** Pulls the notice once every minimum is back on pace. */
    fun dismissNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_CHECK)
    }

    private fun cancelLegacy(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // The old nudge shared request code 8_400 with the new check but used another action, so
        // it is a distinct PendingIntent and must be cancelled by its own action.
        listOf(LEGACY_ACTION_NUDGE to REQUEST_CODE_CHECK, LEGACY_ACTION_ALARM to LEGACY_REQUEST_CODE_ALARM)
            .forEach { (action, code) ->
                val intent = Intent(context, CoachReminderReceiver::class.java).setAction(action)
                PendingIntent.getBroadcast(context, code, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
                    ?.let { alarmManager.cancel(it); it.cancel() }
            }
        NotificationManagerCompat.from(context).cancel(LEGACY_NOTIFICATION_ID_ALARM)
    }

    private fun checkIntent(context: Context): PendingIntent {
        val intent = Intent(context, CoachReminderReceiver::class.java).setAction(ACTION_COACH_CHECK)
        return PendingIntent.getBroadcast(context, REQUEST_CODE_CHECK, intent, immutableFlags())
    }

    internal fun immutableFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
}
