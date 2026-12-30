package com.example.healthcoach.data

import com.example.healthcoach.Targets
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate

/** Measurable weekly commitments that the app can track from local data. */
enum class FocusKind { PROTEIN_DAYS, WORKOUTS, WATER_DAYS, SLEEP_NIGHTS, STEPS_DAYS }

data class FocusItem(val kind: FocusKind, val target: Int)

/** At most two commitments for one Monday-based week. */
data class WeeklyFocus(val weekStart: String, val items: List<FocusItem>)

data class FocusResult(val item: FocusItem, val current: Int, val done: Boolean)

private fun focusWeekStart(day: LocalDate): LocalDate = weekStart(day)

/**
 * Proposes up to two measurable commitments for the coming week from the last seven days and the user's
 * goals. A goal that is already met (for example the weekly workout goal) is not proposed again.
 * Priorities: training, protein, water, sleep, steps.
 */
fun proposeWeeklyFocus(
    today: LocalDate,
    daily: List<Daily>,
    workouts: List<Workout>,
    food: List<Food>,
    water: List<WaterEntry>,
    targets: Targets,
    waterGoal: Int,
    sleepGoal: Long,
    workoutGoal: Int,
    stepGoal: Int
): List<FocusItem> {
    val from = today.minusDays(6).toString()
    val to = today.toString()
    fun inRange(d: String) = d >= from && d <= to

    val items = mutableListOf<FocusItem>()

    if (workoutGoal > 0) {
        // Same range as the weekly workout goal (1..14), so a high goal is not capped at 7 and marked done early.
        val target = workoutGoal.coerceIn(1, 14)
        val current = workouts.count { inRange(it.date) }
        if (current < target) items += FocusItem(FocusKind.WORKOUTS, target)
    }

    if (targets.protein > 0) {
        val hitDays = food.filter { inRange(it.date) && !it.planned }.groupBy { it.date }
            .values.count { list -> list.sumOf { it.protein } >= targets.protein }
        if (hitDays < 5) items += FocusItem(FocusKind.PROTEIN_DAYS, 5)
    }

    if (waterGoal > 0) {
        val hitDays = water.filter { inRange(it.date) }.groupBy { it.date }
            .values.count { list -> list.sumOf { it.amountMl } >= waterGoal }
        if (hitDays < 5) items += FocusItem(FocusKind.WATER_DAYS, 5)
    }

    val effectiveSleepGoal = sleepGoal.takeIf { it > 0 } ?: 480L
    val sleepDays = daily.filter { inRange(it.date) && it.sleepMin >= effectiveSleepGoal }
        .map { it.date }.distinct().size
    if (sleepDays < 5) items += FocusItem(FocusKind.SLEEP_NIGHTS, 5)

    if (stepGoal > 0) {
        val stepDays = daily.filter { inRange(it.date) && it.steps >= stepGoal.toLong() }
            .map { it.date }.distinct().size
        if (stepDays < 5) items += FocusItem(FocusKind.STEPS_DAYS, 5)
    }

    return items.distinctBy { it.kind }.take(2)
}

/**
 * Counts how often each commitment of [focus] was met inside its week, from [weekStart] through
 * [through] (never past Sunday). Weeks start on Monday.
 */
fun evaluateWeeklyFocus(
    focus: WeeklyFocus,
    through: LocalDate,
    daily: List<Daily>,
    workouts: List<Workout>,
    food: List<Food>,
    water: List<WaterEntry>,
    targets: Targets,
    waterGoal: Int,
    sleepGoal: Long,
    stepGoal: Int
): List<FocusResult> {
    val start = runCatching { LocalDate.parse(focus.weekStart) }.getOrNull()
    if (start == null) return focus.items.map { FocusResult(it, 0, false) }
    val end = minOf(through, start.plusDays(6))
    if (end.isBefore(start)) return focus.items.map { FocusResult(it, 0, false) }
    val from = start.toString()
    val to = end.toString()
    fun inRange(d: String) = d >= from && d <= to

    val eatenByDay = food.filter { inRange(it.date) && !it.planned }.groupBy { it.date }
    val waterByDay = water.filter { inRange(it.date) }.groupBy { it.date }
    val effectiveSleepGoal = sleepGoal.takeIf { it > 0 } ?: 480L

    return focus.items.map { item ->
        val current = when (item.kind) {
            FocusKind.PROTEIN_DAYS ->
                if (targets.protein > 0) eatenByDay.values.count { list -> list.sumOf { it.protein } >= targets.protein }
                else 0
            FocusKind.WORKOUTS -> workouts.count { inRange(it.date) }
            FocusKind.WATER_DAYS ->
                if (waterGoal > 0) waterByDay.values.count { list -> list.sumOf { it.amountMl } >= waterGoal }
                else 0
            FocusKind.SLEEP_NIGHTS ->
                daily.filter { inRange(it.date) && it.sleepMin >= effectiveSleepGoal }.map { it.date }.distinct().size
            FocusKind.STEPS_DAYS ->
                if (stepGoal > 0) daily.filter { inRange(it.date) && it.steps >= stepGoal.toLong() }
                    .map { it.date }.distinct().size
                else 0
        }
        FocusResult(item, current, current >= item.target.coerceAtLeast(1))
    }
}

