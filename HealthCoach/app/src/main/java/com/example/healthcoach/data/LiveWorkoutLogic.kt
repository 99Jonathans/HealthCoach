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
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

/** One live-workout set: weight in kg (0 = bodyweight), reps, done flag, optional RPE and warm-up flag. */
data class LiveSet(
    val weightKg: Double = 0.0, val reps: Int = 0, val done: Boolean = false,
    val rpe: Double? = null, val warmup: Boolean = false
)

/** One exercise in a live workout with its sets. [superset] > 0 groups exercises that alternate sets. */
data class LiveExercise(val name: String, val sets: List<LiveSet> = emptyList(), val superset: Int = 0)

/** Weight without trailing ".0" (80.0 -> "80", 82.5 -> "82.5"); 0 -> "0". */
fun formatWeight(v: Double): String {
    if (v <= 0.0) return "0"
    val r = (v * 10).roundToInt() / 10.0
    return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString()
}

/**
 * Weight text for a set token. Whole weights from 1 to 9 kg with 5..30 reps get one decimal
 * ("5.0x12") because the history parser reads "5x12" as 5 bodyweight sets of 12.
 */
fun formatWeightForSet(weightKg: Double, reps: Int): String {
    val r = (weightKg * 10).roundToInt() / 10.0
    val whole = r == r.toLong().toDouble()
    val ambiguous = whole && r >= 1.0 && r <= 9.0 && reps in 5..30 && r < reps
    return if (ambiguous) String.format(java.util.Locale.US, "%.1f", r) else formatWeight(weightKg)
}

/** "80x8", "82.5x6" or "x8" for bodyweight sets. */
fun formatLiveSet(s: LiveSet): String {
    val reps = s.reps.coerceAtLeast(0)
    return if (s.weightKg > 0.0) "${formatWeightForSet(s.weightKg, reps)}x$reps" else "x$reps"
}

/**
 * Parses a set text like "80x8", "80 x 8", "82,5x6", "x8" or "8" (reps only).
 * Returns null for blank or invalid input.
 */
