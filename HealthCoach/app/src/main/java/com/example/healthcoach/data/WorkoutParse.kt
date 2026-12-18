package com.example.healthcoach.data

data class ParsedWorkout(
    /** exercise name -> sets text ("80x8, 80x8, 82.5x6") */
    val exercises: List<Pair<String, String>>,
    val volume: Int,
    val unit: String,
    val notes: String
)

private val VOLUME = Regex("""total volume\s+(\d+)\s*(kg|lb)""", RegexOption.IGNORE_CASE)

/**
 * Reads the description written by CsvImporter ("Bench: 80x8, 80x8; Squat: 100x5; total volume 4020 kg").
 * Free-text descriptions end up in [ParsedWorkout.notes].
 */
fun parseWorkout(desc: String): ParsedWorkout {
    var volume = 0
    var unit = "kg"
    val exercises = mutableListOf<Pair<String, String>>()
    val notes = mutableListOf<String>()
    for (part in desc.split(';')) {
        val p = part.trim()
        if (p.isEmpty()) continue
        val v = VOLUME.find(p)
        when {
            v != null -> { volume = v.groupValues[1].toIntOrNull() ?: 0; unit = v.groupValues[2].lowercase() }
            ':' in p && p.substringBefore(':').length in 1..50 ->
                exercises += p.substringBefore(':').trim() to p.substringAfter(':').trim()
            else -> notes += p
        }
    }
    return ParsedWorkout(exercises, volume, unit, notes.joinToString("; "))
}
