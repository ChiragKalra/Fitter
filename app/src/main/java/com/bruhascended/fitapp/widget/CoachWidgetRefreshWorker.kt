package com.bruhascended.fitapp.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.bruhascended.db.coach.entities.CoachSession
import com.bruhascended.fitapp.cloud.CloudSync
import com.bruhascended.fitapp.coach.CoachBackgroundAccess
import com.bruhascended.fitapp.repository.coachRepository

/**
 * Hourly, while a Coach widget is on the home screen: re-reads Health Connect when background
 * reads are allowed, then redraws.
 *
 * The redraw happens either way. Without background access the numbers stay as last read, but
 * "days left", the pace stretch and the Monday reset still move with the clock.
 */
class CoachWidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext
        if (!CoachWidgetUpdater.hasWidgets(app)) {
            CoachWidgetUpdater.cancelPeriodic(app)
            return Result.success()
        }
        val repo = app.coachRepository()
        if (repo.isEnabledBlocking()) {
            val before = repo.allSessionsBlocking().map(::comparable)
            // Back up only when a workout actually arrived or changed, not every hour.
            if (CoachBackgroundAccess.refreshIfAllowed(app) &&
                repo.allSessionsBlocking().map(::comparable) != before
            ) {
                CloudSync.requestSync(app)
            }
        }
        CoachWidgetUpdater.refresh(app)
        return Result.success()
    }

    /** A stored row minus what every refresh rewrites (row id, read time). */
    private fun comparable(row: CoachSession) = row.copy(id = 0L, evaluatedAtMillis = 0L)
}
