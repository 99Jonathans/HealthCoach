package com.example.healthcoach.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/** One live-workout set: weight in kg (0 = bodyweight), reps and whether it is done. */
data class LiveSet(val weightKg: Double = 0.0, val reps: Int = 0, val done: Boolean = false)

/** One exercise in a live workout with its sets. */
data class LiveExercise(val name: String, val sets: List<LiveSet> = emptyList())

/** Weight without trailing ".0" (80.0 -> "80", 82.5 -> "82.5"); 0 -> "0". */
fun formatWeight(v: Double): String {
    if (v <= 0.0) return "0"
    val r = (v * 10).roundToInt() / 10.0
    return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString()
}

/** "80x8", "82.5x6" or "x8" for bodyweight sets. */
fun formatLiveSet(s: LiveSet): String {
    val reps = s.reps.coerceAtLeast(0)
    return if (s.weightKg > 0.0) "${formatWeight(s.weightKg)}x$reps" else "x$reps"
}

/**
 * Parses a set text like "80x8", "80 x 8", "82,5x6", "x8" or "8" (reps only).
 * Returns null for blank or invalid input.
 */
fun parseLiveSet(text: String): LiveSet? {
    val t = text.trim().lowercase().replace(',', '.')
    if (t.isEmpty()) return null
    val m = Regex("""^(\d+(?:\.\d+)?)?\s*x\s*(\d{1,4})$""").matchEntire(t)
    if (m != null) {
        val w = m.groupValues[1].toDoubleOrNull() ?: 0.0
        val r = m.groupValues[2].toIntOrNull() ?: 0
        if (r <= 0) return null
        return LiveSet(w.coerceIn(0.0, 500.0), r.coerceIn(1, 1000))
    }
    val r = t.toIntOrNull() ?: return null
    return if (r > 0) LiveSet(0.0, r.coerceIn(1, 1000)) else null
}

/**
 * Turns routine lines ("Bench Press: 80x8, 80x8, 82.5x6\nPull-ups: x10") into live exercises.
 * Lines without sets keep an empty set list; unparsable set parts are skipped.
 */
fun routineToLiveExercises(items: String): List<LiveExercise> =
    items.lines().mapNotNull { line ->
        val p = line.trim()
        if (p.isEmpty()) return@mapNotNull null
        val name: String
        val sets: List<LiveSet>
        val colon = p.indexOf(':')
        if (colon in 1..60) {
            name = p.substring(0, colon).trim()
            // Split on commas that are not between two digits, so "12,5x10" stays one decimal set.
            sets = p.substring(colon + 1).split(Regex(";|(?<!\\d),|,(?!\\d)")).mapNotNull { parseLiveSet(it) }
        } else {
            name = p.take(60)
            sets = emptyList()
        }
        if (name.isEmpty()) null else LiveExercise(name, sets)
    }

/** Sets that count for an exercise: the done sets, or all sets with reps when none is marked done. */
fun liveSetsToUse(e: LiveExercise): List<LiveSet> {
    val done = e.sets.filter { it.done && it.reps > 0 }
    return if (done.isNotEmpty()) done else e.sets.filter { it.reps > 0 }
}

/**
 * Builds the workout description in the format used by the history parser:
 * "Bench Press: 80x8, 80x8; Lat Pulldown: 60x10". Exercises without valid sets are skipped.
 */
fun liveDescription(exercises: List<LiveExercise>): String =
    exercises.mapNotNull { e ->
        // ";" separates exercises and ":" separates name and sets in the stored description,
        // so neither may appear inside an exercise name.
        val name = e.name.replace(';', ',').replace(':', '\u00B7').replace('\n', ' ').trim().take(60)
        if (name.isEmpty()) return@mapNotNull null
        val sets = liveSetsToUse(e)
        if (sets.isEmpty()) null else "$name: " + sets.joinToString(", ") { formatLiveSet(it) }
    }.joinToString("; ")

/** Total volume of the counting sets (weight x reps), rounded to whole kg. */
fun liveVolume(exercises: List<LiveExercise>): Int =
    exercises.sumOf { e -> liveSetsToUse(e).sumOf { it.weightKg * it.reps } }.roundToInt()

/** Number of counting sets across all exercises. */
fun liveSetCount(exercises: List<LiveExercise>): Int = exercises.sumOf { liveSetsToUse(it).size }

/** One muscle-group entry of the built-in exercise picker. [key] maps to a localized label in the UI. */
data class ExerciseLibraryGroup(val key: String, val exercises: List<String>)

