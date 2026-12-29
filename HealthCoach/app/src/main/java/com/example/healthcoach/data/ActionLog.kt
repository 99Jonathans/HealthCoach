package com.example.healthcoach.data

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.LocalDate
import kotlin.math.roundToLong

/** One entry of the AI action audit log (newest last). [payload] holds the data needed to undo it. */
data class ActionRecord(
    val ts: Long, val kind: String, val summary: String, val payload: String = "", val undoable: Boolean = true,
    /** Chat message this record belongs to (0 = no receipt, e.g. background jobs or older records). */
    val messageId: Long = 0L
)

/**
 * Local audit trail of every mutation the AI executed. Stores the last [MAX] actions in the encrypted
 * token store and keeps the JSON needed to undo the newest one.
 */
object ActionLog {
    const val KEY = "ai_action_log"
    const val MAX = 30

    /** Writer seam for tests. Production writes to the encrypted token store. */
    internal var write: (Tokens, String) -> Unit = { t, v -> t.put(KEY, v) }
    internal fun resetHooks() { write = { t, v -> t.put(KEY, v) } }

    // Manual JSON (no serialization plugin needed): [{"ts":1,"kind":"...","summary":"...","payload":"{...}","undoable":true}]
    fun list(tokens: Tokens): List<ActionRecord> = runCatching {
        val arr = Json.parseToJsonElement(tokens.str(KEY) ?: "[]").jsonArray
        arr.mapNotNull { e ->
            val o = runCatching { e.jsonObject }.getOrNull() ?: return@mapNotNull null
            ActionRecord(
                ts = o["ts"]?.jsonPrimitive?.longOrNull ?: 0L,
                kind = o["kind"]?.jsonPrimitive?.content.orEmpty(),
                summary = o["summary"]?.jsonPrimitive?.content.orEmpty(),
                payload = o["payload"]?.jsonPrimitive?.content.orEmpty(),
                undoable = o["undoable"]?.jsonPrimitive?.booleanOrNull ?: true,
                messageId = o["messageId"]?.jsonPrimitive?.longOrNull ?: 0L
            )
        }
    }.getOrDefault(emptyList())

    private fun encode(list: List<ActionRecord>): String = buildJsonArray {
        list.forEach { r ->
            add(buildJsonObject {
                put("ts", r.ts); put("kind", r.kind); put("summary", r.summary)
                put("payload", r.payload); put("undoable", r.undoable); put("messageId", r.messageId)
            })
        }
    }.toString()

    /** Appends a record. Write errors are thrown to the caller so they are never lost silently. */
    fun add(tokens: Tokens, kind: String, summary: String, payload: JsonObject = JsonObject(emptyMap()), undoable: Boolean = true) {
        val rec = ActionRecord(System.currentTimeMillis(), kind, summary, payload.toString(), undoable)
        write(tokens, encode((list(tokens) + rec).takeLast(MAX)))
    }

    /**
     * Attaches the records added since [before] to the assistant message [messageId], so each chat answer
     * shows its own action receipt with an Undo button. Records that already existed keep their message id.
     */
    fun tagNewRecords(tokens: Tokens, before: List<ActionRecord>, messageId: Long) {
        if (messageId <= 0L) return
        fun sig(r: ActionRecord) = listOf(r.ts, r.kind, r.summary, r.payload, r.undoable).joinToString("\u0000")
        val counts = HashMap<String, Int>()
        before.forEach { counts.merge(sig(it), 1, Int::plus) }
        var changed = false
        val updated = list(tokens).map { r ->
            val s = sig(r)
            val left = counts[s] ?: 0
            if (left > 0) { counts[s] = left - 1; r }
            else if (r.messageId == 0L) { changed = true; r.copy(messageId = messageId) }
            else r
        }
        if (changed) write(tokens, encode(updated))
    }

    /** Removes the newest undoable record; newer non-undoable info entries are kept. */
    fun removeLastUndoable(tokens: Tokens) {
        val l = list(tokens).toMutableList()
        val idx = l.indexOfLast { it.undoable }
        if (idx >= 0) {
            l.removeAt(idx)
            tokens.put(KEY, encode(l))
        }
    }

    fun clear(tokens: Tokens) {
        tokens.put(KEY, "[]")
    }
}

