package com.example.healthcoach.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Exports Health Coach workouts in the two CSV layouts the LiftOff app (com.gymbros.app) imports
 * from Strong and Hevy. LiftOff has no public API and no Health Connect support, so the bridge is a
 * file: LiftOff -> Settings -> Import -> pick the CSV written here.
 *
 * Both builders are pure functions (unit-tested); [autoExport] writes the Strong layout to
 * `Download/HealthCoach/liftoff-import.csv` after workouts change when the user leaves auto export on.
 */
object LiftOffExport {
    /** Token that switches auto export on/off: unset = on, 1 = on, 0 = off. */
    const val AUTO_TOKEN = "liftoff_auto"
    /** Epoch ms of the last successful auto export (device-local). */
    const val LAST_AT_TOKEN = "liftoff_export_at"
    /** Display path of the last successful auto export (device-local). */
    const val LAST_PATH_TOKEN = "liftoff_export_path"
    const val AUTO_FILE_NAME = "liftoff-import.csv"
    const val AUTO_RELATIVE_PATH = "Download/HealthCoach"
    const val AUTO_DISPLAY_PATH = "$AUTO_RELATIVE_PATH/$AUTO_FILE_NAME"

    const val STRONG_HEADER =
        "Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,Workout Notes,RPE"
    const val HEVY_HEADER =
        "title,start_time,end_time,description,exercise_title,superset_id,exercise_notes,set_index,set_type,weight_kg,reps,distance_km,duration_seconds,rpe"

