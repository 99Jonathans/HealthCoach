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
 * Room schema validation for every migration from v2 to v19 (v1 -> v19 is covered by [MigrationV1Test]).
 *
 * Each test builds a real SQLite database with the schema of an older app version (hexagonal history from the
 * v2 base tables plus the earlier migration SQL), inserts rows, and then opens it with Room at v19 and all
 * migrations. Room runs the remaining migration chain and checks the final tables, columns, defaults and
 * indices against the current entities ([AppDb]); a wrong or missing migration fails the test with
 * "Migration didn't properly handle ..." or "A migration from X to Y was required but not found".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MigrationSchemaTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private val migrations = listOf(
        MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8,
        MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14,
        MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19
    )

    private val v2Schema = listOf(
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
    )

    /** Builds a raw database at [startVersion] (v2 base schema + migrations up to that version) with seed rows. */
    private fun buildAtVersion(name: String, startVersion: Int) {
        ctx.deleteDatabase(name)
        val config = SupportSQLiteOpenHelper.Configuration.builder(ctx)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    v2Schema.forEach { db.execSQL(it) }
                    db.execSQL(
                        "INSERT INTO daily VALUES ('2026-12-15', 5000, 2100.0, 62, 48, 120, 450, 90, 100, 260, 10)"
                    )
                    db.execSQL("INSERT INTO body (ts, weightKg, fatPct, muscleKg) VALUES (1700000000000, 82.5, 18.0, 64.0)")
                    db.execSQL(
                        "INSERT INTO workout (id, date, startTs, name, type, durationMin, distanceKm, kcal, avgHr, description, source) " +
                            "VALUES (5, '2026-12-15', 1700000000000, 'Push day', 'WeightTraining', 45, 0.0, 200.0, 0.0, 'Bench Press: 80x8', 'manual')"
                    )
                    db.execSQL("INSERT INTO food (id, date, text, kcal, protein, carbs, fat) VALUES (1, '2026-12-15', 'Oats', 300, 10, 54, 6)")
                    db.execSQL("INSERT INTO chat (id, role, content, ts) VALUES (1, 'user', 'Hello', 1700000001000)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        try {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                migrations.filter { it.endVersion <= startVersion }.forEach { it.migrate(db) }
                db.version = startVersion
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            helper.close()
        }
    }

    /** Opens the raw database with Room at v18 (migrations + schema validation) and checks preserved data. */
    private fun verifyStart(startVersion: Int) = runBlocking {
        val name = "schema-migration-v$startVersion.db"
        buildAtVersion(name, startVersion)
        val room = Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, name)
            .addMigrations(*migrations.toTypedArray())
            .allowMainThreadQueries()
            .build()
        try {
            // Opening runs the remaining migrations and Room's schema validation against the entities.
            room.openHelper.writableDatabase
            val dao = room.dao()
            assertEquals("daily row lost from v$startVersion", listOf("2026-12-15"), dao.allDaily().map { it.date })
            assertEquals(5000L, dao.allDaily().single().steps)
            assertEquals("body row lost from v$startVersion", 82.5, dao.allBody().single().weightKg!!, 0.001)
            assertEquals("manual", dao.allBody().single().source)
            val workout = dao.allWorkoutsList().single()
            assertEquals("Push day", workout.name)
            assertNull(workout.hcId)
            // Schema migration keeps the legacy description; the app-level backfill fills workout_set later.
            assertTrue(dao.setsFor(5L).isEmpty())
            val food = dao.allFood().single()
            assertEquals("Oats", food.text)
            assertEquals(300.0, food.kcal, 0.001)
            assertEquals("snack", food.meal)
            assertEquals(0, food.grams)
            assertFalse(food.planned)
            val chat = dao.allChats().single()
            assertEquals("Hello", chat.content)
            assertEquals("general", chat.context)
            // v6 created a thread for the old chat rows and moved them into it.
            val thread = dao.allThreads().single()
            assertEquals(thread.id, chat.threadId)
            assertNotNull(thread.title)
            // v16 structured sets table works through the DAO as well.
            dao.upsertSets(rowsFor(5L, listOf(WorkoutExercise("Squat", listOf(SetEntry(100.0, 5))))))
            assertEquals(listOf("Squat"), dao.setsFor(5L).map { it.exercise })
            // v17 optional progress photos table works through the DAO as well.
            assertTrue(dao.allProgressPhotos().isEmpty())
            val photoId = dao.addProgressPhoto(ProgressPhoto(date = "2026-12-15", ts = 1L, path = "/tmp/p.jpg", note = "check"))
            assertEquals(1, dao.allProgressPhotos().size)
            dao.deleteProgressPhoto(photoId)
            assertTrue(dao.allWater().isEmpty())
        } finally {
            room.close()
            ctx.deleteDatabase(name)
        }
    }

    @Test fun migrateFromV2() = verifyStart(2)
    @Test fun migrateFromV3() = verifyStart(3)
    @Test fun migrateFromV4() = verifyStart(4)
    @Test fun migrateFromV5() = verifyStart(5)
    @Test fun migrateFromV6() = verifyStart(6)
    @Test fun migrateFromV7() = verifyStart(7)
    @Test fun migrateFromV8() = verifyStart(8)
    @Test fun migrateFromV9() = verifyStart(9)
    @Test fun migrateFromV10() = verifyStart(10)
    @Test fun migrateFromV11() = verifyStart(11)
    @Test fun migrateFromV12() = verifyStart(12)
    @Test fun migrateFromV13() = verifyStart(13)
    @Test fun migrateFromV14() = verifyStart(14)
    @Test fun migrateFromV15() = verifyStart(15)
    @Test fun migrateFromV16() = verifyStart(16)
    @Test fun migrateFromV17() = verifyStart(17)
    @Test fun migrateFromV18() = verifyStart(18)
}
