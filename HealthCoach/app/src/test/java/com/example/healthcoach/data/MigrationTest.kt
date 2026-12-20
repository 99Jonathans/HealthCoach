package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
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
        } finally {
            helper.close()
            ctx.deleteDatabase(name)
        }
    }
}
