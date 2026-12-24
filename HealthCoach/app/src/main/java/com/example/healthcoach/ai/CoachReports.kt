package com.example.healthcoach.ai

import com.example.healthcoach.R
import com.example.healthcoach.data.*
import kotlinx.serialization.json.*
import kotlin.math.roundToInt

/** Short "daily briefing" for the Today tab. Not stored in any chat thread. */
suspend fun Coach.briefing(): String {
    check(cfg().apiKey.isNotBlank()) { "No AI_API_KEY set in local.properties" }
    val payload = buildJsonObject {
        put("model", cfg().model)
        put("temperature", 0.5)
        put("max_tokens", 220)
        put("messages", buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", buildSystemPrompt("general", null, actions = false)) })
            add(buildJsonObject {
                put("role", "user")
                put(
                    "content",
                    "Give me my daily briefing in at most 80 words in the app language from the LANGUAGE rule, exactly 3 short lines starting with " +
                        "\"Recovery:\", \"Training:\" and \"Nutrition:\". Base it on last night's sleep, heart rate, my recent " +
                        "workouts and what I have eaten so far today versus my targets. Do not use any action tags."
                )
            })
        })
    }
    return sanitizeReport(completion(payload, Coach.TIMEOUT_QUICK_MS))
}

/** Structured monthly report over the last 30 days (plus the 30 days before for comparisons). */
suspend fun Coach.monthlyReport(): String {
    check(cfg().apiKey.isNotBlank()) { "No AI_API_KEY set in local.properties" }
    val payload = buildJsonObject {
        put("model", cfg().model)
        put("temperature", 0.4)
        put("max_tokens", 2200)
        put("messages", buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", buildSystemPrompt("general", null, actions = false, dataDays = 60, bodyDays = 90)) })
            add(buildJsonObject {
                put("role", "user")
                put(
                    "content",
                    "Write my monthly report for the last 30 days (today included) in the app language from the LANGUAGE rule. These sections separated by a blank line: " +
                        "Overview, Sleep, Training, Nutrition & water, Trends, Goals for next month. The data covers the last 60 days (body data " +
                        "up to 90 days): use the CURRENT PERIOD (last 30 days) for the report and compare every trend and change with the PREVIOUS PERIOD (the 30 days " +
                        "before) from PERIOD COMPARISON. Use real numbers from the data. Under \"Goals for next month\" list exactly 3 numbered, " +
                        "measurable actions. Say what data is missing instead of guessing. Do not use any action tags."
                )
            })
        })
    }
    return sanitizeReport(completion(payload, Coach.TIMEOUT_REPORT_MS))
}

/** Structured report over the last 7 days (plus the 7 days before for comparisons). Not stored in a chat thread. */
suspend fun Coach.weeklyReport(): String {
    check(cfg().apiKey.isNotBlank()) { "No AI_API_KEY set in local.properties" }
    val payload = buildJsonObject {
        put("model", cfg().model)
        put("temperature", 0.4)
        put("max_tokens", 1400)
        put("messages", buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", buildSystemPrompt("general", null, actions = false, dataDays = 14)) })
            add(buildJsonObject {
                put("role", "user")
                put(
                    "content",
                    "Write my weekly report for the last 7 days (today included) in the app language from the LANGUAGE rule. These sections separated by a blank line: " +
                        "Overview, Sleep, Training, Nutrition & water, Achievements, Goals for next week. Use real numbers and compare " +
                        "with the previous week where data exists. Under \"Goals for next week\" list exactly 3 numbered, measurable " +
                        "actions. Say what data is missing instead of guessing. Do not use any action tags."
                )
            })
        })
    }
    return sanitizeReport(completion(payload, Coach.TIMEOUT_REPORT_MS))
}

/** First JSON object inside a model answer (tolerates text or code fences around it). */
private fun Coach.firstJsonObject(raw: String): JsonObject? {
    val start = raw.indexOf('{')
    val end = raw.lastIndexOf('}')
    if (start < 0 || end <= start) return null
    return runCatching { Json.parseToJsonElement(raw.substring(start, end + 1)).jsonObject }.getOrNull()
}

/**
 * Reads a photo of a nutrition label and returns per-100 g values (plus serving size if visible).
 * Tolerant to field name variants the model may use (carbohydrates, fat_g, serving, ...).
 */
