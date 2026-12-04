package com.bruhascended.fitapp.ui.journal

import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.activity.entities.DayEntry as ActivityDayEntry
import com.bruhascended.db.food.entities.DayEntry as FoodDayEntry
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.db.weight.entities.WeightEntry


sealed class JournalItem {
    /**
     * Identity for DiffUtil. Packed into a [Long] rather than built as an interpolated [String]:
     * one of these is constructed for every row on every rebuild of the list.
     */
    abstract val stableId: Long
    abstract val timeInMillis: Long

    data class DaySummary(
        val dayStartMillis: Long,
        val foodDayEntry: FoodDayEntry?,
        val activityDayEntry: ActivityDayEntry?,
        val netWeightChangeKg: Double? = null,
        val isExpanded: Boolean = false,
    ) : JournalItem() {
        override val stableId: Long = packStableId(TYPE_DAY, dayStartMillis)
        override val timeInMillis: Long = dayStartMillis
    }

    data class Food(
        val entry: FoodEntry,
    ) : JournalItem() {
        override val stableId: Long =
            packStableId(TYPE_FOOD, entry.entry.entryId ?: entry.entry.timeInMillis)
        override val timeInMillis: Long = entry.entry.timeInMillis
    }

    data class Activity(
        val entry: ActivityEntry,
    ) : JournalItem() {
        override val stableId: Long = packStableId(TYPE_ACTIVITY, entry.id ?: entry.startTime)
        override val timeInMillis: Long = entry.startTime
    }

    data class Weight(
        val entry: WeightEntry,
    ) : JournalItem() {
        override val stableId: Long = packStableId(TYPE_WEIGHT, entry.id)
        override val timeInMillis: Long = entry.timeInMillis
    }

    data class Score(
        val entry: DailyScore,
    ) : JournalItem() {
        override val stableId: Long =
            packStableId(TYPE_SCORE, entry.id.takeIf { it > 0 } ?: entry.dateMillis)
        override val timeInMillis: Long = entry.dateMillis
    }

    private companion object {
        const val TYPE_DAY = 0
        const val TYPE_FOOD = 1
        const val TYPE_ACTIVITY = 2
        const val TYPE_WEIGHT = 3
        const val TYPE_SCORE = 4

        /** Low 56 bits: comfortably above both row ids and epoch millis (~2^41). */
        const val ID_MASK = 0x00FF_FFFF_FFFF_FFFFL

        /**
         * Tags the id with its item type in the top byte so a food row and an activity row can
         * never collide on the same underlying id.
         */
        fun packStableId(type: Int, id: Long): Long = (type.toLong() shl 56) or (id and ID_MASK)
    }
}
