package com.bruhascended.fitapp.ui.journal

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bruhascended.db.R.string.calorie_count
import com.bruhascended.db.R.string.distance_km_count
import com.bruhascended.db.R.string.effort_count
import com.bruhascended.db.R.string.move_min_count
import com.bruhascended.db.R.string.steps_count
import com.bruhascended.db.activity.entities.ActivityEntry
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.food.entities.effectiveDisplayName
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.food.types.QuantityType
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.db.weight.entities.WeightEntry
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.databinding.ItemActivityEntryBinding
import com.bruhascended.fitapp.databinding.ItemFoodEntryBinding
import com.bruhascended.fitapp.databinding.ItemJournalDayEntryBinding
import com.bruhascended.fitapp.databinding.ItemJournalScoreEntryBinding
import com.bruhascended.fitapp.databinding.ItemJournalWeightEntryBinding
import com.bruhascended.fitapp.util.DateTimePresenter
import com.bruhascended.fitapp.util.animateHeightTo
import com.bruhascended.fitapp.util.animateScaleY
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.roundToInt

class JournalRecyclerAdapter(
    private val context: Context,
) : ListAdapter<JournalItem, JournalRecyclerAdapter.JournalItemHolder>(Comparator()) {

    private var onFoodItemClickListener: ((foodEntry: FoodEntry) -> Unit)? = null
    private var onScoreItemClickListener: ((score: DailyScore) -> Unit)? = null
    private var onWeightItemClickListener: ((weightEntry: WeightEntry) -> Unit)? = null
    private var onDayExpandCollapseClickListener: ((dayStartMillis: Long) -> Unit)? = null

    fun setOnFoodItemClickListener(listener: ((foodEntry: FoodEntry) -> Unit)?) {
        onFoodItemClickListener = listener
    }

    fun setOnScoreItemClickListener(listener: ((score: DailyScore) -> Unit)?) {
        onScoreItemClickListener = listener
    }

    fun setOnWeightItemClickListener(listener: ((weightEntry: WeightEntry) -> Unit)?) {
        onWeightItemClickListener = listener
    }

    fun setOnDayExpandCollapseClickListener(listener: ((dayStartMillis: Long) -> Unit)?) {
        onDayExpandCollapseClickListener = listener
    }

    override fun getItemViewType(position: Int): Int =
        when (getItem(position)) {
            is JournalItem.DaySummary -> VIEW_TYPE_DAY
            is JournalItem.Food -> VIEW_TYPE_FOOD
            is JournalItem.Activity -> VIEW_TYPE_ACTIVITY
            is JournalItem.Weight -> VIEW_TYPE_WEIGHT
            is JournalItem.Score -> VIEW_TYPE_SCORE
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): JournalItemHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_DAY -> {
                val binding = ItemJournalDayEntryBinding.inflate(inflater, parent, false)
                JournalItemHolder(binding.root, dayBinding = binding)
            }
            VIEW_TYPE_FOOD -> {
                val binding = ItemFoodEntryBinding.inflate(inflater, parent, false)
                JournalItemHolder(binding.root, foodBinding = binding)
            }
            VIEW_TYPE_ACTIVITY -> {
                val binding = ItemActivityEntryBinding.inflate(inflater, parent, false)
                JournalItemHolder(binding.root, activityBinding = binding)
            }
            VIEW_TYPE_WEIGHT -> {
                val binding = ItemJournalWeightEntryBinding.inflate(inflater, parent, false)
                JournalItemHolder(binding.root, weightBinding = binding)
            }
            else -> {
                val binding = ItemJournalScoreEntryBinding.inflate(inflater, parent, false)
                JournalItemHolder(binding.root, scoreBinding = binding)
            }
        }
    }

    override fun onBindViewHolder(holder: JournalItemHolder, position: Int) {
        val item = getItem(position)
        holder.applyGroupBackground(item, position)
        when (item) {
            is JournalItem.DaySummary -> holder.dayBinding?.present(item, holder)
            is JournalItem.Food -> holder.foodBinding?.present(item.entry, holder)
            is JournalItem.Activity -> holder.activityBinding?.present(item.entry, holder)
            is JournalItem.Weight -> holder.weightBinding?.present(item.entry)
            is JournalItem.Score -> holder.scoreBinding?.present(item.entry)
        }
    }

    private fun JournalItemHolder.applyGroupBackground(item: JournalItem, position: Int) {
        val isLastInDay = position == itemCount - 1 || getItem(position + 1) is JournalItem.DaySummary
        val backgroundRes = when (item) {
            is JournalItem.DaySummary ->
                if (isLastInDay) R.drawable.bg_separator_standalone else R.drawable.bg_separator
            else ->
                if (isLastInDay) R.drawable.bg_item_last else R.drawable.bg_item
        }
        itemView.setBackgroundResource(backgroundRes)
    }

    private fun ItemJournalDayEntryBinding.present(
        item: JournalItem.DaySummary,
        holder: JournalItemHolder,
    ) {
        val activityDay = item.activityDayEntry
        val foodDay = item.foodDayEntry

        textviewDate.text = DateTimePresenter(context, item.dayStartMillis).fullDate
        textviewFoodCalories.text = context.getString(
            calorie_count,
            (foodDay?.calories ?: 0).toString()
        )
        textviewActivityCalories.text = context.getString(
            calorie_count,
            (activityDay?.totalCalories?.roundToInt() ?: 0).toString()
        )
        textviewMoveMin.text = context.getString(
            move_min_count,
            ((activityDay?.totalDuration ?: 0L) / (1000 * 60)).toString()
        )
        if (item.netWeightChangeKg != null) {
            val change = item.netWeightChangeKg
            if (kotlin.math.abs(change) < 1.0) {
                val formattedChange = String.format(Locale.getDefault(), "%+.0f", change * 1000)
                textviewWeight.text = "$formattedChange g"
            } else {
                val formattedChange = String.format(Locale.getDefault(), "%+.1f", change)
                textviewWeight.text = "$formattedChange kg"
            }
        } else {
            textviewWeight.text = "—"
        }

        // Set default values for nutrients with multiline labels
        val defaultAmt = context.getString(R.string.zero_gm)
        textviewProtein.text = "${context.getString(com.bruhascended.db.R.string.protein)}\n$defaultAmt"
        textviewCarbs.text = "${context.getString(com.bruhascended.db.R.string.carbs)}\n$defaultAmt"
        textviewFat.text = "${context.getString(com.bruhascended.db.R.string.fat)}\n$defaultAmt"
        textviewAddedSugar.text = "${context.getString(com.bruhascended.db.R.string.added_sugar)}\n$defaultAmt"
        textviewSatFat.visibility = View.GONE
        textviewSodium.visibility = View.GONE
        textviewThc.visibility = View.GONE
        textviewAlcohol.visibility = View.GONE

        foodDay?.nutrientInfo?.forEach { (type, value) ->
            if (type == null) return@forEach
            val amt = value
            when (type) {
                NutrientType.Protein -> textviewProtein.text =
                    "${context.getString(com.bruhascended.db.R.string.protein)}\n${QuantityType.Gram.toString(context, amt)}"
                NutrientType.Carbs -> textviewCarbs.text =
                    "${context.getString(com.bruhascended.db.R.string.carbs)}\n${QuantityType.Gram.toString(context, amt)}"
                NutrientType.Fat -> textviewFat.text =
                    "${context.getString(com.bruhascended.db.R.string.fat)}\n${QuantityType.Gram.toString(context, amt)}"
                NutrientType.AddedSugar -> textviewAddedSugar.text =
                    "${context.getString(com.bruhascended.db.R.string.added_sugar)}\n${QuantityType.Gram.toString(context, amt)}"
                NutrientType.SaturatedFat -> if (amt > 0.0) {
                    textviewSatFat.text =
                        "${context.getString(com.bruhascended.db.R.string.saturated_fat)}\n${QuantityType.Gram.toString(context, amt)}"
                    textviewSatFat.visibility = View.VISIBLE
                }
                NutrientType.Sodium -> if (amt > 0.0) {
                    textviewSodium.text =
                        "${context.getString(com.bruhascended.db.R.string.sodium)}\n${QuantityType.doubleToString(amt)} mg"
                    textviewSodium.visibility = View.VISIBLE
                }
                NutrientType.Thc -> if (amt > 0.0) {
                    textviewThc.text =
                        "${context.getString(com.bruhascended.db.R.string.thc)}\n${QuantityType.doubleToString(amt)} mg"
                    textviewThc.visibility = View.VISIBLE
                }
                NutrientType.Alcohol -> if (amt > 0.0) {
                    textviewAlcohol.text =
                        "${context.getString(com.bruhascended.db.R.string.alcohol)}\n${QuantityType.Milliliter.toString(context, amt)}"
                    textviewAlcohol.visibility = View.VISIBLE
                }
            }
        }

        val hasRow2 = foodDay?.nutrientInfo?.any { (type, value) ->
            type in listOf(NutrientType.SaturatedFat, NutrientType.Sodium, NutrientType.Thc, NutrientType.Alcohol) && value > 0.0
        } ?: false
        layoutNutrientsRow2.visibility = if (hasRow2) View.VISIBLE else View.GONE
        holder.detailWrapHeight = if (hasRow2) {
            context.resources.getDimension(R.dimen.day_nutrient_details_height_double).toInt()
        } else {
            context.resources.getDimension(R.dimen.day_nutrient_details_height).toInt()
        }

        val hasNutrients = foodDay != null && foodDay.nutrientInfo.isNotEmpty()
        val targetHeight = if (item.isExpanded && hasNutrients) holder.detailWrapHeight else 0
        val targetScaleY = if (item.isExpanded) -1f else 1f

        val isSameDay = holder.currentDayStartMillis == item.dayStartMillis
        holder.currentDayStartMillis = item.dayStartMillis

        buttonExpand.visibility = View.VISIBLE

        if (isSameDay) {
            val currentLayoutParamsHeight = layoutNutrients.layoutParams.height
            if (currentLayoutParamsHeight != targetHeight) {
                layoutNutrients.animateHeightTo(targetHeight)
                buttonExpand.animateScaleY(targetScaleY)
            } else {
                buttonExpand.scaleY = targetScaleY
            }
        } else {
            layoutNutrients.layoutParams = layoutNutrients.layoutParams.apply {
                height = targetHeight
            }
            buttonExpand.scaleY = targetScaleY
        }

        buttonExpand.setOnClickListener {
            onDayExpandCollapseClickListener?.invoke(item.dayStartMillis)
        }
    }

    private fun ItemFoodEntryBinding.present(
        foodEntry: FoodEntry,
        holder: JournalItemHolder,
    ) {
        val food = foodEntry.food
        val entry = foodEntry.entry

        textviewMeal.text = DateTimePresenter(context, entry.timeInMillis).condensedTime
        textviewCalories.text = context.getString(calorie_count, entry.calories.toString())
        textviewFoodName.text = food.effectiveDisplayName()
        textviewQuantity.text =
            if (entry.hcId != null) {
                context.getString(R.string.food_journal_hc_quantity_placeholder)
            } else {
                entry.quantityType.toString(context, entry.quantity)
            }
        val weight = entry.quantity * (food.weightInfo[entry.quantityType] ?: .0)
        textviewProteinGram.text = context.getString(R.string.zero_gm)
        textviewCarbsGram.text = context.getString(R.string.zero_gm)
        textviewFatGram.text = context.getString(R.string.zero_gm)
        textviewAddedSugarGram.text = context.getString(R.string.zero_gm)
        textviewSatFatGram.visibility = View.GONE
        textviewSodiumMg.visibility = View.GONE
        textviewThcMg.visibility = View.GONE
        textviewAlcoholMl.visibility = View.GONE

        food.nutrientInfo.forEach { (type, value) ->
            if (type == null) return@forEach
            val amt = value * weight
            when (type) {
                NutrientType.Protein -> textviewProteinGram.text = QuantityType.Gram.toString(context, amt)
                NutrientType.Carbs -> textviewCarbsGram.text = QuantityType.Gram.toString(context, amt)
                NutrientType.Fat -> textviewFatGram.text = QuantityType.Gram.toString(context, amt)
                NutrientType.AddedSugar -> textviewAddedSugarGram.text = QuantityType.Gram.toString(context, amt)
                NutrientType.SaturatedFat -> if (amt > 0.0) {
                    textviewSatFatGram.text = QuantityType.Gram.toString(context, amt)
                    textviewSatFatGram.visibility = View.VISIBLE
                }
                NutrientType.Sodium -> if (amt > 0.0) {
                    textviewSodiumMg.text = "${QuantityType.doubleToString(amt)} mg"
                    textviewSodiumMg.visibility = View.VISIBLE
                }
                NutrientType.Thc -> if (amt > 0.0) {
                    textviewThcMg.text = "${QuantityType.doubleToString(amt)} mg"
                    textviewThcMg.visibility = View.VISIBLE
                }
                NutrientType.Alcohol -> if (amt > 0.0) {
                    textviewAlcoholMl.text = QuantityType.Milliliter.toString(context, amt)
                    textviewAlcoholMl.visibility = View.VISIBLE
                }
            }
        }

        val hasRow2 = food.nutrientInfo.any { (type, value) ->
            type in listOf(NutrientType.SaturatedFat, NutrientType.Sodium, NutrientType.Thc, NutrientType.Alcohol) && value > 0.0
        }
        layoutNutrientsRow2.visibility = if (hasRow2) View.VISIBLE else View.GONE
        holder.detailWrapHeight = if (hasRow2) {
            context.resources.getDimension(R.dimen.nutrient_details_height_double).toInt()
        } else {
            context.resources.getDimension(R.dimen.nutrient_details_height).toInt()
        }

        root.setOnClickListener {
            onFoodItemClickListener?.invoke(foodEntry)
        }

        var expanded = false
        layoutNutrients.layoutParams = layoutNutrients.layoutParams.apply {
            height = 0
        }
        buttonExpand.scaleY = 1f
        buttonExpand.setOnClickListener(null)
        buttonExpand.visibility = if (food.nutrientInfo.isEmpty()) View.INVISIBLE else View.VISIBLE
        if (food.nutrientInfo.isNotEmpty()) {
            buttonExpand.setOnClickListener {
                layoutNutrients.animateHeightTo(
                    if (expanded) 0 else holder.detailWrapHeight
                )
                buttonExpand.animateScaleY(if (expanded) 1f else -1f)
                expanded = !expanded
            }
        }
    }

    private fun ItemActivityEntryBinding.present(
        entry: ActivityEntry,
        holder: JournalItemHolder,
    ) {
        textviewTime.text = context.getString(
            R.string.to_join,
            DateTimePresenter(context, entry.startTime).condensedTime,
            DateTimePresenter(context, entry.endTime).condensedTime,
        )
        textviewCalories.text = context.getString(calorie_count, entry.calories.toString())
        textviewActivityName.text = entry.activity.getString(context)
        iconActivity.setImageResource(entry.activity.iconRes)

        if (entry.duration != null) {
            textviewMoveMin.visibility = View.VISIBLE
            textviewMoveMin.text = context.getString(
                move_min_count,
                (entry.duration!! / (1000 * 60)).toString()
            )
        } else {
            textviewMoveMin.visibility = View.GONE
        }
        if (entry.distance != null) {
            textviewDistanceKm.visibility = View.VISIBLE
            textviewDistanceKm.text = context.getString(
                distance_km_count,
                doubleToString(entry.distance!!)
            )
        } else {
            textviewDistanceKm.visibility = View.GONE
        }
        if (entry.steps != null) {
            textviewSteps.visibility = View.VISIBLE
            textviewSteps.text = context.getString(steps_count, entry.steps.toString())
        } else {
            textviewSteps.visibility = View.GONE
        }
        if (entry.intensity != null) {
            textviewIntensity.visibility = View.VISIBLE
            textviewIntensity.text = context.getString(effort_count, entry.intensity.toString())
        } else {
            textviewIntensity.visibility = View.GONE
        }

        root.setOnClickListener(null)

        var expanded = false
        layoutNutrients.layoutParams = layoutNutrients.layoutParams.apply {
            height = 0
        }
        buttonExpand.scaleY = 1f
        buttonExpand.setOnClickListener(null)
        buttonExpand.visibility = if (entry.hasExtraInfo) View.VISIBLE else View.INVISIBLE
        if (entry.hasExtraInfo) {
            buttonExpand.setOnClickListener {
                layoutNutrients.animateHeightTo(
                    if (expanded) 0 else holder.detailWrapHeight
                )
                buttonExpand.animateScaleY(if (expanded) 1f else -1f)
                expanded = !expanded
            }
        }
    }

    private fun ItemJournalWeightEntryBinding.present(entry: WeightEntry) {
        textviewTime.text = DateTimePresenter(context, entry.timeInMillis).condensedTime
        textviewWeight.text = context.getString(entry.type.stringRes, doubleToString(entry.weight))

        val unit = com.bruhascended.fitapp.repository.PreferencesRepository(context).readBodyMeasurementUnit()
        val unitLabel = if (unit == com.bruhascended.fitapp.repository.PreferencesRepository.UNIT_CENTIMETERS) "cm" else "in"

        val list = mutableListOf<String>()
        if (entry.chest != null) {
            list.add("Chest: ${doubleToString(entry.chest!!)} $unitLabel")
        }
        if (entry.waist != null) {
            list.add("Waist: ${doubleToString(entry.waist!!)} $unitLabel")
        }

        if (list.isNotEmpty()) {
            textviewMeasurements.visibility = View.VISIBLE
            textviewMeasurements.text = list.joinToString(" • ")
        } else {
            textviewMeasurements.visibility = View.GONE
        }

        root.setOnClickListener {
            onWeightItemClickListener?.invoke(entry)
        }
    }

    private fun ItemJournalScoreEntryBinding.present(entry: DailyScore) {
        textviewScoreTotal.text = "${entry.totalScore} / 100"
        textviewScoreCategories.text = listOf(
            "Fitness ${entry.fitness * 5}",
            "Diet ${entry.diet * 5}",
            "Productivity ${entry.productivity * 5}",
            "Passion ${entry.passion * 5}",
            "Wellness ${entry.wellness * 5}",
        ).joinToString(", ")

        val cleanNote = entry.note?.trim().orEmpty()
        textviewScoreNote.visibility = if (cleanNote.isEmpty()) View.GONE else View.VISIBLE
        textviewScoreNote.text = cleanNote

        root.setOnClickListener {
            onScoreItemClickListener?.invoke(entry)
        }
    }

    private fun doubleToString(value: Double): String {
        return DecimalFormat(
            "0",
            DecimalFormatSymbols.getInstance(Locale.getDefault())
        ).apply {
            maximumFractionDigits = 2
        }.format(value)
    }

    class JournalItemHolder(
        root: View,
        val dayBinding: ItemJournalDayEntryBinding? = null,
        val foodBinding: ItemFoodEntryBinding? = null,
        val activityBinding: ItemActivityEntryBinding? = null,
        val weightBinding: ItemJournalWeightEntryBinding? = null,
        val scoreBinding: ItemJournalScoreEntryBinding? = null,
    ) : RecyclerView.ViewHolder(root) {
        var detailWrapHeight: Int =
            root.context.resources.getDimension(R.dimen.nutrient_details_height).toInt()
        var currentDayStartMillis: Long? = null
    }

    private class Comparator : DiffUtil.ItemCallback<JournalItem>() {
        override fun areItemsTheSame(oldItem: JournalItem, newItem: JournalItem): Boolean =
            oldItem.stableId == newItem.stableId

        override fun areContentsTheSame(oldItem: JournalItem, newItem: JournalItem): Boolean =
            oldItem == newItem
    }

    companion object {
        private const val VIEW_TYPE_DAY = 0
        private const val VIEW_TYPE_FOOD = 1
        private const val VIEW_TYPE_ACTIVITY = 2
        private const val VIEW_TYPE_WEIGHT = 3
        private const val VIEW_TYPE_SCORE = 4
    }
}
