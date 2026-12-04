package com.bruhascended.fitapp.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class UpdateUserWorker(private val context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    companion object {
        const val WORK_NAME = "PERIODIC_USER_UPDATE_WORK"
    }

    /**
     * Retired: this published daily/weekly/monthly activity totals to `users/{uid}`, which any
     * signed-in account could read. Nothing enqueues it any more; a request left queued by an older
     * build finishes here without uploading.
     */
    override suspend fun doWork(): Result = Result.success()
}
