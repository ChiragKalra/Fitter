package com.bruhascended.fitapp.cloud.sections

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import com.bruhascended.fitapp.cloud.RootSection
import com.bruhascended.fitapp.reminders.CoachReminderScheduler
import com.bruhascended.fitapp.reminders.MealReminderScheduler
import com.bruhascended.fitapp.reminders.ScoreReminderScheduler
import com.bruhascended.fitapp.reminders.WeightReminderScheduler
import com.bruhascended.fitapp.repository.PreferencesKeys
import com.bruhascended.fitapp.repository.PreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The user's settings at `settings`: goals, reminder times, the coach's weekly minimums and max HR,
 * the dashboard layout, theme and units.
 *
 * An explicit ALLOWLIST, not "every key": some preferences describe this device and must never be
 * copied onto another. The Health Connect change tokens belong to this install's HC session, and
 * restoring them would make the new install skip data. The HC export client salts exist precisely
 * to keep a new install's exported record ids distinct from an old one's. LAST_*_SYNC_TIME,
 * COACH_LAST_EVALUATED, COACH_HR_ACCESS and COACH_BACKFILL_SIGNATURE describe this device.
 *
 * Each value is stored as `{ "type": ..., "value": ... }` because Firebase returns every integer as
 * Long, and an Int preference has to be written back as an Int.
 */
internal object SettingsSection : RootSection {

    override val path = "settings"

    private sealed class Entry(val key: Preferences.Key<*>, val type: String)
    private class B(key: Preferences.Key<Boolean>) : Entry(key, "bool")
    private class L(key: Preferences.Key<Long>) : Entry(key, "long")
    private class I(key: Preferences.Key<Int>) : Entry(key, "int")
    private class S(key: Preferences.Key<String>) : Entry(key, "string")

    private val ALLOWLIST: List<Entry> = with(PreferencesKeys) {
        listOf(
            // goals
            I(GOAL_CALORIE_NET), L(GOAL_CALORIE_CONSUMPTION), L(GOAL_PROTEIN), L(GOAL_CARBS),
            L(GOAL_FAT), L(GOAL_ADDED_SUGAR), L(GOAL_CALORIE_BURN), L(GOAL_DISTANCE),
            L(GOAL_STEPS), L(GOAL_DURATION),
            // energy model
            L(PASSIVE_ENERGY_BMR), L(PASSIVE_ENERGY_NEET),
            // reminders
            B(REMINDER_LUNCH_ENABLED), B(REMINDER_DINNER_ENABLED), B(REMINDER_BREAKFAST_ENABLED),
            B(REMINDER_SNACK_ENABLED), L(REMINDER_LUNCH_MINUTES), L(REMINDER_DINNER_MINUTES),
            L(REMINDER_BREAKFAST_MINUTES), L(REMINDER_SNACK_MINUTES),
            B(SCORE_REMINDER_ENABLED), L(SCORE_REMINDER_MINUTES),
            // coach
            B(COACH_ENABLED), L(COACH_TARGET_STRENGTH_MIN), L(COACH_TARGET_ZONE3_MIN),
            L(COACH_TARGET_ZONE2_MIN), L(COACH_MAX_HR), B(COACH_REMINDER_ENABLED),
            L(COACH_NUDGE_MINUTES),
            // appearance and layout
            S(DASHBOARD_SECTION_ORDER), S(DASHBOARD_SECTION_HIDDEN), S(DASHBOARD_SECTION_WIDTHS),
            S(DASHBOARD_SECTION_HEIGHTS), S(DASHBOARD_GRID_SIZE), S(APP_COLOR_THEME),
            S(BODY_MEASUREMENT_UNIT),
            // friends
            B(SYNC_ENABLED),
        )
    }

    override suspend fun collect(context: Context): Any? = withContext(Dispatchers.IO) {
        val prefs = PreferencesRepository(context)
        val out = LinkedHashMap<String, Any>()
        for (e in ALLOWLIST) {
            val v = prefs.getPreference(e.key) ?: continue
            out[e.key.name] = mapOf("type" to e.type, "value" to v)
        }
        out.ifEmpty { null }
    }

    /** The cloud wins: a first sign-in means "bring my phone back". */
    @Suppress("UNCHECKED_CAST")
    override suspend fun restore(context: Context, value: Any?) = withContext(Dispatchers.IO) {
        val cloud = value as? Map<String, Any?> ?: return@withContext
        val prefs = PreferencesRepository(context)
        for (e in ALLOWLIST) {
            val raw = (cloud[e.key.name] as? Map<String, Any?>)?.get("value") ?: continue
            when (e) {
                is B -> (raw as? Boolean)?.let { prefs.updatePreference(e.key as Preferences.Key<Boolean>, it) }
                is S -> (raw as? String)?.let { prefs.updatePreference(e.key as Preferences.Key<String>, it) }
                is I -> (raw as? Number)?.toInt()?.let { prefs.updatePreference(e.key as Preferences.Key<Int>, it) }
                is L -> (raw as? Number)?.toLong()?.let { prefs.updatePreference(e.key as Preferences.Key<Long>, it) }
            }
        }
        // Reminder times may have changed, and alarms are only rewritten when told to.
        runCatching {
            MealReminderScheduler.rescheduleAll(context)
            WeightReminderScheduler.rescheduleAll(context)
            ScoreReminderScheduler.rescheduleAll(context)
            CoachReminderScheduler.rescheduleAll(context)
        }
        Unit
    }
}