fun parseLiveSet(text: String): LiveSet? {
    val t = text.trim().lowercase(Locale.ROOT).replace(',', '.')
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
/** True for a standalone "RPE 8" line, which is a note and not an exercise. */
private val RPE_LINE = Regex("""^RPE\s*\d{1,2}(?:[.,]\d)?$""", RegexOption.IGNORE_CASE)

/** Words that identify a colon-less routine line as an exercise name instead of a day/group note. */
private val EXERCISE_NAME_WORDS = listOf(
    "press", "bench", "squat", "deadlift", "rdl", "curl", "row", "pulldown", "pull", "pullup", "chin", "dip",
    "lunge", "raise", "extension", "pushdown", "fly", "plank", "crunch", "leg raise", "calf", "shrug", "hip thrust",
    "kniebeuge", "bankdruecken", "kreuzheben", "rudern", "klimmzug", "klimmzue", "dips", "ausfallschritt", "beinpresse",
    "beincurl", "beinbeuger", "beinstrecker", "wadenheben", "seitheben", "schulterdruecken", "trizepsdruecken",
    "latzug", "kabelzug", "butterfly", "upright", "plank", "crunch", "run", "jog", "walk", "ride",
    "bike", "swim", "rowing", "hiit", "sprint", "burpee", "push up", "pushup", "sit up", "situp"
)

/** Day/group labels and note words that must never become an exercise on a colon-less routine line. */
private val ROUTINE_NOTE_WORDS = setOf(
    "push", "pull", "legs", "beine", "oberkoerper", "unterkoerper", "upper", "lower", "ganzkoerper", "full body",
    "fullbody", "push day", "pull day", "leg day", "legs day", "upper day", "lower day", "training day", "ruhetag",
    "rest day", "brust", "ruecken", "schultern", "arme", "bizeps", "trizeps", "core", "bauch", "cardio", "kraft",
    "ausdauer", "mobility", "aufwaermen", "warm up", "warmup", "cooldown", "cool down", "pause", "notiz", "notizen",
    "hinweis", "hinweise", "tipp", "tipps", "fazit", "training", "workout", "einheit", "tag", "tage", "woche",
    "progression", "intensitaet", "fokus"
)
private val ROUTINE_NOTE_START = Regex(
    """^(rpe|hinweis|notiz|tipp|fazit|pause|aufwärm|aufwaerm|warm-?up|cooldown|progression|woche|ruhetag|rest day|fühl|fuehl|danach|anschließend|anschliessend)\b""",
    RegexOption.IGNORE_CASE
)
private val ROUTINE_NOTE_WORD = Regex("""\b(satz|sätze|saetze|sets|wdh|min|minuten|stunden)\b""", RegexOption.IGNORE_CASE)

/** True for a routine line that is a day/group label, a note or a standalone RPE note, not an exercise. */
fun isRoutineNoteLine(line: String): Boolean {
    val p = line.trim().trim('-', '*', '•').trim()
    if (p.isEmpty() || RPE_LINE.matches(p)) return true
    val n = p.lowercase(Locale.ROOT).replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
    if (n in ROUTINE_NOTE_WORDS || ROUTINE_NOTE_START.containsMatchIn(n)) return true
    if (n.length > 60 || n.split(Regex("\\s+")).size > 6) return true
    if (n.any { it in ".!?" }) return true
    // A bare number, time or set count ("10 min", "3 Sätze") is a note, not an exercise.
    if (n.firstOrNull()?.isDigit() == true || ROUTINE_NOTE_WORD.containsMatchIn(n)) return true
    return false
}

/** True when a line looks like an exercise ("Pull-ups", "Schulterdrücken"), not a day label or note ("Push", "Beine"). */
fun looksLikeExerciseName(line: String): Boolean {
    if (isRoutineNoteLine(line)) return false
    val n = line.trim().lowercase(Locale.ROOT).replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
    return EXERCISE_NAME_WORDS.any { n.contains(it) }
}

/**
 * Turns routine lines into live exercises. Lines with sets are parsed; a line without sets only becomes
 * an exercise when it looks like an exercise name ("Plank", "Pull-ups"). Notes and day labels such as
 * "Push", "Beine" or "RPE 8" are skipped instead of creating an empty exercise.
 */
fun routineToLiveExercises(items: String): List<LiveExercise> =
    items.lines().mapNotNull { line ->
        val p = line.trim().trim('-', '*', '•').trim()
        if (p.isEmpty() || RPE_LINE.matches(p)) return@mapNotNull null
        val name: String
        val sets: List<LiveSet>
        val colon = p.indexOf(':')
        if (colon in 1..60) {
            name = p.substring(0, colon).trim()
            // Split on commas that are not between two digits, so "12,5x10" stays one decimal set.
            sets = p.substring(colon + 1).split(Regex(";|(?<!\\d),|,(?!\\d)")).mapNotNull { parseLiveSet(it) }
            // "Felt: strong today" has a colon but no valid set: keep it out of the exercise list.
            // An exercise without parseable sets stays in the list so no normal exercise is lost.
            if (sets.isEmpty() && !looksLikeExerciseName(name)) return@mapNotNull null
        } else {
            // Every normal exercise name counts; only day labels, notes and RPE lines are skipped.
            if (isRoutineNoteLine(p)) return@mapNotNull null
            name = p.take(60)
            sets = emptyList()
        }
        if (name.isEmpty()) null else LiveExercise(name, sets)
    }

/** Number of real exercises (with at least one set) in routine lines; notes are not counted. */
fun routineExerciseCount(items: String): Int = routineToLiveExercises(items).count { it.sets.isNotEmpty() }

/**
 * Local planning data for workout routines, stored in [Tokens] (no database change needed).
 * The routine order is saved as a comma-separated id list ("3,1,2"); the weekly plan as
 * routine id -> ISO weekdays 1..7 ("3:1,4;1:2"). Unknown or broken values are ignored.
 */
object RoutinePlanner {
    private const val KEY_ORDER = "routine_order"
    private const val KEY_SCHEDULE = "routine_schedule"

    fun order(tokens: Tokens): List<Long> =
        tokens.str(KEY_ORDER).orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.distinct()

    /** Routines in saved order; routines without a saved position keep their list order at the end. */
    fun ordered(routines: List<Routine>, order: List<Long>): List<Routine> {
        val byId = routines.associateBy { it.id }
        val out = ArrayList<Routine>(routines.size)
        order.forEach { id -> byId[id]?.let { out += it } }
        routines.forEach { r -> if (out.none { it.id == r.id }) out += r }
        return out
    }

    fun saveOrder(tokens: Tokens, order: List<Long>) {
        tokens.put(KEY_ORDER, order.distinct().joinToString(","))
    }

    /** Moves routine [id] one step up (direction = -1) or down (+1) and returns the new id order. */
    fun move(routines: List<Routine>, order: List<Long>, id: Long, direction: Int): List<Long> {
        val ids = ordered(routines, order).map { it.id }.toMutableList()
        val i = ids.indexOf(id)
        if (i < 0) return ids
        val j = (i + direction).coerceIn(0, ids.lastIndex)
        if (i != j) {
            val tmp = ids[i]
            ids[i] = ids[j]
            ids[j] = tmp
        }
        return ids
    }

    fun schedule(tokens: Tokens): Map<Long, Set<Int>> =
        tokens.str(KEY_SCHEDULE).orEmpty().split(';').mapNotNull { part ->
            val kv = part.split(':', limit = 2)
            if (kv.size != 2) return@mapNotNull null
            val id = kv[0].trim().toLongOrNull() ?: return@mapNotNull null
            val days = kv[1].split(',')
                .mapNotNull { it.trim().toIntOrNull()?.takeIf { d -> d in 1..7 } }
                .toSet()
            if (days.isEmpty()) null else id to days
        }.toMap()

    fun saveSchedule(tokens: Tokens, schedule: Map<Long, Set<Int>>) {
        val text = schedule.filterValues { it.isNotEmpty() }.toSortedMap().entries.joinToString(";") { (id, days) ->
            "$id:" + days.sorted().joinToString(",")
        }
        tokens.put(KEY_SCHEDULE, text)
    }

    /** Replaces the planned weekdays of one routine ([] removes the plan) and returns the new schedule. */
    fun withDays(schedule: Map<Long, Set<Int>>, routineId: Long, days: Set<Int>): Map<Long, Set<Int>> {
        val clean = days.filter { it in 1..7 }.toSet()
        return if (clean.isEmpty()) schedule - routineId else schedule + (routineId to clean)
    }

    /** Next planned routine after [today] (within the next 7 days), or null when nothing is scheduled. */
    fun nextPlanned(tokens: Tokens, routines: List<Routine>, today: LocalDate): Pair<LocalDate, Routine>? {
        val sched = schedule(tokens)
        if (sched.isEmpty()) return null
        val ordered = ordered(routines, order(tokens))
        for (offset in 1..7) {
            val date = today.plusDays(offset.toLong())
            val weekday = date.dayOfWeek.value
            ordered.firstOrNull { weekday in sched[it.id].orEmpty() }?.let { return date to it }
        }
        return null
    }

    /** Routines planned for [today] in the saved routine order. */
    fun plannedForToday(tokens: Tokens, routines: List<Routine>, today: LocalDate): List<Routine> {
        val weekDay = today.dayOfWeek.value // 1 = Monday .. 7 = Sunday
        val sched = schedule(tokens)
        return ordered(routines, order(tokens)).filter { weekDay in sched[it.id].orEmpty() }
    }

    /**
     * Routine for the current training day when no weekly plan matches: the next routine in saved
     * order after the routine of the most recent workout, wrapping around at the end. Without any
     * matching workout the first routine is proposed. Null when there are no routines.
     */
    fun suggestedNext(routines: List<Routine>, order: List<Long>, workouts: List<Workout>): Routine? {
        val ordered = ordered(routines, order)
        if (ordered.isEmpty()) return null
        val last = workouts.maxWithOrNull(compareBy<Workout> { it.startTs }.thenBy { it.date }.thenBy { it.id })
            ?: return ordered.first()
        val lastKey = last.name.trim().lowercase(Locale.ROOT)
        if (lastKey.isEmpty()) return ordered.first()
        val exact = ordered.indexOfFirst { it.name.trim().lowercase(Locale.ROOT) == lastKey }
        val idx = if (exact >= 0) exact else ordered.indexOfFirst {
            val rk = it.name.trim().lowercase(Locale.ROOT)
            rk.isNotEmpty() && (rk.contains(lastKey) || lastKey.contains(rk))
        }
        return if (idx >= 0) ordered[(idx + 1) % ordered.size] else ordered.first()
    }

    /** Removes a deleted routine from the saved order and weekly plan. */
    fun removeRoutine(tokens: Tokens, id: Long) {
        saveOrder(tokens, order(tokens) - id)
        saveSchedule(tokens, schedule(tokens) - id)
    }
}

// ---------------------------------------------------------------------------------------------
// Supersets (group > 0 = superset group; 0 = normal exercise)
// ---------------------------------------------------------------------------------------------

/** Group numbers 1..n in first-appearance order; groups with fewer than two members become 0. */
fun normalizeSupersets(groups: List<Int>): List<Int> {
    val counts = groups.filter { it > 0 }.groupingBy { it }.eachCount()
    val renumber = HashMap<Int, Int>()
    return groups.map { g ->
        if (g <= 0 || (counts[g] ?: 0) < 2) 0
        else renumber.getOrPut(g) { renumber.size + 1 }
    }
}

/**
 * Splits supersets into contiguous runs: moving an exercise can leave members of one group with
 * another exercise in between. Runs with fewer than two neighbouring members are dissolved.
 */
fun splitNonAdjacentSupersets(groups: List<Int>): List<Int> {
    val base = normalizeSupersets(groups)
    val out = MutableList(base.size) { 0 }
    var next = 0
    var i = 0
    while (i < base.size) {
        val g = base[i]
        if (g <= 0) { i++; continue }
        var j = i
        while (j < base.size && base[j] == g) j++
        if (j - i >= 2) {
            next++
            for (k in i until j) out[k] = next
        }
        i = j
    }
    return out
}

/** Links exercise [index] with the next exercise into one superset (merges groups when needed). */
fun linkSupersets(groups: List<Int>, index: Int): List<Int> {
    val g = normalizeSupersets(groups).toMutableList()
    if (index !in 0 until g.lastIndex) return g
    val a = g[index]
    val b = g[index + 1]
    if (a > 0 && b == a) return g
    when {
        a > 0 && b > 0 -> for (i in g.indices) if (g[i] == b) g[i] = a
        a > 0 -> g[index + 1] = a
        b > 0 -> g[index] = b
        else -> {
            val next = (g.maxOrNull() ?: 0) + 1
            g[index] = next
            g[index + 1] = next
        }
    }
    return normalizeSupersets(g)
}

/** Removes exercise [index] from its superset; a lone remaining exercise also leaves the group. */
fun unlinkSuperset(groups: List<Int>, index: Int): List<Int> {
    val g = normalizeSupersets(groups).toMutableList()
    if (index !in g.indices || g[index] <= 0) return g
    g[index] = 0
    return normalizeSupersets(g)
}

/** Assigns superset groups by exercise name (case-insensitive); unknown names are ignored. */
fun applySupersets(exercises: List<LiveExercise>, nameGroups: List<List<String>>): List<LiveExercise> {
    if (exercises.isEmpty() || nameGroups.isEmpty()) {
        val clean = normalizeSupersets(exercises.map { it.superset })
        return exercises.mapIndexed { i, e -> if (e.superset == clean[i]) e else e.copy(superset = clean[i]) }
    }
    val g = MutableList(exercises.size) { 0 }
    var next = 1
    for (names in nameGroups) {
        val wanted = names.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()
        if (wanted.size < 2) continue
        val members = exercises.indices.filter { i -> g[i] == 0 && exercises[i].name.trim().lowercase(Locale.ROOT) in wanted }
        if (members.size >= 2) {
            members.forEach { g[it] = next }
            next++
        }
        if (next > 50) break
    }
    val clean = normalizeSupersets(g)
    return exercises.mapIndexed { i, e -> e.copy(superset = clean[i]) }
}

/**
 * True when marking a set in exercise [index] as done should start the rest timer. In a superset,
 * rest starts only after every exercise of the group has done its set for this round (or all its sets).
 */
fun restAfterDone(groups: List<Int>, doneSets: List<Int>, setCounts: List<Int>, index: Int): Boolean {
    val g = normalizeSupersets(groups)
    val group = g.getOrNull(index) ?: 0
    if (group <= 0) return true
    val mine = doneSets.getOrNull(index) ?: return false
    if (mine <= 0) return false
    return g.indices.filter { g[it] == group }.all { j ->
        val need = minOf(mine, (setCounts.getOrNull(j) ?: 0).coerceAtLeast(1))
        (doneSets.getOrNull(j) ?: 0) >= need
    }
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

/** Total volume of the counting working sets (weight x reps, warm-up sets skipped), rounded to whole kg. */
fun liveVolume(exercises: List<LiveExercise>): Int =
    exercises.sumOf { e -> liveSetsToUse(e).filter { !it.warmup }.sumOf { it.weightKg * it.reps } }.roundToInt()

/** Number of counting working sets across all exercises (warm-up sets skipped). */
fun liveSetCount(exercises: List<LiveExercise>): Int =
    exercises.sumOf { e -> liveSetsToUse(e).count { !it.warmup } }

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

/** Plausible workout length in minutes from the live timer: at least 1, at most 24 hours. */
fun liveWorkoutMinutes(startMs: Long, endMs: Long, maxMinutes: Int = 24 * 60): Int {
    if (startMs < 0L || endMs <= startMs) return 1
    val mins = kotlin.math.ceil((endMs - startMs) / 60_000.0).toInt()
    return mins.coerceIn(1, maxMinutes.coerceAtLeast(1))
}

/** Standard plates in kg, largest first. */
val DEFAULT_PLATES_KG: List<Double> = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)

/** Plates per side for [targetKg] with a [barKg] bar and the available [platesKg] (largest first), plus remainder. */
fun platesPerSide(
    targetKg: Double, barKg: Double = 20.0, platesKg: List<Double> = DEFAULT_PLATES_KG
): Pair<List<Double>, Double> {
    if (!targetKg.isFinite() || !barKg.isFinite() || targetKg <= barKg) return emptyList<Double>() to 0.0
    var rem = (targetKg - barKg) / 2.0
    val out = mutableListOf<Double>()
    // At most 100 plates per side keeps absurd targets or tiny plates from freezing the UI.
    for (p in platesKg.filter { it.isFinite() && it > 0.0 }.sortedDescending()) {
        while (rem >= p - 1e-6) {
            if (out.size >= 100) return out to rem.coerceAtLeast(0.0)
            out += p
            rem -= p
        }
    }
    return out to rem.coerceAtLeast(0.0)
}

/** Saved state of an active live workout, so closing the app or rotating does not lose it. */
data class LiveWorkoutSnapshot(
    val name: String = "", val kcal: String = "", val restSec: Int = 90, val startMs: Long = 0L,
    val exercises: List<LiveExercise> = emptyList(),
    /** weight unit currently shown in the live dialog: "kg" or "lb" */
    val unit: String = "kg",
    /** optional workout notes typed during the live session */
    val notes: String = ""
) {
    val hasContent: Boolean get() = exercises.any { e -> e.name.isNotBlank() && e.sets.any { it.reps > 0 } }
}

fun encodeLiveSnapshot(s: LiveWorkoutSnapshot): String = buildJsonObject {
    put("v", 1); put("name", s.name); put("kcal", s.kcal); put("restSec", s.restSec); put("startMs", s.startMs)
    put("unit", s.unit); put("notes", s.notes)
    put("exercises", buildJsonArray {
        s.exercises.forEach { e ->
            add(buildJsonObject {
                put("name", e.name)
                if (e.superset > 0) put("ss", e.superset)
                put("sets", buildJsonArray {
                    e.sets.forEach { st ->
                        add(buildJsonObject {
                            put("w", st.weightKg); put("r", st.reps); put("d", st.done)
                            st.rpe?.let { put("rpe", it) }
                            if (st.warmup) put("warm", true)
                        })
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
        val rawExercises = o["exercises"]?.jsonArray?.mapNotNull { el ->
            val eo = el.jsonObject
            val en = eo["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val sets = eo["sets"]?.jsonArray?.mapNotNull { sel ->
                val so = sel.jsonObject
                val w = so["w"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val r = so["r"]?.jsonPrimitive?.intOrNull ?: 0
                LiveSet(
                    w.coerceIn(0.0, 500.0), r.coerceIn(0, 1000), so["d"]?.jsonPrimitive?.booleanOrNull ?: false,
                    so["rpe"]?.jsonPrimitive?.doubleOrNull?.takeIf { it in 1.0..10.0 },
                    so["warm"]?.jsonPrimitive?.booleanOrNull ?: false
                )
            }.orEmpty()
            LiveExercise(en.take(60), sets, (eo["ss"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 50))
        }.orEmpty()
        val cleanGroups = normalizeSupersets(rawExercises.map { it.superset })
        val exercises = rawExercises.mapIndexed { i, e ->
            if (e.superset == cleanGroups[i]) e else e.copy(superset = cleanGroups[i])
        }
        LiveWorkoutSnapshot(
            name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            kcal = o["kcal"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            restSec = (o["restSec"]?.jsonPrimitive?.intOrNull ?: 90).coerceIn(15, 600),
            startMs = o["startMs"]?.jsonPrimitive?.longOrNull ?: 0L,
            exercises = exercises,
            unit = o["unit"]?.jsonPrimitive?.contentOrNull?.takeIf { it == "kg" || it == "lb" } ?: "kg",
            notes = o["notes"]?.jsonPrimitive?.contentOrNull.orEmpty().take(1000)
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
            val k = n.lowercase(Locale.ROOT)
            val prev = counts[k]
            counts[k] = (prev?.first ?: n) to ((prev?.second ?: 0) + 1)
        }
    }
    return counts.values
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase(Locale.ROOT) })
        .map { it.first }
}
