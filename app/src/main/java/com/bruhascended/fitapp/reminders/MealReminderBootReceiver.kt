package com.bruhascended.fitapp.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal class MealReminderBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED &&
            intent?.action != Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) return

        // Rescheduling does a guaranteed-cold DataStore file read plus a dozen AlarmManager
        // round trips. onReceive runs on the main thread of a freshly started process during
        // BOOT_COMPLETED, when disk and CPU are contended by every other app doing the same —
        // so hand off and keep the process alive with goAsync() until it finishes.
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                MealReminderScheduler.rescheduleAll(appContext)
                WeightReminderScheduler.rescheduleAll(appContext)
                ScoreReminderScheduler.rescheduleAll(appContext)
                AutoRoutineScheduler.rescheduleAll(appContext)
                // There is no Application subclass, so this receiver is the only thing that
                // restores alarms after a reboot — without this line the Coach's behind-pace
                // check is gone for good after the next restart.
                CoachReminderScheduler.rescheduleAll(appContext)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to reschedule reminders after boot", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        private const val TAG = "MealReminderBoot"
    }
}
