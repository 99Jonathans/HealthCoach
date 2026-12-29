package com.example.healthcoach.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Weekly muscle-group balance: counts the hard sets per muscle group from the logged workouts.
 * Structured sets (workout_set) win; workout descriptions are the fallback for older rows.
 * Everything is local and pure - no AI, no network, no database.
 */
enum class MuscleGroup(val id: String) {
    CHEST("chest"), BACK("back"), LEGS("legs"), SHOULDERS("shoulders"), ARMS("arms"), CORE("core")
}

/** Simple weekly guideline for hard sets per muscle group (lower bound of common recommendations). */
val MUSCLE_WEEKLY_TARGETS: Map<MuscleGroup, Int> = mapOf(
    MuscleGroup.CHEST to 10, MuscleGroup.BACK to 12, MuscleGroup.LEGS to 12,
    MuscleGroup.SHOULDERS to 8, MuscleGroup.ARMS to 8, MuscleGroup.CORE to 6
)

/** Sets of one muscle group in the current week plus the exercises that contributed them. */
data class MuscleGroupSets(
    val group: MuscleGroup, val sets: Int, val exercises: List<String>,
    /** simple weekly target sets for this group */
    val target: Int = MUSCLE_WEEKLY_TARGETS[group] ?: 10
)

/** Result of [weeklyMuscleBalance] for one calendar week (Monday to Sunday). */
data class MuscleBalance(
    val weekStart: LocalDate,
    val weekEnd: LocalDate,
    val groups: List<MuscleGroupSets>,
    val totalSets: Int,
    val averageSets: Double,
    /** Groups without any set this week (empty when nothing was trained). */
    val untrained: List<MuscleGroup>,
    /** Groups with clearly more volume than the weekly average. */
    val highVolume: List<MuscleGroup>,
    /** Suggested focus for the rest of the week, or null when the week looks balanced. */
    val focus: MuscleGroup?,
    /** Exercises with working sets that matched no muscle group (shown for transparency). */
    val unmapped: List<String> = emptyList()
) {
    val hasData: Boolean get() = totalSets > 0
}

/** Monday of the calendar week that contains [date]. */
fun muscleWeekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** Lower-case, umlauts transliterated (ü -> ue ...), punctuation collapsed to single spaces. */
private fun normalizeExercise(name: String): String =
    name.lowercase(Locale.ROOT)
        .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()

/**
 * Rules are checked from top to bottom; the first matching rule wins (so "upright row" counts for
 * shoulders, not for the back, and "leg curl" counts for legs, not for the arms). Compound lifts can
 * count for two groups on purpose: dips -> chest + arms, deadlifts -> back + legs.
 */
/** Words that only describe cardio or mobility work; a name made only of these never counts as strength. */
private val CARDIO_WORDS = setOf(
    "rowing", "rower", "indoor", "machine", "ergometer", "ruderergometer", "rudern", "run", "running", "laufen", "jogging",
    "walk", "walking", "gehen", "spazieren", "ride", "riding", "bike", "cycling", "radfahren", "swim", "swimming",
    "schwimmen", "jump", "rope", "seilspringen", "hiit", "stretch", "stretching", "mobility", "yoga"
)

// Order matters: the first matching rule wins. Specific arm/leg/shoulder work is listed before the
// broad chest and back patterns so "Incline Dumbbell Curl" is arms, "Incline Dumbbell Row" is back and
// "Incline Dumbbell Press" stays chest.
private val MUSCLE_RULES: List<Pair<List<String>, List<MuscleGroup>>> = listOf(
    listOf(
        "plank", "crunch", "sit up", "situp", "bauch", "russian twist", "leg raise", "beinheben",
        "dead bug", "hollow", "mountain climber", "toe touch", "ab wheel"
    ) to listOf(MuscleGroup.CORE),
    // Close-grip bench and incline curls are arm work, not chest (checked before the chest rule).
    listOf(
        "close grip bench", "closegrip bench", "close grip", "enger bankdruecken", "engbankdruecken",
        "incline dumbbell curl", "incline db curl", "incline curl", "schraegbankcurl"
    ) to listOf(MuscleGroup.ARMS),
    listOf(
        "seated dumbbell press", "dumbbell shoulder press", "shoulder press", "schulterdruecken", "schulter",
        "overhead press", "ohp", "military press", "lateral raise", "seitheben", "seitenheben", "front raise", "frontheben",
        "arnold press", "upright row", "aufrechtes rudern", "rear delt", "reverse fly", "reverse butterfly",
        "face pull", "nackenheben", "nackendruecken", "landmine press", "shrug"
    ) to listOf(MuscleGroup.SHOULDERS),
    // Farmer's walks: grip, forearms, traps and trunk.
    listOf("farmer") to listOf(MuscleGroup.BACK, MuscleGroup.ARMS),
    listOf("dip") to listOf(MuscleGroup.CHEST, MuscleGroup.ARMS),
    // Deadlifts (incl. Romanian / stiff-leg / RDL) and good mornings hit back and legs; checked before legs/back.
    listOf(
        "deadlift", "kreuzheben", "romanian", "rumaenisch", "stiff leg", "stiffleg", "rdl", "good morning"
    ) to listOf(MuscleGroup.BACK, MuscleGroup.LEGS),
    listOf(
        "bench", "bankdruecken", "brustpresse", "chest press", "dumbbell press", "incline press", "incline dumbbell press",
        "incline db press", "incline bench", "db press", "fly", "fliegende", "butterfly", "push up", "pushup",
        "liegestuetz", "crossover", "pec deck", "schraegbank", "brust"
    ) to listOf(MuscleGroup.CHEST),
    listOf(
        "squat", "kniebeuge", "leg press", "beinpresse", "lunge", "ausfallschritt", "leg curl", "beincurl",
        "beinbeuger", "nordic curl", "nordic hamstring", "hamstring curl", "hamstring", "leg extension",
        "beinstrecker", "calf", "wade", "hip thrust", "glute", "step up", "kettlebell swing", "kb swing"
    ) to listOf(MuscleGroup.LEGS),
    listOf(
        "pull up", "pullup", "chin up", "chinup", "klimmzug", "klimmzuege", "lat pulldown", "lat pull", "pulldown", "latzug",
        "row", "rudern", "back extension", "rueckenstrecken", "hyperextension", "t bar", "ruecken"
    ) to listOf(MuscleGroup.BACK),
    // Arm isolation work last, so "Leg Curl" stays legs, "Nordic Curl" stays legs and "Upright Row" stays shoulders.
    listOf(
        "curl", "bizeps", "biceps", "trizeps", "triceps", "pushdown", "push down", "skull", "tate",
        "kickback", "hammer"
    ) to listOf(MuscleGroup.ARMS)
)

