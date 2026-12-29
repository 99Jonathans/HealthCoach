package com.example.healthcoach.data

import kotlinx.serialization.json.*

/** A saved recipe with servings, per-serving values and its original text (ingredients/steps). Stored in Tokens. */
data class SavedRecipe(
    val name: String, val servings: Int = 1,
    val kcal: Double = 0.0, val protein: Double = 0.0, val carbs: Double = 0.0, val fat: Double = 0.0, val fiber: Double = 0.0,
    val text: String = "", val createdTs: Long = 0L, val sugar: Double = 0.0, val sodium: Double = 0.0
) {
    /** Values for [portions] servings (0.5, 1, 2 ...). */
    fun scaled(portions: Double): SavedRecipe {
        fun s(v: Double) = (v * portions).round1()
        return copy(kcal = s(kcal), protein = s(protein), carbs = s(carbs), fat = s(fat), fiber = s(fiber), sugar = s(sugar), sodium = s(sodium))
    }
}

fun recipesGet(json: String?): List<SavedRecipe> =
    runCatching {
        Json.parseToJsonElement(json ?: "[]").jsonArray.map { e ->
            val o = e.jsonObject
            SavedRecipe(
                name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                servings = o["servings"]?.jsonPrimitive?.intOrNull ?: 1,
                kcal = o["kcal"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                protein = o["protein"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                carbs = o["carbs"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                fat = o["fat"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                fiber = o["fiber"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                text = o["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                createdTs = o["createdTs"]?.jsonPrimitive?.longOrNull ?: 0L,
                sugar = o["sugar"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                sodium = o["sodium"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            )
        }.filter { it.name.isNotBlank() }
    }.getOrDefault(emptyList())

fun recipesPut(list: List<SavedRecipe>): String = JsonArray(list.map { r ->
    buildJsonObject {
        put("name", r.name); put("servings", r.servings); put("kcal", r.kcal); put("protein", r.protein)
        put("carbs", r.carbs); put("fat", r.fat); put("fiber", r.fiber); put("text", r.text); put("createdTs", r.createdTs)
        put("sugar", r.sugar); put("sodium", r.sodium)
    }
}).toString()
