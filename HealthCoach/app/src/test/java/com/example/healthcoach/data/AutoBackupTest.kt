package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun runWritesEncryptedTodaysBackupInPrivateStorage() = runBlocking {
        val dao = AppDb.get(ctx).dao()
        dao.addFood(Food(date = "2026-12-20", text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast"))
        val msg = AutoBackup.run(ctx)
        assertTrue(msg.isNotBlank())
        val dir = File(ctx.filesDir, "backups")
        assertTrue("backup folder must be app-private", dir.canonicalPath.startsWith(ctx.filesDir.canonicalPath))
        val expected = File(dir, "healthcoach-auto-${LocalDate.now()}.json")
        assertTrue(expected.exists() && expected.length() > 0)
        // No plaintext health data on disk: always encrypted, even without a backup password.
        val text = expected.readText()
        assertTrue(BackupCrypto.isEncrypted(text))
        assertFalse(text.contains("Oats"))
        assertNotNull(Tokens(ctx).str(AutoBackup.LOCAL_KEY))
        val plain = BackupCrypto.decrypt(text, AutoBackup.localKey(ctx))
        assertTrue(plain.contains("HealthCoach") && plain.contains("Oats"))
        assertEquals(expected.absolutePath, AutoBackup.latest(ctx)?.absolutePath)
        assertTrue(Tokens(ctx).long("auto_backup_last") > 0L)
        // Atomic write leaves no temporary files behind.
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun localAutoBackupRestoresWithoutUserPassword() = runBlocking {
        val dao = AppDb.get(ctx).dao()
        dao.addFood(Food(date = "2026-12-20", text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast"))
        AutoBackup.run(ctx)
        val file = AutoBackup.latest(ctx)
        assertNotNull(file)
        assertTrue(AutoBackup.isLocal(ctx, Uri.fromFile(file)))
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        Backup.restoreAny(ctx, Uri.fromFile(file), replace = false, password = AutoBackup.localKey(ctx))
        assertEquals("Oats", dao.allFood().single().text)
    }

    @Test
    fun localAutoBackupUsesUserPasswordWhenSet() = runBlocking {
        Tokens(ctx).put("backup_pw", "pw-123")
        val dao = AppDb.get(ctx).dao()
        dao.addFood(Food(date = "2026-12-20", text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast"))
        AutoBackup.run(ctx)
        val file = AutoBackup.latest(ctx)!!
        val text = file.readText()
        assertTrue(BackupCrypto.isEncrypted(text))
        assertTrue(BackupCrypto.decrypt(text, "pw-123").contains("Oats"))
        assertFalse(runCatching { BackupCrypto.decrypt(text, AutoBackup.localKey(ctx)) }.isSuccess)
    }

    @Test
    fun runKeepsOnlyNewestFilesPerSetting() = runBlocking {
        val dir = AutoBackup.folder(ctx)
        for (d in 1..9) {
            File(dir, "healthcoach-auto-2026-01-0$d.json").writeText("encrypted-old")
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
        val dao = AppDb.get(ctx).dao()
        dao.addFood(Food(date = "2026-12-20", text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast"))
        AutoBackup.run(ctx)
        val dir = AutoBackup.folder(ctx)
        val file = File(dir, "healthcoach-auto-${LocalDate.now()}.json")
        assertTrue(BackupCrypto.decrypt(file.readText(), AutoBackup.localKey(ctx)).contains("Oats"))

        withContext(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao.addFood(Food(date = "2026-12-21", text = "Banana", kcal = 100.0, protein = 1.0, carbs = 23.0, fat = 0.0, meal = "snack"))
        AutoBackup.run(ctx)
        val files = dir.listFiles { f -> f.name.startsWith("healthcoach-auto-") }!!
        assertEquals(1, files.size)
        val text = files.single().readText()
        assertTrue(BackupCrypto.isEncrypted(text))
        val plain = BackupCrypto.decrypt(text, AutoBackup.localKey(ctx))
        assertTrue(plain.contains("Banana") && !plain.contains("Oats"))
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") || it.name.endsWith(".mig") })
    }

    @Test
    fun successfulRunClearsLastBackupError() = runBlocking {
        Tokens(ctx).put(AutoBackup.KEY_ERROR, "disk full")
        assertEquals("disk full", AutoBackup.lastError(ctx))
        AutoBackup.run(ctx)
        assertNull(AutoBackup.lastError(ctx))
        assertNull(Tokens(ctx).str(AutoBackup.KEY_ERROR))
    }

    @Test
    fun failedAtomicRewriteKeepsExistingTargetAndRemovesTemp() = runBlocking {
        val dir = AutoBackup.folder(ctx)
        // A non-empty directory at the target path makes the atomic move fail; the old path must stay untouched.
        val target = File(dir, "healthcoach-auto-${LocalDate.now()}.json").apply { mkdirs() }
        val sentinel = File(target, "keep.txt").apply { writeText("old") }
        assertTrue(runCatching { AutoBackup.run(ctx) }.isFailure)
        assertEquals("old", sentinel.readText())
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun legacyExternalBackupsAreMovedAndEncrypted() = runBlocking {
        val legacyDir = File(ctx.getExternalFilesDir(null), "backups").apply { mkdirs() }
        val raw = "{\"app\":\"HealthCoach\",\"note\":\"legacy-secret-marker\"}"
        val legacy = File(legacyDir, "healthcoach-auto-2026-01-02.json").apply { writeText(raw) }
        val moved = File(AutoBackup.folder(ctx), legacy.name)
        assertTrue(moved.exists())
        val text = moved.readText()
        assertTrue(BackupCrypto.isEncrypted(text))
        assertFalse(text.contains("legacy-secret-marker"))
        assertEquals(raw, BackupCrypto.decrypt(text, AutoBackup.localKey(ctx)))
        assertFalse(legacy.exists())
        assertTrue(AutoBackup.listLocal(ctx).any { it.name == legacy.name })
    }
}
