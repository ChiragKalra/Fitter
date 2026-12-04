package com.bruhascended.fitapp.ui.settings.fragments

import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.annotation.XmlRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.lifecycleScope
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.health.HealthConnectPermissions
import com.bruhascended.fitapp.health.HealthConnectSyncManager
import com.bruhascended.fitapp.coach.CoachFormat
import com.bruhascended.fitapp.coach.HrZones
import com.bruhascended.fitapp.coach.TrainingBucket
import com.bruhascended.fitapp.coach.WeeklyCoach
import com.bruhascended.fitapp.coach.WeeklyTargets
import com.bruhascended.fitapp.repository.CoachRepository
import com.bruhascended.fitapp.repository.PreferencesKeys
import com.bruhascended.fitapp.repository.PreferencesRepository
import com.bruhascended.fitapp.reminders.CoachReminderScheduler
import com.bruhascended.fitapp.reminders.MealReminderScheduler
import com.bruhascended.fitapp.reminders.ScoreReminderScheduler
import com.bruhascended.fitapp.ui.settings.costing.CostingDashboardFragment
import com.bruhascended.fitapp.ui.settings.MealReminderPreference
import com.bruhascended.fitapp.ui.settings.SettingsDataStore
import com.bruhascended.fitapp.ui.settings.cloud.CloudAccountController
import com.bruhascended.fitapp.ui.settings.cloud.CloudSettingsIcons
import com.bruhascended.fitapp.util.cancelWork
import com.bruhascended.fitapp.workers.UpdateUserWorker
import com.google.android.material.timepicker.MaterialTimePicker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainFragment : PreferenceFragmentCompat() {

    companion object {
        private const val ARG_SCREEN = "screen"
        private const val KEY_SECTION_CLOUD = "SETTINGS_SECTION_CLOUD"
        private const val KEY_SECTION_HEALTH = "SETTINGS_SECTION_HEALTH"
        private const val KEY_SECTION_APPEARANCE = "SETTINGS_SECTION_APPEARANCE"
        private const val KEY_SECTION_GOALS = "SETTINGS_SECTION_GOALS"
        private const val KEY_SECTION_REMINDERS = "SETTINGS_SECTION_REMINDERS"
        private const val KEY_SECTION_COSTING = "SETTINGS_SECTION_COSTING"
        private const val KEY_SECTION_ROUTINES = "SETTINGS_SECTION_ROUTINES"

        /**
         * The Coach section. Deliberately not SETTINGS_SECTION_ROUTINES-anything: "Routine"
         * already means the auto-add FOOD routines feature in this codebase.
         */
        private const val KEY_SECTION_TRAINING = "SETTINGS_SECTION_TRAINING"

        private const val KEY_COACH_ENABLED = "COACH_ENABLED"
        private const val KEY_COACH_REMINDER = "COACH_REMINDER_ENABLED"
        private const val KEY_COACH_BACKGROUND_ROW = "COACH_BACKGROUND_ROW"
        private const val KEY_COACH_MAX_HR_ROW = "COACH_MAX_HR_ROW"
        private const val KEY_COACH_HR_ACCESS_ROW = "COACH_HR_ACCESS_ROW"
        private val KEY_COACH_TARGET_ROWS = mapOf(
            TrainingBucket.STRENGTH to "COACH_TARGET_STRENGTH_ROW",
            TrainingBucket.ZONE3 to "COACH_TARGET_ZONE3_ROW",
            TrainingBucket.ZONE2 to "COACH_TARGET_ZONE2_ROW",
        )

        /**
         * Rescheduling alarms must finish even if the user leaves the screen the instant they
         * flip a switch, so it does not run on lifecycleScope, which cancels at onDestroy and
         * could leave the alarms describing the previous settings.
         */
        private val coachAlarmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun newInstance(screen: SettingsScreen = SettingsScreen.MAIN): MainFragment =
            MainFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_SCREEN, screen.name)
                }
            }

        private val MEAL_REMINDER_CARDS =
            listOf(
                MealReminderCard(
                    "REMINDER_BREAKFAST_ENABLED",
                    PreferencesKeys.REMINDER_BREAKFAST_MINUTES,
                    PreferencesRepository.DefaultMealReminders.BREAKFAST_MINUTES.toLong(),
                ),
                MealReminderCard(
                    "REMINDER_LUNCH_ENABLED",
                    PreferencesKeys.REMINDER_LUNCH_MINUTES,
                    PreferencesRepository.DefaultMealReminders.LUNCH_MINUTES.toLong(),
                ),
                MealReminderCard(
                    "REMINDER_SNACK_ENABLED",
                    PreferencesKeys.REMINDER_SNACK_MINUTES,
                    PreferencesRepository.DefaultMealReminders.SNACK_MINUTES.toLong(),
                ),
                MealReminderCard(
                    "REMINDER_DINNER_ENABLED",
                    PreferencesKeys.REMINDER_DINNER_MINUTES,
                    PreferencesRepository.DefaultMealReminders.DINNER_MINUTES.toLong(),
                ),
            )

        private val SCORE_REMINDER_CARD = MealReminderCard(
            enabledKey = "SCORE_REMINDER_ENABLED",
            minutesKey = PreferencesKeys.SCORE_REMINDER_MINUTES,
            defaultMinutes = ScoreReminderScheduler.DEFAULT_MINUTES.toLong(),
        )

        private data class MealReminderCard(
            val enabledKey: String,
            val minutesKey: Preferences.Key<Long>,
            val defaultMinutes: Long,
        )
    }

    enum class SettingsScreen(
        @XmlRes val preferencesRes: Int,
        @StringRes val titleRes: Int,
    ) {
        MAIN(R.xml.main_fragment_preferences, R.string.settings),
        CLOUD(R.xml.settings_cloud_preferences, R.string.settings_section_cloud_title),
        HEALTH(R.xml.settings_health_preferences, R.string.settings_section_health_title),
        APPEARANCE(R.xml.settings_appearance_preferences, R.string.settings_section_appearance_title),
        GOALS(R.xml.settings_goals_preferences, R.string.settings_section_goals_title),
        REMINDERS(R.xml.settings_reminders_preferences, R.string.settings_section_reminders_title),
        COACH(R.xml.settings_coach_preferences, R.string.settings_section_training_title),
    }

    private lateinit var repo: PreferencesRepository
    private val settingsScreen: SettingsScreen
        get() = runCatching {
            SettingsScreen.valueOf(arguments?.getString(ARG_SCREEN).orEmpty())
        }.getOrDefault(SettingsScreen.MAIN)

    private var healthConnectPreference: Preference? = null
    private var syncEnabledPreference: SwitchPreferenceCompat? = null
    private var energyPref: EditTextPreference? = null
    private var stepsPref: EditTextPreference? = null
    private var durationPref: EditTextPreference? = null
    private var distancePref: EditTextPreference? = null
    private var consumedPref: EditTextPreference? = null
    private var proteinPref: EditTextPreference? = null
    private var carbsPref: EditTextPreference? = null
    private var fatPref: EditTextPreference? = null
    private var sugarPref: EditTextPreference? = null
    private var bmrPref: EditTextPreference? = null
    private var neetPref: EditTextPreference? = null

    private var coachRepo: CoachRepository? = null


    private val healthPermissionLauncher =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
            if (granted.containsAll(HealthConnectPermissions.readPermissions)) {
                syncHealthConnectNow()
            }
            refreshHealthConnectSummary()
        }

    /**
     * Requests ONLY the background-read permission, as a separate, explicit opt-in. It is kept out
     * of the main onboarding sheet on purpose: bundling an often-declined permission there risks the
     * whole sheet being dismissed, and every existing sync gates on readPermissions alone.
     */
    private val coachBackgroundLauncher =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
            if (HealthConnectPermissions.backgroundReadPermission !in granted) {
                context?.let {
                    Toast.makeText(it, R.string.coach_settings_background_denied, Toast.LENGTH_LONG).show()
                }
            }
            refreshCoachBackgroundSummary()
        }

    /** Heart rate is the Coach's own opt-in, never part of the main Health Connect sheet. */
    private val coachHeartRateLauncher =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
            refreshCoachSummaries()
        }

    /**
     * Account & backup. Built here, at construction, because its Google sign-in helper registers
     * an ActivityResultLauncher, like the Health Connect launchers above.
     */
    private val cloudAccount = CloudAccountController(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = PreferencesRepository((requireContext()))

        if (settingsScreen == SettingsScreen.MAIN) {
            setUpSectionNavigation()
            return
        }

        if (settingsScreen == SettingsScreen.CLOUD) {
            cloudAccount.bind()
            return
        }

        healthConnectPreference = findPreference("HEALTH_CONNECT_MANAGE")
        syncEnabledPreference = findPreference("SYNC_ENABLED")
        energyPref = findPreference("GOAL_CALORIE_BURN")
        stepsPref = findPreference("GOAL_STEPS")
        durationPref = findPreference("GOAL_DURATION")
        distancePref = findPreference("GOAL_DISTANCE")
        consumedPref = findPreference("GOAL_CALORIE_CONSUMPTION")
        proteinPref = findPreference("GOAL_PROTEIN")
        carbsPref = findPreference("GOAL_CARBS")
        fatPref = findPreference("GOAL_FAT")
        sugarPref = findPreference("GOAL_ADDED_SUGAR")
        bmrPref = findPreference("PASSIVE_ENERGY_BMR")
        neetPref = findPreference("PASSIVE_ENERGY_NEET")


        setUpEditPrefs()
        setUpHealthConnectPreference()
        setUpMealReminders()
        setUpScoreReminder()
        setUpCoachPreferences()

        if (settingsScreen == SettingsScreen.HEALTH) {
            lifecycleScope.launch {
                repo.userStatsFlow.collect {
                    // The friends statistics upload is retired (see MainActivity.immediateSync).
                    cancelWork(requireContext(), UpdateUserWorker.WORK_NAME)
                    if (it.syncEnabled) {
                        lifecycleScope.launch {
                            syncHealthConnectNow()
                        }
                    }
                }
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        updateToolbarTitle()
        refreshHealthConnectSummary()
    }

    override fun onResume() {
        super.onResume()
        updateToolbarTitle()
        refreshMealReminderCards()
        refreshHealthConnectSummary()
        findPreference<MealReminderPreference>(SCORE_REMINDER_CARD.enabledKey)?.requestRebind()
        refreshCoachSummaries()
    }

    private fun updateToolbarTitle() {
        (requireActivity() as? AppCompatActivity)
            ?.supportActionBar
            ?.title = getString(settingsScreen.titleRes)
    }

    private fun setUpSectionNavigation() {
        // No cloud drawable in res/drawable, so this one section's icon is drawn in code.
        findPreference<Preference>(KEY_SECTION_CLOUD)?.icon = CloudSettingsIcons.backup(requireContext())

        listOf(
            KEY_SECTION_CLOUD to SettingsScreen.CLOUD,
            KEY_SECTION_HEALTH to SettingsScreen.HEALTH,
            KEY_SECTION_APPEARANCE to SettingsScreen.APPEARANCE,
            KEY_SECTION_GOALS to SettingsScreen.GOALS,
            KEY_SECTION_REMINDERS to SettingsScreen.REMINDERS,
            KEY_SECTION_TRAINING to SettingsScreen.COACH,
        ).forEach { (key, screen) ->
            findPreference<Preference>(key)?.setOnPreferenceClickListener {
                parentFragmentManager
                    .beginTransaction()
                    .replace(R.id.settings, newInstance(screen))
                    .addToBackStack(screen.name)
                    .commit()
                true
            }
        }

        findPreference<Preference>(KEY_SECTION_COSTING)?.setOnPreferenceClickListener {
            parentFragmentManager
                .beginTransaction()
                .replace(R.id.settings, CostingDashboardFragment())
                .addToBackStack("COSTING")
                .commit()
            true
        }

        findPreference<Preference>(KEY_SECTION_ROUTINES)?.setOnPreferenceClickListener {
            parentFragmentManager
                .beginTransaction()
                .replace(R.id.settings, RoutinesFragment())
                .addToBackStack("ROUTINES")
                .commit()
            true
        }
    }

    private fun setUpHealthConnectPreference() {
        healthConnectPreference?.setOnPreferenceClickListener {
            offerHealthConnectPermissionFromSettings()
            true
        }
    }

    private fun offerHealthConnectPermissionFromSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val hostView = view ?: return
        lifecycleScope.launch {
            val ctx = requireContext()
            when (HealthConnectClient.getSdkStatus(ctx)) {
                HealthConnectClient.SDK_UNAVAILABLE ->
                    AlertDialog.Builder(ctx)
                        .setTitle(R.string.health_connect_dialog_title)
                        .setMessage(R.string.health_connect_unavailable_message)
                        .setPositiveButton(R.string.ok, null)
                        .show()

                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                    AlertDialog.Builder(ctx)
                        .setTitle(R.string.health_connect_update_required_title)
                        .setMessage(R.string.health_connect_update_required_message)
                        .setNegativeButton(R.string.health_connect_not_now, null)
                        .setPositiveButton(R.string.health_connect_open_health_connect) { _, _ ->
                            runCatching {
                                requireActivity().startActivity(HealthConnectClient.getHealthConnectManageDataIntent(ctx))
                            }.onFailure {
                                Toast.makeText(ctx, R.string.health_connect_open_failed, Toast.LENGTH_LONG).show()
                            }
                        }
                        .show()

                HealthConnectClient.SDK_AVAILABLE ->
                    try {
                        val client = HealthConnectClient.getOrCreate(ctx)
                        val granted = client.permissionController.getGrantedPermissions()
                        when {
                            granted.containsAll(HealthConnectPermissions.allPermissions) -> {
                                syncHealthConnectNow()
                                Toast.makeText(ctx, R.string.health_connect_already_connected, Toast.LENGTH_SHORT).show()
                                refreshHealthConnectSummary()
                            }
                            !granted.containsAll(HealthConnectPermissions.readPermissions) -> {
                                AlertDialog.Builder(ctx)
                                    .setTitle(R.string.health_connect_dialog_title)
                                    .setMessage(R.string.health_connect_dialog_message)
                                    .setNegativeButton(R.string.health_connect_not_now, null)
                                    .setPositiveButton(R.string.health_connect_connect) { d, _ ->
                                        d.dismiss()
                                        hostView.post {
                                            healthPermissionLauncher.launch(HealthConnectPermissions.allPermissions)
                                        }
                                    }
                                    .show()
                            }
                            else -> {
                                AlertDialog.Builder(ctx)
                                    .setTitle(R.string.health_connect_write_dialog_title)
                                    .setMessage(R.string.health_connect_write_dialog_message)
                                    .setNegativeButton(R.string.health_connect_not_now, null)
                                    .setPositiveButton(R.string.health_connect_connect) { d, _ ->
                                        d.dismiss()
                                        hostView.post {
                                            healthPermissionLauncher.launch(HealthConnectPermissions.allPermissions)
                                        }
                                    }
                                    .show()
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("Settings", "Health Connect UI failed", e)
                    }
            }
        }
    }

    private fun syncHealthConnectNow() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        lifecycleScope.launch {
            try {
                if (HealthConnectClient.getSdkStatus(requireContext()) != HealthConnectClient.SDK_AVAILABLE) {
                    return@launch
                }
                val client = HealthConnectClient.getOrCreate(requireContext())
                val granted = client.permissionController.getGrantedPermissions()
                if (granted.containsAll(HealthConnectPermissions.readPermissions)) {
                    HealthConnectSyncManager(requireContext(), forceFullResync = true).sync(client)
                }
            } catch (e: Exception) {
                Log.e("Settings", "HC sync failed", e)
            }
        }
    }

    private fun refreshHealthConnectSummary() {
        val pref = healthConnectPreference ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            pref.summary = getString(R.string.health_connect_unavailable_message)
            pref.isEnabled = false
            return
        }
        pref.isEnabled = true
        lifecycleScope.launch {
            try {
                val ctx = requireContext()
                when (HealthConnectClient.getSdkStatus(ctx)) {
                    HealthConnectClient.SDK_UNAVAILABLE ->
                        pref.summary = getString(R.string.health_connect_summary_sdk_unavailable)

                    HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                        pref.summary = getString(R.string.health_connect_summary_update_required)

                    HealthConnectClient.SDK_AVAILABLE -> {
                        val client = HealthConnectClient.getOrCreate(ctx)
                        val granted = client.permissionController.getGrantedPermissions()
                        pref.summary = when {
                            granted.containsAll(HealthConnectPermissions.allPermissions) ->
                                getString(R.string.health_connect_summary_connected)

                            granted.containsAll(HealthConnectPermissions.readPermissions) ->
                                getString(R.string.health_connect_summary_read_only_import)

                            else -> getString(R.string.health_connect_summary_not_connected)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("Settings", "Health Connect summary refresh failed", e)
                pref.summary = getString(R.string.health_connect_summary_not_connected)
            }
        }
    }

    private fun setUpEditPrefs() {
        energyPref?.setOnBindEditTextListener {
            it.apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                val savedValue = repo.activityGoalsFlow.calories
                setText(savedValue.toString())
                selectAll()
            }
        }
        stepsPref?.setOnBindEditTextListener {
            it.apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                val savedValue = repo.activityGoalsFlow.steps
                setText(savedValue.toString())
                selectAll()
            }
        }
        durationPref?.setOnBindEditTextListener {
            it.apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                val savedValue = repo.activityGoalsFlow.duration
                setText(savedValue.toString())
                selectAll()
            }
        }
        distancePref?.setOnBindEditTextListener {
            it.apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                val savedValue = repo.activityGoalsFlow.distance
                setText(savedValue.toString())
                selectAll()
            }
        }
        consumedPref?.setOnBindEditTextListener {
            it.apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                val savedValue = repo.nutritionGoalsFlow.calories
                setText(savedValue.toString())
                selectAll()
            }
        }
        proteinPref?.setOnBindEditTextListener {
            it.apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                val savedValue = repo.nutritionGoalsFlow.proteins
                setText(savedValue.toString())
                selectAll()
            }
        }
        carbsPref?.setOnBindEditTextListener {
            it.apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                val savedValue = repo.nutritionGoalsFlow.carbs
                setText(savedValue.toString())
                selectAll()
            }
        }
        fatPref?.setOnBindEditTextListener {
            it.apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                val savedValue = repo.nutritionGoalsFlow.fats
                setText(savedValue.toString())
                selectAll()
            }
        }
        sugarPref?.setOnBindEditTextListener {
            it.apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                val savedValue = repo.nutritionGoalsFlow.addedSugar
                setText(savedValue.toString())
                selectAll()
            }
        }
        bmrPref?.setOnBindEditTextListener {
            it.apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                val savedValue = repo.getPreference(PreferencesKeys.PASSIVE_ENERGY_BMR) as? Long ?: 1600L
                setText(savedValue.toString())
                selectAll()
            }
        }
        neetPref?.setOnBindEditTextListener {
            it.apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                val savedValue = repo.getPreference(PreferencesKeys.PASSIVE_ENERGY_NEET) as? Long ?: 100L
                setText(savedValue.toString())
                selectAll()
            }
        }

    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager.preferenceDataStore = SettingsDataStore(requireContext())
        setPreferencesFromResource(settingsScreen.preferencesRes, rootKey)

        // Recreate the activity when the color theme changes so it takes effect immediately
        findPreference<androidx.preference.ListPreference>("APP_COLOR_THEME")
            ?.setOnPreferenceChangeListener { _, _ ->
                requireActivity().recreate()
                true
            }

        findPreference<Preference>("RESTORE_HIDDEN_WIDGETS")?.setOnPreferenceClickListener {
            repo.restoreHiddenWidgets()
            Toast.makeText(requireContext(), "All widgets restored", Toast.LENGTH_SHORT).show()
            true
        }
    }

    private fun setUpMealReminders() {
        MEAL_REMINDER_CARDS.forEach { meal ->
            findPreference<MealReminderPreference>(meal.enabledKey)?.apply {
                onPickTime = {
                    pickMealTime(this, meal.minutesKey, meal.defaultMinutes)
                }
                setOnPreferenceChangeListener { _, _ ->
                    MealReminderScheduler.rescheduleAll(requireContext().applicationContext)
                    true
                }
            }
        }
        refreshMealReminderCards()
    }

    private fun pickMealTime(
        pref: MealReminderPreference,
        minutesKey: Preferences.Key<Long>,
        defaultMinutes: Long,
    ) {
        val stored = repo.getPreference(minutesKey) as? Long
        val current = MealReminderScheduler.clampMinutes(stored ?: defaultMinutes)
        val picker = MaterialTimePicker.Builder()
            .setHour((current / 60L).toInt())
            .setMinute((current % 60L).toInt())
            .setTitleText(resources.getText(pref.pickerTitle()))
            .build()
        picker.addOnPositiveButtonClickListener {
            val minutes = picker.hour * 60 + picker.minute
            val clamped = MealReminderScheduler.clampMinutes(minutes.toLong())
            repo.updatePreference(minutesKey, clamped.toLong())
            MealReminderScheduler.rescheduleAll(requireContext().applicationContext)
            pref.requestRebind()
        }
        picker.show(parentFragmentManager, "meal_time_${minutesKey.name}")
    }

    private fun refreshMealReminderCards() {
        MEAL_REMINDER_CARDS.forEach { meal ->
            findPreference<MealReminderPreference>(meal.enabledKey)?.requestRebind()
        }
    }

    private fun setUpScoreReminder() {
        findPreference<MealReminderPreference>(SCORE_REMINDER_CARD.enabledKey)?.apply {
            onPickTime = {
                pickScoreTime(this)
            }
            setOnPreferenceChangeListener { _, _ ->
                ScoreReminderScheduler.rescheduleAll(requireContext().applicationContext)
                true
            }
        }
    }

    private fun pickScoreTime(pref: MealReminderPreference) {
        val stored = repo.getPreference(SCORE_REMINDER_CARD.minutesKey) as? Long
        val current = ScoreReminderScheduler.clampMinutes(
            stored ?: SCORE_REMINDER_CARD.defaultMinutes
        )
        val picker = MaterialTimePicker.Builder()
            .setHour(current / 60)
            .setMinute(current % 60)
            .setTitleText(resources.getText(pref.pickerTitle()))
            .build()
        picker.addOnPositiveButtonClickListener {
            val minutes = picker.hour * 60 + picker.minute
            val clamped = ScoreReminderScheduler.clampMinutes(minutes.toLong())
            repo.updatePreference(SCORE_REMINDER_CARD.minutesKey, clamped.toLong())
            ScoreReminderScheduler.rescheduleAll(requireContext().applicationContext)
            pref.requestRebind()
        }
        picker.show(parentFragmentManager, "score_time_picker")
    }

    // ---- Coach section ----

    private fun coachRepository(): CoachRepository {
        val existing = coachRepo
        if (existing != null) return existing
        return CoachRepository.getInstance(requireActivity().application).also { coachRepo = it }
    }

    private fun setUpCoachPreferences() {
        if (settingsScreen != SettingsScreen.COACH) return

        findPreference<MealReminderPreference>(KEY_COACH_REMINDER)?.apply {
            onPickTime = { pickCoachTime(this) }
            setOnPreferenceChangeListener { _, _ ->
                // The switch persists AFTER the listener returns, so reschedule on the next loop;
                // doing it inline makes the scheduler read the pre-toggle value.
                view?.post { rescheduleCoachReminders() }
                true
            }
        }

        findPreference<SwitchPreferenceCompat>(KEY_COACH_ENABLED)?.setOnPreferenceChangeListener { _, _ ->
            view?.post { rescheduleCoachReminders() }
            true
        }

        KEY_COACH_TARGET_ROWS.forEach { (bucket, key) ->
            findPreference<Preference>(key)?.setOnPreferenceClickListener {
                showCoachTargetDialog(bucket)
                true
            }
        }

        findPreference<Preference>(KEY_COACH_MAX_HR_ROW)?.setOnPreferenceClickListener {
            showCoachMaxHrDialog()
            true
        }

        findPreference<Preference>(KEY_COACH_HR_ACCESS_ROW)?.setOnPreferenceClickListener {
            runCatching { coachHeartRateLauncher.launch(setOf(HealthConnectPermissions.heartRatePermission)) }
                .onFailure { Log.w("MainFragment", "Heart-rate permission request failed", it) }
            true
        }

        findPreference<Preference>(KEY_COACH_BACKGROUND_ROW)?.setOnPreferenceClickListener {
            requestCoachBackgroundAccess()
            true
        }

        refreshCoachSummaries()
    }

    private fun pickCoachTime(card: MealReminderPreference) {
        lifecycleScope.launch {
            val stored = withContext(Dispatchers.IO) {
                repo.getPreference(PreferencesKeys.COACH_NUDGE_MINUTES) as? Long
            }
            val current = CoachReminderScheduler.clampMinutes(
                stored ?: CoachReminderScheduler.DEFAULT_MINUTES.toLong()
            )
            val picker = MaterialTimePicker.Builder()
                .setHour(current / 60)
                .setMinute(current % 60)
                .setTitleText(resources.getText(card.pickerTitle()))
                .build()
            picker.addOnPositiveButtonClickListener {
                val minutes = CoachReminderScheduler.clampMinutes((picker.hour * 60 + picker.minute).toLong())
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        repo.updatePreference(PreferencesKeys.COACH_NUDGE_MINUTES, minutes.toLong())
                    }
                    rescheduleCoachReminders()
                    card.requestRebind()
                }
            }
            picker.show(parentFragmentManager, "coach_time")
        }
    }

    private fun rescheduleCoachReminders() {
        val appContext = requireContext().applicationContext
        coachAlarmScope.launch {
            CoachReminderScheduler.rescheduleAll(appContext)
        }
    }

    /** Targets, zones and access rows, all read off the main thread. */
    private fun refreshCoachSummaries() {
        if (settingsScreen != SettingsScreen.COACH) return
        findPreference<MealReminderPreference>(KEY_COACH_REMINDER)?.requestRebind()
        refreshCoachBackgroundSummary()
        lifecycleScope.launch {
            val ctx = context ?: return@launch
            val repo = coachRepository()
            val (targets, setup) = withContext(Dispatchers.IO) {
                repo.targetsBlocking() to WeeklyCoach.zoneSetup(repo.manualMaxHrBlocking(), repo.allSessionsBlocking())
            }
            val hrGranted = withContext(Dispatchers.IO) {
                runCatching {
                    HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE &&
                        HealthConnectPermissions.heartRatePermission in
                        HealthConnectClient.getOrCreate(ctx).permissionController.getGrantedPermissions()
                }.getOrDefault(false)
            }
            if (!isAdded) return@launch
            KEY_COACH_TARGET_ROWS.forEach { (bucket, key) ->
                val minutes = targets.minutesFor(bucket)
                findPreference<Preference>(key)?.summary = getString(
                    R.string.coach_settings_target_summary,
                    CoachFormat.minutes(ctx, minutes),
                    CoachFormat.minutes(ctx, minutes * WeeklyTargets.STRETCH_MULTIPLIER),
                )
            }
            val z = setup.zones
            findPreference<Preference>(KEY_COACH_MAX_HR_ROW)?.summary = getString(
                if (setup.source == com.bruhascended.fitapp.coach.MaxHrSource.MANUAL) {
                    R.string.coach_settings_max_hr_summary_manual
                } else {
                    R.string.coach_settings_max_hr_summary_auto
                },
                z.maxHr, z.zone2FromBpm, z.zone3FromBpm - 1, z.zone3FromBpm,
            )
            findPreference<Preference>(KEY_COACH_HR_ACCESS_ROW)?.summary = getString(
                if (hrGranted) R.string.coach_settings_hr_access_on else R.string.coach_settings_hr_access_off
            )
        }
    }

    private fun coachDialogInputContainer(input: EditText): FrameLayout {
        val pad = (24 * resources.displayMetrics.density).toInt()
        return FrameLayout(input.context).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
    }

    private fun showCoachTargetDialog(bucket: TrainingBucket) {
        lifecycleScope.launch {
            val ctx = context ?: return@launch
            val targets = coachRepository().targets()
            if (!isAdded) return@launch
            val input = EditText(ctx).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                hint = getString(R.string.coach_settings_target_hint)
                setText(targets.minutesFor(bucket).toString())
                selectAll()
            }
            AlertDialog.Builder(ctx)
                .setTitle(CoachFormat.bucketLabel(ctx, bucket))
                .setMessage(R.string.coach_settings_target_dialog_message)
                .setView(coachDialogInputContainer(input))
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    val minutes = input.text.toString().trim().toIntOrNull()
                        ?.takeIf { it in WeeklyTargets.MIN_TARGET_MINUTES..WeeklyTargets.MAX_TARGET_MINUTES }
                    if (minutes == null) {
                        Toast.makeText(ctx, R.string.coach_settings_value_invalid, Toast.LENGTH_LONG).show()
                        return@setPositiveButton
                    }
                    val updated = when (bucket) {
                        TrainingBucket.STRENGTH -> targets.copy(strengthMinutes = minutes)
                        TrainingBucket.ZONE3 -> targets.copy(zone3Minutes = minutes)
                        TrainingBucket.ZONE2 -> targets.copy(zone2Minutes = minutes)
                    }
                    lifecycleScope.launch {
                        coachRepository().saveTargets(updated)
                        refreshCoachSummaries()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    /** Empty means automatic. */
    private fun showCoachMaxHrDialog() {
        lifecycleScope.launch {
            val ctx = context ?: return@launch
            val manual = coachRepository().manualMaxHr()
            if (!isAdded) return@launch
            val input = EditText(ctx).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                hint = getString(R.string.coach_settings_max_hr_hint)
                setText(manual?.toString().orEmpty())
                selectAll()
            }
            AlertDialog.Builder(ctx)
                .setTitle(R.string.coach_settings_max_hr_title)
                .setMessage(R.string.coach_settings_max_hr_dialog_message)
                .setView(coachDialogInputContainer(input))
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    val raw = input.text.toString().trim()
                    val bpm = if (raw.isEmpty()) {
                        null
                    } else {
                        raw.toIntOrNull()?.takeIf { it in HrZones.MIN_MAX_HR..HrZones.MAX_MAX_HR } ?: run {
                            Toast.makeText(ctx, R.string.coach_settings_value_invalid, Toast.LENGTH_LONG).show()
                            return@setPositiveButton
                        }
                    }
                    lifecycleScope.launch {
                        coachRepository().saveManualMaxHr(bpm)
                        refreshCoachSummaries()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    /**
     * Background reads are a Health Connect FEATURE as well as a permission: where the feature is
     * unavailable, requesting the permission silently does nothing. Checked first so the row never
     * offers something the device cannot grant.
     */
    private fun backgroundReadSupported(client: HealthConnectClient): Boolean =
        client.features.getFeatureStatus(
            androidx.health.connect.client.HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND
        ) == androidx.health.connect.client.HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

    private fun requestCoachBackgroundAccess() {
        val hostView = view ?: return
        lifecycleScope.launch {
            val ctx = context ?: return@launch
            val supported = withContext(Dispatchers.IO) {
                runCatching {
                    HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE &&
                        backgroundReadSupported(HealthConnectClient.getOrCreate(ctx))
                }.getOrDefault(false)
            }
            if (!supported) {
                Toast.makeText(ctx, R.string.coach_settings_background_unavailable, Toast.LENGTH_LONG)
                    .show()
                return@launch
            }
            hostView.post {
                runCatching {
                    coachBackgroundLauncher.launch(setOf(HealthConnectPermissions.backgroundReadPermission))
                }.onFailure { Log.w("MainFragment", "Background permission request failed", it) }
            }
        }
    }

    private fun refreshCoachBackgroundSummary() {
        val pref = findPreference<Preference>(KEY_COACH_BACKGROUND_ROW) ?: return
        lifecycleScope.launch {
            val ctx = context ?: return@launch
            val granted = withContext(Dispatchers.IO) {
                runCatching {
                    if (HealthConnectClient.getSdkStatus(ctx) != HealthConnectClient.SDK_AVAILABLE) {
                        null
                    } else {
                        val client = HealthConnectClient.getOrCreate(ctx)
                        if (!backgroundReadSupported(client)) null
                        else client.permissionController.getGrantedPermissions()
                    }
                }.getOrNull()
            }
            if (!isAdded) return@launch
            pref.summary = when {
                granted == null -> getString(R.string.coach_settings_background_unavailable)
                HealthConnectPermissions.backgroundReadPermission in granted ->
                    getString(R.string.coach_settings_background_summary_on)
                else -> getString(R.string.coach_settings_background_summary_off)
            }
        }
    }
}
