package com.bruhascended.fitapp.repository

import androidx.datastore.preferences.core.*


object PreferencesKeys {
    enum class BoolPreferences(val key: Preferences.Key<Boolean>) {
        SYNC_ENABLED(PreferencesKeys.SYNC_ENABLED),
        REMINDER_LUNCH_ENABLED(PreferencesKeys.REMINDER_LUNCH_ENABLED),
        REMINDER_DINNER_ENABLED(PreferencesKeys.REMINDER_DINNER_ENABLED),
        REMINDER_BREAKFAST_ENABLED(PreferencesKeys.REMINDER_BREAKFAST_ENABLED),
        REMINDER_SNACK_ENABLED(PreferencesKeys.REMINDER_SNACK_ENABLED),
        SCORE_REMINDER_ENABLED(PreferencesKeys.SCORE_REMINDER_ENABLED),
        COACH_ENABLED(PreferencesKeys.COACH_ENABLED),
        COACH_REMINDER_ENABLED(PreferencesKeys.COACH_REMINDER_ENABLED),
    }

    enum class LongPreferences(val key: Preferences.Key<Long>) {
        GOAL_CALORIE_BURN(PreferencesKeys.GOAL_CALORIE_BURN),
        GOAL_STEPS(PreferencesKeys.GOAL_STEPS),
        GOAL_DURATION(PreferencesKeys.GOAL_DURATION),
        GOAL_DISTANCE(PreferencesKeys.GOAL_DISTANCE),
        GOAL_CALORIE_CONSUMPTION(PreferencesKeys.GOAL_CALORIE_CONSUMPTION),
        GOAL_PROTEIN(PreferencesKeys.GOAL_PROTEIN),
        GOAL_CARBS(PreferencesKeys.GOAL_CARBS),
        GOAL_FAT(PreferencesKeys.GOAL_FAT),
        GOAL_ADDED_SUGAR(PreferencesKeys.GOAL_ADDED_SUGAR),
        REMINDER_LUNCH_MINUTES(PreferencesKeys.REMINDER_LUNCH_MINUTES),
        REMINDER_DINNER_MINUTES(PreferencesKeys.REMINDER_DINNER_MINUTES),
        REMINDER_BREAKFAST_MINUTES(PreferencesKeys.REMINDER_BREAKFAST_MINUTES),
        REMINDER_SNACK_MINUTES(PreferencesKeys.REMINDER_SNACK_MINUTES),
        SCORE_REMINDER_MINUTES(PreferencesKeys.SCORE_REMINDER_MINUTES),
        PASSIVE_ENERGY_BMR(PreferencesKeys.PASSIVE_ENERGY_BMR),
        PASSIVE_ENERGY_NEET(PreferencesKeys.PASSIVE_ENERGY_NEET),
        COACH_NUDGE_MINUTES(PreferencesKeys.COACH_NUDGE_MINUTES),
        COACH_TARGET_STRENGTH_MIN(PreferencesKeys.COACH_TARGET_STRENGTH_MIN),
        COACH_TARGET_ZONE3_MIN(PreferencesKeys.COACH_TARGET_ZONE3_MIN),
        COACH_TARGET_ZONE2_MIN(PreferencesKeys.COACH_TARGET_ZONE2_MIN),
        COACH_MAX_HR(PreferencesKeys.COACH_MAX_HR),
    }

    val GOAL_CALORIE_NET = intPreferencesKey("GOAL_CALORIE_NET")

    // user Stats
    val SYNC_ENABLED = booleanPreferencesKey("SYNC_ENABLED")

    // Score reminder
    val SCORE_REMINDER_ENABLED = booleanPreferencesKey("SCORE_REMINDER_ENABLED")
    val SCORE_REMINDER_MINUTES = longPreferencesKey("SCORE_REMINDER_MINUTES")

