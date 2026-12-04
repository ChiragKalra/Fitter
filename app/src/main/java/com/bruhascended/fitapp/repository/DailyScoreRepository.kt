package com.bruhascended.fitapp.repository

import android.app.Application
import androidx.lifecycle.LiveData
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import com.bruhascended.db.score.DailyScoreDatabaseFactory
import com.bruhascended.db.score.entities.DailyScore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlin.reflect.KProperty

open class DailyScoreRepository(private val app: Application) {
    companion object {
        @Volatile private var instance: DailyScoreRepository? = null

        fun getInstance(app: Application): DailyScoreRepository {
            return instance ?: synchronized(this) {
                instance ?: DailyScoreRepository(app).also { instance = it }
            }
        }
    }

    class Delegate(private val app: Application) {
        operator fun getValue(thisRef: Any?, property: KProperty<*>): DailyScoreRepository {
            return getInstance(app)
        }
    }

    private val db = DailyScoreDatabaseFactory(app).build()
    private val dao = db.scoreDao()

    /** Upsert: replaces any existing entry for the same day. */
    open suspend fun writeEntry(score: DailyScore): Long = withContext(Dispatchers.IO) {
        // Preserve the existing row id so REPLACE doesn't create a duplicate.
        val existing = dao.findByDate(score.dateMillis)
        val toInsert = if (existing != null) score.copy(id = existing.id) else score
        dao.insert(toInsert)
    }

    suspend fun deleteEntry(score: DailyScore) = withContext(Dispatchers.IO) {
        dao.delete(score)
    }

    fun loadAllPaged(): Flow<PagingData<DailyScore>> = Pager(
        PagingConfig(pageSize = 20, initialLoadSize = 20, prefetchDistance = 40),
    ) { dao.loadAllPaged() }.flow

    fun loadAllLive(): LiveData<List<DailyScore>> = dao.loadAllLive()

    fun loadAllFlow(): Flow<List<DailyScore>> = dao.loadAllFlow()

    fun latestEntryLive(): LiveData<DailyScore?> = dao.latestLive()

    fun latestEntrySync(): DailyScore? = dao.latestSync()

    fun loadTimeRangeLive(startMillis: Long, endMillis: Long): LiveData<List<DailyScore>> =
        dao.getTimeRangeLive(startMillis, endMillis)

    fun loadTimeRangeFlow(startMillis: Long, endMillis: Long): Flow<List<DailyScore>> =
        dao.getTimeRangeFlow(startMillis, endMillis)

    fun loadTimeRangeSync(startMillis: Long, endMillis: Long): List<DailyScore> =
        dao.getTimeRangeSync(startMillis, endMillis)

    open suspend fun findByDate(dayStartMillis: Long): DailyScore? = withContext(Dispatchers.IO) {
        dao.findByDate(dayStartMillis)
    }

    fun hasScoreLoggedToday(): Boolean {
        val todayStart = DailyScore.dayStartMillis(System.currentTimeMillis())
        return dao.findByDate(todayStart) != null
    }
}
