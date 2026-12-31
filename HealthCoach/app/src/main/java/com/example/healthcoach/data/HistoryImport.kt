package com.example.healthcoach.data

import java.util.Locale

import android.content.Context
import androidx.room.withTransaction
import com.example.healthcoach.R
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Imports past food and workout history from files. CSV, JSON and text files are parsed locally first;
 * files that no parser understands (notes, PDF/DOCX text, unknown tables) are read by the AI
 * ([parseAiAnswer]). Overlaps with existing rows are collected in a [Review] so the user decides per
 * entry what to keep; nothing is written before [apply].
 */
object HistoryImport {
    const val MAX_FILES = 10
    /** Workout source of entries read from a file by the AI. */
    const val WORKOUT_SOURCE_AI = "import_ai"

    /** Separate id range for AI-read file rows; never clashes with auto-ids or the CSV/JSON/LiftOff/AI-chat ids. */
    private const val AI_ID_BASE = 1L shl 43

    sealed class Entry {
        abstract val id: Long
        abstract val date: String
        abstract val title: String

        data class FoodEntry(val food: Food) : Entry() {
            override val id: Long get() = food.id
            override val date: String get() = food.date
            override val title: String get() = food.text
        }

        data class WorkoutEntry(val workout: Workout) : Entry() {
            override val id: Long get() = workout.id
            override val date: String get() = workout.date
            override val title: String get() = workout.name
        }
    }

    /** Result of the local parsers for one file. [needsAi] is true when the text is no known table or export. */
    data class ParsedFile(
        val name: String,
        val entries: List<Entry>,
        val note: String = "",
        val needsAi: Boolean = false,
        val viaAi: Boolean = false
    )

    /** Existing rows that overlap an imported entry ([sameId] = same stable id, e.g. the same file imported again). */
    data class Conflict(val existing: List<Entry>, val sameId: Boolean)

    data class Item(
        val key: String,
        val entry: Entry,
        val source: String,
        val viaAi: Boolean,
        val conflict: Conflict?
    )

    /** Short preview of one picked file for the review sheet (counts, kcal sum and date range). */
    data class FileSummary(
        val name: String,
        val foodCount: Int,
        val workoutCount: Int,
        val kcalSum: Int,
        val firstDate: String,
        val lastDate: String,
        val viaAi: Boolean
    )

    /** A CSV table with an unknown header: the user can assign its columns to food fields. */
    data class Unmapped(val name: String, val raw: String, val table: CsvImport.Table)

    /** Preview of all imported entries; nothing is written until [apply] is called. */
    data class Review(
        val items: List<Item>,
        val notes: List<String> = emptyList(),
        val duplicates: Int = 0,
        val files: List<FileSummary> = emptyList(),
        /** Unknown tables waiting for a column mapping (see [CsvImport.importMapped]). */
        val unmapped: List<Unmapped> = emptyList()
    ) {
        val conflicts: List<Item> get() = items.filter { it.conflict != null }
        val fresh: List<Item> get() = items.filter { it.conflict == null }

        /** Copy without the entries of the files named in [names] (files the user deselected in the review). */
        fun excluding(names: Set<String>): Review =
            if (names.isEmpty()) this
            else copy(
                items = items.filter { it.source !in names }, files = files.filter { it.name !in names },
                unmapped = unmapped.filter { it.name !in names }
            )
    }

    data class ApplyResult(
        val addedFoods: Int,
        val addedWorkouts: Int,
        val replaced: Int,
        val kept: Int,
        /** Ids of the rows written by this batch (for undo). */
        val addedFoodIds: List<Long> = emptyList(),
        val addedWorkoutIds: List<Long> = emptyList(),
        /** Snapshots of the overlapping rows that were deleted and replaced (for undo). */
        val removedFoods: List<Food> = emptyList(),
        val removedWorkouts: List<Workout> = emptyList(),
        /** Structured sets of the removed workouts, restored together with the workout row. */
        val removedSets: List<WorkoutSet> = emptyList()
    ) {
        val undoable: Boolean
            get() = addedFoodIds.isNotEmpty() || addedWorkoutIds.isNotEmpty() ||
                removedFoods.isNotEmpty() || removedWorkouts.isNotEmpty()
    }

