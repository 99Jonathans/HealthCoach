package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Upgrade from the first beta database (v1) to the current schema (v17).
 * The v1 schema was never exported, so MIGRATION_1_2 rebuilds the five v2 base tables and copies every
 * matching column. These tests open real v1 SQLite files with Room and let Room validate the final schema.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MigrationV1Test {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private fun buildV1(name: String, createSql: List<String>, seedSql: List<String>) {
        ctx.deleteDatabase(name)
        val config = SupportSQLiteOpenHelper.Configuration.builder(ctx)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    createSql.forEach { db.execSQL(it) }
                    seedSql.forEach { db.execSQL(it) }
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        try {
            helper.writableDatabase
        } finally {
            helper.close()
        }
    }

    private fun openCurrent(name: String, block: suspend (AppDb) -> Unit) = runBlocking {
        val room = Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, name)
            .addMigrations(*AppDb.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            room.openHelper.writableDatabase
            block(room)
        } finally {
            room.close()
            ctx.deleteDatabase(name)
        }
    }

    @Test
    fun migrateFromV1BaseSchemaKeepsAllData() {
        val name = "migration-v1-base.db"
        buildV1(
            name,
            createSql = listOf(
                "CREATE TABLE daily (date TEXT NOT NULL, steps INTEGER NOT NULL, kcalBurned REAL NOT NULL, " +
                    "avgHr INTEGER NOT NULL, minHr INTEGER NOT NULL, maxHr INTEGER NOT NULL, sleepMin INTEGER NOT NULL, " +
                    "deepMin INTEGER NOT NULL, remMin INTEGER NOT NULL, lightMin INTEGER NOT NULL, awakeMin INTEGER NOT NULL, " +
                    "PRIMARY KEY(date))",
                "CREATE TABLE body (ts INTEGER NOT NULL, weightKg REAL, fatPct REAL, muscleKg REAL, PRIMARY KEY(ts))",
                "CREATE TABLE workout (id INTEGER NOT NULL, date TEXT NOT NULL, startTs INTEGER NOT NULL, name TEXT NOT NULL, " +
                    "type TEXT NOT NULL, durationMin INTEGER NOT NULL, distanceKm REAL NOT NULL, kcal REAL NOT NULL, " +
                    "avgHr REAL NOT NULL, description TEXT NOT NULL, source TEXT NOT NULL, PRIMARY KEY(id))",
                "CREATE TABLE food (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, date TEXT NOT NULL, text TEXT NOT NULL, " +
                    "kcal INTEGER NOT NULL, protein INTEGER NOT NULL, carbs INTEGER NOT NULL, fat INTEGER NOT NULL)",
                "CREATE TABLE chat (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, role TEXT NOT NULL, content TEXT NOT NULL, ts INTEGER NOT NULL)"
            ),
            seedSql = listOf(
                "INSERT INTO daily VALUES ('2026-12-15', 5000, 2100.0, 62, 48, 120, 450, 90, 100, 260, 10)",
                "INSERT INTO body (ts, weightKg, fatPct, muscleKg) VALUES (1700000000000, 82.5, 18.0, 64.0)",
                "INSERT INTO workout (id, date, startTs, name, type, durationMin, distanceKm, kcal, avgHr, description, source) " +
                    "VALUES (5, '2026-12-15', 1700000000000, 'Push day', 'WeightTraining', 45, 0.0, 200.0, 0.0, 'Bench Press: 80x8', 'manual')",
                "INSERT INTO food (id, date, text, kcal, protein, carbs, fat) VALUES (1, '2026-12-15', 'Oats', 300, 10, 54, 6)",
                "INSERT INTO chat (id, role, content, ts) VALUES (1, 'user', 'Hello', 1700000001000)"
            )
        )
        openCurrent(name) { room ->
            val dao = room.dao()
            assertEquals(listOf("2026-12-15"), dao.allDaily().map { it.date })
            assertEquals(5000L, dao.allDaily().single().steps)
            assertEquals("manual", dao.allBody().single().source)
            assertEquals(82.5, dao.allBody().single().weightKg!!, 0.001)
            val workout = dao.allWorkoutsList().single()
            assertEquals("Push day", workout.name)
            assertEquals(5L, workout.id)
            assertNull(workout.hcId)
            val food = dao.allFood().single()
            assertEquals("Oats", food.text)
            assertEquals(300.0, food.kcal, 0.001)
            assertEquals(10.0, food.protein, 0.001)
            assertEquals("snack", food.meal)
            assertEquals(0.0, food.fiber, 0.001)
            assertEquals(0.0, food.sugar, 0.001)
            assertEquals(0.0, food.sodium, 0.001)
            assertFalse(food.planned)
            val chat = dao.allChats().single()
            assertEquals("Hello", chat.content)
            assertEquals("general", chat.context)
            val thread = dao.allThreads().single()
            assertEquals(thread.id, chat.threadId)
            assertNotNull(thread.title)
            // AUTOINCREMENT continues after the copied v1 id.
            val newFoodId = dao.addFood(Food(date = "2026-12-16", text = "New", kcal = 100.0, protein = 1.0, carbs = 1.0, fat = 1.0))
            assertTrue("new food id must be above the migrated v1 id", newFoodId > 1L)
        }
    }

    @Test
    fun migrateFromV1OlderPartialSchemaRebuildsColumnsAndMissingTables() {
        val name = "migration-v1-partial.db"
        buildV1(
            name,
            createSql = listOf(
                "CREATE TABLE daily (date TEXT NOT NULL, steps INTEGER NOT NULL, PRIMARY KEY(date))",
                "CREATE TABLE body (ts INTEGER PRIMARY KEY, weightKg REAL)",
                "CREATE TABLE workout (id INTEGER PRIMARY KEY, date TEXT, name TEXT)",
                "CREATE TABLE food (id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT NOT NULL, text TEXT NOT NULL, kcal INTEGER NOT NULL)"
            ),
            seedSql = listOf(
                "INSERT INTO daily VALUES ('2026-12-14', 7000)",
                "INSERT INTO body (ts, weightKg) VALUES (1700000000000, 80.0)",
                "INSERT INTO workout (id, date, name) VALUES (3, '2026-12-14', 'Run')",
                "INSERT INTO food (id, date, text, kcal) VALUES (4, '2026-12-14', 'Rice', 250)"
            )
        )
        openCurrent(name) { room ->
            val dao = room.dao()
            val daily = dao.allDaily().single()
            assertEquals("2026-12-14", daily.date)
            assertEquals(7000L, daily.steps)
            assertEquals(0.0, daily.kcalBurned, 0.001)
            val body = dao.allBody().single()
            assertEquals(80.0, body.weightKg!!, 0.001)
            assertNull(body.fatPct)
            assertEquals("manual", body.source)
            val workout = dao.allWorkoutsList().single()
            assertEquals(3L, workout.id)
            assertEquals("Run", workout.name)
            assertEquals("Workout", workout.type)
            assertEquals("manual", workout.source)
            assertEquals(0, workout.durationMin)
            val food = dao.allFood().single()
            assertEquals(4L, food.id)
            assertEquals("Rice", food.text)
            assertEquals(250.0, food.kcal, 0.001)
            assertEquals(0.0, food.protein, 0.001)
            assertEquals(0.0, food.carbs, 0.001)
            assertEquals(0.0, food.fat, 0.001)
            assertEquals("snack", food.meal)
            // The v1 database had no chat table: it is created empty instead of failing the upgrade.
            assertTrue(dao.allChats().isEmpty())
            assertTrue(dao.allThreads().isEmpty())
            // AUTOINCREMENT continues after the copied v1 id.
            val newFoodId = dao.addFood(Food(date = "2026-12-15", text = "Bread", kcal = 90.0, protein = 3.0, carbs = 18.0, fat = 1.0))
            assertTrue("new food id must be above the migrated v1 id", newFoodId > 4L)
        }
    }
}