/** Curated common exercises grouped by muscle group for the live exercise picker. */
val EXERCISE_LIBRARY: List<ExerciseLibraryGroup> = listOf(
    ExerciseLibraryGroup("chest", listOf("Bench Press", "Incline Bench Press", "Dumbbell Bench Press", "Incline Dumbbell Press", "Cable Fly", "Pec Deck", "Push-up", "Dips")),
    ExerciseLibraryGroup("back", listOf("Deadlift", "Barbell Row", "Dumbbell Row", "Lat Pulldown", "Pull-up", "Chin-up", "Seated Cable Row", "Face Pull")),
    ExerciseLibraryGroup("legs", listOf("Squat", "Front Squat", "Leg Press", "Romanian Deadlift", "Leg Curl", "Leg Extension", "Walking Lunge", "Calf Raise")),
    ExerciseLibraryGroup("shoulders", listOf("Overhead Press", "Seated Dumbbell Press", "Lateral Raise", "Rear Delt Fly", "Arnold Press", "Upright Row", "Shrug")),
    ExerciseLibraryGroup("arms", listOf("Bicep Curl", "Hammer Curl", "Preacher Curl", "Triceps Pushdown", "Skull Crusher", "Overhead Triceps Extension", "Close-Grip Bench Press")),
    ExerciseLibraryGroup("core", listOf("Plank", "Side Plank", "Crunch", "Hanging Leg Raise", "Russian Twist", "Cable Crunch", "Ab Wheel")),
    ExerciseLibraryGroup("cardio", listOf("Run", "Walk", "Ride", "Rowing", "Jump Rope", "HIIT", "Stair Climber", "Swim"))
)

/** Saved state of an active live workout, so closing the app or rotating does not lose it. */
data class LiveWorkoutSnapshot(
    val name: String = "", val kcal: String = "", val restSec: Int = 90, val startMs: Long = 0L,
    val exercises: List<LiveExercise> = emptyList()
) {
    val hasContent: Boolean get() = exercises.any { e -> e.name.isNotBlank() && e.sets.any { it.reps > 0 } }
}

fun encodeLiveSnapshot(s: LiveWorkoutSnapshot): String = buildJsonObject {
    put("v", 1); put("name", s.name); put("kcal", s.kcal); put("restSec", s.restSec); put("startMs", s.startMs)
    put("exercises", buildJsonArray {
        s.exercises.forEach { e ->
            add(buildJsonObject {
                put("name", e.name)
                put("sets", buildJsonArray {
                    e.sets.forEach { st ->
                        add(buildJsonObject { put("w", st.weightKg); put("r", st.reps); put("d", st.done) })
                    }
                })
            })
        }
    })
}.toString()

fun decodeLiveSnapshot(text: String?): LiveWorkoutSnapshot? {
    if (text.isNullOrBlank()) return null
    return runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val exercises = o["exercises"]?.jsonArray?.mapNotNull { el ->
            val eo = el.jsonObject
            val en = eo["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val sets = eo["sets"]?.jsonArray?.mapNotNull { sel ->
                val so = sel.jsonObject
                val w = so["w"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val r = so["r"]?.jsonPrimitive?.intOrNull ?: 0
                LiveSet(w.coerceIn(0.0, 500.0), r.coerceIn(0, 1000), so["d"]?.jsonPrimitive?.booleanOrNull ?: false)
            }.orEmpty()
            LiveExercise(en.take(60), sets)
        }.orEmpty()
        LiveWorkoutSnapshot(
            name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            kcal = o["kcal"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            restSec = (o["restSec"]?.jsonPrimitive?.intOrNull ?: 90).coerceIn(15, 600),
            startMs = o["startMs"]?.jsonPrimitive?.longOrNull ?: 0L,
            exercises = exercises
        )
    }.getOrNull()
}

/**
 * Exercise names known from workout history, most frequent first (case-insensitive). Uses the structured
 * sets rows when present and falls back to the descriptions ("Bench Press: 80x8, 80x8").
 */
fun exerciseNamesFromHistory(workouts: List<Workout>, setsByWorkout: Map<Long, List<WorkoutSet>> = emptyMap()): List<String> {
    val counts = LinkedHashMap<String, Pair<String, Int>>()
    workouts.forEach { w ->
        exercisesFor(w, setsByWorkout[w.id].orEmpty()).forEach { ex ->
            val n = ex.name.trim().takeIf { it.isNotEmpty() } ?: return@forEach
            val k = n.lowercase()
            val prev = counts[k]
            counts[k] = (prev?.first ?: n) to ((prev?.second ?: 0) + 1)
        }
    }
    return counts.values
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase() })
        .map { it.first }
}
