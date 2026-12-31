package com.example.healthcoach.data

import kotlinx.serialization.json.*
import kotlin.math.roundToInt

/**
 * Durable queue for food items the AI looked up but could not show in a confirmation card right away
 * (for example background input while the app UI is not attached). Items are never written to the diary
 * from here: the confirmation card loads them on the next app start and saves them only after the user
 * confirms. The queue lives in the encrypted token store and is cleared on confirm, dismiss, restore and wipe.
 */
object PendingFoodStore {
    const val KEY = "pending_food_items"
    const val MAX = 50

    fun load(tokens: Tokens): List<FoodMatch> = runCatching {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyList()
        Json.parseToJsonElement(raw).jsonArray.mapNotNull { e ->
            runCatching { matchFrom(e.jsonObject) }.getOrNull()
        }
    }.getOrDefault(emptyList())

    fun save(tokens: Tokens, items: List<FoodMatch>) {
        if (items.isEmpty()) {
            clear(tokens)
            return
        }
        tokens.put(KEY, buildJsonArray { items.takeLast(MAX).forEach { add(matchJson(it)) } }.toString())
    }

    fun append(tokens: Tokens, items: List<FoodMatch>) {
        if (items.isNotEmpty()) save(tokens, load(tokens) + items)
    }

    fun clear(tokens: Tokens) {
        tokens.put(KEY, "[]")
    }

    private fun JsonObject.s(k: String): String = this[k]?.jsonPrimitive?.contentOrNull.orEmpty()
    private fun JsonObject.d(k: String): Double = this[k]?.jsonPrimitive?.doubleOrNull ?: 0.0
    private fun JsonObject.i(k: String): Int = d(k).roundToInt()
    private fun JsonObject.b(k: String): Boolean = this[k]?.jsonPrimitive?.booleanOrNull ?: false

    private fun per100Json(p: Per100Estimate) = buildJsonObject {
        put("kcal", p.kcal); put("protein", p.protein); put("carbs", p.carbs); put("fat", p.fat)
        put("fiber", p.fiber); put("sugar", p.sugar); put("sodium", p.sodium)
    }

    private fun per100From(o: JsonObject?) = o?.let {
        Per100Estimate(it.d("kcal"), it.d("protein"), it.d("carbs"), it.d("fat"), it.d("fiber"), it.d("sugar"), it.d("sodium"))
    }

    private fun queryJson(q: LookupQuery) = buildJsonObject {
        put("desc", q.desc); put("brand", q.brand); put("store", q.store); put("grams", q.grams)
        put("estKcal", q.estKcal); put("estProtein", q.estProtein); put("estCarbs", q.estCarbs); put("estFat", q.estFat)
        q.estPer100?.let { put("estPer100", per100Json(it)) }
    }

    private fun queryFrom(o: JsonObject) = LookupQuery(
        desc = o.s("desc"), brand = o.s("brand"), store = o.s("store"), grams = o.i("grams"),
        estKcal = o.d("estKcal"), estProtein = o.d("estProtein"), estCarbs = o.d("estCarbs"), estFat = o.d("estFat"),
        estPer100 = per100From(o["estPer100"] as? JsonObject)
    )

    private fun candidateJson(c: LookupCandidate) = buildJsonObject {
        put("name", c.name); put("brand", c.brand); put("store", c.store)
        put("source", c.source); put("sourceLabel", c.sourceLabel)
        put("kcal100", c.kcal100); put("protein100", c.protein100); put("carbs100", c.carbs100); put("fat100", c.fat100)
        put("fiber100", c.fiber100); put("sugar100", c.sugar100); put("sodium100", c.sodium100)
        put("servingG", c.servingG); put("score", c.score); put("detail", c.detail)
    }

    private fun candidateFrom(o: JsonObject) = LookupCandidate(
        name = o.s("name"), brand = o.s("brand"), store = o.s("store"), source = o.s("source"), sourceLabel = o.s("sourceLabel"),
        kcal100 = o.d("kcal100"), protein100 = o.d("protein100"), carbs100 = o.d("carbs100"), fat100 = o.d("fat100"),
        fiber100 = o.d("fiber100"), sugar100 = o.d("sugar100"), sodium100 = o.d("sodium100"),
        servingG = o.i("servingG"), score = o.d("score"), detail = o.s("detail")
    )

    private fun matchJson(m: FoodMatch) = buildJsonObject {
        put("query", queryJson(m.query)); put("date", m.date); put("meal", m.meal); put("planned", m.planned)
        put("chosen", candidateJson(m.chosen))
        put("alternatives", buildJsonArray { m.alternatives.forEach { add(candidateJson(it)) } })
        put("grams", m.grams); put("kcal", m.kcal); put("protein", m.protein); put("carbs", m.carbs); put("fat", m.fat)
        put("fiber", m.fiber); put("sugar", m.sugar); put("sodium", m.sodium)
        put("dishName", m.dishName); put("dishKey", m.dishKey)
        put("aiNote", m.aiNote); put("aiCorrected", m.aiCorrected)
    }

    private fun matchFrom(o: JsonObject): FoodMatch {
        val chosenObj = o["chosen"] as? JsonObject ?: error("missing chosen candidate")
        val alternatives = (o["alternatives"] as? JsonArray)?.mapNotNull { e ->
            (e as? JsonObject)?.let { runCatching { candidateFrom(it) }.getOrNull() }
        }.orEmpty()
        return FoodMatch(
            query = queryFrom(o["query"] as? JsonObject ?: JsonObject(emptyMap())),
            date = o.s("date"), meal = o.s("meal"), planned = o.b("planned"),
            chosen = candidateFrom(chosenObj), alternatives = alternatives,
            grams = o.i("grams"), kcal = o.d("kcal"), protein = o.d("protein"), carbs = o.d("carbs"), fat = o.d("fat"),
            fiber = o.d("fiber"), sugar = o.d("sugar"), sodium = o.d("sodium"),
            dishName = o.s("dishName"), dishKey = o.s("dishKey"),
            aiNote = o.s("aiNote"), aiCorrected = o.b("aiCorrected")
        )
    }
}
