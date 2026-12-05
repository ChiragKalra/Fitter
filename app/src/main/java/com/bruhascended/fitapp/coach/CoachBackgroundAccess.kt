package com.bruhascended.fitapp.coach

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import com.bruhascended.fitapp.health.HealthConnectPermissions
import com.bruhascended.fitapp.repository.coachRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Whether the Coach may read Health Connect with no screen open, and the read itself.
 *
 * Background reads are a Health Connect FEATURE as well as a permission: where the feature is
 * missing, requesting the permission silently does nothing, so both are checked.
 */
object CoachBackgroundAccess {

    private const val TAG = "CoachBackgroundAccess"

    enum class Status { UNAVAILABLE, NOT_GRANTED, GRANTED }

    suspend fun status(context: Context): Status = withContext(Dispatchers.IO) {
        try {
            if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) {
                return@withContext Status.UNAVAILABLE
            }
            val client = HealthConnectClient.getOrCreate(context)
            val feature = client.features.getFeatureStatus(
                HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND
            )
            when {
                feature != HealthConnectFeatures.FEATURE_STATUS_AVAILABLE -> Status.UNAVAILABLE
                HealthConnectPermissions.backgroundReadPermission in
                    client.permissionController.getGrantedPermissions() -> Status.GRANTED
                else -> Status.NOT_GRANTED
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not check background access", e)
            Status.UNAVAILABLE
        }
    }

    /**
     * Re-reads the week if Fitter may read in the background. True when a read landed; false when
     * it was not allowed or failed, in which case the stored week stands.
     */
    suspend fun refreshIfAllowed(context: Context): Boolean {
        if (status(context) != Status.GRANTED) return false
        return try {
            context.coachRepository().refreshFromHealthConnect(HealthConnectClient.getOrCreate(context)) != null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Background Health Connect read failed", e)
            false
        }
    }
}
