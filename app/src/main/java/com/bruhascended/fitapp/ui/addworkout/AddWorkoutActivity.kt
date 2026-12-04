package com.bruhascended.fitapp.ui.addworkout

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.DialogInterface
import android.os.Bundle
import android.text.format.DateFormat
import android.widget.DatePicker
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.lifecycleScope
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.databinding.ActivityAddWorkoutBinding
import com.bruhascended.fitapp.util.DateTimePresenter
import com.bruhascended.fitapp.util.setupToolbar
import com.bruhascended.fitapp.util.applyStatusBarPadding
import com.bruhascended.fitapp.ui.activityjournal.ActionDialogPresenter
import com.bruhascended.fitapp.ui.theme.ThemeManager
import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.activity.types.ActivityType
import com.bruhascended.fitapp.repository.ActivityEntryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.*

class AddWorkoutActivity : AppCompatActivity(), DatePickerDialog.OnDateSetListener {

    private lateinit var activityAdapter: ActivityArrayAdapter
    private lateinit var binding: ActivityAddWorkoutBinding
    private var millis: Long = 0
    
    private val startCal = Calendar.getInstance()
    private val endCal = Calendar.getInstance().apply {
        add(Calendar.MINUTE, 30)
    }

    private lateinit var repository: ActivityEntryRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        val _isDark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        ThemeManager.applyTheme(this, _isDark)

        super.onCreate(savedInstanceState)
        binding = DataBindingUtil.setContentView(this, R.layout.activity_add_workout)
        setupToolbar(binding.toolbar, home = true)
        binding.appBarLayout.applyStatusBarPadding()
        
        repository = ActivityEntryRepository(this)

        val entry = intent.getSerializableExtra(ActionDialogPresenter.KEY_ACTIVITY_ENTRY) as ActivityEntry?
        val isEdit = intent.action == ActionDialogPresenter.ACTION_EDIT_ACTIVITY_ENTRY

        millis = if (entry != null) {
            entry.startTime
        } else {
            Calendar.getInstance().apply {
                set(Calendar.MILLISECOND, 0)
                set(Calendar.SECOND, 0)
            }.timeInMillis
        }
        
        if (entry != null) {
            startCal.timeInMillis = entry.startTime
            endCal.timeInMillis = entry.startTime + (entry.duration ?: 0)
        }
        
        binding.workoutContent.datePicker.setText(getDateLabel(millis), false)
        binding.workoutContent.startTime.setText(DateTimePresenter(this, startCal.timeInMillis).condensedTime, false)
        binding.workoutContent.endTime.setText(DateTimePresenter(this, endCal.timeInMillis).condensedTime, false)

        setUpActivityDropDownListener()
        setUpDatePickerDropdown()
        setUpTimePickers()
        setUpIntensitySlider(entry)
        populateFields(entry)

