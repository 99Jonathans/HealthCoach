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

    /** Drops undo state after a restore/wipe so old entries cannot be brought back into restored data. */
    fun clear() {
        lastEaten = null
        lastShopping = null
    }
}

// ---- weekly meal plan + shopping list ----
fun MainViewModel.openPlan() { planOpen.value = true }
fun MainViewModel.closePlan() { planOpen.value = false }
fun MainViewModel.shiftPlanWeek(delta: Int) { planWeekStart.value = planWeekStart.value.plusWeeks(delta.toLong()) }
fun MainViewModel.planWeekToday() { planWeekStart.value = weekStart(LocalDate.now()) }

/**
 * Rebuilds every plan-derived shopping item from the current meal plan: portions scale the ingredient
 * amounts (½ portion = half the amount), repeated ingredients merge, deleted plan entries disappear and
 * calling it twice never doubles amounts. Checked plan items keep their state while their amount is unchanged;
 * hand-added items are never touched.
 */
suspend fun MainViewModel.rebuildPlanShopping() {
    val needs = planShoppingNeeds(runCatching { dao.allPlan() }.getOrDefault(emptyList()))
    val current = runCatching { dao.allShopping() }.getOrDefault(emptyList())
    // Remember which plan lines were already checked off (only while the required amount stays the same).
    val checkedAmounts = current.filter { it.fromPlan && it.done }.associate { it.name.lowercase() to it.amount }
    val manualOpenNames = current.filter { !it.fromPlan && !it.done }.map { it.name.lowercase() }.toSet()
    current.filter { it.fromPlan }.forEach { dao.deleteShopping(it.id) }
    val now = System.currentTimeMillis()
    for (n in needs) {
        if (n.name.lowercase() in manualOpenNames) continue
        val checked = checkedAmounts[n.name.lowercase()]
        dao.addShopping(
            ShoppingItem(
                name = n.name, amount = n.amount, done = checked != null && checked == n.amount,
                createdTs = now, fromPlan = true
            )
        )
    }
}

/** Adds [portions] servings of a saved recipe to the plan and syncs the shopping list. */
fun MainViewModel.addPlanFromRecipe(r: SavedRecipe, date: LocalDate, meal: String, portions: Double = 1.0) = viewModelScope.launch {
    val s = r.scaled(portions)
    dao.addPlan(
        PlanEntry(
            date = date.toString(), meal = normalizeMeal(meal) ?: meal, name = r.name,
            servingsX100 = (portions * 100).roundToInt(), kcal = s.kcal, protein = s.protein, carbs = s.carbs,
            fat = s.fat, fiber = s.fiber, sugar = s.sugar, sodium = s.sodium, recipe = r.name, ingredients = r.text
        )
    )
    rebuildPlanShopping()
    messages.tryEmit(ctx.getString(R.string.plan_added, r.name))
}

/** Adds a food (favorite, recipe or custom entry) to the plan on [date] for [meal]. */
fun MainViewModel.addPlanEntry(
    name: String, kcal: Double, protein: Double, carbs: Double, fat: Double, fiber: Double = 0.0, grams: Int = 0,
    date: LocalDate, meal: String, sugar: Double = 0.0, sodium: Double = 0.0
) = viewModelScope.launch {
    val n = name.trim().take(80)
    if (n.isBlank() || kcal <= 0.0 && protein <= 0.0) return@launch
    dao.addPlan(
        PlanEntry(
            date = date.toString(), meal = normalizeMeal(meal) ?: meal, name = n, kcal = kcal.dec1(),
            protein = protein.dec1(), carbs = carbs.dec1(), fat = fat.dec1(),
            fiber = fiber.dec1(), sugar = sugar.dec1(), sodium = sodium.dec1(), grams = grams.coerceIn(0, 5000)
        )
    )
}

fun MainViewModel.deletePlanEntry(p: PlanEntry) = viewModelScope.launch {
    dao.deletePlan(p.id)
    rebuildPlanShopping()
}

/** Adds a logged food (history/diary) to the plan on [date] for [meal]. */
fun MainViewModel.addPlanFromFood(f: Food, date: LocalDate, meal: String) = addPlanEntry(
    f.text, f.kcal, f.protein, f.carbs, f.fat, fiber = f.fiber, grams = f.grams, date = date, meal = meal,
    sugar = f.sugar, sodium = f.sodium
)

