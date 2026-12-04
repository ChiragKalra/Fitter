package com.bruhascended.fitapp.ui.capturefood

import com.bruhascended.db.food.types.QuantityType
import org.json.JSONObject

class SmartCaptureProcessor {
    data class FoodDraft(
        val foodName: String,
        val quantity: Double,
        val quantityType: QuantityType,
        val calories: Double,
        val carbs: Double,
        val fat: Double,
        val protein: Double,
        val addedSugar: Double,
        val saturatedFat: Double,
        val sodium: Double,
        val thc: Double,
        val alcohol: Double,
    )

    fun parseGeminiResponse(response: String?): List<FoodDraft>? {
        val jsonText = response
            ?.trim()
            ?.removePrefix("```json")
            ?.removePrefix("```")
            ?.removeSuffix("```")
            ?.trim()
            ?: return null
        if (jsonText.isEmpty()) return null
        try {
            if (jsonText.startsWith("[")) {
                val array = org.json.JSONArray(jsonText)
                val list = mutableListOf<FoodDraft>()
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val draft = parseObject(obj)
                    if (draft != null) list.add(draft)
                }
                return list.takeIf { it.isNotEmpty() }
            } else {
                val obj = JSONObject(jsonText)
                if (obj.has("items")) {
                    val array = obj.optJSONArray("items")
                    if (array != null) {
                        val list = mutableListOf<FoodDraft>()
                        for (i in 0 until array.length()) {
                            val itemObj = array.optJSONObject(i) ?: continue
                            val draft = parseObject(itemObj)
                            if (draft != null) list.add(draft)
                        }
                        return list.takeIf { it.isNotEmpty() }
                    }
                }
                val draft = parseObject(obj)
                return if (draft != null) listOf(draft) else null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }

    private fun parseObject(obj: JSONObject): FoodDraft? {
        val foodName = obj.optString("food_name").trim()
        if (foodName.isEmpty()) return null
        return FoodDraft(
            foodName = foodName,
            quantity = obj.optDouble("quantity").takeIf { it > 0.0 } ?: 1.0,
            quantityType = parseQuantityType(obj.optString("quantity_type")),
            calories = optNonNegativeDouble(obj, "calories_kcal"),
            carbs = optNonNegativeDouble(obj, "carbs_g"),
            fat = optNonNegativeDouble(obj, "fat_g"),
            protein = optNonNegativeDouble(obj, "protein_g"),
            addedSugar = optNonNegativeDouble(obj, "added_sugar_g"),
            saturatedFat = optNonNegativeDouble(obj, "saturated_fat_g"),
            sodium = optNonNegativeDouble(obj, "sodium_mg"),
            thc = optNonNegativeDouble(obj, "thc_mg"),
            alcohol = optNonNegativeDouble(obj, "alcohol_ml"),
        )
    }

    private fun optNonNegativeDouble(obj: JSONObject, key: String): Double {
        return obj.optDouble(key, 0.0)
            .takeIf { it.isFinite() && it > 0.0 }
            ?: 0.0
    }

    private fun parseQuantityType(value: String): QuantityType {
        return QuantityType.values().firstOrNull {
            it.name.equals(value.trim(), ignoreCase = true)
        } ?: QuantityType.Serving
    }
}
