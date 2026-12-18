package com.example.healthcoach.ui

import com.example.healthcoach.data.Daily
import com.example.healthcoach.data.Workout
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

class SleepPart(val label: String, val points: Int, val max: Int)

/** The three components of the sleep score (duration 55, restorative share 30, efficiency 15). */
fun sleepParts(d: Daily): List<SleepPart> {
    if (d.sleepMin <= 0) return listOf(SleepPart("Duration", 0, 55), SleepPart("Restorative (deep + REM)", 0, 30), SleepPart("Efficiency", 0, 15))
    val duration = minOf(d.sleepMin / 480f, 1f) * 55f
    val restorative = if (d.deepMin + d.remMin > 0) minOf((d.deepMin + d.remMin) / d.sleepMin.toFloat() / 0.40f, 1f) * 30f else 15f
    val total = (d.sleepMin + d.awakeMin).toFloat().coerceAtLeast(1f)
    val efficiency = minOf(d.sleepMin / total / 0.90f, 1f) * 15f
    return listOf(
        SleepPart("Duration", duration.roundToInt(), 55),
        SleepPart("Restorative (deep + REM)", restorative.roundToInt(), 30),
        SleepPart("Efficiency", efficiency.roundToInt(), 15)
    )
}

/** Shortfall versus 8 h over the last [nights] logged nights ([days] newest first), in minutes. */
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

/** Simple correlation: training minutes per day after 7h+ sleep vs after under 7h (last 30 days). Null when data is thin. */
fun sleepTrainingInsight(days: List<Daily>, workouts: List<Workout>, windowDays: Int = 30): String? {
    val from = LocalDate.now().minusDays(windowDays.toLong()).toString()
    val training = workouts.filter { it.date >= from }
    if (training.isEmpty()) return null
    val minutes = training.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.durationMin } }
    val slept = days.filter { it.date >= from && it.sleepMin > 0 }
    val good = slept.filter { it.sleepMin >= 420 }.map { minutes[it.date] ?: 0 }
    val poor = slept.filter { it.sleepMin < 420 }.map { minutes[it.date] ?: 0 }
    if (good.size < 5 || poor.size < 3) return null
    val diff = good.average() - poor.average()
    return when {
        abs(diff) < 5 -> "Your training time is about the same after short and long sleep nights."
        diff > 0 -> "After 7 h+ sleep you train about ${diff.roundToInt()} min more per day than after short sleep."
        else -> "After short sleep you train about ${(-diff).roundToInt()} min more per day \u2014 watch recovery."
    }
}

class ReadinessPart(val label: String, val score: Int, val weight: Int, val detail: String)
class Readiness(val score: Int, val parts: List<ReadinessPart>)

/**
 * App-computed readiness (NOT a medical value): last night's sleep 40%, sleep debt 20%,
 * lowest heart rate vs. your own 14-day baseline 25%, training load of the last 2 days 15%.
 */
fun readiness(days: List<Daily>, workouts: List<Workout>): Readiness? {
    val last = days.firstOrNull { it.sleepMin > 0 } ?: return null
    val sleep = sleepScore(last)
    val logged = days.filter { it.sleepMin > 0 }.take(7)
    val debt = sleepDebtMin(days)
    val debtScore = (100 - (debt / (logged.size * 480.0)) / 0.25 * 100).roundToInt().coerceIn(0, 100)
    val base = days.filter { it.date != last.date && it.minHr > 0 }.take(14).map { it.minHr.toDouble() }
    val hrScore: Int
    val hrDetail: String
    if (last.minHr > 0 && base.size >= 3) {
        val diff = last.minHr - base.average()
        hrScore = (80 - diff * 6).roundToInt().coerceIn(20, 100)
        hrDetail = "%+.0f bpm vs your baseline".format(diff)
    } else {
        hrScore = 70
        hrDetail = "not enough heart-rate history yet"
    }
    val since = LocalDate.now().minusDays(1).toString()
    val load = workouts.filter { it.date >= since }.sumOf { it.durationMin }
    val loadScore = (100 - load * 0.4).roundToInt().coerceIn(30, 100)
    val parts = listOf(
        ReadinessPart("Sleep", sleep, 40, scoreLabel(sleep)),
        ReadinessPart("Sleep debt", debtScore, 20, "${hm(debt)} short over ${logged.size} nights"),
        ReadinessPart("Heart rate", hrScore, 25, hrDetail),
        ReadinessPart("Training load", loadScore, 15, "$load min in the last 2 days")
    )
    return Readiness(parts.sumOf { it.score * it.weight } / 100, parts)
}
