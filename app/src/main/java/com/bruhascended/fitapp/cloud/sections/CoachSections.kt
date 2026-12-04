package com.bruhascended.fitapp.cloud.sections

import android.content.Context
import com.bruhascended.fitapp.cloud.CloudKeys
import com.bruhascended.fitapp.cloud.DayBatch
import com.bruhascended.fitapp.cloud.DaySection
import com.bruhascended.fitapp.cloud.RootSection
import com.bruhascended.fitapp.coach.BucketProgress
import com.bruhascended.fitapp.coach.CoachFormat
import com.bruhascended.fitapp.coach.CoachTime
import com.bruhascended.fitapp.coach.CountedSession
import com.bruhascended.fitapp.coach.MaxHrSource
import com.bruhascended.fitapp.coach.SessionKind
import com.bruhascended.fitapp.coach.WeekProgress
import com.bruhascended.fitapp.coach.WeeklyTargets
import com.bruhascended.fitapp.repository.coachRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The weekly Coach at `coach`: targets, zones, and every stored week with its workouts, already
 * re-zoned under the current max HR. Durations are minutes to one decimal.
 *
 * Derived from Health Connect, so nothing is restored from it: a new install rebuilds the weeks
 * from Health Connect, and the targets and max HR come back through [SettingsSection].
 */
internal object CoachRootSection : RootSection {

    override val path = "coach"

    override suspend fun collect(context: Context): Any? = withContext(Dispatchers.IO) {
        val repo = context.coachRepository()
        val snap = repo.snapshotBlocking()
        val zones = snap.zoneSetup.zones
        mapOf(
            "updatedAt" to snap.lastEvaluatedMillis,
            "today" to CloudKeys.day(snap.nowMillis),
            "enabled" to repo.isEnabledBlocking(),
            "hrAccess" to snap.hrAccess,
            "targets" to mapOf(
                "strength" to snap.targets.strengthMinutes,
                "zone3" to snap.targets.zone3Minutes,
                "zone2" to snap.targets.zone2Minutes,
                "stretch" to WeeklyTargets.STRETCH_MULTIPLIER,
            ),
            "zones" to compact(
                "maxHr" to zones.maxHr,
                "maxHrSource" to when (snap.zoneSetup.source) {
                    MaxHrSource.MANUAL -> "manual"
                    MaxHrSource.ESTIMATED -> "estimated"
                    MaxHrSource.DEFAULT -> "default"
                },
                "zone2From" to zones.zone2FromBpm,
                "zone3From" to zones.zone3FromBpm,
                "estimatedFrom" to snap.zoneSetup.estimatedFrom?.let {
                    compact(
                        "start" to it.startMillis,
                        "type" to context.getString(CoachFormat.typeName(it.exerciseType)),
                        "source" to it.sourcePackage,
                        "title" to it.title,
                    )
                },
            ),
            "streakWeeks" to snap.streakWeeks,
            "currentWeek" to CloudKeys.day(snap.currentWeek.weekStartMillis),
            "weeks" to snap.weeks.associate { CloudKeys.day(it.weekStartMillis) to week(context, it) },
        )
    }

    private fun week(context: Context, w: WeekProgress): Map<String, Any> = compact(
        "start" to CloudKeys.day(w.weekStartMillis),
        "end" to CloudKeys.day(CoachTime.addDays(w.weekStartMillis, 6)),
        "inProgress" to w.inProgress,
        "strength" to minutes(w.strength.doneMillis),
        "zone3" to minutes(w.zone3.doneMillis),
        "zone2" to minutes(w.zone2.doneMillis),
        "belowZone2" to minutes(w.belowZone2Millis),
        "noHr" to minutes(w.noHrMillis),
        "met" to mapOf(
            "strength" to w.strength.minimumMet,
            "zone3" to w.zone3.minimumMet,
            "zone2" to w.zone2.minimumMet,
        ),
        "allMet" to w.allMet,
        "sessions" to w.sessions.associate { CloudKeys.safe(it.row.hcId) to session(context, it) }.ifEmpty { null },
    )

    /** One workout's contribution; also embedded in the Health Connect archive's session nodes. */
    fun contribution(s: CountedSession): Map<String, Any> = compact(
        "kind" to s.kind.storageKey,
        "counted" to minutes(s.row.countedMillis),
        "strength" to minutes(s.strengthMillis).takeIf { s.kind == SessionKind.STRENGTH },
        "zone2" to minutes(s.zone2Millis).takeIf { s.kind == SessionKind.CARDIO },
        "zone3" to minutes(s.zone3Millis).takeIf { s.kind == SessionKind.CARDIO },
        "belowZone2" to minutes(s.belowZone2Millis).takeIf { s.kind == SessionKind.CARDIO },
        "noHr" to minutes(s.noHrMillis).takeIf { s.kind == SessionKind.CARDIO },
    )

    private fun session(context: Context, s: CountedSession): Map<String, Any> {
        val row = s.row
        return compact(
            "start" to row.startMillis,
            "end" to row.endMillis,
            "startIso" to CloudKeys.iso(row.startMillis),
            "day" to CloudKeys.day(row.startMillis),
            "exerciseType" to row.exerciseType,
            "type" to context.getString(CoachFormat.typeName(row.exerciseType)),
            "source" to row.sourcePackage,
            "title" to row.title,
            "overlap" to minutes(row.overlapMillis),
            "avgBpm" to s.avgBpm,
            "peakBpm" to s.peakBpm,
            "hrSource" to row.hrSource,
        ) + contribution(s)
    }

    private fun minutes(millis: Long): Double = Math.round(millis / 6_000.0) / 10.0

    override suspend fun restore(context: Context, value: Any?) = Unit
}

/**
 * Removes the retired daily-streak verdicts at `days/{date}/coach`.
 *
 * An empty batch that covers every date makes the engine delete each day it remembers uploading
 * here; once those are gone this costs nothing. Delete it after a release or two.
 */
internal object LegacyCoachDaySection : DaySection {
    override val path = "coach"
    override suspend fun collect(context: Context): DayBatch = DayBatch(emptyMap())
    override suspend fun restore(context: Context, byDate: Map<String, Any?>) = Unit
}

/** Drops nulls: Firebase treats a null value as a delete. */
internal fun compact(vararg pairs: Pair<String, Any?>): Map<String, Any> {
    val out = LinkedHashMap<String, Any>()
    for ((k, v) in pairs) {
        when (v) {
            null -> Unit
            is Double -> CloudKeys.num(v)?.let { out[k] = it }
            else -> out[k] = v
        }
    }
    return out
}
