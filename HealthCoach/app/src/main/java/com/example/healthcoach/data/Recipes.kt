package com.example.healthcoach.data

import kotlinx.serialization.json.*
import kotlin.math.roundToInt

/** A saved recipe with servings, per-serving values and its original text (ingredients/steps). Stored in Tokens. */
data class SavedRecipe(
    val name: String, val servings: Int = 1,
    val kcal: Int = 0, val protein: Int = 0, val carbs: Int = 0, val fat: Int = 0, val fiber: Int = 0,
    val text: String = "", val createdTs: Long = 0L
) {
    /** Values for [portions] servings (0.5, 1, 2 ...). */
    fun scaled(portions: Double): SavedRecipe {
        fun s(v: Int) = (v * portions).roundToInt()
        return copy(kcal = s(kcal), protein = s(protein), carbs = s(carbs), fat = s(fat), fiber = s(fiber))
    }
}

fun recipesGet(json: String?): List<SavedRecipe> =
    runCatching {
        Json.parseToJsonElement(json ?: "[]").jsonArray.map { e ->
            val o = e.jsonObject
            SavedRecipe(
                name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                servings = o["servings"]?.jsonPrimitive?.intOrNull ?: 1,
                kcal = o["kcal"]?.jsonPrimitive?.intOrNull ?: 0,
                protein = o["protein"]?.jsonPrimitive?.intOrNull ?: 0,
                carbs = o["carbs"]?.jsonPrimitive?.intOrNull ?: 0,
                fat = o["fat"]?.jsonPrimitive?.intOrNull ?: 0,
                fiber = o["fiber"]?.jsonPrimitive?.intOrNull ?: 0,
                text = o["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                createdTs = o["createdTs"]?.jsonPrimitive?.longOrNull ?: 0L
            )
        }.filter { it.name.isNotBlank() }
    }.getOrDefault(emptyList())

fun recipesPut(list: List<SavedRecipe>): String = JsonArray(list.map { r ->
    buildJsonObject {
        put("name", r.name); put("servings", r.servings); put("kcal", r.kcal); put("protein", r.protein)
        put("carbs", r.carbs); put("fat", r.fat); put("fiber", r.fiber); put("text", r.text); put("createdTs", r.createdTs)
    }
}).toString()
