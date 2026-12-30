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
    name: String, kcal: Double, protein: Double, carbs: Double, fat: Double,
    meal: String = suggestedMeal(), date: LocalDate = selectedDate.value, fiber: Double = 0.0,
    sugar: Double = 0.0, sodium: Double = 0.0, grams: Int = 0, planned: Boolean = false
) = viewModelScope.launch {
    rememberMeal(meal)
    Repo.addFood(
        ctx,
        Food(
            date = date.toString(), text = name, kcal = kcal.dec1(), protein = protein.dec1(), carbs = carbs.dec1(), fat = fat.dec1(),
            fiber = fiber.dec1(), meal = meal, sugar = sugar.dec1(), sodium = sodium.dec1(), grams = grams.coerceIn(0, 5000),
            planned = planned
        )
    )
    refreshDataIssues()
}

/** Logs [f] for [meal] on [date] with an immediate Undo (Today's one-tap usual-meal card). */
fun MainViewModel.logFoodUndoable(f: Food, meal: String, date: LocalDate) = viewModelScope.launch {
    rememberMeal(meal)
    val copy = f.copy(id = 0, date = date.toString(), meal = meal, hcId = null, planned = false, dishId = 0)
    val id = Repo.addFood(ctx, copy)
    refreshDataIssues()
    undoBars.tryEmit(UndoBar(ctx.getString(R.string.data_snack_added, f.text), ctx.getString(R.string.common_undo)) {
        viewModelScope.launch { Repo.deleteFood(ctx, copy.copy(id = id)); refreshDataIssues() }
    })
}

