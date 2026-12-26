package com.example.healthcoach

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.ai.estimatePortion
import com.example.healthcoach.ai.readLabel
import com.example.healthcoach.ai.recipeFromText
import com.example.healthcoach.data.*
import com.example.healthcoach.notify.FastReminder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.roundToLong

// ---- nutrition ----
/** AI estimate for the manual food editor (uses profile, facts, saved portions and product history). */
suspend fun MainViewModel.estimateFoodEntry(name: String, grams: Int): FoodEstimate = coach.estimatePortion(name, grams)

fun MainViewModel.shiftDay(delta: Int) {
    val d = selectedDate.value.plusDays(delta.toLong())
    selectedDate.value = if (d.isAfter(LocalDate.now())) LocalDate.now() else d
}
fun MainViewModel.selectDate(d: LocalDate) { selectedDate.value = if (d.isAfter(LocalDate.now())) LocalDate.now() else d }
fun MainViewModel.goToToday() { selectedDate.value = LocalDate.now() }

fun MainViewModel.addFood(
    name: String, kcal: Int, protein: Int, carbs: Int, fat: Int,
    meal: String = suggestedMeal(), date: LocalDate = selectedDate.value, fiber: Int = 0,
    sugar: Int = 0, sodium: Int = 0, grams: Int = 0, planned: Boolean = false
) = viewModelScope.launch {
    rememberMeal(meal)
    Repo.addFood(
        ctx,
        Food(
            date = date.toString(), text = name, kcal = kcal, protein = protein, carbs = carbs, fat = fat,
            fiber = fiber, meal = meal, sugar = sugar, sodium = sodium, grams = grams.coerceIn(0, 10000),
            planned = planned
        )
    )
    refreshDataIssues()
}

fun MainViewModel.quickAdd(f: Food) = addFood(
    f.text, f.kcal, f.protein, f.carbs, f.fat, suggestedMeal(),
    fiber = f.fiber, sugar = f.sugar, sodium = f.sodium, grams = f.grams
)
fun MainViewModel.updateFood(f: Food) = viewModelScope.launch {
    Repo.updateFood(ctx, f)
    refreshDataIssues()
}
/** Marks a planned entry as eaten (planned=false) or back to planned. */
fun MainViewModel.setFoodPlanned(f: Food, planned: Boolean) = viewModelScope.launch {
    Repo.updateFood(ctx, f.copy(planned = planned))
    refreshDataIssues()
    messages.tryEmit(ctx.getString(if (planned) R.string.data_food_marked_planned else R.string.data_food_marked_eaten, f.text))
}
fun MainViewModel.deleteFood(f: Food) = viewModelScope.launch {
    Repo.deleteFood(ctx, f)
    refreshDataIssues()
}
fun MainViewModel.restoreFood(f: Food) = viewModelScope.launch {
    // An ingredient whose dish no longer exists becomes a normal standalone entry.
    val dishOk = f.dishId <= 0L || dao.dishById(f.dishId) != null
    Repo.addFood(ctx, f.copy(id = 0, hcId = null, dishId = if (dishOk) f.dishId else 0L))
    refreshDataIssues()
}

/** Copies food rows (and their dishes) to [date], optionally into another meal; returns the number of copied rows. */
private suspend fun MainViewModel.copyEntries(entries: List<Food>, date: LocalDate, mealOverride: String? = null, planned: Boolean? = null): Int {
    if (entries.isEmpty()) return 0
    val dishes = runCatching { dao.allDishes() }.getOrDefault(emptyList()).associateBy { it.id }
    val newDishes = HashMap<Long, Long>()
    entries.forEach { f ->
        val targetMeal = mealOverride ?: f.meal
        var dishId = 0L
        if (f.dishId > 0) {
            dishId = newDishes.getOrPut(f.dishId) {
                val d = dishes[f.dishId]
                dao.addDish(
                    Dish(
                        date = date.toString(), meal = normalizeMeal(targetMeal) ?: targetMeal,
                        name = d?.name ?: f.text, grams = d?.grams ?: 0,
                        createdTs = System.currentTimeMillis(), recipe = d?.recipe.orEmpty()
                    )
                )
            }
        }
        Repo.addFood(
            ctx,
            f.copy(id = 0, date = date.toString(), meal = targetMeal, planned = planned ?: f.planned, dishId = dishId, hcId = null)
        )
    }
    refreshDataIssues()
    return entries.size
}

