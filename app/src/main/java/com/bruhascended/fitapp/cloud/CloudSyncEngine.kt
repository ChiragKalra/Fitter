package com.bruhascended.fitapp.cloud

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.cloud.journal.JournalSections
import com.bruhascended.fitapp.firebase.FIREBASE_URL
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.database.DatabaseException
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** Implementation behind [CloudSync]. */
internal object CloudSyncEngine {

    private const val TAG = "CloudSync"
    private const val ROOT = "fitter"

    /** Bumped when the cloud layout changes incompatibly. Readers should check `meta/schemaVersion`. */
    const val SCHEMA_VERSION = 1

    /** Paths per multi-path write. Keeps each request well under RTDB's size limit. */
    private const val MAX_PATHS_PER_WRITE = 120
    private const val NETWORK_TIMEOUT_MILLIS = 90_000L

    private const val WORK_NOW = "cloud_sync_now"
    private const val WORK_PERIODIC = "cloud_sync_periodic"

    /** One sync at a time, process-wide: a restore racing an upload is exactly the data-loss case. */
    private val mutex = Mutex()

    private fun db(): FirebaseDatabase = FirebaseDatabase.getInstance(FIREBASE_URL)
    private fun user(): FirebaseUser? = FirebaseAuth.getInstance().currentUser

    /**
     * Every section, in RESTORE order: settings first (so thresholds and the plan are in place),
     * then the journal, then derived data.
     */
    private fun sections(): List<CloudSection> =
        CoreSections.settings() + JournalSections.all() + CoreSections.derived()

    // ---- status ----

    fun refreshStatus(context: Context, status: MutableStateFlow<CloudSync.Status>) {
        val u = user()
        if (u == null) {
            status.value = CloudSync.Status(CloudSync.State.SignedOut)
            return
        }
        val last = CloudSyncState.get(context).lastUploadAt(u.uid)
        val cur = status.value
        status.value = if (cur.state == CloudSync.State.Restoring || cur.state == CloudSync.State.Uploading) {
            cur.copy(email = u.email, lastUploadAt = last)
        } else {
            CloudSync.Status(
                state = if (cur.state == CloudSync.State.Error && cur.email == u.email) cur.state else CloudSync.State.Idle,
                email = u.email,
                lastUploadAt = last,
                message = if (cur.state == CloudSync.State.Error) cur.message else null,
            )
        }
    }

    // ---- entry points ----

    suspend fun onSignedIn(context: Context, status: MutableStateFlow<CloudSync.Status>) {
        ensurePeriodic(context)
        run(context, status)
    }

    suspend fun syncNow(context: Context, status: MutableStateFlow<CloudSync.Status>): Boolean =
        run(context, status)

