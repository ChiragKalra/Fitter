package com.bruhascended.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.bruhascended.db.weight.WeightEntryDatabase
import com.bruhascended.db.weight.WeightEntryDatabaseFactory
import com.bruhascended.db.weight.entities.WeightEntry
import com.bruhascended.db.weight.types.WeightType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
class WeightEntryLocalTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        // The factory hands out a process-wide singleton shared with the running app, so the
        // instance must not be closed here — only its rows are cleared between tests.
        WeightEntryDatabaseFactory(context).allowMainThreadOperations(true).build()
            .entryManager().deleteAll()
    }

    @Test
    fun testSingletonDatabase() {
        val db1 = WeightEntryDatabaseFactory(context).allowMainThreadOperations(true).build()
        val db2 = WeightEntryDatabaseFactory(context).allowMainThreadOperations(true).build()
        assertSame("WeightEntryDatabaseFactory must return a singleton instance", db1, db2)
    }

    @Test
    fun testDeleteHealthConnectEntriesOnly() {
        val db = WeightEntryDatabaseFactory(context).allowMainThreadOperations(true).build()
        val dao = db.entryManager()

        // Clear existing data in case of reuse
        dao.deleteAll()

        // 1. Insert a manually logged weight (hcId == null)
        val manualEntry = WeightEntry(
            weight = 75.5,
            type = WeightType.Kilogram,
            timeInMillis = Calendar.getInstance().timeInMillis,
            hcId = null
        )
        val manualId = dao.insert(manualEntry)

        // 2. Insert a Health Connect logged weight (hcId != null)
        val hcEntry = WeightEntry(
            weight = 80.0,
            type = WeightType.Kilogram,
            timeInMillis = Calendar.getInstance().timeInMillis,
            hcId = "hc_record_id_123"
        )
        val hcId = dao.insert(hcEntry)

        // Verify insertion
        assertEquals(2, dao.loadAllSync().size)

        // 3. Perform sync delete
        dao.deleteHealthConnectEntries()

        // 4. Verify results: manual entry remains, Health Connect entry is deleted
        val remaining = dao.loadAllSync()
        assertEquals(1, remaining.size)
        assertEquals(manualId, remaining[0].id)
        assertEquals(75.5, remaining[0].weight, 0.01)
        assertEquals(null, remaining[0].hcId)
    }
}
