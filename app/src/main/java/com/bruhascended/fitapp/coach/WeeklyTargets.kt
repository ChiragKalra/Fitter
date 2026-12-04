package com.bruhascended.fitapp.coach

/** The two things the week is measured on. */
enum class TrainingBucket(val storageKey: String) {
    STRENGTH("strength"),
    CARDIO("cardio"),
}

/**
 * Weekly MINIMUMS, in minutes. Cardio is zone-weighted load minutes (see [CardioZones]), not
 * clock time. Anything up to [STRETCH_MULTIPLIER] times a minimum still adds benefit; past that it
 * is shown as "2×" and nothing more.
 */
data class WeeklyTargets(
    val strengthMinutes: Int = DEFAULT_STRENGTH_MINUTES,
    val cardioMinutes: Int = DEFAULT_CARDIO_MINUTES,
) {
    fun minutesFor(bucket: TrainingBucket): Int = when (bucket) {
        TrainingBucket.STRENGTH -> strengthMinutes
        TrainingBucket.CARDIO -> cardioMinutes
    }

    fun millisFor(bucket: TrainingBucket): Long = minutesFor(bucket) * 60_000L

    companion object {
        const val DEFAULT_STRENGTH_MINUTES = 120
        /** 6 h of load: the old 4 h of zone 2 plus 1 h of zone 3 scores exactly this. */
        const val DEFAULT_CARDIO_MINUTES = 360
        const val STRETCH_MULTIPLIER = 2

        /** Bounds accepted from the settings dialog. */
        const val MIN_TARGET_MINUTES = 5
        const val MAX_TARGET_MINUTES = 40 * 60
    }
}