/** Copies one meal of the selected day into another meal (default: same entries, new meal), keeping dishes together. */
fun MainViewModel.copyMeal(entries: List<Food>, toMeal: String) = viewModelScope.launch {
    if (entries.isEmpty()) return@launch
    copyEntries(entries, selectedDate.value, mealOverride = toMeal)
    messages.tryEmit(ctx.getString(R.string.data_copied_items_to, entries.size, mealLabel(ctx, toMeal)))
}

fun MainViewModel.copyYesterday() = viewModelScope.launch {
    val target = selectedDate.value
    // Only eaten entries are copied; planned entries of the previous day stay planned plans.
    val src = dao.foodOnList(target.minusDays(1).toString()).filter { !it.planned }
    if (src.isEmpty()) { messages.tryEmit(ctx.getString(R.string.data_nothing_previous_day)); return@launch }
    copyEntries(src, target, planned = false)
    messages.tryEmit(ctx.getString(R.string.data_copied_entries, src.size))
}

fun MainViewModel.saveTargets(
    kcal: Int, protein: Int, carbs: Int, fat: Int,
    fiber: Int = targets.value.fiber, sugar: Int = targets.value.sugar, sodium: Int = targets.value.sodium
) {
    val fib = fiber.coerceIn(1, 300); val sug = sugar.coerceIn(1, 500); val sod = sodium.coerceIn(500, 10000)
    tokens.put("t_kcal", kcal.toLong()); tokens.put("t_protein", protein.toLong())
    tokens.put("t_carbs", carbs.toLong()); tokens.put("t_fat", fat.toLong())
    tokens.put("t_fiber", fib.toLong()); tokens.put("t_sugar", sug.toLong()); tokens.put("t_sodium", sod.toLong())
    targets.value = Targets(kcal, protein, carbs, fat, fib, sug, sod)
    viewModelScope.launch { Repo.refreshWidget(ctx) }
}

fun MainViewModel.saveWeightGoal(kg: Double?) {
    if (kg == null || kg !in 20.0..400.0) { tokens.put("weight_goal", 0L); weightGoal.value = null }
    else { val v = (kg * 10).roundToLong(); tokens.put("weight_goal", v); weightGoal.value = v / 10.0 }
}

// intermittent fasting
fun MainViewModel.startFast() = viewModelScope.launch {
    if (dao.activeFastNow() != null) {
        messages.tryEmit(ctx.getString(R.string.data_coach_fast_already))
        return@launch
    }
    val f = Fast(startTs = System.currentTimeMillis(), goalMin = fastGoalMin.value)
    dao.addFast(f)
    FastReminder.schedule(ctx, f)
    messages.tryEmit(ctx.getString(R.string.data_fast_started))
}
fun MainViewModel.endFast() = viewModelScope.launch {
    val active = dao.activeFastNow()
    if (active == null) {
        messages.tryEmit(ctx.getString(R.string.data_coach_fast_none))
        return@launch
    }
    val now = System.currentTimeMillis()
    dao.endFast(active.id, now)
    FastReminder.cancel(ctx)
    val mins = ((now - active.startTs) / 60000).coerceAtLeast(0)
    val dur = if (mins >= 60) ctx.getString(R.string.data_fast_duration_h, (mins / 60).toInt(), (mins % 60).toInt())
    else ctx.getString(R.string.data_fast_duration_m, mins.toInt())
    messages.tryEmit(ctx.getString(R.string.data_fast_ended, dur))
}
fun MainViewModel.setFastGoal(min: Int) {
    val v = min.coerceIn(600, 1380)
    tokens.put("fast_goal", v.toLong()); fastGoalMin.value = v
    viewModelScope.launch { dao.activeFastNow()?.let { FastReminder.schedule(ctx, it.copy(goalMin = v)) } }
}
fun MainViewModel.deleteFast(f: Fast) = viewModelScope.launch { dao.deleteFast(f.id) }

