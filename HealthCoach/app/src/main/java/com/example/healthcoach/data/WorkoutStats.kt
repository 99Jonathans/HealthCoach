package com.example.healthcoach.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class WorkoutSort { NEWEST, OLDEST, LONGEST, CALORIES, NAME }

/** All-time and current-month training summary. Pure data, no Android dependencies. */
data class WorkoutSummary(
    val totalSessions: Int,
    val totalMinutes: Int,
    val totalKcal: Int,
    val totalDistanceKm: Double,
    val thisMonthSessions: Int,
    val thisMonthMinutes: Int,
    val weekSessions: Int,
    val weekGoal: Int,
    val weekStreak: Int,
    val topName: String?
)

fun workoutSummary(workouts: List<Workout>, today: LocalDate, weekGoal: Int = 3): WorkoutSummary {
    val monthPrefix = today.toString().take(7)
    val thisWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val month = workouts.filter { it.date.startsWith(monthPrefix) }
    val current = workouts.filter { it.date >= thisWeek.toString() && it.date <= today.toString() }

    // Consecutive weeks with at least one workout, ending with this week (or last week if this week is still empty).
    val weeksWithWorkouts = workouts.mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }
        .filter { !it.isAfter(today) }
        .map { it.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
        .toSet()
    var cursor = if (thisWeek in weeksWithWorkouts) thisWeek else thisWeek.minusWeeks(1)
    var streak = 0
    while (cursor in weeksWithWorkouts) { streak++; cursor = cursor.minusWeeks(1) }

    // Grouped case-insensitively so "Push" and "push" count as the same workout name.
    val top = workouts.map { it.name.trim() }.filter { it.isNotEmpty() }
        .groupBy { it.lowercase(Locale.ROOT) }
        .map { (_, names) -> names.first() to names.size }
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase(Locale.ROOT) })
        .firstOrNull()?.first

    return WorkoutSummary(
        totalSessions = workouts.size,
        totalMinutes = workouts.sumOf { it.durationMin },
        totalKcal = workouts.sumOf { it.kcal }.toInt(),
        totalDistanceKm = workouts.sumOf { it.distanceKm },
        thisMonthSessions = month.size,
        thisMonthMinutes = month.sumOf { it.durationMin },
        weekSessions = current.size,
        weekGoal = weekGoal,
        weekStreak = streak,
        topName = top
    )
}

fun sortWorkouts(workouts: List<Workout>, sort: WorkoutSort): List<Workout> = when (sort) {
    WorkoutSort.NEWEST -> workouts.sortedWith(compareByDescending<Workout> { it.startTs }.thenByDescending { it.id })
    WorkoutSort.OLDEST -> workouts.sortedWith(compareBy<Workout> { it.startTs }.thenBy { it.id })
    WorkoutSort.LONGEST -> workouts.sortedWith(compareByDescending<Workout> { it.durationMin }.thenByDescending { it.startTs })
    WorkoutSort.CALORIES -> workouts.sortedWith(compareByDescending<Workout> { it.kcal }.thenByDescending { it.startTs })
    WorkoutSort.NAME -> workouts.sortedWith(compareBy<Workout> { it.name.lowercase(Locale.ROOT) }.thenByDescending { it.startTs })
}

/** null [source] matches every workout. */
fun workoutMatchesSource(w: Workout, source: String?): Boolean = source == null || w.source == source
