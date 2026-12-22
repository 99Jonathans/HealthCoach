package com.example.healthcoach.data

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToLong

/** One entry of the AI action audit log (newest last). [payload] holds the data needed to undo it. */
data class ActionRecord(
    val ts: Long, val kind: String, val summary: String, val payload: String = "", val undoable: Boolean = true
)

/**
 * Local audit trail of every mutation the AI executed. Stores the last [MAX] actions in the encrypted
 * token store and keeps the JSON needed to undo the newest one.
 */
object ActionLog {
    const val KEY = "ai_action_log"
    const val MAX = 30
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
                undoable = o["undoable"]?.jsonPrimitive?.booleanOrNull ?: true
            )
        }
    }.getOrDefault(emptyList())

    private fun encode(list: List<ActionRecord>): String = buildJsonArray {
        list.forEach { r ->
            add(buildJsonObject {
                put("ts", r.ts); put("kind", r.kind); put("summary", r.summary)
                put("payload", r.payload); put("undoable", r.undoable)
            })
        }
    }.toString()

    fun add(tokens: Tokens, kind: String, summary: String, payload: JsonObject = JsonObject(emptyMap()), undoable: Boolean = true) {
        val rec = ActionRecord(System.currentTimeMillis(), kind, summary, payload.toString(), undoable)
        tokens.put(KEY, encode((list(tokens) + rec).takeLast(MAX)))
    }

    fun removeLast(tokens: Tokens) {
        tokens.put(KEY, encode(list(tokens).dropLast(1)))
    }

    fun clear(tokens: Tokens) {
        tokens.put(KEY, "[]")
    }
}

/** Reverses the newest undoable AI action. Returns a short localized confirmation or null when nothing was undone. */
object ActionUndo {
    suspend fun undoLast(ctx: Context, tokens: Tokens): String? {
        val dao = AppDb.get(ctx).dao()
        val rec = ActionLog.list(tokens).lastOrNull { it.undoable } ?: return null
        val p = runCatching { Json.parseToJsonElement(rec.payload).jsonObject }.getOrDefault(JsonObject(emptyMap()))
        try {
            when (rec.kind) {
                "food_added" -> p["ids"]?.jsonArray?.forEach { id ->
                    val f = dao.foodById(id.jsonPrimitive.longOrNull ?: 0L)
                    if (f != null) Repo.deleteFood(ctx, f)
                }
                "food_deleted" -> p["food"]?.jsonObject?.let { o -> dao.addFood(foodFrom(o)) }
                "food_edited" -> p["old"]?.jsonObject?.let { o -> Repo.updateFood(ctx, foodFrom(o)) }
                "water_added" -> p["ids"]?.jsonArray?.forEach { id ->
                    val wid = id.jsonPrimitive.longOrNull ?: return@forEach
                    val w = dao.allWater().firstOrNull { it.id == wid }
                    if (w != null) { runCatching { HcExport.removeWater(ctx, w) }; dao.deleteWater(wid) }
                }
                "workout_added" -> p["id"]?.jsonPrimitive?.longOrNull?.let { dao.deleteWorkout(it) }
                "workout_deleted", "workout_edited" -> p["old"]?.jsonObject?.let { o ->
                    dao.upsertWorkouts(listOf(workoutFrom(o)))
                }
                "weight_added" -> p["ts"]?.jsonPrimitive?.longOrNull?.let { dao.deleteBody(it) }
                "targets", "goals", "reminder" -> p["old"]?.jsonObject?.forEach { (k, v) ->
                    val lv = v.jsonPrimitive.longOrNull
                    if (lv != null) tokens.put(k, lv) else tokens.put(k, v.jsonPrimitive.content)
                }.also {
                    if (rec.kind == "reminder") runCatching {
                        com.example.healthcoach.notify.Reminders.reschedule(ctx)
                    }
                }
                "favorite_added" -> p["id"]?.jsonPrimitive?.longOrNull?.let { dao.deleteCustom(it) }
                "favorite_deleted" -> p["item"]?.jsonObject?.let { o ->
                    dao.addCustom(
                        CustomFood(
                            id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L, name = o["name"]?.jsonPrimitive?.content.orEmpty(),
                            kcal = int(o, "kcal"), protein = int(o, "protein"), carbs = int(o, "carbs"), fat = int(o, "fat"),
                            fiber = int(o, "fiber"), favorite = o["favorite"]?.jsonPrimitive?.booleanOrNull ?: true
                        )
                    )
                }
                "template_added" -> p["id"]?.jsonPrimitive?.longOrNull?.let { dao.deleteTemplate(it) }
                "template_deleted" -> p["item"]?.jsonObject?.let { o ->
                    dao.addTemplate(
                        MealTemplate(
                            id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L, name = o["name"]?.jsonPrimitive?.content.orEmpty(),
                            meal = o["meal"]?.jsonPrimitive?.content.orEmpty(), items = o["items"]?.jsonPrimitive?.content.orEmpty()
                        )
                    )
                }
                "routine_added" -> p["id"]?.jsonPrimitive?.longOrNull?.let { dao.deleteRoutine(it) }
                "routine_deleted" -> p["item"]?.jsonObject?.let { o ->
                    dao.addRoutine(
                        Routine(
                            id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L, name = o["name"]?.jsonPrimitive?.content.orEmpty(),
                            createdTs = o["createdTs"]?.jsonPrimitive?.longOrNull ?: 0L, items = o["items"]?.jsonPrimitive?.content.orEmpty()
                        )
                    )
                }
                "plan_added" -> p["ids"]?.jsonArray?.forEach { id -> id.jsonPrimitive.longOrNull?.let { dao.deletePlan(it) } }
                "plan_deleted" -> p["item"]?.jsonObject?.let { o ->
                    dao.addPlan(
                        PlanEntry(
                            id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L, date = o["date"]?.jsonPrimitive?.content.orEmpty(),
                            meal = o["meal"]?.jsonPrimitive?.content.orEmpty(), name = o["name"]?.jsonPrimitive?.content.orEmpty(),
                            servingsX100 = int(o, "servingsX100").takeIf { it > 0 } ?: 100,
                            kcal = int(o, "kcal"), protein = int(o, "protein"), carbs = int(o, "carbs"), fat = int(o, "fat"),
                            fiber = int(o, "fiber"), grams = int(o, "grams"),
                            recipe = o["recipe"]?.jsonPrimitive?.content.orEmpty(),
                            ingredients = o["ingredients"]?.jsonPrimitive?.content.orEmpty()
                        )
                    )
                }
                "shopping_added" -> p["ids"]?.jsonArray?.forEach { id -> id.jsonPrimitive.longOrNull?.let { dao.deleteShopping(it) } }
                "shopping_done" -> p["id"]?.jsonPrimitive?.longOrNull?.let { dao.setShoppingDone(it, p["old"]?.jsonPrimitive?.booleanOrNull ?: false) }
                "shopping_cleared" -> p["items"]?.jsonArray?.let { arr ->
                    dao.restoreShopping(arr.map { e ->
                        val o = e.jsonObject
                        ShoppingItem(
                            id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L, name = o["name"]?.jsonPrimitive?.content.orEmpty(),
                            amount = o["amount"]?.jsonPrimitive?.content.orEmpty(), done = o["done"]?.jsonPrimitive?.booleanOrNull ?: false,
                            createdTs = o["createdTs"]?.jsonPrimitive?.longOrNull ?: 0L, fromPlan = o["fromPlan"]?.jsonPrimitive?.booleanOrNull ?: false
                        )
                    })
                }
                "measurement_added" -> p["id"]?.jsonPrimitive?.longOrNull?.let { dao.deleteMeasurement(it) }
                "fast_started" -> p["id"]?.jsonPrimitive?.longOrNull?.let { dao.deleteFast(it) }
                "fast_ended" -> p["old"]?.jsonObject?.let { o ->
                    dao.restoreFasts(
                        listOf(
                            Fast(
                                id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                                startTs = o["startTs"]?.jsonPrimitive?.longOrNull ?: 0L,
                                endTs = o["endTs"]?.jsonPrimitive?.longOrNull, goalMin = int(o, "goalMin").takeIf { it > 0 } ?: 960
                            )
                        )
                    )
                }
                else -> return null
            }
        } catch (e: Exception) {
            return null
        }
        ActionLog.removeLast(tokens)
        runCatching { Repo.refreshWidget(ctx) }
        return ctx.getString(com.example.healthcoach.R.string.data_undo_done, rec.summary)
    }

