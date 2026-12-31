package com.example.healthcoach

import androidx.lifecycle.viewModelScope
import com.example.healthcoach.data.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

// ---- training ----
fun MainViewModel.logWorkout(
    name: String, minutes: Int, kcal: Int, notes: String, daysAgo: Int, distanceKm: Double = 0.0,
    exercises: List<WorkoutExercise>? = null
) = viewModelScope.launch {
    val nowMs = System.currentTimeMillis()
    val day = LocalDate.now().minusDays(daysAgo.toLong())
    val start = if (daysAgo == 0) nowMs else day.atTime(LocalTime.now().withSecond(0).withNano(0))
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    Repo.addWorkout(
        ctx,
        Workout(
            id = (1L shl 42) + nowMs, date = day.toString(), startTs = start, name = name, type = "Workout",
            durationMin = minutes.coerceIn(0, 1440), distanceKm = distanceKm.coerceIn(0.0, 1000.0),
            kcal = kcal.coerceIn(0, 20_000).toDouble(), avgHr = 0.0,
            description = notes.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("; "), source = "manual"
        ),
        exercises
    )
    refreshDataIssues()
    messages.tryEmit(ctx.getString(R.string.data_workout_logged))
}
fun MainViewModel.updateWorkout(w: Workout, exercises: List<WorkoutExercise>? = null) = viewModelScope.launch {
    Repo.updateWorkout(ctx, w, exercises)
    refreshDataIssues()
    messages.tryEmit(ctx.getString(R.string.data_workout_updated))
}
fun MainViewModel.deleteWorkout(w: Workout) = viewModelScope.launch {
    Repo.deleteWorkout(ctx, w)
    refreshDataIssues()
}
fun MainViewModel.restoreWorkout(w: Workout, sets: List<WorkoutSet> = emptyList()) = viewModelScope.launch {
    Repo.restoreWorkout(ctx, w, sets)
    refreshDataIssues()
}

// ---- workout routines ----
fun MainViewModel.saveRoutine(name: String, items: String, supersets: List<List<String>> = emptyList()) = viewModelScope.launch {
    val clean = items.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    if (name.isBlank() || clean.isBlank()) return@launch
    val id = dao.addRoutine(Routine(name = name.trim().take(60), createdTs = System.currentTimeMillis(), items = clean))
    if (supersets.isNotEmpty()) RoutineSupersets.setForRoutine(Tokens(ctx), id, clean, supersets)
    dataEpoch.value += 1
    messages.tryEmit(ctx.getString(R.string.data_routine_saved, name.trim().take(40)))
}
fun MainViewModel.deleteRoutine(r: Routine) = viewModelScope.launch {
    dao.deleteRoutine(r.id)
    val t = Tokens(ctx)
    RoutinePlanner.removeRoutine(t, r.id)
    RoutineSupersets.removeRoutine(t, r.id)
    dataEpoch.value += 1
}
/**
 * Restores a deleted routine (undo). Optional [order], [schedule] and [supersets] put it back at its
 * old position, weekdays and superset links; without them the routine is restored without a plan.
 */
fun MainViewModel.restoreRoutine(
    r: Routine, order: List<Long>? = null, schedule: Map<Long, Set<Int>>? = null,
    supersets: List<List<String>>? = null
) = viewModelScope.launch {
    dao.restoreRoutines(listOf(r))
    val t = Tokens(ctx)
    if (order != null) RoutinePlanner.saveOrder(t, order)
    if (schedule != null) RoutinePlanner.saveSchedule(t, schedule)
    if (supersets != null) RoutineSupersets.setForRoutine(t, r.id, r.items, supersets)
    dataEpoch.value += 1
}
/** Renames a routine and replaces its exercise lines and superset links. */
fun MainViewModel.updateRoutine(
    r: Routine, name: String, items: String, supersets: List<List<String>> = emptyList()
) = viewModelScope.launch {
    val clean = items.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    if (name.isBlank() || clean.isBlank()) return@launch
    dao.updateRoutine(r.id, name.trim().take(60), clean)
    RoutineSupersets.setForRoutine(Tokens(ctx), r.id, clean, supersets)
    dataEpoch.value += 1
    messages.tryEmit(ctx.getString(R.string.data_routine_saved, name.trim().take(40)))
}
/** Adds a copy of a routine under the next free name ("Name 2", "Name 3", ...), including its supersets. */
fun MainViewModel.duplicateRoutine(r: Routine) = viewModelScope.launch {
    val existing = runCatching { dao.allRoutines().map { it.name.trim().lowercase(Locale.ROOT) }.toSet() }.getOrDefault(emptySet())
    val base = r.name.trim().replace(Regex("""\s+\d+$"""), "").ifBlank { r.name.trim() }
    var n = 2
    var candidate = "$base $n".take(60)
    while (candidate.lowercase(Locale.ROOT) in existing && n < 1000) {
        n++
        candidate = "$base $n".take(60)
    }
    val newId = dao.addRoutine(Routine(name = candidate, createdTs = System.currentTimeMillis(), items = r.items))
    RoutineSupersets.copyRoutine(Tokens(ctx), r.id, newId)
    dataEpoch.value += 1
    messages.tryEmit(ctx.getString(R.string.data_routine_saved, candidate.take(40)))
}

/**
 * Adds all routines of a starter plan (with localized names) and schedules its weekdays. Existing
 * routines keep their data; overlapping weekdays move to the new plan so each day has one routine.
 */
