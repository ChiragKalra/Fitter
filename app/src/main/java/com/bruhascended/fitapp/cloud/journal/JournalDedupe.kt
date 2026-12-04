package com.bruhascended.fitapp.cloud.journal

import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.activity.entities.DayEntry
import com.bruhascended.db.food.entities.Entry
import com.bruhascended.db.food.entities.Food
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.food.entities.effectiveDisplayName
import com.bruhascended.db.routine.entities.AutoRoutine
import com.bruhascended.db.routine.entities.AutoRoutineItem
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.db.weight.entities.WeightEntry
import com.bruhascended.fitapp.health.nutritionDisplayLabelFromHcFields
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale

/*
 * Natural keys and merge plans for restore. Pure functions over entities, so every rule here is
 * unit-tested without Room. Every plan is idempotent: planning again against the phone it produced
 * adds nothing, which the engine relies on because it retries a failed restore in full.
 */

/**
 * Food entries.
 *
 * - Fitter-logged entry (no hcId): exact time (ms), food key, quantity, unit and kcal. Counted, so
 *   two identical entries in the cloud restore as two.
 * - Imported entry: its Health Connect record id. Failing that, time, kcal and display title, which
 *   catches the same record under a new id.
 * - Echo: Health Connect's copy of Fitter's OWN export of an entry. The old full import read every
 *   data origin, so Fitter's exports from this or an earlier install came back as imported meals.
 *   The import skips Fitter's records now, but echoes it made are still on phones and in cloud
 *   copies written before that. The export truncates the start to the second, keeps the
 *   kcal, and names the record after the food, which the importer turns into a title with
 *   [nutritionDisplayLabelFromHcFields]. [echoKey] predicts that copy exactly, so it equals the
 *   copy's [importKey].
 *
 * Merge: a cloud entry already on the phone is skipped. Every phone echo of a cloud Fitter entry is
 * deleted, and the entry itself restored in its place, since an echo has lost the food, the
 * portion and all but three nutrients. There can be several: the old exporter added a copy of
 * every meal on every sync. A cloud imported entry that is an echo of a Fitter entry (cloud or phone) is dropped.
 */
internal object FoodDedupe {

    fun fitterKey(food: Food, entry: Entry): String =
        "f|${entry.timeInMillis}|${food.foodName}|${entry.quantity}|${entry.quantityType.name}|${entry.calories}"

    fun importKey(food: Food, entry: Entry): String =
        "i|${entry.timeInMillis}|${entry.calories}|${food.displayTitle.orEmpty()}"

    fun echoKey(food: Food, entry: Entry): String {
        val startSecond = Math.floorDiv(entry.timeInMillis, 1000L) * 1000L
        val title = nutritionDisplayLabelFromHcFields(
            rawName = food.effectiveDisplayName().take(200),
            energyKcal = entry.calories.takeIf { it > 0 },
        )
        return "i|$startSecond|${entry.calories}|$title"
    }

    data class Plan(
        val insert: List<Pair<Food, Entry>>,
        /** Phone rows that are Health Connect echoes of cloud Fitter entries, to delete. */
        val deleteEchoes: List<FoodEntry>,
    )

    fun plan(phone: List<FoodEntry>, cloud: List<Pair<Food, Entry>>): Plan {
        val (phoneFitter, phoneImported) = phone.partition { it.entry.hcId == null }
        val onPhone = Multiset(phoneFitter.map { fitterKey(it.food, it.entry) })
        val phoneFitterEchoes = phoneFitter.mapTo(HashSet()) { echoKey(it.food, it.entry) }
        val seenHcIds = phoneImported.mapTo(HashSet()) { it.entry.hcId!! }

        val (cloudFitter, cloudImported) = cloud.partition { it.second.hcId == null }
        val cloudFitterEchoes = cloudFitter.mapTo(HashSet()) { (f, e) -> echoKey(f, e) }

        val deleteEchoes = phoneImported.filter { importKey(it.food, it.entry) in cloudFitterEchoes }
        val phoneImportKeys = phoneImported.mapTo(HashSet()) { importKey(it.food, it.entry) }

        val insert = ArrayList<Pair<Food, Entry>>()
        for (row in cloudFitter) {
            if (!onPhone.remove(fitterKey(row.first, row.second))) insert += row
        }
        for (row in cloudImported) {
            val (f, e) = row
            if (!seenHcIds.add(e.hcId!!)) continue
            val key = importKey(f, e)
            if (key in phoneImportKeys || key in cloudFitterEchoes || key in phoneFitterEchoes) continue
            insert += row
        }
        return Plan(insert, deleteEchoes)
    }
}

