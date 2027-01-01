package com.example.healthcoach.ai

import com.example.healthcoach.R
import com.example.healthcoach.data.*
import java.util.Locale
import com.example.healthcoach.notify.PendingFoodNotify
import kotlinx.coroutines.CancellationException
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

/** Estimates a portion for a manual food editor entry with the user's full nutrition context. */
suspend fun Coach.estimatePortion(name: String, grams: Int): FoodEstimate {
    check(cfg().apiKey.isNotBlank()) { "AI_API_KEY is not set" }
    val g = grams.coerceIn(1, 5000)
    val context = runCatching { estimationContext(LocalDate.now()) }.getOrDefault("")
    val items = buildJsonArray {
        add(buildJsonObject { put("id", 0); put("food", name.trim().take(90)); put("grams", g) })
    }
    val messages = buildJsonArray {
        add(buildJsonObject { put("role", "system"); put("content", NutritionPrompts.ESTIMATOR_SYSTEM) })
        add(buildJsonObject {
            put("role", "user")
            put("content", NutritionPrompts.estimatorUser("Manual entry: ${name.trim()}, $g g", items.toString(), context))
        })
    }
    val payload = standardPayload(messages, 500, 0.1)
    val raw = completion(payload, Coach.TIMEOUT_QUICK_MS)
    val per = AiActions.parseEstimateResponse(raw, 1).firstOrNull() ?: error("The AI returned no nutrition values")
    val f = g / 100.0
    fun d(v: Double) = (v * f).round1().coerceAtLeast(0.0)
    return FoodEstimate(d(per.kcal), d(per.protein), d(per.carbs), d(per.fat), d(per.fiber), d(per.sugar), d(per.sodium))
}

/**
 * Fast AI review of every food item before the confirmation card is shown: one batched low-temperature
 * request checks whether the nutrition values make sense for the logged food. Estimates are refined with
 * the reviewed per-100 g values; real products are corrected only on a clear problem with corrected
 * values (see [FoodLookup.applyReviews]). Any error keeps the items unchanged.
 */
internal suspend fun Coach.reviewNutrition(
    items: List<FoodMatch>, userText: String, date: LocalDate = LocalDate.now(),
    complete: suspend (JsonObject) -> String = { completion(it, Coach.TIMEOUT_QUICK_MS) }
): List<FoodMatch> {
    if (items.isEmpty() || cfg().apiKey.isBlank()) return items
    val inputs = buildJsonArray {
        items.forEachIndexed { i, m ->
            val c = m.chosen
            add(buildJsonObject {
                put("id", i)
                put("food", m.query.desc.ifBlank { c.name })
                if (c.name.isNotBlank() && c.name != m.query.desc) put("matched", c.name)
                if (c.brand.isNotBlank()) put("brand", c.brand)
                if (m.query.brand.isNotBlank()) put("queryBrand", m.query.brand)
                if (m.query.store.isNotBlank()) put("store", m.query.store)
                if (m.dishName.isNotBlank()) put("dish", m.dishName)
                put("grams", m.grams)
                put(
                    "source",
                    when {
                        c.source == LOOKUP_SOURCE_ESTIMATE -> "estimate"
                        c.source == LOOKUP_SOURCE_OFF -> "off"
                        c.source == LOOKUP_SOURCE_CACHE -> if (c.sourceLabel.equals("web", ignoreCase = true)) "web" else "remembered"
                        c.source == LOOKUP_SOURCE_WEB -> "web"
                        else -> c.source
                    }
                )
                put("kcal100", c.kcal100.round1()); put("protein100", c.protein100.round1())
                put("carbs100", c.carbs100.round1()); put("fat100", c.fat100.round1())
                if (c.fiber100 > 0.0) put("fiber100", c.fiber100.round1())
                if (c.sugar100 > 0.0) put("sugar100", c.sugar100.round1())
                if (c.sodium100 > 0.0) put("sodium100", c.sodium100.round1())
            })
        }
    }
    val context = runCatching { estimationContext(date) }.getOrDefault("")
    val reasoning = isReasoningModel(cfg().model)
    val payload = buildJsonObject {
        put("model", cfg().model)
        if (!reasoning) put("temperature", 0.0)
        if (reasoning) put("max_completion_tokens", (items.size * 140 + 200).coerceIn(500, 3000))
        else put("max_tokens", (items.size * 140 + 200).coerceIn(500, 3000))
        put("messages", buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", NutritionPrompts.REVIEWER_SYSTEM) })
            add(buildJsonObject {
                put("role", "user")
                put("content", NutritionPrompts.reviewerUser(userText.trim().take(600), inputs.toString(), context))
            })
        })
    }
    val raw = try { complete(payload) } catch (e: CancellationException) { throw e } catch (e: Exception) { return items }
    val reviews = AiActions.parseReviewResponse(raw, items.size)
    if (reviews.all { it == null }) return items
    return FoodLookup.applyReviews(
        items, reviews, ctx.getString(R.string.lookup_source_estimate), ctx.getString(R.string.items_ai_check_generic)
    )
}

/**
 * Executes action tags, returns the reply with tags stripped plus a confirmation list.
 * [defaultDate] is used when a tag has no date (e.g. the day the user is viewing); [today] clamps future dates.
 */
