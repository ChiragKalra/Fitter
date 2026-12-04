package com.bruhascended.db.food.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.io.Serializable

@Entity(tableName = "gemini_call_records")
data class GeminiCallRecord(
    val timestamp: Long,
    val promptType: String,
    val model: String,
    val inputTokens: Int?,
    val outputTokens: Int?,
    val costInUsd: Double,
    val isFallbackTriggered: Boolean,
    val isBraveSearchUsed: Boolean,
    val status: String,
    val errorMessage: String? = null,
    @PrimaryKey(autoGenerate = true)
    var id: Long? = null
): Serializable
