package com.example.healthcoach.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/** One short daily check-in: energy, mood and stress, each 1..5. Stored in encrypted Tokens. */
data class WellbeingEntry(val date: String, val energy: Int, val mood: Int, val stress: Int, val ts: Long = 0L)

/** Local correlations shown after a few check-ins (no AI, no network). */
sealed class WellbeingInsight {
    /** Average sleep difference in minutes: high-energy days (4-5) minus low-energy days (1-2). */
    data class SleepEnergy(val diffMin: Int) : WellbeingInsight()
    /** Average mood difference in tenths on training days minus rest days (e.g. 5 = +0.5 points). */
    data class TrainingMood(val diffTenths: Int) : WellbeingInsight()
}

/**
 * Small, robust store for the daily check-in. Keeps the newest 400 days in the token `wellbeing_log`
 * (JSON array, part of the backup settings). Corrupt entries are skipped, never crashes.
 */
object WellbeingStore {
    const val KEY = "wellbeing_log"
    private const val MAX_DAYS = 400

    fun load(tokens: Tokens): List<WellbeingEntry> {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyList()
        val arr = runCatching { Json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        val parsed = arr.mapNotNull { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val date = o["date"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { d -> runCatching { LocalDate.parse(d) }.isSuccess } ?: return@mapNotNull null
            val e = o["energy"]?.jsonPrimitive?.intOrNull?.takeIf { it in 1..5 } ?: return@mapNotNull null
            val m = o["mood"]?.jsonPrimitive?.intOrNull?.takeIf { it in 1..5 } ?: return@mapNotNull null
            val s = o["stress"]?.jsonPrimitive?.intOrNull?.takeIf { it in 1..5 } ?: return@mapNotNull null
            WellbeingEntry(date, e, m, s, o["ts"]?.jsonPrimitive?.longOrNull ?: 0L)
        }
        // Duplicate dates (old merge/backup): keep the entry with the newest timestamp, not the first one.
        return parsed.groupBy { it.date }
            .map { (_, list) -> list.reduce { a, b -> if (b.ts >= a.ts) b else a } }
            .sortedBy { it.date }.takeLast(MAX_DAYS)
    }

    /** Stores (or replaces) the check-in of [date]; values are clamped to 1..5. Returns the new list. */
    fun save(
        tokens: Tokens, energy: Int, mood: Int, stress: Int,
        date: LocalDate = LocalDate.now(), nowMs: Long = System.currentTimeMillis()
    ): List<WellbeingEntry> {
        val entry = WellbeingEntry(date.toString(), energy.coerceIn(1, 5), mood.coerceIn(1, 5), stress.coerceIn(1, 5), nowMs)
        val next = (load(tokens).filter { it.date != entry.date } + entry).sortedBy { it.date }.takeLast(MAX_DAYS)
        write(tokens, next)
        return next
    }

    /** Removes the check-in of [date]. Returns the new list. */
    fun remove(tokens: Tokens, date: String): List<WellbeingEntry> {
        val next = load(tokens).filter { it.date != date }
        write(tokens, next)
        return next
    }

    private fun write(tokens: Tokens, list: List<WellbeingEntry>) {
        val arr = buildJsonArray {
            list.forEach { e ->
                add(buildJsonObject {
                    put("date", e.date); put("energy", e.energy); put("mood", e.mood); put("stress", e.stress); put("ts", e.ts)
                })
            }
        }
        tokens.put(KEY, arr.toString())
    }
}

/**
 * Finds at most one simple correlation from the last [days] days (needs at least 6 check-ins):
 *  - sleep vs energy: high-energy days (4-5) vs low-energy days (1-2), when both have >= 2 nights
 *    with sleep data and the difference is at least 20 minutes;
 *  - training vs mood: days with a logged workout vs days without, when both have >= 2 check-ins and
 *    the difference is at least 0.4 points.
 * Uses only association, never a claim about cause.
 */
fun wellbeingInsight(
    entries: List<WellbeingEntry>, daily: List<Daily>, workouts: List<Workout>,
    today: LocalDate, days: Int = 28
): WellbeingInsight? {
    val from = today.minusDays(days.toLong() - 1).toString()
    val to = today.toString()
    val recent = entries.filter { it.date in from..to }
    if (recent.size < 6) return null
    val sleepByDate = daily.filter { it.sleepMin > 0 && it.date in from..to }.associate { it.date to it.sleepMin }
    val high = recent.filter { it.energy >= 4 && sleepByDate.containsKey(it.date) }
    val low = recent.filter { it.energy <= 2 && sleepByDate.containsKey(it.date) }
    if (high.size >= 2 && low.size >= 2) {
        val diff = high.map { sleepByDate.getValue(it.date) }.average() - low.map { sleepByDate.getValue(it.date) }.average()
        if (abs(diff) >= 20.0) return WellbeingInsight.SleepEnergy(diff.roundToInt())
    }
    val workoutDates = workouts.filter { it.date in from..to }.map { it.date }.toSet()
    val trained = recent.filter { it.date in workoutDates }
    val rest = recent.filter { it.date !in workoutDates }
    if (trained.size >= 2 && rest.size >= 2) {
        val diff = trained.map { it.mood }.average() - rest.map { it.mood }.average()
        if (abs(diff) >= 0.4) return WellbeingInsight.TrainingMood((diff * 10).roundToInt())
    }
    return null
}
