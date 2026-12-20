package com.example.healthcoach.data

import android.content.Context
import android.net.Uri
import com.example.healthcoach.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File

/** JSON backup / restore of every table (+ profile, targets and settings) and CSV export of food / workouts. */
object Backup {
    private val LONG_SETTINGS = listOf(
        "t_kcal", "t_protein", "t_carbs", "t_fat", "t_fiber", "t_sugar", "t_sodium", "water_goal", "weight_goal", "fast_goal",
        "step_goal", "sleep_goal", "height_cm", "workout_goal",
        "rem_meals", "rem_water", "rem_m1", "rem_m2", "rem_ws", "rem_we", "rem_wi", "rem_evening", "rem_et",
        "rem_planned", "rem_pt", "rem_workout", "rem_wt", "rem_wd", "auto_backup",
        "birth_year", "activity_level"
    )
    // Note: "ai_key" (API key) is deliberately NOT backed up.
    private val STRING_SETTINGS = listOf("profile", "style_general", "style_nutrition", "style_training", "style_health", "sex", "activity", "recipes_json")

    private fun JsonObject.s(k: String) = this[k].str().orEmpty()
    private fun JsonObject.l(k: String) = this[k].lng()
    private fun JsonObject.i(k: String) = this[k].lng().toInt()
    private fun JsonObject.d(k: String) = this[k].dbl() ?: 0.0
    private fun JsonObject.dn(k: String) = this[k].dbl()
    private fun JsonObject.ln(k: String) = (this[k] as? JsonPrimitive)?.longOrNull

