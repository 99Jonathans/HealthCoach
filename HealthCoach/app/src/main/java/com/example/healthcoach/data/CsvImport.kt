package com.example.healthcoach.data

import android.content.Context
import android.net.Uri
import com.example.healthcoach.R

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
        return importText(ctx, raw)
    }
}