    private val STRONG_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
    private val HEVY_DT = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)

    private fun num(v: Double): String {
        if (v == 0.0) return "0"
        return BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()
    }

    /** RFC 4180 text cell: always quoted, embedded quotes doubled; empty strings stay empty. */
    private fun text(s: String): String {
        val clean = s.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ').trim()
        if (clean.isEmpty()) return ""
        return "\"" + clean.replace("\"", "\"\"") + "\""
    }

    /** Strong duration tokens: "45m", "2h 38m", "3h", empty for 0 minutes. */
    fun durationText(minutes: Int): String {
        val m = minutes.coerceIn(0, 600)
        if (m <= 0) return ""
        val h = m / 60
        val rest = m % 60
        return when {
            h > 0 && rest > 0 -> "${h}h ${rest}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    /** Free-text notes of a workout (generated exercise lines from the description are left out). */
    private fun notesOf(w: Workout): String =
        parseWorkout(w.description).notes.trim().take(500)

    private class ExportWorkout(val w: Workout, val exercises: List<WorkoutExercise>)

    private val CARDIO_TYPES = setOf("Run", "Ride", "Walk", "Swim", "Rowing", "Hike", "HIIT", "Cardio")

    /** True for cardio workouts; they carry distance/seconds even without strength sets. */
    private fun isCardio(w: Workout): Boolean = w.distanceKm > 0.0 || w.type in CARDIO_TYPES

    /** Exportable workouts in a stable order; strength workouts without sets and plain notes are skipped. */
    private fun exportWorkouts(workouts: List<Workout>, setsByWorkout: Map<Long, List<WorkoutSet>>): List<ExportWorkout> =
        workouts.sortedWith(compareBy<Workout> { it.startTs }.thenBy { it.date }.thenBy { it.id })
            .mapNotNull { w ->
                val exercises = exercisesFor(w, setsByWorkout[w.id].orEmpty())
                    .mapNotNull { e ->
                        val sets = e.sets.filter { it.reps > 0 || it.weight > 0.0 }
                        if (e.name.isBlank() || sets.isEmpty()) null else WorkoutExercise(e.name, sets)
                    }
                val exported = if (exercises.isNotEmpty()) exercises else if (isCardio(w)) {
                    // Cardio without strength sets: one row per workout with distance and seconds.
                    listOf(WorkoutExercise(w.name.ifBlank { "Cardio" }.take(60), listOf(SetEntry(0.0, 0))))
                } else emptyList()
                if (exported.isEmpty()) null else ExportWorkout(w, exported)
            }

    /**
     * Strong app CSV layout (one row per set), which LiftOff imports via Settings -> Import.
     * Dates are local `yyyy-MM-dd HH:mm:ss`, weights in kg, bodyweight sets use weight 0.
     */
    fun strongCsv(
        workouts: List<Workout>, setsByWorkout: Map<Long, List<WorkoutSet>>, zone: ZoneId = ZoneId.systemDefault()
    ): String {
        val sb = StringBuilder(STRONG_HEADER).append('\n')
        for (ew in exportWorkouts(workouts, setsByWorkout)) {
            val w = ew.w
            val start = Instant.ofEpochMilli(w.startTs).atZone(zone).format(STRONG_DT)
            val duration = durationText(w.durationMin)
            val notes = notesOf(w)
            val name = w.name.ifBlank { "Workout" }
            // Cardio workouts carry their distance and length in the Distance/Seconds columns.
            val distance = if (w.distanceKm > 0.0) num(w.distanceKm.coerceIn(0.0, 1000.0)) else ""
            val seconds = if (w.distanceKm > 0.0 && w.durationMin > 0) (w.durationMin.coerceIn(0, 1440) * 60).toString() else ""
            for (ex in ew.exercises) {
                var order = 0
                for (s in ex.sets) {
                    if (s.reps <= 0 && s.weight <= 0.0 && !isCardio(ew.w)) continue
                    order++
                    sb.append(start).append(',')
                        .append(text(name)).append(',')
                        .append(duration).append(',')
                        .append(text(ex.name)).append(',')
                        .append(order).append(',')
                        .append(num(s.weight.coerceIn(0.0, 1000.0))).append(',')
                        .append(s.reps.coerceIn(0, 1000)).append(',')
                        .append(distance).append(',') // Distance
                        .append(seconds).append(',') // Seconds
                        .append(if (s.warmup) "Warm-up" else "").append(',') // Notes (set note)
                        .append(text(notes)).append(',')
                        .append(s.rpe?.takeIf { it in 1.0..10.0 }?.let { num(it) }.orEmpty())
                        .append('\n')
                }
            }
        }
        return sb.toString()
    }

    /**
     * Hevy CSV layout (one row per set): timestamps `d MMM yyyy, HH:mm` local time, weights in kg,
     * set_type normal/warmup. LiftOff also accepts Hevy exports.
     */
    fun hevyCsv(
        workouts: List<Workout>, setsByWorkout: Map<Long, List<WorkoutSet>>, zone: ZoneId = ZoneId.systemDefault()
    ): String {
        val sb = StringBuilder(HEVY_HEADER).append('\n')
        for (ew in exportWorkouts(workouts, setsByWorkout)) {
            val w = ew.w
            val startZ = Instant.ofEpochMilli(w.startTs).atZone(zone)
            val endZ = startZ.plusMinutes(w.durationMin.coerceIn(0, 600).toLong())
            val start = startZ.format(HEVY_DT)
            val end = endZ.format(HEVY_DT)
            val notes = notesOf(w)
            val title = w.name.ifBlank { "Workout" }
            val distance = if (w.distanceKm > 0.0) num(w.distanceKm.coerceIn(0.0, 1000.0)) else ""
            val seconds = if (w.distanceKm > 0.0 && w.durationMin > 0) (w.durationMin.coerceIn(0, 1440) * 60).toString() else ""
            for (ex in ew.exercises) {
                var index = 0
                for (s in ex.sets) {
                    if (s.reps <= 0 && s.weight <= 0.0 && !isCardio(ew.w)) continue
                    sb.append(text(title)).append(',')
                        .append(text(start)).append(',')
                        .append(text(end)).append(',')
                        .append(text(notes)).append(',')
                        .append(text(ex.name)).append(',')
                        .append(",,") // superset_id, exercise_notes
                        .append(index++).append(',')
                        .append(if (s.warmup) "warmup" else "normal").append(',')
                        .append(num(s.weight.coerceIn(0.0, 1000.0))).append(',')
                        .append(s.reps.coerceIn(0, 1000)).append(',')
                        .append(distance).append(',').append(seconds).append(',') // distance_km, duration_seconds
                        .append(s.rpe?.takeIf { it in 1.0..10.0 }?.let { num(it) }.orEmpty())
                        .append('\n')
                }
            }
        }
        return sb.toString()
    }

    /** Writes [csv] to a user-picked document URI (SAF). Returns false on any I/O error. */
    fun writeCsvToUri(ctx: Context, uri: Uri, csv: String): Boolean {
        return runCatching {
            val out = ctx.contentResolver.openOutputStream(uri, "wt") ?: return@runCatching false
            out.use { stream ->
                stream.write(csv.toByteArray(Charsets.UTF_8))
                stream.flush()
            }
            true
        }.getOrDefault(false)
    }

    /** Auto export is on unless the user switched it off (token unset = on). */
    fun isAutoEnabled(tokens: Tokens): Boolean =
        !tokens.has(AUTO_TOKEN) || tokens.long(AUTO_TOKEN) == 1L

    /**
     * Writes the Strong CSV of all workouts to `Download/HealthCoach/liftoff-import.csv` when auto export
     * is enabled. Android 10+ uses MediaStore (no storage permission), Android 9 falls back to the app's
     * external Downloads folder. Records the time and path on success; never throws.
     */
    suspend fun autoExport(
        ctx: Context, workouts: List<Workout>, setsByWorkout: Map<Long, List<WorkoutSet>>
    ): Boolean = withContext(Dispatchers.IO) {
        val tokens = Tokens(ctx)
        if (!isAutoEnabled(tokens)) return@withContext false
        val csv = runCatching { strongCsv(workouts, setsByWorkout) }.getOrNull() ?: return@withContext false
        val path = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                writeToDownloads(ctx, csv) ?: return@runCatching null
                AUTO_DISPLAY_PATH
            } else {
                val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return@runCatching null
                val file = File(dir, AUTO_FILE_NAME)
                file.writeText(csv, Charsets.UTF_8)
                file.absolutePath
            }
        }.getOrNull() ?: return@withContext false
        runCatching {
            tokens.put(LAST_AT_TOKEN, System.currentTimeMillis())
            tokens.put(LAST_PATH_TOKEN, path)
        }
        true
    }

    /** Overwrites (or creates) the auto export file in public Downloads via MediaStore. API 29+. */
    private fun writeToDownloads(ctx: Context, csv: String, nowMs: Long = System.currentTimeMillis()): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val cr = ctx.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relative = Environment.DIRECTORY_DOWNLOADS + "/HealthCoach/"
        val selection = "${MediaStore.Downloads.DISPLAY_NAME}=? AND (${MediaStore.Downloads.RELATIVE_PATH}=? OR ${MediaStore.Downloads.RELATIVE_PATH}=?)"
        val args = arrayOf(AUTO_FILE_NAME, relative, AUTO_RELATIVE_PATH)
        val existing = runCatching {
            cr.query(collection, arrayOf(MediaStore.Downloads._ID), selection, args, null)?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else null
            }
        }.getOrNull()
        val bytes = csv.toByteArray(Charsets.UTF_8)
        if (existing != null) {
            val uri = android.content.ContentUris.withAppendedId(collection, existing)
            val overwritten = runCatching {
                cr.openOutputStream(uri, "wt")?.use { out ->
                    out.write(bytes)
                    out.flush()
                }
                true
            }.getOrDefault(false)
            if (overwritten) {
                // Keep the file visible to file managers right away.
                runCatching {
                    val cv = ContentValues().apply { put(MediaStore.Downloads.DATE_MODIFIED, nowMs / 1000) }
                    cr.update(uri, cv, null, null)
                }
                return uri
            }
            runCatching { cr.delete(uri, null, null) }
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, AUTO_FILE_NAME)
            put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            put(MediaStore.Downloads.RELATIVE_PATH, relative)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        return runCatching {
            val uri = cr.insert(collection, values) ?: return null
            try {
                cr.openOutputStream(uri, "wt")?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: error("no output stream")
                val done = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                    put(MediaStore.Downloads.DATE_MODIFIED, nowMs / 1000)
                }
                cr.update(uri, done, null, null)
                uri
            } catch (e: Exception) {
                runCatching { cr.delete(uri, null, null) }
                null
            }
        }.getOrNull()
    }

}
