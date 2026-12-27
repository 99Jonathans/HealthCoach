package com.example.healthcoach

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

/** Last undone-able plan/shopping action, observed by the plan screen for its inline Undo buttons. */
object PlanUndo {
    var lastEaten: Pair<PlanEntry, Long>? by mutableStateOf(null)
    var lastShopping: ShoppingItem? by mutableStateOf(null)
}

// ---- weekly meal plan + shopping list ----
fun MainViewModel.openPlan() { planOpen.value = true }
fun MainViewModel.closePlan() { planOpen.value = false }
fun MainViewModel.shiftPlanWeek(delta: Int) { planWeekStart.value = planWeekStart.value.plusWeeks(delta.toLong()) }
fun MainViewModel.planWeekToday() { planWeekStart.value = weekStart(LocalDate.now()) }

private suspend fun MainViewModel.addShoppingFromRecipe(text: String) {
    val parsed = parseRecipeIngredients(text)
    if (parsed.isEmpty()) return
    val open = dao.allShopping().filter { !it.done }.toMutableList()
    val now = System.currentTimeMillis()
    parsed.forEach { ing ->
        val key = ing.name.lowercase()
        val existing = open.firstOrNull { it.name.lowercase() == key }
        if (existing == null) {
            val item = ShoppingItem(name = ing.name, amount = ing.amount, createdTs = now, fromPlan = true)
            val id = dao.addShopping(item)
            open += item.copy(id = id)
        } else if (existing.id > 0) {
            if (ing.amount.isBlank()) {
                // Ingredient without an amount: the open line already covers it, never add a second line.
                return@forEach
            }
            if (existing.amount.isBlank()) {
                val updated = existing.copy(amount = ing.amount)
                dao.upsertShopping(updated)
                val idx = open.indexOf(existing)
                if (idx >= 0) open[idx] = updated
            } else {
                // Same ingredient with compatible units (e.g. 1 kg + 500 g) is merged into one open line.
                val merged = mergeShoppingAmount(existing.amount, ing.amount)
                if (merged != null) {
                    if (merged != existing.amount) {
                        val updated = existing.copy(amount = merged)
                        dao.upsertShopping(updated)
                        val idx = open.indexOf(existing)
                        if (idx >= 0) open[idx] = updated
                    }
                } else {
                    // Incompatible units: keep both lines so no needed amount is dropped.
                    val item = ShoppingItem(name = ing.name, amount = ing.amount, createdTs = now, fromPlan = true)
                    val id = dao.addShopping(item)
                    open += item.copy(id = id)
                }
            }
        }
    }
}

/** Adds [portions] servings of a saved recipe to the plan and its ingredients to the shopping list. */
fun MainViewModel.addPlanFromRecipe(r: SavedRecipe, date: LocalDate, meal: String, portions: Double = 1.0) = viewModelScope.launch {
    val s = r.scaled(portions)
    dao.addPlan(
        PlanEntry(
            date = date.toString(), meal = normalizeMeal(meal) ?: meal, name = r.name,
            servingsX100 = (portions * 100).roundToInt(), kcal = s.kcal, protein = s.protein, carbs = s.carbs,
            fat = s.fat, fiber = s.fiber, recipe = r.name, ingredients = r.text
        )
    )
    addShoppingFromRecipe(r.text)
    messages.tryEmit(ctx.getString(R.string.plan_added, r.name))
}

/** Adds a food (favorite, recipe or custom entry) to the plan on [date] for [meal]. */
fun MainViewModel.addPlanEntry(
    name: String, kcal: Double, protein: Double, carbs: Double, fat: Double, fiber: Double = 0.0, grams: Int = 0,
    date: LocalDate, meal: String
) = viewModelScope.launch {
    val n = name.trim().take(80)
    if (n.isBlank() || kcal <= 0.0 && protein <= 0.0) return@launch
    dao.addPlan(
        PlanEntry(
            date = date.toString(), meal = normalizeMeal(meal) ?: meal, name = n, kcal = kcal.dec1(),
            protein = protein.dec1(), carbs = carbs.dec1(), fat = fat.dec1(),
            fiber = fiber.dec1(), grams = grams.coerceIn(0, 5000)
        )
    )
}

fun MainViewModel.deletePlanEntry(p: PlanEntry) = viewModelScope.launch { dao.deletePlan(p.id) }

/** Adds a logged food (history/diary) to the plan on [date] for [meal]. */
fun MainViewModel.addPlanFromFood(f: Food, date: LocalDate, meal: String) = addPlanEntry(
    f.text, f.kcal, f.protein, f.carbs, f.fat, fiber = f.fiber, grams = f.grams, date = date, meal = meal
)

