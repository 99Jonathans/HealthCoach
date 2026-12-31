package com.example.healthcoach.data

import java.util.Locale

import android.content.Context
import android.net.Uri
import com.example.healthcoach.R
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * One automatic entry point for CSV files. Food tables (Cronometer "Daily Nutrition", the app's own
 * food export, other food apps) are detected by their headers first, workout exports (LiftOff, per-set
 * exports) second. Both Settings buttons use this router, so picking the wrong button never writes
 * rows into the wrong table; a recognised food table without usable rows returns its explanation
 * instead of falling through to the workout parser.
 */
object CsvImport {
    sealed class Parsed {
        data class Foods(val result: FoodCsvResult) : Parsed()
        data class Workouts(val result: CsvResult) : Parsed()
        /** [isFoodTable] is true for a recognised food table without usable rows (e.g. no nutrients). */
        data class None(val note: String, val isFoodTable: Boolean = false) : Parsed()
    }

    /** Saved import summary. [kind] is "food", "workout" or "" when nothing was written. */
    data class Outcome(val kind: String, val added: Int, val updated: Int, val skipped: Int, val message: String)

    fun parse(ctx: Context, raw: String): Parsed {
        val food = FoodCsvImporter.parseText(raw, ctx)
        if (food.foods.isNotEmpty()) return Parsed.Foods(food)
        if (food.recognized) return Parsed.None(food.note, isFoodTable = true)
        val csv = CsvImporter.parseText(raw, ctx)
        if (csv.workouts.isNotEmpty()) return Parsed.Workouts(csv)
        return Parsed.None(csv.note.ifBlank { food.note })
    }

    suspend fun importText(ctx: Context, raw: String): Outcome = when (val p = parse(ctx, raw)) {
        is Parsed.Foods -> {
            val existing = AppDb.get(ctx).dao().allFood().map { it.id }.toSet()
            val added = p.result.foods.count { it.id !in existing }
            Repo.saveFoods(ctx, p.result.foods)
            val updated = p.result.foods.size - added
            Outcome(
                "food", added, updated, p.result.skipped,
                ctx.getString(R.string.data_food_csv_import_result, added, updated, p.result.skipped)
            )
        }
        is Parsed.Workouts -> {
            val existing = AppDb.get(ctx).dao().csvWorkoutIds().toSet()
            val added = p.result.workouts.count { it.id !in existing }
            Repo.saveWorkouts(ctx, p.result.workouts)
            val updated = p.result.workouts.size - added
            Outcome(
                "workout", added, updated, p.result.skipped,
                ctx.getString(R.string.data_csv_import_result, added, updated, p.result.skipped)
            )
        }
        is Parsed.None -> Outcome("", 0, 0, 0, p.note)
    }

    /** Reads a file URI (encoding-aware) and imports food or workouts automatically. */
    suspend fun importUri(ctx: Context, uri: Uri): Outcome {
        val raw = CsvText.read(ctx.contentResolver, uri)
            ?: return Outcome("", 0, 0, 0, ctx.getString(R.string.data_csv_could_not_open))
        val outcome = importText(ctx, raw)
        if (outcome.kind.isNotBlank()) {
            ImportHistoryStore.recordOutcome(ctx, FileUtil.displayName(ctx, uri), outcome)
        }
        return outcome
    }

    // ---- Column mapping for unknown CSV tables ----

    /** Fields a user can assign to the columns of an unknown table when reading it as food. */
    enum class Field(val header: String) {
        IGNORE(""), DATE("Date"), NAME("Food"), MEAL("Meal"), KCAL("Kcal"), PROTEIN("Protein"),
        CARBS("Carbs"), FAT("Fat"), FIBER("Fiber"), SUGAR("Sugar"), SODIUM("Sodium"),
        GRAMS("Grams"), PLANNED("Planned")
    }

    /** A raw delimited table: first row is the header, [dataRows] the remaining rows. */
    data class Table(val delimiter: Char, val header: List<String>, val dataRows: List<List<String>>) {
        val columnCount: Int get() = header.size
    }

    /**
     * Reads an arbitrary delimited text as a table (comma, semicolon or tab). A short preamble
     * before the header row is skipped: the header is the first row with at least two cells.
     * Returns null when the text is no table with at least one data row.
     */
    fun rawTable(raw: String, delimiter: Char? = null): Table? {
        val text = raw.removePrefix("\uFEFF").trim()
        if (text.isEmpty()) return null
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        val del = delimiter ?: listOf(',', ';', '\t')
            .maxByOrNull { d -> firstLine.count { it == d } }
            ?.takeIf { firstLine.contains(it) } ?: return null
        val rows = CsvImporter.parseCsv(text, del)
        val headerIdx = rows.indexOfFirst { it.size >= 2 }
        if (headerIdx < 0) return null
        val tableRows = rows.drop(headerIdx)
        if (tableRows.size < 2) return null
        val header = tableRows[0].mapIndexed { i, s -> s.trim().ifBlank { "?" } }
        val body = tableRows.drop(1).filter { r -> r.any { it.isNotBlank() } }
        if (body.isEmpty()) return null
        return Table(del, header, body)
    }

