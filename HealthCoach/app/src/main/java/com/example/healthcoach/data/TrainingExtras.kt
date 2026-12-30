package com.example.healthcoach.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.Locale
import kotlin.math.roundToInt

/** Per-exercise notes/cues (stored in Tokens as JSON, keyed by the lower-case exercise name). */
object ExerciseNotes {
    const val KEY = "exercise_notes"
    const val MAX = 120
    const val MAX_LEN = 300

    /** Single-line note text, trimmed and capped to [MAX_LEN] characters. */
    fun norm(text: String): String = text.trim().replace(Regex("\\s+"), " ").take(MAX_LEN)

    fun load(tokens: Tokens): Map<String, String> = decode(tokens.str(KEY))

    fun save(tokens: Tokens, notes: Map<String, String>) = tokens.put(KEY, encode(notes))

    fun encode(notes: Map<String, String>): String = buildJsonArray {
        notes.entries.mapNotNull { (k, v) ->
            val key = k.trim().lowercase(Locale.ROOT)
            val note = norm(v)
            if (key.isEmpty() || note.isEmpty()) null else key to note
        }.sortedBy { it.first }.takeLast(MAX).forEach { (k, v) ->
            add(buildJsonObject { put("e", k); put("n", v) })
        }
    }.toString()

    fun decode(text: String?): Map<String, String> {
        if (text.isNullOrBlank()) return emptyMap()
        return runCatching {
            Json.parseToJsonElement(text).jsonArray.mapNotNull { el ->
                val o = el.jsonObject
                val key = o["e"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val note = norm(o["n"]?.jsonPrimitive?.contentOrNull.orEmpty())
                if (key.isEmpty() || note.isEmpty()) null else key to note
            }.takeLast(MAX).toMap()
        }.getOrDefault(emptyMap())
    }

    /** Note text for [exercise] (case-insensitive), or "" when none is stored. */
    fun noteFor(notes: Map<String, String>, exercise: String): String =
        notes[ExerciseGoals.keyOf(exercise)].orEmpty()

    /** Adds, replaces or (for blank text) removes the note of [exercise]. */
    fun withNote(notes: Map<String, String>, exercise: String, note: String): Map<String, String> {
        val key = ExerciseGoals.keyOf(exercise)
        if (key.isEmpty()) return notes
        val clean = norm(note)
        return if (clean.isEmpty()) notes - key else notes + (key to clean)
    }
}

/** Weight of a drop set: [factor] of the working weight, rounded to 0.5 kg; 0 for bodyweight. */
fun dropWeightKg(weightKg: Double, factor: Double = 0.8): Double {
    if (weightKg <= 0.0 || !weightKg.isFinite()) return 0.0
    val f = factor.coerceIn(0.1, 1.0)
    return ((weightKg * f) * 2.0).roundToInt() / 2.0
}

/**
 * Superset groups of a routine, stored in [Tokens] (routine id -> list of exercise-name groups).
 * The routine text format stays untouched; names are matched case-insensitively when the routine
 * starts live, and unknown names are dropped when the routine is edited.
 */
object RoutineSupersets {
    const val KEY = "routine_supersets"
    const val MAX_GROUPS = 20

    /** Trims names, removes duplicates, drops groups with fewer than two exercises. */
    fun clean(groups: List<List<String>>): List<List<String>> {
        val out = ArrayList<List<String>>()
        for (g in groups) {
            val seen = HashSet<String>()
            val list = ArrayList<String>()
            for (raw in g) {
                val name = raw.trim().replace(Regex("\\s+"), " ").take(60)
                val key = name.lowercase(Locale.ROOT)
                if (name.isNotEmpty() && seen.add(key)) list += name
            }
            if (list.size >= 2) out += list
            if (out.size >= MAX_GROUPS) break
        }
        return out
    }

    /** Keeps only groups whose names occur in the routine [items]. */
    fun cleanForItems(groups: List<List<String>>, items: String): List<List<String>> {
        val names = routineToLiveExercises(items).map { it.name.trim().lowercase(Locale.ROOT) }.toSet()
        if (names.isEmpty()) return emptyList()
        return clean(groups.map { g -> g.filter { it.trim().lowercase(Locale.ROOT) in names } })
    }

    fun encodeGroups(groups: List<List<String>>): String = buildJsonArray {
        clean(groups).forEach { g -> add(buildJsonArray { g.forEach { add(JsonPrimitive(it)) } }) }
    }.toString()

    fun decodeGroups(text: String?): List<List<String>> {
        if (text.isNullOrBlank()) return emptyList()
        return runCatching {
            val parsed = Json.parseToJsonElement(text).jsonArray.mapNotNull { el ->
                runCatching { el.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull } }.getOrNull()
            }
            clean(parsed)
        }.getOrDefault(emptyList())
    }

