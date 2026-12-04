package com.bruhascended.fitapp.ui.capturefood

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bruhascended.db.food.entities.CaptureHistoryRecord
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.repository.FoodEntryRepository
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class CaptureHistoryBottomSheet : BottomSheetDialogFragment() {

    private lateinit var repository: FoodEntryRepository

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_capture_history, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val repo by FoodEntryRepository.Delegate(requireActivity().application)
        repository = repo

        val recyclerView = view.findViewById<RecyclerView>(R.id.historyRecyclerView)
        val emptyState = view.findViewById<TextView>(R.id.emptyState)

        val adapter = CaptureHistoryAdapter { record ->
            retryCapture(record)
        }

        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        recyclerView.adapter = adapter

        repository.loadCaptureHistoryLive().observe(viewLifecycleOwner) { records ->
            adapter.submitList(records)
            if (records.isEmpty()) {
                recyclerView.visibility = View.GONE
                emptyState.visibility = View.VISIBLE
            } else {
                recyclerView.visibility = View.VISIBLE
                emptyState.visibility = View.GONE
            }
        }
    }

    private fun retryCapture(record: CaptureHistoryRecord) {
        val intent = if (!record.imagePath.isNullOrBlank()) {
            Intent(requireContext(), SmartCaptureAnalysisActivity::class.java)
                .putExtra(SmartCaptureAnalysisActivity.EXTRA_IMAGE_PATH, record.imagePath)
                .putExtra(SmartCaptureAnalysisActivity.EXTRA_CAPTURE_TYPE, record.captureType)
                .putExtra(SmartCaptureAnalysisActivity.EXTRA_RETRY_HISTORY_ID, record.id)
        } else if (!record.textDescription.isNullOrBlank()) {
            Intent(requireContext(), SmartCaptureAnalysisActivity::class.java)
                .putExtra(SmartCaptureAnalysisActivity.EXTRA_TEXT_DESCRIPTION, record.textDescription)
                .putExtra(SmartCaptureAnalysisActivity.EXTRA_CAPTURE_TYPE, record.captureType)
                .putExtra(SmartCaptureAnalysisActivity.EXTRA_RETRY_HISTORY_ID, record.id)
        } else {
            return
        }
        startActivity(intent)
        dismiss()
    }

    companion object {
        const val TAG = "CaptureHistoryBottomSheet"
    }
}