    suspend fun exportJson(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val dao = AppDb.get(ctx).dao()
        val t = Tokens(ctx)
        val daily = dao.allDaily(); val body = dao.allBody(); val workouts = dao.allWorkoutsList()
        val food = dao.allFood(); val water = dao.allWater(); val reports = dao.allReports()
        val custom = dao.allCustom(); val templates = dao.allTemplates()
        val chats = dao.allChats(); val threads = dao.allThreads(); val routines = dao.allRoutines()
        val fasts = dao.allFasts(); val portions = dao.allPortions()
        val root = buildJsonObject {
            put("app", "HealthCoach"); put("schema", 9); put("exportedAt", System.currentTimeMillis())
            put("profile", t.str("profile").orEmpty())
            put("targets", buildJsonObject {
                listOf("t_kcal", "t_protein", "t_carbs", "t_fat", "t_fiber", "t_sugar", "t_sodium").forEach { k -> put(k, t.long(k)) }
            })
            put("settings", buildJsonObject {
                // Include zero values so a restore can switch reminders/goals off again.
                LONG_SETTINGS.forEach { k -> put(k, t.long(k)) }
                STRING_SETTINGS.forEach { k -> t.str(k)?.let { put(k, it) } }
            })
            put("daily", buildJsonArray {
                daily.forEach { x ->
                    add(buildJsonObject {
                        put("date", x.date); put("steps", x.steps); put("kcalBurned", x.kcalBurned); put("avgHr", x.avgHr)
                        put("minHr", x.minHr); put("maxHr", x.maxHr); put("sleepMin", x.sleepMin); put("deepMin", x.deepMin)
                        put("remMin", x.remMin); put("lightMin", x.lightMin); put("awakeMin", x.awakeMin)
                    })
                }
            })
            put("body", buildJsonArray {
                body.forEach { x ->
                    add(buildJsonObject { put("ts", x.ts); put("weightKg", x.weightKg); put("fatPct", x.fatPct); put("muscleKg", x.muscleKg) })
                }
            })
            put("workouts", buildJsonArray {
                workouts.forEach { x ->
                    add(buildJsonObject {
                        put("id", x.id); put("date", x.date); put("startTs", x.startTs); put("name", x.name); put("type", x.type)
                        put("durationMin", x.durationMin); put("distanceKm", x.distanceKm); put("kcal", x.kcal)
                        put("avgHr", x.avgHr); put("description", x.description); put("source", x.source)
                    })
                }
            })
            put("food", buildJsonArray {
                food.forEach { x ->
                    add(buildJsonObject {
                        put("id", x.id); put("date", x.date); put("text", x.text); put("kcal", x.kcal); put("protein", x.protein)
                        put("carbs", x.carbs); put("fat", x.fat); put("fiber", x.fiber); put("meal", x.meal)
                        put("sugar", x.sugar); put("sodium", x.sodium); put("grams", x.grams); put("planned", x.planned)
                    })
                }
            })
            put("water", buildJsonArray {
                water.forEach { x -> add(buildJsonObject { put("id", x.id); put("date", x.date); put("amountMl", x.amountMl); put("ts", x.ts) }) }
            })
            put("reports", buildJsonArray {
                reports.forEach { x ->
                    add(buildJsonObject {
                        put("id", x.id); put("weekStart", x.weekStart); put("createdTs", x.createdTs); put("text", x.text); put("kind", x.kind)
                    })
                }
            })
            put("customFoods", buildJsonArray {
                custom.forEach { x ->
                    add(buildJsonObject {
                        put("id", x.id); put("name", x.name); put("kcal", x.kcal); put("protein", x.protein); put("carbs", x.carbs)
                        put("fat", x.fat); put("fiber", x.fiber); put("favorite", x.favorite)
                    })
                }
            })
            put("templates", buildJsonArray {
                templates.forEach { x -> add(buildJsonObject { put("id", x.id); put("name", x.name); put("meal", x.meal); put("items", x.items) }) }
            })
            put("threads", buildJsonArray {
                threads.forEach { x ->
                    add(buildJsonObject { put("id", x.id); put("title", x.title); put("createdTs", x.createdTs); put("context", x.context) })
                }
            })
            put("chats", buildJsonArray {
                chats.forEach { x ->
                    add(buildJsonObject {
                        put("id", x.id); put("role", x.role); put("content", x.content); put("ts", x.ts)
                        put("context", x.context); put("threadId", x.threadId); put("imagePath", x.imagePath)
                    })
                }
            })
            put("routines", buildJsonArray {
                routines.forEach { x ->
                    add(buildJsonObject { put("id", x.id); put("name", x.name); put("createdTs", x.createdTs); put("items", x.items) })
                }
            })
            put("fasts", buildJsonArray {
                fasts.forEach { x ->
                    add(buildJsonObject { put("id", x.id); put("startTs", x.startTs); put("endTs", x.endTs); put("goalMin", x.goalMin) })
                }
            })
            put("portions", buildJsonArray {
                portions.forEach { x ->
                    add(buildJsonObject { put("id", x.id); put("foodKey", x.foodKey); put("label", x.label); put("grams", x.grams) })
                }
            })
        }
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(root.toString().toByteArray()) }
            ?: error(ctx.getString(R.string.data_could_not_open_file))
        ctx.getString(R.string.data_backup_saved, daily.size, food.size, workouts.size, water.size, threads.size)
    }

    /**
     * Restore: with [replace] = false rows with the same id are overwritten and everything else is kept (merge).
     * With [replace] = true all current data and settings are deleted first.
     */
    suspend fun restoreJson(ctx: Context, uri: Uri, replace: Boolean = false): String = withContext(Dispatchers.IO) {
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: error(ctx.getString(R.string.data_could_not_open_file))
        val root = Json.parseToJsonElement(text).jsonObject
        require(root["app"].str() == "HealthCoach") { ctx.getString(R.string.data_not_hc_backup) }
        // The AI settings live only on this phone: keep them when replacing data, and never read them from the file.
        val aiKey = Tokens(ctx).str("ai_key")
        val aiBase = Tokens(ctx).str("ai_base")
        val aiModel = Tokens(ctx).str("ai_model")
        if (replace) wipeAll(ctx)
        val dao = AppDb.get(ctx).dao()
        val t = Tokens(ctx)
        if (replace) {
            aiKey?.let { t.put("ai_key", it) }
            aiBase?.let { t.put("ai_base", it) }
            aiModel?.let { t.put("ai_model", it) }
        }
        fun arr(k: String): List<JsonObject> = root[k]?.jsonArray?.map { it.jsonObject } ?: emptyList()

        val daily = arr("daily").map {
            Daily(it.s("date"), it.l("steps"), it.d("kcalBurned"), it.l("avgHr"), it.l("minHr"), it.l("maxHr"),
                it.l("sleepMin"), it.l("deepMin"), it.l("remMin"), it.l("lightMin"), it.l("awakeMin"))
        }
        val body = arr("body").map { Body(it.l("ts"), it.dn("weightKg"), it.dn("fatPct"), it.dn("muscleKg")) }
        val workouts = arr("workouts").map {
            Workout(it.l("id"), it.s("date"), it.l("startTs"), it.s("name"), it.s("type"), it.i("durationMin"),
                it.d("distanceKm"), it.d("kcal"), it.d("avgHr"), it.s("description"), it.s("source").ifBlank { "csv" })
        }
        val food = arr("food").map {
            Food(id = it.l("id"), date = it.s("date"), text = it.s("text"), kcal = it.i("kcal"), protein = it.i("protein"),
                carbs = it.i("carbs"), fat = it.i("fat"), meal = it.s("meal").ifBlank { "snack" }, fiber = it.i("fiber"),
                sugar = it.i("sugar"), sodium = it.i("sodium"), grams = it.i("grams"),
                planned = (it["planned"] as? JsonPrimitive)?.booleanOrNull ?: false)
        }
        val water = arr("water").map { WaterEntry(it.l("id"), it.s("date"), it.i("amountMl"), it.l("ts")) }
        val reports = arr("reports").map {
            Report(it.l("id"), it.s("weekStart"), it.l("createdTs"), it.s("text"), it.s("kind").ifBlank { "weekly" })
        }
        val custom = arr("customFoods").map {
            CustomFood(it.l("id"), it.s("name"), it.i("kcal"), it.i("protein"), it.i("carbs"), it.i("fat"), it.i("fiber"),
                (it["favorite"] as? JsonPrimitive)?.booleanOrNull ?: true)
        }
        val templates = arr("templates").map { MealTemplate(it.l("id"), it.s("name"), it.s("meal"), it.s("items")) }
        val threads = arr("threads").map { ChatThread(it.l("id"), it.s("title"), it.l("createdTs"), it.s("context").ifBlank { "general" }) }
        val chats = arr("chats").map {
            Chat(it.l("id"), it.s("role"), it.s("content"), it.l("ts"), it.s("context").ifBlank { "general" },
                it.l("threadId"), it.s("imagePath").ifBlank { null })
        }
        val routines = arr("routines").map { Routine(it.l("id"), it.s("name"), it.l("createdTs"), it.s("items")) }
        val fasts = arr("fasts").map {
            Fast(it.l("id"), it.l("startTs"), it.ln("endTs"), it.i("goalMin").takeIf { g -> g > 0 } ?: 960)
        }
        val portions = arr("portions").map {
            Portion(it.l("id"), it.s("foodKey"), it.s("label"), it.i("grams"))
        }.filter { it.foodKey.isNotBlank() && it.label.isNotBlank() && it.grams > 0 }

        dao.restoreDaily(daily); dao.upsertBody(body); dao.upsertWorkouts(workouts); dao.restoreFood(food)
        dao.restoreWater(water); dao.restoreReports(reports); dao.restoreCustom(custom); dao.restoreTemplates(templates)
        dao.restoreThreads(threads); dao.restoreChats(chats); dao.restoreRoutines(routines); dao.restoreFasts(fasts)
        dao.restorePortions(portions)
        root["profile"].str()?.takeIf { it.isNotBlank() }?.let { t.put("profile", it) }
        root["targets"]?.jsonObject?.let { o ->
            listOf("t_kcal", "t_protein", "t_carbs", "t_fat", "t_fiber", "t_sugar", "t_sodium").forEach { k ->
                (o[k] as? JsonPrimitive)?.longOrNull?.let { v -> t.put(k, v) }
            }
        }
        root["settings"]?.jsonObject?.let { o ->
            STRING_SETTINGS.forEach { k -> o[k].str()?.let { v -> t.put(k, v) } }
            LONG_SETTINGS.forEach { k -> (o[k] as? JsonPrimitive)?.longOrNull?.let { v -> t.put(k, v) } }
        }
        ctx.getString(R.string.data_backup_restored, daily.size, food.size, workouts.size, water.size, threads.size)
    }

    /** Deletes all tables, settings and local chat/photo files. Used by "delete all data" and replace-restore. */
    suspend fun wipeAll(ctx: Context) = withContext(Dispatchers.IO) {
        AppDb.get(ctx).clearAllTables()
        Tokens(ctx).clear()
        runCatching { File(ctx.filesDir, "chat_images").deleteRecursively() }
        runCatching { File(ctx.filesDir, "chat_files").deleteRecursively() }
        runCatching { File(ctx.cacheDir, "photos").deleteRecursively() }
    }

    suspend fun exportFoodCsv(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val food = AppDb.get(ctx).dao().allFood()
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        val sb = StringBuilder("date,meal,name,kcal,protein_g,carbs_g,fat_g,fiber_g,sugar_g,sodium_mg,grams,planned\n")
        food.forEach { sb.append("${it.date},${it.meal},${q(it.text)},${it.kcal},${it.protein},${it.carbs},${it.fat},${it.fiber},${it.sugar},${it.sodium},${it.grams},${it.planned}\n") }
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(sb.toString().toByteArray()) }
            ?: error(ctx.getString(R.string.data_could_not_open_file))
        ctx.getString(R.string.data_food_csv_exported, food.size)
    }

    /** Share/export recipes (= custom foods + meal templates) as a small JSON file. */
    suspend fun exportRecipesJson(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val dao = AppDb.get(ctx).dao()
        val custom = dao.allCustom(); val templates = dao.allTemplates()
        val root = buildJsonObject {
            put("app", "HealthCoachRecipes"); put("schema", 1); put("exportedAt", System.currentTimeMillis())
            put("customFoods", buildJsonArray {
                custom.forEach { x ->
                    add(buildJsonObject {
                        put("name", x.name); put("kcal", x.kcal); put("protein", x.protein); put("carbs", x.carbs)
                        put("fat", x.fat); put("fiber", x.fiber); put("favorite", x.favorite)
                    })
                }
            })
            put("templates", buildJsonArray {
                templates.forEach { x ->
                    add(buildJsonObject { put("name", x.name); put("meal", x.meal); put("items", x.items) })
                }
            })
        }
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(root.toString().toByteArray()) }
            ?: error(ctx.getString(R.string.data_could_not_open_file))
        ctx.getString(R.string.data_recipes_exported, custom.size, templates.size)
    }

    /** Imports recipes JSON; entries with an existing name are skipped (no duplicates). */
    suspend fun importRecipesJson(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: error(ctx.getString(R.string.data_could_not_open_file))
        val root = Json.parseToJsonElement(text).jsonObject
        require(root["app"].str() == "HealthCoachRecipes" || root["app"].str() == "HealthCoach") { ctx.getString(R.string.data_not_hc_recipe_file) }
        val dao = AppDb.get(ctx).dao()
        val existingFoods = dao.allCustom().map { it.name.lowercase() }.toSet()
        val existingTemplates = dao.allTemplates().map { it.name.lowercase() }.toSet()
        var addedFoods = 0; var addedTemplates = 0; var skipped = 0
        arr(root, "customFoods").forEach { o ->
            val name = o.s("name").trim()
            if (name.isBlank() || name.lowercase() in existingFoods) { skipped++; return@forEach }
            dao.addCustom(CustomFood(
                name = name, kcal = o.i("kcal"), protein = o.i("protein"), carbs = o.i("carbs"), fat = o.i("fat"),
                fiber = o.i("fiber"), favorite = (o["favorite"] as? JsonPrimitive)?.booleanOrNull ?: true
            ))
            addedFoods++
        }
        arr(root, "templates").forEach { o ->
            val name = o.s("name").trim()
            if (name.isBlank() || o.s("items").isBlank() || name.lowercase() in existingTemplates) { skipped++; return@forEach }
            dao.addTemplate(MealTemplate(name = name, meal = o.s("meal").ifBlank { "snack" }, items = o.s("items")))
            addedTemplates++
        }
        ctx.getString(R.string.data_recipes_imported, addedFoods, addedTemplates, skipped)
    }

    private fun arr(root: JsonObject, k: String): List<JsonObject> =
        root[k]?.jsonArray?.map { it.jsonObject } ?: emptyList()

    suspend fun exportWorkoutsCsv(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val workouts = AppDb.get(ctx).dao().allWorkoutsList().sortedBy { it.startTs }
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        val sb = StringBuilder("Date,Name,Type,Duration_min,Calories,Avg_hr,Description,Source\n")
        workouts.forEach {
            sb.append("${it.date},${q(it.name)},${q(it.type)},${it.durationMin},${it.kcal.toInt()},${it.avgHr.toInt()},${q(it.description)},${it.source}\n")
        }
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(sb.toString().toByteArray()) }
            ?: error(ctx.getString(R.string.data_could_not_open_file))
        ctx.getString(R.string.data_workouts_csv_exported, workouts.size)
    }
}