/** Copies all entries of one day to [toDate] (optionally into one meal). */
fun MainViewModel.copyPlanDay(fromDate: LocalDate, toDate: LocalDate, toMeal: String? = null) = viewModelScope.launch {
    if (fromDate == toDate && toMeal == null) return@launch
    val src = dao.planBetween(fromDate.toString(), fromDate.toString()).first()
    if (src.isEmpty()) { messages.tryEmit(ctx.getString(R.string.n2_plan_copy_none)); return@launch }
    src.forEach { p ->
        dao.addPlan(p.copy(id = 0, date = toDate.toString(), meal = toMeal?.let { normalizeMeal(it) ?: it } ?: p.meal))
    }
    messages.tryEmit(ctx.getString(R.string.n2_plan_copied, src.size))
}

/** Copies one meal of [fromDate] to [toDate] (same or another meal). */
fun MainViewModel.copyPlanMeal(fromDate: LocalDate, meal: String, toDate: LocalDate, toMeal: String = meal) = viewModelScope.launch {
    val m = normalizeMeal(meal) ?: meal
    val target = normalizeMeal(toMeal) ?: toMeal
    if (fromDate == toDate && m == target) { messages.tryEmit(ctx.getString(R.string.n2_copy_same_meal)); return@launch }
    val src = dao.planBetween(fromDate.toString(), fromDate.toString()).first().filter { it.meal == m }
    if (src.isEmpty()) { messages.tryEmit(ctx.getString(R.string.n2_plan_copy_none)); return@launch }
    src.forEach { dao.addPlan(it.copy(id = 0, date = toDate.toString(), meal = target)) }
    messages.tryEmit(ctx.getString(R.string.n2_plan_copied, src.size))
}

/** Deletes every plan entry of the shown week. */
fun MainViewModel.clearPlanWeek() = viewModelScope.launch {
    val ws = planWeekStart.value
    val count = dao.planBetween(ws.toString(), ws.plusDays(6).toString()).first().size
    if (count == 0) { messages.tryEmit(ctx.getString(R.string.plan_clear_none)); return@launch }
    dao.deletePlanBetween(ws.toString(), ws.plusDays(6).toString())
    messages.tryEmit(ctx.getString(R.string.plan_clear_done, count))
}

/** Copies all entries of the previous week into the shown week (skipping slots that already have an entry). */
fun MainViewModel.copyPreviousPlanWeek() = viewModelScope.launch {
    val ws = planWeekStart.value
    val prev = ws.minusWeeks(1)
    val source = dao.planBetween(prev.toString(), prev.plusDays(6).toString()).first()
    if (source.isEmpty()) { messages.tryEmit(ctx.getString(R.string.plan_copy_none)); return@launch }
    val current = dao.planBetween(ws.toString(), ws.plusDays(6).toString()).first()
    val taken = current.map { it.date to it.meal }.toSet()
    var added = 0
    for (p in source) {
        val d = ws.plusDays(java.time.temporal.ChronoUnit.DAYS.between(prev, LocalDate.parse(p.date)))
        if ((d.toString() to p.meal) in taken) continue
        dao.addPlan(p.copy(id = 0, date = d.toString()))
        added++
    }
    messages.tryEmit(if (added > 0) ctx.getString(R.string.plan_copy_done, added) else ctx.getString(R.string.plan_copy_none))
}

/** Moves a planned entry into the diary as eaten on the same date and meal (undoable via [undoPlanEntryEaten]). */
fun MainViewModel.planEntryEaten(p: PlanEntry) = viewModelScope.launch {
    val id = Repo.addFood(
        ctx,
        Food(
            date = p.date, text = p.name, kcal = p.kcal, protein = p.protein, carbs = p.carbs, fat = p.fat,
            fiber = p.fiber, meal = p.meal, grams = p.grams, planned = false
        )
    )
    dao.deletePlan(p.id)
    PlanUndo.lastEaten = p to id
    refreshDataIssues()
    messages.tryEmit(ctx.getString(R.string.plan_marked_eaten, p.name))
}

/** Reverses the last "portion eaten": removes the diary entry and puts the plan entry back. */
fun MainViewModel.undoPlanEntryEaten() = viewModelScope.launch {
    val (p, foodId) = PlanUndo.lastEaten ?: return@launch
    PlanUndo.lastEaten = null
    dao.foodById(foodId)?.let { Repo.deleteFood(ctx, it) }
    dao.addPlan(p.copy(id = 0))
    refreshDataIssues()
    messages.tryEmit(ctx.getString(R.string.n2_plan_undo_done))
}

