package com.example.healthcoach.data

import kotlin.math.roundToInt

/** One exercise with its sets, independent of the storage format (text description or table rows). */
data class WorkoutExercise(val name: String, val sets: List<SetEntry>)

/** Optional suffix for RPE and warm-up marks, e.g. " @8.5 W" (parsed back by ExerciseStats.parseSets). */
fun setMetaSuffix(s: SetEntry): String =
    (s.rpe?.takeIf { isValidRpe(it) }?.let { " @${fmtW(it)}" } ?: "") + if (s.warmup) " W" else ""

/** Formats a set for text display/export: "80x8", "x8" for bodyweight, plus optional " @RPE" / " W". */
fun formatSet(s: SetEntry): String =
    (if (s.weight > 0.0) "${formatWeightForSet(s.weight, s.reps)}x${s.reps}" else "x${s.reps}") + setMetaSuffix(s)

/** Sets parsed from a workout description (legacy rows, CSV, manual notes). */
fun exercisesFromDescription(description: String): List<WorkoutExercise> =
    parseWorkout(description).exercises
        .map { (name, sets) -> WorkoutExercise(name.trim(), ExerciseStats.parseSets(sets)) }
        .filter { it.name.isNotBlank() && it.sets.isNotEmpty() }

/** Structured exercises of one workout from table rows, ordered by exercise and set index. */
fun exercisesFromRows(rows: List<WorkoutSet>): List<WorkoutExercise> =
    rows.groupBy { it.exerciseIndex }.toSortedMap().values
        .map { l ->
            val ordered = l.sortedBy { it.setIndex }
            WorkoutExercise(ordered.first().exercise, ordered.map { SetEntry(it.weightKg, it.reps, it.rpe, it.warmup) })
        }
        .filter { it.name.isNotBlank() && it.sets.any { s -> s.reps > 0 } }

/** Table rows for [workoutId] built from [exercises]. */
fun rowsFor(workoutId: Long, exercises: List<WorkoutExercise>): List<WorkoutSet> =
    exercises.filter { it.name.isNotBlank() && it.sets.isNotEmpty() }.flatMapIndexed { ei, e ->
        val name = e.name.trim().take(60)
        e.sets.mapIndexed { si, s ->
            WorkoutSet(
                workoutId = workoutId, exercise = name, exerciseIndex = ei, setIndex = si,
                weightKg = s.weight.coerceIn(0.0, 1000.0), reps = s.reps.coerceIn(0, 1000),
                rpe = s.rpe?.takeIf { it in 1.0..10.0 }, warmup = s.warmup
            )
        }
    }

/** Structured exercises for a stored workout: table rows win, description parsing is the fallback. */
fun exercisesFor(w: Workout, rows: List<WorkoutSet>): List<WorkoutExercise> =
    rows.takeIf { it.isNotEmpty() }?.let { exercisesFromRows(it) } ?: exercisesFromDescription(w.description)

/** One line per exercise in the description format ("Bench Press: 80x8, 82.5x6"), for editors and exports. */
fun exercisesToDescription(exercises: List<WorkoutExercise>): String =
    exercises.mapNotNull { e ->
        val name = e.name.trim().replace(':', '\u00B7').replace(';', ',').take(60)
        val sets = e.sets.filter { it.reps > 0 }
        if (name.isBlank() || sets.isEmpty()) null else name + ": " + sets.joinToString(", ") { formatSet(it) }
    }.joinToString("\n")

/** Volume in kg of the given exercises (working sets only, warm-up sets are skipped, rounded). */
fun exercisesVolume(exercises: List<WorkoutExercise>): Int =
    exercises.sumOf { e -> e.sets.filter { !it.warmup }.sumOf { it.weight * it.reps } }.roundToInt()

/**
 * Display model for a workout. Uses the structured rows when present, otherwise parses the description.
 * An explicit "total volume" token in the description still wins (e.g. for lb conversions in CSV imports);
 * without it, the volume comes from the structured rows so edited sets always show the right sum.
 */
fun parsedWorkout(w: Workout, rows: List<WorkoutSet>): ParsedWorkout {
    val fromText = parseWorkout(w.description)
    val exercises = exercisesFor(w, rows)
    val volume = fromText.explicitKg
        ?: if (rows.isNotEmpty()) exercisesVolume(exercises) else fromText.volume
    return ParsedWorkout(
        exercises = exercises.map { it.name to it.sets.joinToString(", ") { s -> formatSet(s) } },
        volume = volume,
        unit = "kg",
        notes = fromText.notes,
        explicitKg = fromText.explicitKg
    )
}

/** Live workout exercises as neutral exercises (only the done/filled sets that count). */
fun liveToExercises(exercises: List<LiveExercise>): List<WorkoutExercise> =
    exercises.mapNotNull { e ->
        val name = e.name.replace(';', ',').replace(':', '\u00B7').replace('\n', ' ').trim().take(60)
        val sets = liveSetsToUse(e).filter { it.reps > 0 }.map { SetEntry(it.weightKg, it.reps, it.rpe, it.warmup) }
        if (name.isBlank() || sets.isEmpty()) null else WorkoutExercise(name, sets)
    }

/**
 * One-time backfill: parses workout descriptions of rows that have no structured sets yet
 * (workouts created before the workout_set table existed, e.g. after restoring an old backup).
 */
object WorkoutSetBackfill {
    const val KEY = "sets_backfill_v1"

    suspend fun ensure(ctx: android.content.Context, force: Boolean = false): Int {
        val tokens = Tokens(ctx)
        if (!force && tokens.long(KEY) == 1L) return 0
        val dao = AppDb.get(ctx).dao()
        val have = dao.allSets().groupBy { it.workoutId }
        var added = 0
        for (w in dao.allWorkoutsList()) {
            if (have[w.id]?.isNotEmpty() == true) continue
            val rows = rowsFor(w.id, exercisesFromDescription(w.description))
            if (rows.isNotEmpty()) {
                dao.upsertSets(rows)
                added += rows.size
            }
        }
        tokens.put(KEY, 1L)
        return added
    }
}
