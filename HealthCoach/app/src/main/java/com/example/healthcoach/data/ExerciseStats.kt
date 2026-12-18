package com.example.healthcoach.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.roundToInt

fun fmtW(w: Double) = if (w % 1.0 == 0.0) w.toInt().toString() else "%.1f".format(w)

class SetEntry(val weight: Double, val reps: Int) {
    /** Epley estimated one-rep max (0 for bodyweight / unknown weight). */
    val e1rm: Double get() = if (weight <= 0.0) 0.0 else if (reps <= 1) weight else weight * (1 + reps / 30.0)
}

class Session(val date: String, val workoutName: String, val sets: List<SetEntry>) {
    val e1rm: Double get() = sets.maxOfOrNull { it.e1rm } ?: 0.0
    val text: String get() = sets.joinToString(", ") { if (it.weight > 0) "${fmtW(it.weight)}x${it.reps}" else "${it.reps} reps" }
}

class ExerciseHistory(
    val name: String, val sessions: List<Session>, val bestE1rm: Double, val bestWeight: Double, val prDates: Set<String>,
    /** best session volume (sum of weight x reps), 0 when only bodyweight */
    val bestVolume: Int = 0
) {
    val last: Session get() = sessions.last()
}

class Progress(val exercises: List<ExerciseHistory>, val prByWorkout: Map<Long, List<String>>)

/** Derives "last time", PRs and progression hints from workout descriptions ("Bench Press: 80x8, 80x8; ..."). */
object ExerciseStats {
    private val SET = Regex("""(\d+(?:[.,]\d+)?)\s*[x\u00D7]\s*(\d+)""")
    private val REPS = Regex("""(\d+)\s*reps?""", RegexOption.IGNORE_CASE)

    fun parseSets(text: String): List<SetEntry> {
        val sets = SET.findAll(text).mapNotNull { m ->
            val w = m.groupValues[1].replace(',', '.').toDoubleOrNull()
            val r = m.groupValues[2].toIntOrNull()
            if (w != null && r != null && r in 1..100) SetEntry(w, r) else null
        }.toList()
        if (sets.isNotEmpty()) return sets
        return REPS.findAll(text).mapNotNull { m -> m.groupValues[1].toIntOrNull()?.let { SetEntry(0.0, it) } }.toList()
    }

    fun build(workouts: List<Workout>): Progress {
        val byKey = LinkedHashMap<String, MutableList<Session>>()
        val names = HashMap<String, String>()
        val prs = HashMap<String, MutableSet<String>>()
        val prByWorkout = HashMap<Long, MutableList<String>>()
        val best = HashMap<String, Double>()
        val bestW = HashMap<String, Double>()
        val bestVol = HashMap<String, Int>()
        for (w in workouts.sortedBy { it.startTs }) {
            val seen = LinkedHashMap<String, MutableList<SetEntry>>()
            for ((name, sets) in parseWorkout(w.description).exercises) {
                val key = name.trim().lowercase()
                if (key.isEmpty()) continue
                names[key] = name.trim()
                seen.getOrPut(key) { mutableListOf() }.addAll(parseSets(sets))
            }
            for ((key, sets) in seen) {
                if (sets.isEmpty()) continue
                val s = Session(w.date, w.name, sets)
                byKey.getOrPut(key) { mutableListOf() }.add(s)
                val vol = sets.sumOf { (it.weight * it.reps).toInt() }
                if (vol > (bestVol[key] ?: 0)) bestVol[key] = vol
                if (s.e1rm > 0) {
                    val prev = best[key]
                    if (prev != null && s.e1rm > prev + 0.01) {
                        prs.getOrPut(key) { mutableSetOf() }.add(w.date)
                        prByWorkout.getOrPut(w.id) { mutableListOf() }.add(names[key] ?: key)
                    }
                    best[key] = max(prev ?: 0.0, s.e1rm)
                    bestW[key] = max(bestW[key] ?: 0.0, sets.maxOf { it.weight })
                }
            }
        }
        val list = byKey.map { (k, v) ->
            ExerciseHistory(names[k] ?: k, v, best[k] ?: 0.0, bestW[k] ?: 0.0, prs[k] ?: emptySet(), bestVol[k] ?: 0)
        }.sortedByDescending { it.last.date }
        return Progress(list, prByWorkout)
    }

    private fun roundTo(x: Double) = (x / 1.25).roundToInt() * 1.25

    /** Simple progressive-overload hint from the last session (weight / reps / RPE). */
    fun suggest(h: ExerciseHistory, unit: String = "kg", today: String = LocalDate.now().toString()): String {
        val s = h.last
        val top = s.sets.maxOfOrNull { it.weight } ?: 0.0
        val gap = runCatching { ChronoUnit.DAYS.between(LocalDate.parse(s.date), LocalDate.parse(today)) }.getOrDefault(0L)
        if (top <= 0.0) {
            val reps = s.sets.maxOfOrNull { it.reps } ?: 0
            return "Best set last time: $reps reps \u2014 add 1\u20132 reps per set at RPE 8."
        }
        if (h.sessions.size >= 3) {
            val e = h.sessions.takeLast(3).map { it.e1rm }
            if (e[0] > e[1] && e[1] > e[2])
                return "Estimated 1RM fell 3 sessions in a row \u2014 deload to ${fmtW(roundTo(top * 0.9))} $unit x 8 (RPE 6\u20137) and check sleep."
        }
        if (gap >= 14) return "$gap days since last time \u2014 restart ~10% lighter: ${fmtW(roundTo(top * 0.9))} $unit x 8 (RPE 7)."
        val minReps = s.sets.filter { it.weight == top }.minOf { it.reps }
        return if (minReps >= 10) {
            val inc = max(1.25, roundTo(top * 0.025))
            "All sets hit $minReps reps \u2014 go up to ${fmtW(top + inc)} $unit and aim for 3x8 at RPE 8."
        } else {
            "Keep ${fmtW(top)} $unit and add a rep per set (target ${minReps + 1}+), RPE 8 \u2014 stop 1\u20132 reps before failure."
        }
    }
}