        binding.submit.setOnClickListener {
            submitWorkout(entry, isEdit)
        }
    }

    private fun populateFields(entry: ActivityEntry?) {
        if (entry != null) {
            binding.workoutContent.textviewActivity.setText(entry.activity.getString(this), false)
            binding.workoutContent.edittextCalories.setText(entry.calories.toString())
            if (entry.steps != null) {
                binding.workoutContent.edittextSteps.setText(entry.steps.toString())
            }
            if (entry.distance != null) {
                binding.workoutContent.edittextDistance.setText(entry.distance.toString())
            }
        }
    }

    private fun setUpTimePickers() {
        binding.workoutContent.startTime.setOnClickListener {
            TimePickerDialog(
                this,
                { _, hourOfDay, minute ->
                    startCal.set(Calendar.HOUR_OF_DAY, hourOfDay)
                    startCal.set(Calendar.MINUTE, minute)
                    startCal.set(Calendar.SECOND, 0)
                    startCal.set(Calendar.MILLISECOND, 0)
                    binding.workoutContent.startTime.setText(DateTimePresenter(this, startCal.timeInMillis).condensedTime, false)
                },
                startCal.get(Calendar.HOUR_OF_DAY),
                startCal.get(Calendar.MINUTE),
                DateFormat.is24HourFormat(this)
            ).show()
        }

        binding.workoutContent.endTime.setOnClickListener {
            TimePickerDialog(
                this,
                { _, hourOfDay, minute ->
                    endCal.set(Calendar.HOUR_OF_DAY, hourOfDay)
                    endCal.set(Calendar.MINUTE, minute)
                    endCal.set(Calendar.SECOND, 0)
                    endCal.set(Calendar.MILLISECOND, 0)
                    binding.workoutContent.endTime.setText(DateTimePresenter(this, endCal.timeInMillis).condensedTime, false)
                },
                endCal.get(Calendar.HOUR_OF_DAY),
                endCal.get(Calendar.MINUTE),
                DateFormat.is24HourFormat(this)
            ).show()
        }
    }

    private fun setUpIntensitySlider(entry: ActivityEntry?) {
        val slider = binding.workoutContent.sliderIntensity
        val label = binding.workoutContent.textviewIntensityLabel
        
        slider.addOnChangeListener { _, value, _ ->
            label.text = "Intensity: ${value.toInt()}"
        }
        
        val intensity = entry?.intensity
        if (intensity != null) {
            slider.value = intensity.toFloat()
            label.text = "Intensity: $intensity"
        } else {
            slider.value = 3.0f
            label.text = "Intensity: 3"
        }
    }

    private fun submitWorkout(originalEntry: ActivityEntry?, isEdit: Boolean) {
        val selectedActivityName = binding.workoutContent.textviewActivity.text.toString()
        val activityType = ActivityType.values().find { it.getString(this) == selectedActivityName }
        if (activityType == null) {
            Toast.makeText(this, "Please select a workout type", Toast.LENGTH_SHORT).show()
            return
        }

        val caloriesStr = binding.workoutContent.edittextCalories.text.toString()
        val calories = caloriesStr.toIntOrNull()
        if (calories == null || calories <= 0) {
            Toast.makeText(this, "Please enter valid calories burned", Toast.LENGTH_SHORT).show()
            return
        }

        val dateCal = Calendar.getInstance().apply { timeInMillis = millis }
        
        val finalStartCal = Calendar.getInstance().apply {
            set(Calendar.YEAR, dateCal.get(Calendar.YEAR))
            set(Calendar.MONTH, dateCal.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, dateCal.get(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, startCal.get(Calendar.HOUR_OF_DAY))
            set(Calendar.MINUTE, startCal.get(Calendar.MINUTE))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val finalEndCal = Calendar.getInstance().apply {
            set(Calendar.YEAR, dateCal.get(Calendar.YEAR))
            set(Calendar.MONTH, dateCal.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, dateCal.get(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, endCal.get(Calendar.HOUR_OF_DAY))
            set(Calendar.MINUTE, endCal.get(Calendar.MINUTE))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        if (finalEndCal.before(finalStartCal)) {
            finalEndCal.add(Calendar.DAY_OF_MONTH, 1)
        }

        val durationMillis = finalEndCal.timeInMillis - finalStartCal.timeInMillis
        if (durationMillis <= 0) {
            Toast.makeText(this, "End time must be after start time", Toast.LENGTH_SHORT).show()
            return
        }

        val stepsStr = binding.workoutContent.edittextSteps.text.toString()
        val steps = stepsStr.toIntOrNull()

        val distanceStr = binding.workoutContent.edittextDistance.text.toString()
        val distance = distanceStr.toDoubleOrNull()

        val intensity = binding.workoutContent.sliderIntensity.value.toInt()

        val id = if (isEdit) originalEntry?.id else null
        val hcId = if (isEdit) originalEntry?.hcId else null

        val newEntry = ActivityEntry(
            activity = activityType,
            calories = calories,
            startTime = finalStartCal.timeInMillis,
            duration = durationMillis,
            distance = distance,
            steps = steps,
            intensity = intensity,
            hcId = hcId,
            id = id
        )

        lifecycleScope.launch(Dispatchers.IO) {
            repository.writeEntry(newEntry)
            
            try {
                val client = androidx.health.connect.client.HealthConnectClient.getOrCreate(this@AddWorkoutActivity)
                val granted = client.permissionController.getGrantedPermissions()
                if (granted.containsAll(com.bruhascended.fitapp.health.HealthConnectPermissions.readPermissions)) {
                    com.bruhascended.fitapp.health.HealthConnectActivityExport.upsertExportedActivityEntry(
                        client, 
                        com.bruhascended.fitapp.repository.PreferencesRepository(this@AddWorkoutActivity), 
                        newEntry
                    )
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            
            withContext(Dispatchers.Main) {
                Toast.makeText(this@AddWorkoutActivity, "Workout saved successfully", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private fun setUpActivityDropDownListener() {
        val builder = AlertDialog.Builder(this)
        activityAdapter = ActivityArrayAdapter(
            this,
            R.layout.item_activity_dropdown,
            ActivitiesMap.getPopularActivityTypesList(this).toMutableList()
        )
        builder.apply {
            setAdapter(activityAdapter, onActivityItemCLicked())
            setTitle(R.string.choose_activity)
        }

        val dialog = builder.create()
        binding.workoutContent.textviewActivity.setOnClickListener { dialog.show() }
    }

    private fun onActivityItemCLicked(): DialogInterface.OnClickListener {
        return DialogInterface.OnClickListener { dialog, which ->
            binding.workoutContent.textviewActivity.setText(activityAdapter.getItem(which)?.activityType, false)
            dialog.dismiss()
        }
    }

    private fun getDateLabel(millis: Long): String {
        val target = Calendar.getInstance().apply {
            timeInMillis = millis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val yesterday = Calendar.getInstance().apply {
            timeInMillis = today.timeInMillis
            add(Calendar.DAY_OF_YEAR, -1)
        }
        val dayBefore = Calendar.getInstance().apply {
            timeInMillis = today.timeInMillis
            add(Calendar.DAY_OF_YEAR, -2)
        }
        return when (target.timeInMillis) {
            today.timeInMillis -> getString(R.string.today)
            yesterday.timeInMillis -> getString(R.string.yesterday)
            dayBefore.timeInMillis -> getString(R.string.day_before_yesterday)
            else -> DateTimePresenter(this, millis).condensedDate
        }
    }

    private fun setUpDatePickerDropdown() {
        val options = arrayOf(
            getString(R.string.today),
            getString(R.string.yesterday),
            getString(R.string.day_before_yesterday),
            getString(R.string.custom_historic_date)
        )
        binding.workoutContent.datePicker.setAdapter(
            com.bruhascended.fitapp.ui.addFood.adapters.CustomArrayAdapter(this, R.layout.item_dropdown, options)
        )
        binding.workoutContent.datePicker.setOnItemClickListener { _, _, position, _ ->
            val selectedCal = Calendar.getInstance().apply { timeInMillis = millis }
            val todayCal = Calendar.getInstance()
            when (position) {
                0 -> { // Today
                    selectedCal.set(Calendar.YEAR, todayCal.get(Calendar.YEAR))
                    selectedCal.set(Calendar.MONTH, todayCal.get(Calendar.MONTH))
                    selectedCal.set(Calendar.DAY_OF_MONTH, todayCal.get(Calendar.DAY_OF_MONTH))
                    millis = selectedCal.timeInMillis
                    binding.workoutContent.datePicker.setText(getString(R.string.today), false)
                }
                1 -> { // Yesterday
                    todayCal.add(Calendar.DAY_OF_YEAR, -1)
                    selectedCal.set(Calendar.YEAR, todayCal.get(Calendar.YEAR))
                    selectedCal.set(Calendar.MONTH, todayCal.get(Calendar.MONTH))
                    selectedCal.set(Calendar.DAY_OF_MONTH, todayCal.get(Calendar.DAY_OF_MONTH))
                    millis = selectedCal.timeInMillis
                    binding.workoutContent.datePicker.setText(getString(R.string.yesterday), false)
                }
                2 -> { // Day before yesterday
                    todayCal.add(Calendar.DAY_OF_YEAR, -2)
                    selectedCal.set(Calendar.YEAR, todayCal.get(Calendar.YEAR))
                    selectedCal.set(Calendar.MONTH, todayCal.get(Calendar.MONTH))
                    selectedCal.set(Calendar.DAY_OF_MONTH, todayCal.get(Calendar.DAY_OF_MONTH))
                    millis = selectedCal.timeInMillis
                    binding.workoutContent.datePicker.setText(getString(R.string.day_before_yesterday), false)
                }
                3 -> { // Custom historic date
                    val cal = Calendar.getInstance().apply { timeInMillis = millis }
                    DatePickerDialog(
                        this,
                        this,
                        cal.get(Calendar.YEAR),
                        cal.get(Calendar.MONTH),
                        cal.get(Calendar.DAY_OF_MONTH)
                    ).show()
                }
            }
        }
    }

    override fun onDateSet(view: DatePicker?, year: Int, month: Int, dayOfMonth: Int) {
        val cal = Calendar.getInstance().apply {
            set(Calendar.MILLISECOND, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.HOUR_OF_DAY, 0)
            set(year, month, dayOfMonth)
        }
        millis = cal.timeInMillis
        binding.workoutContent.datePicker.setText(
            getDateLabel(millis),
            false
        )
    }
}
