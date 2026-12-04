package com.bruhascended.fitapp.repository

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import com.bruhascended.db.coach.CoachDatabaseFactory
import com.bruhascended.db.coach.entities.CoachSession
import com.bruhascended.fitapp.coach.CoachHealthReader
import com.bruhascended.fitapp.coach.CoachSnapshot
import com.bruhascended.fitapp.coach.CoachTime
import com.bruhascended.fitapp.coach.HrZones
import com.bruhascended.fitapp.coach.WeeklyCoach
import com.bruhascended.fitapp.coach.WeeklyTargets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.reflect.KProperty

/**
 * Owns the weekly Coach's stored sessions and the settings that drive it.
 *
 * Room is the source of truth for anything that must be instant or work without a foreground
 * activity: the widget and the behind-pace reminder read it rather than Health Connect, which may
 * refuse background reads.
 */
open class CoachRepository(private val app: Application) {

    companion object {
        private const val TAG = "CoachRepository"

        /**
         * Bump when what is stored per session changes; the next refresh then re-reads the whole
         * backfill window.
         */
        private const val DATA_VERSION = 1

        /** Weeks read on the first refresh, or whenever the stored history must be rebuilt. */
        const val BACKFILL_WEEKS = 12

        /** Evaluations closer together than this share one Health Connect read. */
        private const val COALESCE_WINDOW_MILLIS = 10_000L

        @Volatile
        private var instance: CoachRepository? = null

        fun getInstance(app: Application): CoachRepository =
            instance ?: synchronized(this) {
                instance ?: CoachRepository(app).also { instance = it }
            }
    }

    class Delegate(private val app: Application) {
        operator fun getValue(thisRef: Any?, property: KProperty<*>): CoachRepository =
            getInstance(app)
    }

    /**
     * Serialises Health Connect reads. Opening the app can trigger three at once (the main screen's
     * sync, the Coach tab and the widget), and a backfill reads twelve weeks of heart rate.
     */
    private val refreshMutex = Mutex()

    private val db = CoachDatabaseFactory(app).build()
    private val dao = db.coachSessionDao()
    private val prefs = PreferencesRepository(app)

    // ---- settings ----

    /** Blocking DataStore read; callers must already be off the main thread. */
    fun targetsBlocking(): WeeklyTargets {
        fun read(key: androidx.datastore.preferences.core.Preferences.Key<Long>, default: Int): Int =
            (prefs.getPreference(key) as? Long)?.toInt()
                ?.takeIf { it in WeeklyTargets.MIN_TARGET_MINUTES..WeeklyTargets.MAX_TARGET_MINUTES }
                ?: default
        return WeeklyTargets(
            strengthMinutes = read(PreferencesKeys.COACH_TARGET_STRENGTH_MIN, WeeklyTargets.DEFAULT_STRENGTH_MINUTES),
            zone3Minutes = read(PreferencesKeys.COACH_TARGET_ZONE3_MIN, WeeklyTargets.DEFAULT_ZONE3_MINUTES),
            zone2Minutes = read(PreferencesKeys.COACH_TARGET_ZONE2_MIN, WeeklyTargets.DEFAULT_ZONE2_MINUTES),
        )
    }

    /** The typed max HR, or null for automatic. */
    fun manualMaxHrBlocking(): Int? =
        (prefs.getPreference(PreferencesKeys.COACH_MAX_HR) as? Long)?.toInt()
            ?.takeIf { it in HrZones.MIN_MAX_HR..HrZones.MAX_MAX_HR }

    suspend fun targets(): WeeklyTargets = withContext(Dispatchers.IO) { targetsBlocking() }

    suspend fun manualMaxHr(): Int? = withContext(Dispatchers.IO) { manualMaxHrBlocking() }

    suspend fun saveTargets(targets: WeeklyTargets) = withContext(Dispatchers.IO) {
        prefs.updatePreference(PreferencesKeys.COACH_TARGET_STRENGTH_MIN, targets.strengthMinutes.toLong())
        prefs.updatePreference(PreferencesKeys.COACH_TARGET_ZONE3_MIN, targets.zone3Minutes.toLong())
        prefs.updatePreference(PreferencesKeys.COACH_TARGET_ZONE2_MIN, targets.zone2Minutes.toLong())
    }

    /** Null switches back to automatic. */
    suspend fun saveManualMaxHr(bpm: Int?) = withContext(Dispatchers.IO) {
        prefs.updatePreference(PreferencesKeys.COACH_MAX_HR, (bpm ?: 0).toLong())
    }

    fun isEnabledBlocking(): Boolean =
        prefs.getPreference(PreferencesKeys.COACH_ENABLED) as? Boolean ?: true

