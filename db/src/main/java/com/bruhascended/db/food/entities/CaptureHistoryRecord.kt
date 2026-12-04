package com.bruhascended.db.food.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.io.Serializable

@Entity(tableName = "capture_history")
data class CaptureHistoryRecord(
    val timestamp: Long,
    val imagePath: String?,
    val textDescription: String?,
    val captureType: String,
    val status: String,
    val errorMessage: String? = null,
    @PrimaryKey(autoGenerate = true)
    var id: Long? = null
): Serializable