    fun requestSync(context: Context) {
        if (user() == null) return
        // Debounced: repeated triggers (app backgrounded, a coach refresh, a reminder) collapse into
        // one upload shortly after the last of them.
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_NOW,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<CloudSyncWorker>()
                .setInitialDelay(20, TimeUnit.SECONDS)
                .setConstraints(networkConstraint())
                .build(),
        )
        ensurePeriodic(context)
    }

    fun ensurePeriodic(context: Context) {
        if (user() == null) return
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<CloudSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(networkConstraint())
                .build(),
        )
    }

    private fun networkConstraint() =
        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    suspend fun signOut(context: Context, status: MutableStateFlow<CloudSync.Status>) {
        mutex.withLock {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NOW)
            WorkManager.getInstance(context).cancelUniqueWork(WORK_PERIODIC)
            FirebaseAuth.getInstance().signOut()
            runCatching {
                val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestIdToken(context.getString(R.string.web_client_id).trim())
                    .requestEmail()
                    .build()
                GoogleSignIn.getClient(context, gso).signOut().await()
            }.onFailure { Log.w(TAG, "Google sign-out failed; Firebase is signed out regardless", it) }
            status.value = CloudSync.Status(CloudSync.State.SignedOut)
        }
    }

    // ---- the sync ----

    private suspend fun run(context: Context, status: MutableStateFlow<CloudSync.Status>): Boolean =
        mutex.withLock {
            val u = user()
            if (u == null) {
                status.value = CloudSync.Status(CloudSync.State.SignedOut)
                return@withLock false
            }
            val state = CloudSyncState.get(context)
            try {
                // NEVER upload for an account until this install has restored from it. A fresh
                // install already holds a Health Connect import, so uploading first would overwrite
                // the cloud copy of the user's real journal with a near-empty one.
                if (!state.hasRestored(u.uid)) {
                    status.value = CloudSync.Status(CloudSync.State.Restoring, u.email, state.lastUploadAt(u.uid))
                    restore(context, u.uid)
                    state.markRestored(u.uid)
                }
                status.value = CloudSync.Status(CloudSync.State.Uploading, u.email, state.lastUploadAt(u.uid))
                val sent = upload(context, u, state)
                status.value = CloudSync.Status(CloudSync.State.Idle, u.email, state.lastUploadAt(u.uid))
                Log.i(TAG, "sync complete: $sent path(s) changed")
                true
            } catch (e: Exception) {
                Log.w(TAG, "sync failed", e)
                status.value = CloudSync.Status(
                    CloudSync.State.Error, u.email, state.lastUploadAt(u.uid), describe(e),
                )
                false
            }
        }

    private class RestoreFailed(val sections: List<String>, cause: Throwable?) :
        Exception("Restore failed for: ${sections.joinToString()}", cause)

    /**
     * Downloads the account's whole cloud copy and hands each section its share.
     *
     * If ANY section fails, this throws. The install is then not marked restored and nothing is
     * uploaded, so the next attempt retries the restore rather than overwriting the cloud. Sections
     * therefore have to be safe to restore twice, which merge-without-duplicates guarantees.
     */
    private suspend fun restore(context: Context, uid: String) {
        val snap = withTimeout(NETWORK_TIMEOUT_MILLIS) {
            db().getReference(ROOT).child(uid).get().await()
        }
        @Suppress("UNCHECKED_CAST")
        val root = snap.value as? Map<String, Any?>
        if (root == null) {
            Log.i(TAG, "no cloud copy for this account yet; nothing to restore")
            return
        }
        @Suppress("UNCHECKED_CAST")
        val days = root["days"] as? Map<String, Any?> ?: emptyMap()
        Log.i(TAG, "restoring: ${days.size} day(s) from the cloud")

        val failed = mutableListOf<String>()
        var firstError: Throwable? = null
        for (section in sections()) {
            try {
                when (section) {
                    is RootSection -> section.restore(context, valueAt(root, section.path))
                    is DaySection -> {
                        val byDate = LinkedHashMap<String, Any?>()
                        for ((date, day) in days) {
                            @Suppress("UNCHECKED_CAST")
                            valueAt(day as? Map<String, Any?>, section.path)?.let { byDate[date] = it }
                        }
                        if (byDate.isNotEmpty()) section.restore(context, byDate)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "restore failed for ${section.path}", e)
                failed += section.path
                if (firstError == null) firstError = e
            }
        }
        if (failed.isNotEmpty()) throw RestoreFailed(failed, firstError)
    }

    /** Uploads every changed payload. Returns how many paths were written or deleted. */
    private suspend fun upload(context: Context, u: FirebaseUser, state: CloudSyncState): Int {
        val uid = u.uid
        val known = state.hashes(uid)
        val all = sections()
        requireDisjointPaths(all)

        val updates = LinkedHashMap<String, Any?>()
        val hashFor = LinkedHashMap<String, Pair<String, String?>>() // cloud path -> (hash key, hash)

        for (section in all) {
            when (section) {
                is RootSection -> {
                    // A section that can't be read this time is skipped whole: never delete on failure.
                    val result = runCatching { section.collect(context) }
                    if (result.isFailure) {
                        Log.w(TAG, "collect failed: ${section.path}", result.exceptionOrNull())
                        continue
                    }
                    val value = result.getOrNull()
                    val key = "r|${section.path}"
                    val h = value?.let(CloudSyncState::hashOf)
                    if (known[key] != h) {
                        updates[section.path] = value
                        hashFor[section.path] = key to h
                    }
                }

                is DaySection -> {
                    val result = runCatching { section.collect(context) }
                    if (result.isFailure) {
                        Log.w(TAG, "collect failed: ${section.path}", result.exceptionOrNull())
                        continue
                    }
                    val batch = result.getOrThrow()
                    val prefix = "d|${section.path}|"
                    for ((date, payload) in batch.byDate) {
                        val key = prefix + date
                        val h = CloudSyncState.hashOf(payload)
                        if (known[key] != h) {
                            val path = "days/$date/${section.path}"
                            updates[path] = payload
                            hashFor[path] = key to h
                        }
                    }
                    for (key in known.keys) {
                        if (!batch.deleteMissing) break
                        if (!key.startsWith(prefix)) continue
                        val date = key.removePrefix(prefix)
                        if (date !in batch.byDate && covers(batch, date)) {
                            val path = "days/$date/${section.path}"
                            updates[path] = null
                            hashFor[path] = key to null
                        }
                    }
                }
            }
        }

        val ref = db().getReference(ROOT).child(uid)
        val entries = updates.entries.toList()
        for (chunk in entries.chunked(MAX_PATHS_PER_WRITE)) {
            withTimeout(NETWORK_TIMEOUT_MILLIS) {
                ref.updateChildren(chunk.associate { it.key to it.value }).await()
            }
            // Commit per chunk, so a failure part-way loses only the unsent remainder.
            state.commit(
                uid,
                chunk.associate { e -> hashFor.getValue(e.key).let { (k, h) -> k to h } },
                System.currentTimeMillis(),
            )
        }

        // Written last and every time, so meta/lastUploadAt means "everything up to here is in".
        withTimeout(NETWORK_TIMEOUT_MILLIS) {
            ref.child("meta").setValue(meta(context, u)).await()
        }
        state.commit(uid, emptyMap(), System.currentTimeMillis())
        all.forEach { (it as? UploadAware)?.let { s -> runCatching { s.onUploaded(context) } } }
        return entries.size
    }

    private fun meta(context: Context, u: FirebaseUser): Map<String, Any?> = mapOf(
        "schemaVersion" to SCHEMA_VERSION,
        "email" to u.email,
        "displayName" to u.displayName,
        "lastUploadAt" to ServerValue.TIMESTAMP,
        "timezone" to TimeZone.getDefault().id,
        "device" to "${Build.MANUFACTURER} ${Build.MODEL}",
        "androidSdk" to Build.VERSION.SDK_INT,
        "appVersion" to runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull(),
    )

    private fun covers(batch: DayBatch, date: String): Boolean =
        (batch.coveredFrom == null || date >= batch.coveredFrom) &&
            (batch.coveredTo == null || date <= batch.coveredTo)

    /** Walks a slash-separated [path] into nested maps. */
    private fun valueAt(root: Map<String, Any?>?, path: String): Any? {
        var node: Any? = root
        for (segment in path.split('/')) {
            node = (node as? Map<*, *>)?.get(segment) ?: return null
        }
        return node
    }

    /**
     * Multi-path writes are rejected if one path is an ancestor of another, and two sections sharing
     * a path would overwrite each other. Both are programming errors, so fail loudly.
     */
    private fun requireDisjointPaths(all: List<CloudSection>) {
        fun check(paths: List<String>) {
            for (i in paths.indices) for (j in paths.indices) {
                if (i == j) continue
                val a = paths[i]
                val b = paths[j]
                if (a == b || b.startsWith("$a/")) error("Cloud section paths overlap: '$a' and '$b'")
            }
        }
        check(all.filterIsInstance<DaySection>().map { it.path })
        // "meta" and "days" are reserved at the root.
        check(all.filterIsInstance<RootSection>().map { it.path } + listOf("meta", "days"))
    }

    private fun describe(e: Throwable): String = when {
        e is RestoreFailed ->
            "Couldn't restore ${e.sections.joinToString()} yet. Nothing was uploaded; will retry."
        e is DatabaseException && e.message?.contains("Permission denied", true) == true ->
            "The cloud refused the write (permission denied)."
        e is kotlinx.coroutines.TimeoutCancellationException ->
            "No connection to the cloud. Will retry."
        else -> e.message ?: e.javaClass.simpleName
    }
}
