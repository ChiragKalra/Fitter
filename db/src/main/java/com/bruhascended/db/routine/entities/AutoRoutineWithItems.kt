package com.bruhascended.db.routine.entities

import androidx.room.Embedded
import androidx.room.Relation
import java.io.Serializable

data class AutoRoutineWithItems(
    @Embedded
    val routine: AutoRoutine,

    @Relation(
        parentColumn = "id",
        entityColumn = "routineId"
    )
    val items: List<AutoRoutineItem>
) : Serializable
