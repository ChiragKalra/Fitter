package com.bruhascended.fitapp.coach

/** The three things the week is measured on. */
enum class TrainingBucket(val storageKey: String) {
    STRENGTH("strength"),
    ZONE3("zone3"),
    ZONE2("zone2"),
}

/**
 * Weekly MINIMUMS, in minutes. Anything up to [STRETCH_MULTIPLIER] times a minimum still adds
 * benefit; past that it is shown as "2×+" and nothing more.
 */
data class WeeklyTargets(
    val strengthMinutes: Int = DEFAULT_STRENGTH_MINUTES,
    val zone3Minutes: Int = DEFAULT_ZONE3_MINUTES,
    val zone2Minutes: Int = DEFAULT_ZONE2_MINUTES,
) {
    fun minutesFor(bucket: TrainingBucket): Int = when (bucket) {
        TrainingBucket.STRENGTH -> strengthMinutes
        TrainingBucket.ZONE3 -> zone3Minutes
        TrainingBucket.ZONE2 -> zone2Minutes
    }

    fun millisFor(bucket: TrainingBucket): Long = minutesFor(bucket) * 60_000L

    companion object {
        const val DEFAULT_STRENGTH_MINUTES = 120
        const val DEFAULT_ZONE3_MINUTES = 60
        const val DEFAULT_ZONE2_MINUTES = 240
        const val STRETCH_MULTIPLIER = 2

        /** Bounds accepted from the settings dialog. */
        const val MIN_TARGET_MINUTES = 5
        const val MAX_TARGET_MINUTES = 40 * 60
    }
}
