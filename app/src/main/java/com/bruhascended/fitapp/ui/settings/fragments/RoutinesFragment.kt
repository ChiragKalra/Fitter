package com.bruhascended.fitapp.ui.settings.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.core.util.Pair
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.bruhascended.fitapp.ui.theme.FitAppTheme
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.timepicker.MaterialTimePicker

class RoutinesFragment : Fragment() {

    private val viewModel: RoutinesViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        setContent {
            FitAppTheme {
                RoutinesScreen(
                    viewModel = viewModel,
                    onBack = {
                        parentFragmentManager.popBackStack()
                    },
                    onPickTime = { hour, minute, onSelected ->
                        val picker = MaterialTimePicker.Builder()
                            .setHour(hour)
                            .setMinute(minute)
                            .setTitleText("Select Routine Time")
                            .build()
                        picker.addOnPositiveButtonClickListener {
                            onSelected(picker.hour, picker.minute)
                        }
                        picker.show(parentFragmentManager, "routine_time_picker")
                    },
                    onPickDateRange = { start, end, onSelected ->
                        val builder = MaterialDatePicker.Builder.dateRangePicker().apply {
                            setTitleText("Select Date Range")
                            setSelection(Pair(start, end))
                        }
                        val picker = builder.build()
                        picker.addOnPositiveButtonClickListener { range ->
                            if (range.first != null && range.second != null) {
                                onSelected(range.first, range.second)
                            }
                        }
                        picker.show(parentFragmentManager, "routine_date_range_picker")
                    }
                )
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        updateToolbarTitle()
    }

    override fun onResume() {
        super.onResume()
        updateToolbarTitle()
        (requireActivity() as? AppCompatActivity)?.supportActionBar?.hide()
    }

    override fun onPause() {
        super.onPause()
        (requireActivity() as? AppCompatActivity)?.supportActionBar?.show()
    }

    private fun updateToolbarTitle() {
        (requireActivity() as? AppCompatActivity)
            ?.supportActionBar
            ?.title = "Auto-Add Routines"
    }
}
