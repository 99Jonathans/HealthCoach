package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AutoBackupTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        AutoBackup.folder(ctx).listFiles()?.forEach { it.delete() }
    }

    @Test
    fun enabledFollowsToken() {
        assertFalse(AutoBackup.enabled(ctx))
        Tokens(ctx).put(AutoBackup.KEY, 1L)
        assertTrue(AutoBackup.enabled(ctx))
    }

    @Test
    fun runWritesTodaysBackupWithRealData() = runBlocking {
        val dao = AppDb.get(ctx).dao()
        dao.addFood(Food(date = "2026-12-20", text = "Oats", kcal = 300, protein = 10, carbs = 54, fat = 6, meal = "breakfast"))
        val msg = AutoBackup.run(ctx)
        assertTrue(msg.isNotBlank())
        val expected = File(AutoBackup.folder(ctx), "healthcoach-auto-${LocalDate.now()}.json")
        assertTrue(expected.exists() && expected.length() > 0)
        val text = expected.readText()
        assertTrue(text.contains("HealthCoach") && text.contains("Oats"))
        assertEquals(expected.absolutePath, AutoBackup.latest(ctx)?.absolutePath)
        assertTrue(Tokens(ctx).long("auto_backup_last") > 0L)
    }

    @Test
    fun runKeepsOnlyNewestSevenFiles() = runBlocking {
        val dir = AutoBackup.folder(ctx)
        for (d in 1..9) {
            File(dir, "healthcoach-auto-2026-01-0$d.json").writeText("{}")
        }
        AutoBackup.run(ctx)
        val files = dir.listFiles { f -> f.name.startsWith("healthcoach-auto-") }!!.map { it.name }.sorted()
        assertEquals(AutoBackup.KEEP, files.size)
        assertTrue(files.contains("healthcoach-auto-${LocalDate.now()}.json"))
        assertFalse(files.contains("healthcoach-auto-2026-01-01.json"))
        assertNotNull(AutoBackup.latest(ctx))
    }

    @Test
    fun runOnSameDayOverwritesInsteadOfGrowing() = runBlocking {
        AutoBackup.run(ctx)
        AutoBackup.run(ctx)
        val files = AutoBackup.folder(ctx).listFiles { f -> f.name.startsWith("healthcoach-auto-") }!!
        assertEquals(1, files.size)
    }
}
