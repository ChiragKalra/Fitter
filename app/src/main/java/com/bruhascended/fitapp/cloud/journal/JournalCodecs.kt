package com.bruhascended.fitapp.cloud.journal

import com.bruhascended.db.food.entities.Food
import com.bruhascended.db.food.entities.effectiveDisplayName
import com.bruhascended.db.food.types.QuantityType
import com.bruhascended.db.routine.entities.AutoRoutine
import com.bruhascended.db.routine.entities.AutoRoutineItem
import com.bruhascended.db.routine.entities.AutoRoutineWithItems
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.db.weight.entities.WeightEntry
import com.bruhascended.db.weight.types.WeightType
import com.bruhascended.fitapp.cloud.CloudKeys
import com.bruhascended.fitapp.cloud.journal.JournalValues.bool
import com.bruhascended.fitapp.cloud.journal.JournalValues.compact
import com.bruhascended.fitapp.cloud.journal.JournalValues.dbl
import com.bruhascended.fitapp.cloud.journal.JournalValues.enumByName
import com.bruhascended.fitapp.cloud.journal.JournalValues.int
import com.bruhascended.fitapp.cloud.journal.JournalValues.long
import com.bruhascended.fitapp.cloud.journal.JournalValues.map
import com.bruhascended.fitapp.cloud.journal.JournalValues.str
import java.util.Locale
import java.util.TimeZone

/**
 * Weight payloads, at `days/{date}/journal/weight/entries/{key}`:
 * ```
 * kg        Double   normalised to kilograms
 * value     Double   as entered, in `unit`
 * unit      String   WeightType name ("Kilogram" | "Pound")
 * timeMs    Long     epoch ms
 * time      String   ISO-8601
 * chest     Double?  in `bodyUnit`
 * waist     Double?  in `bodyUnit`
 * bodyUnit  String?  "in" | "cm". The app stores chest and waist as typed and only labels them
 *                    with the current setting, so this is that setting at upload time.
 * source    String   "fitter" | "healthConnect"
 * hcId      String?
 * ```
 */
internal object WeightCodec {

    const val SOURCE_FITTER = "fitter"
    const val SOURCE_HEALTH_CONNECT = "healthConnect"

    fun entryPayload(w: WeightEntry, bodyUnit: String?, zone: TimeZone = TimeZone.getDefault()): Map<String, Any> = compact(
        "kg" to w.weight * w.type.conversionRatio,
        "value" to w.weight,
        "unit" to w.type.name,
        "timeMs" to w.timeInMillis,
        "time" to CloudKeys.iso(w.timeInMillis, zone),
        "chest" to w.chest,
        "waist" to w.waist,
        "bodyUnit" to bodyUnit.takeIf { w.chest != null || w.waist != null },
        "source" to if (w.hcId != null) SOURCE_HEALTH_CONNECT else SOURCE_FITTER,
        "hcId" to w.hcId,
    )

    fun parseEntry(v: Any?): WeightEntry? {
        val m = map(v) ?: return null
        val time = long(m["timeMs"]) ?: return null
        val unit = enumByName<WeightType>(m["unit"])
        val value = dbl(m["value"])
        val (weight, type) = when {
            unit != null && value != null -> value to unit
            else -> (dbl(m["kg"]) ?: return null) to WeightType.Kilogram
        }
        return WeightEntry(
            weight = weight,
            type = type,
            timeInMillis = time,
            hcId = str(m["hcId"]),
            chest = dbl(m["chest"]),
            waist = dbl(m["waist"]),
        )
    }

    fun entryKeys(rows: List<WeightEntry>): LinkedHashMap<String, WeightEntry> = ItemKeys.assign(
        rows,
        base = { w -> w.hcId?.let(ItemKeys::hc) ?: ItemKeys.time(w.timeInMillis) },
        tiebreak = compareBy<WeightEntry>({ it.weight }, { it.type.name }, { it.chest }, { it.waist }, { it.hcId }),
    )

    fun dayPayloads(rows: List<WeightEntry>, bodyUnit: String?, zone: TimeZone = TimeZone.getDefault()): Map<String, Map<String, Any>> =
        rows.groupBy { CloudKeys.day(it.timeInMillis, zone) }
            .toSortedMap()
            .mapValues { (_, dayRows) ->
                mapOf("entries" to entryKeys(dayRows).mapValues { (_, w) -> entryPayload(w, bodyUnit, zone) })
            }

    fun parseDay(v: Any?): List<WeightEntry> =
        map(map(v)?.get("entries"))?.values?.mapNotNull(::parseEntry).orEmpty()
}

/**
 * Daily score, at `days/{date}/journal/score`:
 * ```
 * fitness, diet, productivity, passion, wellness   Int  0-4 each
 * total    Int      0-100, (sum of the five) * 5
 * note     String?
 * dateMs   Long     the local midnight Room stored for the day
 * ```
 */
internal object ScoreCodec {

    fun payload(s: DailyScore): Map<String, Any> = compact(
        "fitness" to s.fitness,
        "diet" to s.diet,
        "productivity" to s.productivity,
        "passion" to s.passion,
        "wellness" to s.wellness,
        "total" to s.totalScore,
        "note" to s.note,
        "dateMs" to s.dateMillis,
    )

