package com.example.healthcoach.ai

import com.example.healthcoach.R
import com.example.healthcoach.data.*
import com.example.healthcoach.readTargets
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.ZoneId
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

/**
 * Fixed facts of a report (weekly or monthly), calculated locally from the database. Works offline and
 * without an API key, so callers can show the fixed numbers when the AI interpretation is unavailable.
 */
suspend fun Coach.fixedReport(monthly: Boolean): String {
    val today = LocalDate.now()
    val dataDays = if (monthly) 60 else 14
    val from = today.minusDays((dataDays - 1).toLong()).toString()
    val zone = ZoneId.systemDefault()
    val bodyFrom = today.minusDays(89).atStartOfDay(zone).toInstant().toEpochMilli()
    val targets = tokens.readTargets()
    val weightGoal = tokens.long("weight_goal").takeIf { it in 300..4000 }?.let { it / 10.0 }
    val facts = LocalReports.build(
        kind = if (monthly) LocalReports.MONTHLY else LocalReports.WEEKLY,
        daily = dao.dailySince(from),
        workouts = dao.workoutsSince(from),
        food = dao.foodSince(from),
        water = dao.waterSince(from),
        body = dao.bodySince(bodyFrom),
        targets = targets,
        waterGoalMl = waterGoalMl(ctx),
        sleepGoalMin = sleepGoalMinutes(ctx).toLong(),
        workoutGoal = workoutGoalSessions(ctx),
        today = today,
        weightGoalKg = weightGoal,
        zone = zone
    )
    return LocalReports.render(ctx, facts)
}

/** Appends the sanitized AI interpretation to the fixed fact sheet. Never lets AI text replace the facts. */
private fun Coach.appendInterpretation(facts: String, rawAnswer: String): String {
    val interpretation = sanitizeReport(rawAnswer)
    if (interpretation.isBlank()) return facts
    return facts + "\n\n" + ctx.getString(R.string.report_facts_ai_heading) + "\n" + interpretation
}

/** Fixed facts and AI interpretation for the last 30 days (compared with the 30 days before). */
suspend fun Coach.monthlyReport(): String {
    check(cfg().apiKey.isNotBlank()) { "No AI_API_KEY set in local.properties" }
    val facts = fixedReport(monthly = true)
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
                    "Write ONLY the interpretation of my monthly report for the last 30 days (today included) in the app language from the LANGUAGE rule. " +
                        "The fixed facts below cover the last 30 days and the 30 days before, so they already include the previous-period comparison. " +
                        "Use ONLY numbers from FIXED FACTS. Never invent, estimate, recalculate or change a number. If a value is missing, say that it is missing. " +
                        "Do not repeat the whole fact sheet; add interpretation, trends and priorities. Write these sections separated by a blank line: " +
                        "Overview, Sleep, Training, Nutrition & water, Trends, Goals for next month. Under \"Goals for next month\" list exactly 3 numbered, " +
                        "measurable actions that use only numbers from FIXED FACTS. Do not use any action tags.\n\nFIXED FACTS:\n$facts"
                )
            })
        })
    }
    return appendInterpretation(facts, completion(payload, Coach.TIMEOUT_REPORT_MS))
}

/** Fixed facts and AI interpretation for the last 7 days (compared with the 7 days before). */
suspend fun Coach.weeklyReport(): String {
    check(cfg().apiKey.isNotBlank()) { "No AI_API_KEY set in local.properties" }
    val facts = fixedReport(monthly = false)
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
                    "Write ONLY the interpretation of my weekly report for the last 7 days (today included) in the app language from the LANGUAGE rule. " +
                        "The fixed facts below cover the last 7 days and the 7 days before, so they already include the previous-week comparison. " +
                        "Use ONLY numbers from FIXED FACTS. Never invent, estimate, recalculate or change a number. If a value is missing, say that it is missing. " +
                        "Do not repeat the whole fact sheet; add interpretation, trends and priorities. Write these sections separated by a blank line: " +
                        "Overview, Sleep, Training, Nutrition & water, Achievements, Goals for next week. Under \"Goals for next week\" list exactly 3 numbered, " +
                        "measurable actions that use only numbers from FIXED FACTS. Do not use any action tags.\n\nFIXED FACTS:\n$facts"
                )
            })
        })
    }
    return appendInterpretation(facts, completion(payload, Coach.TIMEOUT_REPORT_MS))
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
    fun d(vararg keys: String): Double {
        for (k in keys) j[k]?.dbl()?.let { return it.round1().coerceAtLeast(0.0) }
        return 0.0
    }
    val name = j["name"].str()?.trim()?.takeIf { it.isNotBlank() } ?: error("The AI returned no recipe name")
    val protein = d("protein", "protein_g", "proteins").coerceIn(0.0, 300.0).round1()
    val carbs = d("carbs", "carbohydrates", "carbohydrate", "carbs_g").coerceIn(0.0, 500.0).round1()
    val fat = d("fat", "fat_g", "fats").coerceIn(0.0, 300.0).round1()
    val kcal = NutritionEstimate.fixKcal(d("kcal", "calories", "energy_kcal").coerceIn(0.0, 5000.0), protein, carbs, fat).coerceIn(0.0, 5000.0)
    return RecipeDraft(
        name = name.take(60),
        servings = i("servings", "servings_count", "portionen").coerceIn(1, 50).takeIf { it > 0 } ?: 1,
        kcal = kcal.round1(),
        protein = protein,
        carbs = carbs,
        fat = fat,
        fiber = d("fiber", "fibre", "fiber_g").coerceIn(0.0, 100.0).round1()
    )
}

/** Reports and briefings are read-only: complete and unfinished tags are stripped and never executed. */
internal fun Coach.sanitizeReport(s: String): String {
    val complete = Regex("<[a-zA-Z_][\\w-]*>.*?</[a-zA-Z_][\\w-]*(?:\\s[^>]*)?>", RegexOption.DOT_MATCHES_ALL)
    return stripTags(s.replace(complete, "")).trim()
}
