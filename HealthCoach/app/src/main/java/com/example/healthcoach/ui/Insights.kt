package com.example.healthcoach.ui

import android.content.Context
import com.example.healthcoach.R
import com.example.healthcoach.data.Daily
import com.example.healthcoach.data.Workout
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

class SleepPart(val label: String, val points: Int, val max: Int)

/** The three components of the sleep score (duration 55, restorative share 30, efficiency 15). [sleepGoalMin] = 100 % duration. */
internal fun sleepPoints(d: Daily, sleepGoalMin: Long = 480): Int {
    if (d.sleepMin <= 0) return 0
    val goal = sleepGoalMin.coerceAtLeast(1L).toFloat()
    val duration = minOf(d.sleepMin / goal, 1f) * 55f
    val restorative = if (d.deepMin + d.remMin > 0) minOf((d.deepMin + d.remMin) / d.sleepMin.toFloat() / 0.40f, 1f) * 30f else 15f
    val total = (d.sleepMin + d.awakeMin).toFloat().coerceAtLeast(1f)
    val efficiency = minOf(d.sleepMin / total / 0.90f, 1f) * 15f
    return (duration.roundToInt() + restorative.roundToInt() + efficiency.roundToInt()).coerceIn(0, 100)
}

/** True when the sleep session contains stage data (deep/REM/light); false for duration-only sessions. */
fun hasSleepStages(d: Daily): Boolean = d.deepMin + d.remMin + d.lightMin > 0

/** Days between the sleep date and today (0 = last night, 1 = night before, larger = stale). */
fun sleepAgeDays(date: String, today: LocalDate = LocalDate.now()): Long =
    runCatching { today.toEpochDay() - LocalDate.parse(date).toEpochDay() }.getOrDefault(99L)

/** A sleep session counts as "last night" only when it ended today or yesterday. */
fun isFreshSleep(d: Daily, today: LocalDate = LocalDate.now()): Boolean = sleepAgeDays(d.date, today) in 0..1

/** Newest logged sleep night that still counts as last night; works for lists in any order. */
fun latestFreshSleep(days: List<Daily>, today: LocalDate = LocalDate.now()): Daily? =
    days.filter { it.sleepMin > 0 && isFreshSleep(it, today) }.maxByOrNull { it.date }

class SleepPlan(val bedMin: Int, val wakeMin: Int, val extraMin: Int)

/**
 * Suggested bedtime for tonight: average wake time minus the sleep goal, moved earlier by up to 45 minutes
 * when sleep debt is high. Times are minutes after midnight (wrapped around midnight).
 */
fun sleepPlan(avgWakeMin: Int, sleepGoalMin: Long, debtMin: Long): SleepPlan {
    val goal = sleepGoalMin.coerceIn(60L, 960L).toInt()
    val wake = Math.floorMod(avgWakeMin, 1440)
    val extra = when {
        debtMin >= 120L -> 45
        debtMin >= 60L -> 30
        else -> 0
    }
    val bed = Math.floorMod(wake - goal - extra, 1440)
    return SleepPlan(bed, wake, extra)
}

fun sleepParts(ctx: Context, d: Daily, sleepGoalMin: Long = 480): List<SleepPart> {
    val durationLabel = ctx.getString(R.string.insight_duration)
    val noStages = !hasSleepStages(d)
    val restorativeLabel = ctx.getString(R.string.insight_restorative) +
        if (noStages && d.sleepMin > 0) " " + ctx.getString(R.string.insight_no_stage_data) else ""
    val efficiencyLabel = ctx.getString(R.string.insight_efficiency)
    if (d.sleepMin <= 0) return listOf(SleepPart(durationLabel, 0, 55), SleepPart(restorativeLabel, 0, 30), SleepPart(efficiencyLabel, 0, 15))
    val goal = sleepGoalMin.coerceAtLeast(1L).toFloat()
    val duration = minOf(d.sleepMin / goal, 1f) * 55f
    val restorative = if (d.deepMin + d.remMin > 0) minOf((d.deepMin + d.remMin) / d.sleepMin.toFloat() / 0.40f, 1f) * 30f else 15f
    val total = (d.sleepMin + d.awakeMin).toFloat().coerceAtLeast(1f)
    val efficiency = minOf(d.sleepMin / total / 0.90f, 1f) * 15f
    return listOf(
        SleepPart(durationLabel, duration.roundToInt(), 55),
        SleepPart(restorativeLabel, restorative.roundToInt(), 30),
        SleepPart(efficiencyLabel, efficiency.roundToInt(), 15)
    )
}

