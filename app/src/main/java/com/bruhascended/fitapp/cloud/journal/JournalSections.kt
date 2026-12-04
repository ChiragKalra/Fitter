package com.bruhascended.fitapp.cloud.journal

import com.bruhascended.fitapp.cloud.CloudSection

/**
 * The Journal's cloud sections: food, workouts, weight, daily scores, food routines and the food
 * catalogue. Owned by the journal sync work; the sync engine only calls [all].
 *
 * | path                          | kind | what                                                   |
 * |-------------------------------|------|--------------------------------------------------------|
 * | `foods`                       | root | food catalogue, custom foods included ([FoodCodec])    |
 * | `days/{d}/journal/food`       | day  | every food entry that day ([FoodCodec])                |
 * | `days/{d}/journal/activity`   | day  | every activity-journal row and the aggregate ([ActivityCodec]) |
 * | `days/{d}/journal/weight`     | day  | weights and body measurements ([WeightCodec])          |
 * | `days/{d}/journal/score`      | day  | the daily score ([ScoreCodec])                         |
 * | `days/{d}/journal/totals`     | day  | food and activity day aggregates ([JournalTotalsSection]) |
 * | `routines`                    | root | auto-add food routines ([RoutineCodec])                |
 *
 * No restore writes to Health Connect. Every one goes through Room DAOs or
 * `FoodEntryDatabase.insertEntry`, never through the repository methods that export.
 *
 * The Health Connect importers used to destroy data logged in Fitter: a full activity resync ran
 * `clearAllActivityData()`, and a full nutrition import ran `clearAllFoodData()`. Both now replace
 * only rows that carry an hcId, inside their import window, and skip Fitter's own records. The
 * guards ([FoodWipeGuard], [ActivityWindow]) stay: they cover any other wipe, and phones whose
 * journals were rebuilt by the old importers.
 */
object JournalSections {
    /**
     * In RESTORE order. The catalogue comes before the food journal, so a food keeps its catalogue
     * definition rather than an old entry's. Totals come after food and activity. Its collect reads
     * the food guard that [FoodDaySection]'s collect has just updated.
     */
    fun all(): List<CloudSection> = listOf(
        FoodCatalogueSection,
        FoodDaySection,
        ActivityDaySection,
        WeightDaySection,
        ScoreDaySection,
        JournalTotalsSection,
        RoutinesSection,
    )
}
