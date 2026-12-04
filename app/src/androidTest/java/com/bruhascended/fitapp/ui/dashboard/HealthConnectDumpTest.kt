package com.bruhascended.fitapp.ui.dashboard

import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class HealthConnectDumpTest {

    private val TAG = "HealthConnectDumpTest"

    @Test
    fun dumpHealthConnectData() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val client = HealthConnectClient.getOrCreate(context)
        
        // July 10, 2026 local time
        val zone = ZoneId.systemDefault()
        val start = Instant.parse("2026-07-09T18:30:00Z") // 2026-07-10 00:00:00 GMT+5:30
        val end = Instant.parse("2026-07-10T18:30:00Z") // 2026-07-11 00:00:00 GMT+5:30
        
        val range = TimeRangeFilter.between(start, end)
        
        Log.i(TAG, "=== HEALTH CONNECT DUMP FOR 2026-07-10 ===")
        
        val totalCaloriesRecords = client.readRecords(
            ReadRecordsRequest(TotalCaloriesBurnedRecord::class, range)
        ).records
        Log.i(TAG, "TotalCaloriesBurnedRecord count: ${totalCaloriesRecords.size}")
        totalCaloriesRecords.forEach { r ->
            Log.i(TAG, "  Total Calorie Record: start=${r.startTime} end=${r.endTime} kcal=${r.energy.inKilocalories} package=${r.metadata.dataOrigin.packageName}")
        }
        
        val activeCaloriesRecords = client.readRecords(
            ReadRecordsRequest(ActiveCaloriesBurnedRecord::class, range)
        ).records
        Log.i(TAG, "ActiveCaloriesBurnedRecord count: ${activeCaloriesRecords.size}")
        activeCaloriesRecords.forEach { r ->
            Log.i(TAG, "  Active Calorie Record: start=${r.startTime} end=${r.endTime} kcal=${r.energy.inKilocalories} package=${r.metadata.dataOrigin.packageName}")
        }
        
        val sessions = client.readRecords(
            ReadRecordsRequest(ExerciseSessionRecord::class, range)
        ).records
        Log.i(TAG, "ExerciseSessionRecord count: ${sessions.size}")
        sessions.forEach { s ->
            Log.i(TAG, "  Session: id=${s.metadata.id} start=${s.startTime} end=${s.endTime} title=${s.title} type=${s.exerciseType} package=${s.metadata.dataOrigin.packageName}")
        }
    }
}
