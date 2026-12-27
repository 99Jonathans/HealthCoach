package com.example.healthcoach.data

import android.content.Context
import com.example.healthcoach.R
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.roundToInt

fun fmtW(w: Double) = if (w % 1.0 == 0.0) w.toInt().toString() else "%.1f".format(w)

data class SetEntry(
    val weight: Double, val reps: Int,
    /** optional RPE of this set (1.0..10.0, 0.5 steps), null when not logged */
    val rpe: Double? = null,
    /** warm-up sets are stored and shown but never count for volume, PRs or muscle balance */
    val warmup: Boolean = false
) {
    /** Epley estimated one-rep max (0 for bodyweight / unknown weight / warm-up). */
    val e1rm: Double get() = if (warmup || weight <= 0.0) 0.0 else if (reps <= 1) weight else weight * (1 + reps / 30.0)
}

class Session(val date: String, val workoutName: String, val sets: List<SetEntry>) {
    val e1rm: Double get() = sets.filter { !it.warmup }.maxOfOrNull { it.e1rm } ?: 0.0
    /** Total volume of the session in kg (sum of weight x reps of working sets, rounded). */
    val volume: Int get() = sets.filter { !it.warmup }.sumOf { it.weight * it.reps }.roundToInt()
    /** Best set by reps (used for bodyweight exercises; warm-up sets do not count). */
    val bestReps: Int get() = sets.filter { !it.warmup }.maxOfOrNull { it.reps } ?: 0
    fun text(ctx: Context): String = sets.joinToString(", ") {
        if (it.weight > 0) "${fmtW(it.weight)}x${it.reps}" else ctx.getString(R.string.ex_reps, it.reps)
    }
}

class ExerciseHistory(
    val name: String, val sessions: List<Session>, val bestE1rm: Double, val bestWeight: Double, val prDates: Set<String>,
    /** best session volume (sum of weight x reps), 0 when only bodyweight */
    val bestVolume: Int = 0,
    /** best set reps (bodyweight exercises), 0 when no bodyweight sets exist */
    val bestReps: Int = 0
) {
    val last: Session get() = sessions.last()
    /** True when this exercise has been trained with added weight at least once. */
    val hasWeight: Boolean get() = bestE1rm > 0.0 || bestWeight > 0.0
}

class Progress(val exercises: List<ExerciseHistory>, val prByWorkout: Map<Long, List<String>>)

/** Derives "last time", PRs and progression hints from workout descriptions ("Bench Press: 80x8, 80x8; ..."). */
object ExerciseStats {
    // One token per set: "80x8", "82,5 x 6", "80 kg x 8", "80lb x 8", "x10" (bodyweight), "10 reps" (bodyweight).
    // Reps 1..1000. An optional unit between weight and "x" is accepted; lb is converted to kg.
    private val TOKEN = Regex(
        """(?<![A-Za-z])(?:(\d+(?:[.,]\d+)?)?\s*(kg|lb)?\s*[x×]\s*(\d{1,4})|(\d{1,4})\s*reps?)(?!\d)""",
        RegexOption.IGNORE_CASE
    )

    fun parseSets(text: String): List<SetEntry> = TOKEN.findAll(text).flatMap { m ->
        if (m.groupValues[4].isNotEmpty()) {
            val r = m.groupValues[4].toIntOrNull() ?: return@flatMap emptyList()
            return@flatMap if (r in 1..1000) listOf(SetEntry(0.0, r)) else emptyList()
        }
        val r = m.groupValues[3].toIntOrNull() ?: return@flatMap emptyList()
        if (r !in 1..1000) return@flatMap emptyList()
        val rawW = m.groupValues[1]
        val unit = m.groupValues[2].lowercase()
        val raw = rawW.replace(',', '.').toDoubleOrNull() ?: 0.0
        if (raw < 0.0 || raw > 1000.0) return@flatMap emptyList()
        // "3x10" / "4x12" without a preceding weight name sets x reps, not 3 kg x 10.
        val isWhole = rawW.isNotEmpty() && !rawW.contains('.') && !rawW.contains(',')
        if (unit.isEmpty() && isWhole && raw <= 9.0 && r in 5..30 && raw < r) {
            return@flatMap List(raw.toInt()) { SetEntry(0.0, r) }
        }
        val w = if (unit == "lb") raw * 0.45359237 else raw
        if (w > 1000.0) emptyList() else listOf(SetEntry(w, r))
    }.toList()

