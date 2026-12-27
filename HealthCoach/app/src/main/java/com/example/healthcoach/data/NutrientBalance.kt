package com.example.healthcoach.data

import com.example.healthcoach.Targets
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Weekly (or 7/14/30-day) nutrient averages over logged days and target hit days, plus the previous
 * period of the same length for comparison. Planned entries are ignored.
 */
data class NutrientBalance(
    val days: Int,
    val loggedDays: Int,
    val avgKcal: Int?, val avgProtein: Int?, val avgCarbs: Int?, val avgFat: Int?,
    val avgFiber: Int?, val avgSugar: Int?, val avgSodium: Int?,
    val hitProteinDays: Int, val hitFiberDays: Int, val lowSugarDays: Int, val lowSodiumDays: Int,
    val prevLoggedDays: Int,
    val prevAvgKcal: Int?, val prevAvgProtein: Int?, val prevAvgCarbs: Int?, val prevAvgFat: Int?, val prevAvgFiber: Int?,
    // Days with real data for the nutrient (0 means "unknown", not "stayed under the limit").
    val fiberLoggedDays: Int = 0, val sugarLoggedDays: Int = 0, val sodiumLoggedDays: Int = 0
)

fun nutrientBalance(today: LocalDate, food: List<Food>, targets: Targets, days: Int = 7): NutrientBalance {
    val eaten = food.filter { !it.planned }
    fun window(offsetDays: Long): Map<String, List<Food>> {
        val to = today.minusDays(offsetDays).toString()
        val from = today.minusDays(offsetDays + (days - 1)).toString()
        return eaten.filter { it.date >= from && it.date <= to }.groupBy { it.date }
    }
    val cur = window(0)
    val prev = window(days.toLong())
    fun avg(byDay: Map<String, List<Food>>, f: (List<Food>) -> Double): Int? =
        if (byDay.isEmpty()) null else byDay.values.sumOf { f(it) }.div(byDay.size).roundToInt()
    fun hit(cond: (List<Food>) -> Boolean): Int = cur.values.count(cond)
    return NutrientBalance(
        days = days, loggedDays = cur.size,
        avgKcal = avg(cur) { l -> l.sumOf { it.kcal } },
        avgProtein = avg(cur) { l -> l.sumOf { it.protein } },
        avgCarbs = avg(cur) { l -> l.sumOf { it.carbs } },
        avgFat = avg(cur) { l -> l.sumOf { it.fat } },
        avgFiber = avg(cur) { l -> l.sumOf { it.fiber } },
        avgSugar = avg(cur) { l -> l.sumOf { it.sugar } },
        avgSodium = avg(cur) { l -> l.sumOf { it.sodium } },
        hitProteinDays = if (targets.protein > 0) hit { l -> l.sumOf { it.protein } >= targets.protein } else 0,
        hitFiberDays = if (targets.fiber > 0) hit { l -> l.sumOf { it.fiber } > 0.0 && l.sumOf { it.fiber } >= targets.fiber } else 0,
        // Only days with a logged value count: a missing sugar or sodium value is unknown, not "under the limit".
        lowSugarDays = if (targets.sugar > 0) hit { l -> l.sumOf { it.sugar } > 0.0 && l.sumOf { it.sugar } <= targets.sugar } else 0,
        lowSodiumDays = if (targets.sodium > 0) hit { l -> l.sumOf { it.sodium } > 0.0 && l.sumOf { it.sodium } <= targets.sodium } else 0,
        prevLoggedDays = prev.size,
        prevAvgKcal = avg(prev) { l -> l.sumOf { it.kcal } },
        prevAvgProtein = avg(prev) { l -> l.sumOf { it.protein } },
        prevAvgCarbs = avg(prev) { l -> l.sumOf { it.carbs } },
        prevAvgFat = avg(prev) { l -> l.sumOf { it.fat } },
        prevAvgFiber = avg(prev) { l -> l.sumOf { it.fiber } },
        fiberLoggedDays = cur.values.count { l -> l.sumOf { it.fiber } > 0.0 },
        sugarLoggedDays = cur.values.count { l -> l.sumOf { it.sugar } > 0.0 },
        sodiumLoggedDays = cur.values.count { l -> l.sumOf { it.sodium } > 0.0 }
    )
}
