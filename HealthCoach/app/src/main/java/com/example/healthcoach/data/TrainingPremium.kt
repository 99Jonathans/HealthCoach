package com.example.healthcoach.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt

/** Common rest lengths offered in the live workout and the rest timer. */
val REST_TIMER_PRESETS: List<Int> = listOf(45, 60, 90, 120, 180, 240)
const val DEFAULT_REST_SEC = 90

/** Rest state after adding [deltaSec] seconds, clamped to a sane range (0..3600). */
fun adjustedRest(totalSec: Int, remainingSec: Int, deltaSec: Int): Pair<Int, Int> {
    val remaining = (remainingSec + deltaSec).coerceIn(0, 3600)
    val total = (totalSec + deltaSec).coerceAtLeast(remaining).coerceIn(1, 3600)
    return total to remaining
}

// ---------------------------------------------------------------------------------------------
// Routine helpers (premium routine cards and starter templates)
// ---------------------------------------------------------------------------------------------

/** Exercise names of a routine in order; notes and empty routines are ignored. */
fun routineExerciseNames(items: String): List<String> = routineToLiveExercises(items).map { it.name }

/** All exercises of a routine in order, including bodyweight names without planned sets (e.g. "Plank"). */
fun routineExerciseTotal(items: String): Int = routineToLiveExercises(items).size

/** Number of working sets planned in a routine (warm-up sets do not count). */
fun routineWorkingSetCount(items: String): Int =
    routineToLiveExercises(items).sumOf { e -> e.sets.count { it.reps > 0 && !it.warmup } }

/**
 * Rough duration in minutes for a routine: about 3 minutes per working set, 1 minute per warm-up
 * set and 3 minutes per exercise, rounded up to 5 minutes and clamped to 10..180. Zero for empty.
 */
fun routineEstimatedMinutes(items: String): Int {
    val exercises = routineToLiveExercises(items)
    if (exercises.isEmpty()) return 0
    val working = exercises.sumOf { e -> e.sets.count { it.reps > 0 && !it.warmup } }
    val warmup = exercises.sumOf { e -> e.sets.count { it.reps > 0 && it.warmup } }
    // An exercise without sets still takes some time; assume three working sets for the estimate.
    val effectiveWorking = exercises.sumOf { e ->
        val w = e.sets.count { it.reps > 0 && !it.warmup }
        if (w > 0) w else 3
    }
    val minutes = exercises.size * 3 + maxOf(working, effectiveWorking) * 3 + warmup
    return (((minutes + 4) / 5) * 5).coerceIn(10, 180)
}

/** Muscle groups trained by a routine, in enum order. */
fun routineMuscleGroups(items: String): List<MuscleGroup> =
    routineToLiveExercises(items).flatMap { muscleGroupsFor(it.name) }.distinct().sortedBy { it.ordinal }

/** Most recent workout that carries the same name as [routine] (case-insensitive), or null. */
fun routineLastWorkout(routine: Routine, workouts: List<Workout>): Workout? {
    val name = routine.name.trim()
    if (name.isEmpty()) return null
    return workouts.filter { it.name.trim().equals(name, ignoreCase = true) }
        .maxWithOrNull(compareBy<Workout> { it.startTs }.thenBy { it.date }.thenBy { it.id })
}

/** One routine of a ready-made starter plan; [nameKey] maps to a localized routine name in the UI. */
data class StarterPlanRoutine(val nameKey: String, val days: Set<Int>, val items: String)

/** A ready-made weekly plan with 2 to 4 routines. */
data class StarterPlan(val id: String, val routines: List<StarterPlanRoutine>)

/**
 * Built-in starter plans that work without an AI key: Push/Pull/Legs (3 days), Upper/Lower (4 days)
 * and Full Body (2 days). All use the normal routine format and English exercise names.
 */