    /**
     * Builds "last time", PRs and progression hints. Uses the structured [setsByWorkout] rows when
     * provided and falls back to parsing the description text (legacy rows, imports).
     */
    fun build(workouts: List<Workout>, setsByWorkout: Map<Long, List<WorkoutSet>> = emptyMap()): Progress {
        val byKey = LinkedHashMap<String, MutableList<Session>>()
        val names = HashMap<String, String>()
        val prs = HashMap<String, MutableSet<String>>()
        val prByWorkout = HashMap<Long, MutableList<String>>()
        val best = HashMap<String, Double>()
        val bestW = HashMap<String, Double>()
        val bestVol = HashMap<String, Int>()
        val bestReps = HashMap<String, Int>()
        // Deterministic order: start time, then date and id.
        val ordered = workouts.sortedWith(compareBy<Workout> { it.startTs }.thenBy { it.date }.thenBy { it.id })
        for (w in ordered) {
            val seen = LinkedHashMap<String, MutableList<SetEntry>>()
            for (ex in exercisesFor(w, setsByWorkout[w.id].orEmpty())) {
                val key = ex.name.trim().lowercase()
                if (key.isEmpty()) continue
                // Warm-up sets stay visible in the session but never produce PRs, 1RM or volume.
                val working = ex.sets.filter { !it.warmup && it.reps > 0 }
                if (working.isEmpty()) continue
                names[key] = ex.name.trim()
                seen.getOrPut(key) { mutableListOf() }.addAll(ex.sets)
            }
            for ((key, sets) in seen) {
                if (sets.isEmpty()) continue
                val s = Session(w.date, w.name, sets)
                byKey.getOrPut(key) { mutableListOf() }.add(s)
                val vol = sets.filter { !it.warmup }.sumOf { it.weight * it.reps }.roundToInt()
                if (vol > (bestVol[key] ?: 0)) bestVol[key] = vol
                if (s.e1rm > 0) {
                    val prev = best[key]
                    if (prev != null && s.e1rm > prev + 0.01) {
                        prs.getOrPut(key) { mutableSetOf() }.add(w.date)
                        prByWorkout.getOrPut(w.id) { mutableListOf() }.add(names[key] ?: key)
                    }
                    best[key] = max(prev ?: 0.0, s.e1rm)
                    bestW[key] = max(bestW[key] ?: 0.0, sets.maxOf { it.weight })
                } else {
                    // Bodyweight exercise (e.g. "Pull-ups: x10, x8"): PR = most reps in one working set.
                    val reps = sets.filter { !it.warmup }.maxOfOrNull { it.reps } ?: 0
                    if (reps <= 0) continue
                    val prev = bestReps[key]
                    if (prev != null && reps > prev) {
                        prs.getOrPut(key) { mutableSetOf() }.add(w.date)
                        prByWorkout.getOrPut(w.id) { mutableListOf() }.add(names[key] ?: key)
                    }
                    bestReps[key] = max(prev ?: 0, reps)
                }
            }
        }
        val list = byKey.map { (k, v) ->
            ExerciseHistory(
                names[k] ?: k, v, best[k] ?: 0.0, bestW[k] ?: 0.0, prs[k] ?: emptySet(),
                bestVolume = bestVol[k] ?: 0, bestReps = bestReps[k] ?: 0
            )
        }.sortedWith(compareByDescending<ExerciseHistory> { it.last.date }.thenBy { it.name.lowercase() })
        return Progress(list, prByWorkout)
    }

    private fun roundTo(x: Double) = (x / 1.25).roundToInt() * 1.25

    /** Simple progressive-overload hint from the last session (weight / reps / RPE). */
    fun suggest(ctx: Context, h: ExerciseHistory, unit: String = "kg", today: String = LocalDate.now().toString()): String {
        val s = h.last
        val workingSets = s.sets.filter { !it.warmup }
        val top = workingSets.maxOfOrNull { it.weight } ?: 0.0
        val gap = runCatching { ChronoUnit.DAYS.between(LocalDate.parse(s.date), LocalDate.parse(today)) }.getOrDefault(0L)
        if (top <= 0.0) {
            val reps = workingSets.maxOfOrNull { it.reps } ?: 0
            return ctx.getString(R.string.ex_suggest_reps_only, reps)
        }
        if (h.sessions.size >= 3) {
            val e = h.sessions.takeLast(3).map { it.e1rm }
            if (e[0] > e[1] && e[1] > e[2])
                return ctx.getString(R.string.ex_suggest_deload, fmtW(roundTo(top * 0.9)), unit)
        }
        if (gap >= 14) return ctx.getString(R.string.ex_suggest_gap, gap.toInt(), fmtW(roundTo(top * 0.9)), unit)
        val minReps = workingSets.filter { it.weight == top }.minOfOrNull { it.reps } ?: 0
        return if (minReps >= 10) {
            val inc = max(1.25, roundTo(top * 0.025))
            ctx.getString(R.string.ex_suggest_increase, minReps, fmtW(top + inc), unit)
        } else {
            ctx.getString(R.string.ex_suggest_keep, fmtW(top), unit, minReps + 1)
        }
    }
}