    /** Header-name guess for the mapping dialog (still editable by the user). */
    fun guessMapping(table: Table): Map<Int, Field> = table.header.mapIndexed { i, raw ->
        val h = raw.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        val field = when {
            h == "id" || h == "index" || h == "nr" -> Field.IGNORE
            h == "date" || h == "day" || h == "datum" || h == "tag" || h.contains("date") && !h.contains("update") -> Field.DATE
            h == "meal" || h == "group" || h == "mahlzeit" -> Field.MEAL
            h.contains("kcal") || h.contains("calorie") || h.contains("energy") || h.contains("kalorien") || h.contains("energie") -> Field.KCAL
            h.contains("protein") || h.contains("eiweiss") || h.contains("eiweiß") -> Field.PROTEIN
            h.contains("net carb") -> Field.IGNORE
            h.contains("carb") || h.contains("kohlenhydrat") -> Field.CARBS
            h.contains("satur") || h.contains("trans") || h.contains("gesatt") || h.contains("gesätt") -> Field.IGNORE
            h.contains("fat") || h.contains("fett") -> Field.FAT
            h.contains("fiber") || h.contains("fibre") || h.contains("ballaststoff") -> Field.FIBER
            h.contains("sugar") || h.contains("zucker") -> Field.SUGAR
            h.contains("sodium") || h.contains("natrium") -> Field.SODIUM
            h.contains("gram") || h.contains("gramm") || h.contains("weight") || h.contains("portion") || h.contains("menge") || h.contains("quantity") -> Field.GRAMS
            h.contains("planned") || h.contains("geplant") -> Field.PLANNED
            h == "food" || h == "name" || h == "item" || h == "text" || h == "product" ||
                h == "lebensmittel" || h == "speise" || h == "produkt" || h.contains("food name") -> Field.NAME
            else -> Field.IGNORE
        }
        i to field
    }.toMap()

    /**
     * Builds a canonical food CSV (our own header names) from [table] with the user's [mapping].
     * Returns null when the mapping has no date, no nutrition column or no name/meal column.
     */
    fun buildMappedCsv(table: Table, mapping: Map<Int, Field>): String? {
        val cols = mapping.entries.filter { it.value != Field.IGNORE }.sortedBy { it.key }
        val fields = cols.map { it.value }
        if (fields.count { it == Field.DATE } != 1) return null
        if (fields.none { it == Field.NAME || it == Field.MEAL }) return null
        if (fields.none { it in setOf(Field.KCAL, Field.PROTEIN, Field.CARBS, Field.FAT) }) return null
        fun cell(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""
        val sb = StringBuilder()
        sb.append(fields.joinToString(",") { it.header }).append('\n')
        for (r in table.dataRows) {
            // Rows without a date value are kept (the importer counts them as skipped) but blank rows are dropped.
            if (r.all { it.isBlank() }) continue
            sb.append(cols.joinToString(",") { cell(r.getOrNull(it.key).orEmpty().trim()) }).append('\n')
        }
        return sb.toString()
    }

    /** Imports a table the user mapped to food columns and records it in the import history. */
    suspend fun importMapped(ctx: Context, name: String, table: Table, mapping: Map<Int, Field>): Outcome {
        val csv = buildMappedCsv(table, mapping)
            ?: return Outcome("", 0, 0, 0, ctx.getString(R.string.imp2_mapping_incomplete))
        val outcome = importText(ctx, csv)
        if (outcome.kind.isNotBlank()) ImportHistoryStore.recordOutcome(ctx, name, outcome)
        return outcome
    }
}

/**
 * Local import history shown in Settings (device only, never part of backups). One entry per
 * imported file or mapped table: name, time, kind and counts.
 */
object ImportHistoryStore {
    private const val KEY = "import_history"
    private const val MAX = 30

    data class Entry(
        val name: String,
        val ts: Long,
        val kind: String,
        val added: Int,
        val updated: Int,
        val skipped: Int
    )

    fun load(ctx: Context): List<Entry> {
        val raw = Tokens(ctx).str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyList()
        val arr = runCatching { Json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = (o["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (name.isBlank()) return@mapNotNull null
            Entry(
                name = name,
                ts = (o["ts"] as? JsonPrimitive)?.longOrNull ?: 0L,
                kind = (o["kind"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                added = (o["added"] as? JsonPrimitive)?.intOrNull ?: 0,
                updated = (o["updated"] as? JsonPrimitive)?.intOrNull ?: 0,
                skipped = (o["skipped"] as? JsonPrimitive)?.intOrNull ?: 0
            )
        }
    }

    fun record(
        ctx: Context, name: String, kind: String, added: Int, updated: Int, skipped: Int,
        ts: Long = System.currentTimeMillis()
    ) {
        if (kind.isBlank()) return
        if (added <= 0 && updated <= 0 && skipped <= 0) return
        val entry = Entry(name.trim().ifBlank { "?" }.take(120), ts, kind, added.coerceAtLeast(0), updated.coerceAtLeast(0), skipped.coerceAtLeast(0))
        val list = (listOf(entry) + load(ctx)).take(MAX)
        val arr: JsonArray = buildJsonArray {
            list.forEach { e ->
                add(buildJsonObject {
                    put("name", e.name); put("ts", e.ts); put("kind", e.kind)
                    put("added", e.added); put("updated", e.updated); put("skipped", e.skipped)
                })
            }
        }
        Tokens(ctx).put(KEY, arr.toString())
    }

    fun recordOutcome(ctx: Context, name: String, outcome: CsvImport.Outcome, ts: Long = System.currentTimeMillis()) {
        if (outcome.kind.isBlank()) return
        record(ctx, name, outcome.kind, outcome.added, outcome.updated, outcome.skipped, ts)
    }

    fun clear(ctx: Context) {
        Tokens(ctx).put(KEY, "")
    }
}
