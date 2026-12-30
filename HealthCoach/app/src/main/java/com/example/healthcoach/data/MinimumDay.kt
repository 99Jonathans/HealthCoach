package com.example.healthcoach.data

import java.time.LocalDate

/** Small, user-defined actions that make a day "good enough". */
enum class MinAction { MEAL, WATER_HALF, MOVE_10, SLEEP_6 }

val DEFAULT_MIN_ACTIONS: Set<MinAction> = linkedSetOf(MinAction.MEAL, MinAction.WATER_HALF, MinAction.MOVE_10)

data class MinResult(val action: MinAction, val done: Boolean)

object MinimumDayStore {
    const val KEY = "min_day_actions"

    /** Unset key = defaults; an empty string means the minimum-day plan is switched off. */
    fun load(tokens: Tokens): Set<MinAction> {
        if (!tokens.has(KEY)) return LinkedHashSet(DEFAULT_MIN_ACTIONS)
        val picked = tokens.str(KEY).orEmpty().split(',')
            .mapNotNull { runCatching { MinAction.valueOf(it.trim()) }.getOrNull() }
            .toSet()
        return LinkedHashSet(MinAction.values().filter { it in picked })
    }

    fun save(tokens: Tokens, actions: Set<MinAction>) {
        val clean = MinAction.values().filter { it in actions }
        tokens.put(KEY, clean.joinToString(",") { it.name })
    }
}

/** Evaluates one day's minimum actions. Planned food and future/other days are ignored. */
fun evaluateMinimumDay(
    date: LocalDate,
    actions: Set<MinAction>,
    food: List<Food>,
    water: List<WaterEntry>,
    waterGoal: Int,
    workouts: List<Workout>,
    daily: List<Daily>
): List<MinResult> {
    if (actions.isEmpty()) return emptyList()
    val day = date.toString()
    val waterTotal = water.filter { it.date == day }.sumOf { it.amountMl }
    val foodEaten = food.any { it.date == day && !it.planned }
    val moveMinutes = workouts.filter { it.date == day }.sumOf { it.durationMin.coerceAtLeast(0) }
    val moveSteps = daily.any { it.date == day && it.steps >= 3000L }
    val sleptEnough = daily.any { it.date == day && it.sleepMin.coerceIn(0L, 720L) >= 360L }
    val halfWater = waterGoal > 0 && waterTotal >= (waterGoal / 2).coerceAtLeast(1)

    return MinAction.values().filter { it in actions }.map { action ->
        val done = when (action) {
            MinAction.MEAL -> foodEaten
            MinAction.WATER_HALF -> halfWater
            MinAction.MOVE_10 -> moveMinutes >= 10 || moveSteps
            MinAction.SLEEP_6 -> sleptEnough
        }
        MinResult(action, done)
    }
}

/** True when the plan is active and every selected minimum action is done on [date]. */
fun isKeptMinimumDay(
    date: LocalDate,
    actions: Set<MinAction>,
    food: List<Food>,
    water: List<WaterEntry>,
    waterGoal: Int,
    workouts: List<Workout>,
    daily: List<Daily>
): Boolean {
    if (actions.isEmpty()) return false
    return evaluateMinimumDay(date, actions, food, water, waterGoal, workouts, daily).all { it.done }
}

/**
 * Day-by-day consistency for the last [days] days, oldest first (today last): true when the day's
 * minimum day was met (when actions are selected) or at least one eaten food entry was logged.
 */
fun consistencyDays(
    today: LocalDate,
    days: Int,
    actions: Set<MinAction>,
    food: List<Food>,
    water: List<WaterEntry>,
    waterGoal: Int,
    workouts: List<Workout>,
    daily: List<Daily>
): List<Boolean> {
    if (days <= 0) return emptyList()
    val eatenDays = food.filter { !it.planned }.map { it.date }.toSet()
    return (days - 1 downTo 0).map { offset ->
        val date = today.minusDays(offset.toLong())
        val keptMin = actions.isNotEmpty() && isKeptMinimumDay(date, actions, food, water, waterGoal, workouts, daily)
        keptMin || date.toString() in eatenDays
    }
}

/** Number of kept minimum days in the last [days] days (today included). */
fun keptMinimumDays(
    today: LocalDate,
    days: Int,
    actions: Set<MinAction>,
    food: List<Food>,
    water: List<WaterEntry>,
    waterGoal: Int,
    workouts: List<Workout>,
    daily: List<Daily>
): Int {
    if (actions.isEmpty() || days <= 0) return 0
    var kept = 0
    for (offset in 0 until days) {
        val date = today.minusDays(offset.toLong())
        if (isKeptMinimumDay(date, actions, food, water, waterGoal, workouts, daily)) kept++
    }
    return kept
}
