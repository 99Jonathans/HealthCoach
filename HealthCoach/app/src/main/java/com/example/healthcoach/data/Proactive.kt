package com.example.healthcoach.data

import android.content.Context
import com.example.healthcoach.R
import com.example.healthcoach.ui.readiness
import com.example.healthcoach.ui.sleepDebtMin
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * One proactive suggestion for the Today tab. Built from local heuristics only (no API call, works offline).
 * [kind] = "water" (one-tap [waterMl]) or "coach" (opens the coach with [prompt] pre-sent).
 */
data class ProactiveSuggestion(
    val id: String, val title: String, val text: String, val prompt: String = "", val kind: String = "coach",
    val waterMl: Int = 0
)

/** Autopilot mode from Tokens: 0 = off, 1 = suggest (default when unset), 2 = suggest + quick actions. */
fun Tokens.autopilotMode(): Int = if (!has("autopilot")) 1 else long("autopilot").toInt().coerceIn(0, 2)

/**
 * Builds up to three actionable suggestions from today's data.
 * [autopilot] = 0 turns suggestions off, 1 (default) = suggest, 2 = suggest + quick actions (same cards, water one-tap).
 * [plannedToday] holds the names of routines planned for today (from the weekly routine plan).
 * Pass a list (possibly empty) so the readiness check only warns before a planned session; `null`
 * keeps the legacy fallback to today's logged workouts for callers without access to the routine plan.
 */
fun buildProactiveSuggestions(
    ctx: Context, daily: List<Daily>, workouts: List<Workout>, foodToday: List<Food>,
    waterToday: Int, waterGoal: Int, targets: com.example.healthcoach.Targets,
    hour: Int, today: LocalDate = LocalDate.now(), sleepGoalMin: Long = 480, autopilot: Int = 1,
    plannedToday: List<String>? = null, setsByWorkout: Map<Long, List<WorkoutSet>> = emptyMap()
): List<ProactiveSuggestion> {
    if (autopilot <= 0) return emptyList()
    val out = mutableListOf<ProactiveSuggestion>()
    val todayStr = today.toString()
    val eaten = foodToday.filter { !it.planned }
    val kcal = eaten.sumOf { it.kcal }
    val protein = eaten.sumOf { it.protein }
    val yesterdayStr = today.minusDays(1).toString()
    val fresh = daily.firstOrNull { it.sleepMin > 0 && (it.date == todayStr || it.date == yesterdayStr) }

    // 1) Pre-workout readiness check: planned workout today but readiness is low.
    // Completed workout rows are not a plan; callers pass planned routine names (or the legacy fallback when null).
    val plannedNames = plannedToday ?: workouts.filter { it.date == todayStr }.map { it.name }
    if (hour in 5..21 && plannedNames.isNotEmpty() && fresh != null) {
        val r = runCatching { readiness(ctx, daily, workouts, sleepGoalMin) }.getOrNull()
        if (r != null && r.score < 55) {
            val name = plannedNames.first()
            out += ProactiveSuggestion(
                id = "readiness", title = ctx.getString(R.string.data_proactive_readiness_title),
                text = ctx.getString(R.string.data_proactive_readiness_text, r.score, name),
                prompt = "My readiness is ${r.score}/100 and I have \"$name\" planned today. Suggest a deload, a lighter session or rest, and adjust my plan."
            )
        }
    }

    // 2) Hydration gap in the second half of the day.
    if (hour in 10..21 && waterGoal > 0 && waterToday < waterGoal) {
        val remaining = waterGoal - waterToday
        if (remaining >= waterGoal / 3 && waterToday < waterGoal * 0.65) {
            val add = ((remaining.coerceAtMost(500) / 50) * 50).coerceAtLeast(100)
            out += ProactiveSuggestion(
                id = "water", title = ctx.getString(R.string.data_proactive_water_title),
                text = ctx.getString(R.string.data_proactive_water_text, remaining, add),
                prompt = "I still need $remaining ml of water today. Give me one short tip to hit it.",
                kind = "water", waterMl = add
            )
        }
    }

    // 3) Stalled lifts: a local progression check (3 sessions without progress). Uses the structured
    //    sets when present and the workout description otherwise, same rule as the Training tab.
    if (hour in 8..20) {
        val stalls = runCatching { stalledLifts(workouts, setsByWorkout, today = today) }.getOrDefault(emptyList())
        if (stalls.isNotEmpty()) {
            val name = stalls.first().exercise
            out += ProactiveSuggestion(
                id = "stall", title = ctx.getString(R.string.data_proactive_stall_title),
                text = ctx.getString(R.string.data_proactive_stall_text, name),
                prompt = "My lift \"$name\" has not progressed for 3 sessions. Suggest a concrete deload for the next session and a plan to progress afterwards."
            )
        }
    }

    // 4) Midday/evening calorie & protein gap.
    if (hour in 14..21 && targets.kcal > 0 && kcal < targets.kcal * 0.6) {
        val rem = (targets.kcal - kcal).roundToInt().coerceAtLeast(0)
        val pRem = (targets.protein - protein).roundToInt().coerceAtLeast(0)
        out += ProactiveSuggestion(
            id = "gap", title = ctx.getString(R.string.data_proactive_gap_title),
            text = ctx.getString(R.string.data_proactive_gap_text, rem, pRem),
            prompt = "I have $rem kcal and $pRem g protein left today. Suggest 2-3 quick foods that fit my remaining macros."
        )
    }

    // 5) Sleep debt warning.
    if (hour in 9..21) {
        val debt = sleepDebtMin(daily, need = sleepGoalMin)
        if (debt >= 180) {
            out += ProactiveSuggestion(
                id = "sleep", title = ctx.getString(R.string.data_proactive_sleep_title),
                text = ctx.getString(R.string.data_proactive_sleep_text, (debt / 60.0).let { String.format(java.util.Locale.getDefault(), "%.1f", it) }),
                prompt = "My sleep debt over the recent nights is about ${debt / 60} h. Give me a practical plan for tonight."
            )
        }
    }

    // 6) Sunday evening auto-review offer.
    if (today.dayOfWeek == DayOfWeek.SUNDAY && hour >= 17) {
        out += ProactiveSuggestion(
            id = "weekly", title = ctx.getString(R.string.data_proactive_review_title),
            text = ctx.getString(R.string.data_proactive_review_text),
            prompt = "Give me my weekly review with 3 actions for next week."
        )
    }
    return out.take(3)
}
