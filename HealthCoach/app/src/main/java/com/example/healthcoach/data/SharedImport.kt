package com.example.healthcoach.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.util.Locale
import com.example.healthcoach.R
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * Best-effort LiftOff import from a shared text/JSON/CSV file or a watched folder.
 * LiftOff has no public API, so the app accepts share-sheet text, CSV exports and JSON exports.
 */
object SharedImport {
    private val ISO_DATE = DateTimeFormatter.ofPattern("yyyy-M-d")
    private val DT_FORMATS = listOf("yyyy-M-d H:mm", "yyyy-M-d H:mm:ss", "d.M.yyyy H:mm")

    private fun stableId(tag: String): Long = (1L shl 41) + (tag.hashCode().toLong() and 0xFFFFFFFFL)

    private fun parseDate(s: String?): LocalDate? {
        val t = s?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { Instant.parse(t).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
            ?: runCatching { LocalDate.parse(t.take(10), ISO_DATE) }.getOrNull()
            ?: DT_FORMATS.firstNotNullOfOrNull { f ->
                runCatching { LocalDateTime.parse(t, DateTimeFormatter.ofPattern(f)).toLocalDate() }.getOrNull()
            }
    }

    /** Full date and time of day when the export has one (ISO instant, offset time or local date-time). */
    private fun parseDateTime(s: String?): LocalDateTime? {
        val t = s?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        runCatching { Instant.parse(t).atZone(ZoneId.systemDefault()).toLocalDateTime() }.getOrNull()?.let { return it }
        runCatching { OffsetDateTime.parse(t).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime() }.getOrNull()?.let { return it }
        runCatching { LocalDateTime.parse(t, DateTimeFormatter.ISO_LOCAL_DATE_TIME) }.getOrNull()?.let { return it }
        DT_FORMATS.firstNotNullOfOrNull { f ->
            runCatching { LocalDateTime.parse(t, DateTimeFormatter.ofPattern(f)) }.getOrNull()
        }?.let { return it }
        return parseDate(t)?.atTime(12, 0)
    }

    /** Duration in minutes: explicit minute fields win; seconds fields or implausible large numbers are converted. */
    private fun jsonDurationMinutes(o: JsonObject): Int {
        objNum(o, "durationMin", "durationMinutes", "minutes")?.let { return it.roundToInt().coerceIn(0, 1440) }
        objNum(o, "durationSeconds", "duration_seconds")?.let { return (it / 60.0).roundToInt().coerceIn(0, 1440) }
        val d = objNum(o, "duration") ?: return 0
        val unit = objStr(o, "durationUnit", "duration_unit")?.lowercase(Locale.ROOT).orEmpty()
        val seconds = d > 600 || unit.startsWith("sec") || unit.startsWith("s")
        return (if (seconds) d / 60.0 else d).roundToInt().coerceIn(0, 1440)
    }

    private fun objStr(o: JsonObject, vararg keys: String): String? {
        for (k in keys) {
            val v = o[k] as? JsonPrimitive ?: continue
            v.contentOrNull?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun objNum(o: JsonObject, vararg keys: String): Double? {
        for (k in keys) {
            val v = o[k] as? JsonPrimitive ?: continue
            v.doubleOrNull?.let { return it }
            v.contentOrNull?.replace(',', '.')?.toDoubleOrNull()?.let { return it }
        }
        return null
    }

    /** App marker of a JSON file: "HealthCoach" (backup), "HealthCoachRecipes" (recipes) or null. */
    internal fun jsonApp(text: String): String? {
        val root = runCatching { Json.parseToJsonElement(text.trim().removePrefix("\uFEFF")) as? JsonObject }.getOrNull() ?: return null
        return objStr(root, "app")
    }

    private fun hasNameAndWhen(o: JsonObject): Boolean =
        objStr(o, "name", "title", "workout", "workoutName", "routine") != null &&
            (objStr(o, "date", "startTime", "startedAt", "start", "timestamp", "createdAt") != null ||
                objNum(o, "duration", "durationMin", "minutes") != null)

    /** Workout-ish evidence so recipe, dish or meal-plan rows (name + date) are never read as workouts. */
    private fun workoutEvidence(o: JsonObject): Boolean =
        objStr(o, "type", "sport", "workoutType", "sportType", "source") != null ||
            o["exercises"] != null || o["sets"] != null || o["workoutSets"] != null ||
            o["startTs"] != null ||
            objNum(o, "avgHr", "averageHeartRate") != null ||
            objNum(o, "distanceKm", "distance_km", "distance") != null ||
            objNum(o, "durationMin", "durationMinutes", "durationSeconds", "duration_seconds", "duration", "minutes") != null ||
            objStr(o, "startTime", "startedAt", "start", "timestamp", "createdAt") != null

    private fun collectWorkoutObjects(el: JsonElement, out: MutableList<JsonObject>, strict: Boolean = true) {
        when (el) {
            is JsonObject -> {
                if (hasNameAndWhen(el) && (!strict || workoutEvidence(el))) out += el
                el.values.forEach { collectWorkoutObjects(it, out, strict) }
            }
            is JsonArray -> el.forEach { collectWorkoutObjects(it, out, strict) }
            else -> {}
        }
    }

    private fun fromJson(text: String): List<Workout> {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: return emptyList()
        val objs = mutableListOf<JsonObject>()
        // An object with an explicit "workouts" array only contributes objects from that array.
        val workoutsArray = (root as? JsonObject)?.get("workouts") as? JsonArray
        if (workoutsArray != null) collectWorkoutObjects(workoutsArray, objs, strict = false)
        else collectWorkoutObjects(root, objs, strict = true)
        val zone = ZoneId.systemDefault()
        val keyCounts = HashMap<String, Int>()
        return objs.mapNotNull { o ->
            val name = objStr(o, "name", "title", "workout", "workoutName", "routine") ?: return@mapNotNull null
            val dt = parseDateTime(objStr(o, "date", "startTime", "startedAt", "start", "timestamp", "createdAt"))
                ?: LocalDate.now().atTime(12, 0)
            val date = dt.toLocalDate()
            val dur = jsonDurationMinutes(o)
            val kcal = objNum(o, "kcal", "calories", "energy") ?: 0.0
            val notes = buildString {
                objStr(o, "description", "notes", "comment")?.let { append(it) }
                val ex = o["exercises"]
                if (ex is JsonArray) {
                    ex.forEach { e ->
                        val eo = e as? JsonObject ?: return@forEach
                        val en = objStr(eo, "name", "exercise") ?: return@forEach
                        val sets = eo["sets"]
                        if (sets is JsonArray) {
                            val txt = sets.mapNotNull { s ->
                                val so = s as? JsonObject ?: return@mapNotNull null
                                val w = objNum(so, "weight", "kg", "load")
                                val r = objNum(so, "reps", "repetitions")?.toInt()
                                val setType = objStr(so, "set_type", "setType", "type")?.lowercase(Locale.ROOT).orEmpty()
                                val warmup = setType.contains("warm")
                                val rpe = objNum(so, "rpe")?.takeIf { isValidRpe(it) }
                                val base = if (w != null && r != null) "${fmtW(w)}x$r" else r?.let { "$it reps" }
                                base?.plus(setMetaSuffix(SetEntry(if (w != null && w > 0) w else 0.0, r ?: 0, rpe, warmup)))
                            }.joinToString(", ")
                            if (txt.isNotBlank()) append(if (isNotEmpty()) "; " else "").append("$en: $txt")
                        }
                    }
                }
            }.take(2000)
            val start = dt.atZone(zone).toInstant().toEpochMilli()
            val keyBase = "json|$start|$name"
            val occ = keyCounts.getOrPut(keyBase) { 0 }
            keyCounts[keyBase] = occ + 1
            Workout(
                id = stableId(if (occ == 0) keyBase else "$keyBase#$occ"), date = date.toString(), startTs = start, name = name.take(80),
                type = objStr(o, "type", "sport") ?: "WeightTraining", durationMin = dur,
                distanceKm = (objNum(o, "distanceKm", "distance", "distance_km") ?: 0.0).coerceIn(0.0, 1000.0),
                kcal = kcal, avgHr = objNum(o, "avgHr", "averageHeartRate") ?: 0.0, description = notes,
                source = "liftoff"
            )
        }
    }

    private val TEXT_DATE = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b|\b(\d{1,2})\.(\d{1,2})\.(\d{4})\b""")
    private val TEXT_TIME = Regex("""\b\d{1,2}:\d{2}(?::\d{2})?\b""")

    /** First valid date in shared plain text (ISO "2026-12-15" or "15.12.2026"), if any. */
    private fun dateFromText(text: String): LocalDate? {
        for (m in TEXT_DATE.findAll(text)) {
            val g = m.groupValues
            val d = if (g[1].isNotEmpty()) runCatching { LocalDate.of(g[1].toInt(), g[2].toInt(), g[3].toInt()) }.getOrNull()
            else runCatching { LocalDate.of(g[6].toInt(), g[5].toInt(), g[4].toInt()) }.getOrNull()
            if (d != null && d.year in 2000..2100) return d
        }
        return null
    }

    /** Plain-text share fallback: only text with recognised exercise sets ("Bench Press: 80x8") becomes a workout. */
    private fun workoutFromText(text: String, defaultName: String): Workout? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || parseWorkout(trimmed).exercises.isEmpty()) return null
        val date = dateFromText(trimmed) ?: LocalDate.now()
        val lines = trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() }
        // The workout name is the first line that is not an exercise set; dates/times inside it are dropped
        // ("Push day 15.12.2026 18:30" -> "Push day"), and pure date/time lines leave nothing to use.
        val nameLine = lines.asSequence()
            .map { it.replace(TEXT_DATE, " ").replace(TEXT_TIME, " ").trim(' ', ',', ';', '-', '|', '\u00B7') }
            .firstOrNull { it.isNotEmpty() && parseWorkout(it).exercises.isEmpty() }
            ?.take(60) ?: defaultName
        val start = if (date == LocalDate.now()) System.currentTimeMillis()
        else date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return Workout(
            id = stableId("text|${trimmed.take(500)}"), date = date.toString(), startTs = start,
            name = nameLine.take(60), type = "WeightTraining", durationMin = 0, distanceKm = 0.0, kcal = 0.0,
            avgHr = 0.0, description = trimmed.take(2000), source = "liftoff"
        )
    }

    private fun looksLikeCsv(raw: String): Boolean {
        val lines = raw.lines().filter { it.isNotBlank() }.take(20)
        if (lines.size < 2) return false
        val headerWords = listOf(
            "date", "datum", "day", "exercise", "workout", "food", "meal", "kcal", "calorie", "energy", "protein", "carbs", "group"
        )
        val dateRx = Regex("\\d{1,4}[-./]\\d{1,2}[-./]\\d{1,4}")
        // The header row may follow a short preamble (e.g. "Export from Cronometer"), as in the CSV importers.
        for (i in 0 until minOf(lines.size - 1, 15)) {
            val line = lines[i]
            val delim = listOf(',', ';', '\t').maxByOrNull { d -> line.count { it == d } } ?: continue
            if (line.count { it == delim } < 2) continue
            val lower = line.lowercase(Locale.ROOT)
            if (headerWords.any { lower.contains(it) } || dateRx.containsMatchIn(lines[i + 1])) return true
        }
        return false
    }

    private suspend fun saveWorkouts(dao: HealthDao, ctx: Context, workouts: List<Workout>): ImportSummary {
        val existing = dao.allWorkoutsList().map { it.id }.toSet()
        val added = workouts.count { it.id !in existing }
        Repo.saveWorkouts(ctx, workouts)
        val updated = workouts.size - added
        return ImportSummary(added, updated, ctx.getString(R.string.data_liftoff_import, added, updated), "workout")
    }

    /** Result of one shared-file import, with counts so callers do not depend on the message text. */
    data class ImportSummary(val added: Int, val updated: Int, val message: String, val kind: String = "")

    /** Workout objects from a JSON export (also used by the history file import). */
    internal fun parseJsonWorkouts(text: String): List<Workout> = fromJson(text)

    /** Strict plain-text fallback: one workout when the text contains recognised exercise sets. */
    internal fun parsePlainWorkout(text: String, defaultName: String): Workout? = workoutFromText(text, defaultName)

    /** Imports shared text/JSON/CSV into the workout table. Returns a user-facing summary. */
    suspend fun importInto(ctx: Context, text: String): String = importSummary(ctx, text).message

    suspend fun importSummary(ctx: Context, text: String): ImportSummary {
        val raw = text.trim()
        if (raw.isEmpty()) return ImportSummary(0, 0, ctx.getString(R.string.data_nothing_to_import))
        val dao = AppDb.get(ctx).dao()
        if (raw.startsWith("{") || raw.startsWith("[")) {
            when (jsonApp(raw)) {
                "HealthCoach" -> return ImportSummary(0, 0, ctx.getString(R.string.fs_json_backup_file))
                "HealthCoachRecipes" -> return ImportSummary(0, 0, ctx.getString(R.string.fs_json_recipes_file))
            }
            val workouts = fromJson(raw)
            if (workouts.isEmpty()) return ImportSummary(0, 0, ctx.getString(R.string.data_share_no_workouts))
            return saveWorkouts(dao, ctx, workouts)
        }
        if (looksLikeCsv(raw)) {
            // The router detects food tables (Cronometer, own export) first, then workout exports by their headers.
            return when (val p = CsvImport.parse(ctx, raw)) {
                is CsvImport.Parsed.Foods -> {
                    val existing = dao.allFood().map { it.id }.toSet()
                    val added = p.result.foods.count { it.id !in existing }
                    Repo.saveFoods(ctx, p.result.foods)
                    val updated = p.result.foods.size - added
                    ImportSummary(added, updated, ctx.getString(R.string.data_food_import_summary, added, updated), "food")
                }
                is CsvImport.Parsed.Workouts -> saveWorkouts(dao, ctx, p.result.workouts)
                // A recognised food table without usable rows (e.g. Cronometer servings.csv without nutrients)
                // or an unknown table returns its explanation instead of importing something wrong.
                is CsvImport.Parsed.None -> ImportSummary(0, 0, p.note)
            }
        }
        val workout = workoutFromText(raw, ctx.getString(R.string.data_default_workout_name))
            ?: return ImportSummary(0, 0, ctx.getString(R.string.data_share_no_workouts))
        return saveWorkouts(dao, ctx, listOf(workout))
    }
}

/**
 * Imports new CSV/JSON/text export files from a user-chosen SAF folder (e.g. Downloads/LiftOff).
 * Runs only when the user taps "Check folder now" in Settings; there is no background job.
 */
object WatchFolder {
    private fun listFiles(cr: ContentResolver, tree: Uri): List<Pair<Uri, Pair<String, Long>>> {
        val out = mutableListOf<Pair<Uri, Pair<String, Long>>>()
        val rootDoc = DocumentsContract.getTreeDocumentId(tree)
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootDoc)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        runCatching {
            cr.query(uri, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val name = c.getString(1).orEmpty()
                    val modified = c.getLong(2)
                    val mime = c.getString(3).orEmpty()
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        // only one level of subfolders (commonly "exports" or "LiftOff")
                        val sub = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
                        cr.query(sub, cols, null, null, null)?.use { sc ->
                            while (sc.moveToNext()) {
                                val sid = sc.getString(0)
                                val sname = sc.getString(1).orEmpty()
                                val smod = sc.getLong(2)
                                val smime = sc.getString(3).orEmpty()
                                if (smime != DocumentsContract.Document.MIME_TYPE_DIR)
                                    out += DocumentsContract.buildDocumentUriUsingTree(tree, sid) to (sname to smod)
                            }
                        }
                    } else if (id.isNotBlank()) out += DocumentsContract.buildDocumentUriUsingTree(tree, id) to (name to modified)
                }
            }
        }
        return out
    }

    suspend fun scan(ctx: Context, tree: Uri): String {
        val t = Tokens(ctx)
        val seen = t.str("wf_seen").orEmpty().split('\n').filter { it.isNotBlank() }.toMutableSet()
        val cr = ctx.contentResolver
        var imported = 0
        for ((docUri, meta) in listFiles(cr, tree)) {
            val (name, modified) = meta
            val lower = name.lowercase(Locale.ROOT)
            if (!(lower.endsWith(".csv") || lower.endsWith(".json") || lower.endsWith(".txt"))) continue
            val key = "${docUri}:$modified"
            if (key in seen) continue
            // Encoding-aware (UTF-8/UTF-16/Windows-1252) and size-limited like the manual CSV import.
            val text = CsvText.read(cr, docUri, 4 * 1024 * 1024)
            if (text.isNullOrBlank()) continue
            val res = runCatching { SharedImport.importSummary(ctx, text) }.getOrNull() ?: continue
            // Only files that really wrote rows count as imported; empty or explained files are not new data.
            if (res.added > 0 || res.updated > 0) imported++
            seen += key
        }
        if (seen.size > 500) {
            val keep = seen.toList().takeLast(300).toSet()
            seen.clear(); seen += keep
        }
        t.put("wf_seen", seen.joinToString("\n"))
        return when {
            imported == 0 -> ""
            imported == 1 -> ctx.getString(R.string.data_watched_folder_one)
            else -> ctx.getString(R.string.data_watched_folder_many, imported)
        }
    }
}
