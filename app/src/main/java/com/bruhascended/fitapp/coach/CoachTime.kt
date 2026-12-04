package com.bruhascended.fitapp.coach

import java.util.Calendar

/**
 * Local-calendar arithmetic for the Coach. Weeks run Monday to Sunday.
 *
 * Uses [Calendar] with the default time zone throughout, so a DST change shifts nothing: every
 * boundary is a real local midnight, never "start + 7 × 24 h".
 */
object CoachTime {

    const val DAY_MILLIS = 24L * 60L * 60L * 1000L

    fun dayStart(timeMillis: Long): Long = Calendar.getInstance().apply {
        this.timeInMillis = timeMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Monday-midnight of the week containing [timeMillis]. */
    fun weekStart(timeMillis: Long): Long = Calendar.getInstance().apply {
        this.timeInMillis = dayStart(timeMillis)
        // Calendar.SUNDAY is 1, so "DAY_OF_WEEK - 1" would be off by one for a Monday week.
        val daysSinceMonday = (get(Calendar.DAY_OF_WEEK) + 5) % 7
        add(Calendar.DAY_OF_YEAR, -daysSinceMonday)
    }.timeInMillis

    fun addDays(dayStartMillis: Long, days: Int): Long = Calendar.getInstance().apply {
        timeInMillis = dayStartMillis
        add(Calendar.DAY_OF_YEAR, days)
    }.timeInMillis

    fun addWeeks(weekStartMillis: Long, weeks: Int): Long = addDays(weekStartMillis, weeks * 7)

    /** Exclusive end of the week that starts at [weekStartMillis]. */
    fun weekEnd(weekStartMillis: Long): Long = addWeeks(weekStartMillis, 1)

    /**
     * Days of the week still ahead, counting today: 7 on Monday, 1 on Sunday, 0 for a past week.
     */
    fun daysLeft(weekStartMillis: Long, nowMillis: Long): Int {
        val end = weekEnd(weekStartMillis)
        if (nowMillis >= end) return 0
        if (nowMillis < weekStartMillis) return 7
        var days = 0
        var cursor = dayStart(nowMillis)
        while (cursor < end) {
            days++
            cursor = addDays(cursor, 1)
        }
        return days
    }
}