// quick commands + AI action undo
/** Routes simple one-line commands ("250 ml water", "weight 82.5", "weekly review", "undo") locally without an AI call. */
fun MainViewModel.runQuickCommand(input: String): Boolean {
    val cmd = QuickCommand.parse(input, shortcuts = foodShortcuts.value)
    return when (cmd.route) {
        "shortcut" -> {
            val shortcut = foodShortcuts.value.firstOrNull { it.id == cmd.shortcutId }
                ?: FoodShortcuts.find(foodShortcuts.value, input)
            if (shortcut == null) {
                messages.tryEmit(ctx.getString(R.string.x_shortcut_not_found))
            } else logShortcut(shortcut)
            true
        }
        "local_query" -> { answerLocalQuery(cmd.prompt.ifBlank { input }); true }
        "water" -> {
            viewModelScope.launch {
                Repo.addWater(ctx, cmd.amount, LocalDate.now().toString())
                messages.tryEmit(ctx.getString(R.string.data_quick_water_logged, cmd.amount))
            }
            true
        }
        "weight" -> { addWeight(cmd.kgValue, null); true }
        "weekly_report" -> { generateReport(monthly = false); true }
        "monthly_report" -> { generateReport(monthly = true); true }
        "undo" -> { undoLastAiAction(); true }
        "fast_start" -> { startFast(); true }
        "fast_end" -> { endFast(); true }
        "empty" -> true
        else -> false
    }
}
/** Reverses the newest undoable AI action and refreshes all goal/flow state. */
fun MainViewModel.undoLastAiAction() = viewModelScope.launch {
    val msg = ActionUndo.undoLast(ctx, tokens)
    refreshAiState()
    messages.tryEmit(msg ?: ctx.getString(R.string.data_undo_nothing))
}
fun MainViewModel.clearAiActionLog() {
    ActionLog.clear(tokens)
    refreshAiActions()
    messages.tryEmit(ctx.getString(R.string.data_actions_cleared))
}
/** Sends a proactive suggestion prompt in the general coach thread. */
fun MainViewModel.askCoach(prompt: String) {
    if (coachContext.value != "general") setCoachContext("general")
    send(prompt)
}

// water
fun MainViewModel.addWater(ml: Int) = viewModelScope.launch { Repo.addWater(ctx, ml, selectedDate.value.toString()) }
/** Quick +water from the Today tab always logs to the real today, whatever day the Nutrition tab shows. */
fun MainViewModel.addWaterToday(ml: Int) = viewModelScope.launch {
    Repo.addWater(ctx, ml, LocalDate.now().toString())
    messages.tryEmit(ctx.getString(R.string.data_water_added, ml))
}
fun MainViewModel.undoWater() = viewModelScope.launch {
    if (!Repo.undoWater(ctx, selectedDate.value.toString())) messages.tryEmit(ctx.getString(R.string.data_nothing_to_undo))
}

/** When the Nutrition tab shows a past day, AI logging from there belongs to that day. */
private fun MainViewModel.viewedDateOverride(): String? =
    selectedDate.value.takeIf { it != LocalDate.now() }?.toString()

private fun MainViewModel.pendingReadyText(list: List<FoodMatch>): String {
    val dishes = list.map { it.dishKey }.filter { it.isNotBlank() }.distinct().size
    val ingredients = ctx.resources.getQuantityString(R.plurals.dish_ingredients_count, list.size, list.size)
    return if (dishes > 0) ctx.resources.getQuantityString(R.plurals.data_coach_dishes_ready, dishes, dishes, ingredients)
    else ctx.resources.getQuantityString(R.plurals.data_coach_items_ready, list.size, list.size)
}

