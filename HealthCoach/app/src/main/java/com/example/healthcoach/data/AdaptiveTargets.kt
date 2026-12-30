package com.example.healthcoach.data

import com.example.healthcoach.Targets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/** Protein bonus in grams on days with a logged workout. */
const val TRAINING_PROTEIN_BONUS = 20

/** Targets for a training day: the protein target is raised by [TRAINING_PROTEIN_BONUS] (max 400 g). */
fun Targets.forTrainingDay(training: Boolean): Targets =
    if (training && protein > 0) copy(protein = (protein + TRAINING_PROTEIN_BONUS).coerceAtMost(400)) else this

enum class TargetAdjustmentReason { SLOW_LOSS, TOO_FAST_LOSS, NO_GAIN, TOO_FAST_GAIN }

/** Suggested calorie target change from the weight trend; [deltaKcal] is negative for a reduction. */
data class TargetAdjustment(val newKcal: Int, val deltaKcal: Int, val reason: TargetAdjustmentReason)

/**
 * Average eaten calories and number of logged days on completed days: from [from] (inclusive) up to
 * [before] (exclusive). Today's half-finished diary must not lower the average that a target
 * suggestion is based on. Planned entries are ignored.
 */
fun averageIntakeCompletedDays(food: List<Food>, from: String, before: String): Pair<Int?, Int> {
    val days = food.filter { !it.planned && it.date >= from && it.date < before }.groupBy { it.date }
    val avg = if (days.isEmpty()) null
    else days.values.sumOf { l -> l.sumOf { it.kcal } }.toDouble().div(days.size).roundToInt()
    return avg to days.size
}

/**
 * Suggests a small calorie target change (150 kcal) when the weight trend does not match the goal:
 * weight loss stalled or too fast, weight gain stalled or too fast. Needs a goal weight, at least
 * [minLoggedDays] logged days in the last 14, an average intake close to the current target
 * (within 250 kcal) and at least 4 distinct weight days over 14+ days. Multiple weigh-ins on the
 * same day are averaged and the weekly rate comes from a least-squares fit, so one water-weight
 * spike does not trigger a change.
 */
fun suggestTargetAdjustment(
    body: List<Body>, goalKg: Double?, avgKcal: Int?, loggedDays: Int, targetKcal: Int, nowMs: Long,
    minLoggedDays: Int = 10
): TargetAdjustment? {
    if (goalKg == null || targetKcal < 1200 || avgKcal == null || loggedDays < minLoggedDays) return null
    if (abs(avgKcal - targetKcal) > 250) return null
    val zone = ZoneId.systemDefault()
    val byDay = body
        .filter { it.weightKg != null && it.ts >= nowMs - 35L * 86_400_000L && it.ts <= nowMs }
        .map { b -> Instant.ofEpochMilli(b.ts).atZone(zone).toLocalDate() to b.weightKg!! }
        .groupBy({ it.first }, { it.second })
        .map { (day, values) -> day to values.average() }
        .sortedBy { it.first }
    if (byDay.size < 4) return null
    val firstDay = byDay.first().first
    val spanDays = ChronoUnit.DAYS.between(firstDay, byDay.last().first).toDouble()
    if (spanDays < 14.0) return null
    val xs = byDay.map { ChronoUnit.DAYS.between(firstDay, it.first).toDouble() }
    val ys = byDay.map { it.second }
    val mx = xs.average()
    val my = ys.average()
    val denom = xs.sumOf { (it - mx) * (it - mx) }
    if (denom <= 0.0) return null
    val perWeek = xs.indices.sumOf { i -> (xs[i] - mx) * (ys[i] - my) } / denom * 7.0
    val last = ys.last()
    fun adjust(delta: Int, reason: TargetAdjustmentReason): TargetAdjustment? {
        val n = (targetKcal + delta).coerceAtLeast(1200)
        return if (n == targetKcal) null else TargetAdjustment(n, n - targetKcal, reason)
    }
    return when {
        goalKg < last - 1.0 -> when {
            perWeek > -0.15 -> adjust(-150, TargetAdjustmentReason.SLOW_LOSS)
            perWeek < -1.0 -> adjust(150, TargetAdjustmentReason.TOO_FAST_LOSS)
            else -> null
        }
        goalKg > last + 1.0 -> when {
            perWeek < 0.05 -> adjust(150, TargetAdjustmentReason.NO_GAIN)
            perWeek > 0.6 -> adjust(-150, TargetAdjustmentReason.TOO_FAST_GAIN)
            else -> null
        }
        else -> null
    }
}
