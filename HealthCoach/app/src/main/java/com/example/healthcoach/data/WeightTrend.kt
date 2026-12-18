package com.example.healthcoach.data

import kotlin.math.abs
import kotlin.math.roundToInt

/** Weight change per week and estimated days to goal, from measurements in the last [windowDays] days. */
data class WeightTrend(val perWeekKg: Double, val daysToGoal: Int?)

fun weightTrend(body: List<Body>, goalKg: Double?, nowMs: Long, windowDays: Int = 30): WeightTrend? {
    val from = nowMs - windowDays * 86_400_000L
    val pts = body.filter { it.weightKg != null && it.ts >= from && it.ts <= nowMs }
        .sortedBy { it.ts }
        .map { it.ts to it.weightKg!! }
    if (pts.size < 2) return null
    val spanDays = (pts.last().first - pts.first().first) / 86_400_000.0
    if (spanDays < 3.0) return null
    val ratePerDay = (pts.last().second - pts.first().second) / spanDays
    val perWeek = ratePerDay * 7.0
    val last = pts.last().second
    val eta: Int? = if (
        goalKg != null && abs(goalKg - last) >= 0.05 && abs(perWeek) >= 0.05 &&
        (goalKg - last) / ratePerDay > 0
    ) ((goalKg - last) / ratePerDay).roundToInt() else null
    return WeightTrend(perWeek, eta)
}
