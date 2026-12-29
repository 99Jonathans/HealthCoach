package com.example.healthcoach.data

import java.time.LocalDate
import kotlin.math.roundToInt

class DayValue(val date: String, val kcal: Int)
class MealValue(val meal: String, val kcal: Int, val entries: Int)

/** Offline nutrition statistics for the last [days] days (including today). Pure data, no Android dependencies. */
data class NutritionStats(
    val days: Int,
    val loggedDays: Int,
    val avgKcal: Int?,
    val avgProtein: Int?,
    val avgCarbs: Int?,
    val avgFat: Int?,
    val avgWaterMl: Int?,
    val proteinTargetSet: Boolean,
    val proteinHitDays: Int,
    val highKcalDay: DayValue?,
    val lowKcalDay: DayValue?,
    val topMeal: MealValue?,
    val bestStreak: Int,
    val hasAnyData: Boolean
)

fun nutritionStats(
    today: LocalDate,
    food: List<Food>,
    water: List<WaterEntry>,
    proteinTarget: Int,
    days: Int = 7
): NutritionStats {
    val from = today.minusDays((days - 1).toLong()).toString()
    val to = today.toString()
    fun inRange(d: String) = d in from..to

    val inFood = food.filter { inRange(it.date) && !it.planned }
    val byDay = inFood.groupBy { it.date }
    val kcalByDay = byDay.mapValues { (_, list) -> list.sumOf { it.kcal } }

    val waterByDay = water.filter { inRange(it.date) }.groupBy { it.date }
        .mapValues { (_, list) -> list.sumOf { it.amountMl } }
        .filterValues { it > 0 }

    // The current day is still in progress and would almost always count as the lowest day.
    val completedDays = kcalByDay.filterKeys { it != today.toString() }.ifEmpty { kcalByDay }
    val high = completedDays.maxByOrNull { it.value }?.let { DayValue(it.key, it.value.roundToInt()) }
    val low = completedDays.minByOrNull { it.value }?.let { DayValue(it.key, it.value.roundToInt()) }

    val topMeal = inFood.groupBy { normalizeMeal(it.meal) ?: "snack" }
        .map { (meal, list) -> MealValue(meal, list.sumOf { it.kcal }.roundToInt(), list.size) }
        .maxByOrNull { it.kcal }

    // Longest run of consecutive logged food days inside the window.
    val dates = byDay.keys.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.sorted()
    var best = 0
    var run = 0
    var prev: LocalDate? = null
    for (d in dates) {
        run = if (prev != null && d == prev.plusDays(1)) run + 1 else 1
        if (run > best) best = run
        prev = d
    }

    return NutritionStats(
        days = days,
        loggedDays = byDay.size,
        avgKcal = if (kcalByDay.isEmpty()) null else kcalByDay.values.average().roundToInt(),
        avgProtein = if (byDay.isEmpty()) null else byDay.values.sumOf { list -> list.sumOf { it.protein } }.div(byDay.size).roundToInt(),
        avgCarbs = if (byDay.isEmpty()) null else byDay.values.sumOf { list -> list.sumOf { it.carbs } }.div(byDay.size).roundToInt(),
        avgFat = if (byDay.isEmpty()) null else byDay.values.sumOf { list -> list.sumOf { it.fat } }.div(byDay.size).roundToInt(),
        avgWaterMl = if (waterByDay.isEmpty()) null else waterByDay.values.average().roundToInt(),
        proteinTargetSet = proteinTarget > 0,
        proteinHitDays = if (proteinTarget > 0) byDay.values.count { list -> list.sumOf { it.protein } >= proteinTarget } else 0,
        highKcalDay = high,
        lowKcalDay = low,
        topMeal = topMeal,
        bestStreak = best,
        hasAnyData = inFood.isNotEmpty() || waterByDay.isNotEmpty()
    )
}
