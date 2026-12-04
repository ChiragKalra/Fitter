package com.bruhascended.fitapp.ui.settings.cloud

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.bruhascended.fitapp.R
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.auth.api.signin.GoogleSignInStatusCodes
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider

/**
 * Google sign-in into Firebase Auth for cloud backup: the same recipe as ui/friends/AuthHelper
 * (web client id token, then signInWithCredential) without its Friends username flow.
 *
 * Construct it while the fragment is being constructed (a property initializer): it registers an
 * ActivityResultLauncher, which is only allowed before the fragment is created.
 *
 * Everything after the account picker returns uses the application context, so the Firebase
 * sign-in, and the restore that [CloudBackupActions.onSignedIn] starts, finish even if the user
 * leaves Settings meanwhile. Every failure ends in a toast.
 */
internal class CloudSignInHelper(private val fragment: Fragment) {

    private companion object {
        const val TAG = "CloudSignIn"
    }

    /** Guards against a double tap opening two pickers. */
    private var pickerOpen = false

    private val launcher = fragment.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        pickerOpen = false
        val app = fragment.context?.applicationContext ?: return@registerForActivityResult
        onPickerResult(app, result)
    }

    fun launch() {
        if (pickerOpen) return
        val ctx = fragment.context ?: return
        val app = ctx.applicationContext
        val client = try {
            val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestIdToken(ctx.getString(R.string.web_client_id).trim())
                .requestEmail()
                .build()
            GoogleSignIn.getClient(ctx, options)
        } catch (e: Exception) {
            Log.e(TAG, "Could not build the Google sign-in client", e)
            toast(app, app.getString(R.string.cloud_error_launch))
            return
        }
        pickerOpen = true
        // Forget any Google account cached by an earlier sign-in, so the picker always opens and
        // the user chooses which account to back up to instead of silently getting the last one.
        client.signOut().addOnCompleteListener {
            if (!fragment.isAdded) {
                pickerOpen = false
                return@addOnCompleteListener
            }
            try {
                launcher.launch(client.signInIntent)
            } catch (e: Exception) {
                pickerOpen = false
                Log.e(TAG, "Could not open the Google account picker", e)
                toast(app, app.getString(R.string.cloud_error_launch))
            }
        }
    }

    private fun onPickerResult(app: Context, result: ActivityResult) {
        val data = result.data
        if (data == null) {
            Log.w(TAG, "Google sign-in returned no data: resultCode=${result.resultCode}")
            toast(app, app.getString(R.string.cloud_error_cancelled))
            return
        }

        val account = try {
            GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException::class.java)
        } catch (e: ApiException) {
            Log.e(TAG, "Google sign-in failed: statusCode=${e.statusCode}", e)
            toast(app, googleErrorText(app, e.statusCode))
            return
        } catch (e: Exception) {
            Log.e(TAG, "Google sign-in failed", e)
            toast(app, app.getString(R.string.cloud_error_generic, e.localizedMessage ?: e.javaClass.simpleName))
            return
        }

        val idToken = account?.idToken?.trim().orEmpty()
        if (idToken.isEmpty()) {
            Log.e(TAG, "Google sign-in returned no idToken; check web_client_id against Firebase")
            toast(app, app.getString(R.string.cloud_error_no_token))
            return
        }

        CloudBackupActions.markSigningIn(true)
        FirebaseAuth.getInstance()
            .signInWithCredential(GoogleAuthProvider.getCredential(idToken, null))
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val email = task.result?.user?.email ?: account.email
                    toast(
                        app,
                        if (email.isNullOrBlank()) app.getString(R.string.cloud_toast_signed_in_no_email)
                        else app.getString(R.string.cloud_toast_signed_in, email),
                    )
                    CloudBackupActions.onSignedIn(app)
                } else {
                    CloudBackupActions.markSigningIn(false)
                    val e = task.exception
                    Log.e(TAG, "Firebase signInWithCredential failed", e)
                    toast(app, firebaseErrorText(app, e))
                }
            }
    }

    private fun googleErrorText(app: Context, statusCode: Int): String = when (statusCode) {
        GoogleSignInStatusCodes.SIGN_IN_CANCELLED, CommonStatusCodes.CANCELED ->
            app.getString(R.string.cloud_error_cancelled)

        // 10: the signing certificate's SHA-1 or the web client id is not registered in Firebase.
        CommonStatusCodes.DEVELOPER_ERROR -> app.getString(R.string.cloud_error_developer)

        CommonStatusCodes.NETWORK_ERROR -> app.getString(R.string.cloud_error_network)

        GoogleSignInStatusCodes.SIGN_IN_FAILED -> app.getString(R.string.cloud_error_sign_in_failed)

        else -> app.getString(R.string.cloud_error_api, statusCode)
    }

    private fun firebaseErrorText(app: Context, e: Exception?): String = when {
        e is FirebaseNetworkException -> app.getString(R.string.cloud_error_firebase_network)
        e?.localizedMessage.isNullOrBlank() -> app.getString(R.string.cloud_error_firebase_generic)
        else -> app.getString(R.string.cloud_error_firebase, e?.localizedMessage)
    }

    private fun toast(app: Context, text: String) {
        Toast.makeText(app, text, Toast.LENGTH_LONG).show()
    }
}