suspend fun Coach.readLabel(imagePath: String): Product {
    check(cfg().apiKey.isNotBlank()) { "No AI_API_KEY set in local.properties" }
    val image = ImageUtil.fileBase64(imagePath) ?: error("Could not read the photo")
    val payload = buildJsonObject {
        put("model", cfg().model)
        put("temperature", 0.0)
        put("max_tokens", 350)
        put("messages", buildJsonArray {
            add(buildJsonObject {
                put("role", "system")
                put(
                    "content",
                    "You read nutrition tables on food packages. Reply with ONLY one JSON object and nothing else. " +
                        "Fields: name (product name, short), kcal, protein, carbs, fat, fiber, sugar (all in grams per 100 g), " +
                        "sodium (mg per 100 g), serving (typical serving size in grams, 0 if unknown). " +
                        "Read the reference amount printed on the package carefully (per 100 g, per 100 ml or per serving). " +
                        "All nutrients are PER 100 g (drinks per 100 ml), even if the table shows another reference amount - convert it using the serving size. " +
                        "Never guess unreadable numbers; use 0 if a value is missing. " +
                        "Check that kcal matches 4 x protein + 4 x carbs + 9 x fat (±20%). " +
                        "Use numbers only. If sodium is given as salt, convert: sodium mg = salt g x 400. Missing values are 0."
                )
            })
            add(buildJsonObject {
                put("role", "user")
                put("content", buildJsonArray {
                    add(buildJsonObject { put("type", "text"); put("text", "Read this nutrition label and return the JSON.") })
                    add(buildJsonObject {
                        put("type", "image_url")
                        put("image_url", buildJsonObject { put("url", "data:image/jpeg;base64,$image") })
                    })
                })
            })
        })
    }
    val j = firstJsonObject(completion(payload, Coach.TIMEOUT_QUICK_MS)) ?: error("The AI returned no nutrition values")
    fun n(vararg keys: String): Double {
        for (k in keys) j[k]?.dbl()?.let { return it }
        return 0.0
    }
    val kcal = n("kcal", "calories", "energy_kcal", "energy")
    require(kcal > 0.0) { "The label has no calories" }
    val sodium = when {
        j["sodium"]?.dbl() != null -> j["sodium"]!!.dbl()!!
        j["sodium_mg"]?.dbl() != null -> j["sodium_mg"]!!.dbl()!!
        j["salt"]?.dbl() != null -> j["salt"]!!.dbl()!! * 400.0
        j["salt_g"]?.dbl() != null -> j["salt_g"]!!.dbl()!! * 400.0
        else -> 0.0
    }
    val name = j["name"].str()?.takeIf { it.isNotBlank() }?.trim() ?: ctx.getString(R.string.data_label_product)
    return Product(
        name = name.take(60),
        kcal100 = kcal.coerceIn(0.0, 1000.0),
        protein100 = n("protein", "protein_g", "proteins").coerceIn(0.0, 100.0),
        carbs100 = n("carbs", "carbohydrates", "carbs_g", "carbohydrate").coerceIn(0.0, 100.0),
        fat100 = n("fat", "fat_g", "fats").coerceIn(0.0, 100.0),
        servingG = n("serving", "serving_g", "portion_g", "grams").roundToInt().takeIf { it in 1..2000 },
        fiber100 = n("fiber", "fibre", "fiber_g").coerceIn(0.0, 100.0),
        sugar100 = n("sugar", "sugars", "sugar_g").coerceIn(0.0, 100.0),
        sodium100 = sodium.coerceIn(0.0, 30000.0)
    )
}

/** Turns a recipe text or web page into per-serving nutrition values (estimates when missing). */
suspend fun Coach.recipeFromText(input: String): RecipeDraft {
    check(cfg().apiKey.isNotBlank()) { "No AI_API_KEY set in local.properties" }
    val src = input.trim().take(14_000)
    val payload = buildJsonObject {
        put("model", cfg().model)
        put("temperature", 0.2)
        put("max_tokens", 700)
        put("messages", buildJsonArray {
            add(buildJsonObject {
                put("role", "system")
                put(
                    "content",
                    NutritionPrompts.RECIPE_SYSTEM
                )
            })
            add(buildJsonObject { put("role", "user"); put("content", src) })
        })
    }
    val j = firstJsonObject(completion(payload, Coach.TIMEOUT_CHAT_MS)) ?: error("The AI returned no recipe")
    fun i(vararg keys: String): Int {
        for (k in keys) j[k]?.dbl()?.let { return it.roundToInt() }
        return 0
    }
    val name = j["name"].str()?.trim()?.takeIf { it.isNotBlank() } ?: error("The AI returned no recipe name")
    val protein = i("protein", "protein_g", "proteins").coerceIn(0, 300)
    val carbs = i("carbs", "carbohydrates", "carbohydrate", "carbs_g").coerceIn(0, 500)
    val fat = i("fat", "fat_g", "fats").coerceIn(0, 300)
    return RecipeDraft(
        name = name.take(60),
        servings = i("servings", "servings_count", "portionen").coerceIn(1, 50).takeIf { it > 0 } ?: 1,
        kcal = NutritionEstimate.fixKcal(i("kcal", "calories", "energy_kcal").coerceIn(0, 5000), protein, carbs, fat).coerceIn(0, 5000),
        protein = protein,
        carbs = carbs,
        fat = fat,
        fiber = i("fiber", "fibre", "fiber_g").coerceIn(0, 100)
    )
}

/** Reports and briefings are read-only: complete and unfinished tags are stripped and never executed. */
internal fun Coach.sanitizeReport(s: String): String {
    val complete = Regex("<[a-zA-Z_][\\w-]*>.*?</[a-zA-Z_][\\w-]*(?:\\s[^>]*)?>", RegexOption.DOT_MATCHES_ALL)
    return stripTags(s.replace(complete, "")).trim()
}
