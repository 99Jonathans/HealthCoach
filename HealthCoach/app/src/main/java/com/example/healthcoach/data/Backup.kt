package com.example.healthcoach.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.example.healthcoach.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.util.Locale

/** One setting, target or profile value that a restore would change (shown in the restore preview). */
data class BackupSettingChange(val key: String, val current: String, val backup: String)

/** Summary of a backup file shown before a restore; reading it never touches the database. */
data class BackupPreview(
    val schema: Int?,
    val exportedAt: Long,
    val food: Int,
    val workouts: Int,
    val water: Int,
    val body: Int,
    val mealPlan: Int,
    val shopping: Int,
    val chats: Int,
    val photos: Int,
    val isEncrypted: Boolean,
    val isArchive: Boolean,
    /** Optional progress photos (restorable only from .hcb archives, which contain the image files). */
    val progressPhotos: Int = 0,
    /** Settings, targets and profile values that differ from the current phone (empty when identical). */
    val changedSettings: List<BackupSettingChange> = emptyList()
)

/** JSON backup / restore of every table (+ profile, targets and settings) and CSV export of food / workouts. */
object Backup {
    /** Current backup JSON schema. Older backups (12-17) stay readable; newer ones are rejected. */
    const val SCHEMA = 19

    /**
     * App defaults of numeric settings that are non-zero. A backup stores the effective value (stored
     * value or this default), so restoring a backup never switches an untouched feature off.
     */
    private val NONZERO_DEFAULTS = mapOf(
        "water_goal" to 3000L, "step_goal" to 10_000L, "sleep_goal" to 480L, "workout_goal" to 3L, "fast_goal" to 960L,
        "t_fiber" to 30L, "t_sugar" to 50L, "t_sodium" to 2300L, "auto_backup_keep" to 7L,
        "rem_m1" to 720L, "rem_m2" to 1080L, "rem_ws" to 540L, "rem_we" to 1260L, "rem_wi" to 2L,
        "rem_et" to 1230L, "rem_pt" to 1020L, "rem_wt" to 1020L, "rem_st" to 1350L, "rem_wd" to 0x1FL,
        "rem_quiet_start" to 1320L, "rem_quiet_end" to 420L, "rem_daily_cap" to 8L,
        "web_lookup" to 1L, "autopilot" to 1L, "liftoff_auto" to 1L
    )

    private fun effectiveLong(t: Tokens, k: String): Long = if (t.has(k)) t.long(k) else (NONZERO_DEFAULTS[k] ?: 0L)

    private val LONG_SETTINGS = listOf(
        "t_kcal", "t_protein", "t_carbs", "t_fat", "t_fiber", "t_sugar", "t_sodium", "water_goal", "weight_goal", "fast_goal",
        "step_goal", "sleep_goal", "height_cm", "workout_goal",
        "rem_meals", "rem_water", "rem_m1", "rem_m2", "rem_ws", "rem_we", "rem_wi", "rem_evening", "rem_et",
        "rem_planned", "rem_pt", "rem_workout", "rem_wt", "rem_sleep", "rem_st", "rem_wd", "auto_backup",
        "rem_quiet_enabled", "rem_quiet_start", "rem_quiet_end", "rem_daily_cap",
        "birth_year", "activity_level", "energy_goal", "auto_backup_keep", "autopilot", "web_lookup", "adapt_until",
        "liftoff_auto"
    )
    // Note: "ai_key" (API key) is deliberately NOT backed up.
    private val STRING_SETTINGS = listOf(
        "profile", "style_general", "style_nutrition", "style_training", "style_health", "sex", "activity", "recipes_json",
        "coach_facts", "coach_mode", "food_shortcuts", "weekly_focus_current", "weekly_focus_prev", "min_day_actions",
        "training_flags", "data_check_hidden", "diet_type", "diet_allergies", "diet_dislikes", "wellbeing_log",
        "exercise_goals", "exercise_notes", "routine_supersets", "routine_order", "routine_schedule", "sleep_times",
        "plate_bar_kg", "plate_plates_kg"
    )

    /** Look/Aussehen data stored as JSON in tokens (photos live in [LookPhotos.DIR]). */
    private val LOOK_SETTINGS = listOf(
        LookProfileStore.KEY, LookAnalysisStore.KEY, LookTryOnStore.KEY, LookForecastStore.KEY, LookHabitStore.KEY,
        SkinDiaryStore.KEY, LookFavoriteStore.KEY, LookAiChatStore.KEY, LookAdviceStore.KEY, LookCustomStepStore.KEY,
        LookPhysiqueStore.KEY
    )

    private fun isLookPhotoPath(s: String): Boolean =
        s.startsWith("/") && s.contains("/${LookPhotos.DIR}/")

    /** Replaces Look photo paths in stored JSON with restored paths (archive) or empty strings (plain JSON). */
    private fun remapLookPhotoPaths(raw: String, photoMap: Map<String, String>): String {
        val root = runCatching { Json.parseToJsonElement(raw) }.getOrNull() ?: return raw
        fun walk(el: JsonElement): JsonElement = when (el) {
            is JsonObject -> JsonObject(el.mapValues { walk(it.value) })
            is JsonArray -> JsonArray(el.map { walk(it) })
            is JsonPrimitive -> if (el.isString && isLookPhotoPath(el.content)) JsonPrimitive(photoMap[el.content] ?: "") else el
            else -> el
        }
        return runCatching { walk(root).toString() }.getOrDefault(raw)
    }

    private fun JsonObject.s(k: String) = this[k].str().orEmpty()
    private fun JsonObject.l(k: String) = this[k].lng()
    private fun JsonObject.i(k: String) = this[k].lng().toInt()
    private fun JsonObject.d(k: String) = this[k].dbl() ?: 0.0
    private fun JsonObject.dn(k: String) = this[k].dbl()
    private fun JsonObject.ln(k: String) = (this[k] as? JsonPrimitive)?.longOrNull

