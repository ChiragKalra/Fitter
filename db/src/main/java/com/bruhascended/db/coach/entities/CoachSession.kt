package com.bruhascended.db.coach.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One Health Connect exercise session, as the weekly Coach counted it.
 *
 * A cache derived entirely from Health Connect, so the Coach tab, the widget and the reminders can
 * read a week instantly and without Health Connect access. Recent weeks are re-read on every
 * refresh, so a watch that syncs late still lands; older rows are left frozen.
 *
 * Heart rate is stored as a per-bpm histogram rather than as zone minutes, so changing the max HR
 * (or the zone percentages) re-zones the whole history without reading Health Connect again.
 */
@Entity(
    tableName = "coach_session",
    indices = [
        Index(value = ["hcId"], unique = true),
        Index(value = ["weekStartMillis"]),
    ],
)
data class CoachSession(
    /** Health Connect `metadata.id`. */
    val hcId: String,
    val startMillis: Long,
    val endMillis: Long,
    /** Local midnight of the day the session STARTED on. */
    val dayMillis: Long,
    /** Local Monday-midnight of the week the session started in. A session counts toward that week. */
    val weekStartMillis: Long,
    /** Health Connect `EXERCISE_TYPE_*`. */
    val exerciseType: Int,
    val sourcePackage: String,
    val title: String? = null,
    /** `strength` or `cardio`. */
    val kind: String,
    /** Time this session contributes once time already covered by an overlapping session is removed. */
    val countedMillis: Long,
    /** Time covered by another session, so not counted again here. */
    val overlapMillis: Long,
    /**
     * Cardio only: counted time per heart rate, as `bpm:millis` pairs joined by commas, e.g.
     * `118:61000,119:43000`. Null for strength sessions.
     */
    val hrHistogram: String? = null,
    /** Cardio only: counted time with no heart-rate sample close enough to zone it. */
    val noHrMillis: Long = 0L,
    /** Package whose heart-rate samples were used, e.g. Garmin's. */
    val hrSource: String? = null,
    val evaluatedAtMillis: Long = 0L,
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
)
