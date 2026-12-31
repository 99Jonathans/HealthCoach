package com.example.healthcoach.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.example.healthcoach.R
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Result of a food CSV parse. [recognized] is true when a food table header was found, even if no row was valid. */
data class FoodCsvResult(
    val foods: List<Food>,
    val note: String,
    val skipped: Int = 0,
    val recognized: Boolean = false
)

/**
 * Imports food diary entries from a CSV export (Cronometer "Daily Nutrition", the app's own food export,
 * or any table with a date, food and calories/macros columns).
 *
 * Header detection: every candidate delimiter (comma, semicolon, tab) is parsed and the header row is
 * searched in the first lines. Columns are matched by header names (English/German, units in brackets
 * ignored), not by position. Cronometer meal-group rows ("Breakfast", "Lunch", ...) become one entry per
 * meal named "Cronometer · <group>"; "Total" rows are skipped so nothing is counted twice.
 *
 * Stable IDs: date + meal + name (plus an occurrence suffix for repeated entries) give a deterministic id,
 * so re-importing the same file updates the same rows instead of adding duplicates.
 */
object FoodCsvImporter {
    // Headers that belong to a workout export; such a file must never be read as food.
    private val WORKOUT_HEADERS = listOf("duration", "workout", "exercise", "reps", "repetitions", "sets", "routine", "program")

    private class Columns(
        val headerRow: Int,
        /** Optional "id" column from our own export: re-importing updates the same rows. */
        val id: Int?,
        val date: Int,
        val name: Int?,
        val meal: Int?,
        val kcal: Int?,
        val protein: Int?,
        val carbs: Int?,
        val fat: Int?,
        val fiber: Int?,
        val sugar: Int?,
        val sodium: Int?,
        val grams: Int?,
        val planned: Int?,
        val dishId: Int?,
        val cronometer: Boolean,
        val normalized: List<String>,
        val nutritionCount: Int
    )

    private fun norm(s: String): String = s.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun score(c: Columns): Int =
        c.nutritionCount * 10 + (if (c.date >= 0) 20 else 0) + (if (c.name != null) 5 else 0) +
            (if (c.meal != null) 3 else 0) + (if (c.cronometer) 2 else 0)

