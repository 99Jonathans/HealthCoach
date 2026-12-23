package com.example.healthcoach

import androidx.lifecycle.viewModelScope
import com.example.healthcoach.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

// ---- weekly meal plan + shopping list ----
fun MainViewModel.openPlan() { planOpen.value = true }
fun MainViewModel.closePlan() { planOpen.value = false }
fun MainViewModel.shiftPlanWeek(delta: Int) { planWeekStart.value = planWeekStart.value.plusWeeks(delta.toLong()) }
fun MainViewModel.planWeekToday() { planWeekStart.value = weekStart(LocalDate.now()) }

private fun MainViewModel.mergeAmount(a: String, b: String): String? {
    val re = Regex("""^(\d+(?:[.,]\d+)?)\s*([A-Za-zÄÖÜäöüß.]*)$""")
    val ma = re.matchEntire(a.trim()) ?: return null
    val mb = re.matchEntire(b.trim()) ?: return null
    if (ma.groupValues[2].lowercase() != mb.groupValues[2].lowercase()) return null
    val va = ma.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
    val vb = mb.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
    val sum = va + vb
    val num = if (sum % 1.0 == 0.0) sum.toLong().toString()
    else String.format(java.util.Locale.US, "%.1f", sum).trimEnd('0').trimEnd('.')
    return listOf(num, ma.groupValues[2]).filter { it.isNotBlank() }.joinToString(" ")
}

private suspend fun MainViewModel.addShoppingFromRecipe(text: String) {
    val parsed = parseRecipeIngredients(text)
    if (parsed.isEmpty()) return
    val open = dao.allShopping().filter { !it.done }.toMutableList()
    val now = System.currentTimeMillis()
    parsed.forEach { ing ->
        val key = ing.name.lowercase()
        val existing = open.firstOrNull { it.name.lowercase() == key }
        if (existing == null) {
            dao.addShopping(ShoppingItem(name = ing.name, amount = ing.amount, createdTs = now, fromPlan = true))
            open += ShoppingItem(id = -1, name = ing.name, amount = ing.amount, createdTs = now, fromPlan = true)
        } else if (existing.id > 0 && ing.amount.isNotBlank()) {
            // Same ingredient and same unit twice (e.g. two recipes with tomatoes): add the amounts together.
            val merged = mergeAmount(existing.amount, ing.amount)
            if (merged != null && merged != existing.amount) {
                dao.upsertShopping(existing.copy(amount = merged))
                val idx = open.indexOf(existing)
                if (idx >= 0) open[idx] = existing.copy(amount = merged)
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
    name: String, kcal: Int, protein: Int, carbs: Int, fat: Int, fiber: Int = 0, grams: Int = 0,
    date: LocalDate, meal: String
) = viewModelScope.launch {
    val n = name.trim().take(80)
    if (n.isBlank() || kcal <= 0 && protein <= 0) return@launch
    dao.addPlan(
        PlanEntry(
            date = date.toString(), meal = normalizeMeal(meal) ?: meal, name = n, kcal = kcal.coerceAtLeast(0),
            protein = protein.coerceAtLeast(0), carbs = carbs.coerceAtLeast(0), fat = fat.coerceAtLeast(0),
            fiber = fiber.coerceAtLeast(0), grams = grams.coerceIn(0, 5000)
        )
    )
}

fun MainViewModel.deletePlanEntry(p: PlanEntry) = viewModelScope.launch { dao.deletePlan(p.id) }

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

/** Moves a planned entry into the diary as eaten on the same date and meal. */
fun MainViewModel.planEntryEaten(p: PlanEntry) = viewModelScope.launch {
    Repo.addFood(
        ctx,
        Food(
            date = p.date, text = p.name, kcal = p.kcal, protein = p.protein, carbs = p.carbs, fat = p.fat,
            fiber = p.fiber, meal = p.meal, grams = p.grams, planned = false
        )
    )
    dao.deletePlan(p.id)
    messages.tryEmit(ctx.getString(R.string.plan_marked_eaten, p.name))
}

/** Changes the servings of a plan entry (0.5, 1, 2 ...) and rescales its values. */
fun MainViewModel.updatePlanServings(p: PlanEntry, servings: Double) = viewModelScope.launch {
    val base = p.servingsX100.coerceAtLeast(1)
    val factor = servings / (base / 100.0)
    fun s(v: Int) = (v * factor).roundToInt()
    dao.restorePlan(
        listOf(
            p.copy(
                servingsX100 = (servings * 100).roundToInt(), kcal = s(p.kcal), protein = s(p.protein),
                carbs = s(p.carbs), fat = s(p.fat), fiber = s(p.fiber), grams = s(p.grams)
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
        for (meal in listOf("lunch", "dinner")) {
            if (dayEntries.any { it.meal == normalizeMeal(meal) }) continue
            val pick = list[Math.floorMod(d.dayOfYear * 2 + meal.hashCode(), list.size)]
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
fun MainViewModel.deleteShoppingItem(s: ShoppingItem) = viewModelScope.launch { dao.deleteShopping(s.id) }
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
