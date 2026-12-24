package com.example.healthcoach.ai

import com.example.healthcoach.R
import com.example.healthcoach.data.*
import com.example.healthcoach.notify.PendingFoodNotify
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Second, focused estimate pass for items without a real product match: one batched low-temperature
 * request with strict estimation rules and the reference table. Any error keeps the tag estimate.
 */
internal suspend fun Coach.refineEstimates(
    items: List<FoodMatch>, userText: String, complete: suspend (JsonObject) -> String = { completion(it, Coach.TIMEOUT_QUICK_MS) }
): List<FoodMatch> {
    val idx = items.indices.filter { items[it].chosen.source == LOOKUP_SOURCE_ESTIMATE }
    if (idx.isEmpty() || cfg().apiKey.isBlank()) return items
    val inputs = buildJsonArray {
        idx.forEachIndexed { n, i ->
            val m = items[i]
            add(buildJsonObject {
                put("id", n)
                put("food", m.chosen.name.ifBlank { m.query.desc })
                if (m.query.brand.isNotBlank()) put("brand", m.query.brand)
                if (m.query.store.isNotBlank()) put("store", m.query.store)
                if (m.dishName.isNotBlank()) put("dish", m.dishName)
                put("grams", m.grams)
            })
        }
    }
    val payload = buildJsonObject {
        put("model", cfg().model)
        put("temperature", 0.1)
        put("max_tokens", (idx.size * 240 + 200).coerceIn(600, 4000))
        put("messages", buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", NutritionPrompts.ESTIMATOR_SYSTEM) })
            add(buildJsonObject {
                put("role", "user")
                put("content", NutritionPrompts.estimatorUser(userText.trim().take(600), inputs.toString()))
            })
        })
    }
    val raw = runCatching { complete(payload) }.getOrNull() ?: return items
    val estimates = AiActions.parseEstimateResponse(raw, idx.size)
    if (estimates.all { it == null }) return items
    val out = items.toMutableList()
    idx.forEachIndexed { n, i -> estimates[n]?.let { per -> out[i] = FoodLookup.withEstimate(out[i], per) } }
    return out
}

/**
 * Executes action tags, returns the reply with tags stripped plus a confirmation list.
 * [defaultDate] is used when a tag has no date (e.g. the day the user is viewing); [today] clamps future dates.
 */
