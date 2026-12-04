package com.bruhascended.fitapp.health

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord

/** Health Connect read/write scopes used by Fitter. */
object HealthConnectPermissions {

    val readPermissions: Set<String> = linkedSetOf(
        HealthPermission.getReadPermission(NutritionRecord::class),
        HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(DistanceRecord::class),
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(WeightRecord::class),
    )

    val writePermissions: Set<String> = linkedSetOf(
        HealthPermission.getWritePermission(NutritionRecord::class),
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(ActiveCaloriesBurnedRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
        HealthPermission.getWritePermission(StepsRecord::class),
        HealthPermission.getWritePermission(WeightRecord::class),
        // Without this Health Connect hides anything older than 30 days before first grant.
        HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY,
    )

    /**
     * Always pass this to [androidx.health.connect.client.PermissionController] when opening the
     * system sheet. Requesting [writePermissions] alone can show only Nutrition on some devices
     * and is easy to misread as dropping activity/weight access even though [readPermissions] are
     * still declared in the manifest.
     */
    val allPermissions: Set<String> = readPermissions + writePermissions

    /**
     * Heart rate, read only by the Coach to turn cardio time into zone 2 / zone 3+ minutes.
     *
     * Kept out of [readPermissions] for the same reason as [backgroundReadPermission]: every sync
     * gates on `granted.containsAll(readPermissions)`, and declining heart rate must not switch
     * them off. The Coach asks for it on its own, and counts strength time without it.
     */
    val heartRatePermission: String = HealthPermission.getReadPermission(HeartRateRecord::class)

    /**
     * Lets Health Connect be read with no foreground activity (manifest permission
     * `android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND`).
     *
     * Deliberately NOT part of [readPermissions] or [allPermissions]. MainActivity gates all
     * syncing on `granted.containsAll(readPermissions)`, so folding an often-denied permission
     * into that set would silently switch off every existing sync for anyone who declines it.
     *
     * The Coach's behind-pace reminder and widget want it so a session finished minutes earlier
     * still counts; both fall back to the last stored week in Room when it is absent, so it stays
     * strictly optional.
     */
    val backgroundReadPermission: String = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

    /**
     * Only for a sheet that deliberately asks for background reads as well. Never use this as a
     * gate on whether syncing may run — see [backgroundReadPermission].
     */
    val allPermissionsWithBackground: Set<String> = allPermissions + backgroundReadPermission

    /** Every entry here needs matching `READ_*` or `WRITE_*` in AndroidManifest.xml. */
}
