package com.example.healthcoach.data

import android.content.Context
import com.example.healthcoach.R
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

fun fmtW(w: Double) = if (w % 1.0 == 0.0) w.toInt().toString() else "%.1f".format(w)

/** Estimated one-rep max formulas offered in the exercise dialog. */
enum class OneRmFormula { EPLEY, BRZYCKI }

fun oneRepMax(weightKg: Double, reps: Int, formula: OneRmFormula = OneRmFormula.EPLEY): Double {
    if (weightKg <= 0.0 || reps <= 0) return 0.0
    if (reps == 1) return weightKg
    return when (formula) {
        OneRmFormula.EPLEY -> weightKg * (1.0 + reps / 30.0)
        OneRmFormula.BRZYCKI -> if (reps >= 37) 0.0 else weightKg * 36.0 / (37.0 - reps)
    }
}

/** True for valid RPE values: 1.0 to 10.0 in 0.5 steps. */
fun isValidRpe(v: Double): Boolean =
    v in 1.0..10.0 && kotlin.math.abs(v * 2.0 - kotlin.math.round(v * 2.0)) < 1e-6

/** Parses an RPE text (decimal comma or dot); returns null for values outside 1..10 or not in 0.5 steps. */
fun parseRpe(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { isValidRpe(it) }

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
        if (it.weight > 0) formatSet(it) else ctx.getString(R.string.ex_reps, it.reps) + setMetaSuffix(it)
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
    // Reps 1..1000. Optional unit between weight and "x" (lb is converted to kg), optional "@RPE 8.5" and
    // optional warm-up marker "W" (also exported/imported by LiftOff/Hevy/Strong CSV): "60x8 @8 W".
    private val WEIGHT_REPS = Regex(
        """(?<![A-Za-z])(?:(\d+(?:[.,]\d+)?)?\s*(kg|lb)?\s*[x×]\s*(\d{1,4})|(\d{1,4})\s*reps?)(?:\s*@\s*(\d{1,2}(?:[.,]\d+)?))?(?:\s*(w|warmup|warm)(?![A-Za-z]))?(?!\d)""",
        RegexOption.IGNORE_CASE
    )

    fun parseSets(text: String): List<SetEntry> = WEIGHT_REPS.findAll(text).flatMap { m ->
        val rpe = m.groupValues[5].takeIf { it.isNotEmpty() }?.let { parseRpe(it) }
        val warmup = m.groupValues[6].isNotEmpty()
        if (m.groupValues[4].isNotEmpty()) {
            val r = m.groupValues[4].toIntOrNull() ?: return@flatMap emptyList()
            return@flatMap if (r in 1..1000) listOf(SetEntry(0.0, r, rpe, warmup)) else emptyList()
        }
        val r = m.groupValues[3].toIntOrNull() ?: return@flatMap emptyList()
        if (r !in 1..1000) return@flatMap emptyList()
        val rawW = m.groupValues[1]
        val unit = m.groupValues[2].lowercase(Locale.ROOT)
        val raw = rawW.replace(',', '.').toDoubleOrNull() ?: 0.0
        if (raw < 0.0 || raw > 1000.0) return@flatMap emptyList()
        // "3x10" / "4x12" without a preceding weight name sets x reps, not 3 kg x 10.
        val isWhole = rawW.isNotEmpty() && !rawW.contains('.') && !rawW.contains(',')
        if (unit.isEmpty() && isWhole && raw <= 9.0 && r in 5..30 && raw < r) {
            return@flatMap List(raw.toInt()) { SetEntry(0.0, r, rpe, warmup) }
        }
        val w = if (unit == "lb") raw * 0.45359237 else raw
        if (w > 1000.0) emptyList() else listOf(SetEntry(w, r, rpe, warmup))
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
                val key = ex.name.trim().lowercase(Locale.ROOT)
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
                val working = sets.filter { !it.warmup && it.reps > 0 }
                val vol = working.sumOf { it.weight * it.reps }.roundToInt()
                if (vol > (bestVol[key] ?: 0)) bestVol[key] = vol
                // Best reps per working set (also for weighted exercises, used by bodyweight goals).
                val reps = working.maxOfOrNull { it.reps } ?: 0
                if (s.e1rm > 0) {
                    val prev = best[key]
                    if (prev != null && s.e1rm > prev + 0.01) {
                        prs.getOrPut(key) { mutableSetOf() }.add(w.date)
                        prByWorkout.getOrPut(w.id) { mutableListOf() }.add(names[key] ?: key)
                    }
                    best[key] = max(prev ?: 0.0, s.e1rm)
                    // Warm-up sets never count as a best weight.
                    val heavy = working.filter { it.weight > 0.0 }.maxOfOrNull { it.weight } ?: 0.0
                    bestW[key] = max(bestW[key] ?: 0.0, heavy)
                    if (reps > 0) bestReps[key] = max(bestReps[key] ?: 0, reps)
                } else {
                    // Bodyweight exercise (e.g. "Pull-ups: x10, x8"): PR = most reps in one working set.
                    if (reps <= 0) continue
                    val prev = bestReps[key]
                    if (prev != null && prev > 0 && reps > prev) {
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
        }.sortedWith(compareByDescending<ExerciseHistory> { it.last.date }.thenBy { it.name.lowercase(Locale.ROOT) })
        return Progress(list, prByWorkout)
    }

    private fun roundTo(x: Double) = (x / 1.25).roundToInt() * 1.25

    private const val LB_PER_KG = 2.20462262
    private fun inUnit(kg: Double, unit: String): Double = if (unit == "lb") kg * LB_PER_KG else kg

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
                return ctx.getString(R.string.ex_suggest_deload, fmtW(roundTo(inUnit(top * 0.9, unit))), unit)
        }
        if (gap >= 14) return ctx.getString(R.string.ex_suggest_gap, gap.toInt(), fmtW(roundTo(inUnit(top * 0.9, unit))), unit)
        val minReps = workingSets.filter { it.weight == top }.minOfOrNull { it.reps } ?: 0
        // RPE steers the suggestion: an easy set (RPE <= 7.5) allows an earlier increase, a grinder (RPE >= 9.5)
        // suggests keeping the weight instead of pushing for more reps.
        val avgRpe = workingSets.mapNotNull { it.rpe }.takeIf { it.isNotEmpty() }?.average()
        return when {
            avgRpe != null && avgRpe >= 9.5 -> ctx.getString(R.string.ex_suggest_keep, fmtW(inUnit(top, unit)), unit, minReps.coerceAtLeast(1))
            minReps >= 10 || (minReps >= 6 && avgRpe != null && avgRpe <= 7.5) -> {
                val inc = max(1.25, roundTo(top * 0.025))
                ctx.getString(R.string.ex_suggest_increase, minReps, fmtW(inUnit(top + inc, unit)), unit)
            }
            else -> ctx.getString(R.string.ex_suggest_keep, fmtW(inUnit(top, unit)), unit, minReps + 1)
        }
    }
}
