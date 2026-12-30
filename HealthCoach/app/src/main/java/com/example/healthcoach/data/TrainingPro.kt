package com.example.healthcoach.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------
// Exercise goals (stored in Tokens as JSON, so no database change is needed and backups include it)
// ---------------------------------------------------------------------------------------------

/** User goal for one exercise, e.g. 4 x 8 @ 80 kg. [weightKg] = 0 means bodyweight (reps only). */
data class ExerciseGoal(val exercise: String, val weightKg: Double, val reps: Int, val sets: Int) {
    /** Epley estimated 1RM of the goal; 0 for bodyweight goals. */
    val targetE1rmKg: Double
        get() = if (weightKg <= 0.0) 0.0 else if (reps <= 1) weightKg else weightKg * (1 + reps / 30.0)
}

object ExerciseGoals {
    const val KEY = "exercise_goals"
    private const val MAX = 120

    fun keyOf(exercise: String): String = exercise.trim().lowercase(Locale.ROOT)

    fun load(tokens: Tokens): Map<String, ExerciseGoal> = decode(tokens.str(KEY))

    fun save(tokens: Tokens, goals: Map<String, ExerciseGoal>) = tokens.put(KEY, encode(goals))

    fun encode(goals: Map<String, ExerciseGoal>): String = buildJsonArray {
        goals.values.sortedBy { it.exercise.lowercase(Locale.ROOT) }.take(MAX).forEach { g ->
            add(buildJsonObject {
                put("e", g.exercise); put("w", g.weightKg); put("r", g.reps); put("s", g.sets)
            })
        }
    }.toString()