val STARTER_PLANS: List<StarterPlan> = listOf(
    StarterPlan(
        "ppl3", listOf(
            StarterPlanRoutine(
                "push", setOf(1),
                "Bench Press: 60x8, 60x8, 60x8\n" +
                    "Incline Dumbbell Press: 22.5x10, 22.5x10, 22.5x10\n" +
                    "Overhead Press: 35x8, 35x8, 35x8\n" +
                    "Lateral Raise: 10x12, 10x12, 10x12\n" +
                    "Triceps Pushdown: 25x12, 25x12, 25x12"
            ),
            StarterPlanRoutine(
                "pull", setOf(3),
                "Deadlift: 80x5, 80x5, 80x5\n" +
                    "Lat Pulldown: 45x10, 45x10, 45x10\n" +
                    "Seated Cable Row: 40x10, 40x10, 40x10\n" +
                    "Face Pull: 20x12, 20x12, 20x12\n" +
                    "Bicep Curl: 12.5x10, 12.5x10, 12.5x10"
            ),
            StarterPlanRoutine(
                "legs", setOf(5),
                "Squat: 60x8, 60x8, 60x8\n" +
                    "Romanian Deadlift: 60x8, 60x8, 60x8\n" +
                    "Leg Press: 100x10, 100x10, 100x10\n" +
                    "Leg Curl: 35x12, 35x12, 35x12\n" +
                    "Calf Raise: 50x12, 50x12, 50x12"
            )
        )
    ),
    StarterPlan(
        "upper_lower", listOf(
            StarterPlanRoutine(
                "upper_a", setOf(1),
                "Bench Press: 60x8, 60x8, 60x8\n" +
                    "Barbell Row: 45x10, 45x10, 45x10\n" +
                    "Overhead Press: 35x8, 35x8, 35x8\n" +
                    "Lat Pulldown: 45x10, 45x10, 45x10\n" +
                    "Bicep Curl: 12.5x10, 12.5x10, 12.5x10\n" +
                    "Triceps Pushdown: 25x12, 25x12, 25x12"
            ),
            StarterPlanRoutine(
                "lower_a", setOf(2),
                "Squat: 60x8, 60x8, 60x8\n" +
                    "Romanian Deadlift: 60x8, 60x8, 60x8\n" +
                    "Leg Press: 100x10, 100x10, 100x10\n" +
                    "Leg Curl: 35x12, 35x12, 35x12\n" +
                    "Calf Raise: 50x12, 50x12, 50x12\n" +
                    "Crunch: x15, x15, x15"
            ),
            StarterPlanRoutine(
                "upper_b", setOf(4),
                "Incline Dumbbell Press: 20x10, 20x10, 20x10\n" +
                    "Seated Cable Row: 40x10, 40x10, 40x10\n" +
                    "Seated Dumbbell Press: 14x10, 14x10, 14x10\n" +
                    "Lat Pulldown: 45x10, 45x10, 45x10\n" +
                    "Lateral Raise: 10x12, 10x12, 10x12\n" +
                    "Hammer Curl: 12.5x10, 12.5x10\n" +
                    "Skull Crusher: 20x10, 20x10"
            ),
            StarterPlanRoutine(
                "lower_b", setOf(5),
                "Deadlift: 80x5, 80x5, 80x5\n" +
                    "Leg Press: 100x10, 100x10, 100x10\n" +
                    "Leg Extension: 35x12, 35x12, 35x12\n" +
                    "Leg Curl: 35x12, 35x12, 35x12\n" +
                    "Calf Raise: 50x12, 50x12, 50x12\n" +
                    "Crunch: x15, x15, x15"
            )
        )
    ),
    StarterPlan(
        "fullbody", listOf(
            StarterPlanRoutine(
                "full_a", setOf(1),
                "Squat: 60x8, 60x8, 60x8\n" +
                    "Bench Press: 60x8, 60x8, 60x8\n" +
                    "Barbell Row: 45x10, 45x10, 45x10\n" +
                    "Overhead Press: 35x8, 35x8, 35x8\n" +
                    "Crunch: x15, x15, x15"
            ),
            StarterPlanRoutine(
                "full_b", setOf(4),
                "Deadlift: 80x5, 80x5, 80x5\n" +
                    "Incline Dumbbell Press: 20x10, 20x10, 20x10\n" +
                    "Lat Pulldown: 45x10, 45x10, 45x10\n" +
                    "Leg Press: 100x10, 100x10, 100x10\n" +
                    "Bicep Curl: 12.5x10, 12.5x10\n" +
                    "Triceps Pushdown: 25x12, 25x12"
            )
        )
    )
)