// AI photo logging: the AI names <item> products, the app looks them up and shows the confirmation card.
fun MainViewModel.logPhoto(uri: Uri, meal: String? = null) = viewModelScope.launch {
    busy.value = ctx.getString(R.string.data_analysing_meal)
    clearPending(); clearPendingActions()
    try {
        val path = withContext(Dispatchers.IO) { ImageUtil.saveJpeg(ctx, uri) }
        if (path == null) { messages.tryEmit(ctx.getString(R.string.data_could_not_read_photo)); return@launch }
        val thread = ensureThread("nutrition")
        autoTitle(thread, ctx.getString(R.string.data_meal_photo_title))
        val reply = coach.ask(
            "\uD83D\uDCF7 " + ctx.getString(R.string.data_photo_of_meal), "nutrition", thread, meal, imagePath = path,
            style = styleOf("nutrition"), dateOverride = viewedDateOverride(),
            onItems = { items -> setPending(items) },
            onSensitive = { actions -> setPendingActions(actions) }
        )
        val logged = reply?.lines()?.filter { it.startsWith("\u2705") }.orEmpty()
        val pending = pendingItems.value
        messages.tryEmit(
            when {
                pending != null && pending.isNotEmpty() -> pendingReadyText(pending)
                logged.isNotEmpty() -> logged.joinToString(" \u00B7 ")
                reply != null -> ctx.getString(R.string.data_photo_analysed_see_chat)
                else -> ctx.getString(R.string.data_photo_analysis_failed)
            }
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(coach.friendly(e))
    } finally {
        busy.value = null
    }
}

// barcode -> Open Food Facts
fun MainViewModel.lookupBarcode(code: String) = viewModelScope.launch {
    busy.value = ctx.getString(R.string.data_looking_up, code)
    try {
        if (!Net.isOnline(ctx)) { messages.tryEmit(ctx.getString(R.string.data_offline_barcode)); return@launch }
        val p = OpenFoodFacts.fetch(code)
        if (p == null) messages.tryEmit(ctx.getString(R.string.data_product_not_found)) else scanned.value = p
    } catch (e: Exception) {
        messages.tryEmit(ctx.getString(R.string.data_lookup_failed, e.message?.take(80).orEmpty()))
    } finally {
        busy.value = null
    }
}
fun MainViewModel.dismissScan() { scanned.value = null }
fun MainViewModel.isOnline() = Net.isOnline(ctx)
/** Online name search; empty list when offline or on any error. */
suspend fun MainViewModel.searchFoods(q: String): List<Product> = try {
    if (Net.isOnline(ctx)) OpenFoodFacts.search(q) else emptyList()
} catch (e: Exception) { emptyList() }

/** Nutrition label photo -> AI -> result waits in [scanned] for portion confirmation. */
fun MainViewModel.readLabel(uri: Uri) = viewModelScope.launch {
    busy.value = ctx.getString(R.string.data_reading_label)
    var path: String? = null
    try {
        path = withContext(Dispatchers.IO) { ImageUtil.saveJpeg(ctx, uri) }
        if (path == null) { messages.tryEmit(ctx.getString(R.string.data_could_not_read_photo)); return@launch }
        scanned.value = coach.readLabel(path)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(coach.friendly(e))
    } finally {
        // The label photo is only a temporary frame for the AI; do not keep it on disk.
        path?.let { p -> withContext(NonCancellable + Dispatchers.IO) { runCatching { java.io.File(p).delete() } } }
        busy.value = null
    }
}

// saved household portions and the last used grams per product
fun MainViewModel.lastGrams(key: String): Int? = lastGramsGet(tokens.str("last_grams"), key)
fun MainViewModel.rememberGrams(key: String, grams: Int) { tokens.put("last_grams", lastGramsPut(tokens.str("last_grams"), key, grams)) }
fun MainViewModel.savePortion(name: String, label: String, grams: Int) = viewModelScope.launch {
    val clean = label.trim().take(24)
    if (clean.isBlank() || grams <= 0) return@launch
    val key = foodKey(name)
    val g = grams.coerceIn(1, 5000)
    val existing = dao.allPortions().firstOrNull { it.foodKey == key && it.label.equals(clean, ignoreCase = true) }
    if (existing != null) dao.restorePortions(listOf(existing.copy(label = clean, grams = g)))
    else dao.addPortion(Portion(foodKey = key, label = clean, grams = g))
}
fun MainViewModel.deletePortion(p: Portion) = viewModelScope.launch { dao.deletePortion(p.id) }

// recipe from link or text -> AI
fun MainViewModel.importRecipe(input: String) {
    if (recipeLoading.value) return
    recipeImportJob?.cancel()
    val gen = ++recipeImportGen
    recipeError.value = null; recipeDraft.value = null; recipeInput.value = null
    val src = input.trim()
    if (RecipeWeb.isUrl(src)) {
        if (!Net.isOnline(ctx)) { recipeError.value = ctx.getString(R.string.data_recipe_offline); return }
    } else if (src.length < 20) {
        recipeError.value = ctx.getString(R.string.data_recipe_too_short); return
    }
    recipeLoading.value = true
    recipeImportJob = viewModelScope.launch {
        try {
            val text = if (RecipeWeb.isUrl(src)) {
                try {
                    withContext(Dispatchers.IO) { RecipeWeb.fetchText(src) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Page fetch problems (blocked, 404, no recipe text) get a clear, localized message.
                    if (gen == recipeImportGen) recipeError.value = ctx.getString(R.string.data_recipe_fetch_failed)
                    return@launch
                }
            } else src
            if (gen != recipeImportGen) return@launch
            val draft = coach.recipeFromText(text)
            if (gen != recipeImportGen) return@launch
            recipeDraft.value = draft
            recipeInput.value = text
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (gen == recipeImportGen) recipeError.value = coach.friendly(e)
        } finally {
            if (gen == recipeImportGen) {
                recipeLoading.value = false
                recipeImportJob = null
            }
        }
    }
}
fun MainViewModel.clearRecipeDraft() {
    recipeImportGen++
    recipeImportJob?.cancel()
    recipeImportJob = null
    recipeLoading.value = false
    recipeDraft.value = null; recipeError.value = null; recipeInput.value = null
}
fun MainViewModel.saveRecipeDraft(d: RecipeDraft) = viewModelScope.launch {
    saveRecipeFull(d.name, d.servings, d.kcal, d.protein, d.carbs, d.fat, d.fiber, input = recipeInput.value)
    recipeDraft.value = null; recipeInput.value = null
}

/** Saves a recipe with servings and per-serving values; full recipe text is kept when [input] is given. */
fun MainViewModel.saveRecipeFull(
    name: String, servings: Int, kcal: Int, protein: Int, carbs: Int, fat: Int, fiber: Int, input: String?
) = viewModelScope.launch {
    if (name.isBlank()) return@launch
    // Overwriting a recipe with the same name updates the entry instead of adding a duplicate to My foods.
    val existingCustom = dao.customFoodsNow().firstOrNull { it.name.equals(name, ignoreCase = true) }
    if (existingCustom == null) {
        dao.addCustom(CustomFood(name = name, kcal = kcal, protein = protein, carbs = carbs, fat = fat, fiber = fiber))
    } else {
        dao.restoreCustom(
            listOf(existingCustom.copy(name = name, kcal = kcal, protein = protein, carbs = carbs, fat = fat, fiber = fiber))
        )
    }
    val list = recipes.value.filterNot { it.name.equals(name, ignoreCase = true) } + SavedRecipe(
        name = name, servings = servings.coerceIn(1, 50), kcal = kcal, protein = protein, carbs = carbs,
        fat = fat, fiber = fiber, text = input?.trim().orEmpty().take(12_000), createdTs = System.currentTimeMillis()
    )
    tokens.put("recipes_json", recipesPut(list))
    recipes.value = list
    messages.tryEmit(ctx.getString(R.string.data_recipe_saved, name))
}

/** Logs [portions] servings of a saved recipe to the selected day. */
fun MainViewModel.logRecipe(r: SavedRecipe, portions: Double = 1.0, meal: String = suggestedMeal(), planned: Boolean = false) {
    val s = r.scaled(portions)
    val label = when {
        portions == 1.0 -> r.name
        portions == 0.5 -> ctx.getString(R.string.data_recipe_half, r.name)
        portions == 2.0 -> ctx.getString(R.string.data_recipe_two, r.name)
        else -> "${r.name} (${portions}x)"
    }
    addFood(label, s.kcal, s.protein, s.carbs, s.fat, meal, fiber = s.fiber, planned = planned)
}
fun MainViewModel.deleteRecipe(r: SavedRecipe) = viewModelScope.launch {
    val list = recipes.value.filterNot { it.name.equals(r.name, ignoreCase = true) }
    tokens.put("recipes_json", recipesPut(list))
    recipes.value = list
    dao.customFoodsNow().firstOrNull { it.name.equals(r.name, ignoreCase = true) }?.let { dao.deleteCustom(it.id) }
}

/** Asks the dietitian for one quick idea that fits what is still open today. */
fun MainViewModel.askCoachIdea(date: LocalDate = selectedDate.value) {
    setCoachContext("nutrition")
    // The dietitian chat lives in the Nutrition tab: open that tab and its chat overlay.
    requestTab(1); requestChat("nutrition")
    val past = date.takeIf { it != LocalDate.now() }
    send(
        if (past == null) "Give me one quick, easy snack or meal idea that fits what is still open today (my remaining calories and protein). Give the portion in grams and keep it short."
        else "Give me one quick, easy snack or meal idea that fits what is still open on $past (my remaining calories and protein for that day). Give the portion in grams and keep it short.",
        dateOverride = past?.toString()
    )
}

// ---- dishes (user-built or AI-logged groups of ingredients) ----
/** Creates a dish on the selected day with its ingredient rows. */
fun MainViewModel.saveDish(name: String, meal: String, planned: Boolean, ingredients: List<Food>, recipe: String = "") = viewModelScope.launch {
    val items = ingredients.filter { it.text.isNotBlank() }
    if (items.isEmpty()) return@launch
    val date = selectedDate.value.toString()
    val m = normalizeMeal(meal) ?: meal
    rememberMeal(m)
    val dishName = name.trim().take(70).ifBlank { items.first().text.take(70) }
    val dishId = dao.addDish(
        Dish(
            date = date, meal = m, name = dishName, grams = items.sumOf { it.grams.coerceAtLeast(0) },
            createdTs = System.currentTimeMillis(), recipe = recipe
        )
    )
    items.forEach { g ->
        Repo.addFood(ctx, g.copy(id = 0, date = date, meal = m, planned = planned, dishId = dishId, hcId = null))
    }
    refreshDataIssues()
    messages.tryEmit(ctx.resources.getQuantityString(R.plurals.dish_saved, items.size, dishName, items.size))
}

/** Updates a dish (name, meal, planned flag) and its ingredient rows (changed, added and removed ones). */
fun MainViewModel.updateDish(dish: Dish, name: String, meal: String, planned: Boolean, ingredients: List<Food>) = viewModelScope.launch {
    val items = ingredients.filter { it.text.isNotBlank() }
    if (items.isEmpty()) return@launch
    val m = normalizeMeal(meal) ?: meal
    val dishName = name.trim().take(70).ifBlank { dish.name }
    val old = dao.foodsOfDish(dish.id).associateBy { it.id }
    val updated = dish.copy(name = dishName, meal = m, grams = items.sumOf { it.grams.coerceAtLeast(0) })
    // A synthetic dish built from grouped rows may not exist in the dish table yet.
    if (dao.dishById(dish.id) == null) dao.restoreDishes(listOf(updated)) else dao.updateDish(updated)
    items.forEach { g ->
        if (g.id > 0 && old.containsKey(g.id)) {
            Repo.updateFood(ctx, g.copy(date = dish.date, meal = m, planned = planned, dishId = dish.id))
        } else {
            Repo.addFood(ctx, g.copy(id = 0, date = dish.date, meal = m, planned = planned, dishId = dish.id, hcId = null))
        }
    }
    val keep = items.map { it.id }.filter { it > 0 }.toSet()
    old.values.filter { it.id !in keep }.forEach { Repo.deleteFood(ctx, it) }
    refreshDataIssues()
    messages.tryEmit(ctx.getString(R.string.dish_updated, dishName))
}

fun MainViewModel.deleteDish(dish: Dish) = viewModelScope.launch {
    val items = dao.foodsOfDish(dish.id)
    items.forEach { Repo.deleteFood(ctx, it) }
    dao.deleteDish(dish.id)
    refreshDataIssues()
    messages.tryEmit(ctx.getString(R.string.dish_deleted, dish.name))
}

fun MainViewModel.setDishPlanned(dish: Dish, planned: Boolean) = viewModelScope.launch {
    dao.foodsOfDish(dish.id).forEach { Repo.updateFood(ctx, it.copy(planned = planned)) }
    refreshDataIssues()
    messages.tryEmit(ctx.getString(if (planned) R.string.dish_marked_planned else R.string.dish_marked_eaten, dish.name))
}

/** Copies a dish with all ingredients to [date] (default today) as eaten, optionally in another meal and scaled. */
fun MainViewModel.logDishAgain(dish: Dish, date: LocalDate = LocalDate.now(), meal: String? = null, portions: Double = 1.0) = viewModelScope.launch {
    val items = dao.foodsOfDish(dish.id)
    if (items.isEmpty()) return@launch
    val targetMeal = normalizeMeal(meal) ?: meal ?: dish.meal
    rememberMeal(targetMeal)
    val scaled = items.map { scaleFood(it, portions) }
    copyEntries(scaled, date, mealOverride = targetMeal, planned = false)
    messages.tryEmit(ctx.getString(R.string.dish_logged_again, dish.name))
}

/** Saves a logged dish as a reusable recipe (dish totals and its ingredients). */
fun MainViewModel.saveDishAsRecipe(dish: Dish) = viewModelScope.launch {
    val items = dao.foodsOfDish(dish.id)
    if (items.isEmpty()) return@launch
    val t = dishTotals(items)
    val text = items.joinToString("\n") { f ->
        f.text + (if (f.grams > 0) " (${f.grams} g)" else "") + " \u2013 ${f.kcal} kcal"
    }
    saveRecipeFull(dish.name, 1, t.kcal, t.protein, t.carbs, t.fat, t.fiber, input = text)
}

/** Looks up a typed ingredient for the dish builder (online, history, remembered products) and returns the best match. */
fun MainViewModel.lookupIngredient(text: String, grams: Int, onResult: (FoodMatch?) -> Unit) {
    viewModelScope.launch {
        val cleaned = text.trim()
        if (cleaned.isBlank()) { onResult(null); return@launch }
        val split = splitAmount(cleaned)
        val g = (if (grams > 0) grams else split?.second ?: 100).coerceIn(1, 5000)
        val q = LookupQuery(desc = (split?.first ?: cleaned).take(80), grams = g)
        val m = runCatching { FoodLookup.resolve(ctx, dao, q, selectedDate.value.toString(), "lunch", false) }.getOrNull()
        onResult(m)
    }
}

/**
 * Describes food in own words (typed in the AI sheet or spoken by voice): the AI parses the meal, looks up
 * products and shows the confirmation card. [meal] overrides the meal, [date] is the day shown in Nutrition.
 */
fun MainViewModel.aiLogText(text: String, meal: String? = null, date: LocalDate = selectedDate.value) = viewModelScope.launch {
    val clean = text.trim()
    if (clean.isBlank()) return@launch
    // Shortcuts and offline data questions never need an AI call.
    val quick = QuickCommand.parse(clean, shortcuts = foodShortcuts.value)
    if (quick.route == "shortcut" || quick.route == "local_query") {
        runQuickCommand(clean)
        return@launch
    }
    if (busy.value != null) return@launch
    busy.value = ctx.getString(R.string.data_voice_logging, clean.take(40))
    clearPending(); clearPendingActions()
    try {
        val thread = ensureThread("nutrition")
        autoTitle(thread, clean)
        val reply = coach.ask(
            clean, "nutrition", thread, meal, style = styleOf("nutrition"),
            dateOverride = date.takeIf { it != LocalDate.now() }?.toString(),
            onItems = { items -> setPending(items) },
            onSensitive = { actions -> setPendingActions(actions) }
        )
        val logged = reply?.lines()?.filter { it.startsWith("\u2705") }.orEmpty()
        val pending = pendingItems.value
        messages.tryEmit(
            when {
                pending != null && pending.isNotEmpty() -> pendingReadyText(pending)
                logged.isNotEmpty() -> logged.joinToString(" \u00B7 ")
                reply != null -> ctx.getString(R.string.data_ai_log_see_chat)
                else -> ctx.getString(R.string.data_voice_ai_unreachable)
            }
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(coach.friendly(e))
    } finally {
        busy.value = null
    }
}