    fun decode(text: String?): Map<String, ExerciseGoal> {
        if (text.isNullOrBlank()) return emptyMap()
        return runCatching {
            val parsed = Json.parseToJsonElement(text).jsonArray.mapNotNull { el ->
                val o = el.jsonObject
                val name = o["e"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                val clean = clean(ExerciseGoal(
                    name.take(60),
                    o["w"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    o["r"]?.jsonPrimitive?.intOrNull ?: 1,
                    o["s"]?.jsonPrimitive?.intOrNull ?: 1
                ))
                keyOf(clean.exercise) to clean
            }
            parsed.takeLast(MAX).toMap()
        }.getOrDefault(emptyMap())
    }

    /** Rounds weight to 0.25 kg and clamps all values to sane ranges. */
    fun clean(goal: ExerciseGoal): ExerciseGoal = ExerciseGoal(
        exercise = goal.exercise.trim().take(60),
        weightKg = ((goal.weightKg.coerceIn(0.0, 500.0)) * 4).roundToInt() / 4.0,
        reps = goal.reps.coerceIn(1, 100),
        sets = goal.sets.coerceIn(1, 20)
    )

    /** Adds or replaces a goal (keyed case-insensitively by exercise name); a blank name is ignored. */
    fun withGoal(goals: Map<String, ExerciseGoal>, goal: ExerciseGoal): Map<String, ExerciseGoal> {
        val g = clean(goal)
        if (g.exercise.isEmpty()) return goals
        return goals + (keyOf(g.exercise) to g)
    }

    fun without(goals: Map<String, ExerciseGoal>, exercise: String): Map<String, ExerciseGoal> =
        goals - keyOf(exercise)

    /**
     * Progress toward a goal from 0.0 to 1.0. A goal is only complete when one session really contains
     * [ExerciseGoal.sets] working sets with at least [ExerciseGoal.weightKg] x [ExerciseGoal.reps]
     * (bodyweight: sets with at least the goal reps). Below that, each working set gives partial credit
     * for weight ratio x rep ratio divided by the goal sets. A single heavy single never reaches 100 %.
     */
    fun progress(goal: ExerciseGoal, history: ExerciseHistory?): Float {
        if (history == null) return 0f
        val targetSets = goal.sets.coerceAtLeast(1)
        val targetReps = goal.reps.coerceAtLeast(1)
        var best = 0f
        for (session in history.sessions) {
            val working = session.sets.filter { !it.warmup && it.reps > 0 }
            if (working.isEmpty()) continue
            if (goal.weightKg <= 0.0) {
                val done = working.count { it.reps >= targetReps }
                val score = if (done >= targetSets) 1.0 else working.sumOf { (it.reps.toDouble() / targetReps).coerceIn(0.0, 1.0) } / targetSets
                best = maxOf(best, score.toFloat().coerceIn(0f, 1f))
            } else {
                val done = working.count { it.weight >= goal.weightKg - 0.01 && it.reps >= targetReps }
                val score = if (done >= targetSets) 1.0 else working.sumOf { st ->
                    val w = (st.weight / goal.weightKg).coerceIn(0.0, 1.0)
                    val r = (st.reps.toDouble() / targetReps).coerceIn(0.0, 1.0)
                    w * r
                } / targetSets
                best = maxOf(best, score.toFloat().coerceIn(0f, 1f))
            }
        }
        return best
    }

    private const val LB_PER_KG = 2.20462262

    /** Short plain text like "4 × 8 @ 80 kg" (converted when [unit] is lb) or "3 × 10" for bodyweight goals. */
    fun summary(goal: ExerciseGoal, unit: String = "kg"): String {
        if (goal.weightKg <= 0.0) return "${goal.sets} × ${goal.reps}"
        val shown = if (unit == "lb") (goal.weightKg * LB_PER_KG * 10).roundToInt() / 10.0 else goal.weightKg
        return "${goal.sets} × ${goal.reps} @ ${formatWeight(shown)} $unit"
    }
}

// ---------------------------------------------------------------------------------------------
// Warm-up sets for the live workout
// ---------------------------------------------------------------------------------------------

data class WarmupSet(val weightKg: Double, val reps: Int)

/**
 * Simple warm-up ramp for a working weight: 40% x 8, 60% x 5 and 80% x 3 of the working weight
 * (for lighter loads below 60 kg only 50% x 8 and 75% x 5). Rounded to 2.5 kg (5 lb in lb mode),
 * always below the working weight. Nothing for 20 kg or less.
 */
fun warmupSets(workKg: Double, unit: String = "kg"): List<WarmupSet> {
    if (workKg <= 20.0) return emptyList()
    val step = if (unit == "lb") 5.0 * 0.45359237 else 2.5
    val steps = if (workKg >= 60.0) listOf(0.4 to 8, 0.6 to 5, 0.8 to 3) else listOf(0.5 to 8, 0.75 to 5)
    val out = mutableListOf<WarmupSet>()
    for ((pct, reps) in steps) {
        val rounded = (workKg * pct / step).roundToInt() * step
        val safe = rounded.coerceAtMost(workKg - step).coerceAtLeast(step)
        if (safe <= 0.0 || safe >= workKg) continue
        if (out.none { abs(it.weightKg - safe) < step * 0.4 }) {
            out += WarmupSet((safe * 100).roundToInt() / 100.0, reps)
        }
    }
    return out
}

// ---------------------------------------------------------------------------------------------
// Muscle recovery
// ---------------------------------------------------------------------------------------------

enum class RecoveryStatus { SORE, RECOVERING, READY }

data class MuscleRecoveryInfo(
    val group: MuscleGroup,
    val lastTrainedMs: Long?,
    val hoursSince: Double?,
    val setsLast24h: Int,
    val status: RecoveryStatus,
    val hoursUntilReady: Double
)

/**
 * Rough recovery state per muscle group from the last working sets (no medical claim):
 * SORE below 24 h, RECOVERING 24–48 h, READY after 48 h (or when never trained). Workouts older
 * than 7 days are treated as fully recovered. Working sets of the last 24 h are counted per group.
 */
fun muscleRecovery(
    workouts: List<Workout>,
    setsByWorkout: Map<Long, List<WorkoutSet>> = emptyMap(),
    nowMs: Long = System.currentTimeMillis(),
    recoveryHours: Double = 48.0,
    zone: ZoneId = ZoneId.systemDefault()
): List<MuscleRecoveryInfo> {
    class Acc { var last: Long = 0L; var recentSets: Int = 0 }
    val acc = MuscleGroup.entries.associateWith { Acc() }
    val dayMs = 24L * 60 * 60 * 1000
    val oldest = nowMs - 7 * dayMs
    val ordered = workouts.sortedWith(compareBy<Workout> { it.startTs }.thenBy { it.date }.thenBy { it.id })
    for (w in ordered) {
        val ts = runCatching {
            if (w.startTs > 0L) w.startTs
            else LocalDate.parse(w.date).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        }.getOrNull() ?: continue
        if (ts > nowMs || ts < oldest) continue
        for (ex in exercisesFor(w, setsByWorkout[w.id].orEmpty())) {
            val working = ex.sets.count { it.reps > 0 && !it.warmup }
            if (working <= 0) continue
            for (g in muscleGroupsFor(ex.name)) {
                val a = acc[g] ?: continue
                if (ts > a.last) a.last = ts
                if (ts >= nowMs - dayMs) a.recentSets += working
            }
        }
    }
    return MuscleGroup.entries.map { g ->
        val a = acc.getValue(g)
        if (a.last <= 0L) {
            MuscleRecoveryInfo(g, null, null, 0, RecoveryStatus.READY, 0.0)
        } else {
            val hours = ((nowMs - a.last).toDouble() / 3_600_000.0).coerceAtLeast(0.0)
            val status = when {
                hours >= recoveryHours -> RecoveryStatus.READY
                hours >= recoveryHours / 2.0 -> RecoveryStatus.RECOVERING
                else -> RecoveryStatus.SORE
            }
            MuscleRecoveryInfo(g, a.last, hours, a.recentSets, status, (recoveryHours - hours).coerceAtLeast(0.0))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Training habits (streaks, consistency grid, best weekday)
// ---------------------------------------------------------------------------------------------

data class TrainingHabits(
    val weekSessions: Int,
    val weekGoal: Int,
    val weekSets: Int,
    val weekVolumeKg: Int,
    /** Consecutive weeks with at least one session, ending with this week (or last week if empty). */
    val streakWeeks: Int,
    val longestStreakWeeks: Int,
    /** Sessions per week, averaged over this week and the 3 weeks before. */
    val avgPerWeek4: Double,
    val weeksGoalMet: Int,
    val weeksInGrid: Int,
    val activeDays: Int,
    val totalSessions: Int,
    val bestWeekday: DayOfWeek?,
    val lastTrainedDaysAgo: Int?,
    val goalMetThisWeek: Boolean,
    /** Oldest week first; each row has Monday..Sunday with true = at least one session. */
    val grid: List<List<Boolean>>,
    val gridWeekStarts: List<LocalDate>
)

fun trainingHabits(
    workouts: List<Workout>,
    setsByWorkout: Map<Long, List<WorkoutSet>> = emptyMap(),
    today: LocalDate = LocalDate.now(),
    weekGoal: Int = 3,
    gridWeeks: Int = 8
): TrainingHabits {
    val goal = weekGoal.coerceIn(1, 14)
    val weeks = gridWeeks.coerceIn(4, 16)
    val thisWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val dated = workouts.mapNotNull { w ->
        runCatching { LocalDate.parse(w.date) }.getOrNull()?.takeIf { !it.isAfter(today) }?.let { it to w }
    }
    val dates = dated.map { it.first }
    val dateSet = dates.toSet()
    val weekOf = dates.map { it.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
    val weekCounts = weekOf.groupingBy { it }.eachCount()
    val starts = (weeks - 1 downTo 0).map { thisWeek.minusWeeks(it.toLong()) }
    val grid = starts.map { ws -> (0..6).map { d -> ws.plusDays(d.toLong()) in dateSet } }

    var cursor = if ((weekCounts[thisWeek] ?: 0) > 0) thisWeek else thisWeek.minusWeeks(1)
    var streak = 0
    while ((weekCounts[cursor] ?: 0) > 0) { streak++; cursor = cursor.minusWeeks(1) }
    var longest = 0
    var run = 0
    var prev: LocalDate? = null
    weekCounts.keys.filter { (weekCounts[it] ?: 0) > 0 }.sorted().forEach { wk ->
        run = if (prev != null && wk == prev!!.plusWeeks(1)) run + 1 else 1
        if (run > longest) longest = run
        prev = wk
    }

    val last4Start = thisWeek.minusWeeks(3)
    val inLast4 = dated.count { it.first >= last4Start && it.first <= today }
    val thisWeekWorkouts = dated.filter { it.first >= thisWeek }.map { it.second }
    var sets = 0
    var volume = 0.0
    for (w in thisWeekWorkouts) {
        for (ex in exercisesFor(w, setsByWorkout[w.id].orEmpty())) {
            val working = ex.sets.filter { !it.warmup && it.reps > 0 }
            sets += working.size
            volume += working.sumOf { it.weight * it.reps }
        }
    }
    val weekdayCounts = dates.groupingBy { it.dayOfWeek }.eachCount()
    val bestDay = DayOfWeek.entries.sortedBy { it.value }
        .maxByOrNull { weekdayCounts[it] ?: 0 }?.takeIf { (weekdayCounts[it] ?: 0) > 0 }
    val lastDate = dates.maxOrNull()
    return TrainingHabits(
        weekSessions = thisWeekWorkouts.size,
        weekGoal = goal,
        weekSets = sets,
        weekVolumeKg = volume.roundToInt(),
        streakWeeks = streak,
        longestStreakWeeks = maxOf(longest, streak),
        avgPerWeek4 = inLast4 / 4.0,
        weeksGoalMet = starts.count { (weekCounts[it] ?: 0) >= goal },
        weeksInGrid = starts.size,
        activeDays = dateSet.size,
        totalSessions = dated.size,
        bestWeekday = bestDay,
        lastTrainedDaysAgo = lastDate?.let { ChronoUnit.DAYS.between(it, today).toInt() },
        goalMetThisWeek = thisWeekWorkouts.size >= goal,
        grid = grid,
        gridWeekStarts = starts
    )
}

// ---------------------------------------------------------------------------------------------
// AI training plan: request, prompt, tolerant parser
// ---------------------------------------------------------------------------------------------

data class AiPlanRequest(
    val goal: String,
    val daysPerWeek: Int,
    val split: String,
    val equipment: String,
    val notes: String = ""
)

/** One routine generated by the AI; [items] uses the normal routine format ("Bench Press: 60x8, 60x8"). */
data class AiPlanRoutine(val name: String, val days: Set<Int>, val items: String) {
    val exerciseCount: Int get() = items.lines().count { it.isNotBlank() }
}

fun aiPlanSystemPrompt(language: String): String =
    "You are an experienced strength and hypertrophy coach. You build realistic weekly training plans. " +
        "Answer ONLY with the plan in the exact format below. No intro, no explanation, no markdown tables, no code blocks.\n" +
        "Format (one routine block per routine):\n" +
        "ROUTINE: <routine name> | <weekdays as Mo, Di, Mi, Do, Fr, Sa, So>\n" +
        "<Exercise name>: <sets>x<reps> @ <weight> kg\n" +
        "Use only these weekday short names (exactly): Mo, Di, Mi, Do, Fr, Sa, So. " +
        "Always write English exercise names (e.g. Bench Press, Incline Dumbbell Press, Squat, Deadlift, Romanian Deadlift, " +
        "Overhead Press, Lat Pulldown, Pull-up, Barbell Row, Seated Cable Row, Leg Press, Leg Curl, Leg Extension, " +
        "Lateral Raise, Face Pull, Bicep Curl, Triceps Pushdown, Calf Raise, Plank) so the app can map them to muscle groups. " +
        "Use realistic weights in kg (2.5 kg steps, 1.25 kg for small muscles), 4-8 exercises per routine, 3-4 sets each, " +
        "compound lifts first, 6-15 reps. Write bodyweight exercises as 'Pull-up: x8' (no @ weight). " +
        "If the notes name the user's normal exercises or a routine, keep ALL of them with their exact names in the matching " +
        "routines; never omit, rename or replace an exercise the user listed, only add the exercises still missing. " +
        "Write every exercise as its own line with sets and reps. " +
        "Routine names and any text must be in ${language}. Keep the whole answer short (no blank lines inside a block)."

fun aiPlanPrompt(req: AiPlanRequest, language: String = "German"): String {
    val days = req.daysPerWeek.coerceIn(1, 7)
    val notes = req.notes.trim().take(800).ifBlank { "(none)" }
    return "Create a weekly training plan with exactly $days training day(s) per week.\n" +
        "Goal: ${req.goal.ifBlank { "general fitness" }}\n" +
        "Preferred split: ${req.split.ifBlank { "coach decides" }}\n" +
        "Equipment: ${req.equipment.ifBlank { "gym" }}\n" +
        "Notes: $notes\n" +
        "Language for routine names: $language\n" +
        "If the notes name exercises or a routine, include ALL of them in the matching routines (exact names, plus any " +
        "missing exercises) and keep the user's training days.\n" +
        "Spread the routines over the week (for example 3 days: Mo, Mi, Fr).\n" +
        "Reply only with the ROUTINE blocks in the required format."
}

private val PLAN_HEADING = Regex("""^#{1,6}\s+(.+)$""")
private val PLAN_ROUTINE_KW = Regex("""^(?:routine|workout|einheit|training)\s*[:–\-]\s*(.+)$""", RegexOption.IGNORE_CASE)
private val PLAN_DAYS_LINE = Regex("""^(?:tage|days|wochentage)\s*[:–\-]\s*(.+)$""", RegexOption.IGNORE_CASE)
private val PLAN_PARENS = Regex("""^(.*?)\s*[\(\[]([^\)\]]+)[\)\]]\s*$""")
private val PLAN_COUNT_WEIGHT = Regex("""^(\d{1,2})\s*[x×]\s*(\d{1,3})(?:\s*[-–]\s*(\d{1,3}))?\s*@\s*(\d+(?:[.,]\d+)?)\s*(kg|lb)?$""", RegexOption.IGNORE_CASE)
private val PLAN_COUNT_ONLY = Regex("""^(\d{1,2})\s*[x×]\s*(\d{1,3})(?:\s*[-–]\s*(\d{1,3}))?$""", RegexOption.IGNORE_CASE)
private val PLAN_SET_PREFIX = Regex("""^(\d{1,2})\s*(?:s[aä]tze|satz|sets?)\s*(?:x|×|je|of)?\s*""", RegexOption.IGNORE_CASE)
private val PLAN_SET_NOISE = Regex("""\b(?:wdh|wiederholungen?|wiederholung|reps?)\b\.?""", RegexOption.IGNORE_CASE)
private val PLAN_NOTE_START = Regex(
    """^(rpe|tage|days|wochentage|hinweis|hinweise|note|notes|notiz|notizen|tipp|tipps|fazit|progression|woche|warm-?up|aufwärm|aufwaerm|cooldown)\b""",
    RegexOption.IGNORE_CASE
)

/** Parses weekday short names or numbers ("Mo, Do", "1,4", "Montag und Donnerstag"); unknown words are ignored. */
fun parsePlanDays(text: String): Set<Int> {
    val t = text.lowercase(Locale.ROOT).replace("ß", "ss").trim()
    if (t.isEmpty()) return emptySet()
    if (Regex("""\b(daily|täglich|taeglich|jeden tag|every day|all days)\b""").containsMatchIn(t)) return (1..7).toSet()
    val parts = t.split(Regex("""[^a-z0-9äöü.]+""")).filter { it.isNotBlank() }
    val out = sortedSetOf<Int>()
    parts.forEach { p -> planDayNumber(p)?.let { out += it } }
    return out
}

private fun planDayNumber(token: String): Int? = when (token.trim().trimEnd('.')) {
    "1", "mo", "mon", "monday", "montag" -> 1
    "2", "di", "tue", "tues", "tuesday", "dienstag" -> 2
    "3", "mi", "wed", "wednesday", "mittwoch" -> 3
    "4", "do", "don", "thu", "thur", "thurs", "thursday", "donnerstag" -> 4
    "5", "fr", "fri", "friday", "freitag" -> 5
    "6", "sa", "sam", "sat", "saturday", "samstag" -> 6
    "7", "so", "son", "sun", "sunday", "sonntag" -> 7
    else -> null
}

private fun splitPlanNameAndDays(body: String): Pair<String, Set<Int>> {
    val clean = body.trim().trimEnd('.', ',', ';').trim()
    if ('|' in clean) {
        val idx = clean.lastIndexOf('|')
        val name = clean.substring(0, idx).trim()
        val days = parsePlanDays(clean.substring(idx + 1))
        return name to days
    }
    PLAN_PARENS.matchEntire(clean)?.let { m ->
        val days = parsePlanDays(m.groupValues[2])
        if (days.isNotEmpty()) return m.groupValues[1].trim() to days
    }
    val dash = clean.lastIndexOf(" - ")
    if (dash > 0) {
        val days = parsePlanDays(clean.substring(dash + 3))
        if (days.isNotEmpty()) return clean.substring(0, dash).trim() to days
    }
    return clean to emptySet()
}

private fun parsePlanHeader(line: String): Pair<String, Set<Int>>? {
    val body = PLAN_HEADING.matchEntire(line)?.groupValues?.get(1)?.trim()
        ?: PLAN_ROUTINE_KW.matchEntire(line)?.groupValues?.get(1)?.trim()
        ?: return null
    val (name, days) = splitPlanNameAndDays(body)
    if (name.isBlank()) return null
    return name.take(60) to days
}

/**
 * Normalizes one "Exercise: sets" line of an AI plan into the stored routine format:
 * "4x8 @ 60kg" becomes "60x8, 60x8, 60x8, 60x8"; plain "60x8" / "x10" sets are kept as one set.
 * Returns null for non-exercise lines (e.g. "Tage: Mo, Do") or lines without valid sets.
 */
fun parsePlanExerciseLine(line: String): String? {
    val colon = line.indexOf(':')
    if (colon !in 1..80) return null
    val name = line.substring(0, colon).trim().trim('*', '-').replace(';', ',').replace(':', '\u00B7').take(60)
    if (name.isEmpty()) return null
    if (name.lowercase(Locale.ROOT) in setOf("tage", "days", "wochentage", "hinweis", "hinweise", "note", "notes")) return null
    val body = line.substring(colon + 1).trim()
    if (body.isEmpty()) return null
    val sets = mutableListOf<String>()
    // Split on commas that are not decimal commas ("22,5 kg" stays one number), plus semicolon and plus.
    val segments = body.split(Regex("""[;+]|(?<!\d),|,(?!\d)""")).map { it.trim() }.filter { it.isNotEmpty() }
    for (seg in segments) {
        if (sets.size >= 10) break
        fun repTarget(lo: String, hi: String): Int {
            val a = lo.toIntOrNull()?.coerceIn(1, 100) ?: return 0
            val b = hi.toIntOrNull()?.coerceIn(1, 100) ?: return a
            // A range like "8-12" becomes its midpoint (10) so the routine has one concrete target.
            return ((a + b) / 2).coerceIn(1, 100)
        }
        // Common AI wording: "4 Sätze x 8-12 @ 60 kg" / "3 x 10 Wdh." become "4x8-12 @ 60 kg" / "3 x 10".
        val clean = seg.replace(PLAN_SET_PREFIX, "$1x").replace(PLAN_SET_NOISE, " ")
            .replace(Regex("\\s+"), " ").trim()
        val m = PLAN_COUNT_WEIGHT.matchEntire(clean)
        if (m != null) {
            val count = m.groupValues[1].toIntOrNull() ?: continue
            val reps = repTarget(m.groupValues[2], m.groupValues[3])
            if (reps <= 0) continue
            if (count in 1..10) {
                val rawW = m.groupValues[4].replace(',', '.').toDoubleOrNull() ?: 0.0
                val w = if (m.groupValues[5].equals("lb", true)) rawW * 0.45359237 else rawW
                val rounded = ((w.coerceIn(0.0, 500.0)) * 4).roundToInt() / 4.0
                repeat(count) {
                    if (sets.size < 10) sets += if (rounded > 0.0) "${formatWeight(rounded)}x$reps" else "x$reps"
                }
            } else {
                // "60x8 @ 60kg": the part before @ is a normal weight x reps set.
                val live = parseLiveSet(clean.substringBefore('@').trim()) ?: continue
                val rounded = ((live.weightKg.coerceIn(0.0, 500.0)) * 4).roundToInt() / 4.0
                sets += if (rounded > 0.0) "${formatWeight(rounded)}x${live.reps}" else "x${live.reps}"
            }
            continue
        }
        // "3x8-12" / "Pull-up: 3x10" without weight -> bodyweight sets.
        val body = PLAN_COUNT_ONLY.matchEntire(clean)
        if (body != null) {
            val count = body.groupValues[1].toIntOrNull() ?: continue
            val reps = repTarget(body.groupValues[2], body.groupValues[3])
            if (count in 1..10 && reps > 0) {
                repeat(count) { if (sets.size < 10) sets += "x$reps" }
                continue
            }
        }
        val live = parseLiveSet(clean) ?: continue
        val rounded = ((live.weightKg.coerceIn(0.0, 500.0)) * 4).roundToInt() / 4.0
        sets += if (rounded > 0.0) "${formatWeight(rounded)}x${live.reps}" else "x${live.reps}"
    }
    if (sets.isEmpty()) return null
    return "$name: " + sets.joinToString(", ")
}

/**
 * Keeps a plain exercise line ("Bankdrücken", "Pull-ups: 3x8-12" with unusual wording) so an AI answer
 * never loses one of the user's normal exercises. Prose, notes and day lines return null.
 */
private fun parsePlanPlainExercise(line: String): String? {
    val clean = line.trim().trim('-', '*', '•').trim()
    if (clean.isEmpty() || clean.length > 80) return null
    if (clean.any { it == '!' || it == '?' } || clean.endsWith(".")) return null
    if (PLAN_NOTE_START.containsMatchIn(clean)) return null
    if (':' !in clean) {
        // "Bankdrücken 4x8-12" without colon: split the name from the trailing set block.
        val digit = clean.indexOfFirst { it.isDigit() }
        if (digit > 0) {
            val pre = clean.substring(0, digit).trim().trim('*', '-').trim()
            val tail = clean.substring(digit).trim()
            if (pre.isNotEmpty() && pre.length <= 60 && pre.split(Regex("\\s+")).size <= 6 &&
                !isRoutineNoteLine(pre) && tail.isNotEmpty()
            ) {
                parsePlanExerciseLine("$pre: $tail")?.let { return it }
            }
        }
    }
    val head = clean.substringBefore(':').trim().trim('*', '-').trim()
    if (head.isEmpty() || head.length > 60 || isRoutineNoteLine(head)) return null
    if (head.split(Regex("\\s+")).size > 6) return null
    if (':' in clean) {
        // Keep colon lines only with a set/rep hint after the colon, not prose like "Felt: strong today".
        val tail = clean.substringAfter(':').lowercase(Locale.ROOT)
        val hasSetHint = tail.any { it.isDigit() } || listOf("satz", "sätze", "saetze", "wdh", "rep", "min", "x").any { it in tail }
        if (!hasSetHint) return null
    }
    return head.replace(':', '\u00B7').replace(';', ',').take(60)
}

/**
 * Parses an AI answer into routines. Accepts the requested format ("ROUTINE: Push | Mo, Do" + exercise
 * lines), markdown headings ("## Push (Mo, Do)") and a separate "Tage: Mo, Do" line below the header.
 * Exercise lines without parseable sets are kept by name so no normal exercise is lost; prose is skipped.
 * At most 8 routines with 16 exercises each are kept.
 */
fun parseAiPlan(text: String): List<AiPlanRoutine> {
    val out = mutableListOf<AiPlanRoutine>()
    var curName: String? = null
    var curDays: Set<Int> = emptySet()
    val curLines = mutableListOf<String>()
    fun flush() {
        val name = curName?.trim().orEmpty()
        if (name.isNotEmpty() && curLines.isNotEmpty() && out.size < 8) {
            out += AiPlanRoutine(name.take(60), curDays, curLines.joinToString("\n").take(1500))
        }
        curName = null; curDays = emptySet(); curLines.clear()
    }
    text.lines().forEach { raw ->
        var line = raw.trim().replace("**", "").replace("__", "").trim()
        val heading = PLAN_HEADING.matches(line)
        if (!heading) line = line.removePrefix("- ").removePrefix("* ").removePrefix("• ").trim()
        if (line.isEmpty()) return@forEach
        if (line.startsWith("```")) return@forEach
        val header = parsePlanHeader(line)
        if (header != null) {
            flush()
            curName = header.first
            curDays = header.second
            return@forEach
        }
        val daysLine = PLAN_DAYS_LINE.matchEntire(line)
        if (daysLine != null && curName != null && curLines.isEmpty()) {
            curDays = parsePlanDays(daysLine.groupValues[1])
            return@forEach
        }
        if (curName == null) return@forEach
        val exLine = parsePlanExerciseLine(line) ?: parsePlanPlainExercise(line)
        if (exLine != null && curLines.size < 16) curLines += exLine
    }
    flush()
    return out
}

// ---------------------------------------------------------------------------------------------
// AI training analysis: local facts + prompts
// ---------------------------------------------------------------------------------------------

/**
 * Compact plain-text facts about the user's training for the AI analysis (local, deterministic):
 * last 28 days, recent sessions, weekly sessions, habits, muscle balance, recovery, PRs, stalls and goals.
 */
fun trainingAnalysisFacts(
    workouts: List<Workout>,
    setsByWorkout: Map<Long, List<WorkoutSet>> = emptyMap(),
    progress: Progress = ExerciseStats.build(workouts, setsByWorkout),
    habits: TrainingHabits = trainingHabits(workouts, setsByWorkout),
    recovery: List<MuscleRecoveryInfo> = muscleRecovery(workouts, setsByWorkout),
    goals: Map<String, ExerciseGoal> = emptyMap(),
    today: LocalDate = LocalDate.now(),
    days: Int = 28
): String {
    val sb = StringBuilder()
    val dated = workouts.mapNotNull { w -> runCatching { LocalDate.parse(w.date) }.getOrNull()?.let { it to w } }
    val from = today.minusDays((days - 1).toLong())
    val recent = dated.filter { !it.first.isAfter(today) && !it.first.isBefore(from) }.sortedBy { it.first }
    var minutes = 0
    var volume = 0
    var sets = 0
    for ((_, w) in recent) {
        minutes += w.durationMin
        for (ex in exercisesFor(w, setsByWorkout[w.id].orEmpty())) {
            val working = ex.sets.filter { !it.warmup && it.reps > 0 }
            sets += working.size
            volume += working.sumOf { it.weight * it.reps }.roundToInt()
        }
    }
    sb.append("Date: $today\n")
    sb.append("Last $days days: ${recent.size} sessions, $minutes min, $sets working sets, $volume kg volume\n")
    sb.append("This week: ${habits.weekSessions}/${habits.weekGoal} sessions, streak ${habits.streakWeeks} week(s), ")
        .append("average ${"%.1f".format(Locale.US, habits.avgPerWeek4)} sessions/week over 4 weeks, ")
        .append("goal met in ${habits.weeksGoalMet}/${habits.weeksInGrid} weeks\n")
    val weekday = habits.bestWeekday?.name?.lowercase(Locale.ROOT)?.replaceFirstChar { it.uppercase(Locale.ROOT) } ?: "none yet"
    sb.append("Best weekday: $weekday; last session: ${habits.lastTrainedDaysAgo?.let { "$it day(s) ago" } ?: "never"}\n")

    sb.append("\nRecent sessions (newest last):\n")
    if (recent.isEmpty()) sb.append("- none\n")
    recent.takeLast(12).forEach { (date, w) ->
        val exs = exercisesFor(w, setsByWorkout[w.id].orEmpty())
        val vol = exs.sumOf { e -> e.sets.filter { !it.warmup }.sumOf { it.weight * it.reps } }.roundToInt()
        val names = exs.take(3).joinToString(", ") { it.name }
        sb.append("- $date ${w.name}: ${w.durationMin} min, ${w.distanceKm.takeIf { it > 0 }?.let { "${"%.1f".format(Locale.US, it)} km, " } ?: ""}$vol kg")
        if (names.isNotBlank()) sb.append(" [$names]")
        sb.append('\n')
    }

    val balance = weeklyMuscleBalance(workouts, setsByWorkout, today)
    sb.append("\nMuscle balance this week (hard sets / weekly guideline):\n")
    sb.append(balance.groups.joinToString("; ") { g ->
        "${g.group.id}: ${g.sets}/${g.target}"
    }).append('\n')
    balance.focus?.let { sb.append("Suggested focus group: ${it.id}\n") }

    sb.append("\nRecovery (48 h rule):\n")
    sb.append(recovery.joinToString("; ") { r ->
        val h = r.hoursSince?.let { "${it.roundToInt()} h ago" } ?: "no recent session"
        "${r.group.id}: ${r.status.name.lowercase(Locale.ROOT)} ($h)"
    }).append('\n')

    val top = progress.exercises.filter { it.hasWeight || it.bestReps > 0 }
        .sortedByDescending { it.bestE1rm }.take(6)
    sb.append("\nBest lifts (estimated 1RM):\n")
    if (top.isEmpty()) sb.append("- none\n")
    top.forEach { h ->
        sb.append("- ${h.name}: ")
        if (h.bestE1rm > 0) sb.append("e1RM ${formatWeight((h.bestE1rm * 10).roundToInt() / 10.0)} kg, best set ${formatWeight(h.bestWeight)} kg")
        else sb.append("best set ${h.bestReps} reps")
        sb.append(", ${h.sessions.size} sessions")
        h.sessions.lastOrNull()?.let { s ->
            sb.append(", last ${s.date}: ${s.sets.filter { !it.warmup }.joinToString(", ") { formatSet(it) }}")
        }
        sb.append('\n')
    }

    val stalls = runCatching { stalledLifts(workouts, setsByWorkout, today = today) }.getOrDefault(emptyList()).take(3)
    if (stalls.isNotEmpty()) {
        sb.append("\nStalled lifts (no progress):\n")
        stalls.forEach { s ->
            sb.append("- ${s.exercise}: best e1RM ${formatWeight((s.bestE1Rm * 10).roundToInt() / 10.0)} kg, latest ${formatWeight((s.latestE1Rm * 10).roundToInt() / 10.0)} kg over ${s.sessions} sessions\n")
        }
    }

    if (goals.isNotEmpty()) {
        val byName = progress.exercises.associateBy { it.name.trim().lowercase(Locale.ROOT) }
        sb.append("\nExercise goals:\n")
        goals.values.sortedBy { it.exercise.lowercase(Locale.ROOT) }.take(20).forEach { g ->
            val pct = (ExerciseGoals.progress(g, byName[ExerciseGoals.keyOf(g.exercise)]) * 100).roundToInt()
            sb.append("- ${g.exercise}: ${ExerciseGoals.summary(g)}, progress $pct%\n")
        }
    }
    return sb.toString().trim().take(4000)
}

fun trainingAnalysisSystemPrompt(language: String): String =
    "You are a data-driven strength and hypertrophy coach inside a health app. Analyze the training facts " +
        "and give 3-5 short, concrete, actionable recommendations (progression, volume, weak or missing muscle groups, " +
        "recovery, consistency, exercise goals). Mention actual numbers from the facts. Do not diagnose or treat " +
        "medical conditions; for pain, suggest reducing load and seeing a professional. " +
        "Reply in $language, plain text, short bullet points starting with '- ', at most 180 words. No headings, no tables."

fun trainingAnalysisPrompt(facts: String, language: String = "German"): String =
    "TRAINING FACTS\n$facts\n\nAnalyze this and give short bullet points in $language."