/**
 * Reverses the newest undoable AI action. Returns a short localized confirmation, null when no undoable
 * record exists, or a localized failure text (record kept, data unchanged) when the payload is invalid
 * or the referenced rows no longer exist. All preconditions are checked before the first mutation.
 */
object ActionUndo {
    private val TARGET_KEYS = setOf("t_kcal", "t_protein", "t_carbs", "t_fat", "t_fiber", "t_sugar", "t_sodium")
    private val GOAL_KEYS = setOf("water_goal", "step_goal", "sleep_goal", "workout_goal", "weight_goal", "fast_goal", "height_cm")
    private val REMINDER_KEYS = setOf(
        "rem_meals", "rem_water", "rem_planned", "rem_workout", "rem_sleep", "rem_ws", "rem_we", "rem_pt", "rem_wt", "rem_et", "rem_st",
        "rem_pause_until", "rem_quiet_enabled", "rem_quiet_start", "rem_quiet_end", "rem_daily_cap"
    )
    private val TOKEN_UNDO_KEYS = setOf(
        "profile", "coach_facts", "recipes_json", "food_shortcuts", "training_flags",
        "weekly_focus_current", "weekly_focus_prev", "min_day_actions", "data_check_hidden",
        "theme_mode", "coach_mode", "autopilot", "web_lookup", "style_general", "style_nutrition", "style_training", "style_health",
        "diet_type", "diet_allergies", "diet_dislikes", "sex", "birth_year", "height_cm", "activity_level", "energy_goal"
    )
    /** Token keys stored as Long (all other undoable tokens are strings). */
    private val LONG_UNDO_KEYS: Set<String> = TARGET_KEYS + GOAL_KEYS + REMINDER_KEYS + setOf(
        "autopilot", "web_lookup", "app_lock", "birth_year", "height_cm", "activity_level", "energy_goal"
    )

    suspend fun undoLast(ctx: Context, tokens: Tokens): String? {
        val rec = ActionLog.list(tokens).lastOrNull { it.undoable } ?: return null
        return undoRecord(ctx, tokens, rec)
    }

    /**
     * Reverses the newest actions of one chat message (its action receipt), as long as no newer action came
     * after them. Stops at the first failure and returns the last localized confirmation (null if none).
     */
    suspend fun undoMessage(ctx: Context, tokens: Tokens, messageId: Long): String? {
        if (messageId <= 0L) return null
        var last: String? = null
        while (true) {
            val rec = ActionLog.list(tokens).lastOrNull { it.undoable } ?: break
            if (rec.messageId != messageId) break
            val res = undoRecord(ctx, tokens, rec) ?: break
            last = res
            // A failed undo keeps its record in the log: stop instead of looping forever.
            if (ActionLog.list(tokens).lastOrNull { it.undoable } == rec) break
        }
        return last
    }