    fun load(tokens: Tokens): Map<Long, List<List<String>>> {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyMap()
        return runCatching {
            Json.parseToJsonElement(raw).jsonObject.mapNotNull { (k, v) ->
                val id = k.trim().toLongOrNull() ?: return@mapNotNull null
                val parsed = runCatching {
                    v.jsonArray.mapNotNull { el ->
                        runCatching { el.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull } }.getOrNull()
                    }
                }.getOrDefault(emptyList())
                val groups = clean(parsed)
                if (groups.isEmpty()) null else id to groups
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    fun save(tokens: Tokens, map: Map<Long, List<List<String>>>) {
        val json = buildJsonObject {
            map.toSortedMap().forEach { (id, groups) ->
                val clean = clean(groups)
                if (clean.isEmpty()) return@forEach
                put(id.toString(), buildJsonArray {
                    clean.forEach { g -> add(buildJsonArray { g.forEach { add(JsonPrimitive(it)) } }) }
                })
            }
        }.toString()
        tokens.put(KEY, json)
    }

    fun forRoutine(tokens: Tokens, id: Long): List<List<String>> = load(tokens)[id].orEmpty()

    fun setForRoutine(tokens: Tokens, id: Long, groups: List<List<String>>) {
        val map = load(tokens).toMutableMap()
        val clean = clean(groups)
        if (clean.isEmpty()) map.remove(id) else map[id] = clean
        save(tokens, map)
    }

    fun setForRoutine(tokens: Tokens, id: Long, items: String, groups: List<List<String>>) {
        setForRoutine(tokens, id, cleanForItems(groups, items))
    }

    fun removeRoutine(tokens: Tokens, id: Long) {
        val map = load(tokens)
        if (id !in map) return
        save(tokens, map - id)
    }

    fun copyRoutine(tokens: Tokens, fromId: Long, toId: Long) {
        if (fromId == toId) return
        val groups = load(tokens)[fromId].orEmpty()
        if (groups.isNotEmpty()) setForRoutine(tokens, toId, groups)
    }
}

/** True when [a] and [b] are in the same superset group of a routine (case-insensitive). */
fun supersetsLinked(groups: List<List<String>>, a: String, b: String): Boolean {
    val ka = ExerciseGoals.keyOf(a)
    val kb = ExerciseGoals.keyOf(b)
    if (ka.isEmpty() || kb.isEmpty() || ka == kb) return false
    return groups.any { g ->
        val keys = g.map { ExerciseGoals.keyOf(it) }
        ka in keys && kb in keys
    }
}

/**
 * Toggles the superset link between [prev] and [next]: linked pairs are separated, an unlinked
 * [next] joins the group of [prev] (or both form a new group, or the two groups merge).
 * Returns cleaned groups.
 */
fun supersetsToggled(groups: List<List<String>>, prev: String, next: String): List<List<String>> {
    val kp = ExerciseGoals.keyOf(prev)
    val kn = ExerciseGoals.keyOf(next)
    val pName = prev.trim().take(60)
    val nName = next.trim().take(60)
    if (kp.isEmpty() || kn.isEmpty() || kp == kn) return RoutineSupersets.clean(groups)
    if (supersetsLinked(groups, prev, next)) {
        // Separate at the boundary between prev and next: both sides stay as their own groups (if >= 2).
        val out = ArrayList<List<String>>()
        for (g in groups) {
            val keys = g.map { ExerciseGoals.keyOf(it) }
            val ip = keys.indexOf(kp)
            val inx = keys.indexOf(kn)
            when {
                ip < 0 || inx < 0 -> out += g
                ip < inx -> {
                    out += g.subList(0, ip + 1)
                    out += g.subList(inx, g.size)
                }
                inx < ip -> {
                    out += g.subList(0, inx + 1)
                    out += g.subList(ip, g.size)
                }
                else -> out += g.filter { ExerciseGoals.keyOf(it) != kn }
            }
        }
        return RoutineSupersets.clean(out)
    }
    val prevGroup = groups.firstOrNull { g -> g.any { ExerciseGoals.keyOf(it) == kp } }
    val nextGroup = groups.firstOrNull { g -> g.any { ExerciseGoals.keyOf(it) == kn } }
    val out = ArrayList<List<String>>()
    when {
        prevGroup != null && nextGroup != null -> {
            val merged = (prevGroup + nextGroup).distinctBy { ExerciseGoals.keyOf(it) }
            groups.forEach { g ->
                when (g) {
                    prevGroup -> out += merged
                    nextGroup -> Unit
                    else -> out += g
                }
            }
        }
        prevGroup != null -> groups.forEach { g -> out += if (g === prevGroup) g + nName else g }
        nextGroup != null -> groups.forEach { g -> out += if (g === nextGroup) g + pName else g }
        else -> {
            out += groups
            out += listOf(pName, nName)
        }
    }
    return RoutineSupersets.clean(out)
}

/**
 * Keeps only superset links whose members are neighbours in [order] (the current routine order).
 * Moving an exercise out of a group splits the group into its remaining adjacent runs.
 */
fun supersetsAligned(groups: List<List<String>>, order: List<String>): List<List<String>> {
    val index = HashMap<String, Int>()
    order.forEachIndexed { i, n ->
        val key = ExerciseGoals.keyOf(n)
        if (key.isNotEmpty() && key !in index) index[key] = i
    }
    val out = ArrayList<List<String>>()
    for (g in RoutineSupersets.clean(groups)) {
        // Sort by the current exercise order first, so a group list saved in another order still aligns.
        val members = g.mapNotNull { name ->
            index[ExerciseGoals.keyOf(name)]?.let { it to name }
        }.sortedBy { it.first }
        var run = ArrayList<String>()
        var last = Int.MIN_VALUE
        fun flush() {
            if (run.size >= 2) out += run
            run = ArrayList()
        }
        for ((idx, name) in members) {
            if (last != Int.MIN_VALUE && idx == last + 1) run += name
            else { flush(); run += name }
            last = idx
        }
        flush()
    }
    return RoutineSupersets.clean(out)
}