/** Copies all entries of one day to [toDate] (optionally into one meal). */
fun MainViewModel.copyPlanDay(fromDate: LocalDate, toDate: LocalDate, toMeal: String? = null) = viewModelScope.launch {
    if (fromDate == toDate && toMeal == null) return@launch
    val src = dao.planBetween(fromDate.toString(), fromDate.toString()).first()
    if (src.isEmpty()) { messages.tryEmit(ctx.getString(R.string.n2_plan_copy_none)); return@launch }
    src.forEach { p ->
        dao.addPlan(p.copy(id = 0, date = toDate.toString(), meal = toMeal?.let { normalizeMeal(it) ?: it } ?: p.meal))
    }
    rebuildPlanShopping()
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
    rebuildPlanShopping()
    messages.tryEmit(ctx.getString(R.string.n2_plan_copied, src.size))
}

/** Deletes every plan entry of the shown week. */
fun MainViewModel.clearPlanWeek() = viewModelScope.launch {
    val ws = planWeekStart.value
    val count = dao.planBetween(ws.toString(), ws.plusDays(6).toString()).first().size
    if (count == 0) { messages.tryEmit(ctx.getString(R.string.plan_clear_none)); return@launch }
    dao.deletePlanBetween(ws.toString(), ws.plusDays(6).toString())
    rebuildPlanShopping()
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
    rebuildPlanShopping()
    messages.tryEmit(if (added > 0) ctx.getString(R.string.plan_copy_done, added) else ctx.getString(R.string.plan_copy_none))
}

/** Moves a planned entry into the diary as eaten on the same date and meal (undoable via [undoPlanEntryEaten]). */
fun MainViewModel.planEntryEaten(p: PlanEntry) = viewModelScope.launch {
    val id = Repo.addFood(
        ctx,
        Food(
            date = p.date, text = p.name, kcal = p.kcal, protein = p.protein, carbs = p.carbs, fat = p.fat,
            fiber = p.fiber, sugar = p.sugar, sodium = p.sodium, meal = p.meal, grams = p.grams, planned = false
        )
    )
    dao.deletePlan(p.id)
    PlanUndo.lastEaten = p to id
    rebuildPlanShopping()
    refreshDataIssues()
    messages.tryEmit(ctx.getString(R.string.plan_marked_eaten, p.name))
}

/** Reverses the last "portion eaten": removes the diary entry and puts the plan entry back. */
fun MainViewModel.undoPlanEntryEaten() = viewModelScope.launch {
    val (p, foodId) = PlanUndo.lastEaten ?: return@launch
    PlanUndo.lastEaten = null
    dao.foodById(foodId)?.let { Repo.deleteFood(ctx, it) }
    dao.addPlan(p.copy(id = 0))
    rebuildPlanShopping()
    refreshDataIssues()
    messages.tryEmit(ctx.getString(R.string.n2_plan_undo_done))
}

/** Changes the servings of a plan entry (0.5, 1, 2 ...), rescales its values and updates the shopping list. */
fun MainViewModel.updatePlanServings(p: PlanEntry, servings: Double) = viewModelScope.launch {
    val base = p.servingsX100.coerceAtLeast(1)
    val factor = servings / (base / 100.0)
    fun s(v: Double) = (v * factor).round1().coerceAtLeast(0.0)
    fun gi(v: Int) = (v * factor).roundToInt()
    dao.restorePlan(
        listOf(
            p.copy(
                servingsX100 = (servings * 100).roundToInt(), kcal = s(p.kcal), protein = s(p.protein),
                carbs = s(p.carbs), fat = s(p.fat), fiber = s(p.fiber), sugar = s(p.sugar), sodium = s(p.sodium),
                grams = gi(p.grams).coerceAtLeast(0)
            )
        )
    )
    rebuildPlanShopping()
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
                    protein = s.protein, carbs = s.carbs, fat = s.fat, fiber = s.fiber, sugar = s.sugar,
                    sodium = s.sodium, recipe = pick.name, ingredients = pick.text
                )
            )
            added++
        }
    }
    rebuildPlanShopping()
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
/** Adds the ingredients of every planned recipe of the shown week to the shopping list (idempotent). */
fun MainViewModel.fillShoppingFromPlan() = viewModelScope.launch {
    rebuildPlanShopping()
    messages.tryEmit(ctx.getString(R.string.shop_filled_from_plan))
}
