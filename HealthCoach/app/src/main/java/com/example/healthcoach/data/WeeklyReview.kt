package com.example.healthcoach.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** One-tap follow-up actions suggested by the weekly review. */
enum class ReviewActionType { ADJUST_TARGETS, PLAN_MEALS, TRAIN, SLEEP, PROTEIN, HYDRATE }

/** Offline weekly review of the last 7 days (today included). Never writes data. */
data class WeeklyReview(
    val hasData: Boolean,
    val days: Int = 7,
    val loggedDays: Int,
    val avgKcal: Int?,
    val avgProtein: Int?,
    val proteinHitDays: Int,
    val proteinTargetSet: Boolean,
    val kcalTargetSet: Boolean,
    val workoutCount: Int,
    val workoutMinutes: Int,
    val workoutGoal: Int,
    val avgSleepMin: Long?,
    val sleepGoalMin: Long,
    val weightChangeKg: Double?,
    val waterGoalDays: Int,
    val actions: List<ReviewActionType>
)

/**
 * Builds the weekly review from local data. All metrics use only the last 7 days (today included);
 * planned food entries are ignored. Actions are ordered by importance and capped at three:
 * PROTEIN, PLAN_MEALS, TRAIN, SLEEP, HYDRATE, ADJUST_TARGETS.
 */
fun buildWeeklyReview(
    today: LocalDate,
    food: List<Food>,
    water: List<WaterEntry>,
    workouts: List<Workout>,
    daily: List<Daily>,
    body: List<Body>,
    targetKcal: Int,
    targetProtein: Int,
    waterGoalMl: Int,
    workoutGoal: Int,
    sleepGoalMin: Long
): WeeklyReview {
    val from = today.minusDays(6).toString()
    val to = today.toString()
    fun inRange(d: String) = d >= from && d <= to

    val eaten = food.filter { inRange(it.date) && !it.planned }
    val byDay = eaten.groupBy { it.date }
    val loggedDays = byDay.size.coerceAtMost(7)
    val avgKcal = if (byDay.isEmpty()) null
    else (byDay.values.sumOf { l -> l.sumOf { it.kcal } }.toDouble() / byDay.size).roundToInt()
    val avgProtein = if (byDay.isEmpty()) null
    else (byDay.values.sumOf { l -> l.sumOf { it.protein } }.toDouble() / byDay.size).roundToInt()
    val proteinTargetSet = targetProtein > 0
    val proteinHitDays = if (!proteinTargetSet) 0 else byDay.values.count { l -> l.sumOf { it.protein } >= targetProtein }
    val kcalTargetSet = targetKcal > 0

    val weekWorkouts = workouts.filter { inRange(it.date) }
    val workoutCount = weekWorkouts.size
    val workoutMinutes = weekWorkouts.sumOf { it.durationMin }

    val sleepDays = daily.filter { inRange(it.date) && it.sleepMin > 0 }
    val avgSleepMin = if (sleepDays.isEmpty()) null
    else (sleepDays.sumOf { it.sleepMin }.toDouble() / sleepDays.size).roundToLong()

    val zone = ZoneId.systemDefault()
    val weights = body
        .filter {
            val d = Instant.ofEpochMilli(it.ts).atZone(zone).toLocalDate()
            !d.isBefore(today.minusDays(6)) && !d.isAfter(today)
        }
        .sortedBy { it.ts }
        .mapNotNull { it.weightKg }
    val weightChangeKg = if (weights.size >= 2) {
        ((weights.last() - weights.first()) * 10).roundToInt() / 10.0
    } else null

    val waterByDay = water.filter { inRange(it.date) }.groupBy { it.date }
    val waterGoalDays = if (waterGoalMl <= 0) 0 else waterByDay.values.count { l -> l.sumOf { it.amountMl } >= waterGoalMl }
    // Water days are judged against the days with logged water, so a user who only tracks water still gets a fair ratio.
    val waterLoggedDays = waterByDay.size

    val hasData = loggedDays > 0 || workoutCount > 0 || avgSleepMin != null ||
        waterByDay.isNotEmpty() || weights.isNotEmpty()

    val actions = mutableListOf<ReviewActionType>()
    if (hasData) {
        // Ratios instead of fixed counts: hitting protein on all 3 logged days must not suggest PROTEIN just because 3 <= 3.
        if (proteinTargetSet && loggedDays >= 3 && proteinHitDays < loggedDays * 0.6) actions += ReviewActionType.PROTEIN
        if (loggedDays <= 4) actions += ReviewActionType.PLAN_MEALS
        if (workoutGoal > 0 && workoutCount < workoutGoal) actions += ReviewActionType.TRAIN
        if (avgSleepMin != null && avgSleepMin < sleepGoalMin - 15) actions += ReviewActionType.SLEEP
        if (waterGoalMl > 0 && waterLoggedDays >= 2 && waterGoalDays < waterLoggedDays * 0.6) actions += ReviewActionType.HYDRATE
        if (kcalTargetSet && avgKcal != null && loggedDays >= 4 &&
            (avgKcal < targetKcal * 0.8 || avgKcal > targetKcal * 1.15)
        ) actions += ReviewActionType.ADJUST_TARGETS
    }

    return WeeklyReview(
        hasData = hasData, loggedDays = loggedDays, avgKcal = avgKcal, avgProtein = avgProtein,
        proteinHitDays = proteinHitDays, proteinTargetSet = proteinTargetSet, kcalTargetSet = kcalTargetSet,
        workoutCount = workoutCount, workoutMinutes = workoutMinutes, workoutGoal = workoutGoal,
        avgSleepMin = avgSleepMin, sleepGoalMin = sleepGoalMin, weightChangeKg = weightChangeKg,
        waterGoalDays = waterGoalDays, actions = actions.distinct().take(3)
    )
}