    /**
     * The score for [date]. Its day is the date KEY read in the current zone, not the stored
     * instant, so a score still belongs to the day it was given after a move across time zones.
     */
    fun parse(v: Any?, date: String, zone: TimeZone = TimeZone.getDefault()): DailyScore? {
        val m = map(v) ?: return null
        val day = CloudKeys.dayStart(date, zone) ?: long(m["dateMs"]) ?: return null
        return DailyScore(
            dateMillis = day,
            fitness = int(m["fitness"]) ?: 0,
            diet = int(m["diet"]) ?: 0,
            productivity = int(m["productivity"]) ?: 0,
            passion = int(m["passion"]) ?: 0,
            wellness = int(m["wellness"]) ?: 0,
            note = str(m["note"]),
        )
    }

    /** One payload per date. Should two rows land on one date (a time-zone move), the later-written wins. */
    fun dayPayloads(rows: List<DailyScore>, zone: TimeZone = TimeZone.getDefault()): Map<String, Map<String, Any>> =
        rows.sortedBy { it.id }
            .associateBy { CloudKeys.day(it.dateMillis, zone) }
            .toSortedMap()
            .mapValues { (_, s) -> payload(s) }
}

/**
 * Auto-add food routines, at `routines/{key}`. The key is "HHmm name", made Firebase-legal.
 * ```
 * name       String
 * hour       Int      0-23
 * minute     Int
 * time       String   "HH:mm"
 * daysMask   Int      Mon=1, Tue=2, Wed=4, Thu=8, Fri=16, Sat=32, Sun=64
 * days       List     e.g. ["Mon", "Wed"] (derived from daysMask)
 * startMs    Long     epoch ms of the first day
 * endMs      Long     epoch ms of the last day
 * startDate  String   yyyy-MM-dd
 * endDate    String   yyyy-MM-dd
 * enabled    Boolean
 * items      List of
 *   name      String   display name
 *   quantity  Double
 *   unit      String   QuantityType name
 *   kcal      Int      energy the item logs
 *   food      Map      food definition, as in the food journal
 * ```
 */
internal object RoutineCodec {

    private val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    fun itemPayload(i: AutoRoutineItem): Map<String, Any> {
        val food = Food(i.foodName, i.calories, i.weightInfo, i.nutrientInfo, i.displayTitle)
        return compact(
            "name" to food.effectiveDisplayName(),
            "quantity" to i.quantity,
            "unit" to i.quantityType.name,
            "kcal" to i.entryCalories,
            "food" to FoodCodec.definition(food),
        )
    }

    fun parseItem(v: Any?): AutoRoutineItem? {
        val m = map(v) ?: return null
        val food = FoodCodec.parseDefinition(m["food"]) ?: return null
        return AutoRoutineItem(
            id = null,
            routineId = 0L,
            foodName = food.foodName,
            calories = food.calories,
            entryCalories = int(m["kcal"]) ?: 0,
            quantity = dbl(m["quantity"]) ?: return null,
            quantityType = enumByName<QuantityType>(m["unit"]) ?: return null,
            weightInfo = food.weightInfo,
            nutrientInfo = food.nutrientInfo,
            displayTitle = food.displayTitle,
        )
    }

    fun payload(rw: AutoRoutineWithItems, zone: TimeZone = TimeZone.getDefault()): Map<String, Any> {
        val r = rw.routine
        return compact(
            "name" to r.name,
            "hour" to r.hour,
            "minute" to r.minute,
            "time" to "%02d:%02d".format(Locale.US, r.hour, r.minute),
            "daysMask" to r.daysOfWeek,
            "days" to DAY_NAMES.filterIndexed { bit, _ -> (r.daysOfWeek and (1 shl bit)) != 0 },
            "startMs" to r.startDate,
            "endMs" to r.endDate,
            "startDate" to CloudKeys.day(r.startDate, zone),
            "endDate" to CloudKeys.day(r.endDate, zone),
            "enabled" to r.isEnabled,
            "items" to rw.items.sortedBy { it.id ?: Long.MAX_VALUE }.map(::itemPayload),
        )
    }

    /** The routine (id unset) and its items (ids unset), or null if unusable. An item that can't be read is dropped. */
    fun parse(v: Any?): Pair<AutoRoutine, List<AutoRoutineItem>>? {
        val m = map(v) ?: return null
        val routine = AutoRoutine(
            id = null,
            name = str(m["name"]) ?: return null,
            hour = int(m["hour"]) ?: return null,
            minute = int(m["minute"]) ?: return null,
            daysOfWeek = int(m["daysMask"]) ?: return null,
            startDate = long(m["startMs"]) ?: return null,
            endDate = long(m["endMs"]) ?: return null,
            isEnabled = bool(m["enabled"]) ?: true,
        )
        return routine to JournalValues.list(m["items"]).mapNotNull(::parseItem)
    }

    fun key(r: AutoRoutine): String = CloudKeys.safe("%02d%02d %s".format(Locale.US, r.hour, r.minute, r.name.trim()))

    fun allPayload(routines: List<AutoRoutineWithItems>, zone: TimeZone = TimeZone.getDefault()): Map<String, Any> =
        ItemKeys.assign(
            routines,
            base = { key(it.routine) },
            tiebreak = compareBy<AutoRoutineWithItems>({ it.routine.daysOfWeek }, { it.routine.startDate }, { it.routine.id }),
        ).mapValues { (_, rw) -> payload(rw, zone) }

    fun parseAll(v: Any?): List<Pair<AutoRoutine, List<AutoRoutineItem>>> =
        map(v)?.values?.mapNotNull(::parse).orEmpty()
}
