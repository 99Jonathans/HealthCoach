package com.example.healthcoach.data

import java.util.Locale

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v1 -> v2: rebuilds the five base tables of the earliest beta.
 * The v1 schema was never exported, so each table is recreated in the exact v2 shape and every column that
 * exists in the old table is copied. Missing tables/columns get safe defaults; existing rows are never dropped.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        rebuildV1Table(
            db, "daily",
            "CREATE TABLE `{t}` (date TEXT NOT NULL, steps INTEGER NOT NULL, kcalBurned REAL NOT NULL, " +
                "avgHr INTEGER NOT NULL, minHr INTEGER NOT NULL, maxHr INTEGER NOT NULL, sleepMin INTEGER NOT NULL, " +
                "deepMin INTEGER NOT NULL, remMin INTEGER NOT NULL, lightMin INTEGER NOT NULL, awakeMin INTEGER NOT NULL, " +
                "PRIMARY KEY(date))",
            listOf(
                V1Column("date", "''"), V1Column("steps", "0"), V1Column("kcalBurned", "0.0"),
                V1Column("avgHr", "0"), V1Column("minHr", "0"), V1Column("maxHr", "0"),
                V1Column("sleepMin", "0"), V1Column("deepMin", "0"), V1Column("remMin", "0"),
                V1Column("lightMin", "0"), V1Column("awakeMin", "0")
            )
        )
        rebuildV1Table(
            db, "body",
            "CREATE TABLE `{t}` (ts INTEGER NOT NULL, weightKg REAL, fatPct REAL, muscleKg REAL, PRIMARY KEY(ts))",
            listOf(
                V1Column("ts", "0"), V1Column("weightKg", "NULL", nullable = true),
                V1Column("fatPct", "NULL", nullable = true), V1Column("muscleKg", "NULL", nullable = true)
            )
        )
        rebuildV1Table(
            db, "workout",
            "CREATE TABLE `{t}` (id INTEGER NOT NULL, date TEXT NOT NULL, startTs INTEGER NOT NULL, " +
                "name TEXT NOT NULL, type TEXT NOT NULL, durationMin INTEGER NOT NULL, distanceKm REAL NOT NULL, " +
                "kcal REAL NOT NULL, avgHr REAL NOT NULL, description TEXT NOT NULL, source TEXT NOT NULL, PRIMARY KEY(id))",
            listOf(
                V1Column("id", "rowid"), V1Column("date", "''"), V1Column("startTs", "0"),
                V1Column("name", "'Workout'"), V1Column("type", "'Workout'"), V1Column("durationMin", "0"),
                V1Column("distanceKm", "0.0"), V1Column("kcal", "0.0"), V1Column("avgHr", "0.0"),
                V1Column("description", "''"), V1Column("source", "'manual'")
            )
        )
        rebuildV1Table(
            db, "food",
            "CREATE TABLE `{t}` (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, date TEXT NOT NULL, text TEXT NOT NULL, " +
                "kcal INTEGER NOT NULL, protein INTEGER NOT NULL, carbs INTEGER NOT NULL, fat INTEGER NOT NULL)",
            listOf(
                V1Column("id", "rowid"), V1Column("date", "''"), V1Column("text", "''"),
                V1Column("kcal", "0"), V1Column("protein", "0"), V1Column("carbs", "0"), V1Column("fat", "0")
            )
        )
        rebuildV1Table(
            db, "chat",
            "CREATE TABLE `{t}` (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, role TEXT NOT NULL, content TEXT NOT NULL, ts INTEGER NOT NULL)",
            listOf(
                V1Column("id", "rowid"), V1Column("role", "'user'"), V1Column("content", "''"), V1Column("ts", "0")
            )
        )
    }
}

private data class V1Column(val name: String, val fallback: String, val nullable: Boolean = false)

/** Recreates [table] with [createSql] and copies all matching columns from the old table (if it exists). */
private fun rebuildV1Table(db: SupportSQLiteDatabase, table: String, createSql: String, columns: List<V1Column>) {
    val exists = db.query(
        "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? COLLATE NOCASE", arrayOf(table)
    ).use { it.moveToFirst() }
    if (!exists) {
        db.execSQL(createSql.replace("{t}", table))
        return
    }
    val oldColumns = HashSet<String>()
    db.query("PRAGMA table_info(`$table`)").use { c ->
        val nameIndex = c.getColumnIndex("name")
        while (c.moveToNext()) if (nameIndex >= 0) c.getString(nameIndex)?.lowercase(Locale.ROOT)?.let { oldColumns += it }
    }
    val temp = "_hc_v1_$table"
    db.execSQL("DROP TABLE IF EXISTS `$temp`")
    db.execSQL(createSql.replace("{t}", temp))
    val into = columns.joinToString(", ") { "`${it.name}`" }
    val from = columns.joinToString(", ") { col ->
        if (col.name.lowercase(Locale.ROOT) in oldColumns) {
            if (col.nullable) "`${col.name}`" else "COALESCE(`${col.name}`, ${col.fallback})"
        } else col.fallback
    }
    db.execSQL("INSERT INTO `$temp` ($into) SELECT $from FROM `$table`")
    db.execSQL("DROP TABLE `$table`")
    db.execSQL("ALTER TABLE `$temp` RENAME TO `$table`")
}

