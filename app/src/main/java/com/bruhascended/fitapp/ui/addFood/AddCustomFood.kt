package com.bruhascended.fitapp.ui.addFood

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.os.Bundle
import android.view.MenuItem
import android.widget.DatePicker
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.databinding.DataBindingUtil
import com.bruhascended.db.food.entities.Entry
import com.bruhascended.db.food.entities.Food
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.food.types.QuantityType
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.databinding.ActivityAddCustomFoodBinding
import com.bruhascended.fitapp.repository.FoodEntryRepository
import com.bruhascended.fitapp.ui.addFood.adapters.CustomArrayAdapter
import com.bruhascended.fitapp.util.DateTimePresenter
import com.bruhascended.fitapp.util.applyStatusBarPadding
import com.bruhascended.fitapp.util.setupToolbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.launch
import java.util.*
import kotlin.math.roundToInt
import com.bruhascended.fitapp.ui.theme.ThemeManager

const val TIME = "time"

class AddCustomFood : AppCompatActivity() {
    companion object {
        const val EXTRA_DRAFT_FOOD_NAME = "DRAFT_FOOD_NAME"
        const val EXTRA_DRAFT_QUANTITY = "DRAFT_QUANTITY"
        const val EXTRA_DRAFT_QUANTITY_TYPE = "DRAFT_QUANTITY_TYPE"
        const val EXTRA_DRAFT_CALORIES = "DRAFT_CALORIES"
        const val EXTRA_DRAFT_CARBS = "DRAFT_CARBS"
        const val EXTRA_DRAFT_FAT = "DRAFT_FAT"
        const val EXTRA_DRAFT_PROTEIN = "DRAFT_PROTEIN"
        const val EXTRA_DRAFT_ADDED_SUGAR = "DRAFT_ADDED_SUGAR"
        const val EXTRA_DRAFT_SATURATED_FAT = "DRAFT_SATURATED_FAT"
        const val EXTRA_DRAFT_SODIUM = "DRAFT_SODIUM"
        const val EXTRA_DRAFT_THC = "DRAFT_THC"
        const val EXTRA_DRAFT_ALCOHOL = "DRAFT_ALCOHOL"
    }

    private lateinit var binding: ActivityAddCustomFoodBinding
    private val viewsLIst = mutableListOf<TextView>()
    private val nutritionViewsList = mutableListOf<TextView>()
    private var millis: Long = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        val _isDark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        ThemeManager.applyTheme(this, _isDark)

        super.onCreate(savedInstanceState)
        binding = DataBindingUtil.setContentView(this, R.layout.activity_add_custom_food)
        binding.appBarLayout.applyStatusBarPadding()
        setupToolbar(binding.toolbar, home = true)

        if (savedInstanceState?.get(TIME) == null) {
            setUpDefaultValues()
        } else {
            millis = savedInstanceState.get(TIME) as Long
            binding.content.datePicker.setText(getDateLabel(millis), false)
            binding.content.timePicker.setText(
                DateTimePresenter(this@AddCustomFood, millis).condensedTime
            )
        }

        populateViewsList()
        setUpQuantityTypeDropDown()
        setUpDatePickerDropdown()
        setUpTimePickerDialog()
        applySmartCaptureDraft()