/**
 * Activity rows.
 *
 * - Fitter-logged row (no hcId): every field except the Room id. Counted.
 * - Health Connect-derived row: its hcId. That is the session id plus the day-slice start, or
 *   `fitter-{kind}:{dayStart}` for the energy breakdown rows. Stable across resyncs, which reassign
 *   the Room id every time.
 * - Echo: the old importer also read Fitter's own exported ExerciseSessionRecord and turned it into an
 *   HC row that starts on the same second (the export truncates) and lasts no longer than the
 *   workout (a session over midnight is split). Its type can differ, because the export maps many
 *   types to OTHER_WORKOUT, so the type is not compared.
 *
 * Merge: a Fitter row is skipped if it or its echo is on the phone. The echo is left for the next
 * full resync, which drops it now that the importer skips Fitter's own sessions. Derived rows are
 * restored only when [ActivityDedupe.plan]'s `restoreDerived` is set, i.e. this install has never
 * imported activity from Health Connect. Otherwise the phone's own import stands.
 */
internal object ActivityDedupe {

    fun fitterKey(a: ActivityEntry): String =
        "a|${a.activity.name}|${a.startTime}|${a.duration}|${a.calories}|${a.distance}|${a.steps}|${a.intensity}"

    fun isEcho(imported: ActivityEntry, fitter: ActivityEntry): Boolean {
        if (imported.hcId == null || imported.activity.isSystemEnergyBreakdown) return false
        val workoutMillis = fitter.duration ?: 0L
        if (workoutMillis <= 0L) return false // the export writes no session the importer can read back
        val importedMillis = imported.duration ?: 0L
        return imported.startTime == Math.floorDiv(fitter.startTime, 1000L) * 1000L &&
            importedMillis in 1..workoutMillis
    }

    fun plan(phone: List<ActivityEntry>, cloud: List<ActivityEntry>, restoreDerived: Boolean): List<ActivityEntry> {
        val (phoneFitter, phoneDerived) = phone.partition { it.hcId == null }
        val onPhone = Multiset(phoneFitter.map(::fitterKey))
        val seenHcIds = phoneDerived.mapTo(HashSet()) { it.hcId!! }
        val derivedByStart = phoneDerived.groupBy { it.startTime }

        val (cloudFitter, cloudDerived) = cloud.partition { it.hcId == null }
        val cloudFitterBySecond = cloudFitter.groupBy { Math.floorDiv(it.startTime, 1000L) * 1000L }
        val out = ArrayList<ActivityEntry>()
        for (row in cloudFitter) {
            if (onPhone.remove(fitterKey(row))) continue
            val start = Math.floorDiv(row.startTime, 1000L) * 1000L
            if (derivedByStart[start].orEmpty().any { isEcho(it, row) }) continue
            out += row
        }
        if (restoreDerived) {
            for (row in cloudDerived) {
                if (!seenHcIds.add(row.hcId!!)) continue
                if (cloudFitterBySecond[row.startTime].orEmpty().any { isEcho(row, it) }) continue
                out += row
            }
        }
        return out
    }
}

/**
 * The activity day aggregate after restore adds [inserted] rows to the day starting at [dayStart].
 *
 * - The phone already had an aggregate: update it the way `ActivityEntryRepository.writeEntry`
 *   does for a new workout. kcal and duration are re-summed over the day's rows, and steps and
 *   distance grow by the added rows' own.
 * - The day was empty on the phone and every cloud row of it was restored: take the cloud's
 *   aggregate, which carries Health Connect steps and distance that no row holds.
 * - Otherwise: the sum of the day's rows.
 */