/** v2 -> v3: meals for food entries, one chat thread per coach persona. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE food ADD COLUMN meal TEXT NOT NULL DEFAULT 'snack'")
        db.execSQL("ALTER TABLE chat ADD COLUMN context TEXT NOT NULL DEFAULT 'general'")
    }
}

/** v3 -> v4: water tracking, weekly reports, Health Connect export ids. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE food ADD COLUMN hcId TEXT")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS water (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "date TEXT NOT NULL, amountMl INTEGER NOT NULL, ts INTEGER NOT NULL, hcId TEXT)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS report (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "weekStart TEXT NOT NULL, createdTs INTEGER NOT NULL, text TEXT NOT NULL)"
        )
    }
}

/** v4 -> v5: fiber, favorite foods, meal templates. Keeps all existing data. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE food ADD COLUMN fiber INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS custom_food (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, " +
                "kcal INTEGER NOT NULL, protein INTEGER NOT NULL, carbs INTEGER NOT NULL, fat INTEGER NOT NULL, " +
                "fiber INTEGER NOT NULL, favorite INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS meal_template (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "name TEXT NOT NULL, meal TEXT NOT NULL, items TEXT NOT NULL)"
        )
    }
}

/** v5 -> v6: chat threads. Existing messages are moved into one "Earlier chat" thread per persona. */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS chat_thread (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, createdTs INTEGER NOT NULL, context TEXT NOT NULL)")
        db.execSQL("ALTER TABLE chat ADD COLUMN threadId INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE chat ADD COLUMN imagePath TEXT")
        db.execSQL("INSERT INTO chat_thread (title, createdTs, context) SELECT 'Earlier chat', CAST(strftime('%s','now') AS INTEGER) * 1000, context FROM (SELECT DISTINCT context FROM chat)")
        db.execSQL("UPDATE chat SET threadId = (SELECT id FROM chat_thread WHERE chat_thread.context = chat.context)")
    }
}

/** v6 -> v7: report kind (daily/weekly/monthly) and workout routines. Keeps all existing data. */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE report ADD COLUMN kind TEXT NOT NULL DEFAULT 'weekly'")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS routine (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "name TEXT NOT NULL, createdTs INTEGER NOT NULL, items TEXT NOT NULL)"
        )
    }
}

/** v7 -> v8: optional sugar (g) and sodium (mg) for food entries. Keeps all existing data. */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE food ADD COLUMN sugar INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE food ADD COLUMN sodium INTEGER NOT NULL DEFAULT 0")
    }
}

/** v8 -> v9: intermittent fasting sessions. Keeps all existing data. */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS fast (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "startTs INTEGER NOT NULL, endTs INTEGER, goalMin INTEGER NOT NULL)"
        )
    }
}

/** v9 -> v10: eaten grams and planned flag for food, saved household portions. Keeps all existing data. */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE food ADD COLUMN grams INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE food ADD COLUMN planned INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS portion (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "foodKey TEXT NOT NULL, label TEXT NOT NULL, grams INTEGER NOT NULL)"
        )
    }
}

/** v10 -> v11: weekly meal plan, shopping list, cached products, extra Health Connect metrics. Keeps all data. */
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE daily ADD COLUMN hrvMs REAL NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE daily ADD COLUMN spo2 REAL NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE daily ADD COLUMN respRate REAL NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE daily ADD COLUMN restingHr INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS meal_plan (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "date TEXT NOT NULL, meal TEXT NOT NULL, name TEXT NOT NULL, servingsX100 INTEGER NOT NULL, " +
                "kcal INTEGER NOT NULL, protein INTEGER NOT NULL, carbs INTEGER NOT NULL, fat INTEGER NOT NULL, " +
                "fiber INTEGER NOT NULL, grams INTEGER NOT NULL, recipe TEXT NOT NULL, ingredients TEXT NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS shopping_item (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "name TEXT NOT NULL, amount TEXT NOT NULL, done INTEGER NOT NULL, createdTs INTEGER NOT NULL, fromPlan INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS product_cache (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "name TEXT NOT NULL, brand TEXT NOT NULL, store TEXT NOT NULL, source TEXT NOT NULL, " +
                "kcal100 REAL NOT NULL, protein100 REAL NOT NULL, carbs100 REAL NOT NULL, fat100 REAL NOT NULL, " +
                "fiber100 REAL NOT NULL, sugar100 REAL NOT NULL, sodium100 REAL NOT NULL, servingG INTEGER NOT NULL, " +
                "lastUsedTs INTEGER NOT NULL)"
        )
    }
}

