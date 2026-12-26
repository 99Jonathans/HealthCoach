package com.example.healthcoach.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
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
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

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

    private fun collectWorkoutObjects(el: JsonElement, out: MutableList<JsonObject>) {
        when (el) {
            is JsonObject -> {
                if (objStr(el, "name", "title", "workout", "workoutName", "routine") != null &&
                    (objStr(el, "date", "startTime", "startedAt", "start", "timestamp", "createdAt") != null ||
                        objNum(el, "duration", "durationMin", "minutes") != null)
                ) out += el
                el.values.forEach { collectWorkoutObjects(it, out) }
            }
            is JsonArray -> el.forEach { collectWorkoutObjects(it, out) }
            else -> {}
        }
    }

    private fun fromJson(text: String): List<Workout> {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: return emptyList()
        val objs = mutableListOf<JsonObject>()
        collectWorkoutObjects(root, objs)
        val zone = ZoneId.systemDefault()
        return objs.mapNotNull { o ->
            val name = objStr(o, "name", "title", "workout", "workoutName", "routine") ?: return@mapNotNull null
            val date = parseDate(objStr(o, "date", "startTime", "startedAt", "start", "timestamp", "createdAt")) ?: LocalDate.now()
            val dur = (objNum(o, "durationMin", "duration", "minutes")?.toInt() ?: 0).coerceIn(0, 600)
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
                                if (w != null && r != null) "${fmtW(w)}x$r" else r?.let { "$it reps" }
                            }.joinToString(", ")
                            if (txt.isNotBlank()) append(if (isNotEmpty()) "; " else "").append("$en: $txt")
                        }
                    }
                }
            }.take(2000)
            val start = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            Workout(
                id = stableId("json|$date|$name"), date = date.toString(), startTs = start, name = name.take(80),
                type = objStr(o, "type", "sport") ?: "WeightTraining", durationMin = dur, distanceKm = 0.0,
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
            val lower = line.lowercase()
            if (headerWords.any { lower.contains(it) } || dateRx.containsMatchIn(lines[i + 1])) return true
        }
        return false
    }

    private suspend fun saveWorkouts(dao: HealthDao, ctx: Context, workouts: List<Workout>): ImportSummary {
        val existing = dao.allWorkoutsList().map { it.id }.toSet()
        val added = workouts.count { it.id !in existing }
        Repo.saveWorkouts(ctx, workouts)
        val updated = workouts.size - added
        return ImportSummary(added, updated, ctx.getString(R.string.data_liftoff_import, added, updated))
    }

    /** Result of one shared-file import, with counts so callers do not depend on the message text. */
    data class ImportSummary(val added: Int, val updated: Int, val message: String)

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
                    ImportSummary(added, updated, ctx.getString(R.string.data_food_import_summary, added, updated))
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

/** Imports new CSV/JSON/text export files dropped into a user-chosen SAF folder (e.g. Downloads/LiftOff). */
object WatchFolder {
    private const val WORK = "liftoff_watch"

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<WatchFolderWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun cancel(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }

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
        var files = 0
        for ((docUri, meta) in listFiles(cr, tree)) {
            val (name, modified) = meta
            val lower = name.lowercase()
            if (!(lower.endsWith(".csv") || lower.endsWith(".json") || lower.endsWith(".txt"))) continue
            val key = "${docUri}:$modified"
            if (key in seen) continue
            // Encoding-aware (UTF-8/UTF-16/Windows-1252) and size-limited like the manual CSV import.
            val text = CsvText.read(cr, docUri, 4 * 1024 * 1024)
            if (text.isNullOrBlank()) continue
            val res = runCatching { SharedImport.importSummary(ctx, text) }.getOrNull() ?: continue
            if (res.added > 0 || res.updated > 0) imported++
            files++
            seen += key
        }
        if (seen.size > 500) {
            val keep = seen.toList().takeLast(300).toSet()
            seen.clear(); seen += keep
        }
        t.put("wf_seen", seen.joinToString("\n"))
        return when {
            files == 0 -> ""
            imported == 1 -> ctx.getString(R.string.data_watched_folder_one)
            else -> ctx.getString(R.string.data_watched_folder_many, imported)
        }
    }
}

class WatchFolderWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = try {
        val c = applicationContext
        val tree = Tokens(c).str("watch_folder")?.let { Uri.parse(it) }
        if (tree != null) {
            val msg = WatchFolder.scan(c, tree)
            if (msg.isNotEmpty()) Tokens(c).put("wf_last", msg)
        }
        Result.success()
    } catch (e: Exception) {
        Result.retry()
    }
}
