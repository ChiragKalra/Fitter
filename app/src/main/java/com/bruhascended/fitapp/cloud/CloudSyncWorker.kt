package com.bruhascended.fitapp.cloud

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Background upload. Runs debounced after local changes and every 6 hours, network permitting.
 *
 * Goes through [CloudSync.syncNow], so it also completes a pending first-sign-in restore before it
 * uploads anything — the ordering that protects the cloud copy.
 */
class CloudSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (CloudSync.currentUid() == null) return Result.success()
        return if (CloudSync.syncNow(applicationContext)) Result.success() else Result.retry()
    }
}
