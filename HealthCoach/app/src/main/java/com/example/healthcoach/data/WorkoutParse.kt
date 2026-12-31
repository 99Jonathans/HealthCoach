package com.example.healthcoach.data

import java.util.Locale
import kotlin.math.roundToInt

data class ParsedWorkout(
    /** exercise name -> sets text ("80x8, 80x8, 82.5x6") */
    val exercises: List<Pair<String, String>>,
    /** volume in kg (explicit "total volume" wins, otherwise derived from the sets) */
    val volume: Int,
    val unit: String,
    val notes: String,
    /** volume from an explicit "total volume ... kg/lb" token in kg, or null when derived/none. */
    val explicitKg: Int? = null
)

private val VOLUME = Regex("""total volume\s+(\d+(?:[.,]\d+)?)\s*(kg|lb)""", RegexOption.IGNORE_CASE)

/**
 * Reads workout descriptions ("Bench Press: 80x8, 80x8; Squat: 100x5; total volume 4020 kg") and
 * free-text notes. Parts are separated by ";" or a newline. A part counts as an exercise only when
 * the name (1..60 chars before the first ":") is followed by at least one valid set entry, so
 * free text like "Felt: good" stays a note. Volume is always returned in kg: an explicit
 * "total volume" wins; otherwise it is derived from the sets (lb is converted to kg).
 */
fun parseWorkout(desc: String): ParsedWorkout {
    var explicitVolume = 0
    var explicitUnit: String? = null
    val exercises = mutableListOf<Pair<String, String>>()
    val notes = mutableListOf<String>()
    for (part in desc.split(';', '\n')) {
        val p = part.trim()
        if (p.isEmpty()) continue
        val v = VOLUME.find(p)
        if (v != null) {
            explicitVolume = v.groupValues[1].replace(',', '.').toDoubleOrNull()?.roundToInt() ?: 0
            explicitUnit = v.groupValues[2].lowercase(Locale.ROOT)
            continue
        }
        val colon = p.indexOf(':')
        val name = if (colon in 1..60) p.substring(0, colon).trim() else ""
        val sets = if (name.isNotEmpty()) p.substring(colon + 1).trim() else ""
        if (name.isNotEmpty() && sets.isNotEmpty() && ExerciseStats.parseSets(sets).isNotEmpty()) {
            exercises += name to sets
        } else {
            notes += p
        }
    }
    var volume = if (explicitUnit == "lb") (explicitVolume * 0.45359237).roundToInt() else explicitVolume
    if (volume <= 0 && exercises.isNotEmpty()) {
        // Live, manual and AI workouts do not write an explicit volume token: derive it from the sets.
        volume = exercises.sumOf { (_, sets) ->
            ExerciseStats.parseSets(sets).filter { !it.warmup }.sumOf { it.weight * it.reps }
        }.roundToInt()
    }
    return ParsedWorkout(exercises, volume, "kg", notes.joinToString("; "), explicitKg = volume.takeIf { explicitUnit != null && volume > 0 })
}

/**
 * Notes prefill for the manual workout editor. Without exercises a "total volume ... kg" line is
 * kept as note text so editing a volume-only workout never loses its volume.
 */
fun editNotesFromDescription(description: String): String {
    val p = parseWorkout(description)
    if (p.exercises.isNotEmpty()) return p.notes
    val volumeLine = description.split(';', '\n').map { it.trim() }
        .firstOrNull { it.isNotEmpty() && VOLUME.containsMatchIn(it) }
    return listOfNotNull(p.notes.takeIf { it.isNotBlank() }, volumeLine).joinToString("; ")
}
