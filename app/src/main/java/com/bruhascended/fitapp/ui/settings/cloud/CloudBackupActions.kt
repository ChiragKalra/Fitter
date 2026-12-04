package com.bruhascended.fitapp.ui.settings.cloud

import android.content.Context
import android.util.Log
import android.widget.Toast
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.cloud.CloudSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The account actions behind Settings > Account & backup, run on an application-lifetime scope.
 *
 * Not lifecycleScope: the first sign-in on an install restores everything from the cloud and then
 * uploads, and cancelling that halfway because the user left Settings would leave the phone
 * half-restored. Every call takes the application context for the same reason. Results are
 * reported with toasts, which still show once the screen is gone.
 */
internal object CloudBackupActions {

    private const val TAG = "CloudBackupActions"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _signingIn = MutableStateFlow(false)

    /**
     * True from the moment Google hands back an account until [CloudSync.onSignedIn] returns, so
     * the account row can say "Signing in…" while CloudSync still reports SignedOut.
     */
    val signingIn: StateFlow<Boolean> = _signingIn.asStateFlow()

    fun markSigningIn(inProgress: Boolean) {
        _signingIn.value = inProgress
    }

    /** Call right after Firebase sign-in succeeds. Restores (first sign-in only), then uploads. */
    fun onSignedIn(app: Context) {
        _signingIn.value = true
        scope.launch {
            try {
                CloudSync.onSignedIn(app)
                val status = CloudSync.status.value
                when (status.state) {
                    CloudSync.State.Idle -> toast(app, app.getString(R.string.cloud_toast_backup_complete))
                    CloudSync.State.Error -> toast(app, failureText(app, status.message))
                    else -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Restore/upload after sign-in failed", e)
                toast(app, failureText(app, e.localizedMessage))
            } finally {
                _signingIn.value = false
            }
        }
    }

    fun syncNow(app: Context) {
        val state = CloudSync.status.value.state
        if (state == CloudSync.State.Restoring || state == CloudSync.State.Uploading) {
            Toast.makeText(app, R.string.cloud_toast_sync_busy, Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            try {
                if (CloudSync.syncNow(app)) {
                    toast(app, app.getString(R.string.cloud_toast_sync_done))
                } else {
                    toast(app, failureText(app, CloudSync.status.value.message))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Sync now failed", e)
                toast(app, failureText(app, e.localizedMessage))
            }
        }
    }

    /** Signs out of Firebase and Google. The cloud copy is kept. */
    fun signOut(app: Context) {
        scope.launch {
            try {
                CloudSync.signOut(app)
                toast(app, app.getString(R.string.cloud_toast_signed_out))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Sign out failed", e)
                toast(
                    app,
                    app.getString(
                        R.string.cloud_toast_sign_out_failed,
                        e.localizedMessage ?: e.javaClass.simpleName,
                    ),
                )
            }
        }
    }

    private fun failureText(app: Context, message: String?): String =
        if (message.isNullOrBlank()) {
            app.getString(R.string.cloud_toast_sync_failed_generic)
        } else {
            app.getString(R.string.cloud_toast_sync_failed, message)
        }

    private suspend fun toast(app: Context, text: String) = withContext(Dispatchers.Main) {
        Toast.makeText(app, text, Toast.LENGTH_LONG).show()
    }
}