    private fun int(o: JsonObject, k: String): Int = o[k]?.jsonPrimitive?.content?.toDoubleOrNull()?.toInt() ?: 0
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
        id = long(o, "id"), date = str(o, "date"), text = str(o, "text"), kcal = int(o, "kcal"), protein = int(o, "protein"),
        carbs = int(o, "carbs"), fat = int(o, "fat"), meal = str(o, "meal").ifBlank { "snack" }, fiber = int(o, "fiber"),
        sugar = int(o, "sugar"), sodium = int(o, "sodium"), grams = int(o, "grams"),
        planned = o["planned"]?.jsonPrimitive?.booleanOrNull ?: false, hcId = str(o, "hcId").ifBlank { null }
    )
    fun workoutJson(w: Workout): JsonObject = buildJsonObject {
        put("id", w.id); put("date", w.date); put("startTs", w.startTs); put("name", w.name); put("type", w.type)
        put("durationMin", w.durationMin); put("distanceKm", w.distanceKm); put("kcal", w.kcal); put("avgHr", w.avgHr)
        put("description", w.description); put("source", w.source)
    }
    private fun workoutFrom(o: JsonObject): Workout = Workout(
        id = long(o, "id"), date = str(o, "date"), startTs = long(o, "startTs"), name = str(o, "name"),
        type = str(o, "type").ifBlank { "Workout" }, durationMin = int(o, "durationMin"),
        distanceKm = o["distanceKm"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0,
        kcal = o["kcal"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0,
        avgHr = o["avgHr"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0,
        description = str(o, "description"), source = str(o, "source").ifBlank { "manual" }
    )
    fun idsJson(ids: List<Long>): JsonObject = buildJsonObject { put("ids", buildJsonArray { ids.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }) }
    fun kg10(kg: Double): Long = (kg * 10).roundToLong()
}