    // Meal logging reminders (minutes since local midnight for each)
    val REMINDER_LUNCH_ENABLED = booleanPreferencesKey("REMINDER_LUNCH_ENABLED")
    val REMINDER_DINNER_ENABLED = booleanPreferencesKey("REMINDER_DINNER_ENABLED")
    val REMINDER_BREAKFAST_ENABLED = booleanPreferencesKey("REMINDER_BREAKFAST_ENABLED")
    val REMINDER_SNACK_ENABLED = booleanPreferencesKey("REMINDER_SNACK_ENABLED")
    val REMINDER_LUNCH_MINUTES = longPreferencesKey("REMINDER_LUNCH_MINUTES")
    val REMINDER_DINNER_MINUTES = longPreferencesKey("REMINDER_DINNER_MINUTES")
    val REMINDER_BREAKFAST_MINUTES = longPreferencesKey("REMINDER_BREAKFAST_MINUTES")
    val REMINDER_SNACK_MINUTES = longPreferencesKey("REMINDER_SNACK_MINUTES")

    // Health Connect Changes API tokens
    val HC_CHANGES_TOKEN_ACTIVITY = stringPreferencesKey("HC_CHANGES_TOKEN_ACTIVITY")
    val HC_CHANGES_TOKEN_NUTRITION = stringPreferencesKey("HC_CHANGES_TOKEN_NUTRITION")
    val HC_CHANGES_TOKEN_WEIGHT = stringPreferencesKey("HC_CHANGES_TOKEN_WEIGHT")

    /**
     * Bumped when Health Connect nutrition import semantics change enough to require wiping the
     * incremental changes token so the next sync re-reads NutritionRecord history.
     */
    val HC_NUTRITION_IMPORT_SCHEMA = intPreferencesKey("HC_NUTRITION_IMPORT_SCHEMA")
    val HC_ACTIVITY_IMPORT_SCHEMA = intPreferencesKey("HC_ACTIVITY_IMPORT_SCHEMA")

    /** One-time UUID so Health Connect nutrition client-record ids remain unique across app reinstalls. */
    val HC_NUTRITION_EXPORT_CLIENT_SALT = stringPreferencesKey("HC_NUTRITION_EXPORT_CLIENT_SALT")
    val HC_ACTIVITY_EXPORT_CLIENT_SALT = stringPreferencesKey("HC_ACTIVITY_EXPORT_CLIENT_SALT")

    /**
     * Version of the one-time pass over ALL of Fitter's own Health Connect records that removed
     * the copies the old exporter piled up (see HealthConnectSyncManager.repairExportsOnce).
     */
    val HC_EXPORT_REPAIR = intPreferencesKey("HC_EXPORT_REPAIR")
    val HC_WEIGHT_FULL_IMPORT = intPreferencesKey("HC_WEIGHT_FULL_IMPORT")

    /**
     * When the last full activity re-import from Health Connect completed (epoch ms).
     *
     * A full re-import wipes and rebuilds every activity row, so it is throttled rather than run
     * on every [android.app.Activity.onResume]. See `HealthConnectSyncManager.syncActivity`.
     */
    val LAST_ACTIVITY_SYNC_TIME = longPreferencesKey("LAST_ACTIVITY_SYNC_TIME")
    /** Last successful periodic sync start time from Health Connect (epoch ms). */
    val LAST_PERIODIC_SYNC_TIME = longPreferencesKey("LAST_PERIODIC_SYNC_TIME")

    // Food Goals
    val GOAL_CALORIE_CONSUMPTION = longPreferencesKey("GOAL_CALORIE_CONSUMPTION")
    val GOAL_PROTEIN = longPreferencesKey("GOAL_PROTEIN")
    val GOAL_CARBS = longPreferencesKey("GOAL_CARBS")
    val GOAL_FAT = longPreferencesKey("GOAL_FAT")
    val GOAL_ADDED_SUGAR = longPreferencesKey("GOAL_ADDED_SUGAR")

