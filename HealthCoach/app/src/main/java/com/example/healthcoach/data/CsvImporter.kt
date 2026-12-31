package com.example.healthcoach.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.example.healthcoach.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.time.temporal.TemporalQuery
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

class CsvResult(val workouts: List<Workout>, val note: String, val skipped: Int = 0)

/**
 * Imports workouts from a CSV file (e.g. a LiftOff export).
 *
 * Expected: Date, Name, Duration, Description - but columns are located by header synonyms first and by
 * content second, so other layouts work too. Per-set exports (one row per set with exercise / reps / weight)
 * are folded into one workout per day+name with a text summary and total volume.
 * Re-importing the same file is safe (ids are derived from date + name).
 */
object CsvImporter {
    private val Q_DT = TemporalQuery<LocalDateTime> { LocalDateTime.from(it) }
    private val Q_D = TemporalQuery<LocalDate> { LocalDate.from(it) }

    // Tried in order; the first one that parses (almost) every value wins, so d/M vs M/d is decided by the data.
    // "d MMM uuuu, H:mm" is the Hevy CSV layout ("22 Dec 2025, 08:00", comma inside the quoted field).
    internal val DATE_FORMATS: List<DateTimeFormatter> = listOf(
        "uuuu-M-d", "uuuu/M/d", "d.M.uuuu", "d/M/uuuu", "M/d/uuuu", "d-M-uuuu",
        "d MMM uuuu", "d MMMM uuuu", "MMM d, uuuu", "MMMM d, uuuu", "MMM d uuuu"
    ).map { DateTimeFormatter.ofPattern("$it[ H:mm[:ss]]", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT) } +
        listOf("d MMM uuuu, H:mm[:ss]").map {
            DateTimeFormatter.ofPattern(it, Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
        }

    internal fun cleanDate(raw: String): String {
        var s = raw.trim().trim('"')
        if (s.contains(':')) {
            s = s.replace(Regex("(?<=\\d)T(?=\\d)"), " ")
            s = s.replace(Regex("(?<=:\\d{2})\\.\\d+"), "")
            s = s.replace(Regex("\\s?(Z|[+-]\\d{2}:?\\d{2})$"), "")
        }
        return s
    }

    internal fun parseDt(f: DateTimeFormatter, raw: String): LocalDateTime? {
        val trimmed = raw.trim().trim('"')
        // ISO timestamps with a time zone ("2025-12-22T23:30:00Z", "+02:00") are converted to local time
        // instead of cutting the offset off, so the workout lands on the correct local day and hour.
        if (trimmed.contains(':')) {
            val instant = runCatching { Instant.parse(trimmed) }.getOrNull()
                ?: runCatching { OffsetDateTime.parse(trimmed).toInstant() }.getOrNull()
            if (instant != null) return instant.atZone(ZoneId.systemDefault()).toLocalDateTime()
        }
        return try {
            val t = f.parseBest(cleanDate(raw), Q_DT, Q_D)
            if (t is LocalDateTime) t else (t as LocalDate).atTime(12, 0)
        } catch (e: Exception) { null }
    }

    internal fun parseCsv(text: String, delim: Char): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val sb = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { sb.append('"'); i++ } else quoted = false
                } else sb.append(c)
            } else when {
                c == '"' -> quoted = true
                c == delim -> { row.add(sb.toString()); sb.setLength(0) }
                c == '\n' -> { row.add(sb.toString()); sb.setLength(0); rows.add(row); row = ArrayList() }
                c == '\r' -> {}
                else -> sb.append(c)
            }
            i++
        }
        if (sb.isNotEmpty() || row.isNotEmpty()) { row.add(sb.toString()); rows.add(row) }
        return rows.filter { r -> r.any { it.isNotBlank() } }
    }

    /**
     * Reads one number from a CSV cell (units are ignored). "12,5"/"0,125" stay decimal commas, while
     * "1,234" or "1,234.5" (US thousands) and "1.234,5" (German thousands) are read correctly.
     */
    internal fun num(s: String?): Double {
        val token = Regex("""-?[.,]?\d[\d.,]*""").find(s?.trim().orEmpty())?.value?.trimEnd('.', ',') ?: return 0.0
        val v = when {
            Regex("""^-?[1-9]\d{0,2}(,\d{3})+(\.\d+)?$""").matches(token) -> token.replace(",", "")
            Regex("""^-?[1-9]\d{0,2}(\.\d{3})+,\d+$""").matches(token) -> token.replace(".", "").replace(',', '.')
            else -> token.replace(',', '.')
        }
        return v.toDoubleOrNull() ?: 0.0
    }

    /** "45", "45 min", "1h 5m", "01:05:00", "1:05", "3600" -> minutes. [hdr] is the normalised header text. */
    private fun minutes(raw: String, hdr: String): Int {
        val s = raw.trim().lowercase(Locale.ROOT)
        if (s.isEmpty()) return 0
        if (':' in s) {
            val p = s.split(':').map { it.trim().toDoubleOrNull() ?: return 0 }
            return when (p.size) {
                3 -> (p[0] * 60 + p[1] + p[2] / 60).roundToInt()
                2 -> if ("min" !in hdr && p[0] < 10) (p[0] * 60 + p[1]).roundToInt() else (p[0] + p[1] / 60).roundToInt()
                else -> 0
            }
        }
        val h = Regex("""(\d+(?:[.,]\d+)?)\s*h""").find(s)?.groupValues?.get(1)
        val m = Regex("""(\d+(?:[.,]\d+)?)\s*m""").find(s)?.groupValues?.get(1)
        val sec = Regex("""(\d+(?:[.,]\d+)?)\s*s""").find(s)?.groupValues?.get(1)
        if (h != null || m != null || sec != null) return (num(h) * 60 + num(m) + num(sec) / 60).roundToInt()
        val v = num(s)
        return when {
            "sec" in hdr -> (v / 60).roundToInt()
            "min" in hdr -> v.roundToInt()
            v > 600 -> (v / 60).roundToInt() // looks like seconds
            else -> v.roundToInt()
        }
    }

    private fun idFor(dt: LocalDateTime, name: String, occurrence: Int = 0): Long {
        // The occurrence suffix keeps two same-day, same-name workouts apart while staying stable on re-import.
        val key = "csv|$dt|$name" + if (occurrence > 0) "#$occurrence" else ""
        return (1L shl 40) + (key.hashCode().toLong() and 0xFFFFFFFFL)
    }

    private fun mk(
        dt: LocalDateTime, name: String, dur: Int, kcal: Double, desc: String, occurrence: Int = 0,
        explicitId: Long? = null, type: String = "WeightTraining", distanceKm: Double = 0.0
    ) = Workout(
        id = explicitId ?: idFor(dt, name, occurrence), date = dt.toLocalDate().toString(),
        startTs = dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        name = name.take(80), type = type.take(40), durationMin = dur.coerceIn(0, 1440),
        distanceKm = distanceKm.coerceIn(0.0, 1000.0),
        kcal = kcal, avgHr = 0.0, description = desc.take(2000), source = "csv"
    )

    /** Infers a workout type from a name like "Morning Run" or "Ride"; defaults to strength training. */
    private fun workoutType(name: String): String {
        val n = name.lowercase(Locale.ROOT)
        fun has(vararg k: String) = k.any { n.contains(it) }
        return when {
            has("hiit", "interval") -> "HIIT"
            has("run", "jog", "lauf", "sprint", "treadmill") -> "Run"
            has("ride", "bike", "cycling", "radfahr", "radtour") -> "Ride"
            has("swim", "schwimm") -> "Swim"
            has("rowing", "ruder", "rowerg") -> "Rowing"
            has("walk", "spazier", "gehen") -> "Walk"
            has("hike", "wander") -> "Hike"
            has("yoga") -> "Yoga"
            has("cardio", "ausdauer") -> "Cardio"
            else -> "WeightTraining"
        }
    }

    private class Group(val dt: LocalDateTime, val name: String) {
        val exercises = LinkedHashMap<String, MutableList<String>>()
        val cardioNames = LinkedHashSet<String>()
        var volume = 0.0
        var dur = 0
        var kcal = 0.0
        var note = ""
        var distanceKm = 0.0
        var durSec = 0
        var hasStrength = false
    }

    fun parse(cr: ContentResolver, uri: Uri, ctx: Context): CsvResult {
        val raw = CsvText.read(cr, uri) ?: return CsvResult(emptyList(), ctx.getString(R.string.data_csv_could_not_open))
        return parseText(raw, ctx)
    }

    fun parseText(raw: String, ctx: Context): CsvResult {
        val text = raw.removePrefix("\uFEFF")
        val firstLine = text.lineSequence().firstOrNull().orEmpty()
        val delim = listOf(',', ';', '\t').maxByOrNull { d -> firstLine.count { it == d } }
            ?.takeIf { firstLine.contains(it) } ?: ','
        val rows = parseCsv(text, delim)
        if (rows.isEmpty()) return CsvResult(emptyList(), ctx.getString(R.string.data_csv_empty))

        // ---- header (or the default Date, Name, Duration, Description order) ----
        val first = rows[0]
        val hasHeader = first.any { c -> c.any(Char::isLetter) } &&
            DATE_FORMATS.none { f -> first.any { parseDt(f, it) != null } }
        val header = if (hasHeader) first.map { it.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim() }
        else listOf("date", "name", "duration", "description")
        val data = if (hasHeader) rows.drop(1) else rows
        if (data.isEmpty()) return CsvResult(emptyList(), ctx.getString(R.string.data_csv_no_data_rows))

        // ---- column mapping: exact header, then partial header, then content ----
        val taken = mutableSetOf<Int>()
        // Only our own export signature (Sets + Start ts + Source columns) may carry trusted row ids.
        // A foreign CSV with an "id" column must not replace unrelated local workouts via REPLACE inserts.
        val ownExport = header.any { it == "sets" } && header.any { it == "start ts" || it == "startts" } &&
            header.any { it == "source" }
        val idCol = if (ownExport) header.indices.firstOrNull { it !in taken && (header[it] == "id" || header[it] == "workout id") }
            ?.also { taken += it } else null
        fun find(vararg keys: String): Int? {
            for (k in keys) header.indices.firstOrNull { it !in taken && header[it] == k }?.let { taken += it; return it }
            for (k in keys) header.indices.firstOrNull { it !in taken && header[it].contains(k) }?.let { taken += it; return it }
            return null
        }
        val exCol = find("exercise name", "exercise", "movement", "lift")
        val dateCol: Int = find("workout date", "date", "datum", "start time", "start", "timestamp", "performed", "created", "day")
            ?: header.indices.filter { it !in taken }.firstOrNull { c ->
                val v = data.mapNotNull { it.getOrNull(c)?.takeIf { s -> s.isNotBlank() } }
                v.isNotEmpty() && DATE_FORMATS.any { f -> v.count { parseDt(f, it) != null } >= v.size * 0.9 }
            }?.also { taken += it }
            ?: return CsvResult(emptyList(), ctx.getString(R.string.data_csv_no_date_column))

        val dateValues = data.mapNotNull { it.getOrNull(dateCol)?.takeIf { s -> s.isNotBlank() } }
        val fmt = DATE_FORMATS.firstOrNull { f -> dateValues.count { parseDt(f, it) != null } >= max(1.0, dateValues.size * 0.9) }
            ?: return CsvResult(emptyList(), ctx.getString(R.string.data_csv_bad_date_format))

        // Reserve the per-set seconds column first (Hevy "duration_seconds", Strong "Seconds"), so the
        // workout duration lookup below does not consume and drop it.
        val durSecCol = header.indices.firstOrNull { it !in taken && (header[it].contains("second") || header[it].contains("sekunden")) }
            ?.also { taken += it }
        // Hevy's "duration_seconds" is a per-set timer column, not the workout length: skip headers with "second".
        val durCol = find("duration", "dauer", "elapsed", "total time", "length", "minutes", "mins", "time spent")
            ?.takeIf { !header[it].contains("second") }
        // Hevy has no workout duration column: the length comes from end_time - start_time.
        val endCol = find("end time", "ended at", "ended", "ende", "end")
        // Strong has a set-level "Notes" column and a workout-level "Workout Notes" column: the workout notes win.
        val descCol0 = find("workout notes", "workout description", "description", "notes", "note", "notiz", "notizen", "comments", "comment", "details", "summary", "beschreibung")
        // Per-set notes (Strong "Notes" column next to "Workout Notes"); "Warm-up" there marks a warm-up set.
        val setNoteCol = find("set notes", "notes", "note", "notiz")
        // Structured sets exported as text ("Bench Press: 80x8, 82.5x6") for a complete CSV round-trip.
        val setsCol = find("structured sets", "sets")
        val kcalCol = find("calories", "kcal", "kalorien", "energy", "energie")
        val repsCol = find("reps", "repetitions")
        val weightCol = find("weight", "load", "kg", "lbs")
        val setTypeCol = find("set type", "settype", "satztyp")
        val rpeCol = find("rpe")
        val distCol = find("distance km", "distance", "distanz", "strecke")
        val startTsCol = find("start ts", "startts", "start timestamp", "start epoch")
        val avgHrCol = find("avg hr", "avg heart rate", "average heart rate", "herzfrequenz", "avg_hr")
        val typeCol = find("workout type", "type", "typ", "sportart")
        val nameCol = find("workout name", "workout", "name", "title", "routine", "session", "program")
            ?: header.indices.firstOrNull { c ->
                c !in taken && data.take(30).count { it.getOrNull(c).orEmpty().any(Char::isLetter) } > data.take(30).size / 2
            }?.also { taken += it }
        // content fallback for the description: the remaining column with the longest text
        val descCol = descCol0 ?: if (exCol != null) null else header.indices.filter { it !in taken }
            .maxByOrNull { c -> data.sumOf { it.getOrNull(c).orEmpty().length } }
            ?.takeIf { c -> data.sumOf { it.getOrNull(c).orEmpty().length } / data.size > 20 }

        val durHdr = durCol?.let { header[it] }.orEmpty()
        val perSet = exCol != null && (repsCol != null || weightCol != null)
        val unit = if (weightCol != null && header[weightCol].contains("lb")) "lb" else "kg"
        fun cell(r: List<String>, c: Int?): String = c?.let { r.getOrNull(it) }?.trim().orEmpty()

        val out = ArrayList<Workout>()
        var skipped = 0
        if (!perSet) {
            val occurrences = HashMap<String, Int>()
            for (r in data) {
                val dt = parseDt(fmt, cell(r, dateCol)) ?: run { skipped++; null } ?: continue
                val name = cell(r, nameCol).ifBlank { ctx.getString(R.string.data_default_workout_name) }
                val key = "${dt.toLocalDate()}|${dt.toLocalTime()}|$name"
                val occ = occurrences.getOrPut(key) { 0 }
                occurrences[key] = occ + 1
                val setsText = cell(r, setsCol).trim()
                val descCell = cell(r, descCol)
                // Keep free-text notes from Description when structured sets exist (own export round-trip).
                val desc = if (setsText.isNotBlank()) {
                    val note = if (descCol != null && descCol != setsCol) parseWorkout(descCell).notes.trim() else ""
                    when {
                        note.isBlank() || setsText.contains(note) -> setsText
                        else -> "$setsText; $note"
                    }
                } else descCell
                val explicitId = cell(r, idCol).toLongOrNull()?.takeIf { it > 0L }
                val endDt = endCol?.let { parseDt(fmt, cell(r, it)) }
                val durMin = when {
                    durCol != null -> minutes(cell(r, durCol), durHdr)
                    endDt != null -> java.time.Duration.between(dt, endDt).toMinutes().toInt().coerceIn(0, 1440)
                    durSecCol != null -> minutes(cell(r, durSecCol), "sec")
                    else -> 0
                }
                val base = mk(
                    dt, name, durMin, num(cell(r, kcalCol)), desc, occ, explicitId,
                    type = workoutType(name), distanceKm = num(cell(r, distCol))
                )
                // Round-trip columns from our own export: exact start time, type and average heart rate.
                val startTs = cell(r, startTsCol).toLongOrNull()?.takeIf { it > 0L }
                val typeRaw = cell(r, typeCol).take(40)
                out += base.copy(
                    startTs = startTs ?: base.startTs,
                    date = if (startTs != null) Instant.ofEpochMilli(startTs).atZone(ZoneId.systemDefault()).toLocalDate().toString() else base.date,
                    type = typeRaw.ifBlank { base.type },
                    avgHr = num(cell(r, avgHrCol)).coerceIn(0.0, 260.0)
                )
            }
        } else {
            val groups = LinkedHashMap<String, Group>()
            var lastExercise = ""
            var lastName = ctx.getString(R.string.data_default_workout_name)
            var lastDt: LocalDateTime? = null
            val lbToKg = 0.45359237
            for (r in data) {
                val rawDate = cell(r, dateCol)
                // Per-set exports often leave date (and name/exercise) blank on follow-up rows.
                val dt = if (rawDate.isBlank() && lastDt != null) lastDt else parseDt(fmt, rawDate)
                if (dt == null) { skipped++; continue }
                lastDt = dt
                val rawName = cell(r, nameCol)
                if (rawName.isNotBlank()) lastName = rawName
                val name = rawName.ifBlank { lastName }
                // Group by full start time (not only the day) so two same-named sessions on one day stay separate.
                val g = groups.getOrPut("${dt}|$name") { Group(dt, name) }
                // Per-set exports often leave the exercise/date/name cells blank on follow-up rows.
                val rawEx = cell(r, exCol)
                if (rawEx.isNotBlank()) lastExercise = rawEx
                val exName = rawEx.ifBlank { lastExercise }.ifBlank { "Exercise" }
                val w = num(cell(r, weightCol)); val reps = num(cell(r, repsCol))
                // Weights in lb are converted to kg so every volume, PR and suggestion uses one unit.
                val wKg = if (unit == "lb") w * lbToKg else w
                val ws = if (wKg % 1.0 == 0.0) wKg.toInt().toString() else String.format(Locale.US, "%.1f", wKg)
                val setType = cell(r, setTypeCol).lowercase(Locale.ROOT)
                val setNote = cell(r, setNoteCol).lowercase(Locale.ROOT)
                val warmup = setType.contains("warm") || setType.contains("aufwaerm") ||
                    setNote.contains("warm-up") || setNote.contains("warmup") || setNote.contains("warm up")
                val rpeRaw = num(cell(r, rpeCol))
                val rpe = rpeRaw.takeIf { isValidRpe(it) }
                val repsInt = reps.toInt()
                val distance = num(cell(r, distCol))
                val rowSec = if (durSecCol != null) num(cell(r, durSecCol)) else 0.0
                if (wKg > 0.0 || repsInt > 0) {
                    val base = when {
                        wKg > 0 && repsInt > 0 -> "${ws}x${repsInt}"
                        repsInt > 0 -> "${repsInt} reps"
                        else -> ws
                    }
                    // Set type, RPE and warm-up flag travel in the set token ("82.5x6 @8.5 W") and are parsed
                    // back into structured WorkoutSet rows by Repo.saveWorkouts.
                    val meta = setMetaSuffix(SetEntry(if (wKg > 0) wKg else 0.0, repsInt, rpe, warmup))
                    g.exercises.getOrPut(exName) { mutableListOf() }.add(base + meta)
                    if (!warmup) g.volume += wKg * repsInt
                    g.hasStrength = true
                    if (distance > 0.0) g.distanceKm += distance
                } else if (distance > 0.0 || rowSec > 0.0) {
                    // Cardio row (distance / seconds instead of weight x reps).
                    g.cardioNames += exName
                    if (distance > 0.0) g.distanceKm += distance
                    if (rowSec > 0.0) g.durSec += rowSec.toInt()
                }
                val rowDur = when {
                    durCol != null -> minutes(cell(r, durCol), durHdr)
                    else -> {
                        val endDt = endCol?.let { parseDt(fmt, cell(r, it)) }
                        if (endDt != null) java.time.Duration.between(dt, endDt).toMinutes().toInt().coerceIn(0, 1440)
                        else if (rowSec > 0.0) (rowSec / 60.0).roundToInt()
                        else 0
                    }
                }
                g.dur = max(g.dur, rowDur)
                if (g.durSec > 0) g.dur = max(g.dur, (g.durSec / 60.0).roundToInt())
                g.kcal = max(g.kcal, num(cell(r, kcalCol)))
                val note = cell(r, descCol)
                if (note.isNotBlank() && g.note.isBlank()) g.note = note
            }
            for (g in groups.values) {
                fun compact(v: Double): String =
                    if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
                val parts = mutableListOf<String>()
                val strengthDesc = g.exercises.entries.joinToString("; ") { (k, v) -> "$k: ${v.joinToString(", ")}" }
                if (strengthDesc.isNotBlank()) parts += strengthDesc
                if (g.cardioNames.isNotEmpty()) {
                    val cardioBits = listOfNotNull(
                        g.distanceKm.takeIf { it > 0.0 }?.let { "${compact(it)} km" },
                        g.durSec.takeIf { it > 0 }?.let { "${(it / 60.0).roundToInt()} min" }
                    ).joinToString(" · ")
                    if (cardioBits.isNotBlank()) parts += g.cardioNames.joinToString(", ") + ": " + cardioBits
                }
                if (g.volume > 0) parts += "total volume ${g.volume.roundToInt()} kg"
                if (g.note.isNotBlank()) parts += g.note
                val desc = parts.joinToString("; ")
                val type = workoutType(listOf(g.name, g.cardioNames.joinToString(" ")).joinToString(" "))
                    .let { if (g.hasStrength && it == "WeightTraining") "WeightTraining" else it }
                out += mk(g.dt, g.name, g.dur, g.kcal, desc, type = type, distanceKm = g.distanceKm)
            }
        }

        fun label(c: Int?) = c?.let { "\"${if (hasHeader) first[it].trim() else header[it]}\"" } ?: "\u2014"
        val note = ctx.getString(R.string.data_csv_result_base, out.size) +
            (if (perSet) ctx.getString(R.string.data_csv_result_perset_suffix) else "") +
            (if (skipped > 0) ctx.getString(R.string.data_csv_result_skipped_suffix, skipped) else "") +
            ctx.getString(R.string.data_csv_result_columns, label(dateCol), label(nameCol), label(durCol), label(descCol))
        return CsvResult(out.distinctBy { it.id }, if (out.isEmpty()) ctx.getString(R.string.data_csv_no_valid_rows) else note, skipped)
    }
}
