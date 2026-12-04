package com.bruhascended.fitapp.ui.settings

import android.content.Context
import androidx.preference.PreferenceDataStore
import com.bruhascended.fitapp.repository.PreferencesKeys
import com.bruhascended.fitapp.repository.PreferencesRepository

class SettingsDataStore(context: Context) : PreferenceDataStore() {
    private val repo = PreferencesRepository(context)

    override fun getBoolean(key: String?, defValue: Boolean): Boolean {
        if (key == null) return defValue
        val stored = repo.getPreference(PreferencesKeys.BoolPreferences.valueOf(key).key)?.toString()
            ?.toBooleanStrictOrNull()
        return stored ?: defaultBooleanForPreferenceKey(key, defValue)
    }

    private fun defaultBooleanForPreferenceKey(key: String, defValue: Boolean): Boolean =
        when (key) {
            "REMINDER_LUNCH_ENABLED", "REMINDER_DINNER_ENABLED" -> true
            "REMINDER_BREAKFAST_ENABLED", "REMINDER_SNACK_ENABLED" -> false
            "SCORE_REMINDER_ENABLED" -> true
            // Coach ships on. Omitting these would make both switches read as off while the
            // feature, its reminder and its widget are all actually running, because
            // CoachRepository/CoachReminderScheduler default the absent preference to true.
            "COACH_ENABLED", "COACH_REMINDER_ENABLED" -> true
            else -> defValue
        }

    override fun putBoolean(key: String?, value: Boolean) {
        if (key != null) {
            repo.updatePreference(PreferencesKeys.BoolPreferences.valueOf(key).key, value)
        }
    }

    override fun getString(key: String?, defValue: String?): String? {
        if (key == null) return defValue
        return when (key) {
            "DASHBOARD_GRID_SIZE" ->
                repo.getPreference(PreferencesKeys.DASHBOARD_GRID_SIZE) as? String ?: defValue
            "APP_COLOR_THEME" ->
                repo.getPreference(PreferencesKeys.APP_COLOR_THEME) as? String ?: defValue
            "BODY_MEASUREMENT_UNIT" ->
                repo.getPreference(PreferencesKeys.BODY_MEASUREMENT_UNIT) as? String ?: "INCHES"
            else -> {
                runCatching {
                    repo.getPreference(PreferencesKeys.LongPreferences.valueOf(key).key)?.toString()
                }.getOrNull() ?: defValue
            }
        }
    }

    override fun putString(key: String?, value: String?) {
        if (key != null && !value.isNullOrEmpty()) {
            when (key) {
                "DASHBOARD_GRID_SIZE" ->
                    repo.updatePreference(PreferencesKeys.DASHBOARD_GRID_SIZE, value)
                "APP_COLOR_THEME" ->
                    repo.updatePreference(PreferencesKeys.APP_COLOR_THEME, value)
                "BODY_MEASUREMENT_UNIT" ->
                    repo.updatePreference(PreferencesKeys.BODY_MEASUREMENT_UNIT, value)
                else ->
                    repo.updatePreference(PreferencesKeys.LongPreferences.valueOf(key).key, value.toLong())
            }
        }
    }
}