/**
 * Muscle groups worked by an exercise name (English or German, case-insensitive). Unknown names
 * (e.g. "Running", "Stretching") return an empty list and do not count toward the strength balance.
 */
/** Short keywords that must start a word, so "ruecken" does not match "druecken" (Trizepsdrücken). */
private val WORD_START_KEYWORDS = setOf("row", "dip", "fly", "ohp", "ruecken")

private fun matchesMuscleKeyword(n: String, keyword: String): Boolean =
    if (keyword in WORD_START_KEYWORDS) Regex("(^| )" + Regex.escape(keyword)).containsMatchIn(n)
    else n.contains(keyword)

fun muscleGroupsFor(exercise: String): List<MuscleGroup> {
    val n = normalizeExercise(exercise)
    if (n.isEmpty()) return emptyList()
    // Cardio and mobility work (e.g. "Rowing", "Rowing Machine", "Run") never counts as strength,
    // but a real lift with a cardio word ("Walking Lunge") keeps counting for its muscle group.
    if (n.split(' ').all { it in CARDIO_WORDS }) return emptyList()
    return MUSCLE_RULES.firstOrNull { (keywords, _) -> keywords.any { matchesMuscleKeyword(n, it) } }?.second.orEmpty()
}

/**
 * Balance of the week starting at [weekStart] (default: the Monday of [today]'s week). Only workouts
 * dated inside that week count. Every set with reps > 0 is one hard set for each group mapped to its
 * exercise. A group is "high volume" with at least 4 sets and twice the average of all six groups; the
 * suggested focus is the first untrained group, else the smallest group when clearly below average.
 */
fun weeklyMuscleBalance(
    workouts: List<Workout>,
    setsByWorkout: Map<Long, List<WorkoutSet>> = emptyMap(),
    today: LocalDate = LocalDate.now(),
    weekStart: LocalDate = muscleWeekStart(today)
): MuscleBalance {
    val weekEnd = weekStart.plusDays(6)
    val inWeek = workouts.filter { w ->
        val d = runCatching { LocalDate.parse(w.date) }.getOrNull() ?: return@filter false
        !d.isBefore(weekStart) && !d.isAfter(weekEnd)
    }
    val setCounts = MuscleGroup.entries.associateWith { 0 }.toMutableMap()
    val names = MuscleGroup.entries.associateWith { LinkedHashSet<String>() }.toMutableMap()
    val unmapped = LinkedHashSet<String>()
    var uniqueSets = 0
    val ordered = inWeek.sortedWith(compareBy<Workout> { it.startTs }.thenBy { it.date }.thenBy { it.id })
    for (w in ordered) {
        for (ex in exercisesFor(w, setsByWorkout[w.id].orEmpty())) {
            // Warm-up sets are stored but do not count as hard working sets.
            val sets = ex.sets.count { it.reps > 0 && !it.warmup }
            if (sets <= 0) continue
            uniqueSets += sets
            val groups = muscleGroupsFor(ex.name)
            if (groups.isEmpty()) {
                unmapped += ex.name.trim()
                continue
            }
            for (g in groups) {
                setCounts[g] = (setCounts[g] ?: 0) + sets
                names[g]?.add(ex.name.trim())
            }
        }
    }
    val groups = MuscleGroup.entries.map { g -> MuscleGroupSets(g, setCounts[g] ?: 0, names[g].orEmpty().toList()) }
    // totalSets counts each working set once (compound lifts were counted for two groups above).
    val total = uniqueSets
    if (total == 0) {
        return MuscleBalance(weekStart, weekEnd, groups, 0, 0.0, emptyList(), emptyList(), null, unmapped.toList())
    }
    val avg = total.toDouble() / MuscleGroup.entries.size
    val untrained = groups.filter { it.sets == 0 }.map { it.group }
    val high = groups.filter { it.sets >= 4 && it.sets >= avg * 2.0 }.sortedByDescending { it.sets }.map { it.group }
    val smallest = groups.minByOrNull { it.sets }
    val focus = untrained.firstOrNull() ?: smallest?.takeIf { it.sets < avg * 0.6 }?.group
    return MuscleBalance(weekStart, weekEnd, groups, total, avg, untrained, high, focus, unmapped.toList())
}