/** v12 -> v13: body measurements (waist, hip, chest, neck, arm). Keeps all data. */
val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS measurement (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "date TEXT NOT NULL, ts INTEGER NOT NULL, waistCm REAL NOT NULL, hipCm REAL NOT NULL, " +
                "chestCm REAL NOT NULL, neckCm REAL NOT NULL, armCm REAL NOT NULL)"
        )
    }
}

/** v11 -> v12: dishes (meal -> dish -> ingredients) and the dish link on food entries. Keeps all data. */
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS dish (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "date TEXT NOT NULL, meal TEXT NOT NULL, name TEXT NOT NULL, grams INTEGER NOT NULL, " +
                "createdTs INTEGER NOT NULL, recipe TEXT NOT NULL)"
        )
        db.execSQL("ALTER TABLE food ADD COLUMN dishId INTEGER NOT NULL DEFAULT 0")
    }
}

/** v13 -> v14: indices for the hot query columns (date lookups, thread chat, dish ingredients, reports, ...). Keeps all data. */
val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        listOf(
            "CREATE INDEX IF NOT EXISTS index_food_date ON food(date)",
            "CREATE INDEX IF NOT EXISTS index_food_dishId ON food(dishId)",
            "CREATE INDEX IF NOT EXISTS index_dish_date ON dish(date)",
            "CREATE INDEX IF NOT EXISTS index_water_date ON water(date)",
            "CREATE INDEX IF NOT EXISTS index_chat_threadId ON chat(threadId)",
            "CREATE INDEX IF NOT EXISTS index_chat_thread_context ON chat_thread(context)",
            "CREATE INDEX IF NOT EXISTS index_workout_date ON workout(date)",
            "CREATE INDEX IF NOT EXISTS index_workout_startTs ON workout(startTs)",
            "CREATE INDEX IF NOT EXISTS index_report_weekStart_kind ON report(weekStart, kind)",
            "CREATE INDEX IF NOT EXISTS index_meal_plan_date ON meal_plan(date)",
            "CREATE INDEX IF NOT EXISTS index_shopping_item_done ON shopping_item(done)",
            "CREATE INDEX IF NOT EXISTS index_portion_foodKey ON portion(foodKey)",
            "CREATE INDEX IF NOT EXISTS index_product_cache_lastUsedTs ON product_cache(lastUsedTs)",
            "CREATE INDEX IF NOT EXISTS index_measurement_date ON measurement(date)"
        ).forEach { db.execSQL(it) }
    }
}

/** v14 -> v15: Health Connect record id on workouts (update/delete of exported sessions). Keeps all data. */
val MIGRATION_14_15 = object : Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE workout ADD COLUMN hcId TEXT")
    }
}

/** v15 -> v16: body source (Health Connect cleanup) and structured workout sets. Keeps all data. */
val MIGRATION_15_16 = object : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE body ADD COLUMN source TEXT NOT NULL DEFAULT 'manual'")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS workout_set (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "workoutId INTEGER NOT NULL, exercise TEXT NOT NULL, exerciseIndex INTEGER NOT NULL, " +
                "setIndex INTEGER NOT NULL, weightKg REAL NOT NULL, reps INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_workout_set_workoutId ON workout_set(workoutId)")
    }
}

/** v16 -> v17: optional progress photos (local files, backed up only inside .hcb archives; encrypted when a backup password is set). Keeps all data. */
val MIGRATION_16_17 = object : Migration(16, 17) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS progress_photo (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "date TEXT NOT NULL, ts INTEGER NOT NULL, path TEXT NOT NULL, note TEXT NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_progress_photo_date ON progress_photo(date)")
    }
}

/**
 * v17 -> v18: decimal nutrition tracking (food, custom_food and meal_plan macros become REAL with one
 * decimal place) and per-set RPE / warm-up flags. Existing integer values keep their value (4 -> 4.0).
 */