fun starterPlan(id: String): StarterPlan? = STARTER_PLANS.firstOrNull { it.id == id }

/**
 * Builds routines for [planId] with the localized names (same order as the plan routines).
 * Missing names fall back to a readable version of the template key.
 */
fun starterPlanRoutines(planId: String, names: List<String>, createdTs: Long = 0L): List<Routine> {
    val plan = starterPlan(planId) ?: return emptyList()
    return plan.routines.mapIndexed { i, r ->
        val fallback = r.nameKey.replace('_', ' ').split(' ').joinToString(" ") { part ->
            part.replaceFirstChar { c -> c.uppercase(Locale.ROOT) }
        }
        val clean = names.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() } ?: fallback
        Routine(name = clean.take(60), createdTs = createdTs + i, items = r.items)
    }
}

// ---------------------------------------------------------------------------------------------
// Training insights (progress tab)
// ---------------------------------------------------------------------------------------------

/** Estimated 1RM change of one exercise from its first to its latest weighted session. */
data class ExerciseTrend(
    val name: String,
    val sessions: Int,
    val firstE1rm: Double,
    val latestE1rm: Double,
    val bestE1rm: Double,
    val changePct: Double
)

/** Weighted exercises with at least [minSessions] sessions, largest 1RM gain first. */
fun exerciseTrends(progress: Progress, minSessions: Int = 2): List<ExerciseTrend> =
    progress.exercises.mapNotNull { h ->
        val values = h.sessions.map { it.e1rm }.filter { it > 0.0 }
        if (values.size < minSessions.coerceAtLeast(1)) return@mapNotNull null
        val first = values.first()
        val latest = values.last()
        val pct = if (first > 0.0) (latest - first) / first * 100.0 else 0.0
        ExerciseTrend(h.name, h.sessions.size, first, latest, h.bestE1rm, pct)
    }.sortedWith(compareByDescending<ExerciseTrend> { it.changePct }.thenByDescending { it.bestE1rm }.thenBy { it.name.lowercase(Locale.ROOT) })

data class TrainingInsights(
    val sessions28: Int,
    val activeDays28: Int,
    val consistencyPct: Int,
    val avgDurationMin: Int,
    val avgSetsPerSession: Double,
    val avgRpe: Double?,
    val totalSessions: Int,
    val totalWorkingSets: Int,
    val bestWeekVolumeKg: Int,
    val busiestWeekday: DayOfWeek?,
    val prCount: Int,
    val mostImproved: ExerciseTrend?,
    val topLift: ExerciseHistory?
)

