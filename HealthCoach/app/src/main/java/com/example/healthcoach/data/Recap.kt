package com.example.healthcoach.data

import java.time.LocalDate
import kotlin.math.roundToInt

/** Offline summary of the last [days] days (including today). Pure data, no Android dependencies. */
data class WeeklyRecap(
    val days: Int,
    val loggedDays: Int,
    val avgKcal: Int?,
    val proteinTargetSet: Boolean,
    val proteinHitDays: Int,
    val workoutCount: Int,
    val workoutMinutes: Int,
    val avgSleepMin: Long?,
    val waterGoalDays: Int,
    val hasAnyData: Boolean
)

fun weeklyRecap(
    today: LocalDate,
    food: List<Food>,
    water: List<WaterEntry>,
    workouts: List<Workout>,
    daily: List<Daily>,
    proteinTarget: Int,
    waterGoal: Int,
    days: Int = 7
): WeeklyRecap {
    val from = today.minusDays((days - 1).toLong()).toString()
    val to = today.toString()
    fun inRange(d: String) = d in from..to

    val foodByDay = food.filter { inRange(it.date) && !it.planned }.groupBy { it.date }
    val kcalPerDay = foodByDay.mapValues { (_, list) -> list.sumOf { it.kcal } }
    val proteinHit = if (proteinTarget > 0) foodByDay.count { (_, list) -> list.sumOf { it.protein } >= proteinTarget } else 0

    val inRangeWorkouts = workouts.filter { inRange(it.date) }
    val sleep = daily.filter { inRange(it.date) && it.sleepMin > 0 }
    val waterByDay = water.filter { inRange(it.date) }.groupBy { it.date }
        .mapValues { (_, list) -> list.sumOf { it.amountMl } }

    return WeeklyRecap(
        days = days,
        loggedDays = foodByDay.size,
        avgKcal = if (kcalPerDay.isEmpty()) null else kcalPerDay.values.average().roundToInt(),
        proteinTargetSet = proteinTarget > 0,
        proteinHitDays = proteinHit,
        workoutCount = inRangeWorkouts.size,
        workoutMinutes = inRangeWorkouts.sumOf { it.durationMin },
        avgSleepMin = if (sleep.isEmpty()) null else sleep.sumOf { it.sleepMin } / sleep.size,
        waterGoalDays = if (waterGoal > 0) waterByDay.values.count { it >= waterGoal } else 0,
        hasAnyData = foodByDay.isNotEmpty() || inRangeWorkouts.isNotEmpty() || sleep.isNotEmpty() || waterByDay.isNotEmpty()
    )
}
