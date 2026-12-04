package com.bruhascended.fitapp.cloud

import android.content.Context

/**
 * One kind of data kept in the user's cloud copy at `/fitter/{uid}` (Firebase Realtime Database).
 *
 * The cloud copy serves two jobs: other apps signed in with the same Google account read it, and a
 * fresh install restores from it on first sign-in. After that restore, the phone is the source of
 * truth and only uploads.
 *
 * Payload values must be plain Firebase values: String, Long, Int, Double (never NaN or infinite),
 * Boolean, List, or Map<String, *> of those. Map keys must not contain `.`, `#`, `$`, `[`, `]` or `/`
 * — use [CloudKeys.safe] for keys derived from data.
 */
sealed interface CloudSection {
    /** Path relative to the day node (DaySection) or to `/fitter/{uid}` (RootSection). */
    val path: String
}

/** Data that belongs to a calendar day, stored at `days/{yyyy-MM-dd}/{path}`. */
interface DaySection : CloudSection {
    /**
     * Payloads keyed by LOCAL date "yyyy-MM-dd" (see [CloudKeys.day]).
     *
     * Within [DayBatch.coveredFrom]..[DayBatch.coveredTo] a date missing from the map means
     * "nothing that day": a previously uploaded payload for it is deleted. Outside the covered
     * range nothing is touched, so a section that can only read a recent window (Health Connect)
     * never erases older days. Null bounds mean the batch covers every date.
     */
    suspend fun collect(context: Context): DayBatch

    /**
     * Called once, on the first sign-in on an install, with every day's payload downloaded from
     * the cloud for this section. Must MERGE into what is already on the phone without creating
     * duplicates, and must not push anything back out to Health Connect.
     */
    suspend fun restore(context: Context, byDate: Map<String, Any?>)
}

/** Data that is not per-day (settings, the food catalogue, routines), stored at `{path}`. */
interface RootSection : CloudSection {
    suspend fun collect(context: Context): Any?

    /** Called once, on the first sign-in on an install. Same merge rules as [DaySection.restore]. */
    suspend fun restore(context: Context, value: Any?)
}

data class DayBatch(
    val byDate: Map<String, Any>,
    val coveredFrom: String? = null,
    val coveredTo: String? = null,
    /**
     * When false, a date missing from [byDate] is left alone in the cloud instead of being deleted.
     * For sources where "not returned" does not mean "gone": Health Connect can stop returning older
     * history to a new install (its read-history window), and treating that as deletion would erase
     * the very archive a reinstall depends on.
     */
    val deleteMissing: Boolean = true,
)

/** Optional hook for sections that need to know their payloads reached the cloud. */
internal interface UploadAware {
    /** Called after an upload in which every one of this section's changes was committed. */
    fun onUploaded(context: Context)
}
