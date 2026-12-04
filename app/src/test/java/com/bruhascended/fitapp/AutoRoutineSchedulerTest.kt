package com.bruhascended.fitapp

import com.bruhascended.db.routine.entities.AutoRoutine
import com.bruhascended.fitapp.reminders.AutoRoutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.*

class AutoRoutineSchedulerTest {

    @Test
    fun testGetNextTriggerTime_utcStartDateBugFix() {
        val originalTz = TimeZone.getDefault()
        // Set test timezone to IST (UTC+5:30)
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))

        try {
            // Local current time: Friday June 19, 2026, 2:50 PM (14:50)
            val nowCal = Calendar.getInstance().apply {
                set(2026, Calendar.JUNE, 19, 14, 50, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val nowMs = nowCal.timeInMillis

            // Selected start date: June 19 UTC midnight (June 19 05:30 AM IST)
            val startDateCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                set(2026, Calendar.JUNE, 19, 0, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val startDateUtc = startDateCal.timeInMillis // 1781836800000

            val routine = AutoRoutine(
                id = 1L,
                name = "Test Routine",
                hour = 15, // 3:00 PM (15:00)
                minute = 0,
                daysOfWeek = 127, // Every day
                startDate = startDateUtc,
                endDate = startDateUtc + 86400000L * 10,
                isEnabled = true
            )

            // Calculate next trigger time: should be TODAY (June 19) at 3:00 PM IST
            val triggerTime = AutoRoutineScheduler.getNextTriggerTime(routine, nowMs)
            assertNotNull(triggerTime)

            val triggerCal = Calendar.getInstance().apply {
                timeInMillis = triggerTime!!
            }

            assertEquals(2026, triggerCal.get(Calendar.YEAR))
            assertEquals(Calendar.JUNE, triggerCal.get(Calendar.MONTH))
            assertEquals(19, triggerCal.get(Calendar.DAY_OF_MONTH))
            assertEquals(15, triggerCal.get(Calendar.HOUR_OF_DAY))
            assertEquals(0, triggerCal.get(Calendar.MINUTE))

            // Test scenario 2: local current time is after 3 PM: e.g. June 19, 3:10 PM (15:10)
            val nowAfterCal = Calendar.getInstance().apply {
                set(2026, Calendar.JUNE, 19, 15, 10, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val nowAfterMs = nowAfterCal.timeInMillis

            // Next trigger should be TOMORROW (June 20) at 3:00 PM IST
            val nextTriggerTime = AutoRoutineScheduler.getNextTriggerTime(routine, nowAfterMs)
            assertNotNull(nextTriggerTime)

            val nextTriggerCal = Calendar.getInstance().apply {
                timeInMillis = nextTriggerTime!!
            }

            assertEquals(2026, nextTriggerCal.get(Calendar.YEAR))
            assertEquals(Calendar.JUNE, nextTriggerCal.get(Calendar.MONTH))
            assertEquals(20, nextTriggerCal.get(Calendar.DAY_OF_MONTH))
            assertEquals(15, nextTriggerCal.get(Calendar.HOUR_OF_DAY))
            assertEquals(0, nextTriggerCal.get(Calendar.MINUTE))

        } finally {
            TimeZone.setDefault(originalTz)
        }
    }
}
