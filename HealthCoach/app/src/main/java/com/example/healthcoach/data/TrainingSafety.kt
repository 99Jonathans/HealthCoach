package com.example.healthcoach.data

import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/** User-reported training flag: pain or a stalled/missed lift. [kind] = "pain" | "stall". */
data class TrainingFlag(
    val id: String,
    val date: String,
    val exercise: String,
    val kind: String,
    val note: String = "",
    val createdTs: Long = 0
)

/** A lift whose recent best estimated one-rep max has not improved. */
data class StallInfo(
    val exercise: String,
    val lastDate: String,
    val sessions: Int,
    val bestE1Rm: Double,
    val latestE1Rm: Double
)

/** Encrypted-token storage for training flags (JSON, max [MAX] entries). */
object TrainingFlags {
    const val KEY = "training_flags"
    const val MAX = 50

    private fun encode(f: TrainingFlag): JsonObject = buildJsonObject {
        put("id", f.id)
        put("date", f.date)
        put("exercise", f.exercise)
        put("kind", f.kind)
        put("note", f.note)
        put("createdTs", f.createdTs)
    }

    private fun str(o: JsonObject, k: String): String = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun clean(f: TrainingFlag): TrainingFlag? {
        val kind = when (f.kind.trim().lowercase(Locale.ROOT)) {
            "pain" -> "pain"
            "stall" -> "stall"
            else -> return null
        }
        val id = f.id.trim().take(80)
        val exercise = f.exercise.trim().replace(Regex("\\s+"), " ").take(60)
        val date = f.date.trim()
        if (id.isEmpty() || exercise.isEmpty()) return null
        if (runCatching { LocalDate.parse(date) }.isFailure) return null
        return f.copy(
            id = id, date = date, exercise = exercise, kind = kind,
            note = f.note.trim().take(300), createdTs = f.createdTs.coerceAtLeast(0L)
        )
    }

    fun load(tokens: Tokens): List<TrainingFlag> {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyList()
        val arr = runCatching { Json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            clean(
                TrainingFlag(
                    id = str(o, "id"), date = str(o, "date"), exercise = str(o, "exercise"),
                    kind = str(o, "kind"), note = str(o, "note"),
                    createdTs = (o["createdTs"] as? JsonPrimitive)?.longOrNull ?: 0L
                )
            )
        }.takeLast(MAX)
    }

    fun save(tokens: Tokens, flags: List<TrainingFlag>) {
        val clean = flags.mapNotNull(::clean).distinctBy { it.id }.takeLast(MAX)
        val json = buildJsonArray { clean.forEach { add(encode(it)) } }.toString()
        tokens.put(KEY, json)
    }

    /** Adds [flag] (generating an id when blank and replacing an existing entry with the same id). */
    fun add(tokens: Tokens, flag: TrainingFlag): List<TrainingFlag> {
        val generated = flag.id.trim().ifBlank {
            val kind = flag.kind.trim().lowercase(Locale.ROOT).ifBlank { "flag" }
            val slug = flag.exercise.trim().lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-')
            val ts = flag.createdTs.takeIf { it > 0L } ?: System.currentTimeMillis()
            "$kind-${slug.ifBlank { "exercise" }}-$ts"
        }
        val clean = clean(flag.copy(id = generated)) ?: return load(tokens)
        val next = (load(tokens).filterNot { it.id == clean.id } + clean).takeLast(MAX)
        save(tokens, next)
        return load(tokens)
    }

    fun remove(tokens: Tokens, id: String): List<TrainingFlag> {
        val next = load(tokens).filterNot { it.id == id }
        save(tokens, next)
        return load(tokens)
    }
}

/**
 * Finds lifts that have stopped progressing: at least [minSessions] sessions on distinct dates, and either
 * the latest two sessions are both at least 2 % below the best before them, or the last three sessions
 * show no rise (latest not more than 0.5 % over the earliest of those three). Bodyweight sets are ignored.
 */
