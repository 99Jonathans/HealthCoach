package com.example.healthcoach.data

import com.example.healthcoach.Targets
import kotlin.math.abs

/** Protein bonus in grams on days with a logged workout. */
const val TRAINING_PROTEIN_BONUS = 20

/** Targets for a training day: the protein target is raised by [TRAINING_PROTEIN_BONUS] (max 400 g). */
fun Targets.forTrainingDay(training: Boolean): Targets =
    if (training && protein > 0) copy(protein = (protein + TRAINING_PROTEIN_BONUS).coerceAtMost(400)) else this

enum class TargetAdjustmentReason { SLOW_LOSS, TOO_FAST_LOSS, NO_GAIN, TOO_FAST_GAIN }

/** Suggested calorie target change from the weight trend; [deltaKcal] is negative for a reduction. */
data class TargetAdjustment(val newKcal: Int, val deltaKcal: Int, val reason: TargetAdjustmentReason)

/**
 * Suggests a small calorie target change (150 kcal) when the weight trend does not match the goal:
 * weight loss stalled or too fast, weight gain stalled or too fast. Needs a goal weight, at least
 * [minLoggedDays] logged days in the last 14, an average intake close to the current target
 * (within 250 kcal) and at least 4 weight measurements over 14+ days.
 */
fun suggestTargetAdjustment(
    body: List<Body>, goalKg: Double?, avgKcal: Int?, loggedDays: Int, targetKcal: Int, nowMs: Long,
    minLoggedDays: Int = 10
): TargetAdjustment? {
    if (goalKg == null || targetKcal < 1200 || avgKcal == null || loggedDays < minLoggedDays) return null
    if (abs(avgKcal - targetKcal) > 250) return null
    val pts = body.filter { it.weightKg != null && it.ts >= nowMs - 35L * 86_400_000L && it.ts <= nowMs }
        .sortedBy { it.ts }
    if (pts.size < 4) return null
    val spanDays = (pts.last().ts - pts.first().ts) / 86_400_000.0
    if (spanDays < 14.0) return null
    val first = pts.first().weightKg!!
    val last = pts.last().weightKg!!
    val perWeek = (last - first) / spanDays * 7.0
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
