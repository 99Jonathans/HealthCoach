package com.example.healthcoach.data

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/** Goal label for fasts: full hours as "16", goals with minutes as "14:30". */
fun fastGoalText(goalMin: Int): String =
    if (goalMin > 0 && goalMin % 60 == 0) (goalMin / 60).toString()
    else String.format(Locale.ROOT, "%d:%02d", goalMin / 60, goalMin % 60)

/** Statistics for completed fasts that ended within the last [windowDays] days. */
data class FastStats(
    val completed: Int,
    val avgMin: Int,
    val longestMin: Int,
    val goalHits: Int,
    val windowDays: Int
)

/**
 * Parses a typed date ("2026-12-27", "27.12.2026" or "27.12.26") and time ("20:00", "8:30") into
 * epoch milliseconds. Returns null for invalid input instead of throwing.
 */
fun parseFastDateTime(dateText: String, timeText: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
    val rawDate = dateText.trim()
    val date = runCatching { LocalDate.parse(rawDate) }.getOrNull() ?: run {
        val m = Regex("""^(\d{1,2})\.(\d{1,2})\.(\d{2}|\d{4})$""").matchEntire(rawDate) ?: return null
        val day = m.groupValues[1].toInt()
        val month = m.groupValues[2].toInt()
        val y = m.groupValues[3].toInt().let { if (it < 100) 2000 + it else it }
        runCatching { LocalDate.of(y, month, day) }.getOrNull() ?: return null
    }
    val m = Regex("""^(\d{1,2})[:.](\d{2})$""").matchEntire(timeText.trim()) ?: return null
    val h = m.groupValues[1].toInt()
    val min = m.groupValues[2].toInt()
    if (h !in 0..23 || min !in 0..59) return null
    return date.atTime(LocalTime.of(h, min)).atZone(zone).toInstant().toEpochMilli()
}

fun fastStats(fasts: List<Fast>, nowMs: Long, days: Int = 30): FastStats {
    val from = nowMs - days * 24L * 60 * 60 * 1000
    val done = fasts.filter { f ->
        val end = f.endTs ?: return@filter false
        end >= from && end <= nowMs && end > f.startTs
    }
    if (done.isEmpty()) return FastStats(0, 0, 0, 0, days)
    val durations = done.map { ((it.endTs!! - it.startTs) / 60000).toInt() }
    return FastStats(
        completed = done.size,
        avgMin = durations.average().roundToInt(),
        longestMin = durations.max(),
        goalHits = done.count { f -> ((f.endTs!! - f.startTs) / 60000) >= f.goalMin },
        windowDays = days
    )
}