/** Shortfall versus [need] over the last [nights] logged nights ([days] newest first), in minutes. */
fun sleepDebtMin(days: List<Daily>, nights: Int = 7, need: Long = 480): Long =
    days.filter { it.sleepMin > 0 }.take(nights).sumOf { maxOf(0L, need - it.sleepMin) }

/** 0-100: how regular your sleep duration is over the last nights; null with fewer than 4 logged nights. */
fun sleepConsistency(days: List<Daily>, nights: Int = 14): Int? {
    val v = days.filter { it.sleepMin > 0 }.take(nights).map { it.sleepMin.toDouble() }
    if (v.size < 4) return null
    val mean = v.average()
    val sd = sqrt(v.sumOf { (it - mean) * (it - mean) } / v.size)
    return (100 - sd * 0.8).roundToInt().coerceIn(0, 100)
}

class SleepRegularity(
    val nights: Int, val avgBedMin: Int, val avgWakeMin: Int, val spreadMin: Int, val score: Int?
)

/** Bedtime as minutes since 18:00, so 23:30 and 00:30 stay close together across midnight. */
fun bedtimeShiftMin(bedMin: Int): Int = (((bedMin - 1080) % 1440) + 1440) % 1440

/**
 * Bedtime regularity over [dates] (date of waking, as stored in the sleep-times map): average bedtime and
 * wake time, spread (standard deviation of bedtime in minutes) and a 0-100 score when at least 4 nights exist.
 */
fun sleepRegularity(times: Map<String, Pair<Int, Int>>, dates: List<String>): SleepRegularity? {
    val rows = dates.mapNotNull { d -> times[d]?.let { d to it } }
    if (rows.isEmpty()) return null
    val beds = rows.map { bedtimeShiftMin(it.second.first).toDouble() }
    val wakes = rows.map { it.second.second.toDouble() }
    val meanBed = beds.average()
    val sd = sqrt(beds.sumOf { (it - meanBed) * (it - meanBed) } / beds.size)
    val avgBed = ((1080 + meanBed.roundToInt()) % 1440 + 1440) % 1440
    val avgWake = wakes.average().roundToInt().coerceIn(0, 1439)
    val score = if (rows.size >= 4) (100 - sd * 1.6).roundToInt().coerceIn(0, 100) else null
    return SleepRegularity(rows.size, avgBed, avgWake, sd.roundToInt(), score)
}

/** Simple correlation: training minutes per day after 7h+ sleep vs after under 7h (last 30 days). Null when data is thin. */
fun sleepTrainingInsight(
    ctx: Context, days: List<Daily>, workouts: List<Workout>, windowDays: Int = 30, goodSleepMin: Long = 420
): String? {
    val from = LocalDate.now().minusDays(windowDays.toLong()).toString()
    val training = workouts.filter { it.date >= from }
    if (training.isEmpty()) return null
    val minutes = training.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.durationMin } }
    val slept = days.filter { it.date >= from && it.sleepMin > 0 }
    val good = slept.filter { it.sleepMin >= goodSleepMin }.map { minutes[it.date] ?: 0 }
    val poor = slept.filter { it.sleepMin < goodSleepMin }.map { minutes[it.date] ?: 0 }
    if (good.size < 5 || poor.size < 3) return null
    val diff = good.average() - poor.average()
    return when {
        abs(diff) < 5 -> ctx.getString(R.string.insight_same_training)
        diff > 0 -> ctx.getString(R.string.insight_more_training, diff.roundToInt())
        else -> ctx.getString(R.string.insight_less_training, (-diff).roundToInt())
    }
}

class ReadinessPart(val label: String, val score: Int, val weight: Int, val detail: String)
class Readiness(val score: Int, val parts: List<ReadinessPart>)

/**
 * App-computed readiness (NOT a medical value): last night's sleep 40%, sleep debt 20%,
 * lowest heart rate vs. your own 14-day baseline 25%, training load of the last 2 days 15%.
 */