/** Compact all-round analytics for the progress tab (pure, deterministic). */
fun trainingInsights(
    workouts: List<Workout>,
    setsByWorkout: Map<Long, List<WorkoutSet>> = emptyMap(),
    progress: Progress = ExerciseStats.build(workouts, setsByWorkout),
    today: LocalDate = LocalDate.now()
): TrainingInsights {
    val from = today.minusDays(27)
    val dated = workouts.mapNotNull { w ->
        runCatching { LocalDate.parse(w.date) }.getOrNull()?.takeIf { !it.isAfter(today) }?.let { it to w }
    }
    val recent = dated.filter { (d, _) -> !d.isBefore(from) }
    val activeDays = recent.map { it.first }.distinct().size
    val rpeValues = ArrayList<Double>()
    var recentSets = 0
    for ((_, w) in recent) {
        for (ex in exercisesFor(w, setsByWorkout[w.id].orEmpty())) {
            for (s in ex.sets) {
                if (s.reps > 0 && !s.warmup) {
                    recentSets++
                    s.rpe?.takeIf { isValidRpe(it) }?.let { rpeValues += it }
                }
            }
        }
    }
    val durations = recent.map { it.second.durationMin }.filter { it > 0 }
    val avgDuration = if (durations.isEmpty()) 0 else (durations.average()).roundToInt()
    val avgSets = if (recent.isEmpty()) 0.0 else recentSets.toDouble() / recent.size
    val weekVolumes = dated.groupBy { (d, _) -> d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
        .mapValues { (_, list) ->
            list.sumOf { (_, w) ->
                exercisesFor(w, setsByWorkout[w.id].orEmpty()).sumOf { e ->
                    e.sets.filter { it.reps > 0 && !it.warmup }.sumOf { it.weight * it.reps }
                }
            }.roundToInt()
        }
    val weekdayCounts = dated.groupingBy { it.first.dayOfWeek }.eachCount()
    val busiest = DayOfWeek.entries.sortedBy { it.value }
        .maxByOrNull { weekdayCounts[it] ?: 0 }?.takeIf { (weekdayCounts[it] ?: 0) > 0 }
    val working = progress.exercises.sumOf { h -> h.sessions.sumOf { s -> s.sets.count { it.reps > 0 && !it.warmup } } }
    val trends = exerciseTrends(progress)
    val mostImproved = trends.firstOrNull { it.changePct > 0.05 && it.latestE1rm > it.firstE1rm }
    val topLift = progress.exercises.filter { it.hasWeight }.maxByOrNull { it.bestE1rm }
    return TrainingInsights(
        sessions28 = recent.size,
        activeDays28 = activeDays,
        consistencyPct = (activeDays * 100.0 / 28.0).roundToInt().coerceIn(0, 100),
        avgDurationMin = avgDuration,
        avgSetsPerSession = avgSets,
        avgRpe = rpeValues.takeIf { it.isNotEmpty() }?.average(),
        totalSessions = workouts.size,
        totalWorkingSets = working,
        bestWeekVolumeKg = weekVolumes.values.maxOrNull() ?: 0,
        busiestWeekday = busiest,
        prCount = progress.exercises.sumOf { it.prDates.size },
        mostImproved = mostImproved,
        topLift = topLift
    )
}

// ---------------------------------------------------------------------------------------------
// Live workout summary and live personal records
// ---------------------------------------------------------------------------------------------

/** A personal record found in the live workout, before the session is saved. */
data class LivePr(val exercise: String, val kind: String, val weightKg: Double = 0.0, val reps: Int = 0, val volumeKg: Int = 0)

data class LiveSessionSummary(
    val minutes: Int,
    val workingSets: Int,
    val warmupSets: Int,
    val totalReps: Int,
    val volumeKg: Int,
    val exercises: List<Pair<String, Int>>,
    val muscleGroups: List<MuscleGroup>,
    val prs: List<LivePr>,
    /** weight unit shown while the workout was logged ("kg" or "lb") */
    val unit: String = "kg"
)

/**
 * Records set in the finished live workout compared with the previous history: best estimated 1RM
 * or best reps (bodyweight), or best exercise volume. Warm-up sets never count. An exercise only
 * produces a record when there was a previous best to beat.
 */
fun liveSessionPrs(exercises: List<LiveExercise>, progress: List<ExerciseHistory>): List<LivePr> {
    val out = mutableListOf<LivePr>()
    for (e in exercises) {
        val name = e.name.trim()
        if (name.isEmpty()) continue
        val working = liveSetsToUse(e).filter { it.reps > 0 && !it.warmup }
        if (working.isEmpty()) continue
        val hint = progress.firstOrNull { it.name.trim().equals(name, ignoreCase = true) } ?: continue
        val weighted = working.filter { it.weightKg > 0.0 }
        if (weighted.isNotEmpty()) {
            val best = weighted.maxByOrNull { it.weightKg * (1.0 + it.reps / 30.0) } ?: continue
            val e1rm = best.weightKg * (1.0 + best.reps / 30.0)
            if (hint.bestE1rm > 0.0 && e1rm > hint.bestE1rm + 0.01) {
                out += LivePr(name, "e1rm", best.weightKg, best.reps)
                continue
            }
        } else {
            val reps = working.maxOf { it.reps }
            if (hint.bestReps > 0 && reps > hint.bestReps) {
                out += LivePr(name, "reps", reps = reps)
                continue
            }
        }
        val volume = working.sumOf { it.weightKg * it.reps }.roundToInt()
        if (volume > 0 && hint.bestVolume > 0 && volume > hint.bestVolume) {
            out += LivePr(name, "volume", volumeKg = volume)
        }
    }
    return out
}

/** Completion summary of the current live workout, calculated before the workout is stored. */
fun liveSessionSummary(
    exercises: List<LiveExercise>,
    startMs: Long,
    endMs: Long,
    progress: List<ExerciseHistory> = emptyList()
): LiveSessionSummary {
    var working = 0
    var warmup = 0
    var reps = 0
    var volume = 0.0
    val list = mutableListOf<Pair<String, Int>>()
    val groups = LinkedHashSet<MuscleGroup>()
    for (e in exercises) {
        val name = e.name.trim()
        if (name.isEmpty()) continue
        val used = liveSetsToUse(e).filter { it.reps > 0 }
        if (used.isEmpty()) continue
        val w = used.count { !it.warmup }
        val warm = used.count { it.warmup }
        working += w
        warmup += warm
        reps += used.sumOf { it.reps }
        volume += used.filter { !it.warmup }.sumOf { it.weightKg * it.reps }
        // Warm-up-only exercises still count their warm-up sets but do not show up as "0 sets".
        if (w > 0) list += name to w
        groups += muscleGroupsFor(name)
    }
    return LiveSessionSummary(
        minutes = liveWorkoutMinutes(startMs, endMs),
        workingSets = working,
        warmupSets = warmup,
        totalReps = reps,
        volumeKg = volume.roundToInt(),
        exercises = list,
        muscleGroups = groups.sortedBy { it.ordinal },
        prs = liveSessionPrs(exercises, progress)
    )
}

/** One workout that produced records, for the "latest records" list on the progress tab. */
data class RecentPrDay(val date: String, val workoutId: Long, val exercises: List<String>)

/** Workouts with at least one record, newest first (date, then id); at most [limit] entries. */
fun recentPrDays(workouts: List<Workout>, progress: Progress, limit: Int = 5): List<RecentPrDay> {
    if (limit <= 0) return emptyList()
    val byId = workouts.associateBy { it.id }
    return progress.prByWorkout.entries.mapNotNull { (id, names) ->
        val w = byId[id] ?: return@mapNotNull null
        val clean = names.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) }
        if (clean.isEmpty()) null else RecentPrDay(w.date, id, clean)
    }.sortedWith(compareByDescending<RecentPrDay> { it.date }.thenByDescending { it.workoutId }).take(limit)
}

