package com.bruhascended.fitapp.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.bruhascended.fitapp.repository.DailyScoreRepository
import com.bruhascended.fitapp.repository.PreferencesKeys
import com.bruhascended.fitapp.repository.PreferencesRepository
import java.util.Calendar
import java.util.TimeZone

object ScoreReminderScheduler {

    internal const val ACTION_SCORE_ALARM = "com.bruhascended.fitapp.action.SCORE_REMINDER"
    private const val TAG = "ScoreReminderScheduler"
    private const val REQUEST_CODE = 7_700
    const val DEFAULT_MINUTES = 23 * 60 // 23:00

    fun clampMinutes(raw: Long): Int {
        val m = raw.toInt()
        return m.coerceIn(0, 23 * 60 + 59)
    }

    fun rescheduleAll(context: Context) {
        val appContext = context.applicationContext
        if (!NotificationManagerCompat.from(appContext).areNotificationsEnabled()) {
            Log.w(TAG, "Notifications disabled; cancelling score reminder")
            cancelAll(appContext)
            return
        }
        MealReminderChannels.ensureScoreChannel(appContext)
        val prefs = PreferencesRepository(appContext)
        val enabled = prefs.getPreference(PreferencesKeys.SCORE_REMINDER_ENABLED) as? Boolean ?: true

        if (!enabled) {
            cancelAll(appContext)
            Log.i(TAG, "Score reminder disabled by user")
            return
        }

        val storedMinutes = prefs.getPreference(PreferencesKeys.SCORE_REMINDER_MINUTES) as? Long
        val minutes = clampMinutes(storedMinutes ?: DEFAULT_MINUTES.toLong())
        scheduleOne(appContext, minutes)
    }

    private fun scheduleOne(context: Context, minutesSinceMidnight: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = nextUtcMillisForLocalMinutes(minutesSinceMidnight)
        val operation = pendingIntent(context)
        try {
            if (canScheduleExactAlarms(alarmManager)) {
                val showPending = launcherPendingIntent(context)
                alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, showPending), operation)
                Log.i(TAG, "Scheduled exact score reminder triggerAt=$triggerAt")
            } else {
                scheduleInexact(alarmManager, triggerAt, operation)
                Log.i(TAG, "Scheduled inexact score reminder triggerAt=$triggerAt")
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Exact alarm denied; falling back to inexact", e)
            scheduleInexact(alarmManager, triggerAt, operation)
        }
    }

    private fun canScheduleExactAlarms(alarmManager: AlarmManager): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    private fun scheduleInexact(
        alarmManager: AlarmManager,
        triggerAt: Long,
        operation: PendingIntent,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
        } else {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, operation)
        }
    }

    fun cancelAll(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(pendingIntent(context))
    }

    internal fun hasScoreLoggedToday(context: Context): Boolean {
        val app = context.applicationContext as? android.app.Application ?: return false
        return DailyScoreRepository.getInstance(app).hasScoreLoggedToday()
    }

    private fun nextUtcMillisForLocalMinutes(minutesSinceMidnight: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            set(Calendar.HOUR_OF_DAY, minutesSinceMidnight / 60)
            set(Calendar.MINUTE, minutesSinceMidnight % 60)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return cal.timeInMillis
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ScoreReminderReceiver::class.java).apply {
            action = ACTION_SCORE_ALARM
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
    }

    private fun launcherPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, com.bruhascended.fitapp.ui.main.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getActivity(context, 7_701, intent, flags)
    }
}
