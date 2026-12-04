package com.bruhascended.fitapp.ui.logweight

import com.bruhascended.fitapp.health.HealthConnectWeightSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.res.Configuration
import android.graphics.Paint
import android.os.Bundle
import android.view.ViewGroup
import android.widget.EditText
import android.widget.NumberPicker
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.Divider
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.bruhascended.db.weight.entities.WeightEntry
import com.bruhascended.db.weight.types.WeightType
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.reminders.WeightReminderScheduler
import com.bruhascended.fitapp.repository.WeightEntryRepository
import com.bruhascended.fitapp.ui.theme.FitAppTheme
import com.bruhascended.fitapp.ui.theme.ThemeManager
import com.bruhascended.fitapp.util.DateTimePresenter
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.icons.filled.ArrowDropDown
import java.util.Calendar

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.layout.width
import com.bruhascended.fitapp.repository.PreferencesRepository

class LogWeightActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val isDark =
            resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        ThemeManager.applyTheme(this, isDark)

        super.onCreate(savedInstanceState)
        val repo = WeightEntryRepository(this)
        val prefRepo = PreferencesRepository(this)
        val weightEntryToEdit = intent.getSerializableExtra(KEY_WEIGHT_ENTRY) as? WeightEntry
        val isCm = prefRepo.readBodyMeasurementUnit() == PreferencesRepository.UNIT_CENTIMETERS
        val unitLabel = if (isCm) "cm" else "in"

        setContent {
            FitAppTheme {
                var initialWeight by remember { mutableStateOf(87.8) }
                var initialChest by remember { mutableStateOf<Double?>(null) }
                var initialWaist by remember { mutableStateOf<Double?>(null) }
                var latestWeightEntry by remember { mutableStateOf<WeightEntry?>(null) }
                var initialTimeMillis by remember { mutableStateOf(System.currentTimeMillis()) }
                LaunchedEffect(Unit) {
                    val latest = withContext(Dispatchers.IO) { repo.latestSync() }
                    latestWeightEntry = latest
                    if (weightEntryToEdit != null) {
                        initialWeight = weightEntryToEdit.weight * weightEntryToEdit.type.conversionRatio
                        initialTimeMillis = weightEntryToEdit.timeInMillis
                        initialChest = weightEntryToEdit.chest
                        initialWaist = weightEntryToEdit.waist
                    } else if (latest != null) {
                        initialWeight = latest.weight * latest.type.conversionRatio
                        initialChest = latest.chest
                        initialWaist = latest.waist
                    }
                }
                LogWeightScreen(
                    initialWeight = initialWeight,
                    initialTimeMillis = initialTimeMillis,
                    initialChest = initialChest,
                    initialWaist = initialWaist,
                    latestWeightEntry = latestWeightEntry,
                    unitLabel = unitLabel,
                    onBack = { finish() },
                    onSave = { weight, timeMillis, chest, waist ->
                        lifecycleScope.launch {
                            repo.writeEntry(
                                WeightEntry(
                                    weight = weight,
                                    type = WeightType.Kilogram,
                                    timeInMillis = timeMillis,
                                    hcId = weightEntryToEdit?.hcId,
                                    chest = chest,
                                    waist = waist,
                                    id = weightEntryToEdit?.id ?: 0L,
                                )
                            )
                            // Push to Health Connect right away so Fit shows it without waiting for a resume.
                            withContext(Dispatchers.IO) {
                                HealthConnectWeightSync.exportNow(applicationContext, repo.loadAllSync())
                            }
                            WeightReminderScheduler.rescheduleAll(this@LogWeightActivity)
                            Toast.makeText(
                                this@LogWeightActivity,
                                getString(R.string.weight_log_saved),
                                Toast.LENGTH_SHORT,
                            ).show()
                            finish()
                        }
                    },
                )
            }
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

    @Composable
    private fun LogWeightScreen(
        initialWeight: Double,
        initialTimeMillis: Long,
        initialChest: Double?,
        initialWaist: Double?,
        latestWeightEntry: WeightEntry?,
        unitLabel: String,
        onBack: () -> Unit,
        onSave: (Double, Long, Double?, Double?) -> Unit,
    ) {
        val normalizedInitial = initialWeight.coerceIn(MIN_WEIGHT_KG, MAX_WEIGHT_KG)
        val initialTenths = (normalizedInitial * 10).roundToInt()
        var kilograms by remember(initialTenths) {
            mutableIntStateOf((initialTenths / 10).coerceIn(MIN_WEIGHT_KG.toInt(), MAX_WEIGHT_KG.toInt()))
        }
        var tenths by remember(initialTenths) {
            mutableIntStateOf((initialTenths % 10).takeIf { kilograms < MAX_WEIGHT_KG.toInt() } ?: 0)
        }
        if (kilograms >= MAX_WEIGHT_KG.toInt() && tenths != 0) {
            tenths = 0
        }
        val selectedWeight = kilograms + tenths / 10.0
        
        var selectedTimeMillis by remember(initialTimeMillis) { mutableStateOf(initialTimeMillis) }
        var chestInput by remember(initialChest) { mutableStateOf(initialChest?.toString() ?: "") }
        var waistInput by remember(initialWaist) { mutableStateOf(initialWaist?.toString() ?: "") }
        var dropdownExpanded by remember { mutableStateOf(false) }
        val context = LocalContext.current

        var kgPicker: NumberPicker? by remember { mutableStateOf(null) }
        var tenthsPicker: NumberPicker? by remember { mutableStateOf(null) }

        fun updateDateOnly(year: Int, month: Int, dayOfMonth: Int) {
            val cal = Calendar.getInstance().apply {
                timeInMillis = selectedTimeMillis
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month)
                set(Calendar.DAY_OF_MONTH, dayOfMonth)
            }
            selectedTimeMillis = cal.timeInMillis
        }

        Surface(
            color = MaterialTheme.colors.background,
            contentColor = MaterialTheme.colors.onBackground,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState()),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(80.dp)
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.Close, contentDescription = getString(R.string.back))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        kgPicker?.clearFocus()
                        tenthsPicker?.clearFocus()
                        val finalKg = kgPicker?.value ?: kilograms
                        val finalTenths = tenthsPicker?.value ?: tenths
                        val finalWeight = finalKg + finalTenths / 10.0
                        val finalChest = chestInput.toDoubleOrNull()
                        val finalWaist = waistInput.toDoubleOrNull()
                        onSave(finalWeight, selectedTimeMillis, finalChest, finalWaist)
                    }) {
                        Text(getString(R.string.save))
                    }
                }

                Text(
                    text = getString(R.string.log_weight),
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Normal,
                    modifier = Modifier.padding(
                        start = 32.dp,
                        end = 32.dp,
                        top = 28.dp,
                        bottom = if (latestWeightEntry != null) 4.dp else 28.dp
                    ),
                )
                if (latestWeightEntry != null) {
                    val dateLabel = getDateLabel(latestWeightEntry.timeInMillis)
                    val weightVal = latestWeightEntry.weight * latestWeightEntry.type.conversionRatio
                    val weightText = String.format(java.util.Locale.US, "%.1f kg", weightVal)
                    Text(
                        text = "Last logged: $weightText ($dateLabel)",
                        fontSize = 15.sp,
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.6f),
                        modifier = Modifier.padding(start = 32.dp, end = 32.dp, bottom = 24.dp),
                    )
                }

                Divider(color = MaterialTheme.colors.onSurface.copy(alpha = 0.16f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = getString(R.string.time),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 32.dp, top = 24.dp, bottom = 24.dp),
                    )
                    Box(modifier = Modifier.padding(end = 16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { dropdownExpanded = true }
                        ) {
                            Text(
                                text = getDateLabel(selectedTimeMillis),
                                fontSize = 18.sp,
                                color = MaterialTheme.colors.primary,
                                fontWeight = FontWeight.Medium,
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Select Date",
                                tint = MaterialTheme.colors.primary,
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = dropdownExpanded,
                            onDismissRequest = { dropdownExpanded = false }
                        ) {
                            DropdownMenuItem(
                                onClick = {
                                    val todayCal = Calendar.getInstance()
                                    updateDateOnly(todayCal.get(Calendar.YEAR), todayCal.get(Calendar.MONTH), todayCal.get(Calendar.DAY_OF_MONTH))
                                    dropdownExpanded = false
                                }
                            ) {
                                Text(getString(R.string.today))
                            }
                            DropdownMenuItem(
                                onClick = {
                                    val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
                                    updateDateOnly(yesterdayCal.get(Calendar.YEAR), yesterdayCal.get(Calendar.MONTH), yesterdayCal.get(Calendar.DAY_OF_MONTH))
                                    dropdownExpanded = false
                                }
                            ) {
                                Text(getString(R.string.yesterday))
                            }
                            DropdownMenuItem(
                                onClick = {
                                    val dayBeforeCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -2) }
                                    updateDateOnly(dayBeforeCal.get(Calendar.YEAR), dayBeforeCal.get(Calendar.MONTH), dayBeforeCal.get(Calendar.DAY_OF_MONTH))
                                    dropdownExpanded = false
                                }
                            ) {
                                Text(getString(R.string.day_before_yesterday))
                            }
                            DropdownMenuItem(
                                onClick = {
                                    dropdownExpanded = false
                                    val cal = Calendar.getInstance().apply { timeInMillis = selectedTimeMillis }
                                    DatePickerDialog(
                                        context,
                                        { _, year, month, dayOfMonth ->
                                            updateDateOnly(year, month, dayOfMonth)
                                        },
                                        cal.get(Calendar.YEAR),
                                        cal.get(Calendar.MONTH),
                                        cal.get(Calendar.DAY_OF_MONTH)
                                    ).show()
                                }
                            ) {
                                Text(getString(R.string.custom_historic_date) + "...")
                            }
                        }
                    }

                    Text(
                        text = DateTimePresenter(LocalContext.current, selectedTimeMillis).condensedTime,
                        fontSize = 18.sp,
                        color = MaterialTheme.colors.primary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .padding(end = 32.dp)
                            .clickable {
                                val cal = Calendar.getInstance().apply { timeInMillis = selectedTimeMillis }
                                android.app.TimePickerDialog(
                                    context,
                                    { _, hourOfDay, minute ->
                                        val selected = Calendar.getInstance().apply {
                                            timeInMillis = selectedTimeMillis
                                            set(Calendar.HOUR_OF_DAY, hourOfDay)
                                            set(Calendar.MINUTE, minute)
                                            set(Calendar.SECOND, 0)
                                            set(Calendar.MILLISECOND, 0)
                                        }
                                        selectedTimeMillis = selected.timeInMillis
                                    },
                                    cal.get(Calendar.HOUR_OF_DAY),
                                    cal.get(Calendar.MINUTE),
                                    android.text.format.DateFormat.is24HourFormat(context)
                                ).show()
                            },
                    )
                }

                Divider(color = MaterialTheme.colors.onSurface.copy(alpha = 0.16f))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = getString(R.string.weight),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(text = "kg", fontSize = 18.sp)
                }

                WeightPicker(
                    kilograms = kilograms,
                    tenths = tenths,
                    onKilogramsChange = {
                        kilograms = it
                        if (it >= MAX_WEIGHT_KG.toInt()) tenths = 0
                    },
                    onTenthsChange = { tenths = it },
                    onKgPickerCreated = { kgPicker = it },
                    onTenthsPickerCreated = { tenthsPicker = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp),
                )

                Divider(color = MaterialTheme.colors.onSurface.copy(alpha = 0.16f))

                Text(
                    text = "Body Measurements",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 32.dp, top = 20.dp, bottom = 8.dp),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Chest",
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = chestInput,
                        onValueChange = { chestInput = it },
                        placeholder = { Text("Optional") },
                        trailingIcon = { Text(unitLabel, modifier = Modifier.padding(end = 8.dp)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.width(140.dp),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Waist",
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = waistInput,
                        onValueChange = { waistInput = it },
                        placeholder = { Text("Optional") },
                        trailingIcon = { Text(unitLabel, modifier = Modifier.padding(end = 8.dp)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.width(140.dp),
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    @Composable
    private fun WeightPicker(
        kilograms: Int,
        tenths: Int,
        onKilogramsChange: (Int) -> Unit,
        onTenthsChange: (Int) -> Unit,
        onKgPickerCreated: (NumberPicker) -> Unit,
        onTenthsPickerCreated: (NumberPicker) -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val textColor = MaterialTheme.colors.onSurface.toArgb()
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NumberPickerColumn(
                    minValue = MIN_WEIGHT_KG.toInt(),
                    maxValue = MAX_WEIGHT_KG.toInt(),
                    value = kilograms,
                    onValueChange = onKilogramsChange,
                    onPickerCreated = onKgPickerCreated,
                    textColor = textColor,
                    modifier = Modifier.size(width = 112.dp, height = 180.dp),
                )
                Text(
                    text = ".",
                    fontSize = 28.sp,
                    color = MaterialTheme.colors.onSurface,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                NumberPickerColumn(
                    minValue = 0,
                    maxValue = if (kilograms >= MAX_WEIGHT_KG.toInt()) 0 else 9,
                    value = tenths,
                    formatter = { it.toString() },
                    onValueChange = onTenthsChange,
                    onPickerCreated = onTenthsPickerCreated,
                    textColor = textColor,
                    modifier = Modifier.size(width = 96.dp, height = 180.dp),
                )
            }
        }
    }

    @Composable
    private fun NumberPickerColumn(
        minValue: Int,
        maxValue: Int,
        value: Int,
        onValueChange: (Int) -> Unit,
        onPickerCreated: (NumberPicker) -> Unit,
        textColor: Int,
        modifier: Modifier = Modifier,
        formatter: (Int) -> String = { value -> value.toString() },
    ) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                NumberPicker(context).apply {
                    descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
                    wrapSelectorWheel = maxValue > minValue
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    this.minValue = minValue
                    this.maxValue = maxValue
                    this.displayedValues = (minValue..maxValue)
                        .map { formatter(it) }
                        .toTypedArray()
                    this.value = value.coerceIn(minValue, maxValue)
                    setOnValueChangedListener { _, _, newValue -> onValueChange(newValue) }
                    onPickerCreated(this)
                }
            },
            update = { picker ->
                if (picker.minValue != minValue || picker.maxValue != maxValue) {
                    picker.displayedValues = null
                    picker.minValue = minValue
                    picker.maxValue = maxValue
                    picker.wrapSelectorWheel = maxValue > minValue
                    picker.displayedValues = (minValue..maxValue)
                        .map { formatter(it) }
                        .toTypedArray()
                }
                val coerced = value.coerceIn(minValue, maxValue)
                if (picker.value != coerced) {
                    picker.value = coerced
                }
                picker.applyTextColor(textColor)
            },
        )
    }

    private fun NumberPicker.applyTextColor(color: Int) {
        for (index in 0 until childCount) {
            (getChildAt(index) as? EditText)?.setTextColor(color)
        }
        runCatching {
            val paintField = NumberPicker::class.java.getDeclaredField("mSelectorWheelPaint")
            paintField.isAccessible = true
            (paintField.get(this) as? Paint)?.color = color
        }
        invalidate()
    }

    companion object {
        const val KEY_WEIGHT_ENTRY = "KEY_WEIGHT_ENTRY"
        private const val MIN_WEIGHT_KG = 1.0
        private const val MAX_WEIGHT_KG = 500.0
    }
}
