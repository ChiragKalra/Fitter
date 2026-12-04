package com.bruhascended.fitapp.health

import kotlin.math.floor

/**
 * Produces an integer calorie partition for a day. The total is deliberately based on the same
 * truncation used by the journal header, so adding the visible rows always equals that header.
 */
internal object DailyEnergyBreakdown {

    data class Session(
        val id: String,
        val durationMillis: Long,
        val calorieEstimate: Float = 0f,
    )

    data class Result(
        val caloriesBySessionId: Map<String, Int>,
        val untrackedActiveCalories: Int,
        val passiveCalories: Int,
    ) {
        val totalCalories: Int
            get() = caloriesBySessionId.values.sum() + untrackedActiveCalories + passiveCalories
    }

    /**
     * [activeCaloriesInSessions] is aggregated over the union of session intervals, so overlapping
     * workout records cannot claim the same calorie twice. Overlapping sessions split that shared
     * energy by their duration.
     */
    fun allocate(
        totalCalories: Float,
        activeCalories: Float,
        activeCaloriesInSessions: Float,
        sessions: List<Session>,
    ): Result {
        val total = totalCalories.toInt().coerceAtLeast(0)
        val active = activeCalories.toInt().coerceIn(0, total)
        val inSessions = activeCaloriesInSessions.toInt().coerceIn(0, active)
        val allocations = allocateProportionally(inSessions, sessions)
        val allocatedToSessions = allocations.values.sum()

        return Result(
            caloriesBySessionId = allocations,
            untrackedActiveCalories = active - allocatedToSessions,
            passiveCalories = total - active,
        )
    }

    private fun allocateProportionally(
        calories: Int,
        sessions: List<Session>,
    ): Map<String, Int> {
        if (calories <= 0 || sessions.isEmpty()) return sessions.associate { it.id to 0 }

        val weights = sessions.associateWith {
            if (it.calorieEstimate > 0f) (it.calorieEstimate * 1000).toLong()
            else it.durationMillis.coerceAtLeast(0L)
        }
        val weightTotal = weights.values.sum()
        if (weightTotal == 0L) {
            return sessions.mapIndexed { index, session ->
                session.id to if (index == 0) calories else 0
            }.toMap()
        }

        val base = linkedMapOf<String, Int>()
        val fractions = mutableListOf<Pair<String, Double>>()
        var assigned = 0
        for (session in sessions) {
            val exact = calories.toDouble() * weights.getValue(session).toDouble() / weightTotal
            val whole = floor(exact).toInt()
            base[session.id] = whole
            assigned += whole
            fractions += session.id to (exact - whole)
        }

        fractions.sortedByDescending { it.second }
            .take(calories - assigned)
            .forEach { (id, _) -> base[id] = base.getValue(id) + 1 }
        return base
    }
}