    // Activity Goals
    val GOAL_CALORIE_BURN = longPreferencesKey("GOAL_CALORIE_BURN")
    val GOAL_DISTANCE = longPreferencesKey("GOAL_DISTANCE")
    val GOAL_STEPS = longPreferencesKey("GOAL_STEPS")
    val GOAL_DURATION = longPreferencesKey("GOAL_DURATION")

    /** Comma-separated [DashboardSection.persistenceId] lists; see PreferencesRepository.dashboardUiConfigFlow. */
    val DASHBOARD_SECTION_ORDER = stringPreferencesKey("DASHBOARD_SECTION_ORDER")
    val DASHBOARD_SECTION_HIDDEN = stringPreferencesKey("DASHBOARD_SECTION_HIDDEN")
    val DASHBOARD_SECTION_WIDTHS = stringPreferencesKey("DASHBOARD_SECTION_WIDTHS")
    val DASHBOARD_SECTION_HEIGHTS = stringPreferencesKey("DASHBOARD_SECTION_HEIGHTS")
    val DASHBOARD_GRID_SIZE = stringPreferencesKey("DASHBOARD_GRID_SIZE")

    /** Selected color theme name — matches [AppColorTheme.name]. */
    val APP_COLOR_THEME = stringPreferencesKey("APP_COLOR_THEME")

    val PASSIVE_ENERGY_BMR = longPreferencesKey("PASSIVE_ENERGY_BMR")
    val PASSIVE_ENERGY_NEET = longPreferencesKey("PASSIVE_ENERGY_NEET")

    /** Selected body measurement unit — "INCHES" or "CENTIMETERS". Default is "INCHES". */
    val BODY_MEASUREMENT_UNIT = stringPreferencesKey("BODY_MEASUREMENT_UNIT")

    // ---- Coach: weekly training minimums ----

    /** Master switch for the Coach tab, its reminder and its widget. */
    val COACH_ENABLED = booleanPreferencesKey("COACH_ENABLED")

    /** Weekly minimum of hypertrophy (strength) training, in minutes. Default 120. */
    val COACH_TARGET_STRENGTH_MIN = longPreferencesKey("COACH_TARGET_STRENGTH_MIN")

    /** Weekly minimum of zone 3+ cardio, in minutes. Default 60. */
    val COACH_TARGET_ZONE3_MIN = longPreferencesKey("COACH_TARGET_ZONE3_MIN")

    /** Weekly minimum of zone 2 cardio, in minutes. Default 240. */
    val COACH_TARGET_ZONE2_MIN = longPreferencesKey("COACH_TARGET_ZONE2_MIN")

    /**
     * Max heart rate the zones are derived from, in bpm. Absent or 0 means automatic: the higher
     * of a typical default and the hardest effort seen in Health Connect.
     */
    val COACH_MAX_HR = longPreferencesKey("COACH_MAX_HR")

    /** Whether the Thursday/Saturday behind-pace check may notify. */
    val COACH_REMINDER_ENABLED = booleanPreferencesKey("COACH_REMINDER_ENABLED")

    /** Time of the behind-pace check, minutes since local midnight. Default 19:00. */
    val COACH_NUDGE_MINUTES = longPreferencesKey("COACH_NUDGE_MINUTES")

    /** When the Coach last read Health Connect (epoch ms). */
    val COACH_LAST_EVALUATED = longPreferencesKey("COACH_LAST_EVALUATED")

    /** Whether heart rate could be read at the last refresh. Lets the UI explain empty zones offline. */
    val COACH_HR_ACCESS = booleanPreferencesKey("COACH_HR_ACCESS")

    /**
     * What the stored history was last fully rebuilt under (data version and heart-rate access).
     * When it no longer matches, the whole backfill window is read again: granting heart-rate
     * access later must re-zone the weeks already stored without it.
     */
    val COACH_BACKFILL_SIGNATURE = stringPreferencesKey("COACH_BACKFILL_SIGNATURE")
}
