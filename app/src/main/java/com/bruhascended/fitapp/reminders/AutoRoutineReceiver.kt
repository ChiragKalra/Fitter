package com.bruhascended.fitapp.reminders

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bruhascended.db.food.entities.Entry
import com.bruhascended.db.food.entities.Food
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.repository.AutoRoutineRepository
import com.bruhascended.fitapp.repository.FoodEntryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Date

class AutoRoutineReceiver : BroadcastReceiver() {
    private val TAG = "AutoRoutineReceiver"
    private val AUTO_ROUTINE_NOTIFICATION_BASE_ID = 59000

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != AutoRoutineScheduler.ACTION_ROUTINE_TRIGGER) return

        val routineId = intent.getLongExtra(AutoRoutineScheduler.EXTRA_ROUTINE_ID, -1L)
        if (routineId == -1L) return

        val pendingResult = goAsync()
        val repo = AutoRoutineRepository(context)
        val app = context.applicationContext as Application
        val foodRepo = FoodEntryRepository(app)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val routineWithItems = repo.getRoutineByIdSync(routineId)
                if (routineWithItems != null && routineWithItems.routine.isEnabled) {
                    val routine = routineWithItems.routine
                    
                    val now = Calendar.getInstance()
                    val todayStart = Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }.timeInMillis

                    val localStart = Calendar.getInstance().apply {
                        timeInMillis = routine.startDate
                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }.timeInMillis

                    val localEnd = Calendar.getInstance().apply {
                        timeInMillis = routine.endDate
                        set(Calendar.HOUR_OF_DAY, 23)
                        set(Calendar.MINUTE, 59)
                        set(Calendar.SECOND, 59)
                        set(Calendar.MILLISECOND, 999)
                    }.timeInMillis

                    if (todayStart in localStart..localEnd) {
                        val dayOfWeek = now.get(Calendar.DAY_OF_WEEK)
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
                        if (bitIndex >= 0 && ((routine.daysOfWeek and (1 shl bitIndex)) != 0)) {
                            val tenMinutesAgo = System.currentTimeMillis() - 10 * 60 * 1000L
                            val tenMinutesHence = System.currentTimeMillis() + 10 * 60 * 1000L
                            val recentEntries = foodRepo.loadFoodEntriesRangeSync(Date(tenMinutesAgo), Date(tenMinutesHence))

                            var isDuplicate = false
                            for (item in routineWithItems.items) {
                                val alreadyLogged = recentEntries.any { entry ->
                                    entry.food.foodName == item.foodName &&
                                    entry.entry.calories == item.entryCalories &&
                                    entry.entry.quantity == item.quantity &&
                                    entry.entry.quantityType == item.quantityType
                                }
                                if (alreadyLogged) {
                                    isDuplicate = true
                                    break
                                }
                            }

                            if (isDuplicate) {
                                Log.w(TAG, "Skipping duplicate auto-routine log for routine id=$routineId")
                            } else {
                                var addedCount = 0
                                for (item in routineWithItems.items) {
                                    val entry = Entry(
                                        calories = item.entryCalories,
                                        quantity = item.quantity,
                                        quantityType = item.quantityType,
                                        timeInMillis = System.currentTimeMillis()
                                    )
                                    val food = Food(
                                        foodName = item.foodName,
                                        calories = item.calories,
                                        weightInfo = item.weightInfo,
                                        nutrientInfo = item.nutrientInfo,
                                        displayTitle = item.displayTitle
                                    )
                                    foodRepo.writeEntry(food, entry)
                                    addedCount++
                                    Log.i(TAG, "Logged routine food item: ${item.foodName} for routine id=$routineId")
                                }
                                if (addedCount > 0) {
                                    showNotification(context, routine.name, addedCount)
                                }
                            }
                        }
                    }

                    AutoRoutineScheduler.scheduleNext(context, routine)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to execute auto-routine trigger for id=$routineId", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun showNotification(context: Context, routineName: String, foodCount: Int) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        MealReminderChannels.ensureChannel(context)
        val openApp = MealReminderLauncher.pendingIntentMainActivity(context)
        val notification = NotificationCompat.Builder(context, MealReminderChannels.ROUTINES_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_consumed)
            .setContentTitle("Auto-Routine Triggered")
            .setContentText("Added $foodCount food items from history for '$routineName'.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context)
            .notify(AUTO_ROUTINE_NOTIFICATION_BASE_ID + (System.currentTimeMillis() % 100000L).toInt(), notification)
    }
}