internal object ActivityDayTotals {

    fun sum(dayStart: Long, rows: List<ActivityEntry>): DayEntry = DayEntry(
        startTime = dayStart,
        totalCalories = rows.sumOf { it.calories.toDouble() }.toFloat(),
        totalDuration = rows.sumOf { it.duration ?: 0L },
        totalDistance = rows.sumOf { it.distance ?: 0.0 },
        totalSteps = rows.sumOf { it.steps ?: 0 },
    )

    fun merge(
        dayStart: Long,
        existing: DayEntry?,
        rowsAfter: List<ActivityEntry>,
        inserted: List<ActivityEntry>,
        cloud: DayEntry?,
        restoredWholeCloudDay: Boolean,
    ): DayEntry = when {
        existing != null -> DayEntry(
            startTime = dayStart,
            totalCalories = rowsAfter.sumOf { it.calories.toDouble() }.toFloat(),
            totalDuration = rowsAfter.sumOf { it.duration ?: 0L },
            totalDistance = existing.totalDistance + inserted.sumOf { it.distance ?: 0.0 },
            totalSteps = existing.totalSteps + inserted.sumOf { it.steps ?: 0 },
        )
        cloud != null && restoredWholeCloudDay -> cloud.copy(startTime = dayStart)
        else -> sum(dayStart, rowsAfter)
    }

    /** An identity set, because [ActivityEntry.equals] ignores hcId and its hashCode is the Room id. */
    fun identitySet(rows: Collection<ActivityEntry>): MutableSet<ActivityEntry> =
        Collections.newSetFromMap(IdentityHashMap<ActivityEntry, Boolean>()).apply { addAll(rows) }
}

/**
 * Weight entries: Health Connect id first; otherwise the same instant and the same weight in kg,
 * whatever the source, counted. Fitter never writes weight to Health Connect, so there is no echo
 * to handle. The importer only replaces rows that carry an hcId.
 */
internal object WeightDedupe {

    fun key(w: WeightEntry): String = "w|${w.timeInMillis}|${w.weight * w.type.conversionRatio}"

    fun plan(phone: List<WeightEntry>, cloud: List<WeightEntry>): List<WeightEntry> {
        val onPhone = Multiset(phone.map(::key))
        val seenHcIds = phone.mapNotNullTo(HashSet()) { it.hcId }
        val out = ArrayList<WeightEntry>()
        for (row in cloud) {
            val hcId = row.hcId
            if (hcId != null && hcId in seenHcIds) continue
            if (onPhone.remove(key(row))) continue
            hcId?.let(seenHcIds::add)
            out += row
        }
        return out
    }
}

/** Daily scores: one per local date. A date the phone already scored keeps the phone's score. */
internal object ScoreDedupe {
    fun plan(phoneDates: Set<String>, cloud: Map<String, DailyScore>): List<DailyScore> =
        cloud.filterKeys { it !in phoneDates }.values.toList()
}

/**
 * Routines: same name (trimmed, case-insensitive), time and weekdays. A routine the phone already
 * has keeps the phone's version and items.
 */
internal object RoutineDedupe {

    fun key(r: AutoRoutine): String =
        "r|${r.name.trim().lowercase(Locale.ROOT)}|${r.hour}|${r.minute}|${r.daysOfWeek}"

    fun plan(
        phone: List<AutoRoutine>,
        cloud: List<Pair<AutoRoutine, List<AutoRoutineItem>>>,
    ): List<Pair<AutoRoutine, List<AutoRoutineItem>>> {
        val seen = phone.mapTo(HashSet(), ::key)
        return cloud.filter { (r, _) -> seen.add(key(r)) }
    }
}

/**
 * Catalogue foods: the Room primary key, the food name, exactly. A food the phone has keeps the
 * phone's definition, since logging a food rewrites its definition and the phone's is the newest.
 */
internal object CatalogueDedupe {
    fun plan(phoneNames: Set<String>, cloud: List<Food>): List<Food> {
        val seen = HashSet(phoneNames)
        return cloud.filter { !FoodCodec.isImportedFood(it.foodName) && seen.add(it.foodName) }
    }
}
