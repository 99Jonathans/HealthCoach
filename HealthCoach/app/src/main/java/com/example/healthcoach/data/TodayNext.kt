package com.example.healthcoach.data

/** What the Today tab recommends as the one next small step. Local, offline and deterministic. */
enum class TodayNextKind { SET_TARGETS, LOG_FOOD, DRINK_WATER, TRAIN, PROTEIN, ON_TRACK }

data class TodayNextAction(
    val kind: TodayNextKind,
    /** Milliliters for DRINK_WATER, 0 otherwise. */
    val waterMl: Int = 0,
    /** grams of protein still open for PROTEIN, kcal target otherwise 0. */
    val proteinGap: Int = 0,
    /** Name of the planned routine for TRAIN. */
    val routineName: String = ""
)

/**
 * Picks one clear next step for today from local state. Priority: set targets, log the first meal,
 * drink water, do the planned routine, close the protein gap. When nothing is urgent, ON_TRACK.
 */
fun todayNextAction(
    hour: Int, hasTargets: Boolean, eatenKcal: Double, kcalTarget: Int, protein: Double, proteinTarget: Int,
    foodEntries: Int, waterMl: Int, waterGoalMl: Int, plannedRoutine: Boolean, workoutsToday: Int,
    routineName: String = ""
): TodayNextAction {
    if (!hasTargets || kcalTarget <= 0) return TodayNextAction(TodayNextKind.SET_TARGETS)
    if (hour >= 11 && foodEntries == 0) return TodayNextAction(TodayNextKind.LOG_FOOD, proteinGap = proteinTarget)
    // Winding down: no water, workout or protein nudges right before bed.
    if (hour >= 22) return TodayNextAction(TodayNextKind.ON_TRACK)
    val waterLeft = if (waterGoalMl > 0) (waterGoalMl - waterMl).coerceAtLeast(0) else 0
    if (hour >= 11 && waterGoalMl > 0 && waterMl < waterGoalMl / 2) {
        return TodayNextAction(TodayNextKind.DRINK_WATER, waterMl = 250)
    }
    if (plannedRoutine && workoutsToday == 0 && hour < 21) {
        return TodayNextAction(TodayNextKind.TRAIN, routineName = routineName)
    }
    val proteinGap = (proteinTarget - protein).toInt().coerceAtLeast(0)
    if (proteinTarget > 0 && eatenKcal > 0 && protein < proteinTarget * 0.7 && hour >= 15) {
        return TodayNextAction(TodayNextKind.PROTEIN, proteinGap = proteinGap)
    }
    if (waterLeft > 0 && hour >= 13) return TodayNextAction(TodayNextKind.DRINK_WATER, waterMl = 250)
    return TodayNextAction(TodayNextKind.ON_TRACK)
}