    private fun findColumns(rows: List<List<String>>): Columns? {
        var best: Columns? = null
        var bestScore = Int.MIN_VALUE
        for (i in 0 until minOf(rows.size, 15)) {
            val raw = rows[i]
            if (raw.size < 2) continue
            val h = raw.map { norm(it) }
            val taken = mutableSetOf<Int>()
            // Only our own export signature (DishId + Planned + Sodium columns) may carry trusted row ids.
            // A third-party export with an "id" column must never overwrite local rows with those ids.
            val ownExport = h.any { it == "dishid" || it == "dish id" } &&
                h.any { it == "planned" || it == "geplant" } &&
                h.any { it == "sodium mg" || it == "sodium" || it == "natrium mg" }
            val id = if (ownExport) h.indices.firstOrNull { it !in taken && (h[it] == "id" || h[it] == "entry id" || h[it] == "row id") }
                ?.also { taken += it } else null
            fun find(keys: List<String>, reject: (String) -> Boolean = { false }, containsOk: (String) -> Boolean = { true }): Int? {
                for (k in keys) h.indices.firstOrNull { it !in taken && h[it] == k }?.let { taken += it; return it }
                for (k in keys) h.indices.firstOrNull {
                    it !in taken && h[it].contains(k) && containsOk(h[it]) && !reject(h[it])
                }?.let { taken += it; return it }
                return null
            }

            // A workout export may contain "Calories" too: reject it before any column is accepted.
            if (h.any { cell -> WORKOUT_HEADERS.any { w -> cell == w || cell.startsWith("$w ") || cell.contains(" $w") } }) continue

            val explicitFood = h.any { it == "food name" || it == "food" || it == "food item" || it == "lebensmittel" || it == "speise" || it.startsWith("food name ") }
            val date = find(listOf("date", "day", "datum", "tag", "logged on", "logged", "start date", "day date", "consumed on")) {
                it.length <= 20 && !it.contains("time") && !it.contains("update")
            }
            val kcal = find(listOf("energy kcal", "kcal", "calories", "calorie", "energy calories", "energie kcal", "kalorien", "energie", "energy")) {
                !it.contains("kj")
            }
            val protein = find(listOf("protein g", "protein", "protein grams", "protein total", "eiweiss", "eiweiß")) {
                !it.contains("percent") && !it.contains("prozent")
            }
            val carbs = find(
                listOf("carbs g", "carbs", "carbohydrate g", "carbohydrates g", "carbohydrate", "carbohydrates", "carb g", "kohlenhydrate g", "kohlenhydrate"),
                reject = { it.contains("net") }
            ) { !it.contains("percent") && !it.contains("prozent") }
            val fat = find(listOf("fat g", "fat", "fett g", "fett", "total fat g", "total fat")) {
                !it.contains("satur") && !it.contains("trans") && !it.contains("poly") && !it.contains("mono") &&
                    !it.contains("percent") && !it.contains("prozent") && !it.contains("gesatt") &&
                    !it.contains("gesätt") && !it.contains("fettsauren") && !it.contains("fettsäuren") &&
                    !it.contains("mehrfach") && !it.contains("einfach")
            }
            val fiber = find(listOf("fiber g", "fiber", "fibre g", "fibre", "dietary fiber g", "dietary fiber", "ballaststoffe g", "ballaststoffe"))
            val sugar = find(
                listOf("sugars g", "sugar g", "total sugars g", "total sugar g", "sugars", "sugar", "zucker g", "zucker")
            ) { !it.contains("alcohol") && !it.contains("added") && !it.contains("zugesetzt") }
            val sodium = find(listOf("sodium mg", "sodium", "natrium mg", "natrium"))
            val name = find(listOf("food name", "food", "food item", "name", "item", "text", "title", "product", "lebensmittel", "speise", "produkt", "description")) {
                !it.contains("brand") && !it.contains("group") && !it.contains("meal") && !it.contains("category") && !it.contains("marke")
            }
            val meal = find(listOf("group", "meal", "meal name", "diary group", "mahlzeit", "meal type")) { !it.contains("food group") }
            val grams = find(
                listOf("grams", "gram", "gramm", "weight g", "serving g", "portion g", "amount g", "quantity g", "menge g", "menge in g")
            ) {
                !it.contains("protein") && !it.contains("carbs") && !it.contains("fat") && !it.contains("fiber") && !it.contains("sugar")
            }
            val planned = find(listOf("planned", "geplant"))
            val dishId = if (ownExport) h.indices.firstOrNull { it !in taken && (h[it] == "dishid" || h[it] == "dish id") }?.also { taken += it } else null
            val nutrition = listOf(kcal, protein, carbs, fat, fiber, sugar, sodium).count { it != null }
            // Food table: needs a date and either nutrition columns or an explicit food-name column.
            if (date == null || (nutrition == 0 && !explicitFood)) continue
            val cols = Columns(
                headerRow = i, id = id, date = date, name = name, meal = meal, kcal = kcal, protein = protein,
                carbs = carbs, fat = fat, fiber = fiber, sugar = sugar, sodium = sodium, grams = grams,
                planned = planned, dishId = dishId, cronometer = h.any { it == "energy kcal" || it == "completed" }, normalized = h,
                nutritionCount = nutrition
            )
            val s = score(cols)
            if (s > bestScore) { bestScore = s; best = cols }
        }
        return best
    }

    private fun mealFor(raw: String): String {
        val t = raw.trim().lowercase(Locale.ROOT)
        return normalizeMeal(t) ?: when {
            t.contains("frühstück") || t.contains("fruehstueck") -> "breakfast"
            t.contains("mittag") -> "lunch"
            t.contains("abend") -> "dinner"
            else -> "snack"
        }
    }

    private fun idFor(date: String, meal: String, name: String, occurrence: Int): Long {
        val key = "food|$date|$meal|$name" + if (occurrence > 0) "#$occurrence" else ""
        // High positive range keeps imported rows apart from auto-generated ids (as in the workout importer).
        return (1L shl 42) + (key.hashCode().toLong() and 0xFFFFFFFFL)
    }

    fun parse(cr: ContentResolver, uri: Uri, ctx: Context): FoodCsvResult {
        val raw = CsvText.read(cr, uri) ?: return FoodCsvResult(emptyList(), ctx.getString(R.string.data_food_csv_could_not_open))
        return parseText(raw, ctx)
    }