/** Units of working sets for one stored workout (used in history details). */
fun workoutWorkingSetCount(w: Workout, setsByWorkout: Map<Long, List<WorkoutSet>>): Int =
    exercisesFor(w, setsByWorkout[w.id].orEmpty()).sumOf { e -> e.sets.count { it.reps > 0 && !it.warmup } }

/** Average RPE of the working sets of one workout, or null when no RPE was logged. */
fun workoutAverageRpe(w: Workout, setsByWorkout: Map<Long, List<WorkoutSet>>): Double? =
    exercisesFor(w, setsByWorkout[w.id].orEmpty())
        .flatMap { it.sets }
        .filter { it.reps > 0 && !it.warmup }
        .mapNotNull { it.rpe?.takeIf { r -> isValidRpe(r) } }
        .takeIf { it.isNotEmpty() }?.average()

/** Active training days in the last [days] days ending at [today]. */
fun activeTrainingDays(workouts: List<Workout>, today: LocalDate = LocalDate.now(), days: Int = 28): Int {
    val from = today.minusDays((days.coerceAtLeast(1) - 1).toLong())
    return workouts.mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }
        .filter { !it.isAfter(today) && !it.isBefore(from) }
        .distinct().size
}

/** Days since the last workout (0 = today), or null when there is none. */
fun daysSinceLastWorkout(workouts: List<Workout>, today: LocalDate = LocalDate.now()): Int? =
    workouts.mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull()?.takeIf { d -> !d.isAfter(today) } }
        .maxOrNull()?.let { ChronoUnit.DAYS.between(it, today).toInt() }
