package com.example.healthcoach.data

import android.content.Context
import com.example.healthcoach.R
import com.example.healthcoach.Targets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Builds a concise, local one-page summary for a doctor or dietitian. All numbers come from the
 * local database; no AI call and no network. [painNotes] are short user-entered flags.
 */
fun buildClinicianSummary(
    ctx: Context, profile: String, targets: Targets, weightGoalKg: Double?,
    daily: List<Daily>, body: List<Body>, workouts: List<Workout>,
    setsByWorkout: Map<Long, List<WorkoutSet>>, food: List<Food>, water: List<WaterEntry>,
    painNotes: List<String>, from: LocalDate, to: LocalDate, generatedAtMs: Long
): String {
    val fromS = from.toString()
    val toS = to.toString()
    val span = (ChronoUnit.DAYS.between(from, to) + 1).coerceAtLeast(1).toInt()
    val days = daily.filter { it.date in fromS..toS }
    val eaten = food.filter { !it.planned && it.date in fromS..toS }
    val waterIn = water.filter { it.date in fromS..toS }
    val workoutsIn = workouts.filter { it.date in fromS..toS }
    val waterGoal = waterGoalMl(ctx)
    val generated = prettyDate(Instant.ofEpochMilli(generatedAtMs).atZone(ZoneId.systemDefault()).toLocalDate().toString())
    val sb = StringBuilder()
    sb.appendLine(ctx.getString(R.string.clinician_title))
    sb.appendLine(ctx.getString(R.string.clinician_generated, generated, prettyDate(fromS), prettyDate(toS)))
    val cleanProfile = profile.replace(Regex("\\s+"), " ").trim().take(300)
    sb.appendLine(
        if (cleanProfile.isBlank()) ctx.getString(R.string.clinician_profile_none)
        else ctx.getString(R.string.clinician_profile, cleanProfile)
    )
    sb.appendLine()

    // Goals
    sb.appendLine(ctx.getString(R.string.clinician_goals_title))
    val goals = buildList {
        if (targets.kcal > 0) add(ctx.getString(R.string.clinician_goal_kcal, targets.kcal))
        if (targets.protein > 0) add(ctx.getString(R.string.clinician_goal_protein, targets.protein))
        if (waterGoal > 0) add(ctx.getString(R.string.clinician_goal_water, waterGoal))
        if (weightGoalKg != null) add(ctx.getString(R.string.clinician_goal_weight, fmtNum(weightGoalKg)))
    }
    if (goals.isEmpty()) sb.appendLine(ctx.getString(R.string.clinician_goal_none)) else goals.forEach { sb.appendLine("- $it") }
    sb.appendLine()

    // Averages over logged days
    sb.appendLine(ctx.getString(R.string.clinician_averages_title))
    val foodByDay = eaten.groupBy { it.date }
    val waterByDay = waterIn.groupBy { it.date }
    val sleepByDay = days.filter { it.sleepMin > 0 }.associateBy { it.date }
    val stepsByDay = days.filter { it.steps > 0 }.associateBy { it.date }
    if (foodByDay.isEmpty() && waterByDay.isEmpty() && sleepByDay.isEmpty() && stepsByDay.isEmpty()) {
        sb.appendLine(ctx.getString(R.string.clinician_avg_missing))
    } else {
        if (foodByDay.isNotEmpty()) {
            val kcal = foodByDay.values.sumOf { l -> l.sumOf { it.kcal } }.toDouble().div(foodByDay.size).roundToInt()
            val protein = foodByDay.values.sumOf { l -> l.sumOf { it.protein } }.toDouble().div(foodByDay.size).roundToInt()
            sb.appendLine("- " + ctx.getString(R.string.clinician_avg_kcal, kcal, foodByDay.size, span))
            sb.appendLine("- " + ctx.getString(R.string.clinician_avg_protein, protein, foodByDay.size, span))
        }
        if (waterByDay.isNotEmpty()) {
            val avg = waterByDay.values.sumOf { l -> l.sumOf { it.amountMl } }.toDouble().div(waterByDay.size).roundToInt()
            sb.appendLine("- " + ctx.getString(R.string.clinician_avg_water, avg, waterByDay.size, span))
        }
        if (sleepByDay.isNotEmpty()) {
            val avg = sleepByDay.values.sumOf { it.sleepMin }.toDouble().div(sleepByDay.size).roundToInt()
            sb.appendLine("- " + ctx.getString(R.string.clinician_avg_sleep, avg / 60, avg % 60, sleepByDay.size, span))
        }
        if (stepsByDay.isNotEmpty()) {
            val avg = stepsByDay.values.sumOf { it.steps }.toDouble().div(stepsByDay.size).roundToInt()
            sb.appendLine("- " + ctx.getString(R.string.clinician_avg_steps, avg, stepsByDay.size, span))
        }
    }
    sb.appendLine()

    // Recovery values from Health Connect (HRV, SpO2, resting heart rate, breathing rate), if present.
    sb.appendLine(ctx.getString(R.string.r2h_clinician_vitals_title))
    val vitalDays = days.filter { it.hrvMs > 0.0 || it.spo2 > 0.0 || it.restingHr > 0L || it.respRate > 0.0 }
    if (vitalDays.isEmpty()) sb.appendLine(ctx.getString(R.string.r2h_clinician_vitals_none))
    else {
        fun avg(f: (Daily) -> Double): String {
            val v = vitalDays.map(f).filter { it > 0.0 && it.isFinite() }
            return if (v.isEmpty()) "–" else String.format(Locale.getDefault(), "%.1f", v.average())
        }
        val rhr = vitalDays.filter { it.restingHr > 0L }.map { it.restingHr.toDouble() }
        val rhrText = if (rhr.isEmpty()) "–" else String.format(Locale.getDefault(), "%.0f", rhr.average())
        sb.appendLine(
            "- " + ctx.getString(
                R.string.r2h_clinician_vitals_line,
                avg { it.hrvMs }, avg { it.spo2 }, rhrText, avg { it.respRate }, vitalDays.size
            )
        )
    }
    sb.appendLine()

    // Weight
    sb.appendLine(ctx.getString(R.string.clinician_weight_title))
    val weights = body.filter { it.ts > 0 && it.weightKg != null && bodyDate(it) in fromS..toS }
        .sortedBy { it.ts }.map { it to it.weightKg!! }
    when {
        weights.isEmpty() -> sb.appendLine(ctx.getString(R.string.clinician_weight_none))
        weights.size == 1 -> sb.appendLine(
            ctx.getString(R.string.clinician_weight_one, fmtNum(weights[0].second), prettyDate(bodyDate(weights[0].first)))
        )
        else -> {
            val first = weights.first(); val last = weights.last()
            val diff = last.second - first.second
            sb.appendLine(
                ctx.getString(
                    R.string.clinician_weight_change, String.format(Locale.getDefault(), "%+.1f", diff),
                    fmtNum(first.second), prettyDate(bodyDate(first.first)), fmtNum(last.second), prettyDate(bodyDate(last.first))
                )
            )
        }
    }
    sb.appendLine()

    // Training
    sb.appendLine(ctx.getString(R.string.clinician_training_title))
    if (workoutsIn.isEmpty()) {
        sb.appendLine(ctx.getString(R.string.clinician_training_none))
    } else {
        val minutes = workoutsIn.sumOf { it.durationMin }
        sb.appendLine("- " + ctx.getString(R.string.clinician_training, workoutsIn.size, minutes))
        // parsedWorkout converts explicit "total volume … lb" tokens and lb sets to kg; counting raw exercises would inflate lb workouts.
        val volume = workoutsIn.sumOf { w -> parsedWorkout(w, setsByWorkout[w.id].orEmpty()).volume }
        if (volume > 0) sb.appendLine("- " + ctx.getString(R.string.clinician_training_volume, volume))
    }
    sb.appendLine()

    // Pain / training flags
    sb.appendLine(ctx.getString(R.string.clinician_flags_title))
    val flags = painNotes.map { it.replace(Regex("\\s+"), " ").trim().take(160) }.filter { it.isNotBlank() }.takeLast(8)
    if (flags.isEmpty()) sb.appendLine(ctx.getString(R.string.clinician_flags_none))
    else flags.forEach { sb.appendLine(ctx.getString(R.string.clinician_flags_item, it)) }
    sb.appendLine()

    // Data gaps
    sb.appendLine(ctx.getString(R.string.clinician_gaps_title))
    val gaps = buildList {
        if (foodByDay.isEmpty()) add(ctx.getString(R.string.clinician_gap_food))
        if (waterByDay.isEmpty()) add(ctx.getString(R.string.clinician_gap_water))
        if (sleepByDay.isEmpty()) add(ctx.getString(R.string.clinician_gap_sleep))
        if (stepsByDay.isEmpty()) add(ctx.getString(R.string.clinician_gap_steps))
        if (weights.isEmpty()) add(ctx.getString(R.string.clinician_gap_weight))
        if (workoutsIn.isEmpty()) add(ctx.getString(R.string.clinician_gap_training))
    }
    if (gaps.isEmpty()) sb.appendLine(ctx.getString(R.string.clinician_gaps_none))
    else sb.appendLine(ctx.getString(R.string.clinician_gaps_list, gaps.joinToString(", ")))
    sb.appendLine()
    sb.appendLine(ctx.getString(R.string.clinician_disclaimer))
    return sb.toString().trim()
}

/** Body rows carry a timestamp; use the local calendar day for period filtering. */
private fun bodyDate(b: Body): String =
    Instant.ofEpochMilli(b.ts).atZone(ZoneId.systemDefault()).toLocalDate().toString()

/** ISO date -> localized medium date (e.g. 28.12.2026 in German, Dec 28, 2026 in English). */
private fun prettyDate(iso: String, loc: Locale = Locale.getDefault()): String {
    val d = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
    return d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(loc))
}

private fun fmtNum(v: Double): String =
    if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.getDefault(), "%.1f", v)
