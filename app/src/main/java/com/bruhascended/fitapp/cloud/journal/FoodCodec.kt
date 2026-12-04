package com.bruhascended.fitapp.cloud.journal

import com.bruhascended.db.food.entities.DayEntry
import com.bruhascended.db.food.entities.Entry
import com.bruhascended.db.food.entities.Food
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.food.entities.effectiveDisplayName
import com.bruhascended.db.food.types.MealType
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.food.types.QuantityType
import com.bruhascended.fitapp.cloud.CloudKeys
import com.bruhascended.fitapp.cloud.journal.JournalValues.compact
import com.bruhascended.fitapp.cloud.journal.JournalValues.dbl
import com.bruhascended.fitapp.cloud.journal.JournalValues.enumByName
import com.bruhascended.fitapp.cloud.journal.JournalValues.enumMapOf
import com.bruhascended.fitapp.cloud.journal.JournalValues.enumMapPayload
import com.bruhascended.fitapp.cloud.journal.JournalValues.int
import com.bruhascended.fitapp.cloud.journal.JournalValues.long
import com.bruhascended.fitapp.cloud.journal.JournalValues.map
import com.bruhascended.fitapp.cloud.journal.JournalValues.str
import java.util.TimeZone

/**
 * Food journal payloads.
 *
 * A food is defined per BASE AMOUNT, as in Room. The base is 1 g for foods from the nutrition
 * database, one unit of the chosen quantity for custom foods, and the whole meal for Health Connect
 * imports (logged as quantity 1 of `Gram`). `basePerUnit` says how many base amounts one unit of
 * each quantity is, and `gPerBase` gives grams of each nutrient per base amount. Every nutrient,
 * sodium included, is in grams, because that is how the app stores and exports them.
 *
 * Entry, `days/{date}/journal/food/entries/{key}`:
 * ```
 * name        String   display name
 * meal        String   MealType name, derived from the time (Room doesn't store it)
 * quantity    Double   in `unit`
 * unit        String   QuantityType name
 * kcal        Int      energy of this entry
 * nutrientsG  Map      NutrientType name -> grams in this entry (derived, rounded)
 * timeMs      Long     epoch ms
 * time        String   ISO-8601 with offset
 * source      String   "fitter" (logged in Fitter) | "healthConnect" (imported)
 * hcId        String?  Health Connect record id, for imported entries
 * food        Map      the food definition below, so the entry can be rebuilt exactly
 * ```
 * Food definition, and each value of `foods/{key}`:
 * ```
 * key          String  Room primary key (the food name; `hc:{id}` for HC imports)
 * name         String  display name (catalogue only)
 * title        String? display title, when it differs from the key
 * kcalPerBase  Double
 * basePerUnit  Map     QuantityType name -> base amounts per unit
 * gPerBase     Map     NutrientType name -> grams per base amount
 * ```
 */
internal object FoodCodec {

    const val SOURCE_FITTER = "fitter"
    const val SOURCE_HEALTH_CONNECT = "healthConnect"

    /** Room key prefix of the one-off foods the Health Connect importer creates per meal. */
    const val IMPORTED_FOOD_PREFIX = "hc:"

    private const val MAX_KEY_BYTES = 700

    fun isImportedFood(foodName: String): Boolean = foodName.startsWith(IMPORTED_FOOD_PREFIX)

    // ---- food definition ----

    fun definition(food: Food): Map<String, Any> = compact(
        "key" to food.foodName,
        "title" to food.displayTitle,
        "kcalPerBase" to food.calories,
        "basePerUnit" to enumMapPayload(food.weightInfo),
        "gPerBase" to enumMapPayload(food.nutrientInfo),
    )

    fun parseDefinition(v: Any?): Food? {
        val m = map(v) ?: return null
        val key = str(m["key"]) ?: return null
        return Food(
            foodName = key,
            calories = dbl(m["kcalPerBase"]) ?: 0.0,
            weightInfo = enumMapOf<QuantityType>(m["basePerUnit"]),
            nutrientInfo = enumMapOf<NutrientType>(m["gPerBase"]),
            displayTitle = str(m["title"]),
        )
    }

    // ---- entries ----

