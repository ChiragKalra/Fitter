package com.bruhascended.fitapp.ui.capturefood

import com.bruhascended.db.food.types.QuantityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SmartCaptureProcessorTest {

    private val processor = SmartCaptureProcessor()

    @Test
    fun `parseGeminiResponse trims food_name and parses draft`() {
        val json =
            """{"food_name":"  1 cup of rice  ","quantity":1,"quantity_type":"Gram","calories_kcal":180,"carbs_g":40,"fat_g":0.5,"protein_g":4,"added_sugar_g":0}"""
        val drafts = processor.parseGeminiResponse(json)
        assertNotNull(drafts)
        assertEquals(1, drafts!!.size)
        val draft = drafts[0]
        assertEquals("1 cup of rice", draft.foodName)
        assertEquals(180.0, draft.calories, 0.001)
        assertEquals(QuantityType.Gram, draft.quantityType)
    }

    @Test
    fun `parseGeminiResponse parses unified food and substance fields`() {
        val json =
            """{"food_name":"joint and beer","quantity":1,"quantity_type":"Serving","calories_kcal":150,"carbs_g":12,"fat_g":0,"protein_g":1,"added_sugar_g":0,"saturated_fat_g":0.1,"sodium_mg":5.0,"thc_mg":10.0,"alcohol_ml":355.0}"""
        val drafts = processor.parseGeminiResponse(json)
        assertNotNull(drafts)
        assertEquals(1, drafts!!.size)
        val draft = drafts[0]
        assertEquals("joint and beer", draft.foodName)
        assertEquals(150.0, draft.calories, 0.001)
        assertEquals(0.1, draft.saturatedFat, 0.001)
        assertEquals(5.0, draft.sodium, 0.001)
        assertEquals(10.0, draft.thc, 0.001)
        assertEquals(355.0, draft.alcohol, 0.001)
    }

    @Test
    fun `parseGeminiResponse returns null when response is null`() {
        assertNull(processor.parseGeminiResponse(null))
    }

    @Test
    fun `parseGeminiResponse returns null for empty trimmed response`() {
        assertNull(processor.parseGeminiResponse(""))
        assertNull(processor.parseGeminiResponse("   "))
    }

    @Test
    fun `parseGeminiResponse unwraps fenced json blob`() {
        val inner =
            """{"food_name":"toast","quantity":2,"quantity_type":"Serving"}"""
        val wrapped = "```json\n$inner\n```"
        val drafts = processor.parseGeminiResponse(wrapped)
        assertNotNull(drafts)
        assertEquals(1, drafts!!.size)
        val draft = drafts[0]
        assertEquals("toast", draft.foodName)
        assertEquals(QuantityType.Serving, draft.quantityType)
    }

    @Test
    fun `parseGeminiResponse returns null when food_name missing`() {
        assertNull(processor.parseGeminiResponse("""{}"""))
    }
}