fun stalledLifts(
    workouts: List<Workout>,
    setsByWorkout: Map<Long, List<WorkoutSet>>,
    minSessions: Int = 3,
    today: LocalDate? = null
): List<StallInfo> {
    val need = minSessions.coerceAtLeast(2)
    data class Session(val date: String, val startTs: Long, val e1rm: Double)
    // Production passes today so a flat lift from months ago is not shown as a current stall.
    val recentFrom = today?.minusDays(30)?.toString()
    val relevant = if (today != null && recentFrom != null) {
        workouts.filter { it.date >= recentFrom && it.date <= today.toString() }
    } else workouts

    val byExercise = LinkedHashMap<String, Pair<String, MutableList<Session>>>()
    relevant.sortedWith(compareBy<Workout> { it.date }.thenBy { it.startTs }).forEach { w ->
        exercisesFor(w, setsByWorkout[w.id].orEmpty()).forEach { ex ->
            // Warm-up sets never count for stall detection.
            val best = ex.sets.filter { it.weight > 0.0 && it.reps > 0 && !it.warmup }
                .maxOfOrNull { it.weight * (1.0 + it.reps / 30.0) } ?: return@forEach
            val key = ex.name.trim().lowercase(Locale.ROOT)
            if (key.isEmpty()) return@forEach
            byExercise.getOrPut(key) { ex.name.trim() to mutableListOf() }.second += Session(w.date, w.startTs, best)
        }
    }
    return byExercise.values.mapNotNull { (name, sessions) ->
        if (sessions.size < need) return@mapNotNull null
        val sorted = sessions.sortedWith(compareBy<Session> { it.date }.thenBy { it.startTs })
        if (sorted.map { it.date }.distinct().size < need) return@mapNotNull null
        val latestTwo = sorted.takeLast(2)
        val earlier = sorted.dropLast(2)
        val bestBefore = earlier.maxOfOrNull { it.e1rm } ?: return@mapNotNull null
        val falling = latestTwo.all { it.e1rm <= bestBefore * 0.98 + 1e-9 }
        val lastThree = sorted.takeLast(3)
        val flat = lastThree.last().e1rm <= lastThree.first().e1rm * 1.005 + 1e-9
        if (!falling && !flat) return@mapNotNull null
        StallInfo(
            exercise = name,
            lastDate = sorted.last().date,
            sessions = sorted.size,
            bestE1Rm = sorted.maxOf { it.e1rm },
            latestE1Rm = sorted.last().e1rm
        )
    }.sortedBy { it.exercise.lowercase(Locale.ROOT) }
}

/** A lighter, lower-demand alternative for common lifts (returned name is English). */
fun suggestedSwap(exercise: String): String? {
    val e = exercise.trim().lowercase(Locale.ROOT)
    if (e.isEmpty()) return null
    return when {
        e.contains("bench") || e.contains("bankdrück") || e.contains("bankdrueck") -> "Machine chest press"
        e.contains("squat") || e.contains("kniebeuge") -> "Leg press"
        e.contains("deadlift") || e.contains("kreuzheben") -> "Glute bridge"
        e.contains("overhead press") || e.contains("shoulder press") || e.contains("military press") ||
            e.contains("schulterdrück") || e.contains("schulterdrueck") -> "Seated dumbbell press"
        e.contains("barbell row") || e.contains("pendlay row") || e.contains("langhantelrudern") ||
            e.contains("rudern") || e == "row" -> "Cable row"
        e.contains("pull-up") || e.contains("pull up") || e.contains("pullup") || e.contains("klimmzug") -> "Lat pulldown"
        e.contains("run") || e.contains("jog") || e.contains("lauf") -> "Brisk walking or cycling"
        else -> null
    }
}

/** True when a stall exists or a pain flag was reported today or within the last 14 days. */
fun offerLighterWeek(flags: List<TrainingFlag>, stalls: List<StallInfo>, today: LocalDate = LocalDate.now()): Boolean {
    if (stalls.isNotEmpty()) return true
    return flags.any { f ->
        if (f.kind != "pain") return@any false
        val d = runCatching { LocalDate.parse(f.date) }.getOrNull() ?: return@any false
        ChronoUnit.DAYS.between(d, today) in 0..14
    }
}