    fun entryPayload(fe: FoodEntry, zone: TimeZone = TimeZone.getDefault()): Map<String, Any> {
        val e = fe.entry
        val f = fe.food
        return compact(
            "name" to f.effectiveDisplayName(),
            "meal" to MealType.getMealTypeAt(e.timeInMillis).name,
            "quantity" to e.quantity,
            "unit" to e.quantityType.name,
            "kcal" to e.calories,
            "nutrientsG" to nutrientTotals(f, e)?.let { enumMapPayload(it, round = true) },
            "timeMs" to e.timeInMillis,
            "time" to CloudKeys.iso(e.timeInMillis, zone),
            "source" to if (e.hcId != null) SOURCE_HEALTH_CONNECT else SOURCE_FITTER,
            "hcId" to e.hcId,
            "food" to definition(f),
        )
    }

    /** The entry and its food, or null if the payload is unusable (e.g. a unit this build lacks). */
    fun parseEntry(v: Any?): Pair<Food, Entry>? {
        val m = map(v) ?: return null
        val food = parseDefinition(m["food"]) ?: return null
        val unit = enumByName<QuantityType>(m["unit"]) ?: return null
        val entry = Entry(
            calories = int(m["kcal"]) ?: 0,
            quantity = dbl(m["quantity"]) ?: return null,
            quantityType = unit,
            timeInMillis = long(m["timeMs"]) ?: return null,
            hcId = str(m["hcId"]),
        )
        return food to entry
    }

    /** Grams of each nutrient in this entry, as the day aggregate counts them; null when the unit is undefined. */
    fun nutrientTotals(food: Food, entry: Entry): Map<NutrientType, Double>? {
        val perUnit = food.weightInfo[entry.quantityType] ?: return null
        val amount = entry.quantity * perUnit
        return food.nutrientInfo.mapValues { (_, perBase) -> perBase * amount }
    }

    fun entryKeys(rows: List<FoodEntry>): LinkedHashMap<String, FoodEntry> = ItemKeys.assign(
        rows,
        base = { fe -> fe.entry.hcId?.let(ItemKeys::hc) ?: ItemKeys.time(fe.entry.timeInMillis) },
        tiebreak = compareBy<FoodEntry>(
            { it.food.foodName },
            { it.entry.quantityType.name },
            { it.entry.quantity },
            { it.entry.calories },
            { it.entry.hcId },
        ),
    )

    /** `{ date: { "entries": { key: entry } } }` for every day that has entries. */
    fun dayPayloads(rows: List<FoodEntry>, zone: TimeZone = TimeZone.getDefault()): Map<String, Map<String, Any>> =
        rows.groupBy { CloudKeys.day(it.entry.timeInMillis, zone) }
            .toSortedMap()
            .mapValues { (_, dayRows) ->
                mapOf("entries" to entryKeys(dayRows).mapValues { (_, fe) -> entryPayload(fe, zone) })
            }

    fun parseDay(v: Any?): List<Pair<Food, Entry>> =
        map(map(v)?.get("entries"))?.values?.mapNotNull(::parseEntry).orEmpty()

    // ---- catalogue ----

    /**
     * A Firebase-legal key for a food name. Names are percent-encoded; one too long for a key
     * (RTDB allows 768 bytes) is cut and suffixed with a hash. The exact name is in the payload.
     */
    fun catalogueKey(foodName: String): String {
        val safe = CloudKeys.safe(foodName)
        if (safe.toByteArray().size <= MAX_KEY_BYTES) return safe
        return CloudKeys.safe(foodName.take(80)) + "~" + JournalValues.shortHash(foodName)
    }

    /** The catalogue at `foods`: every food except the one-off Health Connect meal foods. */
    fun cataloguePayload(foods: Collection<Food>): Map<String, Any> =
        foods.asSequence()
            .filterNot { isImportedFood(it.foodName) }
            .sortedBy { it.foodName }
            .associate { f -> catalogueKey(f.foodName) to (definition(f) + ("name" to f.effectiveDisplayName())) }

    fun parseCatalogue(v: Any?): List<Food> =
        map(v)?.values?.mapNotNull(::parseDefinition)?.filterNot { isImportedFood(it.foodName) }.orEmpty()

    // ---- day totals ----

    /** A food day aggregate as `{ kcal, nutrientsG }`, or null for a day that nets to nothing. */
    fun dayTotalsPayload(d: DayEntry): Map<String, Any>? {
        val nutrients = enumMapPayload(d.nutrientInfo, round = true).filterValues { (it as Double) != 0.0 }
        if (d.calories == 0 && nutrients.isEmpty()) return null
        return compact("kcal" to d.calories, "nutrientsG" to nutrients)
    }
}