    fun normalizeName(s: String): String = s.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()

    private fun mealKey(m: String): String = normalizeMeal(m) ?: m.lowercase(Locale.ROOT).trim()

    /** Same food: same row id, or same day, meal and name (case/space-insensitive). */
    fun sameFood(a: Food, b: Food): Boolean =
        a.id == b.id ||
            (a.date == b.date && mealKey(a.meal) == mealKey(b.meal) && normalizeName(a.text) == normalizeName(b.text))

    private fun tokens(s: String): List<String> =
        s.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }

    private fun similarWorkoutName(a: String, b: String): Boolean {
        val na = normalizeName(a)
        val nb = normalizeName(b)
        if (na.isBlank() || nb.isBlank()) return false
        if (na == nb || na.contains(nb) || nb.contains(na)) return true
        val ta = tokens(a)
        val tb = tokens(b)
        return ta.isNotEmpty() && tb.isNotEmpty() && ta.any { it in tb }
    }

    /**
     * Same workout: same id, or same day with the same name, a similar name within 15 minutes or the
     * same non-blank description (the same session exported in two formats).
     */
    fun sameWorkout(a: Workout, b: Workout): Boolean {
        if (a.id == b.id) return true
        if (a.date != b.date) return false
        if (normalizeName(a.name) == normalizeName(b.name)) return true
        if (abs(a.startTs - b.startTs) < 15 * 60_000L && similarWorkoutName(a.name, b.name)) return true
        return a.description.isNotBlank() && normalizeName(a.description) == normalizeName(b.description)
    }

    private fun sameEntry(a: Entry, b: Entry): Boolean = when {
        a is Entry.FoodEntry && b is Entry.FoodEntry -> sameFood(a.food, b.food)
        a is Entry.WorkoutEntry && b is Entry.WorkoutEntry -> sameWorkout(a.workout, b.workout)
        else -> false
    }

    /** Parses one file locally: CSV food/workout tables, JSON workouts, per-set plain text workouts. */
    fun parseText(ctx: Context, name: String, raw: String): ParsedFile {
        val text = raw.removePrefix("\uFEFF").trim()
        if (text.isEmpty()) return ParsedFile(name, emptyList(), note = ctx.getString(R.string.import_note_nothing, name))
        if (text.startsWith("{") || text.startsWith("[")) {
            // App backups and recipe exports are no workout history and must never be sent to the AI.
            when (SharedImport.jsonApp(text)) {
                "HealthCoach" -> return ParsedFile(name, emptyList(), note = ctx.getString(R.string.fs_json_backup_file))
                "HealthCoachRecipes" -> return ParsedFile(name, emptyList(), note = ctx.getString(R.string.fs_json_recipes_file))
            }
            val workouts = SharedImport.parseJsonWorkouts(text)
            if (workouts.isNotEmpty()) return ParsedFile(
                name, workouts.map { Entry.WorkoutEntry(it) },
                note = ctx.getString(R.string.import_note_workout, name, workouts.size)
            )
            return ParsedFile(name, emptyList(), needsAi = true)
        }
        when (val parsed = CsvImport.parse(ctx, text)) {
            is CsvImport.Parsed.Foods -> {
                val foods = parsed.result.foods
                if (foods.isNotEmpty()) return ParsedFile(
                    name, foods.map { Entry.FoodEntry(it) },
                    note = ctx.getString(R.string.import_note_food, name, foods.size) +
                        (if (parsed.result.skipped > 0) ctx.getString(R.string.import_note_skipped, parsed.result.skipped) else "")
                )
            }
            is CsvImport.Parsed.Workouts -> {
                val workouts = parsed.result.workouts
                if (workouts.isNotEmpty()) return ParsedFile(
                    name, workouts.map { Entry.WorkoutEntry(it) },
                    note = ctx.getString(R.string.import_note_workout, name, workouts.size) +
                        (if (parsed.result.skipped > 0) ctx.getString(R.string.import_note_skipped, parsed.result.skipped) else "")
                )
            }
            // A recognised food table without usable rows (e.g. Cronometer servings without nutrients)
            // must not go to the AI: the file has no values to extract.
            is CsvImport.Parsed.None -> if (parsed.isFoodTable) {
                return ParsedFile(name, emptyList(), note = ctx.getString(R.string.import_note_failed, name, parsed.note))
            }
        }
        SharedImport.parsePlainWorkout(text, ctx.getString(R.string.data_default_workout_name))?.let { w ->
            return ParsedFile(name, listOf(Entry.WorkoutEntry(w)), note = ctx.getString(R.string.import_note_workout, name, 1))
        }
        return ParsedFile(name, emptyList(), needsAi = true)
    }

    /**
     * Turns the AI answer (JSON array, optionally inside code fences or {"items":[...]}) into entries.
     * Invalid elements are skipped; dates after [today], missing dates and foods without any calories or
     * macros are dropped. IDs are stable for the same file name and content, so a second import is
     * detected as the same entry.
     */
    fun parseAiAnswer(raw: String, fileName: String, today: LocalDate = LocalDate.now()): List<Entry> {
        val arr = jsonArray(raw) ?: return emptyList()
        val out = ArrayList<Entry>()
        val occurrences = HashMap<String, Int>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val date = parseDate(str(o, "date", "day", "datum")) ?: continue
            if (date.isAfter(today)) continue
            val name = str(o, "name", "title", "food", "item", "text")?.trim()?.takeIf { it.isNotBlank() } ?: continue
            val type = str(o, "type", "kind")?.lowercase(Locale.ROOT).orEmpty()
            val isWorkout = type.contains("workout") || type.contains("training") || type.contains("sport") ||
                (type.isBlank() && (o["durationMin"] != null || o["duration"] != null || o["exercises"] != null))
            if (isWorkout) {
                val n = name.take(80)
                val desc = buildString {
                    str(o, "description", "notes")?.trim()?.takeIf { it.isNotBlank() }?.let { append(it) }
                    exerciseText(o["exercises"])?.let { if (isNotEmpty()) append("; "); append(it) }
                }.take(2000).ifBlank { n }
                val key = "w|${fileName.lowercase(Locale.ROOT)}|$date|${normalizeName(n)}"
                val occ = occurrences.getOrPut(key) { 0 }
                occurrences[key] = occ + 1
                val start = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                out += Entry.WorkoutEntry(
                    Workout(
                        id = aiId("$key#$occ"), date = date.toString(), startTs = start, name = n, type = "WeightTraining",
                        durationMin = num(o, "durationMin", "duration", "minutes")?.roundToInt()?.coerceIn(0, 600) ?: 0,
                        distanceKm = 0.0, kcal = (num(o, "kcal", "calories", "energy") ?: 0.0).coerceIn(0.0, 5000.0),
                        avgHr = 0.0, description = desc, source = WORKOUT_SOURCE_AI
                    )
                )
            } else {
                val n = name.take(120)
                val meal = mealOf(str(o, "meal", "group", "mahlzeit"))
                val kcal = dec(o, 0.0, 5000.0, "kcal", "calories", "energy")
                val protein = dec(o, 0.0, 500.0, "protein", "protein_g", "eiweiss")
                val carbs = dec(o, 0.0, 500.0, "carbs", "carbohydrates", "carbs_g", "kohlenhydrate")
                val fat = dec(o, 0.0, 500.0, "fat", "fat_g", "fett")
                if (kcal == 0.0 && protein == 0.0 && carbs == 0.0 && fat == 0.0) continue
                val key = "f|${fileName.lowercase(Locale.ROOT)}|$date|$meal|${normalizeName(n)}"
                val occ = occurrences.getOrPut(key) { 0 }
                occurrences[key] = occ + 1
                out += Entry.FoodEntry(
                    Food(
                        id = aiId("$key#$occ"), date = date.toString(), text = n, kcal = kcal, protein = protein,
                        carbs = carbs, fat = fat, meal = meal, fiber = dec(o, 0.0, 500.0, "fiber", "fibre", "fiber_g"),
                        sugar = dec(o, 0.0, 500.0, "sugar", "sugars", "sugar_g"),
                        sodium = dec(o, 0.0, 30000.0, "sodium", "sodium_mg"),
                        grams = int(o, 0, 5000, "grams", "gram", "weight_g"), planned = false
                    )
                )
            }
        }
        return out.distinctBy { it.id }
    }

    /**
     * Merges parsed files into one preview: drops the same entry from a repeated file or another file,
     * and reports every overlap with existing rows. Repeated foods inside the same file (same day, meal
     * and name with different occurrence ids) stay separate entries.
     */
    fun review(parsed: List<ParsedFile>, existingFoods: List<Food>, existingWorkouts: List<Workout>): Review {
        val items = ArrayList<Item>()
        val accepted = ArrayList<Pair<String, Entry>>()
        var duplicates = 0
        for (pf in parsed) {
            for (e in pf.entries) {
                val dup = accepted.any { (src, prev) -> prev.id == e.id || (src != pf.name && sameEntry(prev, e)) }
                if (dup) {
                    duplicates++
                    continue
                }
                accepted += pf.name to e
                val conflict = when (e) {
                    is Entry.FoodEntry -> {
                        val m = existingFoods.filter { sameFood(it, e.food) }.map { Entry.FoodEntry(it) }
                        if (m.isEmpty()) null else Conflict(m, m.any { it.id == e.food.id })
                    }
                    is Entry.WorkoutEntry -> {
                        val m = existingWorkouts.filter { sameWorkout(it, e.workout) }.map { Entry.WorkoutEntry(it) }
                        if (m.isEmpty()) null else Conflict(m, m.any { it.id == e.workout.id })
                    }
                }
                items += Item("i${items.size}", e, pf.name, pf.viaAi, conflict)
            }
        }
        // One summary per picked file (a file picked twice counts once).
        val files = parsed.filter { it.entries.isNotEmpty() }.distinctBy { it.name }.map { pf ->
            val foods = pf.entries.filterIsInstance<Entry.FoodEntry>()
            val workouts = pf.entries.filterIsInstance<Entry.WorkoutEntry>()
            val dates = pf.entries.map { it.date }.filter { it.isNotBlank() }.sorted()
            FileSummary(
                name = pf.name,
                foodCount = foods.size,
                workoutCount = workouts.size,
                kcalSum = foods.sumOf { maxOf(0.0, it.food.kcal) }.roundToInt(),
                firstDate = dates.firstOrNull().orEmpty(),
                lastDate = dates.lastOrNull().orEmpty(),
                viaAi = pf.viaAi
            )
        }
        return Review(items, parsed.map { it.note }.filter { it.isNotBlank() }, duplicates, files)
    }

    /**
     * Writes the review: fresh entries are added, entries whose key is in [replaceKeys] replace their
     * overlapping existing rows, all other overlaps stay unchanged (kept). Returns added/replaced/kept counts.
     */
    suspend fun apply(ctx: Context, review: Review, replaceKeys: Set<String>): ApplyResult {
        val db = AppDb.get(ctx)
        val dao = db.dao()
        // One Room transaction: a failure rolls back deletions and inserts, never leaving half-imported data.
        // Network/file/widget side effects (Health Connect, LiftOff CSV, widget) run only after the commit.
        val removedFoods = ArrayList<Food>()
        val removedWorkouts = ArrayList<Workout>()
        val result = db.withTransaction {
            val foods = ArrayList<Food>()
            val workouts = ArrayList<Workout>()
            val removedSets = ArrayList<WorkoutSet>()
            var replaced = 0
            var kept = 0
            for (item in review.items) {
                val c = item.conflict
                if (c != null && item.key !in replaceKeys) {
                    kept++
                    continue
                }
                if (c != null) {
                    for (ex in c.existing) when (ex) {
                        is Entry.FoodEntry -> {
                            removedFoods += ex.food
                            Repo.deleteFoodRow(ctx, ex.food)
                        }
                        is Entry.WorkoutEntry -> {
                            removedWorkouts += ex.workout
                            removedSets += dao.setsFor(ex.workout.id)
                            Repo.deleteWorkoutRow(ctx, ex.workout)
                        }
                    }
                    replaced++
                }
                when (val e = item.entry) {
                    is Entry.FoodEntry -> foods += e.food
                    is Entry.WorkoutEntry -> workouts += e.workout
                }
            }
            // Rows without a fixed id get an auto id from SQLite; record the real ids so undo can find them.
            val foodIdsBefore = if (foods.any { it.id <= 0L }) dao.allFood().map { it.id }.toSet() else emptySet()
            val workoutIdsBefore = if (workouts.any { it.id <= 0L }) dao.allWorkoutsList().map { it.id }.toSet() else emptySet()
            Repo.saveFoodsRows(ctx, foods)
            Repo.saveWorkoutsRows(ctx, workouts)
            val addedFoodIds = foods.map { it.id }.filter { it > 0L }.toMutableList()
            if (foods.any { it.id <= 0L }) addedFoodIds += dao.allFood().map { it.id }.filter { it !in foodIdsBefore }
            val addedWorkoutIds = workouts.map { it.id }.filter { it > 0L }.toMutableList()
            if (workouts.any { it.id <= 0L }) addedWorkoutIds += dao.allWorkoutsList().map { it.id }.filter { it !in workoutIdsBefore }
            ApplyResult(
                foods.size, workouts.size, replaced, kept,
                addedFoodIds = addedFoodIds.distinct(), addedWorkoutIds = addedWorkoutIds.distinct(),
                removedFoods = removedFoods, removedWorkouts = removedWorkouts, removedSets = removedSets
            )
        }
        runCatching { Repo.afterImport(ctx, removedFoods, removedWorkouts, result.addedWorkouts) }
        return result
    }

    /**
     * Reverses one [apply] batch: removes the freshly added rows and restores the replaced existing rows.
     * Added rows that were deleted in the meantime are skipped; a snapshot restore failure throws.
     */
    suspend fun undo(ctx: Context, res: ApplyResult) {
        val dao = AppDb.get(ctx).dao()
        for (id in res.addedFoodIds) {
            val row = dao.foodById(id) ?: continue
            Repo.deleteFood(ctx, row)
        }
        for (id in res.addedWorkoutIds) {
            val row = dao.workoutById(id) ?: continue
            Repo.deleteWorkout(ctx, row)
        }
        // Restore after deleting, because a replaced row can share its stable id with the imported row.
        for (f in res.removedFoods) Repo.restoreFoodSnapshot(ctx, f)
        for (w in res.removedWorkouts) Repo.restoreWorkout(ctx, w, res.removedSets.filter { it.workoutId == w.id })
        Repo.refreshWidget(ctx)
    }

    // ---- AI answer helpers ----

    private fun aiId(key: String): Long {
        val d = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        var v = 0L
        for (i in 0 until 5) v = (v shl 8) or (d[i].toLong() and 0xFF)
        return AI_ID_BASE + v
    }

    private fun jsonArray(raw: String): JsonArray? {
        val t = raw.trim().replace(Regex("^```[a-zA-Z]*\\s*"), "").replace(Regex("\\s*```$"), "").trim()
        fun asArray(el: JsonElement?): JsonArray? = when (el) {
            is JsonArray -> el
            is JsonObject -> listOf("items", "entries", "foods", "workouts", "data", "results")
                .firstNotNullOfOrNull { el[it] as? JsonArray }
            else -> null
        }
        runCatching { Json.parseToJsonElement(t) }.getOrNull()?.let { root -> asArray(root)?.let { return it } }
        val start = t.indexOf('[')
        val end = t.lastIndexOf(']')
        if (start >= 0 && end > start) {
            runCatching { Json.parseToJsonElement(t.substring(start, end + 1)) as? JsonArray }.getOrNull()?.let { return it }
        }
        val os = t.indexOf('{')
        val oe = t.lastIndexOf('}')
        if (os >= 0 && oe > os) {
            runCatching { asArray(Json.parseToJsonElement(t.substring(os, oe + 1))) }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun str(o: JsonObject, vararg keys: String): String? {
        for (k in keys) {
            val p = o[k] as? JsonPrimitive ?: continue
            p.contentOrNull?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun num(o: JsonObject, vararg keys: String): Double? {
        for (k in keys) {
            val p = o[k] as? JsonPrimitive ?: continue
            p.doubleOrNull?.let { return it }
            p.contentOrNull?.trim()?.replace(',', '.')?.toDoubleOrNull()?.let { return it }
        }
        return null
    }

    private fun int(o: JsonObject, min: Int, max: Int, vararg keys: String): Int =
        (num(o, *keys) ?: 0.0).roundToInt().coerceIn(min, max)

    /** Decimal variant for nutrition values (one decimal place, kept instead of rounded to Int). */
    private fun dec(o: JsonObject, min: Double, max: Double, vararg keys: String): Double =
        (num(o, *keys) ?: 0.0).round1().coerceIn(min, max)

    private fun parseDate(raw: String?): LocalDate? {
        val t = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        runCatching { LocalDate.parse(t.take(10)) }.getOrNull()?.let { if (it.year in 2000..2100) return it }
        for (f in CsvImporter.DATE_FORMATS) {
            val dt = CsvImporter.parseDt(f, t) ?: continue
            return dt.toLocalDate().takeIf { it.year in 2000..2100 }
        }
        return null
    }

    private fun mealOf(raw: String?): String {
        normalizeMeal(raw)?.let { return it }
        val t = raw?.lowercase(Locale.ROOT).orEmpty()
        return when {
            t.contains("frühstück") || t.contains("fruehstueck") || t.contains("morgen") -> "breakfast"
            t.contains("mittag") -> "lunch"
            t.contains("abend") -> "dinner"
            else -> "snack"
        }
    }

    private fun fmtNum(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else String.format(java.util.Locale.US, "%.1f", v)

    private fun exerciseText(el: JsonElement?): String? {
        val arr = el as? JsonArray ?: return null
        val parts = arr.mapNotNull { e ->
            when (e) {
                is JsonPrimitive -> e.contentOrNull?.takeIf { it.isNotBlank() }
                is JsonObject -> {
                    val en = str(e, "name", "exercise") ?: return@mapNotNull null
                    val sets = (e["sets"] as? JsonArray)?.mapNotNull { s ->
                        when (s) {
                            is JsonPrimitive -> s.contentOrNull
                            is JsonObject -> {
                                val w = num(s, "weight", "kg", "load")
                                val r = num(s, "reps", "repetitions")?.roundToInt()
                                when {
                                    w != null && r != null -> "${fmtNum(w)}x$r"
                                    r != null -> "$r reps"
                                    w != null -> fmtNum(w)
                                    else -> null
                                }
                            }
                            else -> null
                        }
                    }?.filter { it.isNotBlank() }
                    if (sets.isNullOrEmpty()) en else "$en: ${sets.joinToString(", ")}"
                }
                else -> null
            }
        }
        return parts.joinToString("; ").takeIf { it.isNotBlank() }
    }
}
