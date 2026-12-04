package com.bruhascended.db.score.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.io.Serializable
import java.util.Calendar

/**
 * One entry per calendar day. [dateMillis] is the start-of-day epoch ms in the device's local
 * timezone (midnight). Each category is scored 0–4; total = sum * 5 → 0–100.
 */
@Entity(tableName = "daily_score")
data class DailyScore(
    /** Midnight (local) of the day this entry represents. */
    val dateMillis: Long,
    /** Fitness score 0–4. */
    val fitness: Int = 0,
    /** Diet score 0–4. */
    val diet: Int = 0,
    /** Productivity score 0–4. */
    val productivity: Int = 0,
    /** Passion score 0–4. */
    val passion: Int = 0,
    /** Wellness score 0–4. */
    val wellness: Int = 0,
    /** Optional free-text note for the day. */
    val note: String? = null,
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
) : Serializable {

    /** Total score 0–100. */
    val totalScore: Int
        get() = (fitness + diet + productivity + passion + wellness) * 5

    companion object {
        /** Returns the start-of-day epoch ms for the given epoch ms in the local timezone. */
        fun dayStartMillis(timeMillis: Long): Long =
            Calendar.getInstance().apply {
                this.timeInMillis = timeMillis
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

        /** Returns a [DailyScore] with [dateMillis] set to today's midnight. */
        fun forToday(): DailyScore = DailyScore(dateMillis = dayStartMillis(System.currentTimeMillis()))
    }
}
