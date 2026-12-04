package com.bruhascended.fitapp.ui.journal

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import com.bruhascended.db.score.entities.DailyScore
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.weight.entities.WeightEntry
import com.bruhascended.fitapp.databinding.FragmentJournalBinding
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.ui.addFood.FoodDetailsActivity
import com.bruhascended.fitapp.ui.foodjournal.ActionDialogPresenter
import com.bruhascended.fitapp.ui.score.LogScoreActivity
import com.bruhascended.fitapp.ui.logweight.LogWeightActivity
import com.bruhascended.fitapp.util.applyStatusBarPadding


class JournalFragment : Fragment() {

    private val viewModel: JournalViewModel by viewModels()

    private lateinit var binding: FragmentJournalBinding
    private lateinit var journalAdapter: JournalRecyclerAdapter

    private fun setupRecyclerView() {
        journalAdapter = JournalRecyclerAdapter(requireContext()).apply {
            setOnFoodItemClickListener(::showFoodActions)
            setOnScoreItemClickListener(::openScoreEntry)
            setOnWeightItemClickListener(::showWeightActions)
            setOnDayExpandCollapseClickListener { dayStartMillis ->
                viewModel.toggleDayExpanded(dayStartMillis)
            }
        }

        binding.recyclerviewJournal.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = journalAdapter
        }

        journalAdapter.registerAdapterDataObserver(object : androidx.recyclerview.widget.RecyclerView.AdapterDataObserver() {
            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
                if (positionStart == 0) {
                    val lm = binding.recyclerviewJournal.layoutManager as? LinearLayoutManager
                    if (lm != null) {
                        val firstVisible = lm.findFirstCompletelyVisibleItemPosition()
                        if (firstVisible <= 0) {
                            binding.recyclerviewJournal.scrollToPosition(0)
                        }
                    }
                }
            }
        })

        viewModel.journalItems.observe(viewLifecycleOwner) {
            journalAdapter.submitList(it)
        }
    }

    private fun showFoodActions(foodEntry: FoodEntry) {
        AlertDialog.Builder(requireContext())
            .setItems(resources.getStringArray(R.array.food_entry_actions)) { dialog, choice ->
                when (choice) {
                    0, 1 -> startActivity(
                        Intent(requireContext(), FoodDetailsActivity::class.java).apply {
                            action = if (choice == 0) {
                                ActionDialogPresenter.ACTION_EDIT_FOOD_ENTRY
                            } else {
                                ActionDialogPresenter.ACTION_COPY_FOOD_ENTRY
                            }
                            putExtra(ActionDialogPresenter.KEY_FOOD_ENTRY, foodEntry)
                        }
                    )
                    2 -> viewModel.deleteFoodEntry(foodEntry)
                }
                dialog.dismiss()
            }
            .show()
    }

    private fun openScoreEntry(score: DailyScore) {
        startActivity(
            Intent(requireContext(), LogScoreActivity::class.java).apply {
                putExtra(LogScoreActivity.EXTRA_DATE_MILLIS, score.dateMillis)
            },
        )
    }

    private fun showWeightActions(weightEntry: WeightEntry) {
        AlertDialog.Builder(requireContext())
            .setItems(arrayOf("Edit", "Delete")) { dialog, choice ->
                when (choice) {
                    0 -> startActivity(
                        Intent(requireContext(), LogWeightActivity::class.java).apply {
                            putExtra(LogWeightActivity.KEY_WEIGHT_ENTRY, weightEntry)
                        }
                    )
                    1 -> viewModel.deleteWeightEntry(weightEntry)
                }
                dialog.dismiss()
            }
            .show()
    }

    override fun onCreateView(
            inflater: LayoutInflater, container: ViewGroup?,
            savedInstanceState: Bundle?
    ): View {
        binding = FragmentJournalBinding.inflate(inflater, container, false)
        binding.root.applyStatusBarPadding()

        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupRecyclerView()
    }
}
