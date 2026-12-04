package com.bruhascended.fitapp.cloud

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Keeps the user's cloud copy at `/fitter/{uid}` up to date, and restores from it once.
 *
 * Identity is the Firebase Auth uid of the user's Google account, so the same account on any
 * install, or in any other app in the same Firebase project, reaches the same data.
 *
 * Lifecycle:
 * 1. The first sign-in on an install ([onSignedIn]) downloads everything and merges it into the
 *    phone, then uploads.
 * 2. After that the phone is the source of truth. [requestSync] / [syncNow] upload only what
 *    changed since the last successful upload.
 */
object CloudSync {

    enum class State { SignedOut, Idle, Restoring, Uploading, Error }

    data class Status(
        val state: State,
        /** The signed-in Google account's email, or null when signed out. */
        val email: String? = null,
        /** When the last upload finished successfully (epoch ms), or null if never. */
        val lastUploadAt: Long? = null,
        /** A short, user-facing explanation for [State.Error]; null otherwise. */
        val message: String? = null,
    )

    private val _status = MutableStateFlow(Status(State.SignedOut))

    /** Observable sync status for the settings screen. Never blocks; safe to collect on the main thread. */
    val status: StateFlow<Status> = _status.asStateFlow()

    fun currentUid(): String? = FirebaseAuth.getInstance().currentUser?.uid

    /** Re-reads sign-in state and the last upload time into [status]. */
    fun refreshStatus(context: Context) {
        CloudSyncEngine.refreshStatus(context.applicationContext, _status)
    }

    /**
     * Call right after Firebase sign-in succeeds. Restores from the cloud if this is the first
     * sign-in for this account on this install, then uploads everything. Suspends until done.
     */
    suspend fun onSignedIn(context: Context) {
        CloudSyncEngine.onSignedIn(context.applicationContext, _status)
    }

    /** Uploads whatever changed. Returns false if signed out or the upload failed. Suspends until done. */
    suspend fun syncNow(context: Context): Boolean =
        CloudSyncEngine.syncNow(context.applicationContext, _status)

    /** Fire-and-forget upload, safe to call from anywhere (activity lifecycle, receivers). */
    fun requestSync(context: Context) {
        CloudSyncEngine.requestSync(context.applicationContext)
    }

    /**
     * Signs out of Firebase and Google. The cloud copy stays intact. Signing back in with the same
     * account on this install does NOT restore again; the phone keeps its data.
     */
    suspend fun signOut(context: Context) {
        CloudSyncEngine.signOut(context.applicationContext, _status)
    }
}