        binding.submit.setOnClickListener {
            checkData()
        }
    }

    /* we are only saving millis(DatePicker time) as millis
    will be lost, although the date text retains but we won't
    be converting the DatePicker text to millis, instead we will
    be syncing millis so that it matches DatePicker text*/
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(TIME, millis)
    }

    private fun setUpDefaultValues() {
        millis = Calendar.getInstance().apply {
            set(Calendar.MILLISECOND, 0)
            set(Calendar.SECOND, 0)
        }.timeInMillis
        binding.content.apply {
            datePicker.setText(getDateLabel(millis), false)
            timePicker.setText(
                DateTimePresenter(this@AddCustomFood, millis).condensedTime
            )
        }
    }

    private fun populateViewsList() {
        viewsLIst.apply {
            add(binding.content.foodName)        // 0
            add(binding.content.textviewEnergy)  // 1
            add(binding.content.quantity)        // 2
            add(binding.content.amountDropdown)  // 3
            add(binding.content.timePicker)      // 4
        }
        nutritionViewsList.apply {
            add(binding.content.textviewCarbs)    // 0
            add(binding.content.textviewFat)      // 1
            add(binding.content.textviewProtein)  // 2
            add(binding.content.textviewAddedSugar) // 3
            add(binding.content.textviewSaturatedFat) // 4
            add(binding.content.textviewSodium)   // 5
            add(binding.content.textviewThc)      // 6
            add(binding.content.textviewAlcohol)  // 7
        }
    }

    /* This function is the entry point for checking views and ensures
    views values are not null before calling submitData() */
    private fun checkData() {
        if (checkViews()) {
            if (checkNutrientViews())
                submitData()
            else showNutritionAlertDialog()
        } else showFillDataNutritionDialog()
    }

    private fun checkNutrientViews(): Boolean {
        for (i in 0..2) {
            if (nutritionViewsList[i].text.isNullOrEmpty()) return false
        }
        return true
    }

    private fun checkViews(): Boolean {
        for (view in viewsLIst) {
            if (view.text.isNullOrEmpty()) return false
        }
        return true
    }

    /* This function helps insert data to db and this function is safe
    and is only called after checking all the views, that whether they
    are null or not */
    private fun submitData() {
        val db by FoodEntryRepository.Delegate(application)
        val weightInfoMap = EnumMap<QuantityType, Double>(QuantityType::class.java)
        val nutrientInfoMap = EnumMap<NutrientType, Double>(NutrientType::class.java)
        val calories = viewsLIst[1].text.toString().toDouble()
        val quantity = viewsLIst[2].text.toString().toDouble()

        weightInfoMap[QuantityType.valueOf(viewsLIst[3].text.toString())] = 1.0
        for (value in NutrientType.values()) {
            nutritionViewsList.let {
                val text = it[value.ordinal].text
                if (!text.isNullOrEmpty()) {
                    nutrientInfoMap[value] = text.toString().toDouble() / quantity
                } else {
                    nutrientInfoMap[value] = 0.0
                }
            }
        }
        val food = Food(
            viewsLIst[0].text.toString(),
            calories / quantity,
            weightInfoMap,
            nutrientInfoMap
        )
        val entry = Entry(
            calories.roundToInt(),
            quantity,
            QuantityType.valueOf(viewsLIst[3].text.toString()),
            millis
        )
        CoroutineScope(IO).launch { db.writeEntry(food, entry) }
        setResult(Activity.RESULT_OK)
        finish()
    }

    private fun showFillDataNutritionDialog() {
        val builder = AlertDialog.Builder(this)
        builder.apply {
            setMessage(getString(R.string.fill_details_dialog_text))
            setPositiveButton(getString(R.string.ok)) { dialog, which ->
                dialog.dismiss()
            }
        }

        val alertDialog = builder.create()
        alertDialog.show()
    }

    private fun showNutritionAlertDialog() {
        val builder = AlertDialog.Builder(this)
        builder.apply {
            setMessage(getString(R.string.alert_dialog_text))
            setPositiveButton(getString(R.string.continue_text)) { dialog, which ->
                submitData()
            }
            setNegativeButton(getString(R.string.back)) { dialog, which ->
                dialog.dismiss()
            }
        }

        val alertDialog = builder.create()
        alertDialog.show()
    }

    private fun setUpQuantityTypeDropDown() {
        binding.content.amountDropdown.setAdapter(CustomArrayAdapter(this,
            R.layout.item_dropdown,
            Array(QuantityType.values().size) {
                QuantityType.values()[it].toString()
            }
        ))
    }

    private fun applySmartCaptureDraft() {
        val draftFoodName = intent.getStringExtra(EXTRA_DRAFT_FOOD_NAME) ?: return
        binding.content.apply {
            foodName.setText(draftFoodName)
            quantity.setText(intent.getDoubleExtra(EXTRA_DRAFT_QUANTITY, 1.0).toString())
            amountDropdown.setText(
                intent.getStringExtra(EXTRA_DRAFT_QUANTITY_TYPE) ?: QuantityType.Serving.toString(),
                false
            )
            textviewEnergy.setText(intent.getDoubleExtra(EXTRA_DRAFT_CALORIES, 0.0).toString())
            textviewCarbs.setText(intent.getDoubleExtra(EXTRA_DRAFT_CARBS, 0.0).toString())
            textviewFat.setText(intent.getDoubleExtra(EXTRA_DRAFT_FAT, 0.0).toString())
            textviewProtein.setText(intent.getDoubleExtra(EXTRA_DRAFT_PROTEIN, 0.0).toString())
            textviewAddedSugar.setText(intent.getDoubleExtra(EXTRA_DRAFT_ADDED_SUGAR, 0.0).toString())
            textviewSaturatedFat.setText(intent.getDoubleExtra(EXTRA_DRAFT_SATURATED_FAT, 0.0).toString())
            textviewSodium.setText(intent.getDoubleExtra(EXTRA_DRAFT_SODIUM, 0.0).toString())
            textviewThc.setText(intent.getDoubleExtra(EXTRA_DRAFT_THC, 0.0).toString())
            textviewAlcohol.setText(intent.getDoubleExtra(EXTRA_DRAFT_ALCOHOL, 0.0).toString())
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
        binding.content.datePicker.setAdapter(
            CustomArrayAdapter(this, R.layout.item_dropdown, options)
        )
        binding.content.datePicker.setOnItemClickListener { _, _, position, _ ->
            val selectedCal = Calendar.getInstance().apply { timeInMillis = millis }
            val todayCal = Calendar.getInstance()
            when (position) {
                0 -> { // Today
                    selectedCal.set(Calendar.YEAR, todayCal.get(Calendar.YEAR))
                    selectedCal.set(Calendar.MONTH, todayCal.get(Calendar.MONTH))
                    selectedCal.set(Calendar.DAY_OF_MONTH, todayCal.get(Calendar.DAY_OF_MONTH))
                    millis = selectedCal.timeInMillis
                    binding.content.datePicker.setText(getString(R.string.today), false)
                }
                1 -> { // Yesterday
                    todayCal.add(Calendar.DAY_OF_YEAR, -1)
                    selectedCal.set(Calendar.YEAR, todayCal.get(Calendar.YEAR))
                    selectedCal.set(Calendar.MONTH, todayCal.get(Calendar.MONTH))
                    selectedCal.set(Calendar.DAY_OF_MONTH, todayCal.get(Calendar.DAY_OF_MONTH))
                    millis = selectedCal.timeInMillis
                    binding.content.datePicker.setText(getString(R.string.yesterday), false)
                }
                2 -> { // Day before yesterday
                    todayCal.add(Calendar.DAY_OF_YEAR, -2)
                    selectedCal.set(Calendar.YEAR, todayCal.get(Calendar.YEAR))
                    selectedCal.set(Calendar.MONTH, todayCal.get(Calendar.MONTH))
                    selectedCal.set(Calendar.DAY_OF_MONTH, todayCal.get(Calendar.DAY_OF_MONTH))
                    millis = selectedCal.timeInMillis
                    binding.content.datePicker.setText(getString(R.string.day_before_yesterday), false)
                }
                3 -> { // Custom historic date
                    val cal = Calendar.getInstance().apply { timeInMillis = millis }
                    DatePickerDialog(
                        this,
                        { _, year, month, dayOfMonth ->
                            val selected = Calendar.getInstance().apply {
                                timeInMillis = millis
                                set(Calendar.YEAR, year)
                                set(Calendar.MONTH, month)
                                set(Calendar.DAY_OF_MONTH, dayOfMonth)
                            }
                            millis = selected.timeInMillis
                            binding.content.datePicker.setText(getDateLabel(millis), false)
                        },
                        cal.get(Calendar.YEAR),
                        cal.get(Calendar.MONTH),
                        cal.get(Calendar.DAY_OF_MONTH)
                    ).show()
                }
            }
        }
    }

    private fun setUpTimePickerDialog() {
        binding.content.timePicker.setOnClickListener {
            val cal = Calendar.getInstance().apply { timeInMillis = millis }
            android.app.TimePickerDialog(
                this,
                { _, hourOfDay, minute ->
                    val selected = Calendar.getInstance().apply {
                        timeInMillis = millis
                        set(Calendar.HOUR_OF_DAY, hourOfDay)
                        set(Calendar.MINUTE, minute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    millis = selected.timeInMillis
                    binding.content.timePicker.setText(
                        DateTimePresenter(this, millis).condensedTime
                    )
                },
                cal.get(Calendar.HOUR_OF_DAY),
                cal.get(Calendar.MINUTE),
                android.text.format.DateFormat.is24HourFormat(this)
            ).show()
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            onBackPressed()
            true
        }
        else -> false
    }
}