/** Changes the servings of a plan entry (0.5, 1, 2 ...) and rescales its values. */
fun MainViewModel.updatePlanServings(p: PlanEntry, servings: Double) = viewModelScope.launch {
    val base = p.servingsX100.coerceAtLeast(1)
    val factor = servings / (base / 100.0)
    fun s(v: Double) = (v * factor).round1().coerceAtLeast(0.0)
    fun gi(v: Int) = (v * factor).roundToInt()
    dao.restorePlan(
        listOf(
            p.copy(
                servingsX100 = (servings * 100).roundToInt(), kcal = s(p.kcal), protein = s(p.protein),
                carbs = s(p.carbs), fat = s(p.fat), fiber = s(p.fiber), grams = gi(p.grams).coerceAtLeast(0)
            )
        )
    )
}

/** Fills empty lunch and dinner slots of the shown week with recipes (or stops when none exist). */
fun MainViewModel.autoFillPlanWeek() = viewModelScope.launch {
    val ws = planWeekStart.value
    val existing = dao.planBetween(ws.toString(), ws.plusDays(6).toString()).first()
    val today = LocalDate.now()
    val list = recipes.value
    if (list.isEmpty()) { messages.tryEmit(ctx.getString(R.string.plan_autofill_no_recipes)); return@launch }
    var added = 0
    for (i in 0..6) {
        val d = ws.plusDays(i.toLong())
        if (d.isBefore(today)) continue
        val dayEntries = existing.filter { it.date == d.toString() }
        for ((mealIdx, meal) in listOf("lunch", "dinner").withIndex()) {
            if (dayEntries.any { it.meal == normalizeMeal(meal) }) continue
            // Rotate by the real day number and the meal so every recipe is used evenly.
            val pick = list[Math.floorMod((d.toEpochDay() * 2 + mealIdx).toInt(), list.size)]
            val s = pick.scaled(1.0)
            dao.addPlan(
                PlanEntry(
                    date = d.toString(), meal = meal, name = pick.name, servingsX100 = 100, kcal = s.kcal,
                    protein = s.protein, carbs = s.carbs, fat = s.fat, fiber = s.fiber, recipe = pick.name, ingredients = pick.text
                )
            )
            addShoppingFromRecipe(pick.text)
            added++
        }
    }
    messages.tryEmit(if (added > 0) ctx.getString(R.string.plan_autofill_done, added) else ctx.getString(R.string.plan_autofill_none))
}

fun MainViewModel.toggleShopping(s: ShoppingItem) = viewModelScope.launch { dao.setShoppingDone(s.id, !s.done) }
fun MainViewModel.addShoppingItem(name: String, amount: String = "") = viewModelScope.launch {
    val n = name.trim().take(60)
    if (n.isBlank()) return@launch
    dao.addShopping(ShoppingItem(name = n, amount = amount.trim().take(20), createdTs = System.currentTimeMillis()))
}
fun MainViewModel.deleteShoppingItem(s: ShoppingItem) = viewModelScope.launch {
    PlanUndo.lastShopping = s
    dao.deleteShopping(s.id)
}
/** Restores the last deleted shopping item (Undo). */
fun MainViewModel.restoreShoppingItem() = viewModelScope.launch {
    val s = PlanUndo.lastShopping ?: return@launch
    PlanUndo.lastShopping = null
    dao.restoreShopping(listOf(s.copy(id = 0)))
}
/** Saves an edited shopping item (name, amount). */
fun MainViewModel.updateShoppingItem(s: ShoppingItem, name: String, amount: String) = viewModelScope.launch {
    val n = name.trim().take(60)
    if (n.isBlank()) return@launch
    dao.upsertShopping(s.copy(name = n, amount = amount.trim().take(20)))
}
fun MainViewModel.clearDoneShopping() = viewModelScope.launch { dao.clearDoneShopping() }
/** Removes only the shopping items that were added from the meal plan (keeps hand-added items). */
fun MainViewModel.clearPlanShopping() = viewModelScope.launch {
    dao.clearPlanShopping()
    messages.tryEmit(ctx.getString(R.string.shop_clear_planned_done))
}
/** Adds the ingredients of every planned recipe of the shown week to the shopping list. */
fun MainViewModel.fillShoppingFromPlan() = viewModelScope.launch {
    val ws = planWeekStart.value
    val entries = dao.planBetween(ws.toString(), ws.plusDays(6).toString()).first()
    entries.forEach { if (it.ingredients.isNotBlank()) addShoppingFromRecipe(it.ingredients) }
    messages.tryEmit(ctx.getString(R.string.shop_filled_from_plan))
}