    private suspend fun undoRecord(ctx: Context, tokens: Tokens, rec: ActionRecord): String? {
        val dao = AppDb.get(ctx).dao()
        val failed = ctx.getString(com.example.healthcoach.R.string.data_undo_failed)
        val p = runCatching { Json.parseToJsonElement(rec.payload).jsonObject }.getOrNull() ?: return failed

        fun objAt(o: JsonObject, k: String): JsonObject? = o[k] as? JsonObject
        fun longAt(o: JsonObject, k: String): Long? = (o[k] as? JsonPrimitive)?.longOrNull
        fun strAt(o: JsonObject, k: String): String? = (o[k] as? JsonPrimitive)?.contentOrNull
        fun boolAt(o: JsonObject, k: String): Boolean? = (o[k] as? JsonPrimitive)?.booleanOrNull
        fun idsAt(o: JsonObject, k: String): List<Long>? {
            val arr = o[k] as? JsonArray ?: return null
            val ids = arr.map { (it as? JsonPrimitive)?.longOrNull ?: return null }
            return ids.takeIf { it.isNotEmpty() && it.all { id -> id > 0 } }
        }
        fun validOld(allowed: Set<String>): List<Pair<String, Long>>? {
            val old = objAt(p, "old") ?: return null
            if (old.keys.any { it !in allowed }) return null
            return old.map { (k, v) -> k to ((v as? JsonPrimitive)?.longOrNull ?: return null) }
        }
        fun validFood(o: JsonObject?): Boolean = o != null && (longAt(o, "id") ?: 0L) > 0 &&
            !strAt(o, "date").isNullOrBlank() && !strAt(o, "text").isNullOrBlank()
        fun validWorkout(o: JsonObject?): Boolean = o != null && (longAt(o, "id") ?: 0L) > 0 &&
            (longAt(o, "startTs") ?: 0L) > 0 && !strAt(o, "date").isNullOrBlank() && !strAt(o, "name").isNullOrBlank()
        fun validIsoDate(s: String?): Boolean = s != null && runCatching { LocalDate.parse(s) }.isSuccess
        fun dblAt(o: JsonObject, k: String): Double? = (o[k] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
        fun validWater(o: JsonObject?): Boolean = o != null && (longAt(o, "id") ?: 0L) > 0 &&
            validIsoDate(strAt(o, "date")) && int(o, "amountMl") in 1..20000
        fun validBody(o: JsonObject?): Boolean = o != null && (longAt(o, "ts") ?: 0L) > 0 &&
            listOf(dblAt(o, "weightKg"), dblAt(o, "fatPct"), dblAt(o, "muscleKg")).any { it != null }
        fun fastFrom(o: JsonObject): Fast? {
            val id = longAt(o, "id") ?: return null
            val startTs = longAt(o, "startTs") ?: return null
            val goalMin = int(o, "goalMin")
            if (id <= 0 || startTs <= 0 || goalMin !in 600..1440) return null
            val endTs = if (boolAt(o, "endTsSet") == false) null else longAt(o, "endTs")?.takeIf { it > 0 }
            return Fast(id = id, startTs = startTs, endTs = endTs, goalMin = goalMin)
        }

        try {
            when (rec.kind) {
                "food_added" -> {
                    val ids = idsAt(p, "ids") ?: return failed
                    val foods = ids.map { dao.foodById(it) ?: return failed }
                    foods.forEach { Repo.deleteFood(ctx, it) }
                }
                "food_deleted" -> {
                    val o = objAt(p, "food")
                    if (!validFood(o)) return failed
                    val food = foodFrom(o!!)
                    // The last ingredient deletion removes the dish header; recreate it from the snapshot.
                    if (food.dishId > 0 && dao.dishById(food.dishId) == null) {
                        objAt(p, "dish")?.let { dishFrom(it) }?.let { d ->
                            if (d.id > 0 && validIsoDate(d.date) && d.name.isNotBlank()) dao.restoreDishes(listOf(d))
                        }
                    }
                    Repo.restoreFoodSnapshot(ctx, food)
                }
                "food_edited" -> {
                    val o = objAt(p, "old")
                    if (!validFood(o)) return failed
                    Repo.updateFood(ctx, foodFrom(o!!))
                }
                "water_added" -> {
                    val ids = idsAt(p, "ids") ?: return failed
                    val water = dao.allWater().associateBy { it.id }
                    val rows = ids.map { water[it] ?: return failed }
                    rows.forEach { w -> runCatching { HcExport.removeWater(ctx, w) }; dao.deleteWater(w.id) }
                }
                "workout_added" -> {
                    val id = longAt(p, "id") ?: return failed
                    val w = dao.workoutById(id)?.takeIf { id > 0 } ?: return failed
                    Repo.deleteWorkout(ctx, w)
                }
                "workout_deleted" -> {
                    val o = objAt(p, "old")
                    if (!validWorkout(o)) return failed
                    Repo.restoreWorkout(ctx, workoutFrom(o!!), setsFrom(o))
                }
                "workout_edited" -> {
                    val o = objAt(p, "old")
                    if (!validWorkout(o)) return failed
                    val sets = setsFrom(o!!)
                    Repo.updateWorkout(ctx, workoutFrom(o), if (sets.isEmpty()) null else exercisesFromRows(sets))
                }
                "weight_added" -> {
                    val ts = longAt(p, "ts") ?: return failed
                    if (ts <= 0 || dao.allBody().none { it.ts == ts }) return failed
                    dao.deleteBody(ts)
                }
                "targets", "goals", "reminder" -> {
                    val allowed = when (rec.kind) {
                        "targets" -> TARGET_KEYS
                        "goals" -> GOAL_KEYS
                        else -> REMINDER_KEYS
                    }
                    val old = validOld(allowed) ?: return failed
                    if (rec.kind == "reminder") {
                        REMINDER_KEYS.forEach { tokens.remove(it) }
                        old.forEach { (k, v) -> tokens.put(k, v) }
                        runCatching { com.example.healthcoach.notify.Reminders.reschedule(ctx) }
                    } else old.forEach { (k, v) -> tokens.put(k, v) }
                }
                "favorite_added" -> {
                    val id = longAt(p, "id") ?: return failed
                    if (id <= 0 || dao.allCustom().none { it.id == id }) return failed
                    dao.deleteCustom(id)
                }
                "favorite_deleted" -> {
                    val o = objAt(p, "item") ?: return failed
                    val id = longAt(o, "id") ?: return failed
                    if (id <= 0 || strAt(o, "name").isNullOrBlank()) return failed
                    dao.addCustom(
                        CustomFood(
                            id = id, name = strAt(o, "name").orEmpty(),
                            kcal = double(o, "kcal"), protein = double(o, "protein"), carbs = double(o, "carbs"), fat = double(o, "fat"),
                            fiber = double(o, "fiber"), favorite = boolAt(o, "favorite") ?: true
                        )
                    )
                }
                "template_added" -> {
                    val id = longAt(p, "id") ?: return failed
                    if (id <= 0 || dao.allTemplates().none { it.id == id }) return failed
                    dao.deleteTemplate(id)
                }
                "template_deleted" -> {
                    val o = objAt(p, "item") ?: return failed
                    val id = longAt(o, "id") ?: return failed
                    if (id <= 0 || strAt(o, "name").isNullOrBlank()) return failed
                    dao.addTemplate(
                        MealTemplate(
                            id = id, name = strAt(o, "name").orEmpty(),
                            meal = strAt(o, "meal").orEmpty(), items = strAt(o, "items").orEmpty()
                        )
                    )
                }
                "routine_added" -> {
                    val id = longAt(p, "id") ?: return failed
                    if (id <= 0 || dao.allRoutines().none { it.id == id }) return failed
                    dao.deleteRoutine(id)
                }
                "routine_deleted" -> {
                    val o = objAt(p, "item") ?: return failed
                    val id = longAt(o, "id") ?: return failed
                    if (id <= 0 || strAt(o, "name").isNullOrBlank()) return failed
                    dao.addRoutine(
                        Routine(
                            id = id, name = strAt(o, "name").orEmpty(),
                            createdTs = longAt(o, "createdTs") ?: 0L, items = strAt(o, "items").orEmpty()
                        )
                    )
                }
                "plan_added" -> {
                    val ids = idsAt(p, "ids") ?: return failed
                    val existing = dao.allPlan().map { it.id }.toSet()
                    if (ids.any { it !in existing }) return failed
                    ids.forEach { dao.deletePlan(it) }
                }
                "plan_deleted" -> {
                    val o = objAt(p, "item") ?: return failed
                    val id = longAt(o, "id") ?: return failed
                    val date = strAt(o, "date")
                    if (id <= 0 || !validIsoDate(date) || strAt(o, "name").isNullOrBlank()) return failed
                    dao.addPlan(
                        PlanEntry(
                            id = id, date = date.orEmpty(), meal = strAt(o, "meal").orEmpty(),
                            name = strAt(o, "name").orEmpty(),
                            servingsX100 = int(o, "servingsX100").takeIf { it > 0 } ?: 100,
                            kcal = double(o, "kcal"), protein = double(o, "protein"), carbs = double(o, "carbs"), fat = double(o, "fat"),
                            fiber = double(o, "fiber"), grams = int(o, "grams"),
                            recipe = strAt(o, "recipe").orEmpty(), ingredients = strAt(o, "ingredients").orEmpty()
                        )
                    )
                }
                "shopping_added" -> {
                    val ids = idsAt(p, "ids") ?: return failed
                    val existing = dao.allShopping().map { it.id }.toSet()
                    if (ids.any { it !in existing }) return failed
                    ids.forEach { dao.deleteShopping(it) }
                }
                "shopping_done" -> {
                    val id = longAt(p, "id") ?: return failed
                    val oldDone = boolAt(p, "old") ?: return failed
                    if (id <= 0 || dao.allShopping().none { it.id == id }) return failed
                    dao.setShoppingDone(id, oldDone)
                }
                "shopping_cleared" -> {
                    val arr = p["items"] as? JsonArray ?: return failed
                    if (arr.isEmpty()) return failed
                    val items = arr.map { e ->
                        val o = e as? JsonObject ?: return failed
                        val id = longAt(o, "id") ?: return failed
                        if (id <= 0 || strAt(o, "name").isNullOrBlank()) return failed
                        ShoppingItem(
                            id = id, name = strAt(o, "name").orEmpty(), amount = strAt(o, "amount").orEmpty(),
                            done = boolAt(o, "done") ?: false, createdTs = longAt(o, "createdTs") ?: 0L,
                            fromPlan = boolAt(o, "fromPlan") ?: false
                        )
                    }
                    dao.restoreShopping(items)
                }
                "measurement_added" -> {
                    val id = longAt(p, "id") ?: return failed
                    if (id <= 0 || dao.allMeasurements().none { it.id == id }) return failed
                    dao.deleteMeasurement(id)
                }
                "fast_started" -> {
                    val id = longAt(p, "id") ?: return failed
                    if (id <= 0 || dao.allFasts().none { it.id == id }) return failed
                    dao.deleteFast(id)
                    runCatching {
                        com.example.healthcoach.notify.FastReminder.cancel(ctx)
                        dao.activeFastNow()?.let { com.example.healthcoach.notify.FastReminder.schedule(ctx, it) }
                    }
                }
                "fast_ended" -> {
                    val o = objAt(p, "old") ?: return failed
                    val id = longAt(o, "id") ?: return failed
                    val startTs = longAt(o, "startTs") ?: return failed
                    val goalMin = int(o, "goalMin")
                    if (id <= 0 || startTs <= 0 || goalMin !in 600..1440) return failed
                    dao.restoreFasts(listOf(Fast(id = id, startTs = startTs, endTs = null, goalMin = goalMin)))
                    runCatching {
                        com.example.healthcoach.notify.FastReminder.cancel(ctx)
                        dao.activeFastNow()?.let { com.example.healthcoach.notify.FastReminder.schedule(ctx, it) }
                    }
                }
                "water_edited" -> {
                    val o = objAt(p, "old")
                    if (!validWater(o)) return failed
                    Repo.updateWater(ctx, waterFrom(o!!))
                }
                "water_deleted" -> {
                    val o = objAt(p, "water")
                    if (!validWater(o)) return failed
                    val w = waterFrom(o!!)
                    dao.restoreWater(listOf(w))
                    runCatching { HcExport.pushWater(ctx, dao, w.id, w) }
                }
                "weight_edited" -> {
                    val o = objAt(p, "old")
                    if (!validBody(o)) return failed
                    val old = bodyFrom(o!!)
                    val newTs = longAt(p, "newTs") ?: old.ts
                    if (newTs <= 0) return failed
                    if (newTs != old.ts) dao.deleteBody(newTs)
                    dao.upsertBody(listOf(old))
                }
                "weight_deleted" -> {
                    val o = objAt(p, "body")
                    if (!validBody(o)) return failed
                    dao.upsertBody(listOf(bodyFrom(o!!)))
                }
                "measurement_edited", "measurement_deleted" -> {
                    val o = objAt(p, if (rec.kind == "measurement_edited") "old" else "item")
                    if (o == null || (longAt(o, "id") ?: 0L) <= 0 || !validIsoDate(strAt(o, "date"))) return failed
                    dao.restoreMeasurements(listOf(measurementFrom(o)))
                }
                "report_deleted" -> {
                    val o = objAt(p, "item")
                    if (o == null || (longAt(o, "id") ?: 0L) <= 0 || strAt(o, "text").isNullOrBlank()) return failed
                    dao.restoreReports(listOf(reportFrom(o)))
                }
                "favorite_edited" -> {
                    val o = objAt(p, "old")
                    if (o == null || (longAt(o, "id") ?: 0L) <= 0 || strAt(o, "name").isNullOrBlank()) return failed
                    dao.restoreCustom(listOf(customFrom(o)))
                }
                "template_edited" -> {
                    val o = objAt(p, "old")
                    if (o == null || (longAt(o, "id") ?: 0L) <= 0 || strAt(o, "name").isNullOrBlank()) return failed
                    dao.restoreTemplates(listOf(MealTemplate(
                        id = longAt(o, "id")!!, name = strAt(o, "name").orEmpty(),
                        meal = strAt(o, "meal").orEmpty(), items = strAt(o, "items").orEmpty()
                    )))
                }
                "routine_edited" -> {
                    val o = objAt(p, "old")
                    val id = o?.let { longAt(it, "id") } ?: 0L
                    if (o == null || id <= 0 || strAt(o, "name").isNullOrBlank()) return failed
                    dao.restoreRoutines(listOf(Routine(
                        id = id, name = strAt(o, "name").orEmpty(),
                        createdTs = longAt(o, "createdTs") ?: 0L, items = strAt(o, "items").orEmpty()
                    )))
                }
                "plan_edited" -> {
                    val o = objAt(p, "old")
                    val id = o?.let { longAt(it, "id") } ?: 0L
                    if (o == null || id <= 0 || !validIsoDate(strAt(o, "date")) || strAt(o, "name").isNullOrBlank()) return failed
                    dao.restorePlan(listOf(planFrom(o)))
                }
                "shopping_edited", "shopping_deleted" -> {
                    val o = objAt(p, if (rec.kind == "shopping_edited") "old" else "item")
                    if (o == null || (longAt(o, "id") ?: 0L) <= 0 || strAt(o, "name").isNullOrBlank()) return failed
                    dao.restoreShopping(listOf(shoppingFrom(o)))
                }
                "fast_edited", "fast_deleted" -> {
                    val o = objAt(p, if (rec.kind == "fast_edited") "old" else "item") ?: return failed
                    val f = fastFrom(o) ?: return failed
                    dao.restoreFasts(listOf(f))
                    runCatching {
                        val active = dao.activeFastNow()
                        com.example.healthcoach.notify.FastReminder.cancel(ctx)
                        if (active != null) com.example.healthcoach.notify.FastReminder.schedule(ctx, active)
                    }
                }
                "tokens_restore" -> {
                    val vals = objAt(p, "values") ?: return failed
                    if (vals.isEmpty() || vals.keys.any { it !in TOKEN_UNDO_KEYS }) return failed
                    val entries = vals.map { (k, v) ->
                        val o = v as? JsonObject ?: return failed
                        val had = boolAt(o, "had") ?: return failed
                        val value = if (!had) "" else if (k in LONG_UNDO_KEYS) {
                            (longAt(o, "value") ?: return failed).toString()
                        } else (strAt(o, "value") ?: return failed)
                        Triple(k, had, value)
                    }
                    entries.forEach { (k, had, value) ->
                        if (!had) tokens.remove(k)
                        else if (k in LONG_UNDO_KEYS) tokens.put(k, value.toLongOrNull() ?: return failed)
                        else tokens.put(k, value)
                    }
                    if (entries.any { it.first == "autopilot" }) runCatching { com.example.healthcoach.notify.ProactiveNotify.schedule(ctx) }
                }
                else -> return failed
            }
        } catch (e: Exception) {
            return failed
        }
        ActionLog.removeLastUndoable(tokens)
        runCatching { Repo.refreshWidget(ctx) }
        return ctx.getString(com.example.healthcoach.R.string.data_undo_done, rec.summary)
    }

    private fun int(o: JsonObject, k: String): Int = o[k]?.jsonPrimitive?.content?.toDoubleOrNull()?.toInt() ?: 0
    /** Decimal variant for nutrition values (one decimal place), tolerant of old integer snapshots. */
    private fun double(o: JsonObject, k: String): Double = o[k]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
    private fun long(o: JsonObject, k: String): Long = o[k]?.jsonPrimitive?.longOrNull ?: 0L
    private fun str(o: JsonObject, k: String): String = o[k]?.jsonPrimitive?.content.orEmpty()

    /** Snapshot builders used by the action handlers. */
    fun foodJson(f: Food): JsonObject = buildJsonObject {
        put("id", f.id); put("date", f.date); put("text", f.text); put("kcal", f.kcal); put("protein", f.protein)
        put("carbs", f.carbs); put("fat", f.fat); put("meal", f.meal); put("fiber", f.fiber); put("sugar", f.sugar)
        put("sodium", f.sodium); put("grams", f.grams); put("planned", f.planned); put("dishId", f.dishId)
        put("hcId", f.hcId ?: "")
    }
    private fun foodFrom(o: JsonObject): Food = Food(
        id = long(o, "id"), date = str(o, "date"), text = str(o, "text"), kcal = double(o, "kcal"), protein = double(o, "protein"),
        carbs = double(o, "carbs"), fat = double(o, "fat"), meal = str(o, "meal").ifBlank { "snack" }, fiber = double(o, "fiber"),
        sugar = double(o, "sugar"), sodium = double(o, "sodium"), grams = int(o, "grams"),
        planned = o["planned"]?.jsonPrimitive?.booleanOrNull ?: false, hcId = str(o, "hcId").ifBlank { null },
        dishId = long(o, "dishId").coerceAtLeast(0)
    )
    private fun dishFrom(o: JsonObject): Dish? {
        val id = long(o, "id")
        if (id <= 0) return null
        return Dish(
            id = id, date = str(o, "date"), meal = str(o, "meal").ifBlank { "snack" },
            name = str(o, "name"), grams = int(o, "grams"), createdTs = long(o, "createdTs"), recipe = str(o, "recipe")
        )
    }
    fun workoutJson(w: Workout, sets: List<WorkoutSet> = emptyList()): JsonObject = buildJsonObject {
        put("id", w.id); put("date", w.date); put("startTs", w.startTs); put("name", w.name); put("type", w.type)
        put("durationMin", w.durationMin); put("distanceKm", w.distanceKm); put("kcal", w.kcal); put("avgHr", w.avgHr)
        put("description", w.description); put("source", w.source); put("hcId", w.hcId ?: "")
        if (sets.isNotEmpty()) put("sets", buildJsonArray {
            sets.forEach { s ->
                add(buildJsonObject {
                    put("workoutId", s.workoutId); put("exercise", s.exercise); put("exerciseIndex", s.exerciseIndex)
                    put("setIndex", s.setIndex); put("weightKg", s.weightKg); put("reps", s.reps)
                    put("rpe", s.rpe); put("warmup", s.warmup)
                })
            }
        })
    }
    private fun setsFrom(o: JsonObject): List<WorkoutSet> =
        o["sets"]?.jsonArray?.mapNotNull { e ->
            val s = runCatching { e.jsonObject }.getOrNull() ?: return@mapNotNull null
            val exercise = str(s, "exercise")
            if (exercise.isBlank()) null else WorkoutSet(
                id = long(s, "id"), workoutId = long(s, "workoutId"), exercise = exercise,
                exerciseIndex = int(s, "exerciseIndex"), setIndex = int(s, "setIndex"),
                weightKg = s["weightKg"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0,
                reps = int(s, "reps"),
                rpe = s["rpe"]?.jsonPrimitive?.content?.toDoubleOrNull()?.takeIf { it in 0.0..10.0 },
                warmup = s["warmup"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
            )
        } ?: emptyList()
    private fun workoutFrom(o: JsonObject): Workout = Workout(
        id = long(o, "id"), date = str(o, "date"), startTs = long(o, "startTs"), name = str(o, "name"),
        type = str(o, "type").ifBlank { "Workout" }, durationMin = int(o, "durationMin"),
        distanceKm = o["distanceKm"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0,
        kcal = o["kcal"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0,
        avgHr = o["avgHr"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0,
        description = str(o, "description"), source = str(o, "source").ifBlank { "manual" },
        hcId = str(o, "hcId").ifBlank { null }
    )
    fun idsJson(ids: List<Long>): JsonObject = buildJsonObject { put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }) }
    fun kg10(kg: Double): Long = (kg * 10).roundToLong()

    fun waterJson(w: WaterEntry): JsonObject = buildJsonObject {
        put("id", w.id); put("date", w.date); put("amountMl", w.amountMl); put("ts", w.ts)
        w.hcId?.let { put("hcId", it) }
    }
    private fun waterFrom(o: JsonObject): WaterEntry = WaterEntry(
        id = long(o, "id"), date = str(o, "date"), amountMl = int(o, "amountMl"), ts = long(o, "ts"),
        hcId = str(o, "hcId").ifBlank { null }
    )
    fun bodyJson(b: Body): JsonObject = buildJsonObject {
        put("ts", b.ts); b.weightKg?.let { put("weightKg", it) }; b.fatPct?.let { put("fatPct", it) }
        b.muscleKg?.let { put("muscleKg", it) }; put("source", b.source)
    }
    private fun bodyFrom(o: JsonObject): Body = Body(
        ts = long(o, "ts"), weightKg = (o["weightKg"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull(),
        fatPct = (o["fatPct"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull(),
        muscleKg = (o["muscleKg"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull(),
        source = str(o, "source").ifBlank { "manual" }
    )
    fun measurementJson(m: Measurement): JsonObject = buildJsonObject {
        put("id", m.id); put("date", m.date); put("ts", m.ts); put("waistCm", m.waistCm); put("hipCm", m.hipCm)
        put("chestCm", m.chestCm); put("neckCm", m.neckCm); put("armCm", m.armCm)
    }
    private fun measurementFrom(o: JsonObject): Measurement = Measurement(
        id = long(o, "id"), date = str(o, "date"), ts = long(o, "ts"),
        waistCm = (o["waistCm"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: 0.0,
        hipCm = (o["hipCm"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: 0.0,
        chestCm = (o["chestCm"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: 0.0,
        neckCm = (o["neckCm"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: 0.0,
        armCm = (o["armCm"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: 0.0
    )
    fun reportJson(r: Report): JsonObject = buildJsonObject {
        put("id", r.id); put("weekStart", r.weekStart); put("createdTs", r.createdTs); put("text", r.text); put("kind", r.kind)
    }
    private fun reportFrom(o: JsonObject): Report = Report(
        id = long(o, "id"), weekStart = str(o, "weekStart"), createdTs = long(o, "createdTs"),
        text = str(o, "text"), kind = str(o, "kind").ifBlank { "weekly" }
    )
    fun customJson(c: CustomFood): JsonObject = buildJsonObject {
        put("id", c.id); put("name", c.name); put("kcal", c.kcal); put("protein", c.protein)
        put("carbs", c.carbs); put("fat", c.fat); put("fiber", c.fiber); put("favorite", c.favorite)
        put("sugar", c.sugar); put("sodium", c.sodium)
    }
    private fun customFrom(o: JsonObject): CustomFood = CustomFood(
        id = long(o, "id"), name = str(o, "name"), kcal = double(o, "kcal"), protein = double(o, "protein"),
        carbs = double(o, "carbs"), fat = double(o, "fat"), fiber = double(o, "fiber"),
        favorite = o["favorite"]?.jsonPrimitive?.booleanOrNull ?: true,
        sugar = double(o, "sugar"), sodium = double(o, "sodium")
    )
    fun shoppingJson(s: ShoppingItem): JsonObject = buildJsonObject {
        put("id", s.id); put("name", s.name); put("amount", s.amount); put("done", s.done)
        put("createdTs", s.createdTs); put("fromPlan", s.fromPlan)
    }
    private fun shoppingFrom(o: JsonObject): ShoppingItem = ShoppingItem(
        id = long(o, "id"), name = str(o, "name"), amount = str(o, "amount"),
        done = o["done"]?.jsonPrimitive?.booleanOrNull ?: false, createdTs = long(o, "createdTs"),
        fromPlan = o["fromPlan"]?.jsonPrimitive?.booleanOrNull ?: false
    )
    fun planJson(p: PlanEntry): JsonObject = buildJsonObject {
        put("id", p.id); put("date", p.date); put("meal", p.meal); put("name", p.name)
        put("servingsX100", p.servingsX100); put("kcal", p.kcal); put("protein", p.protein)
        put("carbs", p.carbs); put("fat", p.fat); put("fiber", p.fiber); put("grams", p.grams)
        put("sugar", p.sugar); put("sodium", p.sodium)
        put("recipe", p.recipe); put("ingredients", p.ingredients)
    }
    private fun planFrom(o: JsonObject): PlanEntry = PlanEntry(
        id = long(o, "id"), date = str(o, "date"), meal = str(o, "meal"), name = str(o, "name"),
        servingsX100 = int(o, "servingsX100").takeIf { it > 0 } ?: 100,
        kcal = double(o, "kcal"), protein = double(o, "protein"), carbs = double(o, "carbs"), fat = double(o, "fat"),
        fiber = double(o, "fiber"), grams = int(o, "grams"), recipe = str(o, "recipe"), ingredients = str(o, "ingredients"),
        sugar = double(o, "sugar"), sodium = double(o, "sodium")
    )

    /** Snapshot of token keys before an AI edit; restores exact presence (set/unset) and value on undo. */
    fun tokensJson(tokens: Tokens, keys: List<String>): JsonObject = buildJsonObject {
        put("values", buildJsonObject {
            keys.forEach { k ->
                put(k, buildJsonObject {
                    put("had", tokens.has(k))
                    if (k in LONG_UNDO_KEYS) {
                        if (tokens.has(k)) put("value", tokens.long(k))
                    } else tokens.str(k)?.let { v -> put("value", v) }
                })
            }
        })
    }
}
