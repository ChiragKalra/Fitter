package com.bruhascended.fitapp.ui.addFood

import android.app.Activity
import android.app.DatePickerDialog
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.MenuItem
import android.view.View
import android.widget.DatePicker
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.ViewModelProvider
import com.bruhascended.api.models.foodsv2.Hint
import com.bruhascended.db.food.entities.Entry
import com.bruhascended.db.food.entities.Food
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.food.entities.effectiveDisplayName
import com.bruhascended.db.food.types.QuantityType
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.databinding.ActivityFoodDetailsBinding
import com.bruhascended.fitapp.ui.addFood.adapters.CustomArrayAdapter
import com.bruhascended.fitapp.ui.addFood.entities.MultiViewType
import com.bruhascended.fitapp.ui.foodjournal.ActionDialogPresenter
import com.bruhascended.fitapp.util.*
import java.util.*
import com.bruhascended.fitapp.ui.theme.ThemeManager

const val DEFAULT_QUANTITY = 1.0

class FoodDetailsActivity : AppCompatActivity() {
    private lateinit var binding: ActivityFoodDetailsBinding
    private lateinit var viewModel: SharedActivityViewModel
    private val viewsLIst = mutableListOf<TextView>()
    private var millis: Long = 0
    private var foodQuantity = DEFAULT_QUANTITY
    private var intentAction: String? = null
    private var mFoodEntry: FoodEntry? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        val _isDark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        ThemeManager.applyTheme(this, _isDark)

        super.onCreate(savedInstanceState)
        binding = DataBindingUtil.setContentView(this, R.layout.activity_food_details)
        binding.appBarLayout.applyStatusBarMarginTop()
        setupToolbar(binding.toolbar, home = true)

        viewModel =
            ViewModelProvider(this).get(SharedActivityViewModel::class.java)
        binding.content.viewModel = viewModel
        binding.lifecycleOwner = this

        // all the intents are setUp here
        val itemIntent = intent
        val item =
            itemIntent.getSerializableExtra(FoodSearchActivity.KEY_FOOD_DATA) as MultiViewType?
        val foodEntry =
            itemIntent.getSerializableExtra(ActionDialogPresenter.KEY_FOOD_ENTRY) as FoodEntry?
        if (item != null) {
            if (item.resId == 0)
                viewModel.setData(item.content as Hint)
            else viewModel.setDataFromDb(item.content as Food)
        } else {
            mFoodEntry = foodEntry
            viewModel.setDataFromDb(foodEntry!!.food)
        }
        intentAction = itemIntent.action

        populateViewsList()
        setUpDatePickerDropdown()
        setUpTimePickerDialog()
        setUpQuantityTextChangeListeners()
        setUpAmountDropDownListener()