fun MainViewModel.quickAdd(f: Food) = addFood(
    f.text, f.kcal, f.protein, f.carbs, f.fat, suggestedMeal(),
    fiber = f.fiber, sugar = f.sugar, sodium = f.sodium, grams = f.grams
)
fun MainViewModel.updateFood(f: Food) = viewModelScope.launch {
    Repo.updateFood(
        ctx,
        f.copy(
            kcal = f.kcal.dec1(), protein = f.protein.dec1(), carbs = f.carbs.dec1(), fat = f.fat.dec1(),
            fiber = f.fiber.dec1(), sugar = f.sugar.dec1(), sodium = f.sodium.dec1(), grams = f.grams.coerceIn(0, 5000)
        )
    )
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

/** Copies the eaten entries of one meal into another meal (never into the same meal), keeping dishes together. */
fun MainViewModel.copyMeal(entries: List<Food>, toMeal: String) = viewModelScope.launch {
    val target = normalizeMeal(toMeal) ?: toMeal
    val source = entries.firstOrNull()?.let { normalizeMeal(it.meal) ?: it.meal }
    if (entries.isEmpty() || target == source) {
        messages.tryEmit(ctx.getString(R.string.n2_copy_same_meal))
        return@launch
    }
    // Planned entries stay planned plans; only eaten entries are copied to the other meal.
    val copy = entries.filter { !it.planned }
    if (copy.isEmpty()) {
        messages.tryEmit(ctx.getString(R.string.n2_copy_nothing_eaten))
        return@launch
    }
    copyEntries(copy, selectedDate.value, mealOverride = target, planned = false)
    messages.tryEmit(ctx.getString(R.string.data_copied_items_to, copy.size, mealLabel(ctx, target)))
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
    refreshFocusSuggestion()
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
    val v = min.coerceIn(600, 1440)
    tokens.put("fast_goal", v.toLong()); fastGoalMin.value = v
    viewModelScope.launch { dao.activeFastNow()?.let { FastReminder.schedule(ctx, it.copy(goalMin = v)) } }
}
fun MainViewModel.deleteFast(f: Fast) = viewModelScope.launch {
    dao.deleteFast(f.id)
    // Deleting a completed fast must keep a running fast's goal alarm; deleting the running one clears it.
    val active = dao.activeFastNow()
    if (active != null) FastReminder.schedule(ctx, active) else FastReminder.cancel(ctx)
}

// quick commands + AI action undo
/** Routes simple one-line commands ("250 ml water", "weight 82.5", "weekly review", "undo") locally without an AI call. */
fun MainViewModel.runQuickCommand(input: String, date: LocalDate = LocalDate.now(), meal: String? = null): Boolean {
    val cmd = QuickCommand.parse(input, shortcuts = foodShortcuts.value)
    // Answers-only mode: no local command may write data (water, weight, shortcut, undo, reports, fasting).
    if (coachMode.value == "chat" && cmd.route in QUICK_WRITE_ROUTES) {
        messages.tryEmit(ctx.getString(R.string.coach2_chat_mode_blocked))
        return true
    }
    return when (cmd.route) {
        "shortcut" -> {
            val shortcut = foodShortcuts.value.firstOrNull { it.id == cmd.shortcutId }
                ?: FoodShortcuts.find(foodShortcuts.value, input)
            if (shortcut == null) {
                messages.tryEmit(ctx.getString(R.string.x_shortcut_not_found))
            } else {
                val targetMeal = normalizeMeal(meal) ?: normalizeMeal(shortcut.meal) ?: "snack"
                addFood(
                    shortcut.name, shortcut.kcal, shortcut.protein, shortcut.carbs, shortcut.fat, targetMeal,
                    date = date, fiber = shortcut.fiber, sugar = shortcut.sugar, sodium = shortcut.sodium,
                    grams = shortcut.grams
                )
            }
            true
        }
        "local_query" -> { answerLocalQuery(cmd.prompt.ifBlank { input }, meal, date.toString()); true }
        "water" -> {
            viewModelScope.launch {
                Repo.addWater(ctx, cmd.amount, date.toString())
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
private val QUICK_WRITE_ROUTES = setOf(
    "shortcut", "water", "weight", "weekly_report", "monthly_report", "undo", "fast_start", "fast_end"
)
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
/** Saves an edited water entry (amount/date) and keeps its Health Connect link in sync. */
fun MainViewModel.updateWaterEntry(w: WaterEntry) = viewModelScope.launch {
    if (w.amountMl !in 1..5000) return@launch
    Repo.updateWater(ctx, w.copy(amountMl = w.amountMl.coerceIn(1, 5000)))
}
/** Deletes one water entry; the caller can restore it with [restoreWaterEntry]. */
fun MainViewModel.deleteWaterEntry(w: WaterEntry) = viewModelScope.launch {
    Repo.deleteWater(ctx, w)
}
fun MainViewModel.restoreWaterEntry(w: WaterEntry) = viewModelScope.launch {
    // A restored entry gets a fresh row id; the repository exports it to Health Connect again with that id.
    Repo.restoreWater(ctx, w)
}

/** Adds a missed fast afterwards (history); [endTs] null keeps it running. The end must be after the start. */
fun MainViewModel.addFastManual(startTs: Long, endTs: Long?) = viewModelScope.launch {
    if (startTs <= 0L || (endTs != null && endTs <= startTs)) {
        messages.tryEmit(ctx.getString(R.string.r2_fast_invalid))
        return@launch
    }
    if (endTs == null && dao.activeFastNow() != null) {
        messages.tryEmit(ctx.getString(R.string.data_coach_fast_already))
        return@launch
    }
    val goal = fastGoalMin.value.coerceIn(600, 1440)
    val id = dao.addFast(Fast(startTs = startTs, endTs = endTs, goalMin = goal))
    if (endTs == null) dao.activeFastNow()?.let { FastReminder.schedule(ctx, it) }
    refreshDataIssues()
    val mins = endTs?.let { ((it - startTs) / 60000).coerceAtLeast(0) } ?: 0
    if (endTs != null && mins >= 60) messages.tryEmit(ctx.getString(R.string.data_fast_ended, ctx.getString(R.string.data_fast_duration_h, (mins / 60).toInt(), (mins % 60).toInt())))
    else if (endTs != null) messages.tryEmit(ctx.getString(R.string.data_fast_ended, ctx.getString(R.string.data_fast_duration_m, mins.toInt())))
    else messages.tryEmit(ctx.getString(R.string.data_fast_started))
}

/** Corrects the start and/or end time of a fast (history or running); end must be after start. */
fun MainViewModel.updateFast(f: Fast, startTs: Long, endTs: Long?) = viewModelScope.launch {
    if (startTs <= 0L || (endTs != null && endTs <= startTs)) {
        messages.tryEmit(ctx.getString(R.string.n2_fast_edit_invalid))
        return@launch
    }
    val updated = f.copy(startTs = startTs, endTs = endTs)
    dao.restoreFasts(listOf(updated))
    // Look at the really active fast: editing an old fast must not cancel the goal alarm of the running one.
    val active = dao.activeFastNow()
    if (active != null) FastReminder.schedule(ctx, active) else FastReminder.cancel(ctx)
    messages.tryEmit(ctx.getString(R.string.n2_fast_updated))
}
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
            onSensitive = { actions -> setPendingActions(actions) },
            actionsAllowed = coachMode.value != "chat"
        )
        val logged = reply?.lines()?.filter { it.startsWith("\u2705") }.orEmpty()
        // A warning note (e.g. unreadable food tag) must reach the user instead of a harmless "done".
        val warning = reply?.lines()?.map { it.trim() }?.firstOrNull { it.startsWith("\u26A0") }
        val pending = pendingItems.value
        messages.tryEmit(
            when {
                pending != null && pending.isNotEmpty() -> pendingReadyText(pending)
                logged.isNotEmpty() -> logged.joinToString(" \u00B7 ")
                warning != null -> warning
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

// barcode -> Open Food Facts; onResult(true) when a product waits in scanned, false on any error/cancel path.
fun MainViewModel.lookupBarcode(code: String, onResult: ((Boolean) -> Unit)? = null) = viewModelScope.launch {
    busy.value = ctx.getString(R.string.data_looking_up, code)
    var ok = false
    try {
        if (!Net.isOnline(ctx)) {
            messages.tryEmit(ctx.getString(R.string.data_offline_barcode))
        } else {
            val p = OpenFoodFacts.fetch(code)
            if (p == null) messages.tryEmit(ctx.getString(R.string.data_product_not_found))
            else { scanned.value = p; ok = true }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(ctx.getString(R.string.data_lookup_failed, e.message?.take(80).orEmpty()))
    } finally {
        busy.value = null
    }
    onResult?.invoke(ok)
}
fun MainViewModel.dismissScan() { scanned.value = null }
fun MainViewModel.isOnline() = Net.isOnline(ctx)
/** Online name search; empty when offline. Network errors are passed on so the search can show a retry hint. */
suspend fun MainViewModel.searchFoods(q: String): List<Product> {
    if (!Net.isOnline(ctx)) return emptyList()
    return OpenFoodFacts.search(q)
}

/** Nutrition label photo -> AI -> result waits in [scanned] for portion confirmation. */
fun MainViewModel.readLabel(uri: Uri, onResult: ((Boolean) -> Unit)? = null) = viewModelScope.launch {
    busy.value = ctx.getString(R.string.data_reading_label)
    var path: String? = null
    var ok = false
    try {
        path = withContext(Dispatchers.IO) { ImageUtil.saveJpeg(ctx, uri) }
        if (path == null) {
            messages.tryEmit(ctx.getString(R.string.data_could_not_read_photo))
        } else {
            scanned.value = coach.readLabel(path)
            ok = true
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(coach.friendly(e))
    } finally {
        // The label photo is only a temporary frame for the AI; do not keep it on disk.
        path?.let { p -> withContext(NonCancellable + Dispatchers.IO) { runCatching { java.io.File(p).delete() } } }
        busy.value = null
    }
    onResult?.invoke(ok)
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
    saveRecipeFull(
        d.name, d.servings, d.kcal.toDouble(), d.protein.toDouble(), d.carbs.toDouble(), d.fat.toDouble(),
        d.fiber.toDouble(), input = recipeInput.value
    )
    recipeDraft.value = null; recipeInput.value = null
}

/** Saves a recipe with servings and per-serving values; full recipe text is kept when [input] is given. */
fun MainViewModel.saveRecipeFull(
    name: String, servings: Int, kcal: Double, protein: Double, carbs: Double, fat: Double, fiber: Double, input: String?,
    replaceName: String? = null, sugar: Double = 0.0, sodium: Double = 0.0
) = viewModelScope.launch {
    if (name.isBlank()) return@launch
    // Renaming an edited recipe removes the old entry so no duplicate stays behind.
    val oldName = replaceName?.trim().orEmpty()
    if (oldName.isNotBlank() && !oldName.equals(name.trim(), ignoreCase = true)) {
        val withoutOld = recipes.value.filterNot { it.name.equals(oldName, ignoreCase = true) }
        if (withoutOld.size != recipes.value.size) {
            tokens.put("recipes_json", recipesPut(withoutOld)); recipes.value = withoutOld
        }
        dao.customFoodsNow().firstOrNull { it.name.equals(oldName, ignoreCase = true) }?.let { dao.deleteCustom(it.id) }
    }
    // One decimal place for every stored nutrition value (full precision is kept by callers until here).
    val k = kcal.dec1(); val p = protein.dec1(); val c = carbs.dec1(); val f = fat.dec1(); val fib = fiber.dec1()
    val sug = sugar.dec1(); val sod = sodium.dec1()
    // Overwriting a recipe with the same name updates the entry instead of adding a duplicate to My foods.
    val existingCustom = dao.customFoodsNow().firstOrNull { it.name.equals(name, ignoreCase = true) }
    if (existingCustom == null) {
        dao.addCustom(CustomFood(name = name, kcal = k, protein = p, carbs = c, fat = f, fiber = fib, sugar = sug, sodium = sod))
    } else {
        dao.restoreCustom(
            listOf(existingCustom.copy(name = name, kcal = k, protein = p, carbs = c, fat = f, fiber = fib, sugar = sug, sodium = sod))
        )
    }
    val list = recipes.value.filterNot { it.name.equals(name, ignoreCase = true) } + SavedRecipe(
        name = name, servings = servings.coerceIn(1, 50), kcal = k, protein = p, carbs = c,
        fat = f, fiber = fib, text = input?.trim().orEmpty().take(12_000), createdTs = System.currentTimeMillis(),
        sugar = sug, sodium = sod
    )
    tokens.put("recipes_json", recipesPut(list))
    recipes.value = list
    messages.tryEmit(ctx.getString(R.string.data_recipe_saved, name))
}

/** Logs [portions] servings of a saved recipe to the selected day (with Undo and sugar/sodium). */
fun MainViewModel.logRecipe(r: SavedRecipe, portions: Double = 1.0, meal: String = suggestedMeal(), planned: Boolean = false) = viewModelScope.launch {
    val s = r.scaled(portions)
    val label = when {
        portions == 1.0 -> r.name
        portions == 0.5 -> ctx.getString(R.string.data_recipe_half, r.name)
        portions == 2.0 -> ctx.getString(R.string.data_recipe_two, r.name)
        else -> "${r.name} (${portions}x)"
    }
    val m = normalizeMeal(meal) ?: meal
    rememberMeal(m)
    val copy = Food(
        date = selectedDate.value.toString(), text = label, kcal = s.kcal, protein = s.protein, carbs = s.carbs,
        fat = s.fat, fiber = s.fiber, sugar = s.sugar, sodium = s.sodium, meal = m, planned = planned
    )
    val id = Repo.addFood(ctx, copy)
    refreshDataIssues()
    undoBars.tryEmit(UndoBar(ctx.getString(R.string.data_snack_added, r.name), ctx.getString(R.string.common_undo)) {
        viewModelScope.launch { Repo.deleteFood(ctx, copy.copy(id = id)); refreshDataIssues() }
    })
}
fun MainViewModel.deleteRecipe(r: SavedRecipe) = viewModelScope.launch {
    val list = recipes.value.filterNot { it.name.equals(r.name, ignoreCase = true) }
    tokens.put("recipes_json", recipesPut(list))
    recipes.value = list
    dao.customFoodsNow().firstOrNull { it.name.equals(r.name, ignoreCase = true) }?.let { dao.deleteCustom(it.id) }
}

/** Restores a deleted recipe (undo) and re-adds its favorite food when missing. */
fun MainViewModel.restoreRecipe(r: SavedRecipe) = viewModelScope.launch {
    val list = recipes.value.filterNot { it.name.equals(r.name, ignoreCase = true) } + r
    tokens.put("recipes_json", recipesPut(list))
    recipes.value = list
    val exists = dao.customFoodsNow().any { it.name.equals(r.name, ignoreCase = true) }
    if (!exists) {
        dao.addCustom(
            CustomFood(
                name = r.name, kcal = r.kcal.dec1(), protein = r.protein.dec1(), carbs = r.carbs.dec1(),
                fat = r.fat.dec1(), fiber = r.fiber.dec1(), sugar = r.sugar.dec1(), sodium = r.sodium.dec1()
            )
        )
    }
    messages.tryEmit(ctx.getString(R.string.data_recipe_saved, r.name))
}

/** Edits an existing recipe (rename, servings, macros, text). */
fun MainViewModel.editRecipe(
    oldName: String, name: String, servings: Int, kcal: Double, protein: Double, carbs: Double, fat: Double, fiber: Double, input: String,
    sugar: Double = 0.0, sodium: Double = 0.0
) {
    saveRecipeFull(name, servings, kcal, protein, carbs, fat, fiber, input = input, replaceName = oldName, sugar = sugar, sodium = sodium)
}

/** Saves an edited favorite food (My foods), including its sugar and sodium values. */
fun MainViewModel.saveCustomEdit(c: CustomFood) = viewModelScope.launch {
    val clean = c.name.trim().take(60)
    if (clean.isBlank()) return@launch
    dao.restoreCustom(listOf(c.copy(name = clean)))
    messages.tryEmit(ctx.getString(R.string.nut_favorite_saved))
}

/** Renames a saved meal template without touching its items. */
fun MainViewModel.renameTemplate(t: MealTemplate, name: String) = viewModelScope.launch {
    val clean = name.trim().take(60)
    if (clean.isBlank()) return@launch
    dao.restoreTemplates(listOf(t.copy(name = clean)))
    messages.tryEmit(ctx.getString(R.string.data_template_saved, clean))
}

/** Saves a favorite with sugar and sodium (the older saveFavorite only carries the main macros). */
fun MainViewModel.saveFavoriteFull(
    name: String, kcal: Double, protein: Double, carbs: Double, fat: Double, fiber: Double,
    sugar: Double = 0.0, sodium: Double = 0.0
) = viewModelScope.launch {
    val clean = name.trim().take(60)
    if (clean.isBlank()) return@launch
    val values = CustomFood(
        name = clean, kcal = kcal.dec1(), protein = protein.dec1(), carbs = carbs.dec1(),
        fat = fat.dec1(), fiber = fiber.dec1(), sugar = sugar.dec1(), sodium = sodium.dec1()
    )
    val existing = runCatching { dao.customFoodsNow().firstOrNull { it.name.equals(clean, ignoreCase = true) } }.getOrNull()
    if (existing != null) {
        dao.restoreCustom(listOf(existing.copy(
            kcal = values.kcal, protein = values.protein, carbs = values.carbs, fat = values.fat,
            fiber = values.fiber, sugar = values.sugar, sodium = values.sodium
        )))
    } else dao.addCustom(values)
}

/** Logs a favorite food on the selected day with sugar/sodium and an immediate Undo. */
fun MainViewModel.logCustomFood(c: CustomFood, meal: String = suggestedMeal(), date: LocalDate = selectedDate.value) = viewModelScope.launch {
    val m = normalizeMeal(meal) ?: meal
    rememberMeal(m)
    val copy = Food(
        date = date.toString(), text = c.name, kcal = c.kcal, protein = c.protein, carbs = c.carbs, fat = c.fat,
        fiber = c.fiber, sugar = c.sugar, sodium = c.sodium, meal = m
    )
    val id = Repo.addFood(ctx, copy)
    refreshDataIssues()
    undoBars.tryEmit(UndoBar(ctx.getString(R.string.data_snack_added, c.name), ctx.getString(R.string.common_undo)) {
        viewModelScope.launch { Repo.deleteFood(ctx, copy.copy(id = id)); refreshDataIssues() }
    })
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
    // Amount first ("150 g Hähnchenbrust"): the shopping-list parser understands this form.
    val text = items.joinToString("\n") { f ->
        (if (f.grams > 0) "${f.grams} g " else "") + f.text
    }
    saveRecipeFull(dish.name, 1, t.kcal, t.protein, t.carbs, t.fat, t.fiber, input = text, sugar = t.sugar, sodium = t.sodium)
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
    // Shortcuts and offline data questions never need an AI call; logging uses the day shown in the sheet.
    val quick = QuickCommand.parse(clean, shortcuts = foodShortcuts.value)
    if (quick.route == "shortcut" || quick.route == "local_query") {
        runQuickCommand(clean, date, meal)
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
            onSensitive = { actions -> setPendingActions(actions) },
            actionsAllowed = coachMode.value != "chat"
        )
        val logged = reply?.lines()?.filter { it.startsWith("\u2705") }.orEmpty()
        // A warning note (e.g. unreadable food tag) must reach the user instead of a harmless "done".
        val warning = reply?.lines()?.map { it.trim() }?.firstOrNull { it.startsWith("\u26A0") }
        val pending = pendingItems.value
        messages.tryEmit(
            when {
                pending != null && pending.isNotEmpty() -> pendingReadyText(pending)
                logged.isNotEmpty() -> logged.joinToString(" \u00B7 ")
                warning != null -> warning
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