val MIGRATION_17_18 = object : Migration(17, 18) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE workout_set ADD COLUMN rpe REAL")
        db.execSQL("ALTER TABLE workout_set ADD COLUMN warmup INTEGER NOT NULL DEFAULT 0")
        // food
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `_new_food` (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, date TEXT NOT NULL, " +
                "text TEXT NOT NULL, kcal REAL NOT NULL, protein REAL NOT NULL, carbs REAL NOT NULL, fat REAL NOT NULL, " +
                "meal TEXT NOT NULL, fiber REAL NOT NULL, sugar REAL NOT NULL, sodium REAL NOT NULL, hcId TEXT, " +
                "grams INTEGER NOT NULL, planned INTEGER NOT NULL, dishId INTEGER NOT NULL)"
        )
        db.execSQL(
            "INSERT INTO `_new_food` (id, date, text, kcal, protein, carbs, fat, meal, fiber, sugar, sodium, hcId, grams, planned, dishId) " +
                "SELECT id, date, text, kcal, protein, carbs, fat, meal, fiber, sugar, sodium, hcId, grams, planned, dishId FROM food"
        )
        db.execSQL("DROP TABLE food")
        db.execSQL("ALTER TABLE `_new_food` RENAME TO food")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_food_date ON food(date)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_food_dishId ON food(dishId)")
        // custom_food
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `_new_custom_food` (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, " +
                "kcal REAL NOT NULL, protein REAL NOT NULL, carbs REAL NOT NULL, fat REAL NOT NULL, fiber REAL NOT NULL, " +
                "favorite INTEGER NOT NULL)"
        )
        db.execSQL(
            "INSERT INTO `_new_custom_food` (id, name, kcal, protein, carbs, fat, fiber, favorite) " +
                "SELECT id, name, kcal, protein, carbs, fat, fiber, favorite FROM custom_food"
        )
        db.execSQL("DROP TABLE custom_food")
        db.execSQL("ALTER TABLE `_new_custom_food` RENAME TO custom_food")
        // meal_plan
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `_new_meal_plan` (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, date TEXT NOT NULL, " +
                "meal TEXT NOT NULL, name TEXT NOT NULL, servingsX100 INTEGER NOT NULL, kcal REAL NOT NULL, protein REAL NOT NULL, " +
                "carbs REAL NOT NULL, fat REAL NOT NULL, fiber REAL NOT NULL, grams INTEGER NOT NULL, recipe TEXT NOT NULL, " +
                "ingredients TEXT NOT NULL)"
        )
        db.execSQL(
            "INSERT INTO `_new_meal_plan` (id, date, meal, name, servingsX100, kcal, protein, carbs, fat, fiber, grams, recipe, ingredients) " +
                "SELECT id, date, meal, name, servingsX100, kcal, protein, carbs, fat, fiber, grams, recipe, ingredients FROM meal_plan"
        )
        db.execSQL("DROP TABLE meal_plan")
        db.execSQL("ALTER TABLE `_new_meal_plan` RENAME TO meal_plan")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_meal_plan_date ON meal_plan(date)")
    }
}

/** v18 -> v19: sugar and sodium for saved foods (custom_food) and meal plan entries (meal_plan). */
val MIGRATION_18_19 = object : Migration(18, 19) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE custom_food ADD COLUMN sugar REAL NOT NULL DEFAULT 0.0")
        db.execSQL("ALTER TABLE custom_food ADD COLUMN sodium REAL NOT NULL DEFAULT 0.0")
        db.execSQL("ALTER TABLE meal_plan ADD COLUMN sugar REAL NOT NULL DEFAULT 0.0")
        db.execSQL("ALTER TABLE meal_plan ADD COLUMN sodium REAL NOT NULL DEFAULT 0.0")
    }
}

@Database(
    entities = [
        Daily::class, Body::class, Workout::class, WorkoutSet::class, Food::class, Dish::class, Chat::class, WaterEntry::class, Report::class,
        CustomFood::class, MealTemplate::class, ChatThread::class, Routine::class, Fast::class, Portion::class,
        PlanEntry::class, ShoppingItem::class, CachedProduct::class, Measurement::class, ProgressPhoto::class
    ],
    version = 19,
    exportSchema = true
)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): HealthDao

    companion object {
        /** Current Room schema version (shown in Diagnostics). */
        const val VERSION = 19

        /** Every schema step from the earliest beta (v1) to the current version. No destructive fallback. */
        internal val MIGRATIONS = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8,
            MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14,
            MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19
        )

        @Volatile private var inst: AppDb? = null
        fun get(c: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, AppDb::class.java, "health.db")
                .addMigrations(*MIGRATIONS)
                .build().also { inst = it }
        }
    }
}
