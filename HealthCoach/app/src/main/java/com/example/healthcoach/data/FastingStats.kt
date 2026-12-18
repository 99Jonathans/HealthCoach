package com.example.healthcoach.data

import kotlin.math.roundToInt

/** Statistics for completed fasts that ended within the last [windowDays] days. */
data class FastStats(
    val completed: Int,
    val avgMin: Int,
    val longestMin: Int,
    val goalHits: Int,
    val windowDays: Int
)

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
