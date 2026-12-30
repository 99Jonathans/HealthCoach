package com.example.healthcoach.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Estimated daily energy expenditure from logged intake and the smoothed weight trend. */
data class AdaptiveEnergy(
    val tdeeKcal: Int, val avgIntakeKcal: Int, val perWeekKg: Double,
    val days: Int, val loggedDays: Int, val weightEntries: Int
)

/**
 * Energy balance estimate: TDEE ≈ average intake − energy stored in the weight change
 * (1 kg body weight ≈ 7700 kcal). The weight slope comes from a least-squares fit over one averaged
 * value per day, so single water-weight jumps and duplicate same-day weigh-ins do not dominate.
 * The average intake only uses logged days inside the weight span, otherwise intake from a
 * completely different period would be combined with the weight trend. Returns null when there is
 * not enough data (fewer than [minLoggedDays] logged days inside the weight span, fewer than
 * [minWeights] distinct weight days or a weight span shorter than [minSpanDays]).
 */
fun adaptiveEnergy(
    body: List<Body>, food: List<Food>, from: LocalDate, to: LocalDate,
    minLoggedDays: Int = 8, minWeights: Int = 3, minSpanDays: Long = 10
): AdaptiveEnergy? {
    val fromS = from.toString()
    val toS = to.toString()
    val loggedAll = food.filter { !it.planned && it.date in fromS..toS }
        .groupBy { it.date }
        .mapValues { (_, list) -> list.sumOf { it.kcal } }
    val zone = ZoneId.systemDefault()
    val pts = body.filter { it.weightKg != null && it.ts > 0 }
        .map { b -> Instant.ofEpochMilli(b.ts).atZone(zone).toLocalDate() to b.weightKg!! }
        .filter { (d, _) -> !d.isBefore(from) && !d.isAfter(to) }
        .groupBy({ it.first }, { it.second })
        .map { (day, values) -> day to values.average() }
        .sortedBy { it.first }
    if (pts.size < minWeights) return null
    val first = pts.first().first
    val last = pts.last().first
    val span = ChronoUnit.DAYS.between(first, last)
    if (span < minSpanDays) return null
    val logged = loggedAll.filterKeys { raw ->
        val day = runCatching { LocalDate.parse(raw) }.getOrNull() ?: return@filterKeys false
        !day.isBefore(first) && !day.isAfter(last)
    }
    if (logged.size < minLoggedDays) return null
    val xs = pts.map { ChronoUnit.DAYS.between(first, it.first).toDouble() }
    val ys = pts.map { it.second }
    val mx = xs.average()
    val my = ys.average()
    val denom = xs.sumOf { (it - mx) * (it - mx) }
    if (denom <= 0.0) return null
    val slopePerDay = xs.indices.sumOf { i -> (xs[i] - mx) * (ys[i] - my) } / denom
    val avgIntake = logged.values.average()
    val tdee = (avgIntake - slopePerDay * 7700.0).roundToInt().coerceIn(1000, 6000)
    return AdaptiveEnergy(
        tdeeKcal = tdee,
        avgIntakeKcal = avgIntake.roundToInt(),
        perWeekKg = slopePerDay * 7.0,
        days = span.toInt() + 1,
        loggedDays = logged.size,
        weightEntries = pts.size
    )
}
