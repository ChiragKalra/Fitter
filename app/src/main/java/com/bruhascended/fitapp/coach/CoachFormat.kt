package com.bruhascended.fitapp.coach

import android.content.Context
import com.bruhascended.fitapp.R
import kotlin.math.roundToLong

/** Words for the Coach's numbers, shared by the tab, widget, reminder and settings. */
object CoachFormat {

    /** Display names for the sources this user has; anything else shows its package. */
    private val SOURCE_NAMES = mapOf(
        "com.hevy" to "Hevy",
        "com.garmin.android.apps.connectmobile" to "Garmin",
        "com.google.android.apps.fitness" to "Google Fit",
        "com.strava" to "Strava",
    )

    fun sourceName(packageName: String?): String =
        packageName?.let { SOURCE_NAMES[it] ?: it } ?: "—"

    /** "1h 05m", "2h", "45m". Rounded to the nearest minute. */
    fun duration(context: Context, millis: Long): String {
        val minutes = (millis.coerceAtLeast(0L) / 60_000.0).roundToLong()
        val h = (minutes / 60).toInt()
        val m = (minutes % 60).toInt()
        return when {
            h == 0 -> context.getString(R.string.coach_duration_m, m)
            m == 0 -> context.getString(R.string.coach_duration_h, h)
            else -> context.getString(R.string.coach_duration_hm, h, m)
        }
    }

    fun minutes(context: Context, minutes: Int): String = duration(context, minutes * 60_000L)

    fun bucketLabel(context: Context, bucket: TrainingBucket): String = context.getString(
        when (bucket) {
            TrainingBucket.STRENGTH -> R.string.coach_bucket_strength
            TrainingBucket.ZONE3 -> R.string.coach_bucket_zone3
            TrainingBucket.ZONE2 -> R.string.coach_bucket_zone2
        }
    )

    fun bucketInline(context: Context, bucket: TrainingBucket): String = context.getString(
        when (bucket) {
            TrainingBucket.STRENGTH -> R.string.coach_bucket_strength_inline
            TrainingBucket.ZONE3 -> R.string.coach_bucket_zone3_inline
            TrainingBucket.ZONE2 -> R.string.coach_bucket_zone2_inline
        }
    )

    /** A workout's name: its own title (Hevy's "Push Day") or its exercise type. */
    fun sessionName(context: Context, title: String?, exerciseType: Int): String =
        title?.takeIf { it.isNotBlank() } ?: context.getString(typeName(exerciseType))

    fun typeName(type: Int): Int = when (type) {
        56 -> R.string.coach_type_run
        57 -> R.string.coach_type_treadmill
        13, 70, 81 -> R.string.coach_type_strength
        79 -> R.string.coach_type_walk
        8, 9 -> R.string.coach_type_ride
        37 -> R.string.coach_type_hike
        73, 74 -> R.string.coach_type_swim
        83 -> R.string.coach_type_yoga
        36 -> R.string.coach_type_hiit
        25 -> R.string.coach_type_elliptical
        53, 54 -> R.string.coach_type_rowing
        68, 69 -> R.string.coach_type_stairs
        else -> R.string.coach_type_workout
    }
}