    fun parseText(raw: String, ctx: Context): FoodCsvResult {
        val text = raw.removePrefix("\uFEFF")
        if (text.isBlank()) return FoodCsvResult(emptyList(), ctx.getString(R.string.data_food_csv_empty))
        var bestRows: List<List<String>>? = null
        var best: Columns? = null
        var bestScore = Int.MIN_VALUE
        for (d in charArrayOf(',', ';', '\t')) {
            val rows = CsvImporter.parseCsv(text, d)
            val c = findColumns(rows) ?: continue
            val s = score(c)
            if (s > bestScore) { bestScore = s; bestRows = rows; best = c }
        }
        val cols = best
        val rows = bestRows
        if (cols == null || rows == null) return FoodCsvResult(emptyList(), ctx.getString(R.string.data_food_csv_no_header))
        if (cols.nutritionCount == 0) {
            return FoodCsvResult(emptyList(), ctx.getString(R.string.data_food_csv_no_nutrition), recognized = true)
        }
        val data = rows.drop(cols.headerRow + 1)
        if (data.isEmpty()) return FoodCsvResult(emptyList(), ctx.getString(R.string.data_food_csv_no_data_rows), recognized = true)

        fun cell(r: List<String>, c: Int?): String = c?.let { r.getOrNull(it) }?.trim().orEmpty()
        fun isTotal(r: List<String>): Boolean {
            val g = cell(r, cols.meal).lowercase(Locale.ROOT)
            return g == "total" || g == "totals" || g.endsWith(" total") || g.endsWith(" totals")
        }
        val dataRows = data.filterNot { isTotal(it) }
        val dateValues = dataRows.mapNotNull { it.getOrNull(cols.date)?.takeIf { s -> s.isNotBlank() } }
        if (dateValues.isEmpty()) return FoodCsvResult(emptyList(), ctx.getString(R.string.data_food_csv_no_data_rows), recognized = true)
        val fmt = CsvImporter.DATE_FORMATS.firstOrNull { f ->
            dateValues.count { CsvImporter.parseDt(f, it) != null } >= max(1.0, dateValues.size * 0.9)
        } ?: return FoodCsvResult(emptyList(), ctx.getString(R.string.data_food_csv_bad_date_format), recognized = true)

        val sodiumToMg = cols.sodium?.let { i ->
            val h = cols.normalized[i]
            h.contains(" g") && !h.contains("mg") && !h.contains("mcg")
        } ?: false
        val out = ArrayList<Food>()
        val occurrences = HashMap<String, Int>()
        var skipped = 0

        for (r in dataRows) {
            val dt = CsvImporter.parseDt(fmt, cell(r, cols.date)) ?: run { skipped++; null } ?: continue
            val date = dt.toLocalDate().toString()
            val mealRaw = cell(r, cols.meal)
            val meal = mealFor(mealRaw)
            val rawName = cell(r, cols.name)
            val name = when {
                rawName.isNotBlank() -> rawName
                cols.cronometer && mealRaw.isNotBlank() -> ctx.getString(R.string.data_food_csv_group_name, mealRaw.take(40))
                cols.cronometer -> ctx.getString(R.string.data_food_csv_cronometer_total)
                cols.name == null && mealRaw.isNotBlank() -> mealRaw
                else -> run { skipped++; null } ?: continue
            }.take(120)
            // Nutrition values keep one decimal place; grams stay whole numbers.
            fun dec(c: Int?, scale: Double = 1.0): Double =
                (CsvImporter.num(cell(r, c)) * scale).coerceAtLeast(0.0).round1()
            fun int(c: Int?, scale: Double = 1.0): Int = dec(c, scale).roundToInt()
            val plannedRaw = cell(r, cols.planned).lowercase(Locale.ROOT)
            val planned = plannedRaw == "true" || plannedRaw == "1" || plannedRaw == "yes" || plannedRaw == "ja"
            val key = "$date|$meal|$name"
            val occ = occurrences.getOrPut(key) { 0 }
            occurrences[key] = occ + 1
            // An explicit id column from our own export wins so a re-import updates that row instead of adding one.
            val explicitId = cell(r, cols.id).toLongOrNull()?.takeIf { it > 0L }
            out += Food(
                id = explicitId ?: idFor(date, meal, name, occ), date = date, text = name,
                kcal = dec(cols.kcal), protein = dec(cols.protein), carbs = dec(cols.carbs), fat = dec(cols.fat),
                meal = meal, fiber = dec(cols.fiber), sugar = dec(cols.sugar),
                sodium = dec(cols.sodium, if (sodiumToMg) 1000.0 else 1.0),
                grams = int(cols.grams), planned = planned,
                dishId = cell(r, cols.dishId).toLongOrNull()?.takeIf { it > 0L } ?: 0L
            )
        }
        if (out.isEmpty()) return FoodCsvResult(emptyList(), ctx.getString(R.string.data_food_csv_no_valid_rows), skipped, recognized = true)
        fun label(c: Int?): String = c?.let { "\"${rows[cols.headerRow].getOrNull(it).orEmpty().trim()}\"" } ?: "\u2014"
        val note = ctx.getString(R.string.data_food_csv_result, out.size) +
            (if (skipped > 0) ctx.getString(R.string.data_food_csv_result_skipped, skipped) else "") +
            ctx.getString(R.string.data_food_csv_result_columns, label(cols.date), label(cols.name ?: cols.meal), label(cols.kcal))
        return FoodCsvResult(out.distinctBy { it.id }, note, skipped, recognized = true)
    }
}
