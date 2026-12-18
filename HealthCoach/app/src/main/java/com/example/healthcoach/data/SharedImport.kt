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
            val dur = objNum(o, "durationMin", "duration", "minutes")?.toInt() ?: 0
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

    private fun plainText(text: String): Workout {
        val date = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val first = text.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: "Workout"
        val start = System.currentTimeMillis()
        return Workout(
            id = stableId("text|${text.trim().take(500)}"), date = date.toString(), startTs = start,
            name = first.take(60), type = "WeightTraining", durationMin = 0, distanceKm = 0.0, kcal = 0.0,
            avgHr = 0.0, description = text.trim().take(2000), source = "liftoff"
        )
    }

    /** Result of one shared-file import, with counts so callers do not depend on the message text. */
    data class ImportSummary(val added: Int, val updated: Int, val message: String)

    /** Imports shared text/JSON/CSV into the workout table. Returns a user-facing summary. */
    suspend fun importInto(ctx: Context, text: String): String = importSummary(ctx, text).message

    suspend fun importSummary(ctx: Context, text: String): ImportSummary {
        val raw = text.trim()
        if (raw.isEmpty()) return ImportSummary(0, 0, ctx.getString(R.string.data_nothing_to_import))
        val dao = AppDb.get(ctx).dao()
        val workouts: List<Workout> = when {
            raw.startsWith("{") || raw.startsWith("[") -> fromJson(raw)
            else -> {
                val lines = raw.lines().filter { it.isNotBlank() }
                val delim = listOf(',', ';', '\t').maxByOrNull { d -> lines.firstOrNull().orEmpty().count { it == d } } ?: ','
                val looksCsv = lines.size >= 2 && lines.first().count { it == delim } >= 2 &&
                    (lines.first().lowercase().contains("date") || lines.first().lowercase().contains("datum") ||
                        lines.first().lowercase().contains("exercise") || lines.first().lowercase().contains("workout") ||
                        Regex("\\d{1,4}[-./]\\d{1,2}[-./]\\d{1,4}").containsMatchIn(lines[1]))
                val csv = if (looksCsv) CsvImporter.parseText(raw, ctx) else null
                if (csv != null && csv.workouts.isNotEmpty()) csv.workouts
                else listOf(plainText(raw))
            }
        }
        if (workouts.isEmpty()) return ImportSummary(0, 0, ctx.getString(R.string.data_share_no_workouts))
        val existing = dao.allWorkoutsList().map { it.id }.toSet()
        val added = workouts.count { it.id !in existing }
        dao.upsertWorkouts(workouts)
        val updated = workouts.size - added
        return ImportSummary(added, updated, ctx.getString(R.string.data_liftoff_import, added, updated))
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

    private fun children(cr: ContentResolver, tree: Uri): List<Triple<String, String, Long>> {
        val out = mutableListOf<Triple<String, String, Long>>()
        val rootDoc = DocumentsContract.getTreeDocumentId(tree)
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootDoc)
        cr.query(
            uri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            ),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val name = c.getString(1) ?: continue
                val modified = c.getLong(2)
                val mime = c.getString(3).orEmpty()
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) out += children(cr, tree) // flat fallback below
                else out += Triple(id, name, modified)
            }
        }
        return out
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
            val text = runCatching { cr.openInputStream(docUri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } }.getOrNull()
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
