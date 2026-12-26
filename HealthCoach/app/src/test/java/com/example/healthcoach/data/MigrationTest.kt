package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs the incremental migrations on a raw v6 SQLite database and checks that data is preserved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MigrationTest {
    @Test
    fun migration6to7And7to8PreserveExistingData() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test.db"
        ctx.deleteDatabase(name)
        val config = SupportSQLiteOpenHelper.Configuration.builder(ctx)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE report (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "weekStart TEXT NOT NULL, createdTs INTEGER NOT NULL, text TEXT NOT NULL)"
                    )
                    db.execSQL(
                        "CREATE TABLE food (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, date TEXT NOT NULL, " +
                            "text TEXT NOT NULL, kcal INTEGER NOT NULL, protein INTEGER NOT NULL, carbs INTEGER NOT NULL, " +
                            "fat INTEGER NOT NULL, meal TEXT NOT NULL, fiber INTEGER NOT NULL, hcId TEXT)"
                    )
                    db.execSQL(
                        "CREATE TABLE daily (date TEXT NOT NULL, steps INTEGER NOT NULL, kcalBurned REAL NOT NULL, " +
                            "avgHr INTEGER NOT NULL, minHr INTEGER NOT NULL, maxHr INTEGER NOT NULL, sleepMin INTEGER NOT NULL, " +
                            "deepMin INTEGER NOT NULL, remMin INTEGER NOT NULL, lightMin INTEGER NOT NULL, awakeMin INTEGER NOT NULL, " +
                            "PRIMARY KEY(date))"
                    )
                    db.execSQL(
                        "CREATE TABLE water (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, date TEXT NOT NULL, " +
                            "amountMl INTEGER NOT NULL, ts INTEGER NOT NULL, hcId TEXT)"
                    )
                    db.execSQL(
                        "CREATE TABLE chat_thread (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, " +
                            "createdTs INTEGER NOT NULL, context TEXT NOT NULL)"
                    )
                    db.execSQL(
                        "CREATE TABLE chat (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, role TEXT NOT NULL, " +
                            "content TEXT NOT NULL, ts INTEGER NOT NULL, context TEXT NOT NULL, " +
                            "threadId INTEGER NOT NULL DEFAULT 0, imagePath TEXT)"
                    )
                    db.execSQL(
                        "CREATE TABLE workout (id INTEGER PRIMARY KEY NOT NULL, date TEXT NOT NULL, startTs INTEGER NOT NULL, " +
                            "name TEXT NOT NULL, type TEXT NOT NULL, durationMin INTEGER NOT NULL, distanceKm REAL NOT NULL, " +
                            "kcal REAL NOT NULL, avgHr REAL NOT NULL, description TEXT NOT NULL, source TEXT NOT NULL DEFAULT 'manual')"
                    )
                    db.execSQL(
                        "CREATE TABLE body (ts INTEGER NOT NULL, weightKg REAL, fatPct REAL, muscleKg REAL, PRIMARY KEY(ts))"
                    )
                    db.execSQL("INSERT INTO daily VALUES ('2026-12-15', 5000, 2100.0, 62, 48, 120, 450, 90, 100, 260, 10)")
                    db.execSQL("INSERT INTO body (ts, weightKg, fatPct, muscleKg) VALUES (1700000000000, 82.5, 18.0, 64.0)")
                    db.execSQL("INSERT INTO report (weekStart, createdTs, text) VALUES ('2026-12-01', 1, 'Old report')")
                    db.execSQL(
                        "INSERT INTO food (date, text, kcal, protein, carbs, fat, meal, fiber) " +
                            "VALUES ('2026-12-15', 'Oats', 300, 10, 54, 6, 'breakfast', 8)"
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        try {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                MIGRATION_6_7.migrate(db)
                MIGRATION_7_8.migrate(db)
                MIGRATION_8_9.migrate(db)
                MIGRATION_9_10.migrate(db)
                MIGRATION_10_11.migrate(db)
                MIGRATION_11_12.migrate(db)
                MIGRATION_12_13.migrate(db)
                MIGRATION_13_14.migrate(db)
                MIGRATION_14_15.migrate(db)
                MIGRATION_15_16.migrate(db)
                MIGRATION_16_17.migrate(db)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }

            db.query("SELECT kind, text FROM report").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals("weekly", c.getString(0))
                assertEquals("Old report", c.getString(1))
            }

            db.query("SELECT text, fiber, sugar, sodium FROM food").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals("Oats", c.getString(0))
                assertEquals(8, c.getInt(1))
                assertEquals(0, c.getInt(2))
                assertEquals(0, c.getInt(3))
            }

            // v7 routine table exists and works
            db.execSQL("INSERT INTO routine (name, createdTs, items) VALUES ('Push day', 2, 'Bench Press: 80x8')")
            db.query("SELECT COUNT(*) FROM routine").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }

            // v9 fast table exists and works (running fast has no endTs)
            db.execSQL("INSERT INTO fast (startTs, goalMin) VALUES (1700000000000, 960)")
            db.query("SELECT COUNT(*) FROM fast WHERE endTs IS NULL").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }
            db.query("SELECT goalMin FROM fast").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals(960, c.getInt(0))
            }

            // v10 food defaults: grams 0, planned 0 (not planned)
            db.query("SELECT text, grams, planned FROM food").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals("Oats", c.getString(0))
                assertEquals(0, c.getInt(1))
                assertEquals(0, c.getInt(2))
            }
            // v10 portion table exists and works
            db.execSQL("INSERT INTO portion (foodKey, label, grams) VALUES ('oats', '1 bowl', 60)")
            db.query("SELECT label, grams FROM portion WHERE foodKey = 'oats'").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals("1 bowl", c.getString(0))
                assertEquals(60, c.getInt(1))
            }

            // v11: new Health Connect metric columns default to 0, existing daily data stays.
            db.query("SELECT steps, hrvMs, spo2, respRate, restingHr FROM daily WHERE date = '2026-12-15'").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals(5000, c.getInt(0))
                assertEquals(0.0, c.getDouble(1), 0.001)
                assertEquals(0.0, c.getDouble(2), 0.001)
                assertEquals(0.0, c.getDouble(3), 0.001)
                assertEquals(0, c.getInt(4))
            }
            // v11 meal plan, shopping list and product cache tables work.
            db.execSQL(
                "INSERT INTO meal_plan (date, meal, name, servingsX100, kcal, protein, carbs, fat, fiber, grams, recipe, ingredients) " +
                    "VALUES ('2026-12-21', 'lunch', 'Lentil soup', 100, 420, 24, 55, 9, 12, 0, '', '')"
            )
            db.execSQL("INSERT INTO shopping_item (name, amount, done, createdTs, fromPlan) VALUES ('Lentils', '200 g', 0, 1, 1)")
            db.execSQL(
                "INSERT INTO product_cache (name, brand, store, source, kcal100, protein100, carbs100, fat100, fiber100, sugar100, " +
                    "sodium100, servingG, lastUsedTs) VALUES ('Bio Joghurt', 'Migros', 'Migros', 'web', 63, 4, 5, 3.5, 0, 5, 50, 150, 1)"
            )
            db.query("SELECT COUNT(*) FROM meal_plan").use { c -> assertEquals(true, c.moveToFirst()); assertEquals(1, c.getInt(0)) }
            db.query("SELECT COUNT(*) FROM shopping_item").use { c -> assertEquals(true, c.moveToFirst()); assertEquals(1, c.getInt(0)) }
            db.query("SELECT COUNT(*) FROM product_cache").use { c -> assertEquals(true, c.moveToFirst()); assertEquals(1, c.getInt(0)) }

            // v12: dish table works and existing food rows default to dishId 0 (no dish).
            db.execSQL("INSERT INTO dish (date, meal, name, grams, createdTs, recipe) VALUES ('2026-12-21', 'lunch', 'Spaghetti Bolognese', 350, 1, '')")
            db.query("SELECT name, grams FROM dish").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals("Spaghetti Bolognese", c.getString(0))
                assertEquals(350, c.getInt(1))
            }
            db.query("SELECT text, dishId FROM food").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals("Oats", c.getString(0))
                assertEquals(0, c.getInt(1))
            }

            // v13: body measurement table works and existing food data is still there.
            db.execSQL("INSERT INTO measurement (date, ts, waistCm, hipCm, chestCm, neckCm, armCm) VALUES ('2026-12-22', 1, 80.5, 0, 0, 0, 0)")
            db.query("SELECT date, waistCm FROM measurement").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals("2026-12-22", c.getString(0))
                assertEquals(80.5, c.getDouble(1), 0.001)
            }
            db.query("SELECT COUNT(*) FROM food").use { c -> assertEquals(true, c.moveToFirst()); assertEquals(1, c.getInt(0)) }

            // v14: all hot query columns have indices, existing rows are untouched.
            val indices = HashSet<String>()
            db.query("SELECT name FROM sqlite_master WHERE type = 'index'").use { c ->
                while (c.moveToNext()) c.getString(0)?.let { indices += it }
            }
            listOf(
                "index_food_date", "index_food_dishId", "index_dish_date", "index_water_date", "index_chat_threadId",
                "index_chat_thread_context", "index_workout_date", "index_workout_startTs", "index_report_weekStart_kind",
                "index_meal_plan_date", "index_shopping_item_done", "index_portion_foodKey",
                "index_product_cache_lastUsedTs", "index_measurement_date"
            ).forEach { assertTrue("missing index $it", indices.contains(it)) }
            // Running the migration twice is safe (IF NOT EXISTS).
            MIGRATION_13_14.migrate(db)
            db.query("SELECT COUNT(*) FROM measurement").use { c -> assertEquals(true, c.moveToFirst()); assertEquals(1, c.getInt(0)) }

            // v15: workout rows get an optional Health Connect record id; existing rows stay and get NULL.
            db.execSQL("INSERT INTO workout (id, date, startTs, name, type, durationMin, distanceKm, kcal, avgHr, description, source) " +
                "VALUES (5, '2026-12-22', 1700000000000, 'Push', 'Workout', 45, 0.0, 200.0, 0.0, '', 'manual')")
            db.query("SELECT name, hcId FROM workout WHERE id = 5").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals("Push", c.getString(0))
                assertEquals(true, c.isNull(1))
            }
            db.execSQL("UPDATE workout SET hcId = 'hc-7' WHERE id = 5")
            db.query("SELECT hcId FROM workout WHERE id = 5").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals("hc-7", c.getString(0))
            }
            db.query("SELECT COUNT(*) FROM food").use { c -> assertEquals(true, c.moveToFirst()); assertEquals(1, c.getInt(0)) }

            // v16: existing body rows get the default source 'manual'; Health Connect rows can be cleaned up later.
            db.query("SELECT weightKg, muscleKg, source FROM body WHERE ts = 1700000000000").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals(82.5, c.getDouble(0), 0.001)
                assertEquals(64.0, c.getDouble(1), 0.001)
                assertEquals("manual", c.getString(2))
            }
            // v16: structured workout sets table, index and existing workout row work together.
            db.execSQL("INSERT INTO workout_set (workoutId, exercise, exerciseIndex, setIndex, weightKg, reps) VALUES (5, 'Bench Press', 0, 0, 80.0, 8)")
            db.query("SELECT exercise, weightKg, reps FROM workout_set WHERE workoutId = 5").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals("Bench Press", c.getString(0))
                assertEquals(80.0, c.getDouble(1), 0.001)
                assertEquals(8, c.getInt(2))
            }
            val indices16 = HashSet<String>()
            db.query("SELECT name FROM sqlite_master WHERE type = 'index'").use { c ->
                while (c.moveToNext()) c.getString(0)?.let { indices16 += it }
            }
            assertTrue(indices16.contains("index_workout_set_workoutId"))
            db.query("SELECT COUNT(*) FROM workout WHERE id = 5").use { c -> assertEquals(true, c.moveToFirst()); assertEquals(1, c.getInt(0)) }

            // v17: optional progress photos table + index; existing rows stay.
            db.execSQL("INSERT INTO progress_photo (date, ts, path, note) VALUES ('2026-12-22', 1700000000000, '/x.jpg', 'check-in')")
            db.query("SELECT date, note FROM progress_photo").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals("2026-12-22", c.getString(0))
                assertEquals("check-in", c.getString(1))
            }
            val indices17 = HashSet<String>()
            db.query("SELECT name FROM sqlite_master WHERE type = 'index'").use { c ->
                while (c.moveToNext()) c.getString(0)?.let { indices17 += it }
            }
            assertTrue(indices17.contains("index_progress_photo_date"))
            db.query("SELECT COUNT(*) FROM food").use { c -> assertEquals(true, c.moveToFirst()); assertEquals(1, c.getInt(0)) }
        } finally {
            helper.close()
            ctx.deleteDatabase(name)
        }
    }
}