    suspend fun exportJson(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val text = buildPayload(ctx, null)
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) }
            ?: error(ctx.getString(R.string.data_could_not_open_file))
        savedMessage(ctx)
    }

    /** Prefix that marks an encrypted archive inside the vault envelope. */
    private const val ZIP_PREFIX = "HCZIP:"
    private const val MAX_BACKUP_BYTES = 128 * 1024 * 1024

    /**
     * ZIP archive (.hcb) with backup.json and all chat photos. The whole archive is encrypted with
     * [encryptionKey] when given, otherwise with the stored backup password when one is set.
     */
    suspend fun archiveBytes(ctx: Context, encryptionKey: String? = null): ByteArray = withContext(Dispatchers.IO) {
        val photos = collectPhotos(ctx)
        val refs = buildJsonArray {
            photos.forEach { add(buildJsonObject { put("entry", it.entry); put("path", it.file.absolutePath) }) }
        }
        val json = buildPayload(ctx, refs)
        val zip = BackupArchive.buildZipFromFiles(json, photos)
        if (zip.size > BackupArchive.MAX_TOTAL_BYTES) error(ctx.getString(R.string.data_file_too_large))
        val pw = encryptionKey?.takeIf { it.isNotBlank() } ?: Tokens(ctx).str("backup_pw")?.takeIf { it.isNotBlank() }
        // Encrypt the whole ZIP (photos included) so no chat photo stays readable in a protected backup.
        if (pw != null) BackupCrypto.encrypt(ZIP_PREFIX + java.util.Base64.getEncoder().encodeToString(zip), pw).toByteArray()
        else zip
    }

    /**
     * Writes a backup to [uri]: a ZIP archive (photos included) for .hcb / .zip targets, otherwise plain JSON
     * (or the encrypted envelope when a backup password is stored).
     */
    private fun targetName(ctx: Context, uri: Uri): String {
        val display = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return (display ?: uri.lastPathSegment ?: uri.toString()).lowercase(Locale.ROOT)
    }

    suspend fun exportAny(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        // SAF document URIs often end in a numeric id, so read the display name (e.g. "backup.hcb" or "backup.hcb.zip").
        val name = targetName(ctx, uri)
        val archive = name.contains(".hcb") || name.endsWith(".zip")
        if (archive) {
            val bytes = archiveBytes(ctx)
            ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                ?: error(ctx.getString(R.string.data_could_not_open_file))
        } else {
            val pw = Tokens(ctx).str("backup_pw")?.takeIf { it.isNotBlank() }
            val json = buildPayload(ctx, null)
            val body = if (pw != null) BackupCrypto.encrypt(json, pw) else json
            ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(body.toByteArray()) }
                ?: error(ctx.getString(R.string.data_could_not_open_file))
        }
        savedMessage(ctx)
    }

    /** Plain backup JSON as text (automatic backups encrypt it before writing). */
    suspend fun plainJson(ctx: Context): String = buildPayload(ctx, null)

    /** "Backup saved" summary shown after an export. */
    suspend fun savedMessage(ctx: Context): String {
        val dao = AppDb.get(ctx).dao()
        return ctx.getString(
            R.string.data_backup_saved, dao.dailyCount(), dao.foodCount(),
            dao.workoutCount(), dao.waterCount(), dao.threadCount()
        )
    }

    /** Chat photos, chat documents and progress photos that exist on this phone (only packaged into .hcb archives). */
    private suspend fun collectPhotos(ctx: Context): List<PhotoRef> {
        val files = LinkedHashMap<String, File>()
        val dao = AppDb.get(ctx).dao()
        dao.allImagePaths().forEach { raw ->
            // A message can reference several local files (newline-separated paths).
            splitImagePaths(raw).forEach { p ->
                File(p).takeIf { it.isFile }?.let { files.putIfAbsent(it.absolutePath, it) }
            }
        }
        File(ctx.filesDir, "chat_images").walkTopDown().filter { it.isFile }.forEach { files.putIfAbsent(it.absolutePath, it) }
        // Optional progress photos: referenced rows plus everything in the progress_photos folder.
        dao.allProgressPhotos().forEach { p ->
            File(p.path).takeIf { it.isFile }?.let { files.putIfAbsent(it.absolutePath, it) }
        }
        File(ctx.filesDir, ProgressPhotos.DIR).walkTopDown().filter { it.isFile }.forEach { files.putIfAbsent(it.absolutePath, it) }
        // Look (appearance) photos: face/physique checks, try-ons, forecasts.
        File(ctx.filesDir, LookPhotos.DIR).walkTopDown().filter { it.isFile }.forEach { files.putIfAbsent(it.absolutePath, it) }
        return files.values.mapIndexed { i, f -> PhotoRef("photos/${i}_${BackupArchive.safeName(f.name)}", f) }
    }

    /** Full backup JSON of every table and setting. [photoFiles] lists the photo entries when exporting an archive. */
    private suspend fun buildPayload(ctx: Context, photoFiles: JsonArray?): String {
        val dao = AppDb.get(ctx).dao()
        val t = Tokens(ctx)
        val daily = dao.allDaily(); val body = dao.allBody(); val workouts = dao.allWorkoutsList()
        val food = dao.allFood(); val water = dao.allWater(); val reports = dao.allReports()
        val custom = dao.allCustom(); val templates = dao.allTemplates()
        val chats = dao.allChats(); val threads = dao.allThreads(); val routines = dao.allRoutines()
        val fasts = dao.allFasts(); val portions = dao.allPortions()
        val root = buildJsonObject {
            put("app", "HealthCoach"); put("schema", SCHEMA); put("exportedAt", System.currentTimeMillis())
            put("profile", t.str("profile").orEmpty())
            put("targets", buildJsonObject {
                // Effective values (stored value or app default) so untouched goals keep their default.
                listOf("t_kcal", "t_protein", "t_carbs", "t_fat", "t_fiber", "t_sugar", "t_sodium").forEach { k -> put(k, effectiveLong(t, k)) }
            })
            put("settings", buildJsonObject {
                // Include zero values so a restore can switch reminders/goals off again.
                LONG_SETTINGS.forEach { k -> put(k, effectiveLong(t, k)) }
                (STRING_SETTINGS + LOOK_SETTINGS).forEach { k ->
                    t.str(k)?.let { v -> put(k, if (k in LOOK_SETTINGS && photoFiles == null) remapLookPhotoPaths(v, emptyMap()) else v) }
                }
            })
            put("daily", buildJsonArray {
                daily.forEach { x ->
                    add(buildJsonObject {
                        put("date", x.date); put("steps", x.steps); put("kcalBurned", x.kcalBurned); put("avgHr", x.avgHr)
                        put("minHr", x.minHr); put("maxHr", x.maxHr); put("sleepMin", x.sleepMin); put("deepMin", x.deepMin)
                        put("remMin", x.remMin); put("lightMin", x.lightMin); put("awakeMin", x.awakeMin)
                        put("hrvMs", x.hrvMs); put("spo2", x.spo2); put("respRate", x.respRate); put("restingHr", x.restingHr)
                    })
                }
            })
            put("body", buildJsonArray {
                body.forEach { x ->
                    add(buildJsonObject {
                        put("ts", x.ts); put("weightKg", x.weightKg); put("fatPct", x.fatPct); put("muscleKg", x.muscleKg)
                        put("source", x.source)
                    })
                }
            })
            put("measurements", buildJsonArray {
                dao.allMeasurements().forEach { x ->
                    add(buildJsonObject {
                        put("id", x.id); put("date", x.date); put("ts", x.ts); put("waistCm", x.waistCm)
                        put("hipCm", x.hipCm); put("chestCm", x.chestCm); put("neckCm", x.neckCm); put("armCm", x.armCm)
                    })
                }
            })
            put("workouts", buildJsonArray {
                workouts.forEach { x ->
                    add(buildJsonObject {
                        put("id", x.id); put("date", x.date); put("startTs", x.startTs); put("name", x.name); put("type", x.type)
                        put("durationMin", x.durationMin); put("distanceKm", x.distanceKm); put("kcal", x.kcal)
                        put("avgHr", x.avgHr); put("description", x.description); put("source", x.source); put("hcId", x.hcId)
                    })
                }
            })
            put("workoutSets", buildJsonArray {
                dao.allSets().forEach { x ->
                    add(buildJsonObject {
                        put("workoutId", x.workoutId); put("exercise", x.exercise); put("exerciseIndex", x.exerciseIndex)
                        put("setIndex", x.setIndex); put("weightKg", x.weightKg); put("reps", x.reps)
                        put("rpe", x.rpe); put("warmup", x.warmup)
                    })
                }
            })
            put("dishes", buildJsonArray {
                dao.allDishes().forEach { x ->
                    add(buildJsonObject {
                        put("id", x.id); put("date", x.date); put("meal", x.meal); put("name", x.name)
                        put("grams", x.grams); put("createdTs", x.createdTs); put("recipe", x.recipe)
                    })
                }
            })
            put("food", buildJsonArray {
                food.forEach { x ->
                    add(buildJsonObject {
                        put("id", x.id); put("date", x.date); put("text", x.text); put("kcal", x.kcal); put("protein", x.protein)
                        put("carbs", x.carbs); put("fat", x.fat); put("fiber", x.fiber); put("meal", x.meal)
                        put("sugar", x.sugar); put("sodium", x.sodium); put("grams", x.grams); put("planned", x.planned)
                        put("dishId", x.dishId); put("hcId", x.hcId)
                    })
                }
            })
            put("water", buildJsonArray {
                water.forEach { x -> add(buildJsonObject { put("id", x.id); put("date", x.date); put("amountMl", x.amountMl); put("ts", x.ts); put("hcId", x.hcId) }) }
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
                        put("sugar", x.sugar); put("sodium", x.sodium)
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
                        put("context", x.context); put("threadId", x.threadId)
                        // Plain JSON has no photo files: store null so a restore never points to dead paths.
                        put("imagePath", if (photoFiles != null) x.imagePath else null)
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
            put("mealPlan", buildJsonArray {
                dao.allPlan().forEach { x ->
                    add(buildJsonObject {
                        put("id", x.id); put("date", x.date); put("meal", x.meal); put("name", x.name)
                        put("servingsX100", x.servingsX100); put("kcal", x.kcal); put("protein", x.protein); put("carbs", x.carbs)
                        put("fat", x.fat); put("fiber", x.fiber); put("sugar", x.sugar); put("sodium", x.sodium)
                        put("grams", x.grams); put("recipe", x.recipe); put("ingredients", x.ingredients)
                    })
                }
            })
            put("shopping", buildJsonArray {
                dao.allShopping().forEach { x ->
                    add(buildJsonObject {
                        put("id", x.id); put("name", x.name); put("amount", x.amount); put("done", x.done)
                        put("createdTs", x.createdTs); put("fromPlan", x.fromPlan)
                    })
                }
            })
            put("productCache", buildJsonArray {
                dao.allCachedProducts().forEach { x ->
                    add(buildJsonObject {
                        put("id", x.id); put("name", x.name); put("brand", x.brand); put("store", x.store); put("source", x.source)
                        put("kcal100", x.kcal100); put("protein100", x.protein100); put("carbs100", x.carbs100); put("fat100", x.fat100)
                        put("fiber100", x.fiber100); put("sugar100", x.sugar100); put("sodium100", x.sodium100)
                        put("servingG", x.servingG); put("lastUsedTs", x.lastUsedTs)
                    })
                }
            })
            put("progressPhotos", buildJsonArray {
                dao.allProgressPhotos().forEach { x ->
                    add(buildJsonObject {
                        put("id", x.id); put("date", x.date); put("ts", x.ts); put("note", x.note)
                        // Plain JSON has no image files: store null so a restore never points to dead paths.
                        put("path", if (photoFiles != null) x.path else null)
                    })
                }
            })
            if (photoFiles != null) put("photoFiles", photoFiles)
        }
        return root.toString()
    }

    /**
     * Restore: with [replace] = false rows with the same id are overwritten and everything else is kept (merge).
     * With [replace] = true all current data and settings are deleted first.
     */
    suspend fun restoreJson(ctx: Context, uri: Uri, replace: Boolean = false, includeSettings: Boolean = true): String =
        restoreAny(ctx, uri, replace, Tokens(ctx).str("backup_pw")?.takeIf { it.isNotBlank() }, includeSettings)

    private data class DecodedBackup(
        val jsonText: String,
        val photos: Map<String, ByteArray>,
        val encrypted: Boolean,
        val archive: Boolean
    )

    /** Decodes plain JSON, encrypted envelopes and .hcb archives (also encrypted ones) without touching the DB. */
    private suspend fun decodeBackup(ctx: Context, uri: Uri, password: String?): DecodedBackup {
        val raw = ctx.contentResolver.openInputStream(uri)?.use { readLimited(ctx, it, MAX_BACKUP_BYTES) }
            ?: error(ctx.getString(R.string.data_could_not_open_file))
        if (BackupArchive.isZip(raw)) {
            val z = BackupArchive.readZip(raw) ?: error(ctx.getString(R.string.data_not_hc_backup))
            return DecodedBackup(z.first, z.second, encrypted = false, archive = true)
        }
        val text = raw.toString(Charsets.UTF_8)
        var encrypted = false
        val plain = if (BackupCrypto.isEncrypted(text)) {
            encrypted = true
            if (password.isNullOrBlank()) throw BackupPasswordRequired()
            try {
                BackupCrypto.decrypt(text, password)
            } catch (e: Exception) {
                throw BackupWrongPassword()
            }
        } else text
        if (plain.startsWith(ZIP_PREFIX)) {
            val zip = runCatching { java.util.Base64.getDecoder().decode(plain.removePrefix(ZIP_PREFIX)) }.getOrNull()
                ?: error(ctx.getString(R.string.data_not_hc_backup))
            val z = BackupArchive.readZip(zip) ?: error(ctx.getString(R.string.data_not_hc_backup))
            return DecodedBackup(z.first, z.second, encrypted = encrypted, archive = true)
        }
        return DecodedBackup(plain, emptyMap(), encrypted = encrypted, archive = false)
    }

    /**
     * Restores any backup: plain JSON, encrypted envelope, or ZIP archive (.hcb with photos).
     * Throws [BackupPasswordRequired] when the file is encrypted and no password was given.
     */
    suspend fun restoreAny(
        ctx: Context, uri: Uri, replace: Boolean = false, password: String? = null,
        includeSettings: Boolean = true, beforeChange: (suspend () -> Unit)? = null
    ): String = withContext(Dispatchers.IO) {
        val decoded = decodeBackup(ctx, uri, password)
        restoreFromText(ctx, decoded.jsonText, replace, decoded.photos, includeSettings, beforeChange)
    }

    /**
     * Reads [uri] and returns what the backup contains (row counts, schema, time, photo count) without
     * modifying the database. Local automatic backups use the stored backup password or device key when
     * [password] is not given. Throws [BackupPasswordRequired]/[BackupWrongPassword] like [restoreAny].
     */
    suspend fun preview(ctx: Context, uri: Uri, password: String? = null): BackupPreview = withContext(Dispatchers.IO) {
        val local = runCatching { AutoBackup.isLocal(ctx, uri) }.getOrDefault(false)
        val decoded = try {
            decodeBackup(ctx, uri, password ?: if (local) AutoBackup.localKey(ctx) else null)
        } catch (e: BackupWrongPassword) {
            // Local files encrypted with the user's backup password fall back to that key when none was typed.
            val stored = Tokens(ctx).str("backup_pw")?.takeIf { it.isNotBlank() }
            if (password == null && local && stored != null) decodeBackup(ctx, uri, stored) else throw e
        }
        val root = try {
            Json.parseToJsonElement(decoded.jsonText).jsonObject
        } catch (e: Exception) {
            throw IllegalArgumentException(ctx.getString(R.string.data_not_hc_backup))
        }
        require(root["app"].str() == "HealthCoach") { ctx.getString(R.string.data_not_hc_backup) }
        val schema = (root["schema"] as? JsonPrimitive)?.intOrNull
        require(schema == null || schema <= SCHEMA) { ctx.getString(R.string.data_backup_newer) }
        validateBackupRoot(ctx, root)
        fun count(key: String): Int = (root[key] as? JsonArray)?.size ?: 0
        val changes = previewSettingChanges(ctx, root)
        return@withContext BackupPreview(
            schema = schema,
            exportedAt = (root["exportedAt"] as? JsonPrimitive)?.longOrNull ?: 0L,
            food = count("food"),
            workouts = count("workouts"),
            water = count("water"),
            body = count("body"),
            mealPlan = count("mealPlan"),
            shopping = count("shopping"),
            chats = count("chats"),
            photos = count("photoFiles"),
            isEncrypted = decoded.encrypted,
            isArchive = decoded.archive,
            progressPhotos = if ((root["photoFiles"] as? JsonArray)?.isNotEmpty() == true) count("progressPhotos") else 0,
            changedSettings = changes
        )
    }

    /** Compares targets, profile and settings of a backup with the current phone (read only). */
    private fun previewSettingChanges(ctx: Context, root: JsonObject): List<BackupSettingChange> {
        val t = Tokens(ctx)
        val out = ArrayList<BackupSettingChange>()
        fun short(raw: String): String {
            val one = raw.replace(Regex("\\s+"), " ").trim()
            return if (one.length > 48) one.take(48) + "\u2026" else one
        }
        fun jsonLong(o: JsonObject, k: String): Long? =
            (o[k] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.trim()?.toLongOrNull() }
        fun jsonStr(o: JsonObject, k: String): String? = (o[k] as? JsonPrimitive)?.contentOrNull

        val currentProfile = t.str("profile").orEmpty()
        jsonStr(root, "profile")?.let { backupProfile ->
            if (backupProfile != currentProfile) out += BackupSettingChange("profile", short(currentProfile), short(backupProfile))
        }
        val targetKeys = listOf("t_kcal", "t_protein", "t_carbs", "t_fat", "t_fiber", "t_sugar", "t_sodium")
        (root["targets"] as? JsonObject)?.let { targets ->
            for (k in targetKeys) {
                val backupVal = jsonLong(targets, k) ?: continue
                val currentVal = effectiveLong(t, k)
                if (backupVal != currentVal) out += BackupSettingChange(k, currentVal.toString(), backupVal.toString())
            }
        }
        (root["settings"] as? JsonObject)?.let { settings ->
            for (k in LONG_SETTINGS) {
                if (k in targetKeys) continue
                val backupVal = jsonLong(settings, k) ?: continue
                val currentVal = effectiveLong(t, k)
                if (backupVal != currentVal) out += BackupSettingChange(k, currentVal.toString(), backupVal.toString())
            }
            // Large JSON blobs (recipes, shortcuts, weekly focus...) are data, not settings: keep the list readable.
            val skipStrings = setOf(
                "profile", "recipes_json", "food_shortcuts", "weekly_focus_current", "weekly_focus_prev",
                "min_day_actions", "training_flags", "data_check_hidden"
            ) + LOOK_SETTINGS
            for (k in STRING_SETTINGS) {
                if (k in skipStrings) continue
                val backupVal = jsonStr(settings, k) ?: continue
                val currentVal = t.str(k).orEmpty()
                if (backupVal != currentVal) out += BackupSettingChange(k, short(currentVal), short(backupVal))
            }
        }
        return out.take(30)
    }

    private val ARRAY_KEYS = listOf(
        "daily", "body", "measurements", "workouts", "workoutSets", "dishes", "food", "water", "reports",
        "customFoods", "templates", "threads", "chats", "routines", "fasts", "portions", "mealPlan",
        "shopping", "productCache", "progressPhotos", "photoFiles"
    )

    /** Rejects malformed top-level shapes before preview accepts or a replace-restore wipes local data. */
    private fun validateBackupRoot(ctx: Context, root: JsonObject) {
        val bad = ctx.getString(R.string.data_not_hc_backup)
        for (key in ARRAY_KEYS) {
            val value = root[key] ?: continue
            val arr = value as? JsonArray ?: throw IllegalArgumentException(bad)
            if (arr.any { it !is JsonObject }) throw IllegalArgumentException(bad)
        }
        for (key in listOf("targets", "settings")) {
            val value = root[key] ?: continue
            if (value !is JsonObject) throw IllegalArgumentException(bad)
        }
    }

    /** Reads at most [max] bytes and fails clearly instead of loading an enormous file into memory. */
    private fun readLimited(ctx: Context, input: java.io.InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            if (out.size() + n > max) throw IllegalArgumentException(ctx.getString(R.string.data_file_too_large))
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Keys that belong to the phone, never to the backup file (kept on a replace-restore). */
    private val DEVICE_STRING_KEYS = listOf(
        "ai_key", "ai_base", "ai_model", "ai_image_model", "backup_tree", "backup_pw", "auto_backup_key", "watch_folder", "theme_mode", "theme_color", "theme_design", "text_scale", "text_contrast", "last_meal",
        "wf_seen", "wf_last", "last_sync", "err_hc", "last_grams", "hc_exported_workouts", "briefing_date", "briefing_text",
        "rem_sent_date", "auto_backup_error", "import_history",
        "hc_source", "hc_origins", "hc_sync_detail", "hc_sync_state", "hc_backfill_types", "hc_body_types",
        "hc_source_synced", "hc_exported_body", "update_history", "app_lang"
    )
    private val DEVICE_LONG_KEYS = listOf(
        "onboarded", "hc_export", "hc_backfill", "hc_body_backfill", "last_sync_ms", "auto_backup_last",
        "rem_pause_until", "rem_sent_count", "app_lock", "app_lock_delay",
        "hc_auto_export_workouts", "hc_export_body", "hc_sync_enabled",
        "update_last_check", "update_skip_code", "update_banner_hidden_code", "update_wifi_only"
    )

    /** Tables wiped inside the restore transaction before a replace-restore inserts the backup rows. */
    private val DATA_TABLES = listOf(
        "daily", "body", "workout", "workout_set", "food", "dish", "chat", "chat_thread", "water", "report", "routine",
        "custom_food", "meal_template", "portion", "meal_plan", "shopping_item", "product_cache", "measurement",
        "progress_photo", "fast"
    )

    private fun clearDataTables(db: AppDb) {
        val sql = db.openHelper.writableDatabase
        for (table in DATA_TABLES) sql.execSQL("DELETE FROM \"$table\"")
    }

    private suspend fun restoreFromText(
        ctx: Context, text: String, replace: Boolean, photos: Map<String, ByteArray>,
        includeSettings: Boolean = true, beforeChange: (suspend () -> Unit)? = null
    ): String {
        val root = Json.parseToJsonElement(text).jsonObject
        require(root["app"].str() == "HealthCoach") { ctx.getString(R.string.data_not_hc_backup) }
        val schema = (root["schema"] as? JsonPrimitive)?.intOrNull
        require(schema == null || schema <= SCHEMA) { ctx.getString(R.string.data_backup_newer) }
        validateBackupRoot(ctx, root)
        val appDb = AppDb.get(ctx)
        val dao = appDb.dao()
        // Photos are planned here (paths only); files are written after the database commit succeeded.
        val (photoMap, photoWrites) = planPhotos(ctx, root, photos)
        fun arr(k: String): List<JsonObject> = root[k]?.jsonArray?.map { it.jsonObject } ?: emptyList()
        // Corrupted/tampered backups with impossible dates must never crash date-parsing screens later.
        fun validDate(s: String): Boolean = runCatching { java.time.LocalDate.parse(s) }.isSuccess

        val daily = arr("daily").map {
            Daily(it.s("date"), it.l("steps"), it.d("kcalBurned"), it.l("avgHr"), it.l("minHr"), it.l("maxHr"),
                it.l("sleepMin"), it.l("deepMin"), it.l("remMin"), it.l("lightMin"), it.l("awakeMin"),
                hrvMs = it.d("hrvMs"), spo2 = it.d("spo2"), respRate = it.d("respRate"), restingHr = it.l("restingHr"))
        }.filter { validDate(it.date) }
        val body = arr("body").map {
            Body(it.l("ts"), it.dn("weightKg"), it.dn("fatPct"), it.dn("muscleKg"), it.s("source").ifBlank { "manual" })
        }.filter { it.ts > 0L }
        val measurements = arr("measurements").map {
            Measurement(
                id = it.l("id"), date = it.s("date"), ts = it.l("ts"), waistCm = it.d("waistCm"), hipCm = it.d("hipCm"),
                chestCm = it.d("chestCm"), neckCm = it.d("neckCm"), armCm = it.d("armCm")
            )
        }.filter { validDate(it.date) }
        val workouts = arr("workouts").map {
            Workout(it.l("id"), it.s("date"), it.l("startTs"), it.s("name"), it.s("type"), it.i("durationMin"),
                it.d("distanceKm"), it.d("kcal"), it.d("avgHr"), it.s("description"), it.s("source").ifBlank { "csv" },
                hcId = it.s("hcId").ifBlank { null })
        }.filter { it.id != 0L && validDate(it.date) && it.name.isNotBlank() }
        val workoutSetsByWorkout = arr("workoutSets").mapNotNull { o ->
            val wid = o.l("workoutId"); val ex = o.s("exercise").take(60); val reps = o.i("reps")
            if (wid == 0L || ex.isBlank() || reps !in 1..1000) null else WorkoutSet(
                workoutId = wid, exercise = ex, exerciseIndex = o.i("exerciseIndex").coerceAtLeast(0),
                setIndex = o.i("setIndex").coerceAtLeast(0), weightKg = o.d("weightKg").coerceIn(0.0, 1000.0), reps = reps,
                rpe = o.dn("rpe")?.takeIf { it in 0.0..10.0 },
                warmup = (o["warmup"] as? JsonPrimitive)?.booleanOrNull ?: false
            )
        }.groupBy { it.workoutId }
        val dishes = arr("dishes").map {
            Dish(it.l("id"), it.s("date"), it.s("meal").ifBlank { "snack" }, it.s("name"), it.i("grams"), it.l("createdTs"), it.s("recipe"))
        }.filter { validDate(it.date) && it.name.isNotBlank() }
        val food = arr("food").map {
            Food(id = it.l("id"), date = it.s("date"), text = it.s("text"), kcal = it.d("kcal"), protein = it.d("protein"),
                carbs = it.d("carbs"), fat = it.d("fat"), meal = it.s("meal").ifBlank { "snack" }, fiber = it.d("fiber"),
                sugar = it.d("sugar"), sodium = it.d("sodium"), hcId = it.s("hcId").ifBlank { null }, grams = it.i("grams"),
                planned = (it["planned"] as? JsonPrimitive)?.booleanOrNull ?: false, dishId = it.l("dishId"))
        }.filter { validDate(it.date) && it.text.isNotBlank() }
        val water = arr("water").map {
            WaterEntry(it.l("id"), it.s("date"), it.i("amountMl"), it.l("ts"), it.s("hcId").ifBlank { null })
        }.filter { validDate(it.date) }
        val reports = arr("reports").map {
            Report(it.l("id"), it.s("weekStart"), it.l("createdTs"), it.s("text"), it.s("kind").ifBlank { "weekly" })
        }.filter { validDate(it.weekStart) && it.text.isNotBlank() }
        val custom = arr("customFoods").map {
            CustomFood(it.l("id"), it.s("name"), it.d("kcal"), it.d("protein"), it.d("carbs"), it.d("fat"), it.d("fiber"),
                (it["favorite"] as? JsonPrimitive)?.booleanOrNull ?: true, sugar = it.d("sugar"), sodium = it.d("sodium"))
        }
        val templates = arr("templates").map { MealTemplate(it.l("id"), it.s("name"), it.s("meal"), it.s("items")) }
        val threads = arr("threads").map { ChatThread(it.l("id"), it.s("title"), it.l("createdTs"), it.s("context").ifBlank { "general" }) }
        val chats = arr("chats").map {
            // Only photos restored from a .hcb archive keep an image path. Plain JSON has no photo files, so a
            // restored message never points to a dead or foreign absolute path. Several paths per message
            // are stored newline-separated; all of them must be restored to keep the attachment list.
            val rawPaths = splitImagePaths(it.s("imagePath"))
            val restored = rawPaths.map { p -> photoMap[p] }
            val img = if (rawPaths.isNotEmpty() && restored.all { it != null }) joinImagePaths(restored.filterNotNull()) else null
            Chat(it.l("id"), it.s("role"), it.s("content"), it.l("ts"), it.s("context").ifBlank { "general" },
                it.l("threadId"), img)
        }
        val routines = arr("routines").map { Routine(it.l("id"), it.s("name"), it.l("createdTs"), it.s("items")) }
        val fasts = arr("fasts").map {
            Fast(it.l("id"), it.l("startTs"), it.ln("endTs"), it.i("goalMin").takeIf { g -> g > 0 } ?: 960)
        }
        val portions = arr("portions").map {
            Portion(it.l("id"), it.s("foodKey"), it.s("label"), it.i("grams"))
        }.filter { it.foodKey.isNotBlank() && it.label.isNotBlank() && it.grams > 0 }
        val plan = arr("mealPlan").map {
            PlanEntry(
                id = it.l("id"), date = it.s("date"), meal = it.s("meal").ifBlank { "lunch" }, name = it.s("name"),
                servingsX100 = it.i("servingsX100").takeIf { v -> v > 0 } ?: 100,
                kcal = it.d("kcal"), protein = it.d("protein"), carbs = it.d("carbs"), fat = it.d("fat"),
                fiber = it.d("fiber"), grams = it.i("grams"), recipe = it.s("recipe"), ingredients = it.s("ingredients"),
                sugar = it.d("sugar"), sodium = it.d("sodium")
            )
        }.filter { validDate(it.date) && it.name.isNotBlank() }
        val shopping = arr("shopping").map {
            ShoppingItem(
                id = it.l("id"), name = it.s("name"), amount = it.s("amount"),
                done = (it["done"] as? JsonPrimitive)?.booleanOrNull ?: false,
                createdTs = it.l("createdTs"), fromPlan = (it["fromPlan"] as? JsonPrimitive)?.booleanOrNull ?: false
            )
        }.filter { it.name.isNotBlank() }
        val productCache = arr("productCache").map {
            CachedProduct(
                id = it.l("id"), name = it.s("name"), brand = it.s("brand"), store = it.s("store"), source = it.s("source"),
                kcal100 = it.d("kcal100"), protein100 = it.d("protein100"), carbs100 = it.d("carbs100"), fat100 = it.d("fat100"),
                fiber100 = it.d("fiber100"), sugar100 = it.d("sugar100"), sodium100 = it.d("sodium100"),
                servingG = it.i("servingG"), lastUsedTs = it.l("lastUsedTs")
            )
        }.filter { it.name.isNotBlank() && it.kcal100 > 0.0 }
        // Progress photos only exist again when their image file came back from a .hcb archive.
        val progressPhotos = arr("progressPhotos").mapNotNull { o ->
            val orig = o.s("path").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val restored = photoMap[orig] ?: return@mapNotNull null
            ProgressPhoto(
                id = o.l("id"), date = o.s("date"), ts = o.l("ts"), path = restored, note = o.s("note").take(ProgressPhotos.MAX_NOTE)
            )
        }.filter { validDate(it.date) && it.ts > 0L && it.path.isNotBlank() }

        // Only after the backup was decoded (password checked) and parsed: write the safety copy first.
        beforeChange?.invoke()
        // Device-local settings captured after the safety copy (which may create the device key): keep AI settings,
        // backup folder/password, watched folder, Health Connect export, theme, last meal, sync flags and photo
        // memory when replacing data. Never read them from the file.
        val old = Tokens(ctx)
        val deviceKeep = DEVICE_STRING_KEYS.associateWith { old.str(it) }
        val deviceLong = DEVICE_LONG_KEYS.associateWith { old.long(it) }
        val oldThreadKeys = listOf("thread_general", "thread_nutrition", "thread_training", "thread_health").associateWith { old.long(it) }
        // Every table write runs in one Room transaction: a failure rolls everything back instead of leaving half data.
        appDb.withTransaction {
            if (replace) clearDataTables(appDb)
            dao.restoreDaily(daily); dao.upsertBody(body); dao.restoreMeasurements(measurements); dao.upsertWorkouts(workouts)
            // Structured sets: restore them from the backup, or derive them from the description for older backups.
            if (workouts.isNotEmpty()) {
                dao.deleteSetsForWorkouts(workouts.map { it.id })
                for (w in workouts) {
                    val fromBackup = workoutSetsByWorkout[w.id].orEmpty()
                    val rows = if (fromBackup.isNotEmpty()) rowsFor(w.id, exercisesFromRows(fromBackup))
                    else rowsFor(w.id, exercisesFromDescription(w.description))
                    if (rows.isNotEmpty()) dao.upsertSets(rows)
                }
            }
            dao.restoreDishes(dishes); dao.restoreFood(food)
            dao.restoreWater(water); dao.restoreReports(reports); dao.restoreCustom(custom); dao.restoreTemplates(templates)
            dao.restoreThreads(threads); dao.restoreChats(chats); dao.restoreRoutines(routines); dao.restoreFasts(fasts)
            dao.restorePortions(portions); dao.restorePlan(plan); dao.restoreShopping(shopping); dao.restoreCachedProducts(productCache)
            dao.restoreProgressPhotos(progressPhotos)
        }
        // Settings are written only after the database transaction succeeded, so a failed restore leaves them untouched.
        val t = Tokens(ctx)
        if (replace) {
            t.clear()
            deviceKeep.forEach { (k, v) -> if (v != null) t.put(k, v) }
            deviceLong.forEach { (k, v) -> t.put(k, v) }
            oldThreadKeys.forEach { (k, v) -> if (v > 0L && dao.threadById(v) != null) t.put(k, v) }
            // Local media of the replaced data is removed; restored archive photos are written again below.
            runCatching { File(ctx.filesDir, "chat_images").deleteRecursively() }
            runCatching { File(ctx.filesDir, "chat_files").deleteRecursively() }
            runCatching { File(ctx.filesDir, ProgressPhotos.DIR).deleteRecursively() }
            runCatching { File(ctx.filesDir, LookPhotos.DIR).deleteRecursively() }
            runCatching { File(ctx.cacheDir, "photos").deleteRecursively() }
            runCatching { ctx.getSharedPreferences("live_workout", Context.MODE_PRIVATE).edit().clear().commit() }
        }
        // Write photos only after the transaction succeeded. Replace always rewrites them; merge keeps existing files.
        for (w in photoWrites) {
            if (replace || !w.target.exists()) runCatching { w.target.parentFile?.mkdirs(); w.target.writeBytes(w.data) }
        }
        if (replace || includeSettings) {
            root["profile"].str()?.takeIf { it.isNotBlank() }?.let { t.put("profile", it) }
            root["targets"]?.jsonObject?.let { o ->
                listOf("t_kcal", "t_protein", "t_carbs", "t_fat", "t_fiber", "t_sugar", "t_sodium").forEach { k ->
                    (o[k] as? JsonPrimitive)?.longOrNull?.let { v -> t.put(k, v) }
                }
            }
            root["settings"]?.jsonObject?.let { o ->
                (STRING_SETTINGS + LOOK_SETTINGS).forEach { k ->
                    o[k].str()?.let { v -> t.put(k, if (k in LOOK_SETTINGS) remapLookPhotoPaths(v, photoMap) else v) }
                }
                LONG_SETTINGS.forEach { k -> (o[k] as? JsonPrimitive)?.longOrNull?.let { v -> t.put(k, v) } }
            }
        }
        // The AI action log is not part of backups, and old entries can point to rows overwritten by this restore.
        ActionLog.clear(t)
        // Inline plan/shopping undo must not resurrect rows from before the restore.
        runCatching { com.example.healthcoach.PlanUndo.clear() }
        return ctx.getString(R.string.data_backup_restored, daily.size, food.size, workouts.size, water.size, threads.size)
    }

    private data class PhotoWrite(val target: File, val data: ByteArray)

    /**
     * Resolves archive photos to target files under filesDir (old path -> restored path) and collects the
     * bytes to write after the database commit. Never maps a path outside filesDir.
     */
    private fun planPhotos(ctx: Context, root: JsonObject, photos: Map<String, ByteArray>): Pair<Map<String, String>, List<PhotoWrite>> {
        val map = HashMap<String, String>()
        val writes = ArrayList<PhotoWrite>()
        if (photos.isEmpty()) return map to writes
        val refs = root["photoFiles"]?.jsonArray?.mapNotNull { runCatching { it.jsonObject }.getOrNull() } ?: return map to writes
        val filesDir = runCatching { ctx.filesDir.canonicalFile }.getOrElse { ctx.filesDir }
        refs.forEachIndexed { index, r ->
            val entry = BackupArchive.safeEntry(r.s("entry")) ?: return@forEachIndexed
            val orig = r.s("path")
            val data = photos[entry] ?: return@forEachIndexed
            if (orig.isBlank()) return@forEachIndexed
            val origCanon = runCatching { File(orig).canonicalFile }.getOrNull() ?: return@forEachIndexed
            fun dirOf(name: String) = File(ctx.filesDir, name)
            // A restore from another app id / user profile has paths outside this filesDir. Keep each kind of
            // photo in its own folder so cleanup never deletes restored progress or Look photos.
            val fallbackDir = when {
                origCanon.path.contains("/${LookPhotos.DIR}/") -> dirOf(LookPhotos.DIR)
                origCanon.path.contains("/${ProgressPhotos.DIR}/") -> dirOf(ProgressPhotos.DIR)
                origCanon.path.contains("/chat_files/") -> dirOf("chat_files")
                else -> dirOf("chat_images")
            }
            // Unique fallback name: two archives (or two devices) can carry different files with the
            // same display name; the content hash keeps repeated restores idempotent without collisions.
            val hash = Integer.toHexString(data.contentHashCode())
            val target = if (origCanon.path.startsWith(filesDir.path + File.separator)) origCanon
                else File(fallbackDir, "r${index}_${hash}_${BackupArchive.safeName(origCanon.name)}")
            val canon = runCatching { target.canonicalFile }.getOrNull() ?: return@forEachIndexed
            if (!canon.path.startsWith(filesDir.path + File.separator)) return@forEachIndexed
            map[orig] = canon.path
            writes += PhotoWrite(canon, data)
        }
        return map to writes
    }

    /**
     * Deletes all tables, settings, local chat/photo files and (for "delete all data") local automatic backups.
     * A replace-restore keeps the automatic backups on the phone.
     */
    suspend fun wipeAll(ctx: Context, includeBackups: Boolean = false) = withContext(Dispatchers.IO) {
        AppDb.get(ctx).clearAllTables()
        Tokens(ctx).clear()
        runCatching { File(ctx.filesDir, "chat_images").deleteRecursively() }
        runCatching { File(ctx.filesDir, "chat_files").deleteRecursively() }
        runCatching { File(ctx.filesDir, ProgressPhotos.DIR).deleteRecursively() }
        runCatching { File(ctx.filesDir, LookPhotos.DIR).deleteRecursively() }
        runCatching { File(ctx.cacheDir, "photos").deleteRecursively() }
        runCatching { ctx.getSharedPreferences("live_workout", Context.MODE_PRIVATE).edit().clear().commit() }
        if (includeBackups) {
            runCatching { AutoBackup.folder(ctx).listFiles()?.forEach { it.delete() } }
            // Remove a downloaded update APK as well: it is not user data and can be large.
            runCatching { File(ctx.filesDir, "updates").deleteRecursively() }
        }
    }

    suspend fun exportFoodCsv(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val food = AppDb.get(ctx).dao().allFood()
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        // The trailing id and dishId columns make a re-import update the same rows and keep dishes together.
        val sb = StringBuilder("date,meal,name,kcal,protein_g,carbs_g,fat_g,fiber_g,sugar_g,sodium_mg,grams,planned,dishId,id\n")
        food.forEach { sb.append("${it.date},${it.meal},${q(it.text)},${it.kcal},${it.protein},${it.carbs},${it.fat},${it.fiber},${it.sugar},${it.sodium},${it.grams},${it.planned},${it.dishId},${it.id}\n") }
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(sb.toString().toByteArray()) }
            ?: error(ctx.getString(R.string.data_could_not_open_file))
        ctx.getString(R.string.data_food_csv_exported, food.size)
    }

    /** Share/export recipes (= saved recipes, custom foods + meal templates) as a small JSON file. */
    suspend fun exportRecipesJson(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val dao = AppDb.get(ctx).dao()
        val custom = dao.allCustom(); val templates = dao.allTemplates()
        val saved = recipesGet(Tokens(ctx).str("recipes_json"))
        val root = buildJsonObject {
            put("app", "HealthCoachRecipes"); put("schema", 2); put("exportedAt", System.currentTimeMillis())
            put("customFoods", buildJsonArray {
                custom.forEach { x ->
                    add(buildJsonObject {
                        put("name", x.name); put("kcal", x.kcal); put("protein", x.protein); put("carbs", x.carbs)
                        put("fat", x.fat); put("fiber", x.fiber); put("favorite", x.favorite)
                        put("sugar", x.sugar); put("sodium", x.sodium)
                    })
                }
            })
            put("templates", buildJsonArray {
                templates.forEach { x ->
                    add(buildJsonObject { put("name", x.name); put("meal", x.meal); put("items", x.items) })
                }
            })
            put("savedRecipes", buildJsonArray {
                saved.forEach { r ->
                    add(buildJsonObject {
                        put("name", r.name); put("servings", r.servings); put("kcal", r.kcal); put("protein", r.protein)
                        put("carbs", r.carbs); put("fat", r.fat); put("fiber", r.fiber); put("text", r.text); put("createdTs", r.createdTs)
                        put("sugar", r.sugar); put("sodium", r.sodium)
                    })
                }
            })
        }
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(root.toString().toByteArray()) }
            ?: error(ctx.getString(R.string.data_could_not_open_file))
        ctx.getString(R.string.data_recipes_exported, custom.size, templates.size)
    }

    /** Imports recipes JSON; entries with an existing name are skipped (no duplicates). */
    suspend fun importRecipesJson(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val text = ctx.contentResolver.openInputStream(uri)?.use { readLimited(ctx, it, 8 * 1024 * 1024).toString(Charsets.UTF_8) }
            ?: error(ctx.getString(R.string.data_could_not_open_file))
        val root = Json.parseToJsonElement(text).jsonObject
        require(root["app"].str() == "HealthCoachRecipes" || root["app"].str() == "HealthCoach") { ctx.getString(R.string.data_not_hc_recipe_file) }
        val dao = AppDb.get(ctx).dao()
        val existingFoods = dao.allCustom().map { it.name.lowercase(Locale.ROOT) }.toMutableSet()
        val existingTemplates = dao.allTemplates().map { it.name.lowercase(Locale.ROOT) }.toMutableSet()
        var addedFoods = 0; var addedTemplates = 0; var addedRecipes = 0; var skipped = 0
        arr(root, "customFoods").forEach { o ->
            val name = o.s("name").trim()
            if (name.isBlank() || !existingFoods.add(name.lowercase(Locale.ROOT))) { skipped++; return@forEach }
            dao.addCustom(CustomFood(
                name = name, kcal = o.d("kcal"), protein = o.d("protein"), carbs = o.d("carbs"), fat = o.d("fat"),
                fiber = o.d("fiber"), favorite = (o["favorite"] as? JsonPrimitive)?.booleanOrNull ?: true,
                sugar = o.d("sugar"), sodium = o.d("sodium")
            ))
            addedFoods++
        }
        arr(root, "templates").forEach { o ->
            val name = o.s("name").trim()
            if (name.isBlank() || o.s("items").isBlank() || !existingTemplates.add(name.lowercase(Locale.ROOT))) { skipped++; return@forEach }
            dao.addTemplate(MealTemplate(name = name, meal = o.s("meal").ifBlank { "snack" }, items = o.s("items")))
            addedTemplates++
        }
        // Saved recipes (with servings and full text) are stored in Tokens; merge by name.
        // Parse and store the list once instead of rewriting the whole JSON for every recipe.
        val recipes = recipesGet(Tokens(ctx).str("recipes_json")).toMutableList()
        arr(root, "savedRecipes").forEach { o ->
            val name = o.s("name").trim()
            if (name.isBlank() || recipes.any { it.name.equals(name, ignoreCase = true) }) { skipped++; return@forEach }
            recipes += SavedRecipe(
                name = name, servings = o.i("servings").takeIf { it > 0 } ?: 1, kcal = o.d("kcal"), protein = o.d("protein"),
                carbs = o.d("carbs"), fat = o.d("fat"), fiber = o.d("fiber"), text = o.s("text"),
                createdTs = o.l("createdTs").takeIf { it > 0 } ?: System.currentTimeMillis(),
                sugar = o.d("sugar"), sodium = o.d("sodium")
            )
            addedRecipes++
        }
        if (addedRecipes > 0) Tokens(ctx).put("recipes_json", recipesPut(recipes))
        ctx.getString(R.string.backup2_recipes_imported, addedFoods, addedTemplates, addedRecipes, skipped)
    }

    private fun arr(root: JsonObject, k: String): List<JsonObject> =
        root[k]?.jsonArray?.map { it.jsonObject } ?: emptyList()

    suspend fun exportWorkoutsCsv(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val dao = AppDb.get(ctx).dao()
        val workouts = dao.allWorkoutsList().sortedBy { it.startTs }
        val setsByWorkout = runCatching { dao.allSets() }.getOrDefault(emptyList()).groupBy { it.workoutId }
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        // Trailing id, structured sets, start timestamp and distance columns allow a complete round-trip.
        val sb = StringBuilder("Date,Name,Type,Duration_min,Calories,Avg_hr,Description,Source,id,Sets,Start_ts,Distance_km\n")
        workouts.forEach {
            val rows = setsByWorkout[it.id].orEmpty()
            val setsText = if (rows.isEmpty()) "" else
                exercisesToDescription(exercisesFor(it, rows)).replace("\n", "; ")
            sb.append("${it.date},${q(it.name)},${q(it.type)},${it.durationMin},${it.kcal.pnum()},${it.avgHr.pnum()},${q(it.description)},${it.source},${it.id},${q(setsText)},${it.startTs},${it.distanceKm.pnum()}\n")
        }
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(sb.toString().toByteArray()) }
            ?: error(ctx.getString(R.string.data_could_not_open_file))
        ctx.getString(R.string.data_workouts_csv_exported, workouts.size)
    }
}
