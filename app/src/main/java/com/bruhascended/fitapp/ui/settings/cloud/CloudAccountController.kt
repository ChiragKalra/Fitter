package com.bruhascended.fitapp.ui.settings.cloud

import android.content.Context
import android.text.format.DateUtils
import android.util.Log
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.cloud.CloudSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Drives the account row on Settings > Account & backup from [CloudSync.status].
 *
 * Signed out, the row offers Google sign-in. Signed in, its title is the account email, its
 * summary is the live sync state, and a tap opens Sync now / Sign out / Cancel.
 *
 * Construct it while the fragment is being constructed (a property initializer): it owns a
 * [CloudSignInHelper], which registers an ActivityResultLauncher. Then call [bind] from onCreate on
 * the cloud screen only.
 */
class CloudAccountController(private val fragment: PreferenceFragmentCompat) {

    companion object {
        const val KEY_ACCOUNT_ROW = "CLOUD_ACCOUNT"
        const val KEY_EXPLAINER_ROW = "CLOUD_EXPLAINER"
        private const val TAG = "CloudAccount"

        /** Re-renders "last synced 5 minutes ago" while the screen is open. */
        private const val RELATIVE_TIME_TICK_MS = 60_000L
    }

    private val signIn = CloudSignInHelper(fragment)
    private var accountRow: Preference? = null

    fun bind() {
        val ctx = fragment.requireContext()
        fragment.findPreference<Preference>(KEY_EXPLAINER_ROW)?.icon = CloudSettingsIcons.info(ctx)
        val row = fragment.findPreference<Preference>(KEY_ACCOUNT_ROW) ?: return
        accountRow = row
        row.icon = CloudSettingsIcons.account(ctx)
        row.setOnPreferenceClickListener {
            onAccountClicked()
            true
        }
        render()

        val app = ctx.applicationContext
        fragment.lifecycleScope.launch {
            fragment.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { refreshStatus(app) }
                launch { CloudSync.status.collect { render() } }
                launch { CloudBackupActions.signingIn.collect { render() } }
                launch {
                    while (isActive) {
                        delay(RELATIVE_TIME_TICK_MS)
                        render()
                    }
                }
            }
        }
    }

    /** refreshStatus may read stored state, so it stays off the main thread. */
    private suspend fun refreshStatus(app: Context) = withContext(Dispatchers.IO) {
        try {
            CloudSync.refreshStatus(app)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "CloudSync.refreshStatus failed", e)
        }
    }

    private fun render() {
        val row = accountRow ?: return
        val ctx = fragment.context ?: return
        val status = CloudSync.status.value
        if (status.state == CloudSync.State.SignedOut) {
            row.title = ctx.getString(R.string.cloud_account_sign_in_title)
            row.summary = ctx.getString(
                if (CloudBackupActions.signingIn.value) R.string.cloud_account_signing_in
                else R.string.cloud_account_sign_in_summary
            )
            return
        }
        row.title = accountTitle(ctx, status)
        row.summary = summaryFor(ctx, status)
    }

    private fun onAccountClicked() {
        val status = CloudSync.status.value
        if (status.state == CloudSync.State.SignedOut) {
            if (!CloudBackupActions.signingIn.value) signIn.launch()
        } else {
            showAccountDialog(status)
        }
    }

    private fun showAccountDialog(status: CloudSync.Status) {
        val ctx = fragment.context ?: return
        val app = ctx.applicationContext
        AlertDialog.Builder(ctx)
            .setTitle(accountTitle(ctx, status))
            .setMessage(summaryFor(ctx, status))
            .setPositiveButton(R.string.cloud_dialog_sync_now) { _, _ -> CloudBackupActions.syncNow(app) }
            .setNeutralButton(R.string.cloud_dialog_sign_out) { _, _ -> confirmSignOut() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmSignOut() {
        val ctx = fragment.context ?: return
        val app = ctx.applicationContext
        AlertDialog.Builder(ctx)
            .setTitle(R.string.cloud_sign_out_confirm_title)
            .setMessage(R.string.cloud_sign_out_confirm_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.cloud_dialog_sign_out) { _, _ -> CloudBackupActions.signOut(app) }
            .show()
    }

    private fun accountTitle(ctx: Context, status: CloudSync.Status): String =
        status.email?.takeIf { it.isNotBlank() }
            ?: ctx.getString(R.string.cloud_account_signed_in_fallback_title)

    private fun summaryFor(ctx: Context, status: CloudSync.Status): String = when (status.state) {
        CloudSync.State.Idle -> status.lastUploadAt
            ?.let { ctx.getString(R.string.cloud_account_backed_up, relativeTime(ctx, it)) }
            ?: ctx.getString(R.string.cloud_account_never_synced)

        CloudSync.State.Restoring -> ctx.getString(R.string.cloud_account_restoring)
        CloudSync.State.Uploading -> ctx.getString(R.string.cloud_account_uploading)
        CloudSync.State.Error -> status.message?.takeIf { it.isNotBlank() }
            ?: ctx.getString(R.string.cloud_account_error_fallback)

        CloudSync.State.SignedOut -> ctx.getString(R.string.cloud_account_sign_in_summary)
    }

    private fun relativeTime(ctx: Context, at: Long): String {
        val now = System.currentTimeMillis()
        // Also covers a timestamp slightly in the future from clock skew.
        if (now - at < DateUtils.MINUTE_IN_MILLIS) return ctx.getString(R.string.cloud_relative_just_now)
        return DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
    }
}
