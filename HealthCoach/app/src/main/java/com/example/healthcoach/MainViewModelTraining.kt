package com.example.healthcoach

import androidx.lifecycle.viewModelScope
import com.example.healthcoach.data.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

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
            durationMin = minutes, distanceKm = distanceKm.coerceIn(0.0, 1000.0), kcal = kcal.toDouble(), avgHr = 0.0,
            description = notes.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("; "), source = "manual"
        ),
        exercises
    )
    refreshDataIssues()
    messages.tryEmit(ctx.getString(R.string.data_workout_logged))
}
fun MainViewModel.updateWorkout(w: Workout) = viewModelScope.launch {
    Repo.updateWorkout(ctx, w)
    refreshDataIssues()
    messages.tryEmit(ctx.getString(R.string.data_workout_updated))
}
fun MainViewModel.deleteWorkout(w: Workout) = viewModelScope.launch {
    Repo.deleteWorkout(ctx, w)
    refreshDataIssues()
}
fun MainViewModel.restoreWorkout(w: Workout) = viewModelScope.launch {
    Repo.restoreWorkout(ctx, w)
    refreshDataIssues()
}

// ---- workout routines ----
fun MainViewModel.saveRoutine(name: String, items: String) = viewModelScope.launch {
    val clean = items.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    if (name.isBlank() || clean.isBlank()) return@launch
    dao.addRoutine(Routine(name = name.trim().take(60), createdTs = System.currentTimeMillis(), items = clean))
    messages.tryEmit(ctx.getString(R.string.data_routine_saved, name.trim().take(40)))
}
fun MainViewModel.deleteRoutine(r: Routine) = viewModelScope.launch { dao.deleteRoutine(r.id) }
fun MainViewModel.restoreRoutine(r: Routine) = viewModelScope.launch { dao.restoreRoutines(listOf(r)) }
/** Renames a routine and replaces its exercise lines. */
fun MainViewModel.updateRoutine(r: Routine, name: String, items: String) = viewModelScope.launch {
    val clean = items.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    if (name.isBlank() || clean.isBlank()) return@launch
    dao.updateRoutine(r.id, name.trim().take(60), clean)
    messages.tryEmit(ctx.getString(R.string.data_routine_saved, name.trim().take(40)))
}
/** Adds a copy of a routine under a new name. */
fun MainViewModel.duplicateRoutine(r: Routine) = viewModelScope.launch {
    dao.addRoutine(Routine(name = (r.name + " 2").take(60), createdTs = System.currentTimeMillis(), items = r.items))
    messages.tryEmit(ctx.getString(R.string.data_routine_saved, (r.name + " 2").take(40)))
}

// ---- favorites / templates / voice / backup ----
fun MainViewModel.saveFavorite(name: String, kcal: Int, protein: Int, carbs: Int, fat: Int, fiber: Int) = viewModelScope.launch {
    dao.addCustom(CustomFood(name = name, kcal = kcal, protein = protein, carbs = carbs, fat = fat, fiber = fiber))
}
fun MainViewModel.deleteCustom(c: CustomFood) = viewModelScope.launch { dao.deleteCustom(c.id) }
fun MainViewModel.restoreCustom(c: CustomFood) = viewModelScope.launch { dao.restoreCustom(listOf(c)) }
fun MainViewModel.setCustomFavorite(c: CustomFood, fav: Boolean) = viewModelScope.launch { dao.setCustomFavorite(c.id, fav) }
fun MainViewModel.logCustom(c: CustomFood, meal: String = suggestedMeal()) = addFood(c.name, c.kcal, c.protein, c.carbs, c.fat, meal, fiber = c.fiber)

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