internal suspend fun Coach.applyActions(
    raw: String, userText: String, mealOverride: String?, defaultDate: LocalDate = LocalDate.now(), today: LocalDate = LocalDate.now(),
    onItems: ((List<FoodMatch>) -> Unit)? = null, allowActions: Boolean = true,
    onSensitive: ((List<PendingAiAction>) -> Unit)? = null, confirmSensitive: Boolean = false
): String {
    // Chat mode ("answers only"): never mutate data, just remove any tag syntax the model sent.
    if (!allowActions) return stripTags(raw)
    // The model sometimes repeats an identical tag in one reply: execute each identical tag once.
    val cleanedRaw = dedupeActionTags(raw)
    var reply = cleanedRaw
    val notes = mutableListOf<String>()
    var logFailed = false
    // Audit/undo writes must never fail silently: remember the error and tell the user at the end.
    fun logAction(block: () -> Unit) {
        try { block() } catch (e: Exception) { logFailed = true }
    }
    fun obj(s: String) = runCatching { Json.parseToJsonElement(s).jsonObject }.getOrNull()
    fun JsonObject.i(k: String): Int? = this[k].dbl()?.roundToInt()
    fun JsonObject.num(vararg keys: String): Int? {
        for (k in keys) {
            val v = this[k]?.dbl() ?: continue
            return v.roundToInt()
        }
        return null
    }
    fun JsonObject.date(planned: Boolean = false): LocalDate =
        AiActions.resolveDate(this["date"].str(), today, defaultDate, maxFutureDays = if (planned) 30 else 0)
    // "Chicken (200 g)" or "Chicken 200 g" -> ("Chicken", 200); plain names stay unchanged.
    fun weightEnd(rawName: String): Pair<String, Int>? {
        val m = Regex("""^(.*?)\s*\(?\s*(\d{1,4})\s*(?:g|ml)\s*\)?\s*$""", RegexOption.IGNORE_CASE)
            .matchEntire(rawName.trim()) ?: return null
        val name = m.groupValues[1].trim()
        val g = m.groupValues[2].toIntOrNull() ?: return null
        return if (name.isNotEmpty() && g in 1..5000) name to g else null
    }
    // Destructive or stopping actions (deletes, clearing done shopping items, ending a fast) never run silently:
    // without confirmSensitive they are held back and returned/queued as pending until the user confirms.
    val pendingSensitive = mutableListOf<PendingAiAction>()
    var actionRaw = cleanedRaw
    if (!confirmSensitive) {
        fun holdTag(tagText: String, action: PendingAiAction?) {
            if (action == null) return
            pendingSensitive += action
            actionRaw = actionRaw.replace(tagText, "")
        }
        for (m in delTag.findAll(cleanedRaw)) {
            val id = obj(m.groupValues[1])?.get("id").lng()
            if (id != 0L) dao.foodById(id)?.let { old ->
                holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_food, old.text)))
            }
        }
        for (m in delWorkoutTag.findAll(cleanedRaw)) {
            val id = obj(m.groupValues[1])?.get("id").lng()
            if (id != 0L) dao.workoutById(id)?.let { old ->
                holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_workout, old.name)))
            }
        }
        for (m in favoriteTag.findAll(cleanedRaw)) {
            val j = obj(m.groupValues[1]) ?: continue
            if ((j["delete"] as? JsonPrimitive)?.booleanOrNull != true) continue
            val id = j["id"].lng()
            val name = j["name"].str()?.trim().orEmpty()
            val old = runCatching { dao.allCustom() }.getOrDefault(emptyList())
                .firstOrNull { (id != 0L && it.id == id) || (name.isNotBlank() && it.name.equals(name, true)) }
            if (old != null) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_favorite, old.name)))
        }
        for (m in templateTag.findAll(cleanedRaw)) {
            val j = obj(m.groupValues[1]) ?: continue
            if ((j["delete"] as? JsonPrimitive)?.booleanOrNull != true) continue
            val id = j["id"].lng()
            val old = runCatching { dao.allTemplates() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
            if (old != null) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_template, old.name)))
        }
        for (m in routineTag.findAll(cleanedRaw)) {
            val j = obj(m.groupValues[1]) ?: continue
            if ((j["delete"] as? JsonPrimitive)?.booleanOrNull != true) continue
            val id = j["id"].lng()
            val old = runCatching { dao.allRoutines() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
            if (old != null) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_routine, old.name)))
        }
        for (m in planTag.findAll(cleanedRaw)) {
            val j = obj(m.groupValues[1]) ?: continue
            if ((j["delete"] as? JsonPrimitive)?.booleanOrNull != true) continue
            val id = j["id"].lng()
            val old = runCatching { dao.allPlan() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
            if (old != null) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_plan, old.name)))
        }
        for (m in shoppingTag.findAll(cleanedRaw)) {
            val j = obj(m.groupValues[1]) ?: continue
            if ((j["clear_done"] as? JsonPrimitive)?.booleanOrNull != true) continue
            val done = runCatching { dao.allShopping().count { it.done } }.getOrDefault(0)
            if (done > 0) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_clear_shopping, done)))
        }
        for (m in fastTag.findAll(cleanedRaw)) {
            val j = obj(m.groupValues[1]) ?: continue
            if (j["action"].str()?.lowercase() != "end") continue
            val active = runCatching { dao.activeFastNow() }.getOrNull() ?: continue
            holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_end_fast, active.goalMin)))
        }
    }
    // New-style food logging: the AI names dishes (<dish> with ingredients) or single products (<item>);
    // the app looks every product up in parallel (max 4 at once) and the user confirms before anything is saved.
    class LookupTask(val j: JsonObject, val dishName: String, val dishKey: String)
    class FoodGroup(
        val dishName: String, val dishKey: String, val declaredTotal: Int,
        val tasks: List<LookupTask>, val fallback: LookupTask?
    )
    val groups = mutableListOf<FoodGroup>()
    suspend fun resolveItem(j: JsonObject, dishName: String = "", dishKey: String = ""): FoodMatch? {
        val planned = (j["planned"] as? JsonPrimitive)?.booleanOrNull ?: false
        val date = j.date(planned)
        val rawName = (j["desc"].str() ?: j["text"].str() ?: j["name"].str() ?: "").trim()
        if (rawName.isBlank()) return null
        val taggedGrams = j.num("grams", "weight", "weight_g", "amount_g", "portion_g", "quantity_g") ?: 0
        val fromName = if (taggedGrams <= 0) weightEnd(rawName) else null
        val grams = (if (taggedGrams > 0) taggedGrams else fromName?.second ?: 0).coerceIn(0, 5000)
        val q = LookupQuery(
            desc = (fromName?.first ?: rawName).take(80),
            brand = j["brand"].str()?.trim().orEmpty().take(40),
            store = j["store"].str()?.trim().orEmpty().take(30),
            grams = grams,
            estKcal = j.num("estKcal", "kcal", "calories") ?: 0,
            estProtein = j.num("estProtein", "protein", "proteins") ?: 0,
            estCarbs = j.num("estCarbs", "carbs", "carbohydrates", "carbohydrate") ?: 0,
            estFat = j.num("estFat", "fat", "fats") ?: 0,
            estPer100 = AiActions.estimateFromTag(j, grams)
        )
        val meal = mealOverride ?: normalizeMeal(j["meal"].str()) ?: suggestedMeal()
        return Coach.lookupCall(ctx, dao, q, date.toString(), meal, planned).copy(dishName = dishName, dishKey = dishKey)
    }
    var dishSeq = 0
    for (m in dishTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val name = (j["name"].str() ?: j["desc"].str() ?: j["title"].str() ?: "").trim().take(70)
            val meal = mealOverride ?: normalizeMeal(j["meal"].str()) ?: suggestedMeal()
            val planned = (j["planned"] as? JsonPrimitive)?.booleanOrNull ?: false
            val date = j.date(planned)
            val ingredients = (j["ingredients"]?.jsonArray ?: j["items"]?.jsonArray)
                ?.mapNotNull { runCatching { it.jsonObject }.getOrNull() }.orEmpty()
            val declaredTotal = j.num("grams", "weight", "totalGrams", "total_grams", "amount_g") ?: 0
            val key = "dish_${dishSeq++}_${date}_$meal"
            val dishName = name.ifBlank { ctx.getString(R.string.dish_label) }
            val tasks = ingredients.map { ing ->
                val merged = buildJsonObject {
                    ing.forEach { (k, v) -> put(k, v) }
                    if (ing["date"] == null) put("date", date.toString())
                    if (ing["meal"] == null) put("meal", meal)
                    if (ing["planned"] == null) put("planned", planned)
                }
                LookupTask(merged, dishName, key)
            }
            // A dish without usable ingredients is looked up by its own name as one product.
            // All other fields (weight, macro names and aliases, per-100 g values) are kept.
            val fallback = if (name.isNotBlank()) LookupTask(buildJsonObject {
                j.forEach { (k, v) -> if (k != "ingredients" && k != "items") put(k, v) }
                put("desc", name)
                put("date", date.toString()); put("meal", meal); put("planned", planned)
            }, name, key) else null
            groups += FoodGroup(dishName, key, declaredTotal, tasks, fallback)
        }
        reply = reply.replace(m.value, "")
    }
    for (m in itemTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j -> groups += FoodGroup("", "", 0, listOf(LookupTask(j, "", "")), null) }
        reply = reply.replace(m.value, "")
    }
    // Legacy <food> tags are locked down: they never run (no lookup, no write). New food must use
    // <dish> or <item> and goes through the confirmation card. The tag text is still stripped below.
    if (addTag.containsMatchIn(actionRaw)) notes += ctx.getString(R.string.data_coach_legacy_food_ignored)
    if (groups.isNotEmpty()) {
        // All lookups run in parallel (max 4 at once); results keep the tag order.
        val resolvedAll = coroutineScope {
            val sem = Semaphore(4)
            groups.flatMap { it.tasks }.map { t -> async { sem.withPermit { resolveItem(t.j, t.dishName, t.dishKey) } } }.awaitAll()
        }
        val resolvedItems = mutableListOf<FoodMatch>()
        var idx = 0
        for (g in groups) {
            val n = g.tasks.size
            val list = resolvedAll.subList(idx, idx + n).filterNotNull().toMutableList()
            idx += n
            val fb = g.fallback
            if (list.isEmpty() && fb != null) resolveItem(fb.j, fb.dishName, fb.dishKey)?.let { list += it }
            // A named total weight wins over the sum of the ingredient estimates.
            if (g.declaredTotal in 1..5000 && list.isNotEmpty()) {
                val scaled = AiActions.scaleDishGrams(list.map { it.grams }, g.declaredTotal)
                for (k in list.indices) {
                    val m = list[k]
                    if (scaled[k] != m.grams) list[k] = FoodLookup.recalc(m, scaled[k], m.chosen)
                }
            }
            resolvedItems += list
        }
        if (resolvedItems.isNotEmpty()) {
            // Items without a real product match get a second, focused estimate pass before the user sees them.
            val finalItems = refineEstimates(resolvedItems, userText)
            if (onItems != null) {
                onItems(finalItems)
                val dishes = finalItems.map { it.dishKey }.filter { it.isNotBlank() }.distinct().size
                val ingredients = ctx.resources.getQuantityString(R.plurals.dish_ingredients_count, finalItems.size, finalItems.size)
                notes += if (dishes > 0) ctx.resources.getQuantityString(R.plurals.data_coach_dishes_ready, dishes, dishes, ingredients)
                else ctx.resources.getQuantityString(R.plurals.data_coach_items_ready, finalItems.size, finalItems.size)
            } else {
                // No confirmation UI attached (e.g. a background job): queue the items durably. Nothing is
                // written to the diary until the user confirms them in the card on the next app open.
                PendingFoodStore.append(tokens, finalItems)
                runCatching { PendingFoodNotify.notify(ctx, PendingFoodStore.load(tokens).size) }
                notes += ctx.getString(R.string.data_coach_items_waiting)
            }
        }
    }
    for (m in editTag.findAll(actionRaw)) {
        val j = obj(m.groupValues[1])
        val old = j?.get("id").lng().takeIf { it != 0L }?.let { dao.foodById(it) }
        if (j != null && old != null) {
            val planned = (j["planned"] as? JsonPrimitive)?.booleanOrNull ?: old.planned
            val date = if (j["date"] != null) j.date(planned) else LocalDate.parse(old.date)
            val newGrams = j.num("grams", "weight", "weight_g", "amount_g", "portion_g", "quantity_g")
            val grams = newGrams?.coerceIn(0, 5000) ?: old.grams
            // A changed weight rescales the macros proportionally; explicit values in the tag win.
            val factor = if (old.grams > 0 && newGrams != null && grams != old.grams) grams.toDouble() / old.grams else null
            fun scaled(v: Int): Int = factor?.let { (v * it).roundToInt().coerceAtLeast(0) } ?: v
            val n = old.copy(
                date = date.toString(),
                text = j["desc"].str() ?: j["text"].str() ?: j["name"].str() ?: old.text,
                kcal = j.num("kcal", "calories", "energy_kcal", "energy") ?: scaled(old.kcal),
                protein = j.num("protein", "proteins", "protein_g") ?: scaled(old.protein),
                carbs = j.num("carbs", "carbohydrates", "carbs_g", "carbohydrate") ?: scaled(old.carbs),
                fat = j.num("fat", "fats", "fat_g") ?: scaled(old.fat),
                fiber = j.num("fiber", "fibre", "fiber_g") ?: scaled(old.fiber),
                sugar = j.num("sugar", "sugars", "sugar_g") ?: scaled(old.sugar),
                sodium = j.num("sodium", "sodium_mg", "salt_mg") ?: scaled(old.sodium),
                grams = grams,
                planned = planned,
                meal = normalizeMeal(j["meal"].str()) ?: old.meal
            )
            Repo.updateFood(ctx, n)
            logAction { ActionLog.add(tokens, "food_edited", n.text, buildJsonObject { put("old", ActionUndo.foodJson(old)) }) }
            notes += if (date == today) ctx.getString(R.string.data_coach_updated_food, n.text, n.kcal, mealLabel(ctx, n.meal))
            else ctx.getString(R.string.data_coach_updated_food_on, n.text, n.kcal, mealLabel(ctx, n.meal), n.date)
        } else notes += ctx.getString(R.string.data_coach_food_not_found_edit)
        reply = reply.replace(m.value, "")
    }
    for (m in delTag.findAll(actionRaw)) {
        val id = obj(m.groupValues[1])?.get("id").lng()
        val old = if (id != 0L) dao.foodById(id) else null
        if (old != null) {
            Repo.deleteFood(ctx, old)
            logAction { ActionLog.add(tokens, "food_deleted", old.text, buildJsonObject { put("food", ActionUndo.foodJson(old)) }) }
            notes += ctx.getString(R.string.data_coach_removed_food, old.text)
        }
        else notes += ctx.getString(R.string.data_coach_food_not_found_delete)
        reply = reply.replace(m.value, "")
    }
    for (m in targetTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val oldTargets = buildJsonObject {
                listOf("t_kcal", "t_protein", "t_carbs", "t_fat", "t_fiber", "t_sugar", "t_sodium").forEach { k -> put(k, tokens.long(k)) }
            }
            j.i("kcal")?.let { tokens.put("t_kcal", (if (it == 0) 0 else it.coerceIn(800, 6000)).toLong()) }
            j.i("protein")?.let { tokens.put("t_protein", it.coerceIn(0, 400).toLong()) }
            j.i("carbs")?.let { tokens.put("t_carbs", it.coerceIn(0, 800).toLong()) }
            j.i("fat")?.let { tokens.put("t_fat", it.coerceIn(0, 300).toLong()) }
            j.i("fiber")?.let { tokens.put("t_fiber", it.coerceIn(1, 300).toLong()) }
            j.i("sugar")?.let { tokens.put("t_sugar", it.coerceIn(1, 500).toLong()) }
            j.i("sodium")?.let { tokens.put("t_sodium", it.coerceIn(500, 10000).toLong()) }
            notes += ctx.getString(
                R.string.data_coach_targets_updated,
                tokens.long("t_kcal"), tokens.long("t_protein"), tokens.long("t_carbs"), tokens.long("t_fat")
            )
            logAction { ActionLog.add(tokens, "targets", notes.last(), buildJsonObject { put("old", oldTargets) }) }
            Repo.refreshWidget(ctx)
        }
        reply = reply.replace(m.value, "")
    }
    for (m in waterTag.findAll(actionRaw)) {
        val j = obj(m.groupValues[1])
        val ml = j?.get("ml")?.dbl()?.roundToInt()?.coerceIn(1, 2000) ?: 0
        if (ml > 0 && j != null) {
            // Water belongs to today unless the tag names an explicit date (the viewed day is NOT used).
            val date = AiActions.resolveDate(j["date"].str(), today, today, 0)
            val waterId = Repo.addWater(ctx, ml, date.toString())
            logAction { ActionLog.add(tokens, "water_added", "$ml ml", ActionUndo.idsJson(listOf(waterId))) }
            notes += if (date == today) ctx.getString(R.string.data_coach_water_logged, ml)
            else ctx.getString(R.string.data_coach_water_logged_on, ml, date.toString())
        }
        reply = reply.replace(m.value, "")
    }
    for (m in workoutTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val name = j["name"].str()?.takeIf { it.isNotBlank() } ?: ctx.getString(R.string.data_default_workout_name)
            val zone = ZoneId.systemDefault()
            // Workouts without a date belong to the day the user is viewing (same rule as food).
            val date = AiActions.resolveDate(j["date"].str(), today, defaultDate, 0)
            val start = date.atTime(LocalTime.now().withSecond(0).withNano(0)).atZone(zone).toInstant().toEpochMilli()
            val durationMin = (j["durationMin"].dbl()?.roundToInt() ?: 0).coerceIn(0, 600)
            val description = (j["description"].str() ?: j["notes"].str() ?: "").take(2000)
            // Deduplicate: same day, similar name and (same duration, same description or start within ±15 min).
            val existingWorkouts = dao.workoutsSince(date.minusDays(1).toString())
            // A row with the content-derived id is the exact same tag (even hours later): never add it twice.
            val baseId = AiActions.workoutId(date.toString(), name, durationMin, description)
            val sameContent = dao.workoutById(baseId)?.takeIf { it.date == date.toString() }
            val duplicate = AiActions.findDuplicateWorkout(existingWorkouts, date.toString(), start, name, durationMin, description)
                ?: sameContent
            if (duplicate != null) {
                notes += ctx.getString(R.string.data_coach_workout_duplicate, duplicate.name, duplicate.date)
            } else {
                // Hash collision with an unrelated row (very rare): resolve with a deterministic suffix.
                var bump = 0
                var workoutId = baseId
                while (bump < 100 && dao.workoutById(workoutId) != null) {
                    bump++
                    workoutId = AiActions.workoutId(date.toString(), name, durationMin, description, bump)
                }
                val w = Workout(
                    id = workoutId,
                    date = date.toString(), startTs = start, name = name.take(80), type = j["type"].str() ?: "Workout",
                    durationMin = durationMin,
                    distanceKm = 0.0, kcal = (j["kcal"].dbl() ?: 0.0).coerceIn(0.0, 5000.0), avgHr = 0.0,
                    description = description, source = "manual"
                )
                Repo.addWorkout(ctx, w)
                logAction { ActionLog.add(tokens, "workout_added", w.name, buildJsonObject { put("id", w.id) }) }
                notes += (if (date == today) ctx.getString(R.string.data_coach_workout_logged, w.name)
                else ctx.getString(R.string.data_coach_workout_logged_on, w.name, w.date)) +
                    (if (w.durationMin > 0) ctx.getString(R.string.data_coach_workout_minutes, w.durationMin) else "")
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in editWorkoutTag.findAll(actionRaw)) {
        val j = obj(m.groupValues[1])
        val old = j?.get("id").lng().takeIf { it != 0L }?.let { dao.workoutById(it) }
        if (j != null && old != null) {
            val zone = ZoneId.systemDefault()
            val date = if (j["date"] != null) j.date() else LocalDate.parse(old.date)
            val start = if (date.toString() == old.date) old.startTs
            else date.atTime(LocalTime.now().withSecond(0).withNano(0)).atZone(zone).toInstant().toEpochMilli()
            val n = old.copy(
                date = date.toString(), startTs = start,
                name = j["name"].str()?.takeIf { it.isNotBlank() }?.take(80) ?: old.name,
                type = j["type"].str() ?: old.type,
                durationMin = j.i("durationMin")?.coerceIn(0, 600) ?: old.durationMin,
                kcal = (j["kcal"].dbl() ?: old.kcal).coerceIn(0.0, 5000.0),
                description = (j["description"].str() ?: j["notes"].str() ?: old.description).take(2000)
            )
            Repo.updateWorkout(ctx, n)
            logAction { ActionLog.add(tokens, "workout_edited", n.name, buildJsonObject { put("old", ActionUndo.workoutJson(old)) }) }
            notes += ctx.getString(R.string.data_coach_workout_updated, n.name, n.date)
        } else notes += ctx.getString(R.string.data_coach_workout_not_found)
        reply = reply.replace(m.value, "")
    }
    for (m in delWorkoutTag.findAll(actionRaw)) {
        val id = obj(m.groupValues[1])?.get("id").lng()
        val old = if (id != 0L) dao.workoutById(id) else null
        if (old != null) {
            Repo.deleteWorkout(ctx, old)
            logAction { ActionLog.add(tokens, "workout_deleted", old.name, buildJsonObject { put("old", ActionUndo.workoutJson(old)) }) }
            notes += ctx.getString(R.string.data_coach_workout_deleted, old.name, old.date)
        }
        else notes += ctx.getString(R.string.data_coach_workout_not_found)
        reply = reply.replace(m.value, "")
    }
    for (m in weightTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val kg = j["kg"]?.dbl()?.takeIf { it in 20.0..400.0 }
            if (kg != null) {
                val zone = ZoneId.systemDefault()
                // Weight belongs to today unless the tag names an explicit date (the viewed day is NOT used).
                val date = AiActions.resolveDate(j["date"].str(), today, today, 0)
                val ts = if (date == today) System.currentTimeMillis()
                else date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
                val fat = j["fat"]?.dbl()?.takeIf { it in 1.0..80.0 }
                dao.upsertBody(listOf(Body(ts, kg, fat, null)))
                logAction { ActionLog.add(tokens, "weight_added", kg.toString(), buildJsonObject { put("ts", ts) }) }
                val kgText = String.format(java.util.Locale.getDefault(), "%.1f", kg)
                notes += if (date == today) ctx.getString(R.string.data_coach_weight_logged, kgText)
                else ctx.getString(R.string.data_coach_weight_logged_on, kgText, date.toString())
            }
        }
        reply = reply.replace(m.value, "")
    }

    // ---- extended action tags (coach v2) ----
    fun hhmm(s: String?): Int? {
        val m = Regex("""^(\d{1,2}):(\d{2})$""").find(s?.trim().orEmpty()) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val mi = m.groupValues[2].toIntOrNull() ?: return null
        return if (h in 0..23 && mi in 0..59) h * 60 + mi else null
    }
    for (m in goalTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val keys = listOf("water_goal", "step_goal", "sleep_goal", "workout_goal", "weight_goal", "fast_goal")
            val old = buildJsonObject { keys.forEach { k -> put(k, tokens.long(k)) } }
            j.i("water")?.let { tokens.put("water_goal", it.coerceIn(500, 10000).toLong()) }
            j.i("steps")?.let { tokens.put("step_goal", it.coerceIn(1000, 50000).toLong()) }
            j.i("sleep")?.let { tokens.put("sleep_goal", it.coerceIn(300, 720).toLong()) }
            j.i("workouts")?.let { tokens.put("workout_goal", it.coerceIn(1, 14).toLong()) }
            j["weight"]?.dbl()?.takeIf { it in 20.0..400.0 }?.let { tokens.put("weight_goal", ActionUndo.kg10(it)) }
            j.i("fast")?.let { tokens.put("fast_goal", it.coerceIn(600, 1440).toLong()) }
            notes += ctx.getString(
                R.string.data_coach_goals_updated, tokens.long("water_goal"), tokens.long("step_goal"),
                tokens.long("sleep_goal"), tokens.long("workout_goal")
            )
            logAction { ActionLog.add(tokens, "goals", notes.last(), buildJsonObject { put("old", old) }) }
            Repo.refreshWidget(ctx)
        }
        reply = reply.replace(m.value, "")
    }
    for (m in favoriteTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            if ((j["delete"] as? JsonPrimitive)?.booleanOrNull == true) {
                val id = j["id"].lng()
                val name = j["name"].str()?.trim().orEmpty()
                val old = runCatching { dao.allCustom() }.getOrDefault(emptyList())
                    .firstOrNull { (id != 0L && it.id == id) || (name.isNotBlank() && it.name.equals(name, true)) }
                if (old != null) {
                    dao.deleteCustom(old.id)
                    logAction {
                        ActionLog.add(tokens, "favorite_deleted", old.name, buildJsonObject {
                            put("item", buildJsonObject {
                                put("id", old.id); put("name", old.name); put("kcal", old.kcal); put("protein", old.protein)
                                put("carbs", old.carbs); put("fat", old.fat); put("fiber", old.fiber); put("favorite", old.favorite)
                            })
                        })
                    }
                    notes += ctx.getString(R.string.data_coach_favorite_removed, old.name)
                } else notes += ctx.getString(R.string.data_coach_favorite_not_found)
            } else {
                val name = (j["name"].str() ?: j["desc"].str() ?: "").trim().take(60)
                if (name.isNotBlank()) {
                    val existing = runCatching { dao.allCustom() }.getOrDefault(emptyList()).firstOrNull { it.name.equals(name, true) }
                    if (existing != null) {
                        notes += ctx.getString(R.string.data_coach_favorite_exists, existing.name)
                    } else {
                        val c = CustomFood(
                            name = name, kcal = (j.num("kcal", "calories") ?: 0).coerceIn(0, 5000),
                            protein = (j.num("protein") ?: 0).coerceIn(0, 500), carbs = (j.num("carbs") ?: 0).coerceIn(0, 1000),
                            fat = (j.num("fat") ?: 0).coerceIn(0, 500), fiber = (j.num("fiber") ?: 0).coerceIn(0, 300),
                            favorite = (j["favorite"] as? JsonPrimitive)?.booleanOrNull ?: true
                        )
                        val id = dao.addCustom(c)
                        logAction { ActionLog.add(tokens, "favorite_added", c.name, buildJsonObject { put("id", id) }) }
                        notes += ctx.getString(R.string.data_coach_favorite_saved, c.name)
                    }
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in templateTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            if ((j["delete"] as? JsonPrimitive)?.booleanOrNull == true) {
                val id = j["id"].lng()
                val old = runCatching { dao.allTemplates() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
                if (old != null) {
                    dao.deleteTemplate(old.id)
                    logAction {
                        ActionLog.add(tokens, "template_deleted", old.name, buildJsonObject {
                            put("item", buildJsonObject {
                                put("id", old.id); put("name", old.name); put("meal", old.meal); put("items", old.items)
                            })
                        })
                    }
                    notes += ctx.getString(R.string.data_coach_template_removed, old.name)
                }
            } else {
                val name = (j["name"].str() ?: j["title"].str() ?: "").trim().take(60)
                val meal = normalizeMeal(j["meal"].str()) ?: suggestedMeal()
                val arr = j["items"]?.jsonArray ?: j["entries"]?.jsonArray
                val entries = arr?.mapNotNull { runCatching { it.jsonObject }.getOrNull() }?.mapNotNull { it0 ->
                    val n = (it0["desc"].str() ?: it0["text"].str() ?: it0["name"].str() ?: "").trim()
                    if (n.isBlank()) null else Food(
                        date = "", text = n.take(70), kcal = (it0.num("kcal", "calories") ?: 0).coerceIn(0, 5000),
                        protein = (it0.num("protein") ?: 0).coerceIn(0, 500), carbs = (it0.num("carbs", "carbohydrates") ?: 0).coerceIn(0, 1000),
                        fat = (it0.num("fat") ?: 0).coerceIn(0, 500), fiber = (it0.num("fiber") ?: 0).coerceIn(0, 300),
                        grams = (it0.num("grams", "weight") ?: 0).coerceIn(0, 5000), meal = meal
                    )
                }.orEmpty()
                if (name.isNotBlank() && entries.isNotEmpty()) {
                    val t = MealTemplate(name = name, meal = meal, items = encodeItems(entries))
                    val id = dao.addTemplate(t)
                    logAction { ActionLog.add(tokens, "template_added", t.name, buildJsonObject { put("id", id) }) }
                    notes += ctx.getString(R.string.data_coach_template_saved, t.name, entries.size)
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in routineTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            if ((j["delete"] as? JsonPrimitive)?.booleanOrNull == true) {
                val id = j["id"].lng()
                val old = runCatching { dao.allRoutines() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
                if (old != null) {
                    dao.deleteRoutine(old.id)
                    logAction {
                        ActionLog.add(tokens, "routine_deleted", old.name, buildJsonObject {
                            put("item", buildJsonObject {
                                put("id", old.id); put("name", old.name); put("createdTs", old.createdTs); put("items", old.items)
                            })
                        })
                    }
                    notes += ctx.getString(R.string.data_coach_routine_removed, old.name)
                }
            } else {
                val name = (j["name"].str() ?: "").trim().take(60)
                val lines = when (val it0 = j["items"]) {
                    is kotlinx.serialization.json.JsonArray -> it0.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
                    is JsonPrimitive -> it0.contentOrNull.orEmpty().lines().map { it.trim() }
                    else -> emptyList()
                }.filter { it.isNotEmpty() }
                if (name.isNotBlank() && lines.isNotEmpty()) {
                    val r = Routine(name = name, createdTs = System.currentTimeMillis(), items = lines.joinToString("\n").take(4000))
                    val id = dao.addRoutine(r)
                    logAction { ActionLog.add(tokens, "routine_added", r.name, buildJsonObject { put("id", id) }) }
                    notes += ctx.getString(R.string.data_coach_routine_saved, r.name, lines.size)
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in planTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            if ((j["delete"] as? JsonPrimitive)?.booleanOrNull == true) {
                val id = j["id"].lng()
                val old = runCatching { dao.allPlan() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
                if (old != null) {
                    dao.deletePlan(old.id)
                    logAction {
                        ActionLog.add(tokens, "plan_deleted", old.name, buildJsonObject {
                            put("item", buildJsonObject {
                                put("id", old.id); put("date", old.date); put("meal", old.meal); put("name", old.name)
                                put("servingsX100", old.servingsX100); put("kcal", old.kcal); put("protein", old.protein)
                                put("carbs", old.carbs); put("fat", old.fat); put("fiber", old.fiber); put("grams", old.grams)
                                put("recipe", old.recipe); put("ingredients", old.ingredients)
                            })
                        })
                    }
                    notes += ctx.getString(R.string.data_coach_plan_removed, old.name, old.date)
                }
            } else {
                val rawDate = j["date"].str()?.trim().orEmpty()
                val parsedDate = AiActions.parseDate(rawDate, today)
                val date = parsedDate ?: today
                val meal = normalizeMeal(j["meal"].str()) ?: suggestedMeal()
                val name = (j["name"].str() ?: j["desc"].str() ?: "").trim().take(80)
                if (parsedDate != null && parsedDate.isAfter(today.plusDays(30))) {
                    notes += ctx.getString(R.string.data_coach_date_too_far, rawDate)
                } else if (name.isNotBlank()) {
                    val servings = (j["servings"]?.dbl() ?: 1.0).coerceIn(0.1, 20.0)
                    val p = PlanEntry(
                        date = date.toString(), meal = meal, name = name,
                        servingsX100 = (servings * 100).roundToInt(),
                        kcal = (j.num("kcal", "calories") ?: 0).coerceIn(0, 10000),
                        protein = (j.num("protein") ?: 0).coerceIn(0, 1000), carbs = (j.num("carbs") ?: 0).coerceIn(0, 2000),
                        fat = (j.num("fat") ?: 0).coerceIn(0, 1000), fiber = (j.num("fiber") ?: 0).coerceIn(0, 300),
                        grams = (j.num("grams") ?: 0).coerceIn(0, 10000)
                    )
                    val id = dao.addPlan(p)
                    logAction { ActionLog.add(tokens, "plan_added", p.name, ActionUndo.idsJson(listOf(id))) }
                    notes += ctx.getString(R.string.data_coach_plan_added, p.name, p.date, mealLabel(ctx, p.meal))
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in shoppingTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            if ((j["clear_done"] as? JsonPrimitive)?.booleanOrNull == true) {
                val done = runCatching { dao.allShopping().filter { it.done } }.getOrDefault(emptyList())
                if (done.isNotEmpty()) {
                    dao.clearDoneShopping()
                    logAction {
                        ActionLog.add(tokens, "shopping_cleared", "shopping", buildJsonObject {
                            put("items", buildJsonArray {
                                done.forEach { e ->
                                    add(buildJsonObject {
                                        put("id", e.id); put("name", e.name); put("amount", e.amount); put("done", e.done)
                                        put("createdTs", e.createdTs); put("fromPlan", e.fromPlan)
                                    })
                                }
                            })
                        })
                    }
                    notes += ctx.getString(R.string.data_coach_shopping_cleared, done.size)
                }
            } else if ((j["done"] as? JsonPrimitive)?.booleanOrNull == true) {
                val id = j["id"].lng()
                val old = runCatching { dao.allShopping() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
                if (old != null) {
                    dao.setShoppingDone(old.id, true)
                    logAction { ActionLog.add(tokens, "shopping_done", old.name, buildJsonObject { put("id", old.id); put("old", old.done) }) }
                    notes += ctx.getString(R.string.data_coach_shopping_done, old.name)
                }
            } else {
                val names: List<Pair<String, String>> = when (val it0 = j["items"] ?: j["name"].takeIf { j["item"] == null }) {
                    is kotlinx.serialization.json.JsonArray -> it0.mapNotNull { e ->
                        when (e) {
                            is JsonPrimitive -> e.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { it to "" }
                            is JsonObject -> (e["name"].str() ?: e["item"].str())?.trim()?.takeIf { it.isNotEmpty() }?.let { it to (e["amount"].str()?.trim().orEmpty()) }
                            else -> null
                        }
                    }
                    is JsonPrimitive -> it0.contentOrNull.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
                        .map { line -> line.substringBefore('|').trim() to line.substringAfter('|', "").trim() }
                    else -> emptyList()
                }
                val open = runCatching { dao.allShopping() }.getOrDefault(emptyList())
                val newIds = mutableListOf<Long>()
                names.take(30).forEachIndexed { idx, (name, amount) ->
                    val clean = name.take(70)
                    if (clean.isNotBlank() && open.none { !it.done && it.name.equals(clean, true) }) {
                        val sid = dao.addShopping(ShoppingItem(name = clean, amount = amount.take(40), createdTs = System.currentTimeMillis() + idx))
                        newIds += sid
                    }
                }
                if (newIds.isNotEmpty()) {
                    logAction { ActionLog.add(tokens, "shopping_added", newIds.size.toString(), ActionUndo.idsJson(newIds)) }
                    notes += ctx.resources.getQuantityString(R.plurals.data_coach_shopping_added, newIds.size, newIds.size)
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in reminderTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val boolKeys = listOf("rem_meals" to "meals", "rem_water" to "water", "rem_planned" to "planned", "rem_workout" to "workout")
            val timeKeys = listOf("rem_ws" to "water_start", "rem_we" to "water_end", "rem_pt" to "plan_time", "rem_wt" to "workout_time", "rem_et" to "evening")
            val old = buildJsonObject {
                boolKeys.forEach { (k, _) -> put(k, tokens.long(k)) }
                timeKeys.forEach { (k, _) -> put(k, tokens.long(k)) }
            }
            var changed = false
            boolKeys.forEach { (k, jk) ->
                ((j[jk] as? JsonPrimitive)?.booleanOrNull)?.let { tokens.put(k, if (it) 1L else 0L); changed = true }
            }
            timeKeys.forEach { (k, jk) -> hhmm(j[jk].str())?.let { tokens.put(k, it.toLong()); changed = true } }
            if (changed) {
                runCatching { com.example.healthcoach.notify.Reminders.reschedule(ctx) }
                notes += ctx.getString(R.string.data_coach_reminders_updated)
                logAction { ActionLog.add(tokens, "reminder", notes.last(), buildJsonObject { put("old", old) }) }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in fastTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            when (j["action"].str()?.lowercase()) {
                "start" -> {
                    val active = runCatching { dao.activeFastNow() }.getOrNull()
                    if (active != null) {
                        notes += ctx.getString(R.string.data_coach_fast_already)
                    } else {
                        val goalMin = (j.i("goalMin") ?: tokens.long("fast_goal").toInt().takeIf { it in 600..1440 } ?: 960).coerceIn(600, 1440)
                        val id = dao.addFast(Fast(startTs = System.currentTimeMillis(), goalMin = goalMin))
                        logAction { ActionLog.add(tokens, "fast_started", "$goalMin", buildJsonObject { put("id", id) }) }
                        notes += ctx.getString(R.string.data_coach_fast_started, goalMin)
                    }
                }
                "end" -> {
                    val active = runCatching { dao.activeFastNow() }.getOrNull()
                    if (active != null) {
                        dao.endFast(active.id, System.currentTimeMillis())
                        logAction {
                            ActionLog.add(tokens, "fast_ended", "fast", buildJsonObject {
                                put("old", buildJsonObject {
                                    put("id", active.id); put("startTs", active.startTs); put("goalMin", active.goalMin)
                                })
                            })
                        }
                        notes += ctx.getString(R.string.data_coach_fast_ended)
                    } else notes += ctx.getString(R.string.data_coach_fast_none)
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in measureTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            fun cm(k: String): Double = (j[k]?.dbl() ?: 0.0).takeIf { it in 20.0..300.0 } ?: 0.0
            val waist = cm("waist"); val hip = cm("hip"); val chest = cm("chest"); val neck = cm("neck"); val arm = cm("arm")
            if (waist > 0 || hip > 0 || chest > 0 || neck > 0 || arm > 0) {
                val parsedDate = AiActions.parseDate(j["date"].str(), today)
                if (parsedDate != null && parsedDate.isAfter(today)) {
                    notes += ctx.getString(R.string.data_coach_future_date_not_saved)
                } else {
                    val date = parsedDate ?: today
                    val ts = if (date == today) System.currentTimeMillis()
                    else date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    val id = dao.addMeasurement(Measurement(date = date.toString(), ts = ts, waistCm = waist, hipCm = hip, chestCm = chest, neckCm = neck, armCm = arm))
                    logAction { ActionLog.add(tokens, "measurement_added", date.toString(), buildJsonObject { put("id", id) }) }
                    notes += ctx.getString(R.string.data_coach_measurement_added, date.toString())
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    if (pendingSensitive.isNotEmpty()) {
        if (onSensitive != null) onSensitive(pendingSensitive)
        else PendingAiActionStore.append(tokens, pendingSensitive)
        notes += ctx.resources.getQuantityString(
            R.plurals.data_coach_actions_waiting, pendingSensitive.size, pendingSensitive.size
        )
    }
    if (logFailed) notes += ctx.getString(R.string.data_undo_log_failed)
    // Remove complete leftover tags and any unfinished tag at the end so raw syntax never reaches the chat.
    reply = stripTags(reply).trim()
    return if (notes.isEmpty()) reply else reply + "\n\n" + notes.joinToString("\n")
}

private val actionTagBlock = Regex(
    "<(dish|item|food|edit_food|delete_food|set_targets|water|workout|edit_workout|delete_workout|weight|set_goals|favorite|template|routine|meal_plan|shopping|reminder|fasting|measurement)>(.*?)</\\1>",
    RegexOption.DOT_MATCHES_ALL
)

/** JSON with object keys sorted (also inside nested objects), so key order and whitespace do not matter. */
private fun canonicalJson(el: JsonElement): JsonElement = when (el) {
    is JsonObject -> JsonObject(
        el.entries.sortedBy { it.key }.associateTo(LinkedHashMap()) { it.key to canonicalJson(it.value) }
    )
    is JsonArray -> JsonArray(el.map(::canonicalJson))
    else -> el
}

/**
 * Drops exact duplicate action tags from [raw]: the same tag name with the same JSON content (key order
 * and whitespace ignored) runs only once. The first occurrence stays; other tags and text are unchanged.
 */
internal fun dedupeActionTags(raw: String): String {
    val seen = HashSet<String>()
    return actionTagBlock.replace(raw) { m ->
        val tag = m.groupValues[1]
        val body = m.groupValues[2]
        val normalized = runCatching {
            canonicalJson(Json.parseToJsonElement(body)).toString()
        }.getOrDefault(body.trim())
        if (seen.add("$tag|$normalized")) m.value else ""
    }
}

/** Removes action tags (also an unfinished one at the end) so they never show up while streaming. */
fun Coach.stripTags(s: String): String =
    s.replace(
        Regex(
            "<(dish|item|food|edit_food|delete_food|set_targets|water|workout|edit_workout|delete_workout|weight|set_goals|favorite|template|routine|meal_plan|shopping|reminder|fasting|measurement)>.*?(</\\1>|$)",
            RegexOption.DOT_MATCHES_ALL
        ),
        ""
    ).trimEnd()