internal suspend fun Coach.applyActions(
    raw: String, userText: String, mealOverride: String?, defaultDate: LocalDate = LocalDate.now(), today: LocalDate = LocalDate.now(),
    onItems: ((List<FoodMatch>) -> Unit)? = null, allowActions: Boolean = true,
    onSensitive: ((List<PendingAiAction>) -> Unit)? = null, confirmSensitive: Boolean = false,
    untrustedContext: Boolean = false, holdUntrustedWrites: Boolean = untrustedContext
): String {
    // Chat mode ("answers only"): never mutate data, just remove any tag syntax the model sent.
    if (!allowActions) return stripTags(raw)
    // Raw facts for the visible warning when a broken food tag or a claimed food log without any tag is lost.
    val rawUnreadableFoodTag = AiActions.hasUnreadableFoodTag(raw)
    val rawClaimedFoodWithoutTag = AiActions.missingFoodTagNeedsRetry(raw, userText)
    // Tolerant food tags (case, attributes, missing closing tag with complete JSON) become canonical first.
    // The model sometimes repeats an identical tag in one reply: execute each identical tag once.
    var cleanedRaw = dedupeActionTags(AiActions.normalizeFoodTags(raw))
    var reply = cleanedRaw
    val notes = mutableListOf<String>()
    // Hard cap: one answer may not execute an unbounded number of actions.
    val actionMatches = actionTagBlock.findAll(cleanedRaw).toList()
    if (actionMatches.size > MAX_ACTION_TAGS) {
        actionMatches.drop(MAX_ACTION_TAGS).forEach { cleanedRaw = cleanedRaw.replace(it.value, "") }
        reply = cleanedRaw
        notes += ctx.getString(R.string.coach2_too_many_actions, MAX_ACTION_TAGS)
    }
    // Attached documents/photos and read results are untrusted DATA: they must never change memory, profile or settings.
    if (untrustedContext) {
        var blocked = false
        for (rx in listOf(profileTag, memoryTag, appSettingsTag)) {
            if (rx.containsMatchIn(cleanedRaw)) {
                cleanedRaw = rx.replace(cleanedRaw, "")
                blocked = true
            }
        }
        if (blocked) {
            reply = cleanedRaw
            notes += ctx.getString(R.string.coach2_untrusted_action_blocked)
        }
    }
    var logFailed = false
    // Audit/undo writes must never fail silently: remember the error and tell the user at the end.
    fun logAction(block: () -> Unit) {
        try { block() } catch (e: Exception) { logFailed = true }
    }
    fun obj(s: String) = AiActions.parseTagObject(s)
    fun JsonObject.i(k: String): Int? = this[k].dbl()?.roundToInt()
    fun JsonObject.num(vararg keys: String): Int? {
        for (k in keys) {
            val v = this[k]?.dbl() ?: continue
            return v.roundToInt()
        }
        return null
    }
    /** Decimal value of the first matching key (nutrition values keep one decimal place). */
    fun JsonObject.dnum(vararg keys: String): Double? {
        for (k in keys) {
            val v = this[k]?.dbl() ?: continue
            return v.round1().coerceAtLeast(0.0)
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
    fun parseTs(v: JsonElement?): Long? {
        val p = v as? JsonPrimitive ?: return null
        p.longOrNull?.takeIf { it > 0 }?.let { return it }
        val s = p.contentOrNull?.trim().orEmpty()
        if (s.isEmpty()) return null
        runCatching { java.time.LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
        runCatching { LocalDate.parse(s).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
        return null
    }
    // Planned food more than 30 days ahead is rejected with a clear note instead of silently moving to today.
    fun JsonObject.plannedTooFar(): Boolean {
        if ((this["planned"] as? JsonPrimitive)?.booleanOrNull != true) return false
        val d = AiActions.parseDate(this["date"].str(), today) ?: return false
        return d.isAfter(today.plusDays(30))
    }
    // Destructive or stopping actions (deletes, clearing done shopping items, ending a fast) never run silently:
    // without confirmSensitive they are held back and returned/queued as pending until the user confirms.
    val pendingSensitive = mutableListOf<PendingAiAction>()
    var actionRaw = cleanedRaw
    // Attached files/photos are untrusted DATA: EVERY action tag in a reply that was influenced by
    // such content is held back until the user confirms it (never executed directly).
    if (holdUntrustedWrites && !confirmSensitive) {
        for (m in actionTagBlock.findAll(cleanedRaw).toList()) {
            // Food cards never write by themselves: they open their own confirmation card, so they stay
            // usable after a photo or read round. Every direct write waits for the user's confirmation.
            if (m.groupValues[1] in CONFIRM_FIRST_FOOD_TAGS) continue
            pendingSensitive += PendingAiAction(m.value, ctx.getString(R.string.fc_untrusted_action_hold, m.groupValues[1]))
            cleanedRaw = cleanedRaw.replace(m.value, "")
            actionRaw = actionRaw.replace(m.value, "")
        }
        reply = cleanedRaw
    }
    if (!confirmSensitive) {
        fun holdTag(tagText: String, action: PendingAiAction?) {
            if (action == null) return
            pendingSensitive += action
            actionRaw = actionRaw.replace(tagText, "")
        }
        // Kept in its own local function so applyActions stays under the JVM method size limit.
        suspend fun holdSensitiveTags() {
        // Sensitive settings and profile changes need an explicit confirmation whenever a confirmation UI is attached.
        if (onSensitive != null) {
            fun brief(j: JsonObject, keys: List<String>): String =
                keys.mapNotNull { k -> j[k]?.let { v -> val s = (v as? JsonPrimitive)?.contentOrNull ?: v.toString(); "$k=$s" } }
                    .joinToString(", ").take(160)
            for (m in profileTag.findAll(cleanedRaw)) {
                val j = obj(m.groupValues[1]) ?: continue
                val text = (j["text"].str() ?: j["profile"].str())?.trim().orEmpty()
                val explicitClear = (j["clear"] as? JsonPrimitive)?.booleanOrNull == true || (j["delete"] as? JsonPrimitive)?.booleanOrNull == true
                val summary = when {
                    explicitClear -> "clear"
                    text.isNotBlank() -> text.take(80)
                    else -> brief(j, listOf("diet", "allergies", "dislikes", "sex", "birth_year", "height_cm", "activity_level", "energy_goal")).ifBlank { "update" }
                }
                holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.coach2_action_profile, summary)))
            }
            for (m in memoryTag.findAll(cleanedRaw)) {
                val j = obj(m.groupValues[1]) ?: continue
                val explicitClear = (j["clear"] as? JsonPrimitive)?.booleanOrNull == true || (j["delete"] as? JsonPrimitive)?.booleanOrNull == true
                val summary = when {
                    explicitClear -> "clear"
                    !j["text"].str().isNullOrBlank() -> j["text"].str().orEmpty().trim().take(80)
                    !j["append"].str().isNullOrBlank() -> "+" + j["append"].str().orEmpty().trim().take(80)
                    else -> "update"
                }
                holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.coach2_action_memory, summary)))
            }
            for (m in appSettingsTag.findAll(cleanedRaw)) {
                val j = obj(m.groupValues[1]) ?: continue
                val summary = brief(j, listOf("theme", "coach_mode", "style", "context", "autopilot", "web_lookup")).ifBlank { "update" }
                holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.coach2_action_app_settings, summary)))
            }
            for (m in targetTag.findAll(cleanedRaw)) {
                val j = obj(m.groupValues[1]) ?: continue
                val summary = brief(j, listOf("kcal", "protein", "carbs", "fat", "fiber", "sugar", "sodium")).ifBlank { "update" }
                holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.coach2_action_targets, summary)))
            }
            for (m in goalTag.findAll(cleanedRaw)) {
                val j = obj(m.groupValues[1]) ?: continue
                val summary = brief(j, listOf("water", "steps", "sleep", "workouts", "weight", "fast", "height")).ifBlank { "update" }
                holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.coach2_action_goals, summary)))
            }
            for (m in editTag.findAll(cleanedRaw)) {
                val j = obj(m.groupValues[1]) ?: continue
                val id = j["id"].lng()
                val old = if (id != 0L) dao.foodById(id) else null
                val fields = j.keys.filter { it != "id" && it != "date" }.joinToString(",").take(80)
                val label = (old?.text?.take(50) ?: "#$id") + if (fields.isNotBlank()) " ($fields)" else ""
                holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.coach2_action_edit_food, label)))
            }
            for (m in editWorkoutTag.findAll(cleanedRaw)) {
                val j = obj(m.groupValues[1]) ?: continue
                val id = j["id"].lng()
                val old = if (id != 0L) dao.workoutById(id) else null
                val fields = j.keys.filter { it != "id" && it != "date" }.joinToString(",").take(80)
                val label = (old?.name?.take(50) ?: "#$id") + if (fields.isNotBlank()) " ($fields)" else ""
                holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.coach2_action_edit_workout, label)))
            }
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
            if ((j["delete"] as? JsonPrimitive)?.booleanOrNull == true) {
                val id = j["id"].lng()
                val old = if (id != 0L) runCatching { dao.allShopping() }.getOrNull()?.firstOrNull { it.id == id } else null
                if (old != null) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_shopping, old.name)))
                continue
            }
            if ((j["clear_done"] as? JsonPrimitive)?.booleanOrNull != true) continue
            val done = runCatching { dao.allShopping().count { it.done } }.getOrDefault(0)
            if (done > 0) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_clear_shopping, done)))
        }
        for (m in fastTag.findAll(cleanedRaw)) {
            val j = obj(m.groupValues[1]) ?: continue
            when (j["action"].str()?.lowercase(Locale.ROOT)) {
                "end" -> {
                    val active = runCatching { dao.activeFastNow() }.getOrNull() ?: continue
                    holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_end_fast, active.goalMin)))
                }
                "delete" -> {
                    val id = j["id"].lng()
                    val old = runCatching { dao.allFasts() }.getOrNull()?.firstOrNull { it.id == id && id != 0L } ?: continue
                    holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_fast, CoachData.localDateTime(old.startTs))))
                }
                "edit" -> {
                    // Editing a running fast to set an end time ends it: hold back for confirmation too.
                    val id = j["id"].lng()
                    val old = runCatching { dao.allFasts() }.getOrNull()?.firstOrNull { it.id == id && id != 0L && it.endTs == null } ?: continue
                    val endRaw = (j["end"] as? JsonPrimitive)?.contentOrNull
                    val endParsed = if (endRaw != null) parseTs(j["end"]) else null
                    // Only a readable end after the start ends the running fast; invalid values are rejected later.
                    if (endParsed != null && endParsed > old.startTs) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_end_fast, old.goalMin)))
                }
            }
        }
        for (m in delWaterTag.findAll(cleanedRaw)) {
            val id = obj(m.groupValues[1])?.get("id").lng() ?: 0L
            val old = if (id != 0L) dao.waterById(id) else null
            if (old != null) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_water, old.amountMl, old.date)))
        }
        for (m in delWeightTag.findAll(cleanedRaw)) {
            val ts = obj(m.groupValues[1])?.get("ts").lng() ?: 0L
            val old = if (ts != 0L) dao.bodyAt(ts) else null
            if (old != null) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_weight, CoachData.localDate(old.ts))))
        }
        for (m in delMeasureTag.findAll(cleanedRaw)) {
            val id = obj(m.groupValues[1])?.get("id").lng() ?: 0L
            val old = if (id != 0L) runCatching { dao.allMeasurements() }.getOrNull()?.firstOrNull { it.id == id } else null
            if (old != null) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_measurement, old.date)))
        }
        for (m in delReportTag.findAll(cleanedRaw)) {
            val id = obj(m.groupValues[1])?.get("id").lng() ?: 0L
            val old = if (id != 0L) runCatching { dao.allReports() }.getOrNull()?.firstOrNull { it.id == id } else null
            if (old != null) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_report, old.kind, old.weekStart)))
        }
        for (m in trainingFlagTag.findAll(cleanedRaw)) {
            val j = obj(m.groupValues[1]) ?: continue
            if ((j["delete"] as? JsonPrimitive)?.booleanOrNull != true) continue
            val raw = j["id"].str()?.trim().orEmpty().ifBlank { j["id"].lng().takeIf { it != 0L }?.toString().orEmpty() }
            val old = TrainingFlags.load(tokens).firstOrNull { it.id == raw } ?: continue
            holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_flag, old.exercise)))
        }
        for (m in recipeTag.findAll(cleanedRaw)) {
            val j = obj(m.groupValues[1]) ?: continue
            if ((j["delete"] as? JsonPrimitive)?.booleanOrNull != true) continue
            val name = j["name"].str()?.trim().orEmpty()
            val id = j["id"].lng()
            val all = recipesGet(tokens.str("recipes_json"))
            val old = all.indices.firstOrNull { i ->
                (id != 0L && i + 1L == id) || (id == 0L && name.isNotBlank() && all[i].name.equals(name, true))
            }?.let { all[it] } ?: continue
            holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.data_coach_recipe_deleted, old.name)))
        }
        for (m in shortcutTag.findAll(cleanedRaw)) {
            val j = obj(m.groupValues[1]) ?: continue
            if ((j["delete"] as? JsonPrimitive)?.booleanOrNull != true) continue
            val phrase = j["phrase"].str()?.trim().orEmpty()
            val id = j["id"].lng()
            val old = FoodShortcuts.load(tokens).firstOrNull {
                (id != 0L && it.id == id) || (id == 0L && phrase.isNotBlank() && it.phrase == FoodShortcuts.normalizePhrase(phrase))
            } ?: continue
            holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.data_coach_shortcut_deleted, old.name)))
        }
        }
        holdSensitiveTags()
    }
    // New-style food logging: the AI names dishes (<dish> with ingredients) or single products (<item>);
    // the app looks every product up in parallel (max 4 at once) and the user confirms before anything is saved.
    class LookupTask(val j: JsonObject, val dishName: String, val dishKey: String)
    class FoodGroup(
        val dishName: String, val dishKey: String, val declaredTotal: Int,
        val tasks: List<LookupTask>, val fallback: LookupTask?
    )
    val groups = mutableListOf<FoodGroup>()
    // All food items of this reply (dish ingredients, single items, <log_dish>): one card, one queue write.
    val confirmFood = mutableListOf<FoodMatch>()
    var badFoodTags = 0
    var skippedFoodTags = 0
    val dietProfile = DietProfileStore.load(tokens)
    fun dietConflict(vararg names: String): String? =
        names.firstOrNull { it.isNotBlank() && DietProfileStore.conflicts(it, dietProfile) }
    suspend fun resolveItem(j: JsonObject, dishName: String = "", dishKey: String = ""): FoodMatch? {
        val planned = (j["planned"] as? JsonPrimitive)?.booleanOrNull ?: false
        val date = j.date(planned)
        val rawName = (j["desc"].str() ?: j["text"].str() ?: j["name"].str() ?: j["food"].str() ?: j["description"].str() ?: j["title"].str() ?: "").trim()
        if (rawName.isBlank()) return null
        val taggedGrams = j.num("grams", "weight", "weight_g", "amount_g", "portion_g", "quantity_g") ?: 0
        val fromName = if (taggedGrams <= 0) weightEnd(rawName) else null
        val grams = (if (taggedGrams > 0) taggedGrams else fromName?.second ?: 0).coerceIn(0, 5000)
        val q = LookupQuery(
            desc = (fromName?.first ?: rawName).take(80),
            brand = j["brand"].str()?.trim().orEmpty().take(40),
            store = j["store"].str()?.trim().orEmpty().take(30),
            grams = grams,
            estKcal = j.dnum("estKcal", "kcal", "calories") ?: 0.0,
            estProtein = j.dnum("estProtein", "protein", "proteins") ?: 0.0,
            estCarbs = j.dnum("estCarbs", "carbs", "carbohydrates", "carbohydrate") ?: 0.0,
            estFat = j.dnum("estFat", "fat", "fats") ?: 0.0,
            estPer100 = AiActions.estimateFromTag(j, grams)
        )
        val meal = mealOverride ?: normalizeMeal(j["meal"].str()) ?: suggestedMeal()
        return Coach.lookupCall(ctx, dao, q, date.toString(), meal, planned).copy(dishName = dishName, dishKey = dishKey)
    }
    var dishSeq = 0
    // Unique per reply so queued dishes from different replies never merge into one dish.
    val dishRun = java.util.UUID.randomUUID().toString().take(8)
    for (m in dishTag.findAll(actionRaw)) {
        val j = obj(m.groupValues[1])
        if (j == null) {
            badFoodTags++
        } else if (j.plannedTooFar()) {
            skippedFoodTags++
            notes += ctx.getString(R.string.coach2_future_too_far)
        } else {
            val name = (j["name"].str() ?: j["desc"].str() ?: j["title"].str() ?: j["food"].str() ?: "").trim().take(70)
            val meal = mealOverride ?: normalizeMeal(j["meal"].str()) ?: suggestedMeal()
            val planned = (j["planned"] as? JsonPrimitive)?.booleanOrNull ?: false
            val date = j.date(planned)
            val ingredients = AiActions.foodIngredients(j)
            val declaredTotal = j.num("grams", "weight", "totalGrams", "total_grams", "amount_g") ?: 0
            val key = "dish_${dishRun}_${dishSeq++}_${date}_$meal"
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
                j.forEach { (k, v) -> if (k !in setOf("ingredients", "items", "components", "foods")) put(k, v) }
                put("desc", name)
                put("date", date.toString()); put("meal", meal); put("planned", planned)
            }, name, key) else null
            groups += FoodGroup(dishName, key, declaredTotal, tasks, fallback)
        }
        reply = reply.replace(m.value, "")
    }
    for (m in itemTag.findAll(actionRaw)) {
        val j = obj(m.groupValues[1])
        if (j == null) {
            badFoodTags++
        } else if (j.plannedTooFar()) {
            skippedFoodTags++
            notes += ctx.getString(R.string.coach2_future_too_far)
        } else {
            groups += FoodGroup("", "", 0, listOf(LookupTask(j, "", "")), null)
        }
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
            // Collected with the other food tags; the fast AI review runs once for all items before the card.
            confirmFood += resolvedItems
        } else if (badFoodTags == 0 && skippedFoodTags == 0) {
            // Usable JSON but no resolvable food (e.g. empty objects): tell the user instead of staying silent.
            notes += ctx.getString(R.string.data_coach_food_tag_unreadable)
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
            fun scaled(v: Double): Double = factor?.let { (v * it).round1().coerceAtLeast(0.0) } ?: v
            val n = old.copy(
                date = date.toString(),
                text = j["desc"].str() ?: j["text"].str() ?: j["name"].str() ?: old.text,
                kcal = (j.dnum("kcal", "calories", "energy_kcal", "energy") ?: scaled(old.kcal)).coerceIn(0.0, 1_000_000.0),
                protein = (j.dnum("protein", "proteins", "protein_g") ?: scaled(old.protein)).coerceIn(0.0, 1_000_000.0),
                carbs = (j.dnum("carbs", "carbohydrates", "carbs_g", "carbohydrate") ?: scaled(old.carbs)).coerceIn(0.0, 1_000_000.0),
                fat = (j.dnum("fat", "fats", "fat_g") ?: scaled(old.fat)).coerceIn(0.0, 1_000_000.0),
                fiber = (j.dnum("fiber", "fibre", "fiber_g") ?: scaled(old.fiber)).coerceIn(0.0, 1_000_000.0),
                sugar = (j.dnum("sugar", "sugars", "sugar_g") ?: scaled(old.sugar)).coerceIn(0.0, 1_000_000.0),
                sodium = (j.dnum("sodium", "sodium_mg", "salt_mg") ?: scaled(old.sodium)).coerceIn(0.0, 1_000_000.0),
                grams = grams,
                planned = planned,
                meal = normalizeMeal(j["meal"].str()) ?: old.meal
            )
            Repo.updateFood(ctx, n)
            logAction { ActionLog.add(tokens, "food_edited", n.text, buildJsonObject { put("old", ActionUndo.foodJson(old)) }) }
            // The string resource uses %d kcal, so the decimal value is rounded for this confirmation text.
            notes += if (date == today) ctx.getString(R.string.data_coach_updated_food, n.text, n.kcal.roundToInt(), mealLabel(ctx, n.meal))
            else ctx.getString(R.string.data_coach_updated_food_on, n.text, n.kcal.roundToInt(), mealLabel(ctx, n.meal), n.date)
        } else notes += ctx.getString(R.string.data_coach_food_not_found_edit)
        reply = reply.replace(m.value, "")
    }
    for (m in delTag.findAll(actionRaw)) {
        val id = obj(m.groupValues[1])?.get("id").lng()
        val old = if (id != 0L) dao.foodById(id) else null
        if (old != null) {
            val oldDish = if (old.dishId > 0) dao.dishById(old.dishId) else null
            Repo.deleteFood(ctx, old)
            logAction {
                ActionLog.add(tokens, "food_deleted", old.text, buildJsonObject {
                    put("food", ActionUndo.foodJson(old))
                    if (oldDish != null) put("dish", buildJsonObject {
                        put("id", oldDish.id); put("date", oldDish.date); put("meal", oldDish.meal)
                        put("name", oldDish.name); put("grams", oldDish.grams); put("createdTs", oldDish.createdTs)
                        put("recipe", oldDish.recipe)
                    })
                })
            }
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
        // Out-of-range amounts are rejected with a clear note instead of being silently coerced.
        val ml = j?.get("ml")?.dbl()?.takeIf { it.isFinite() && it in 1.0..2000.0 }?.roundToInt()
        if (ml != null && j != null) {
            // Water belongs to today unless the tag names an explicit date (the viewed day is NOT used).
            val date = AiActions.resolveDate(j["date"].str(), today, today, 0)
            val waterId = Repo.addWater(ctx, ml, date.toString())
            logAction { ActionLog.add(tokens, "water_added", "$ml ml", ActionUndo.idsJson(listOf(waterId))) }
            notes += if (date == today) ctx.getString(R.string.data_coach_water_logged, ml)
            else ctx.getString(R.string.data_coach_water_logged_on, ml, date.toString())
        } else notes += ctx.getString(R.string.fc_invalid_water)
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
                    distanceKm = (j["distanceKm"]?.dbl() ?: 0.0).coerceIn(0.0, 500.0),
                    kcal = (j["kcal"].dbl() ?: 0.0).coerceIn(0.0, 5000.0),
                    avgHr = (j["avgHr"]?.dbl() ?: 0.0).coerceIn(0.0, 250.0),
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
            val oldSets = runCatching { dao.setsFor(old.id) }.getOrDefault(emptyList())
            val hasExercises = j.containsKey("exercises")
            val providedExercises = if (hasExercises) parseActionExercises(j["exercises"]) else null
            if (hasExercises && providedExercises.isNullOrEmpty()) {
                // Unreadable exercises must not silently wipe the stored sets.
                notes += ctx.getString(R.string.fc_missing_exercises)
            } else {
                val givenDescription = j["description"].str() ?: j["notes"].str()
                val description = when {
                    givenDescription != null -> givenDescription.take(2000)
                    providedExercises != null -> exercisesToDescription(providedExercises).ifBlank { old.description }
                    else -> old.description
                }
                val n = old.copy(
                    date = date.toString(), startTs = start,
                    name = j["name"].str()?.takeIf { it.isNotBlank() }?.take(80) ?: old.name,
                    type = j["type"].str() ?: old.type,
                    durationMin = j.i("durationMin")?.coerceIn(0, 600) ?: old.durationMin,
                    distanceKm = (j["distanceKm"]?.dbl() ?: old.distanceKm).coerceIn(0.0, 500.0),
                    kcal = (j["kcal"].dbl() ?: old.kcal).coerceIn(0.0, 5000.0),
                    avgHr = (j["avgHr"]?.dbl() ?: old.avgHr).coerceIn(0.0, 250.0),
                    description = description
                )
                // Editing only name/duration/HR keeps the stored sets (RPE, warm-up flags). When neither
                // description nor exercises were sent, pass the existing rows back instead of re-deriving them.
                val keepExercises = when {
                    providedExercises != null -> providedExercises
                    givenDescription == null && oldSets.isNotEmpty() -> exercisesFromRows(oldSets)
                    else -> null
                }
                Repo.updateWorkout(ctx, n, keepExercises)
                logAction { ActionLog.add(tokens, "workout_edited", n.name, buildJsonObject { put("old", ActionUndo.workoutJson(old, oldSets)) }) }
                notes += ctx.getString(R.string.data_coach_workout_updated, n.name, n.date)
            }
        } else notes += ctx.getString(R.string.data_coach_workout_not_found)
        reply = reply.replace(m.value, "")
    }
    for (m in delWorkoutTag.findAll(actionRaw)) {
        val id = obj(m.groupValues[1])?.get("id").lng()
        val old = if (id != 0L) dao.workoutById(id) else null
        if (old != null) {
            val oldSets = runCatching { dao.setsFor(old.id) }.getOrDefault(emptyList())
            Repo.deleteWorkout(ctx, old)
            logAction { ActionLog.add(tokens, "workout_deleted", old.name, buildJsonObject { put("old", ActionUndo.workoutJson(old, oldSets)) }) }
            notes += ctx.getString(R.string.data_coach_workout_deleted, old.name, old.date)
        }
        else notes += ctx.getString(R.string.data_coach_workout_not_found)
        reply = reply.replace(m.value, "")
    }
    // New rows get a timestamp that does not overwrite an existing body row (noon past days can collide).
    suspend fun freeBodyTs(base: Long): Long {
        var t = base
        while (dao.bodyAt(t) != null) t += 60_000
        return t
    }
    for (m in weightTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val kg = j["kg"]?.dbl()?.takeIf { it.isFinite() && it in 20.0..400.0 }
            if (kg == null) notes += ctx.getString(R.string.fc_invalid_weight)
            if (kg != null) {
                val zone = ZoneId.systemDefault()
                // Weight belongs to today unless the tag names an explicit date (the viewed day is NOT used).
                val date = AiActions.resolveDate(j["date"].str(), today, today, 0)
                val ts = freeBodyTs(if (date == today) System.currentTimeMillis()
                else date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli())
                val fat = j["fat"]?.dbl()?.takeIf { it in 1.0..80.0 }
                val muscle = j["muscle"]?.dbl()?.takeIf { it in 1.0..150.0 }
                dao.upsertBody(listOf(Body(ts, kg, fat, muscle)))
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
            val keys = listOf("water_goal", "step_goal", "sleep_goal", "workout_goal", "weight_goal", "fast_goal", "height_cm")
            val old = buildJsonObject { keys.forEach { k -> put(k, tokens.long(k)) } }
            j.i("water")?.let { tokens.put("water_goal", it.coerceIn(500, 10000).toLong()) }
            j.i("steps")?.let { tokens.put("step_goal", it.coerceIn(1000, 50000).toLong()) }
            j.i("sleep")?.let { tokens.put("sleep_goal", it.coerceIn(300, 720).toLong()) }
            j.i("workouts")?.let { tokens.put("workout_goal", it.coerceIn(1, 14).toLong()) }
            j["weight"]?.dbl()?.takeIf { it in 20.0..400.0 }?.let { tokens.put("weight_goal", ActionUndo.kg10(it)) }
            j.i("fast")?.let { tokens.put("fast_goal", it.coerceIn(600, 1440).toLong()) }
            j.i("height")?.let { if (it == 0) tokens.remove("height_cm") else tokens.put("height_cm", it.coerceIn(100, 250).toLong()) }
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
                if (name.isBlank()) notes += ctx.getString(R.string.fc_missing_name)
                if (name.isNotBlank()) {
                    val editId = j["id"].lng()
                    val explicitUpdate = editId != 0L || (j["update"] as? JsonPrimitive)?.booleanOrNull == true
                    val existing = runCatching { dao.allCustom() }.getOrDefault(emptyList())
                        .firstOrNull { (editId != 0L && it.id == editId) || (editId == 0L && it.name.equals(name, true)) }
                    if (existing != null && !explicitUpdate) {
                        notes += ctx.getString(R.string.data_coach_favorite_exists, existing.name)
                    } else if (existing != null) {
                        val c = existing.copy(
                            name = name,
                            kcal = (j.dnum("kcal", "calories") ?: existing.kcal).coerceIn(0.0, 5000.0),
                            protein = (j.dnum("protein") ?: existing.protein).coerceIn(0.0, 500.0),
                            carbs = (j.dnum("carbs") ?: existing.carbs).coerceIn(0.0, 1000.0),
                            fat = (j.dnum("fat") ?: existing.fat).coerceIn(0.0, 500.0),
                            fiber = (j.dnum("fiber") ?: existing.fiber).coerceIn(0.0, 300.0),
                            sugar = (j.dnum("sugar") ?: existing.sugar).coerceIn(0.0, 1000.0),
                            sodium = (j.dnum("sodium") ?: existing.sodium).coerceIn(0.0, 30000.0),
                            favorite = (j["favorite"] as? JsonPrimitive)?.booleanOrNull ?: existing.favorite
                        )
                        dao.restoreCustom(listOf(c))
                        logAction {
                            ActionLog.add(tokens, "favorite_edited", c.name, buildJsonObject {
                                put("old", ActionUndo.customJson(existing))
                            })
                        }
                        notes += ctx.getString(R.string.data_coach_favorite_updated, c.name)
                    } else {
                        val c = CustomFood(
                            name = name, kcal = (j.dnum("kcal", "calories") ?: 0.0).coerceIn(0.0, 5000.0),
                            protein = (j.dnum("protein") ?: 0.0).coerceIn(0.0, 500.0), carbs = (j.dnum("carbs") ?: 0.0).coerceIn(0.0, 1000.0),
                            fat = (j.dnum("fat") ?: 0.0).coerceIn(0.0, 500.0), fiber = (j.dnum("fiber") ?: 0.0).coerceIn(0.0, 300.0),
                            sugar = (j.dnum("sugar") ?: 0.0).coerceIn(0.0, 1000.0),
                            sodium = (j.dnum("sodium") ?: 0.0).coerceIn(0.0, 30000.0),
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
                        date = "", text = n.take(70), kcal = (it0.dnum("kcal", "calories") ?: 0.0).coerceIn(0.0, 5000.0),
                        protein = (it0.dnum("protein") ?: 0.0).coerceIn(0.0, 500.0), carbs = (it0.dnum("carbs", "carbohydrates") ?: 0.0).coerceIn(0.0, 1000.0),
                        fat = (it0.dnum("fat") ?: 0.0).coerceIn(0.0, 500.0), fiber = (it0.dnum("fiber") ?: 0.0).coerceIn(0.0, 300.0),
                        grams = (it0.num("grams", "weight") ?: 0).coerceIn(0, 5000), meal = meal
                    )
                }.orEmpty()
                if (name.isBlank()) notes += ctx.getString(R.string.fc_missing_name)
                else if (entries.isEmpty()) notes += ctx.getString(R.string.fc_missing_items)
                if (name.isNotBlank() && entries.isNotEmpty()) {
                    val editId = j["id"].lng().takeIf { it != 0L }
                    val old = editId?.let { id -> runCatching { dao.allTemplates() }.getOrNull()?.firstOrNull { it.id == id } }
                    if (old != null) {
                        val t = old.copy(name = name, meal = meal, items = encodeItems(entries))
                        dao.restoreTemplates(listOf(t))
                        logAction {
                            ActionLog.add(tokens, "template_edited", t.name, buildJsonObject {
                                put("old", buildJsonObject {
                                    put("id", old.id); put("name", old.name); put("meal", old.meal); put("items", old.items)
                                })
                            })
                        }
                        notes += ctx.getString(R.string.data_coach_template_updated, t.name)
                    } else {
                        val t = MealTemplate(name = name, meal = meal, items = encodeItems(entries))
                        val id = dao.addTemplate(t)
                        logAction { ActionLog.add(tokens, "template_added", t.name, buildJsonObject { put("id", id) }) }
                        notes += ctx.getString(R.string.data_coach_template_saved, t.name, entries.size)
                    }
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
                if (name.isBlank()) notes += ctx.getString(R.string.fc_missing_name)
                else if (lines.isEmpty()) notes += ctx.getString(R.string.fc_missing_items)
                if (name.isNotBlank() && lines.isNotEmpty()) {
                    val editId = j["id"].lng().takeIf { it != 0L }
                    val old = editId?.let { id -> runCatching { dao.allRoutines() }.getOrNull()?.firstOrNull { it.id == id } }
                    val text = lines.joinToString("\n").take(4000)
                    if (old != null) {
                        dao.updateRoutine(old.id, name, text)
                        logAction {
                            ActionLog.add(tokens, "routine_edited", name, buildJsonObject {
                                put("old", buildJsonObject {
                                    put("id", old.id); put("name", old.name); put("createdTs", old.createdTs); put("items", old.items)
                                })
                            })
                        }
                        notes += ctx.getString(R.string.data_coach_routine_updated, name)
                    } else {
                        val r = Routine(name = name, createdTs = System.currentTimeMillis(), items = text)
                        val id = dao.addRoutine(r)
                        logAction { ActionLog.add(tokens, "routine_added", r.name, buildJsonObject { put("id", id) }) }
                        notes += ctx.getString(R.string.data_coach_routine_saved, r.name, lines.size)
                    }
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
                                put("sugar", old.sugar); put("sodium", old.sodium)
                                put("recipe", old.recipe); put("ingredients", old.ingredients)
                            })
                        })
                    }
                    notes += ctx.getString(R.string.data_coach_plan_removed, old.name, old.date)
                }
            } else {
                val rawDate = j["date"].str()?.trim().orEmpty()
                val parsedDate = AiActions.parseDate(rawDate, today)
                val editId = j["id"].lng().takeIf { it != 0L }
                val old = editId?.let { id -> runCatching { dao.allPlan() }.getOrNull()?.firstOrNull { it.id == id } }
                val date = parsedDate ?: old?.let { runCatching { LocalDate.parse(it.date) }.getOrNull() } ?: today
                val meal = normalizeMeal(j["meal"].str()) ?: old?.meal ?: suggestedMeal()
                val name = (j["name"].str() ?: j["desc"].str() ?: old?.name ?: "").trim().take(80)
                if (parsedDate != null && parsedDate.isAfter(today.plusDays(30))) {
                    notes += ctx.getString(R.string.data_coach_date_too_far, rawDate)
                } else if (name.isNotBlank()) {
                    if (old != null) {
                        val p = old.copy(
                            date = date.toString(), meal = meal, name = name,
                            servingsX100 = (j["servings"]?.dbl()?.coerceIn(0.1, 20.0)?.let { (it * 100).roundToInt() } ?: old.servingsX100),
                            kcal = (j.dnum("kcal", "calories") ?: old.kcal).coerceIn(0.0, 10000.0),
                            protein = (j.dnum("protein") ?: old.protein).coerceIn(0.0, 1000.0),
                            carbs = (j.dnum("carbs") ?: old.carbs).coerceIn(0.0, 2000.0),
                            fat = (j.dnum("fat") ?: old.fat).coerceIn(0.0, 1000.0),
                            fiber = (j.dnum("fiber") ?: old.fiber).coerceIn(0.0, 300.0),
                            sugar = (j.dnum("sugar") ?: old.sugar).coerceIn(0.0, 1000.0),
                            sodium = (j.dnum("sodium") ?: old.sodium).coerceIn(0.0, 30000.0),
                            grams = (j.num("grams") ?: old.grams).coerceIn(0, 10000)
                        )
                        dao.restorePlan(listOf(p))
                        logAction { ActionLog.add(tokens, "plan_edited", p.name, buildJsonObject { put("old", ActionUndo.planJson(old)) }) }
                        notes += ctx.getString(R.string.data_coach_plan_updated, p.name, p.date)
                    } else {
                        val servings = (j["servings"]?.dbl() ?: 1.0).coerceIn(0.1, 20.0)
                        val p = PlanEntry(
                            date = date.toString(), meal = meal, name = name,
                            servingsX100 = (servings * 100).roundToInt(),
                            kcal = (j.dnum("kcal", "calories") ?: 0.0).coerceIn(0.0, 10000.0),
                            protein = (j.dnum("protein") ?: 0.0).coerceIn(0.0, 1000.0), carbs = (j.dnum("carbs") ?: 0.0).coerceIn(0.0, 2000.0),
                            fat = (j.dnum("fat") ?: 0.0).coerceIn(0.0, 1000.0), fiber = (j.dnum("fiber") ?: 0.0).coerceIn(0.0, 300.0),
                            sugar = (j.dnum("sugar") ?: 0.0).coerceIn(0.0, 1000.0),
                            sodium = (j.dnum("sodium") ?: 0.0).coerceIn(0.0, 30000.0),
                            grams = (j.num("grams") ?: 0).coerceIn(0, 10000)
                        )
                        val id = dao.addPlan(p)
                        logAction { ActionLog.add(tokens, "plan_added", p.name, ActionUndo.idsJson(listOf(id))) }
                        notes += ctx.getString(R.string.data_coach_plan_added, p.name, p.date, mealLabel(ctx, p.meal))
                    }
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in shoppingTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val allShopping = runCatching { dao.allShopping() }.getOrDefault(emptyList())
            val id = j["id"].lng()
            val old = allShopping.firstOrNull { it.id == id && id != 0L }
            val delete = (j["delete"] as? JsonPrimitive)?.booleanOrNull == true
            val doneVal = (j["done"] as? JsonPrimitive)?.booleanOrNull
            when {
                (j["clear_done"] as? JsonPrimitive)?.booleanOrNull == true -> {
                    val done = allShopping.filter { it.done }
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
                }
                delete -> {
                    if (old != null) {
                        dao.deleteShopping(old.id)
                        logAction { ActionLog.add(tokens, "shopping_deleted", old.name, buildJsonObject { put("item", ActionUndo.shoppingJson(old)) }) }
                        notes += ctx.getString(R.string.data_coach_shopping_deleted, old.name)
                    } else notes += ctx.getString(R.string.data_coach_item_not_found)
                }
                id != 0L && old != null && doneVal != null -> {
                    if (old.done != doneVal) {
                        dao.setShoppingDone(old.id, doneVal)
                        logAction { ActionLog.add(tokens, "shopping_done", old.name, buildJsonObject { put("id", old.id); put("old", old.done) }) }
                        notes += if (doneVal) ctx.getString(R.string.data_coach_shopping_done, old.name)
                        else ctx.getString(R.string.data_coach_shopping_reopened, old.name)
                    }
                }
                id != 0L && old != null && (j["name"] != null || j["amount"] != null || (j["update"] as? JsonPrimitive)?.booleanOrNull == true) -> {
                    val n = old.copy(
                        name = j["name"].str()?.trim()?.take(70)?.takeIf { it.isNotBlank() } ?: old.name,
                        amount = j["amount"].str()?.trim()?.take(40) ?: old.amount
                    )
                    dao.upsertShopping(n)
                    logAction { ActionLog.add(tokens, "shopping_edited", n.name, buildJsonObject { put("old", ActionUndo.shoppingJson(old)) }) }
                    notes += ctx.getString(R.string.data_coach_shopping_updated, n.name)
                }
                id != 0L && delete -> notes += ctx.getString(R.string.data_coach_item_not_found)
                else -> {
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
                    val newIds = mutableListOf<Long>()
                    names.take(30).forEachIndexed { idx, (name, amount) ->
                        val clean = name.take(70)
                        if (clean.isNotBlank() && allShopping.none { !it.done && it.name.equals(clean, true) }) {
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
        }
        reply = reply.replace(m.value, "")
    }
    for (m in reminderTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val rc = com.example.healthcoach.notify.ReminderControls
            val boolKeys = listOf("rem_meals" to "meals", "rem_water" to "water", "rem_planned" to "planned", "rem_workout" to "workout", "rem_sleep" to "sleep")
            val timeKeys = listOf("rem_ws" to "water_start", "rem_we" to "water_end", "rem_pt" to "plan_time", "rem_wt" to "workout_time", "rem_et" to "evening", "rem_st" to "sleep_time")
            val controlKeys = listOf(rc.PAUSE_UNTIL, rc.QUIET_ENABLED, rc.QUIET_START, rc.QUIET_END, rc.DAILY_CAP)
            val old = buildJsonObject {
                (boolKeys.map { it.first } + timeKeys.map { it.first } + controlKeys).forEach { k ->
                    if (tokens.has(k)) put(k, tokens.long(k))
                }
            }
            var changed = false
            boolKeys.forEach { (k, jk) ->
                ((j[jk] as? JsonPrimitive)?.booleanOrNull)?.let { tokens.put(k, if (it) 1L else 0L); changed = true }
            }
            timeKeys.forEach { (k, jk) -> hhmm(j[jk].str())?.let { tokens.put(k, it.toLong()); changed = true } }
            ((j["pause"] as? JsonPrimitive)?.booleanOrNull)?.let {
                if (it) rc.pauseUntilTomorrow(ctx) else rc.resumeNow(ctx); changed = true
            }
            ((j["quiet"] as? JsonPrimitive)?.booleanOrNull)?.let {
                rc.setQuietEnabled(tokens, it); changed = true
            }
            val qs = hhmm(j["quiet_start"].str())
            val qe = hhmm(j["quiet_end"].str())
            if (qs != null || qe != null) {
                rc.setQuietWindow(tokens, qs ?: rc.quietStart(tokens), qe ?: rc.quietEnd(tokens)); changed = true
            }
            j.i("daily_cap")?.let { rc.setDailyCap(tokens, it); changed = true }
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
            when (j["action"].str()?.lowercase(Locale.ROOT)) {
                "start" -> {
                    val active = runCatching { dao.activeFastNow() }.getOrNull()
                    if (active != null) {
                        notes += ctx.getString(R.string.data_coach_fast_already)
                    } else {
                        val goalMin = (j.i("goalMin") ?: tokens.long("fast_goal").toInt().takeIf { it in 600..1440 } ?: 960).coerceIn(600, 1440)
                        val startTs = parseTs(j["start"]) ?: System.currentTimeMillis()
                        val id = dao.addFast(Fast(startTs = startTs, goalMin = goalMin))
                        runCatching { com.example.healthcoach.notify.FastReminder.cancel(ctx) }
                        runCatching { dao.activeFastNow()?.let { com.example.healthcoach.notify.FastReminder.schedule(ctx, it) } }
                        logAction { ActionLog.add(tokens, "fast_started", "$goalMin", buildJsonObject { put("id", id) }) }
                        notes += ctx.getString(R.string.data_coach_fast_started, goalMin)
                    }
                }
                "end" -> {
                    val active = runCatching { dao.activeFastNow() }.getOrNull()
                    if (active != null) {
                        dao.endFast(active.id, System.currentTimeMillis())
                        runCatching { com.example.healthcoach.notify.FastReminder.cancel(ctx) }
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
                "delete" -> {
                    val id = j["id"].lng()
                    val old = runCatching { dao.allFasts() }.getOrDefault(emptyList()).firstOrNull { it.id == id && id != 0L }
                    if (old != null) {
                        dao.deleteFast(old.id)
                        runCatching { if (dao.activeFastNow() == null) com.example.healthcoach.notify.FastReminder.cancel(ctx) }
                        logAction {
                            ActionLog.add(tokens, "fast_deleted", "fast", buildJsonObject {
                                put("item", buildJsonObject {
                                    put("id", old.id); put("startTs", old.startTs); put("goalMin", old.goalMin)
                                    if (old.endTs != null) put("endTs", old.endTs) else put("endTsSet", false)
                                })
                            })
                        }
                        notes += ctx.getString(R.string.data_coach_fast_deleted)
                    } else notes += ctx.getString(R.string.data_coach_item_not_found)
                }
                "edit" -> {
                    val id = j["id"].lng()
                    val old = runCatching { dao.allFasts() }.getOrDefault(emptyList()).firstOrNull { it.id == id && id != 0L }
                    if (old != null) {
                        val startEl = j["start"]
                        val startGiven = startEl != null && startEl !is JsonNull
                        val startTs = if (startGiven) parseTs(startEl) else old.startTs
                        val endEl = j["end"]
                        val endGiven = endEl != null && endEl !is JsonNull
                        val endTs = if (endGiven) parseTs(endEl) else old.endTs
                        // Only a missing/null end keeps the old state. A present but unreadable end or an end
                        // before the start must never reopen a finished fast or create a negative duration.
                        val invalid = (startGiven && startTs == null) || (endGiven && endTs == null) ||
                            (startTs != null && startTs > System.currentTimeMillis() + 60_000L) ||
                            (startTs != null && endTs != null && endTs <= startTs) ||
                            (endTs != null && endTs > System.currentTimeMillis() + 60_000L)
                        if (invalid || startTs == null) {
                            notes += ctx.getString(R.string.coach2_fast_invalid)
                        } else {
                            val goalMin = (j.i("goalMin") ?: old.goalMin).coerceIn(600, 1440)
                            val n = old.copy(startTs = startTs, endTs = endTs, goalMin = goalMin)
                            dao.restoreFasts(listOf(n))
                            runCatching {
                                val active = dao.activeFastNow()
                                if (active != null) { com.example.healthcoach.notify.FastReminder.cancel(ctx); com.example.healthcoach.notify.FastReminder.schedule(ctx, active) }
                            }
                            logAction {
                                ActionLog.add(tokens, "fast_edited", "fast", buildJsonObject {
                                    put("old", buildJsonObject {
                                        put("id", old.id); put("startTs", old.startTs); put("goalMin", old.goalMin)
                                        if (old.endTs != null) put("endTs", old.endTs) else put("endTsSet", false)
                                    })
                                })
                            }
                            notes += ctx.getString(R.string.data_coach_fast_updated)
                        }
                    } else notes += ctx.getString(R.string.data_coach_item_not_found)
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in measureTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            fun rawCm(k: String): Double? = j[k]?.dbl()?.takeIf { it.isFinite() && it in 20.0..300.0 }
            fun cm(k: String): Double = rawCm(k) ?: 0.0
            val invalidValue = listOf("waist", "hip", "chest", "neck", "arm").any { k ->
                j[k] != null && j[k] !is JsonNull && rawCm(k) == null
            }
            val waist = cm("waist"); val hip = cm("hip"); val chest = cm("chest"); val neck = cm("neck"); val arm = cm("arm")
            // Any out-of-range field rejects the whole measurement instead of saving a truncated row.
            if (!invalidValue && (waist > 0 || hip > 0 || chest > 0 || neck > 0 || arm > 0)) {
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
            } else notes += ctx.getString(R.string.fc_invalid_measurement)
        }
        reply = reply.replace(m.value, "")
    }
    // ---- full-access tags: edit/delete every data type, log saved items, edit saved items, profile/memory/companion ----
    suspend fun applyFullAccess() {
    for (m in editWaterTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val id = j["id"].lng()
            val old = if (id != 0L) dao.waterById(id) else null
            if (old != null) {
                // A provided amount must be a real value in range; it is rejected instead of clamped.
                val mlKey = when { j.containsKey("ml") -> "ml"; j.containsKey("amount") -> "amount"; else -> null }
                val rawMl = if (mlKey != null) j[mlKey]?.dbl() else old.amountMl.toDouble()
                val ml = rawMl?.takeIf { it.isFinite() && it in 1.0..5000.0 }?.roundToInt()
                val rawDate = j["date"].str()
                val parsed = rawDate?.let { AiActions.parseDate(it, today) }
                if (ml == null) {
                    notes += ctx.getString(R.string.fc_invalid_water_edit)
                } else if (parsed != null && parsed.isAfter(today)) {
                    notes += ctx.getString(R.string.data_coach_future_date_not_saved)
                } else {
                    val date = parsed ?: runCatching { LocalDate.parse(old.date) }.getOrNull() ?: today
                    val ts = if (date.toString() == old.date) old.ts
                    else date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    val n = old.copy(date = date.toString(), amountMl = ml, ts = ts)
                    Repo.updateWater(ctx, n)
                    logAction { ActionLog.add(tokens, "water_edited", "$ml ml", buildJsonObject { put("old", ActionUndo.waterJson(old)) }) }
                    notes += ctx.getString(R.string.data_coach_water_updated, ml, date.toString())
                }
            } else notes += ctx.getString(R.string.data_coach_item_not_found)
        }
        reply = reply.replace(m.value, "")
    }
    for (m in delWaterTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val id = j["id"].lng()
            val old = if (id != 0L) dao.waterById(id) else null
            if (old != null) {
                Repo.deleteWater(ctx, old)
                logAction { ActionLog.add(tokens, "water_deleted", "${old.amountMl} ml", buildJsonObject { put("water", ActionUndo.waterJson(old)) }) }
                notes += ctx.getString(R.string.data_coach_water_deleted, old.amountMl)
            } else notes += ctx.getString(R.string.data_coach_item_not_found)
        }
        reply = reply.replace(m.value, "")
    }
    for (m in editWeightTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val ts = j["ts"].lng()
            val old = if (ts != 0L) dao.bodyAt(ts) else null
            if (old != null) {
                val rawDate = j["date"].str()
                val parsed = rawDate?.let { AiActions.parseDate(it, today) }
                if (parsed != null && parsed.isAfter(today)) {
                    notes += ctx.getString(R.string.data_coach_future_date_not_saved)
                } else {
                    val kg = (j["kg"]?.dbl()?.takeIf { it in 20.0..400.0 }) ?: old.weightKg
                    val fat = if (j.containsKey("fat")) j["fat"]?.dbl()?.takeIf { it in 1.0..80.0 } else old.fatPct
                    val muscle = if (j.containsKey("muscle")) j["muscle"]?.dbl()?.takeIf { it in 1.0..150.0 } else old.muscleKg
                    val newTs = if (parsed != null && parsed.toString() != CoachData.localDate(old.ts)) {
                        val base = if (parsed == today) System.currentTimeMillis()
                        else parsed.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        freeBodyTs(base)
                    } else old.ts
                    if (kg != null) {
                        val n = old.copy(ts = newTs, weightKg = kg, fatPct = fat, muscleKg = muscle)
                        if (newTs != old.ts) {
                            dao.deleteBody(old.ts)
                            dao.upsertBody(listOf(n))
                        } else dao.upsertBody(listOf(n))
                        logAction {
                            ActionLog.add(tokens, "weight_edited", kg.toString(), buildJsonObject {
                                put("old", ActionUndo.bodyJson(old)); put("newTs", newTs)
                            })
                        }
                        notes += ctx.getString(R.string.data_coach_weight_updated, CoachData.fmt1(kg))
                    }
                }
            } else notes += ctx.getString(R.string.data_coach_item_not_found)
        }
        reply = reply.replace(m.value, "")
    }
    for (m in delWeightTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val ts = j["ts"].lng()
            val old = if (ts != 0L) dao.bodyAt(ts) else null
            if (old != null) {
                if (old.source == "health_connect") {
                    notes += ctx.getString(R.string.data_coach_weight_hc_locked)
                } else {
                    dao.deleteBody(old.ts)
                    logAction { ActionLog.add(tokens, "weight_deleted", "weight", buildJsonObject { put("body", ActionUndo.bodyJson(old)) }) }
                    notes += ctx.getString(R.string.data_coach_weight_deleted)
                }
            } else notes += ctx.getString(R.string.data_coach_item_not_found)
        }
        reply = reply.replace(m.value, "")
    }
    for (m in editMeasureTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val id = j["id"].lng()
            val old = if (id != 0L) runCatching { dao.allMeasurements() }.getOrDefault(emptyList()).firstOrNull { it.id == id } else null
            if (old != null) {
                fun cm(k: String, oldV: Double): Double =
                    if (j.containsKey(k)) (j[k]?.dbl() ?: 0.0).takeIf { it in 20.0..300.0 } ?: 0.0 else oldV
                val rawDate = j["date"].str()
                val parsed = rawDate?.let { AiActions.parseDate(it, today) }
                if (parsed != null && parsed.isAfter(today)) {
                    notes += ctx.getString(R.string.data_coach_future_date_not_saved)
                } else {
                    val date = parsed ?: runCatching { LocalDate.parse(old.date) }.getOrNull() ?: today
                    val ts = if (date.toString() == old.date) old.ts
                    else date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    val n = old.copy(
                        date = date.toString(), ts = ts,
                        waistCm = cm("waist", old.waistCm), hipCm = cm("hip", old.hipCm), chestCm = cm("chest", old.chestCm),
                        neckCm = cm("neck", old.neckCm), armCm = cm("arm", old.armCm)
                    )
                    dao.restoreMeasurements(listOf(n))
                    logAction { ActionLog.add(tokens, "measurement_edited", date.toString(), buildJsonObject { put("old", ActionUndo.measurementJson(old)) }) }
                    notes += ctx.getString(R.string.data_coach_measurement_updated, date.toString())
                }
            } else notes += ctx.getString(R.string.data_coach_item_not_found)
        }
        reply = reply.replace(m.value, "")
    }
    for (m in delMeasureTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val id = j["id"].lng()
            val old = if (id != 0L) runCatching { dao.allMeasurements() }.getOrDefault(emptyList()).firstOrNull { it.id == id } else null
            if (old != null) {
                dao.deleteMeasurement(old.id)
                logAction { ActionLog.add(tokens, "measurement_deleted", old.date, buildJsonObject { put("item", ActionUndo.measurementJson(old)) }) }
                notes += ctx.getString(R.string.data_coach_measurement_deleted, old.date)
            } else notes += ctx.getString(R.string.data_coach_item_not_found)
        }
        reply = reply.replace(m.value, "")
    }
    for (m in delReportTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val id = j["id"].lng()
            val old = if (id != 0L) runCatching { dao.allReports() }.getOrDefault(emptyList()).firstOrNull { it.id == id } else null
            if (old != null) {
                dao.deleteReport(old.id)
                logAction { ActionLog.add(tokens, "report_deleted", "${old.kind} ${old.weekStart}", buildJsonObject { put("item", ActionUndo.reportJson(old)) }) }
                notes += ctx.getString(R.string.data_coach_report_deleted, old.kind, old.weekStart)
            } else notes += ctx.getString(R.string.data_coach_item_not_found)
        }
        reply = reply.replace(m.value, "")
    }
    fun tokenUndo(key: String): () -> Unit {
        val snapshot = ActionUndo.tokensJson(tokens, listOf(key))
        return { ActionLog.add(tokens, "tokens_restore", key, snapshot) }
    }
    for (m in logTemplateTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val id = j["id"].lng()
            val name = j["name"].str()?.trim().orEmpty()
            val t = runCatching { dao.allTemplates() }.getOrDefault(emptyList())
                .firstOrNull { (id != 0L && it.id == id) || (id == 0L && it.name.equals(name, true)) }
            if (t != null) {
                val conflict = dietConflict(t.name) ?: decodeTemplate(t.items).firstNotNullOfOrNull { (f, _) -> dietConflict(f.text) }
                if (conflict != null) {
                    notes += ctx.getString(R.string.coach2_diet_conflict_skipped, t.name)
                } else {
                    val planned = (j["planned"] as? JsonPrimitive)?.booleanOrNull ?: false
                    val date = j.date(planned)
                    val meal = mealOverride ?: normalizeMeal(j["meal"].str()) ?: t.meal
                    val ids = mutableListOf<Long>()
                    decodeTemplate(t.items).forEach { (f, _) ->
                        if (f.text.isNotBlank()) ids += Repo.addFood(ctx, f.copy(date = date.toString(), meal = meal, planned = planned))
                    }
                    if (ids.isNotEmpty()) {
                        logAction { ActionLog.add(tokens, "food_added", t.name, ActionUndo.idsJson(ids)) }
                        notes += ctx.getString(R.string.data_coach_template_logged, t.name, ids.size)
                    }
                }
            } else notes += ctx.getString(R.string.data_coach_item_not_found)
        }
        reply = reply.replace(m.value, "")
    }
    for (m in logShortcutTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val id = j["id"].lng()
            val phrase = j["phrase"].str()?.trim().orEmpty()
            val s = FoodShortcuts.load(tokens).firstOrNull {
                (id != 0L && it.id == id) || (id == 0L && phrase.isNotBlank() && it.phrase == FoodShortcuts.normalizePhrase(phrase)) ||
                    (id == 0L && phrase.isBlank() && it.name.equals(j["name"].str()?.trim().orEmpty(), true))
            }
            if (s != null) {
                if (dietConflict(s.name, s.phrase) != null) {
                    notes += ctx.getString(R.string.coach2_diet_conflict_skipped, s.name)
                } else {
                    val planned = (j["planned"] as? JsonPrimitive)?.booleanOrNull ?: false
                    val date = j.date(planned)
                    val meal = mealOverride ?: normalizeMeal(j["meal"].str()) ?: s.meal
                    val fid = Repo.addFood(ctx, Food(
                        date = date.toString(), text = s.name, kcal = s.kcal, protein = s.protein, carbs = s.carbs, fat = s.fat,
                        fiber = s.fiber, sugar = s.sugar, sodium = s.sodium, meal = meal, grams = s.grams, planned = planned
                    ))
                    logAction { ActionLog.add(tokens, "food_added", s.name, ActionUndo.idsJson(listOf(fid))) }
                    notes += ctx.getString(R.string.data_coach_shortcut_logged, s.name)
                }
            } else notes += ctx.getString(R.string.data_coach_item_not_found)
        }
        reply = reply.replace(m.value, "")
    }
    for (m in logRecipeTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val name = j["name"].str()?.trim().orEmpty()
            val id = j["id"].lng()
            val all = recipesGet(tokens.str("recipes_json"))
            val recipe = all.indices.firstOrNull { i ->
                (id != 0L && i + 1L == id) || (id == 0L && name.isNotBlank() && all[i].name.equals(name, true))
            }?.let { all[it] }
            if (recipe != null) {
                if (dietConflict(recipe.name) != null) {
                    notes += ctx.getString(R.string.coach2_diet_conflict_skipped, recipe.name)
                } else {
                    val servings = (j["servings"]?.dbl() ?: 1.0).coerceIn(0.1, 20.0)
                    val r = recipe.scaled(servings)
                    val planned = (j["planned"] as? JsonPrimitive)?.booleanOrNull ?: false
                    val date = j.date(planned)
                    val meal = mealOverride ?: normalizeMeal(j["meal"].str()) ?: suggestedMeal()
                    val fid = Repo.addFood(ctx, Food(
                        date = date.toString(), text = recipe.name, kcal = r.kcal, protein = r.protein, carbs = r.carbs, fat = r.fat,
                        fiber = r.fiber, sugar = r.sugar, sodium = r.sodium, meal = meal, planned = planned
                    ))
                    logAction { ActionLog.add(tokens, "food_added", recipe.name, ActionUndo.idsJson(listOf(fid))) }
                    notes += ctx.getString(R.string.data_coach_recipe_logged, recipe.name, CoachData.fmt1(servings))
                }
            } else notes += ctx.getString(R.string.data_coach_item_not_found)
        }
        reply = reply.replace(m.value, "")
    }
    for (m in logDishTag.findAll(actionRaw)) {
        val j = obj(m.groupValues[1])
        if (j == null) {
            badFoodTags++
        } else {
            val name = (j["name"].str() ?: j["desc"].str() ?: j["title"].str() ?: "").trim().take(70)
            if (name.isNotBlank()) {
                val planned = (j["planned"] as? JsonPrimitive)?.booleanOrNull ?: false
                if (j.plannedTooFar()) {
                    notes += ctx.getString(R.string.coach2_future_too_far)
                } else {
                    val date = j.date(planned)
                    val meal = mealOverride ?: normalizeMeal(j["meal"].str()) ?: suggestedMeal()
                    val dishKey = "dish_${dishRun}_${dishSeq++}_${date}_$meal"
                    val ingredients = AiActions.foodIngredients(j)
                    fun portion(ing: JsonObject, grams: Int, keys: List<String>, per100: List<String>): Double {
                        ing.dnum(*keys.toTypedArray())?.coerceIn(0.0, 1_000_000.0)?.let { return it }
                        val p100 = per100.firstNotNullOfOrNull { ing[it]?.dbl() }
                        return if (p100 != null && grams > 0) (p100 * grams / 100.0).round1().coerceIn(0.0, 1_000_000.0) else 0.0
                    }
                    // Converts a known-value entry into a confirmation item (same pipeline as <dish>/<item>).
                    // Nothing is written to the diary before the user confirms it in the card.
                    fun matchFrom(src: JsonObject, displayName: String, grams: Int, inDish: Boolean): FoodMatch? {
                        val kcal = portion(src, grams, listOf("kcal", "calories", "energy_kcal"), listOf("kcal100"))
                        val protein = portion(src, grams, listOf("protein", "proteins"), listOf("protein100"))
                        val carbs = portion(src, grams, listOf("carbs", "carbohydrates", "carbohydrate"), listOf("carbs100"))
                        val fat = portion(src, grams, listOf("fat", "fats"), listOf("fat100"))
                        val fiber = portion(src, grams, listOf("fiber", "fibre"), listOf("fiber100"))
                        val sugar = portion(src, grams, listOf("sugar", "sugars"), listOf("sugar100"))
                        val sodium = portion(src, grams, listOf("sodium", "sodium_mg"), listOf("sodium100"))
                        if (!inDish && kcal <= 0.0) return null
                        fun per100(v: Double): Double = if (grams > 0) (v * 100.0 / grams).round1() else v.round1()
                        val chosenName = displayName.ifBlank { name }
                        val chosen = LookupCandidate(
                            name = chosenName.take(80), source = LOOKUP_SOURCE_ESTIMATE,
                            sourceLabel = ctx.getString(R.string.lookup_source_estimate),
                            kcal100 = per100(kcal), protein100 = per100(protein), carbs100 = per100(carbs),
                            fat100 = per100(fat), fiber100 = per100(fiber), sugar100 = per100(sugar), sodium100 = per100(sodium)
                        )
                        val q = LookupQuery(
                            desc = chosenName.take(80), grams = grams,
                            estKcal = kcal, estProtein = protein, estCarbs = carbs, estFat = fat
                        )
                        return FoodMatch(
                            query = q, date = date.toString(), meal = meal, planned = planned,
                            chosen = chosen, alternatives = emptyList(), grams = grams,
                            kcal = kcal, protein = protein, carbs = carbs, fat = fat,
                            fiber = fiber, sugar = sugar, sodium = sodium,
                            dishName = if (inDish) name else "", dishKey = if (inDish) dishKey else ""
                        )
                    }
                    val items = mutableListOf<FoodMatch>()
                    if (ingredients.isEmpty()) {
                        val grams = (j.num("grams", "weight") ?: 0).coerceIn(0, 5000)
                        matchFrom(j, name, grams, inDish = false)?.let { items += it }
                    } else {
                        ingredients.forEach { ing ->
                            val desc = (ing["desc"].str() ?: ing["name"].str() ?: ing["text"].str() ?: "").trim()
                            if (desc.isBlank()) return@forEach
                            val grams = (ing.num("grams", "weight") ?: 0).coerceIn(0, 5000)
                            matchFrom(ing, desc, grams, inDish = true)?.let { items += it }
                        }
                    }
                    if (items.isNotEmpty()) confirmFood += items
                    else notes += ctx.getString(R.string.data_coach_item_not_found)
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in recipeTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val all = recipesGet(tokens.str("recipes_json"))
            val del = (j["delete"] as? JsonPrimitive)?.booleanOrNull == true
            val name = (j["name"].str() ?: j["title"].str() ?: "").trim().take(80)
            val id = j["id"].lng()
            val idx = all.indices.firstOrNull { i ->
                (id != 0L && i + 1L == id) || (id == 0L && name.isNotBlank() && all[i].name.equals(name, true))
            } ?: -1
            if (del) {
                if (idx >= 0) {
                    val old = all[idx]
                    val undo = tokenUndo("recipes_json")
                    recipesPut(all.filterIndexed { i, _ -> i != idx }).let { tokens.put("recipes_json", it) }
                    logAction { undo() }
                    notes += ctx.getString(R.string.data_coach_recipe_deleted, old.name)
                } else notes += ctx.getString(R.string.data_coach_item_not_found)
            } else if (name.isNotBlank()) {
                val old = all.getOrNull(idx)
                val r = SavedRecipe(
                    name = name,
                    servings = (j["servings"]?.dbl()?.roundToInt() ?: old?.servings ?: 1).coerceIn(1, 50),
                    kcal = (j.dnum("kcal", "calories") ?: old?.kcal ?: 0.0).coerceIn(0.0, 20000.0),
                    protein = (j.dnum("protein") ?: old?.protein ?: 0.0).coerceIn(0.0, 1000.0),
                    carbs = (j.dnum("carbs") ?: old?.carbs ?: 0.0).coerceIn(0.0, 2000.0),
                    fat = (j.dnum("fat") ?: old?.fat ?: 0.0).coerceIn(0.0, 1000.0),
                    fiber = (j.dnum("fiber") ?: old?.fiber ?: 0.0).coerceIn(0.0, 300.0),
                    sugar = (j.dnum("sugar") ?: old?.sugar ?: 0.0).coerceIn(0.0, 1000.0),
                    sodium = (j.dnum("sodium") ?: old?.sodium ?: 0.0).coerceIn(0.0, 30000.0),
                    text = (j["text"].str() ?: old?.text ?: "").take(4000),
                    createdTs = old?.createdTs ?: System.currentTimeMillis()
                )
                val undo = tokenUndo("recipes_json")
                val next = if (idx >= 0) all.toMutableList().also { it[idx] = r } else (all + r).takeLast(100)
                tokens.put("recipes_json", recipesPut(next))
                logAction { undo() }
                notes += ctx.getString(if (old != null) R.string.data_coach_recipe_updated else R.string.data_coach_recipe_saved, r.name)
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in shortcutTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val all = FoodShortcuts.load(tokens)
            val del = (j["delete"] as? JsonPrimitive)?.booleanOrNull == true
            val id = j["id"].lng()
            val phrase = j["phrase"].str()?.trim().orEmpty()
            if (del) {
                val old = all.firstOrNull { (id != 0L && it.id == id) || (id == 0L && phrase.isNotBlank() && it.phrase == FoodShortcuts.normalizePhrase(phrase)) }
                if (old != null) {
                    val undo = tokenUndo(FoodShortcuts.KEY)
                    FoodShortcuts.remove(tokens, old.id)
                    logAction { undo() }
                    notes += ctx.getString(R.string.data_coach_shortcut_deleted, old.name)
                } else notes += ctx.getString(R.string.data_coach_item_not_found)
            } else {
                val p = FoodShortcuts.normalizePhrase(phrase)
                val old = if (id != 0L) all.firstOrNull { it.id == id }
                else if (p.isNotBlank()) all.firstOrNull { it.phrase == p } else null
                val mergedPhrase = phrase.ifBlank { old?.phrase.orEmpty() }
                val s = FoodShortcut(
                    id = old?.id ?: id,
                    phrase = mergedPhrase,
                    name = (j["name"].str()?.trim()?.takeIf { it.isNotBlank() } ?: old?.name ?: "").take(80),
                    kcal = (j.dnum("kcal", "calories") ?: old?.kcal ?: 0.0).coerceIn(0.0, 10000.0),
                    protein = (j.dnum("protein") ?: old?.protein ?: 0.0).coerceIn(0.0, 1000.0),
                    carbs = (j.dnum("carbs") ?: old?.carbs ?: 0.0).coerceIn(0.0, 2000.0),
                    fat = (j.dnum("fat") ?: old?.fat ?: 0.0).coerceIn(0.0, 1000.0),
                    fiber = (j.dnum("fiber") ?: old?.fiber ?: 0.0).coerceIn(0.0, 1000.0),
                    sugar = (j.dnum("sugar") ?: old?.sugar ?: 0.0).coerceIn(0.0, 1000.0),
                    sodium = (j.dnum("sodium") ?: old?.sodium ?: 0.0).coerceIn(0.0, 30000.0),
                    grams = (j.num("grams", "weight") ?: old?.grams ?: 0).coerceIn(0, 5000),
                    meal = normalizeMeal(j["meal"].str()) ?: old?.meal ?: "snack"
                )
                if (s.phrase.isNotBlank() && s.name.isNotBlank()) {
                    val undo = tokenUndo(FoodShortcuts.KEY)
                    FoodShortcuts.upsert(tokens, s)
                    logAction { undo() }
                    notes += ctx.getString(if (old != null) R.string.data_coach_shortcut_updated else R.string.data_coach_shortcut_saved, s.name)
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in trainingFlagTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val del = (j["delete"] as? JsonPrimitive)?.booleanOrNull == true
            val rawId = j["id"].str()?.trim().orEmpty()
            val id = rawId.ifBlank { j["id"].lng().takeIf { it != 0L }?.toString().orEmpty() }
            if (del) {
                val old = TrainingFlags.load(tokens).firstOrNull { it.id == id }
                if (old != null) {
                    val undo = tokenUndo(TrainingFlags.KEY)
                    TrainingFlags.remove(tokens, old.id)
                    logAction { undo() }
                    notes += ctx.getString(R.string.data_coach_flag_deleted, old.exercise)
                } else notes += ctx.getString(R.string.data_coach_item_not_found)
            } else {
                val kind = j["kind"].str()?.trim()?.lowercase(Locale.ROOT)?.takeIf { it == "pain" || it == "stall" } ?: "pain"
                val exercise = (j["exercise"].str() ?: j["name"].str() ?: "").trim().take(60)
                val rawDate = j["date"].str()
                val parsed = rawDate?.let { AiActions.parseDate(it, today) }
                if (parsed != null && parsed.isAfter(today)) {
                    notes += ctx.getString(R.string.data_coach_future_date_not_saved)
                } else if (exercise.isNotBlank()) {
                    val undo = tokenUndo(TrainingFlags.KEY)
                    val date = (parsed ?: today).toString()
                    val cleanId = id.ifBlank { "$kind-${exercise.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-')}-${System.currentTimeMillis()}" }
                    TrainingFlags.add(tokens, TrainingFlag(
                        id = cleanId, date = date, exercise = exercise, kind = kind,
                        note = (j["note"].str() ?: j["text"].str() ?: "").trim().take(300), createdTs = System.currentTimeMillis()
                    ))
                    logAction { undo() }
                    notes += ctx.getString(R.string.data_coach_flag_saved, exercise)
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in weeklyFocusTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val undo = ActionUndo.tokensJson(tokens, listOf(WeeklyFocusStore.CURRENT, WeeklyFocusStore.PREVIOUS))
            if ((j["clear"] as? JsonPrimitive)?.booleanOrNull == true || j["delete"]?.let { (it as? JsonPrimitive)?.booleanOrNull } == true) {
                tokens.remove(WeeklyFocusStore.CURRENT)
                logAction { ActionLog.add(tokens, "tokens_restore", "weekly_focus", undo) }
                notes += ctx.getString(R.string.data_coach_focus_cleared)
            } else {
                val items = (j["items"]?.jsonArray)?.mapNotNull { e ->
                    val o = runCatching { e.jsonObject }.getOrNull() ?: return@mapNotNull null
                    val kind = o["kind"].str()?.trim()?.uppercase(Locale.ROOT)?.let { k -> runCatching { FocusKind.valueOf(k) }.getOrNull() } ?: return@mapNotNull null
                    val target = o["target"].dbl()?.roundToInt() ?: o["target"].str()?.toIntOrNull() ?: 0
                    if (target > 0) FocusItem(kind, target) else null
                }.orEmpty()
                if (items.isNotEmpty()) {
                    val monday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                    val ws = AiActions.parseDate(j["weekStart"].str(), today) ?: monday
                    WeeklyFocusStore.saveCurrent(tokens, WeeklyFocus(ws.toString(), items))
                    logAction { ActionLog.add(tokens, "tokens_restore", "weekly_focus", undo) }
                    notes += ctx.getString(R.string.data_coach_focus_updated)
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in minDayTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val undo = tokenUndo(MinimumDayStore.KEY)
            if ((j["off"] as? JsonPrimitive)?.booleanOrNull == true || (j["actions"]?.jsonArray?.isEmpty() == true)) {
                MinimumDayStore.save(tokens, emptySet())
                logAction { undo() }
                notes += ctx.getString(R.string.data_coach_min_day_updated)
            } else {
                val picked = (j["actions"]?.jsonArray)?.mapNotNull { e ->
                    val raw = (e as? JsonPrimitive)?.contentOrNull?.trim()?.uppercase(Locale.ROOT).orEmpty()
                    runCatching { MinAction.valueOf(raw) }.getOrNull()
                }.orEmpty().toSet()
                if (picked.isNotEmpty()) {
                    MinimumDayStore.save(tokens, picked)
                    logAction { undo() }
                    notes += ctx.getString(R.string.data_coach_min_day_updated)
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    val profileUndoKeys = listOf(
        "profile", DietProfileStore.DIET_KEY, DietProfileStore.ALLERGIES_KEY, DietProfileStore.DISLIKES_KEY,
        "sex", "birth_year", "height_cm", "activity_level", "energy_goal"
    )
    fun profileValue(el: JsonElement?): List<String>? {
        if (el == null || el is JsonNull) return emptyList()
        return when (el) {
            is JsonArray -> el.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.filter { it.isNotEmpty() }
            is JsonPrimitive -> DietProfileStore.parseList(el.contentOrNull.orEmpty())
            else -> null
        }
    }
    for (m in profileTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val undo = ActionUndo.tokensJson(tokens, profileUndoKeys)
            var changed = false
            var note: String? = null
            val clear = (j["clear"] as? JsonPrimitive)?.booleanOrNull == true || (j["delete"] as? JsonPrimitive)?.booleanOrNull == true
            val hasText = j["text"] != null || j["profile"] != null
            if (clear) {
                if (tokens.has("profile")) { tokens.remove("profile"); changed = true }
                note = ctx.getString(R.string.data_coach_profile_cleared)
            } else if (hasText) {
                val text = (j["text"].str() ?: j["profile"].str() ?: "").trim().take(1500)
                if (text.isBlank()) {
                    if (tokens.has("profile")) { tokens.remove("profile"); changed = true }
                    note = ctx.getString(R.string.data_coach_profile_cleared)
                } else {
                    tokens.put("profile", text)
                    changed = true
                    note = ctx.getString(R.string.data_coach_profile_updated)
                }
            }
            // Structured diet fields: only fields present in the tag are changed (a diet-only tag keeps the free text).
            val curDiet = DietProfileStore.load(tokens)
            var diet = curDiet
            j["diet"]?.let { el ->
                val raw = (el as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase(Locale.ROOT).orEmpty()
                if (raw.isBlank()) diet = diet.copy(dietType = "")
                else if (raw in DIET_TYPES) diet = diet.copy(dietType = raw)
            }
            j["allergies"]?.let { el -> profileValue(el)?.let { diet = diet.copy(allergies = DietProfileStore.normalizeList(it)) } }
            j["dislikes"]?.let { el -> profileValue(el)?.let { diet = diet.copy(dislikes = DietProfileStore.normalizeList(it)) } }
            if (diet != curDiet) {
                DietProfileStore.save(tokens, diet)
                changed = true
                note = note ?: ctx.getString(R.string.data_coach_profile_updated)
            }
            fun intField(vararg keys: String): Int? {
                for (k in keys) {
                    val el = j[k] as? JsonPrimitive ?: continue
                    val v = el.intOrNull ?: el.contentOrNull?.trim()?.toIntOrNull()
                    if (v != null) return v
                }
                return null
            }
            j["sex"]?.let { el ->
                val raw = (el as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase(Locale.ROOT).orEmpty()
                when (raw) {
                    "m", "male", "mann", "man" -> { tokens.put("sex", "m"); changed = true }
                    "f", "female", "frau", "woman" -> { tokens.put("sex", "f"); changed = true }
                    "" -> if (tokens.has("sex")) { tokens.remove("sex"); changed = true }
                }
            }
            intField("birth_year", "birthyear")?.let { y ->
                if (y == 0) { if (tokens.has("birth_year")) { tokens.remove("birth_year"); changed = true } }
                else if (y in 1900..LocalDate.now().year) { tokens.put("birth_year", y.toLong()); changed = true }
            }
            intField("height_cm", "height")?.let { h ->
                if (h == 0) { if (tokens.has("height_cm")) { tokens.remove("height_cm"); changed = true } }
                else if (h in 100..250) { tokens.put("height_cm", h.toLong()); changed = true }
            }
            intField("activity_level", "activity")?.let { a ->
                if (a in 0 until ActivityLevel.entries.size) { tokens.put("activity_level", a.toLong()); changed = true }
            }
            intField("energy_goal", "goal")?.let { g ->
                if (g in 0 until EnergyGoal.entries.size) { tokens.put("energy_goal", g.toLong()); changed = true }
            }
            if (changed) {
                logAction { ActionLog.add(tokens, "tokens_restore", "profile", undo) }
                notes += note ?: ctx.getString(R.string.data_coach_profile_updated)
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in appSettingsTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val keys = listOf("theme_mode", "coach_mode", "autopilot", "web_lookup", "style_general", "style_nutrition", "style_training", "style_health")
            val undo = ActionUndo.tokensJson(tokens, keys)
            var changed = false
            var scheduleProactive = false
            j["theme"]?.str()?.trim()?.lowercase(Locale.ROOT)?.let { v ->
                if (v in setOf("system", "light", "dark", "auto", "black")) { tokens.put("theme_mode", v); changed = true }
            }
            j["coach_mode"]?.str()?.trim()?.lowercase(Locale.ROOT)?.let { v ->
                if (v in setOf("copilot", "chat")) { tokens.put("coach_mode", v); changed = true }
            }
            j["autopilot"]?.let { el ->
                val p = el as? JsonPrimitive
                val v = p?.intOrNull ?: p?.contentOrNull?.trim()?.toIntOrNull()
                if (v != null && v in 0..2) { tokens.put("autopilot", v.toLong()); changed = true; scheduleProactive = true }
            }
            j["web_lookup"]?.let { el ->
                val p = el as? JsonPrimitive
                val b = p?.booleanOrNull ?: p?.contentOrNull?.trim()?.lowercase(Locale.ROOT)?.let {
                    when (it) { "1", "true", "on", "yes" -> true; "0", "false", "off", "no" -> false; else -> null }
                }
                if (b != null) { tokens.put("web_lookup", if (b) 1L else 0L); changed = true }
            }
            j["style"]?.str()?.trim()?.lowercase(Locale.ROOT)?.let { v ->
                if (v in setOf("short", "normal", "detailed")) {
                    val target = j["context"].str()?.trim()?.lowercase(Locale.ROOT)
                        ?.takeIf { it in setOf("general", "nutrition", "training", "health") } ?: "general"
                    tokens.put("style_$target", v)
                    changed = true
                }
            }
            if (changed) {
                if (scheduleProactive) runCatching { com.example.healthcoach.notify.ProactiveNotify.schedule(ctx) }
                logAction { ActionLog.add(tokens, "tokens_restore", "app settings", undo) }
                notes += ctx.getString(R.string.data_ai_settings_saved)
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in memoryTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val undo = tokenUndo("coach_facts")
            val clear = (j["clear"] as? JsonPrimitive)?.booleanOrNull == true || (j["delete"] as? JsonPrimitive)?.booleanOrNull == true
            if (clear) {
                tokens.remove("coach_facts")
                logAction { undo() }
                notes += ctx.getString(R.string.data_coach_memory_cleared)
            } else {
                val append = j["append"].str()?.trim().orEmpty()
                val text = j["text"].str()?.trim().takeIf { !it.isNullOrBlank() }
                    ?: (if (append.isNotBlank()) listOf(tokens.str("coach_facts").orEmpty().trim(), append).filter { it.isNotBlank() }.joinToString("; ") else "")
                if (text.isNotBlank()) {
                    tokens.put("coach_facts", text.take(1500))
                    logAction { undo() }
                    notes += ctx.getString(R.string.data_coach_memory_updated)
                }
            }
        }
        reply = reply.replace(m.value, "")
    }
    for (m in dataCheckTag.findAll(actionRaw)) {
        obj(m.groupValues[1])?.let { j ->
            val all = runCatching { findDataIssues(dao.allBody(), dao.allWorkoutsList(), dao.allFood()) }.getOrDefault(emptyList())
            val hidden = tokens.str("data_check_hidden").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet()
            val action = j["action"].str()?.trim()?.lowercase(Locale.ROOT) ?: "hide"
            val id = j["id"].str()?.trim().orEmpty()
            val before = hidden.toSet()
            when (action) {
                "reset" -> hidden.clear()
                "unhide" -> hidden.remove(id)
                else -> if (all.any { it.id == id }) hidden.add(id)
            }
            if (hidden != before) {
                val undo = tokenUndo("data_check_hidden")
                if (hidden.isEmpty()) tokens.remove("data_check_hidden") else tokens.put("data_check_hidden", hidden.joinToString(","))
                logAction { undo() }
                notes += ctx.getString(R.string.data_coach_data_check_updated)
            } else notes += ctx.getString(R.string.data_coach_item_not_found)
        }
        reply = reply.replace(m.value, "")
    }
    }
    applyFullAccess()
    if (confirmFood.isNotEmpty()) {
        // Fast AI review of every item (estimates and real products) before the user confirms the card.
        val reviewed = try {
            Coach.reviewCall?.invoke(this, confirmFood, userText, defaultDate)
                ?: reviewNutrition(confirmFood, userText, date = defaultDate)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { confirmFood }
        if (onItems != null) {
            // One card for every food tag of this reply (dish, items and <log_dish> together).
            val dishes = reviewed.map { it.dishKey }.filter { it.isNotBlank() }.distinct().size
            val ingredientText = ctx.resources.getQuantityString(R.plurals.dish_ingredients_count, reviewed.size, reviewed.size)
            notes += if (dishes > 0) ctx.resources.getQuantityString(R.plurals.data_coach_dishes_ready, dishes, dishes, ingredientText)
            else ctx.resources.getQuantityString(R.plurals.data_coach_items_ready, reviewed.size, reviewed.size)
            onItems(reviewed)
        } else {
            // No confirmation UI attached (e.g. a background job): queue the items durably. Nothing is
            // written to the diary until the user confirms them in the card on the next app open.
            PendingFoodStore.append(tokens, reviewed)
            runCatching { PendingFoodNotify.notify(ctx, PendingFoodStore.load(tokens).size) }
            notes += ctx.getString(R.string.data_coach_items_waiting)
        }
    }
    val foodLost = badFoodTags > 0 || (confirmFood.isEmpty() && (rawUnreadableFoodTag || rawClaimedFoodWithoutTag))
    if (foodLost) notes += ctx.getString(R.string.data_coach_food_tag_unreadable)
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

private const val MAX_ACTION_TAGS = 40

/** Food tags that only open the confirmation card and never write directly. */
private val CONFIRM_FIRST_FOOD_TAGS = setOf("dish", "item", "log_dish")

/**
 * Exercises of an <edit_workout> tag: either a description string ("Bench Press: 80x8, 80x6") or a
 * JSON array of exercise objects ([{"name":"Bench Press","sets":[{"reps":8,"weight":80,"rpe":8.5,"warmup":false}]}]).
 * Sets may also be a text string ("80x8, 80x6 @8") or an array of strings. Returns null for unreadable input.
 */
private fun parseActionExercises(el: JsonElement?): List<WorkoutExercise>? {
    if (el == null || el is JsonNull) return null
    if (el is JsonPrimitive) {
        val s = el.contentOrNull?.trim().orEmpty()
        if (s.isBlank()) return null
        return exercisesFromDescription(s).takeIf { it.isNotEmpty() }
    }
    if (el !is JsonArray) return null
    val out = mutableListOf<WorkoutExercise>()
    for (item in el) {
        when (item) {
            is JsonPrimitive -> exercisesFromDescription(item.contentOrNull.orEmpty()).forEach { out += it }
            is JsonObject -> {
                val name = (item["name"].str() ?: item["exercise"].str() ?: "").trim().take(60)
                if (name.isBlank()) continue
                val safeName = name.replace(':', '\u00B7')
                val exWeight = (item["weight"]?.dbl() ?: item["kg"]?.dbl() ?: item["weightKg"]?.dbl())
                    ?.takeIf { it.isFinite() }?.coerceIn(0.0, 1000.0) ?: 0.0
                val exRpe = item["rpe"]?.dbl()?.takeIf { it.isFinite() && it in 1.0..10.0 }
                val exWarmPrimitive = item["warmup"] as? JsonPrimitive
                val exWarmup = exWarmPrimitive?.booleanOrNull == true || exWarmPrimitive?.intOrNull == 1
                /** Exercise-level weight/RPE/warm-up fill in sets that do not carry their own values. */
                fun withExerciseDefaults(s: SetEntry): SetEntry = s.copy(
                    weight = if (s.weight > 0.0) s.weight else exWeight,
                    rpe = s.rpe ?: exRpe,
                    warmup = s.warmup || exWarmup
                )
                val sets = mutableListOf<SetEntry>()
                val setsEl = item["sets"] ?: item["reps"]?.takeIf { it is JsonArray || it is JsonPrimitive && it.contentOrNull?.contains('x') == true }
                val zeroCount = setsEl is JsonPrimitive && setsEl.intOrNull?.let { it <= 0 } == true
                when (setsEl) {
                    is JsonArray -> for (s in setsEl) {
                        when (s) {
                            is JsonPrimitive -> {
                                val text = s.contentOrNull.orEmpty()
                                val parsed = exercisesFromDescription("$safeName: $text").firstOrNull()?.sets.orEmpty()
                                if (parsed.isNotEmpty()) sets += parsed.map(::withExerciseDefaults)
                                else s.intOrNull?.takeIf { it in 1..1000 }?.let { r -> sets += withExerciseDefaults(SetEntry(0.0, r)) }
                            }
                            is JsonObject -> {
                                fun num(vararg keys: String): Double? {
                                    for (k in keys) s[k]?.dbl()?.takeIf { it.isFinite() }?.let { return it }
                                    return null
                                }
                                val reps = (num("reps", "r") ?: 0.0).roundToInt().coerceIn(0, 1000)
                                if (reps > 0) {
                                    val weight = (num("weight", "kg", "weightKg") ?: 0.0).coerceIn(0.0, 1000.0)
                                    val rpe = num("rpe")?.takeIf { it in 1.0..10.0 }
                                    val warmPrimitive = s["warmup"] as? JsonPrimitive
                                    val warmup = warmPrimitive?.booleanOrNull == true || warmPrimitive?.intOrNull == 1
                                    sets += withExerciseDefaults(SetEntry(weight, reps, rpe, warmup))
                                }
                            }
                            else -> {}
                        }
                    }
                    is JsonPrimitive -> {
                        val count = setsEl.intOrNull
                        val repsVal = item["reps"]?.dbl()?.takeIf { it.isFinite() }
                        if (count != null && repsVal != null) {
                            // Shorthand: {"name":"Bench","sets":4,"reps":8,"weight":80}. A count of 0 means no sets.
                            val reps = repsVal.roundToInt().coerceIn(0, 1000)
                            if (reps > 0 && count > 0) repeat(count.coerceIn(1, 50)) {
                                sets += withExerciseDefaults(SetEntry(exWeight, reps, exRpe, exWarmup))
                            }
                        } else {
                            exercisesFromDescription("$safeName: ${setsEl.contentOrNull.orEmpty()}").forEach { e ->
                                sets += e.sets.map(::withExerciseDefaults)
                            }
                        }
                    }
                    else -> {}
                }
                if (sets.isEmpty() && !zeroCount) {
                    // Shorthand without a set list: one set from reps + optional weight.
                    val repsVal = item["reps"]?.dbl()?.takeIf { it.isFinite() }
                    val reps = repsVal?.roundToInt()?.coerceIn(0, 1000) ?: 0
                    if (reps > 0) sets += withExerciseDefaults(SetEntry(exWeight, reps, exRpe, exWarmup))
                }
                if (sets.isNotEmpty()) out += WorkoutExercise(name, sets)
            }
            else -> {}
        }
    }
    return out.takeIf { it.isNotEmpty() }
}

private const val ALL_TAGS =
    "dish|item|food|edit_food|delete_food|set_targets|water|edit_water|delete_water|workout|edit_workout|delete_workout|" +
        "weight|edit_weight|delete_weight|set_goals|favorite|template|routine|meal_plan|shopping|reminder|fasting|measurement|" +
        "edit_measurement|delete_measurement|delete_report|log_template|log_shortcut|log_recipe|log_dish|recipe|shortcut|" +
        "training_flag|weekly_focus|minimum_day|profile|memory|data_check|app_settings"

/** App settings tag (theme, coach mode, answer style, autopilot, web lookup); handled in [applyActions]. */
private val appSettingsTag = Regex("<app_settings>(.*?)</app_settings>", RegexOption.DOT_MATCHES_ALL)

private val actionTagBlock = Regex(
    "<($ALL_TAGS)>(.*?)</\\1>",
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
        val normalized = AiActions.parseTagObject(body)?.let { canonicalJson(it).toString() } ?: body.trim()
        if (seen.add("$tag|$normalized")) m.value else ""
    }
}

/** Removes action tags (also an unfinished one at the end) so they never show up while streaming. */
fun Coach.stripTags(s: String): String =
    s.replace(
        Regex("<($ALL_TAGS|read)(\\s[^>]*)?>.*?(</\\1\\s*>|$)", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)),
        ""
    ).trimEnd()