fun MainViewModel.saveStarterPlan(planId: String, names: List<String>) = viewModelScope.launch {
    val plan = starterPlan(planId) ?: return@launch
    val templates = starterPlanRoutines(planId, names, System.currentTimeMillis())
    if (templates.isEmpty()) return@launch
    val existing = runCatching { dao.allRoutines() }.getOrDefault(emptyList())
    val t = Tokens(ctx)
    val order = RoutinePlanner.ordered(existing, RoutinePlanner.order(t)).map { it.id }.toMutableList()
    val schedule = RoutinePlanner.schedule(t).toMutableMap()
    val usedNames = existing.map { it.name.trim().lowercase(Locale.ROOT) }.toMutableSet()
    var added = 0
    templates.forEachIndexed { i, raw ->
        var name = raw.name
        var n = 2
        while (name.lowercase(Locale.ROOT) in usedNames && n < 1000) {
            name = "${raw.name} $n".take(60)
            n++
        }
        usedNames += name.lowercase(Locale.ROOT)
        val id = dao.addRoutine(raw.copy(name = name))
        order += id
        val days = plan.routines.getOrNull(i)?.days.orEmpty().filter { it in 1..7 }.toSet()
        if (days.isNotEmpty()) {
            for ((otherId, otherDays) in schedule.toList()) {
                if (otherId != id) {
                    val left = otherDays - days
                    if (left.isEmpty()) schedule.remove(otherId) else schedule[otherId] = left
                }
            }
            schedule[id] = days
        }
        added++
    }
    RoutinePlanner.saveOrder(t, order)
    RoutinePlanner.saveSchedule(t, schedule)
    dataEpoch.value += 1
    messages.tryEmit(ctx.getString(R.string.t5_template_added, added))
}

/** Moves a routine up (-1) or down (+1), saves the new order and returns it for the UI state. */
fun MainViewModel.moveRoutine(routines: List<Routine>, order: List<Long>, r: Routine, direction: Int): List<Long> {
    val next = RoutinePlanner.move(routines, order, r.id, direction)
    RoutinePlanner.saveOrder(Tokens(ctx), next)
    return next
}

/** Saves the planned weekdays (ISO 1..7) for one routine; an empty set removes the plan. */
fun MainViewModel.setRoutineSchedule(routineId: Long, days: Set<Int>): Map<Long, Set<Int>> {
    val tokens = Tokens(ctx)
    val next = RoutinePlanner.withDays(RoutinePlanner.schedule(tokens), routineId, days)
    RoutinePlanner.saveSchedule(tokens, next)
    return next
}

// ---- favorites / templates / voice / backup ----
fun MainViewModel.saveFavorite(name: String, kcal: Double, protein: Double, carbs: Double, fat: Double, fiber: Double) = viewModelScope.launch {
    val clean = name.trim().take(60)
    if (clean.isEmpty()) return@launch
    val values = CustomFood(
        name = clean, kcal = kcal.dec1(), protein = protein.dec1(), carbs = carbs.dec1(),
        fat = fat.dec1(), fiber = fiber.dec1()
    )
    // Saving the same name again updates the existing favorite instead of adding a duplicate.
    val existing = runCatching { dao.customFoodsNow().firstOrNull { it.name.equals(clean, ignoreCase = true) } }.getOrNull()
    if (existing != null) {
        dao.restoreCustom(listOf(existing.copy(kcal = values.kcal, protein = values.protein, carbs = values.carbs, fat = values.fat, fiber = values.fiber)))
    } else {
        dao.addCustom(values)
    }
}
fun MainViewModel.deleteCustom(c: CustomFood) = viewModelScope.launch { dao.deleteCustom(c.id) }
fun MainViewModel.restoreCustom(c: CustomFood) = viewModelScope.launch { dao.restoreCustom(listOf(c)) }
fun MainViewModel.setCustomFavorite(c: CustomFood, fav: Boolean) = viewModelScope.launch { dao.setCustomFavorite(c.id, fav) }

fun MainViewModel.saveTemplate(name: String, meal: String, entries: List<Food>) = viewModelScope.launch {
    val dishNames = runCatching { dao.allDishes().associate { it.id to it.name } }.getOrDefault(emptyMap())
    dao.addTemplate(MealTemplate(name = name, meal = meal, items = encodeItems(entries, dishNames)))
    messages.tryEmit(ctx.getString(R.string.data_template_saved, name))
}
fun MainViewModel.applyTemplate(t: MealTemplate) = viewModelScope.launch {
    val date = selectedDate.value.toString()
    val items = decodeTemplate(t.items)
    val dishIds = HashMap<String, Long>()
    items.forEach { (f, dName) ->
        var dishId = 0L
        if (dName.isNotBlank()) {
            dishId = dishIds.getOrPut(dName) {
                val group = items.filter { it.second == dName }.map { it.first }
                dao.addDish(
                    Dish(
                        date = date, meal = t.meal, name = dName, grams = group.sumOf { it.grams },
                        createdTs = System.currentTimeMillis()
                    )
                )
            }
        }
        Repo.addFood(ctx, f.copy(id = 0, date = date, meal = t.meal, dishId = dishId, hcId = null))
    }
    refreshDataIssues()
    messages.tryEmit(ctx.getString(R.string.data_template_applied, items.size, t.name))
}
fun MainViewModel.deleteTemplate(t: MealTemplate) = viewModelScope.launch { dao.deleteTemplate(t.id) }
fun MainViewModel.restoreTemplate(t: MealTemplate) = viewModelScope.launch { dao.restoreTemplates(listOf(t)) }
