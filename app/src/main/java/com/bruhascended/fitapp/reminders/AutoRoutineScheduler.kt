package com.bruhascended.fitapp.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.bruhascended.db.routine.entities.AutoRoutine
import com.bruhascended.db.routine.entities.AutoRoutineWithItems
import com.bruhascended.fitapp.repository.AutoRoutineRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.*

object AutoRoutineScheduler {
    private const val TAG = "AutoRoutineScheduler"
    internal const val ACTION_ROUTINE_TRIGGER = "com.bruhascended.fitapp.action.AUTO_ROUTINE_TRIGGER"
    internal const val EXTRA_ROUTINE_ID = "extra_routine_id"

    fun rescheduleAll(context: Context) {
        val repo = AutoRoutineRepository(context)
        CoroutineScope(Dispatchers.IO).launch {
            val routines = repo.getAllRoutinesSync()
            cancelAll(context, routines)
            for (r in routines) {
                if (r.routine.isEnabled) {
                    scheduleNext(context, r.routine)
                }
            }
        }
    }

    fun scheduleNext(context: Context, routine: AutoRoutine) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val nextTrigger = getNextTriggerTime(routine)
        if (nextTrigger == null) {
            Log.i(TAG, "Routine id=${routine.id} has no upcoming active day within its date range. Not scheduling.")
            return
        }

        val operation = getPendingIntent(context, routine.id!!)
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTrigger, operation)
                } else {
                    alarmManager.setExact(AlarmManager.RTC_WAKEUP, nextTrigger, operation)
                }
                Log.i(TAG, "Scheduled exact auto-routine id=${routine.id} triggerAt=${Date(nextTrigger)}")
            } else {
                scheduleInexact(alarmManager, nextTrigger, operation)
                Log.w(TAG, "Exact alarm access denied; scheduled inexact alarm for routine id=${routine.id} triggerAt=${Date(nextTrigger)}")
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Exact alarm scheduling denied for routine id=${routine.id}", e)
            scheduleInexact(alarmManager, nextTrigger, operation)
        } catch (e: Exception) {
            Log.e(TAG, "Scheduling failed for routine id=${routine.id}", e)
        }
    }

    private fun scheduleInexact(alarmManager: AlarmManager, triggerAt: Long, operation: PendingIntent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
        } else {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, operation)
        }
    }

    fun cancel(context: Context, routineId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(getPendingIntent(context, routineId))
        Log.i(TAG, "Cancelled alarm for routine id=$routineId")
    }

    private fun cancelAll(context: Context, routines: List<AutoRoutineWithItems>) {
        for (r in routines) {
            cancel(context, r.routine.id!!)
        }
    }

    private fun getPendingIntent(context: Context, routineId: Long): PendingIntent {
        val intent = Intent(context, AutoRoutineReceiver::class.java).apply {
            action = ACTION_ROUTINE_TRIGGER
            putExtra(EXTRA_ROUTINE_ID, routineId)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_IMMUTABLE
        } else {
            0
        }
        return PendingIntent.getBroadcast(context, routineId.toInt(), intent, flags)
    }

    private fun getStartOfDay(timeMs: Long): Long {
        return Calendar.getInstance().apply {
            timeInMillis = timeMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun getEndOfDay(timeMs: Long): Long {
        return Calendar.getInstance().apply {
            timeInMillis = timeMs
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
    }

    fun getNextTriggerTime(routine: AutoRoutine): Long? {
        return getNextTriggerTime(routine, System.currentTimeMillis())
    }

    fun getNextTriggerTime(routine: AutoRoutine, nowMs: Long): Long? {
        val now = Calendar.getInstance().apply {
            timeInMillis = nowMs
        }
        val routineTime = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, routine.hour)
            set(Calendar.MINUTE, routine.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val candidate = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, routine.hour)
            set(Calendar.MINUTE, routine.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        if (routineTime.timeInMillis <= now.timeInMillis) {
            candidate.add(Calendar.DAY_OF_YEAR, 1)
        }

        val localStart = getStartOfDay(routine.startDate)
        val localEnd = getEndOfDay(routine.endDate)

        for (i in 0 until 365) {
            val timeMs = candidate.timeInMillis
            val dateOnlyCal = Calendar.getInstance().apply {
                timeInMillis = timeMs
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val dateOnlyMs = dateOnlyCal.timeInMillis

            if (dateOnlyMs > localEnd) {
                return null
            }

            if (dateOnlyMs >= localStart) {
                val dayOfWeek = candidate.get(Calendar.DAY_OF_WEEK)
                val bitIndex = when (dayOfWeek) {
                    Calendar.MONDAY -> 0
                    Calendar.TUESDAY -> 1
                    Calendar.WEDNESDAY -> 2
                    Calendar.THURSDAY -> 3
                    Calendar.FRIDAY -> 4
                    Calendar.SATURDAY -> 5
                    Calendar.SUNDAY -> 6
                    else -> -1
                }
                if (bitIndex >= 0) {
                    val mask = 1 shl bitIndex
                    if ((routine.daysOfWeek and mask) != 0) {
                        return candidate.timeInMillis
                    }
                }
            }
            candidate.add(Calendar.DAY_OF_YEAR, 1)
        }
        return null
    }
}