    fun lastEvaluatedBlocking(): Long =
        prefs.getPreference(PreferencesKeys.COACH_LAST_EVALUATED) as? Long ?: 0L

    /** Heart-rate access as of the last refresh. Assumed true until a refresh says otherwise. */
    fun hrAccessBlocking(): Boolean =
        prefs.getPreference(PreferencesKeys.COACH_HR_ACCESS) as? Boolean ?: true

    // ---- stored sessions ----

    fun sessionsFlow(): Flow<List<CoachSession>> = dao.loadAllFlow()

    /** Blocking read for the widget, reminder and cloud sections, which already run on IO. */
    fun allSessionsBlocking(): List<CoachSession> = dao.loadAllSync()

    fun sessionsInRangeBlocking(startMillis: Long, endMillis: Long): List<CoachSession> =
        dao.getRangeSync(startMillis, endMillis)

    /** Everything derived, from one read of the table and settings. Safe from a receiver or widget. */
    fun snapshotBlocking(nowMillis: Long = System.currentTimeMillis()): CoachSnapshot =
        snapshotOf(dao.loadAllSync(), nowMillis)

    /** Same as [snapshotBlocking] for rows the caller already holds, such as a Flow emission. */
    fun snapshotOf(sessions: List<CoachSession>, nowMillis: Long): CoachSnapshot =
        WeeklyCoach.snapshot(
            sessions = sessions,
            targets = targetsBlocking(),
            manualMaxHr = manualMaxHrBlocking(),
            nowMillis = nowMillis,
            hrAccess = hrAccessBlocking(),
            lastEvaluatedMillis = lastEvaluatedBlocking(),
        )

    suspend fun snapshot(nowMillis: Long = System.currentTimeMillis()): CoachSnapshot =
        withContext(Dispatchers.IO) { snapshotBlocking(nowMillis) }

    /**
     * Re-reads Health Connect: normally from the start of LAST week (so a late watch sync still
     * lands), or the whole [BACKFILL_WEEKS] when the stored history must be rebuilt.
     *
     * Returns null when Health Connect could not be read at all, so callers can tell "nothing
     * logged" from "could not look": the reminder must never claim you're behind because a read
     * failed.
     */
    suspend fun refreshFromHealthConnect(
        client: HealthConnectClient,
        nowMillis: Long = System.currentTimeMillis(),
    ): CoachSnapshot? = withContext(Dispatchers.IO) { refreshMutex.withLock {
        val lastEvaluated = lastEvaluatedBlocking()
        val hrAccess = try {
            CoachHealthReader.hasHeartRateAccess(client)
        } catch (e: Exception) {
            Log.w(TAG, "Could not read granted permissions", e)
            return@withLock null
        }
        val signature = "v$DATA_VERSION|hr=$hrAccess"
        val storedSignature = prefs.getPreference(PreferencesKeys.COACH_BACKFILL_SIGNATURE) as? String
        val rebuild = storedSignature != signature || dao.earliestStartSync() == null

        // A caller that queued behind a refresh which just finished reuses its result.
        if (!rebuild && nowMillis - lastEvaluated in 0 until COALESCE_WINDOW_MILLIS) {
            return@withLock snapshotBlocking(nowMillis)
        }

        val currentWeek = CoachTime.weekStart(nowMillis)
        val from = if (rebuild) {
            CoachTime.addWeeks(currentWeek, -(BACKFILL_WEEKS - 1))
        } else {
            CoachTime.addWeeks(currentWeek, -1)
        }
        val rows = try {
            CoachHealthReader.read(
                client = client,
                fromMillis = from,
                toMillis = nowMillis,
                excludePackage = app.packageName,
                withHeartRate = hrAccess,
                nowMillis = nowMillis,
            )
        } catch (e: Exception) {
            Log.w(TAG, "Health Connect read failed; keeping the last stored weeks", e)
            return@withLock null
        }

        dao.replaceFrom(from, rows)
        prefs.updatePreference(PreferencesKeys.COACH_LAST_EVALUATED, nowMillis)
        prefs.updatePreference(PreferencesKeys.COACH_HR_ACCESS, hrAccess)
        if (rebuild) prefs.updatePreference(PreferencesKeys.COACH_BACKFILL_SIGNATURE, signature)
        Log.i(TAG, "refreshed ${rows.size} session(s) from ${if (rebuild) "a full backfill" else "last week on"}; hr=$hrAccess")
        snapshotBlocking(nowMillis)
    } }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        db.clearAll()
        prefs.updatePreference(PreferencesKeys.COACH_BACKFILL_SIGNATURE, "")
    }
}

/** Convenience for the receivers and widget, which only hold a [Context]. */
fun Context.coachRepository(): CoachRepository =
    CoachRepository.getInstance(applicationContext as Application)