fun readiness(ctx: Context, days: List<Daily>, workouts: List<Workout>, sleepGoalMin: Long = 480): Readiness? {
    val goal = sleepGoalMin.coerceAtLeast(1L)
    // Accept any list order (for example an ascending database query): work newest-first like readinessHistory.
    val ordered = days.sortedByDescending { it.date }
    val last = ordered.firstOrNull { it.sleepMin > 0 } ?: return null
    val sleep = sleepScore(last, goal)
    val logged = ordered.filter { it.date <= last.date && it.sleepMin > 0 }.take(7)
    val debt = logged.sumOf { maxOf(0L, goal - it.sleepMin) }
    val debtScore = (100 - (debt / (logged.size * goal.toDouble())) / 0.25 * 100).roundToInt().coerceIn(0, 100)
    // Prefer the resting heart rate (measured at rest) over the lowest nightly value when available.
    val useResting = last.restingHr > 0L
    fun hrOf(d: Daily): Long = if (useResting) d.restingHr else d.minHr
    val hrToday = hrOf(last)
    // Only nights older than the scored night build the baseline (newer partial days must not shift it).
    val base = ordered.filter { it.date < last.date && hrOf(it) > 0L }.take(14).map { hrOf(it).toDouble() }
    val hrScore: Int
    val hrDetail: String
    if (hrToday > 0L && base.size >= 3) {
        val diff = hrToday - base.average()
        hrScore = (80 - diff * 6).roundToInt().coerceIn(20, 100)
        hrDetail = ctx.getString(R.string.insight_hr_vs_baseline, String.format(Locale.getDefault(), "%+.0f", diff))
    } else {
        hrScore = 70
        hrDetail = ctx.getString(R.string.insight_hr_no_history)
    }
    // Training load of the scored night's day and the day before (same rule as readinessHistory).
    val lastDate = runCatching { LocalDate.parse(last.date) }.getOrNull()
    val load = if (lastDate != null) workouts.filter { w ->
        val wd = runCatching { LocalDate.parse(w.date) }.getOrNull()
        wd != null && !wd.isBefore(lastDate.minusDays(1)) && !wd.isAfter(lastDate)
    }.sumOf { it.durationMin } else 0
    val loadScore = (100 - load * 0.4).roundToInt().coerceIn(30, 100)
    val parts = listOf(
        ReadinessPart(ctx.getString(R.string.insight_part_sleep), sleep, 40, scoreLabel(ctx, sleep)),
        ReadinessPart(ctx.getString(R.string.insight_part_sleep_debt), debtScore, 20, ctx.getString(R.string.insight_debt_detail, hm(debt), logged.size)),
        ReadinessPart(ctx.getString(R.string.insight_part_hr), hrScore, 25, hrDetail),
        ReadinessPart(ctx.getString(R.string.insight_part_load), loadScore, 15, ctx.getString(R.string.insight_load_detail, load))
    )
    return Readiness(parts.sumOf { it.score * it.weight } / 100, parts)
}

/**
 * Readiness score for each logged day (oldest first) using the same weights as [readiness]:
 * sleep 40 %, sleep debt 20 %, lowest heart rate vs. own baseline 25 %, training load 15 %.
 * Only days with sleep data are returned. Used for the readiness history chart.
 */
fun readinessHistory(ctx: Context, days: List<Daily>, workouts: List<Workout>, sleepGoalMin: Long = 480, maxDays: Int = 90): List<Pair<String, Int>> {
    val goal = sleepGoalMin.coerceAtLeast(1L)
    val sorted = days.filter { it.sleepMin > 0 }.sortedByDescending { it.date }
    if (sorted.isEmpty()) return emptyList()
    val out = ArrayList<Pair<String, Int>>()
    for (d in sorted.take(maxDays)) {
        val sleep = sleepScore(d, goal)
        val logged = sorted.filter { it.date <= d.date }.take(7)
        val debt = logged.sumOf { maxOf(0L, goal - it.sleepMin) }
        val debtScore = (100 - (debt / (logged.size * goal.toDouble())) / 0.25 * 100).roundToInt().coerceIn(0, 100)
        val useResting = d.restingHr > 0L
        fun hrOf(x: Daily): Long = if (useResting) x.restingHr else x.minHr
        val base = sorted.filter { it.date < d.date && hrOf(it) > 0L }.take(14).map { hrOf(it).toDouble() }
        val hrToday = hrOf(d)
        val hrScore = if (hrToday > 0L && base.size >= 3) {
            (80 - (hrToday - base.average()) * 6).roundToInt().coerceIn(20, 100)
        } else 70
        val dayDate = runCatching { LocalDate.parse(d.date) }.getOrNull()
        val load = if (dayDate != null) {
            workouts.filter { w ->
                val wd = runCatching { LocalDate.parse(w.date) }.getOrNull()
                wd != null && !wd.isBefore(dayDate.minusDays(1)) && !wd.isAfter(dayDate)
            }.sumOf { it.durationMin }
        } else 0
        val loadScore = (100 - load * 0.4).roundToInt().coerceIn(30, 100)
        val score = (sleep * 40 + debtScore * 20 + hrScore * 25 + loadScore * 15) / 100
        out += d.date to score.coerceIn(0, 100)
    }
    return out.reversed()
}
