package com.bruhascended.fitapp.repository

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import com.bruhascended.db.activity.ActivityEntryDatabase
import com.bruhascended.db.activity.ActivityEntryDatabaseFactory
import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.activity.entities.DayEntry
import androidx.health.connect.client.HealthConnectClient
import com.bruhascended.fitapp.health.ActivityImportMerge
import com.bruhascended.fitapp.health.HealthConnectActivitySync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.*
import kotlin.collections.HashSet
import kotlin.reflect.KProperty

class ActivityEntryRepository(
    private val context: Context
) {

    companion object {
        private var repository: ActivityEntryRepository? = null
    }

    class Delegate(
        private val context: Context
    ) {
        operator fun getValue(thisRef: Any?, property: KProperty<*>): ActivityEntryRepository {
            if (repository == null) {
                repository = ActivityEntryRepository(context)
            }
            return repository!!
        }
    }

    private val db: ActivityEntryDatabase = ActivityEntryDatabaseFactory(context).build()

    private val today
        get() = Calendar.getInstance().apply {
            set(Calendar.MILLISECOND, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.HOUR_OF_DAY, 0)
        }.time

    // periodic entry fun's
    fun insertDayEntries(periodicEntries: List<DayEntry>) =
        db.dayEntryManager().insertAll(periodicEntries)

    fun insertDayEntry(dayEntry: DayEntry) =
        db.dayEntryManager().insert(dayEntry)

    fun findDayEntryByStartTime(timeInMillis: Long) =
        db.dayEntryManager().findByStartTime(timeInMillis)

    private fun getStartOfDay(timeInMillis: Long): Long {
        return Calendar.getInstance().apply {
            setTimeInMillis(timeInMillis)
            set(Calendar.MILLISECOND, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.HOUR_OF_DAY, 0)
        }.timeInMillis
    }

    // activity entry fun's
    suspend fun writeEntry(entry: ActivityEntry) {
        val startOfDay = getStartOfDay(entry.startTime)
        val oldEntry = if (entry.id != null) db.entryManager().findById(entry.id!!) else null
        
        val generatedId = db.entryManager().insert(entry)
        if (entry.id == null) {
            entry.id = generatedId
        }
        
        val dayEntry = db.dayEntryManager().findByStartTime(startOfDay) 
            ?: DayEntry(startTime = startOfDay, totalCalories = 0f, totalDuration = 0L, totalDistance = 0.0, totalSteps = 0)
            
        val entries = db.entryManager().getTimeRangeSync(startOfDay, startOfDay + 24*60*60*1000L)
        dayEntry.totalCalories = entries.sumOf { it.calories.toDouble() }.toFloat()
        dayEntry.totalDuration = entries.sumOf { it.duration ?: 0L }
        
        val oldSteps = oldEntry?.steps ?: 0
        val newSteps = entry.steps ?: 0
        dayEntry.totalSteps = (dayEntry.totalSteps - oldSteps + newSteps).coerceAtLeast(0)
        
        val oldDistance = oldEntry?.distance ?: 0.0
        val newDistance = entry.distance ?: 0.0
        dayEntry.totalDistance = (dayEntry.totalDistance - oldDistance + newDistance).coerceAtLeast(0.0)
        
        db.dayEntryManager().insert(dayEntry)
    }

    fun findByStartTime(timeInMillis: Long) = db.entryManager().findByStartTime(timeInMillis)

    suspend fun deleteEntry(entry: ActivityEntry) {
        val startOfDay = getStartOfDay(entry.startTime)
        db.entryManager().delete(entry)
        
        val dayEntry = db.dayEntryManager().findByStartTime(startOfDay)
        if (dayEntry != null) {
            val entries = db.entryManager().getTimeRangeSync(startOfDay, startOfDay + 24*60*60*1000L)
            dayEntry.totalCalories = entries.sumOf { it.calories.toDouble() }.toFloat()
            dayEntry.totalDuration = entries.sumOf { it.duration ?: 0L }
            
            dayEntry.totalSteps = (dayEntry.totalSteps - (entry.steps ?: 0)).coerceAtLeast(0)
            dayEntry.totalDistance = (dayEntry.totalDistance - (entry.distance ?: 0.0)).coerceAtLeast(0.0)
            
            db.dayEntryManager().insert(dayEntry)
        }

        // Purge from Health Connect if connected
        try {
            if (entry.id != null) {
                val client = androidx.health.connect.client.HealthConnectClient.getOrCreate(context)
                val granted = client.permissionController.getGrantedPermissions()
                if (granted.containsAll(com.bruhascended.fitapp.health.HealthConnectPermissions.readPermissions)) {
                    com.bruhascended.fitapp.health.HealthConnectActivityExport.purgeClientActivityRecords(
                        client,
                        PreferencesRepository(context),
                        entry.id!!
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun loadActivityEntries(): Flow<PagingData<ActivityEntry>> {
        return Pager(
            PagingConfig(
                pageSize = 10,
                initialLoadSize = 10,
                prefetchDistance = 60,
                maxSize = 180,
            )
        ) {
            db.entryManager().loadAllPaged()
        }.flow
    }

    private fun loadLiveActivityEntries() = db.entryManager().loadAllLive()

    fun loadLiveSeparatorAt(date: Date) = db.getLiveDayEntryOf(date)

    fun loadLiveLastItems(): MutableLiveData<HashSet<Long>> {
        val liveLastIds = MutableLiveData<HashSet<Long>>()
        loadLiveActivityEntries().observeForever { all ->
            CoroutineScope(Dispatchers.IO).launch {
                val allArr = all.toTypedArray()
                val newIdSet = HashSet<Long>().apply {
                    if (allArr.isNotEmpty()) {
                        add(allArr.last().id!!)
                    }
                    if (allArr.size > 1) {
                        allArr.slice(0 until all.size - 1).forEachIndexed { ind, entry ->
                            if (entry.date != allArr[ind + 1].date) {
                                add(entry.id!!)
                            }
                        }
                    }
                }
                liveLastIds.postValue(newIdSet)
            }
        }
        return liveLastIds
    }

    fun loadLastWeekDayEntries(): LiveData<List<DayEntry>> {
        return db.getLiveDayEntryWeekly(today)
    }
    
    fun loadLastMonthDayEntries(): LiveData<List<DayEntry>> {
        return db.getLiveDayEntryMonthly(today)
    }

    fun loadRangeDayEntries(startDate: Date, endDate: Date) =
        db.getLiveDayRange(startDate, endDate)

    fun loadRangeDayEntriesSync(startDate: Date, endDate: Date): List<DayEntry> =
        db.dayEntryManager().getTimeRangeSync(startDate.time, endDate.time)

    fun loadRangeTotalEntry(startDate: Date, endDate: Date) =
        db.getLiveTotal(startDate, endDate)

    fun loadActivityEntriesRangeLive(startDate: Date, endDate: Date): LiveData<List<ActivityEntry>> =
        db.entryManager().getTimeRangeLive(startDate.time, endDate.time)

    fun loadActivityEntriesRangeSync(startDate: Date, endDate: Date): List<ActivityEntry> =
        db.entryManager().getTimeRangeSync(startDate.time, endDate.time)

    fun loadRangeDayEntriesFlow(startDate: Date, endDate: Date): Flow<List<DayEntry>> =
        db.dayEntryManager().getTimeRangeFlow(startDate.time, endDate.time)

    fun loadActivityEntriesRangeFlow(startDate: Date, endDate: Date): Flow<List<ActivityEntry>> =
        db.entryManager().getTimeRangeFlow(startDate.time, endDate.time)

    /**
     * Rebuilds the import window ([HealthConnectActivitySync.ImportResult.windowStartMillis]
     * onward) from Health Connect, keeping workouts logged in Fitter.
     *
     * Inside the window, rows imported from Health Connect (hcId set) and every day aggregate are
     * replaced. Rows logged in Fitter (hcId null) are never deleted: their steps, distance,
     * duration and calories are added back onto the rebuilt day aggregates, as [writeEntry]
     * accounts them. Rows and day aggregates older than the window are left as they are.
     */
    suspend fun replaceFromHealthConnect(client: HealthConnectClient) =
        withContext(Dispatchers.IO) {
            val result = HealthConnectActivitySync.importActivity(client, context)
            val from = result.windowStartMillis
            // A record overlapping the window's first midnight can still yield a slice or a day
            // before it. The next import would not delete those, so they would pile up.
            val importedRows = result.activityEntries.filter { it.startTime >= from }
            val hcDays = result.dayEntries.filter { it.startTime >= from }
            // One transaction, so observers never see the window between the delete and the
            // re-insert. As separate commits this rendered an empty journal mid-sync, and fired
            // the invalidation tracker once per statement.
            db.runInTransaction {
                db.entryManager().deleteImportedFromSync(from)
                db.dayEntryManager().deleteFromSync(from)
                if (importedRows.isNotEmpty()) {
                    db.entryManager().insertAll(importedRows)
                }
                val manualRows = db.entryManager().loadManualFromSync(from)
                val days = ActivityImportMerge.mergeDays(hcDays, manualRows, ::getStartOfDay)
                if (days.isNotEmpty()) {
                    db.dayEntryManager().insertAll(days)
                }
            }
        }

    /** Every row logged in Fitter rather than imported from Health Connect (hcId null). */
    fun loadManualEntriesSync(): List<ActivityEntry> = db.entryManager().loadManualSync()

    fun upsertFromHcRecord(entry: ActivityEntry) {
        val existing = entry.hcId?.let { db.entryManager().findByHcId(it) }
        if (existing != null) {
            entry.id = existing.id
        }
        db.entryManager().insert(entry)
    }

    fun deleteByHcId(hcId: String) {
        db.entryManager().deleteByHcId(hcId)
    }

    fun clearAllActivityData() {
        db.clearAllActivityData()
    }

}
