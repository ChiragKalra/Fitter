package com.bruhascended.db.routine.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.food.types.QuantityType
import java.io.Serializable
import java.util.EnumMap

@Entity(
    tableName = "auto_routine_items",
    foreignKeys = [
        ForeignKey(
            entity = AutoRoutine::class,
            parentColumns = ["id"],
            childColumns = ["routineId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class AutoRoutineItem(
    @PrimaryKey(autoGenerate = true)
    var id: Long? = null,
    val routineId: Long,
    val foodName: String,
    val calories: Double, // food calories per unit weight
    val entryCalories: Int,
    val quantity: Double,
    val quantityType: QuantityType,
    val weightInfo: EnumMap<QuantityType, Double>,
    val nutrientInfo: EnumMap<NutrientType, Double>,
    val displayTitle: String? = null
) : Serializable
