package com.bruhascended.db.routine.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.io.Serializable

@Entity(tableName = "auto_routines")
data class AutoRoutine(
    @PrimaryKey(autoGenerate = true)
    var id: Long? = null,
    val name: String,
    val hour: Int,
    val minute: Int,
    val daysOfWeek: Int, // bitmask: Mon=1, Tue=2, Wed=4, Thu=8, Fri=16, Sat=32, Sun=64
    val startDate: Long,
    val endDate: Long,
    val isEnabled: Boolean = true
) : Serializable