        /* Nutritional values is only calculated after quantityTypeDropDown gets populated,
        thus the first point where viewModel.CalculateNutrientData is called */
        viewModel.QuantityTYpeItems.observe(this) { it ->
            val amountArray = it.map { it.toString() }.toTypedArray()
            binding.content.amountDropdown.setAdapter(
                CustomArrayAdapter(this, R.layout.item_dropdown, amountArray)
            )
            /* we are only saving millis as all other views data is retained by default,
            although the date text too retains but we cannot convert it to timeInMillis
            so millis is synced so that it matches the date picker text */
            if (savedInstanceState?.get(TIME) == null) {
                if (foodEntry == null)
                    setUpDefaultValues(amountArray)
                else setCopyToNow(foodEntry)
            } else {
                millis = savedInstanceState.getLong(TIME)
                binding.content.datePicker.setText(getDateLabel(millis), false)
                binding.content.timePicker.setText(
                    DateTimePresenter(this@FoodDetailsActivity, millis).condensedTime
                )
                // sync foodQuantity with quantity text view
                viewsLIst[1].text.toString().let {
                    if (it.isNotEmpty()) foodQuantity = it.toDouble()
                }
                /* here we are reducing unnecessary calls to viewModel.calculateNutrientData
                by checking if our viewModel got destroyed or not */
                if (viewModel.NutrientDetails.value == null) {
                    viewModel.calculateNutrientData(this,
                        foodQuantity,
                        QuantityType.valueOf(viewsLIst[2].text.toString())
                    )
                }
            }
        }
    }

    private fun setCopyToNow(foodEntry: FoodEntry) {
        foodEntry.let {
            viewsLIst[0].text = it.food.effectiveDisplayName()
            viewsLIst[1].text = it.entry.quantity.toString()
            viewsLIst[2].text = it.entry.quantityType.toString()
            foodQuantity = it.entry.quantity
        }
        millis = if (intentAction == ActionDialogPresenter.ACTION_EDIT_FOOD_ENTRY) {
            foodEntry.entry.timeInMillis
        } else {
            Calendar.getInstance().apply {
                set(Calendar.MILLISECOND, 0)
                set(Calendar.SECOND, 0)
            }.timeInMillis
        }
        binding.content.apply {
            datePicker.setText(getDateLabel(millis), false)
            timePicker.setText(DateTimePresenter(this@FoodDetailsActivity, millis).condensedTime)
        }
        viewModel.calculateNutrientData(this,
            foodQuantity, QuantityType.valueOf(viewsLIst[2].text.toString())
        )
    }

    private fun populateViewsList() {
        viewsLIst.apply {
            add(binding.content.foodName)       // 0
            add(binding.content.quantity)       // 1
            add(binding.content.amountDropdown) // 2
            add(binding.content.timePicker)     // 3
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(TIME, millis)
    }

    private fun setUpDefaultValues(amountArray: Array<String>) {
        millis = Calendar.getInstance().apply {
            set(Calendar.MILLISECOND, 0)
            set(Calendar.SECOND, 0)
        }.timeInMillis
        binding.content.apply {
            amountDropdown.setText(amountArray[0])
            datePicker.setText(getDateLabel(millis), false)
            timePicker.setText(DateTimePresenter(this@FoodDetailsActivity, millis).condensedTime)
        }
        viewModel.calculateNutrientData(this,
            foodQuantity,
            QuantityType.valueOf(viewsLIst[2].text.toString())
        )
    }

    /* This function helps insert data to db and values cannot be null
    as we always fill it up with default values */
    fun submitData(view: View) {
        val food = Food(
            viewModel.foodName.value!!,
            viewModel.perEnergy!!,
            viewModel.weightInfo_map,
            viewModel.nutrientInfo_map
        )
        val calories =
            viewModel.weightInfo_map[QuantityType.valueOf(viewsLIst[2].text.toString())]!! * foodQuantity * viewModel.perEnergy!!
        val entry = Entry(
            calories.toInt(),
            foodQuantity,
            QuantityType.valueOf(viewsLIst[2].text.toString()),
            millis
        )
        if (intentAction == ActionDialogPresenter.ACTION_EDIT_FOOD_ENTRY && mFoodEntry != null) {
            viewModel.replaceJournalEntry(mFoodEntry!!, food, entry)
        } else {
            viewModel.insertData(food, entry)
        }
        setResult(Activity.RESULT_OK)
        finish()
    }

    /* This function is not called if the amountDropDown has not yet been
    inflated */
    private fun setUpQuantityTextChangeListeners() {
        binding.content.quantity.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (viewsLIst[2].text.toString().isNotEmpty()) {
                    if (!s.isNullOrEmpty() && s.toString() != "."
                    ) {
                        foodQuantity = viewsLIst[1].text.toString().toDouble()
                        viewModel.calculateNutrientData(this@FoodDetailsActivity,
                            foodQuantity,
                            QuantityType.valueOf(viewsLIst[2].text.toString())
                        )
                    } else {
                        foodQuantity = DEFAULT_QUANTITY
                        viewModel.calculateNutrientData(this@FoodDetailsActivity,
                            foodQuantity,
                            QuantityType.valueOf(viewsLIst[2].text.toString())
                        )
                    }
                }
            }

            override fun afterTextChanged(s: Editable?) {
            }

        })
    }

    private fun setUpAmountDropDownListener() {
        binding.content.amountDropdown.setOnItemClickListener { parent, view, position, id ->
            viewsLIst[1].text.toString().let {
                if (it.isNotEmpty()) {
                    foodQuantity = it.toDouble()
                    viewModel.calculateNutrientData(this,
                        foodQuantity,
                        QuantityType.valueOf(viewsLIst[2].text.toString())
                    )
                } else {
                    foodQuantity = DEFAULT_QUANTITY
                    viewModel.calculateNutrientData(this,
                        foodQuantity,
                        QuantityType.valueOf(viewsLIst[2].text.toString())
                    )
                }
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