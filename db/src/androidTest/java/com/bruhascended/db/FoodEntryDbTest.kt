package com.bruhascended.db

import android.content.Context
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ApplicationProvider
import com.bruhascended.db.food.FoodEntryDatabase
import com.bruhascended.db.food.FoodEntryDatabaseFactory
import com.bruhascended.db.food.entities.Entry
import com.bruhascended.db.food.entities.Food
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.food.types.QuantityType
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.*


@RunWith(AndroidJUnit4::class)
class FoodEntryDbTest {
    private lateinit var db: FoodEntryDatabase

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = FoodEntryDatabaseFactory(context).allowMainThreadOperations(false).build()
    }

    @Test
    @Throws(Exception::class)
    fun foodDbTest() {
        val food = Food(
            foodName = "Apple",
            calories = 50.0,
        ).apply {
            weightInfo[QuantityType.Whole] = 1.0
        }

        // insertion test
        db.foodManager().insert(food)
        val byId = db.foodManager().findByName(food.foodName)
        assertEquals(food, byId)

        // deletion test
        db.foodManager().delete(food)
        val afterDelete = db.foodManager().findByName(food.foodName)
        assertEquals(afterDelete, null)
    }

    @Test
    @Throws(Exception::class)
    fun foodEntryDbTest() {
        val food = Food(
            foodName = "Mango",
            calories = 100.0,
        ).apply {
            weightInfo[QuantityType.Whole] = 1.0
        }

        val foodEntry = FoodEntry(
            entry = Entry(
                100,
                1.0,
                QuantityType.Whole,
                Calendar.getInstance().timeInMillis
            ),
            food = food
        )

        // insertion test
        val entryId = db.insertEntry(foodEntry)
        foodEntry.entry.entryId = entryId
        val first = db.loadFoodEntry().singleById(entryId)
        assertEquals(foodEntry, first)

        // deletion test
        db.deleteEntry(foodEntry)
        val afterDelete = db.loadFoodEntry().singleById(entryId)
        assertEquals(null, afterDelete)
    }

    @Test
    @Throws(Exception::class)
    fun foodTopNTest() {
        val foods = arrayListOf(
            Food(
                foodName = "Kiwi",
                calories = 100.0,
            ).apply {
                weightInfo[QuantityType.Whole] = 1.0
            },
            Food(
                foodName = "Apple",
                calories = 100.0,
            ).apply {
                weightInfo[QuantityType.Whole] = 1.0
            },
            Food(
                foodName = "Mango",
                calories = 100.0,
            ).apply {
                weightInfo[QuantityType.Whole] = 1.0
            },
            Food(
                foodName = "Pineapple",
                calories = 100.0,
            ).apply {
                weightInfo[QuantityType.Whole] = 1.0
            },
        )

        foods.forEach {
            db.foodManager().insert(it)
        }

        // topN test
        val returnedSet = db.foodManager().topNSync(4).toSet()
        val insertedSet = foods.toSet()
        assertEquals(insertedSet, returnedSet)
    }

    @Test
    @Throws(Exception::class)
    fun geminiCallRecordDbTest() {
        val record = com.bruhascended.db.food.entities.GeminiCallRecord(
            timestamp = System.currentTimeMillis(),
            promptType = "image_nutrition_estimation",
            model = "gemini-3.5-flash",
            inputTokens = 3000,
            outputTokens = 400,
            costInUsd = 0.0081,
            isFallbackTriggered = false,
            isBraveSearchUsed = true,
            status = "SUCCESS"
        )

        // insertion test
        val recordId = db.geminiCallRecordManager().insert(record)
        record.id = recordId
        val records = db.geminiCallRecordManager().loadAllSync()
        assertEquals(1, records.size)
        assertEquals(record, records[0])

        // deletion test
        db.geminiCallRecordManager().deleteAll()
        val recordsAfterDelete = db.geminiCallRecordManager().loadAllSync()
        assertEquals(0, recordsAfterDelete.size)
    }
}
