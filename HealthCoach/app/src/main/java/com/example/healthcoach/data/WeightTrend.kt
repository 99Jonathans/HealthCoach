package com.example.healthcoach.data

import kotlin.math.abs
import kotlin.math.roundToInt

/** Weight change per week and estimated days to goal, from measurements in the last [windowDays] days. */
data class WeightTrend(val perWeekKg: Double, val daysToGoal: Int?)

/** Longer estimates (more than two years) are not shown because they are not meaningful. */
const val WEIGHT_GOAL_MAX_ETA_DAYS = 728

/**
 * Smoothed weight trend from measurements in the last [windowDays] days. The weekly rate comes
 * from a least-squares fit over all points (so single water-weight jumps do not distort it);
 * the ETA uses the latest measured weight.
 */
fun weightTrend(body: List<Body>, goalKg: Double?, nowMs: Long, windowDays: Int = 30): WeightTrend? {
    val from = nowMs - windowDays * 86_400_000L
    val pts = body.filter { it.weightKg != null && it.ts >= from && it.ts <= nowMs }
        .sortedBy { it.ts }
        .map { it.ts to it.weightKg!! }
    if (pts.size < 2) return null
    val firstTs = pts.first().first
    val spanDays = (pts.last().first - firstTs) / 86_400_000.0
    if (spanDays < 3.0) return null
    val xs = pts.map { (it.first - firstTs) / 86_400_000.0 }
    val ys = pts.map { it.second }
    val mx = xs.average()
    val my = ys.average()
    val denom = xs.sumOf { (it - mx) * (it - mx) }
    if (denom <= 0.0) return null
    val ratePerDay = xs.indices.sumOf { i -> (xs[i] - mx) * (ys[i] - my) } / denom
    val perWeek = ratePerDay * 7.0
    val last = ys.last()
    val eta: Int? = if (
        goalKg != null && abs(goalKg - last) >= 0.05 && abs(perWeek) >= 0.05 &&
        (goalKg - last) / ratePerDay > 0
    ) ((goalKg - last) / ratePerDay).roundToInt().takeIf { it in 0..WEIGHT_GOAL_MAX_ETA_DAYS } else null
    return WeightTrend(perWeek, eta)
}
