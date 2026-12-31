package com.example.healthcoach.data

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** One suspicious data row or day. [id] is stable and used to hide an issue. */
data class DataIssue(
    val id: String,
    val kind: String,
    val rowId: Long,
    val date: String,
    val value: Double = 0.0,
    val source: String = "manual"
)

private fun normalizedIssueName(name: String): String =
    name.trim().lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ")

private fun similarIssueName(a: String, b: String): Boolean {
    val na = normalizedIssueName(a)
    val nb = normalizedIssueName(b)
    if (na.isBlank() || nb.isBlank()) return false
    return na == nb || na.contains(nb) || nb.contains(na)
}

/**
 * Finds suspicious rows and days that could distort trends, readiness, targets and reports:
 * - weight_jump: consecutive weight rows at most 7 days apart with a change of at least 3 kg (newer row flagged),
 * - duplicate_workout: same date, similar name and start time within 10 minutes or the same duration
 *   (higher-id/newer workout flagged),
 * - zero_calorie_day: a day with at least one eaten food entry but zero total calories.
 * [hiddenIds] removes issues the user already dismissed. Pure, no database access.
 */
fun findDataIssues(
    body: List<Body>,
    workouts: List<Workout>,
    food: List<Food>,
    hiddenIds: Set<String> = emptySet()
): List<DataIssue> {
    val issues = mutableListOf<DataIssue>()
    val zone = ZoneId.systemDefault()

    // 1) Sudden weight jumps between consecutive measurements at most 7 days apart.
    val weights = body.mapNotNull { row ->
        val kg = row.weightKg
        if (kg != null && kg.isFinite() && kg > 0.0) row to kg else null
    }.sortedBy { it.first.ts }
    for (i in 1 until weights.size) {
        val (older, olderKg) = weights[i - 1]
        val (newer, newerKg) = weights[i]
        val olderDate = Instant.ofEpochMilli(older.ts).atZone(zone).toLocalDate()
        val newerDate = Instant.ofEpochMilli(newer.ts).atZone(zone).toLocalDate()
        val gapDays = ChronoUnit.DAYS.between(olderDate, newerDate)
        if (gapDays !in 0L..7L) continue
        val change = newerKg - olderKg
        if (abs(change) >= 3.0) {
            issues += DataIssue(
                id = "weight:${newer.ts}", kind = "weight_jump", rowId = newer.ts,
                date = newerDate.toString(), value = change, source = newer.source
            )
        }
    }

    // 2) Duplicate workouts on the same day (same name family and time or duration match).
    workouts.filter { it.date.isNotBlank() }.groupBy { it.date }.forEach { (date, list) ->
        val flagged = mutableSetOf<Long>()
        for (i in list.indices) {
            for (j in i + 1 until list.size) {
                val a = list[i]
                val b = list[j]
                if (!similarIssueName(a.name, b.name)) continue
                val timeClose = abs(a.startTs - b.startTs) <= 10 * 60_000L
                val durationSame = a.durationMin > 0 && a.durationMin == b.durationMin
                if (!(timeClose || durationSame)) continue
                val newer = if (b.id > a.id || (b.id == a.id && b.startTs >= a.startTs)) b else a
                if (flagged.add(newer.id)) {
                    issues += DataIssue(
                        id = "workout:${newer.id}", kind = "duplicate_workout", rowId = newer.id,
                        date = date
                    )
                }
            }
        }
    }

    // 3) Days with eaten food rows but zero calories in total.
    food.filter { !it.planned && it.date.isNotBlank() }.groupBy { it.date }.forEach { (date, list) ->
        if (list.sumOf { it.kcal } == 0.0) {
            issues += DataIssue(id = "zero:$date", kind = "zero_calorie_day", rowId = 0L, date = date)
        }
    }

    return issues
        .filter { it.id !in hiddenIds }
        .distinctBy { it.id }
        .sortedWith(compareBy<DataIssue> { it.date }.thenBy { it.kind }.thenBy { it.id })
}