/**
 * Persists the current and previous weekly focus as compact JSON in the encrypted token store.
 * Saving a focus for a newer week archives the old current focus as the previous one.
 */
object WeeklyFocusStore {
    const val CURRENT = "weekly_focus_current"
    const val PREVIOUS = "weekly_focus_prev"

    fun loadCurrent(tokens: Tokens): WeeklyFocus? = decode(tokens.str(CURRENT))
    fun loadPrevious(tokens: Tokens): WeeklyFocus? = decode(tokens.str(PREVIOUS))

    fun saveCurrent(tokens: Tokens, focus: WeeklyFocus) {
        val clean = sanitize(focus)
        val old = loadCurrent(tokens)
        if (old != null && old.weekStart > clean.weekStart) return // never replace a newer week with an older one
        if (old != null && old.weekStart < clean.weekStart) {
            val prev = loadPrevious(tokens)
            if (prev == null || prev.weekStart < old.weekStart) savePrevious(tokens, old)
        }
        tokens.put(CURRENT, encode(clean))
    }

    fun savePrevious(tokens: Tokens, focus: WeeklyFocus) {
        tokens.put(PREVIOUS, encode(sanitize(focus)))
    }

    /**
     * Moves a current focus from an earlier week into the previous slot when the calendar week has
     * advanced. Returns the previous focus (the one to review in the new week), or null.
     */
    fun rollover(tokens: Tokens, today: LocalDate): WeeklyFocus? {
        val thisWeek = focusWeekStart(today).toString()
        val current = loadCurrent(tokens)
        if (current != null && current.weekStart < thisWeek) {
            val prev = loadPrevious(tokens)
            if (prev == null || prev.weekStart < current.weekStart) savePrevious(tokens, current)
            tokens.put(CURRENT, "")
        }
        return loadPrevious(tokens)
    }

    private fun sanitize(focus: WeeklyFocus): WeeklyFocus {
        val week = runCatching { LocalDate.parse(focus.weekStart).toString() }.getOrDefault(focus.weekStart)
        val items = focus.items
            .filter { it.target > 0 }
            .map { it.copy(target = it.target.coerceAtMost(1000)) }
            .distinctBy { it.kind }
            .take(2)
        return WeeklyFocus(week, items)
    }

    private fun encode(focus: WeeklyFocus): String = buildJsonObject {
        put("weekStart", focus.weekStart)
        put("items", buildJsonArray {
            focus.items.forEach { item ->
                add(buildJsonObject {
                    put("kind", item.kind.name)
                    put("target", item.target)
                })
            }
        })
    }.toString()

    private fun decode(raw: String?): WeeklyFocus? {
        if (raw.isNullOrBlank()) return null
        val root = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val weekString = (root["weekStart"] as? JsonPrimitive)?.content ?: return null
        val week = runCatching { LocalDate.parse(weekString).toString() }.getOrNull() ?: return null
        val array = root["items"] as? JsonArray ?: return null
        val items = array.mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            val kindName = (o["kind"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val kind = runCatching { FocusKind.valueOf(kindName) }.getOrNull() ?: return@mapNotNull null
            val target = (o["target"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            if (target <= 0) null else FocusItem(kind, target.coerceAtMost(1000))
        }.distinctBy { it.kind }.take(2)
        return WeeklyFocus(week, items)
    }
}
