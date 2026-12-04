package com.bruhascended.fitapp.ui.capturefood

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bruhascended.db.food.entities.CaptureHistoryRecord
import com.bruhascended.fitapp.R
import com.bumptech.glide.Glide
import com.google.android.material.button.MaterialButton
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CaptureHistoryAdapter(
    private val onRetryClick: (CaptureHistoryRecord) -> Unit
) : ListAdapter<CaptureHistoryRecord, CaptureHistoryAdapter.ViewHolder>(DIFF_CALLBACK) {

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<CaptureHistoryRecord>() {
            override fun areItemsTheSame(old: CaptureHistoryRecord, new: CaptureHistoryRecord) =
                old.id == new.id
            override fun areContentsTheSame(old: CaptureHistoryRecord, new: CaptureHistoryRecord) =
                old == new
        }

        private val DATE_FORMAT = SimpleDateFormat("MMM d, yyyy h:mm a", Locale.getDefault())
    }

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val thumbnail: ImageView = view.findViewById(R.id.historyThumbnail)
        val captureType: TextView = view.findViewById(R.id.historyCaptureType)
        val timestamp: TextView = view.findViewById(R.id.historyTimestamp)
        val status: TextView = view.findViewById(R.id.historyStatus)
        val retryButton: MaterialButton = view.findViewById(R.id.historyRetryButton)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_capture_history, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val record = getItem(position)
        val context = holder.itemView.context

        // Thumbnail. Captures are full-resolution camera JPEGs (4096x3072 = ~48MB decoded), so
        // they must never be decoded at full size on the bind path. Glide sizes the decode to the
        // 56dp view, does it off the main thread, and caches the result.
        val imagePath = record.imagePath
        if (imagePath != null) {
            Glide.with(holder.thumbnail)
                .load(File(imagePath))
                .centerCrop()
                .placeholder(R.drawable.ic_image)
                .error(R.drawable.ic_image)
                .into(holder.thumbnail)
        } else {
            // Cancel any load still in flight for this recycled view, or the previous row's
            // image can land on top of the drawable set below.
            Glide.with(holder.thumbnail).clear(holder.thumbnail)
            holder.thumbnail.setImageResource(
                if (record.textDescription != null) R.drawable.ic_create else R.drawable.ic_image
            )
        }

        // Capture type
        val typeStringRes = when (record.captureType) {
            "CAMERA" -> R.string.capture_history_type_camera
            "GALLERY" -> R.string.capture_history_type_gallery
            "DESCRIBE" -> R.string.capture_history_type_describe
            "SHARE" -> R.string.capture_history_type_share
            else -> R.string.capture_history_type_camera
        }
        holder.captureType.text = context.getString(typeStringRes)

        // Timestamp
        holder.timestamp.text = DATE_FORMAT.format(Date(record.timestamp))

        // Status
        val (statusStringRes, statusColor) = when (record.status) {
            "SUCCESS" -> R.string.capture_history_status_success to android.R.color.holo_green_dark
            "FAILED" -> R.string.capture_history_status_failed to android.R.color.holo_red_light
            "PENDING" -> R.string.capture_history_status_pending to android.R.color.holo_orange_dark
            else -> R.string.capture_history_status_pending to android.R.color.holo_orange_dark
        }
        holder.status.text = context.getString(statusStringRes)
        holder.status.setTextColor(ContextCompat.getColor(context, statusColor))

        // Retry button (visible only for failed items)
        if (record.status == "FAILED") {
            holder.retryButton.visibility = View.VISIBLE
            holder.retryButton.setOnClickListener { onRetryClick(record) }
        } else {
            holder.retryButton.visibility = View.GONE
        }
    }
}
