package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Schema 12 backups: body measurements and device settings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class BackupV13Test {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        clearPrefs()
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
    }

    private fun clearPrefs() {
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun measurementsAndDeviceSettingsSurviveReplaceRestore() = runBlocking {
        dao.addMeasurement(Measurement(date = "2026-12-20", ts = 1, waistCm = 84.5, hipCm = 98.0, chestCm = 102.0, neckCm = 38.0, armCm = 33.5))
        val t = Tokens(ctx)
        t.put("onboarded", 1L); t.put("hc_export", 1L); t.put("watch_folder", "content://watch")
        t.put("ai_key", "sk-local"); t.put("theme_mode", "dark"); t.put("backup_pw", ""); t.put("backup_tree", "")
        val file = File(ctx.cacheDir, "v13.json")
        file.delete()
        Backup.exportJson(ctx, Uri.fromFile(file))
        val text = file.readText()
        assertTrue(text.contains("\"schema\":${Backup.SCHEMA}"))
        assertTrue(text.contains("waistCm"))
        assertFalse(text.contains("sk-local"))

        // Replace-restore wipes data and keeps device-local settings on the phone.
        Backup.restoreAny(ctx, Uri.fromFile(file), replace = true)

        val after = Tokens(ctx)
        assertEquals(1L, after.long("onboarded"))
        assertEquals(1L, after.long("hc_export"))
        assertEquals("content://watch", after.str("watch_folder"))
        assertEquals("sk-local", after.str("ai_key"))
        assertEquals("dark", after.str("theme_mode"))
        val m = dao.allMeasurements().single()
        assertEquals(84.5, m.waistCm, 0.001)
        assertEquals(33.5, m.armCm, 0.001)
        assertEquals("2026-12-20", m.date)
    }

    @Test
    fun encryptedArchiveAlsoEncryptsChatPhotos() = runBlocking {
        val dir = File(ctx.filesDir, "chat_images").apply { mkdirs() }
        val photo = File(dir, "secret.jpg")
        photo.writeText("SECRET-PHOTO-BYTES")
        val thread = dao.addThread(ChatThread(title = "Test", createdTs = 1, context = "general"))
        dao.addChat(Chat(role = "user", content = "photo", ts = 2, context = "general", threadId = thread, imagePath = photo.absolutePath))
        dao.addMeasurement(Measurement(date = "2026-12-21", ts = 3, waistCm = 80.0))
        Tokens(ctx).put("backup_pw", "pw-42")
        val bytes = Backup.archiveBytes(ctx)
        val envelope = String(bytes, Charsets.UTF_8)
        assertTrue(BackupCrypto.isEncrypted(envelope))
        assertFalse(envelope.contains("SECRET-PHOTO-BYTES"))
        assertFalse(envelope.contains("waistCm"))

        val file = File(ctx.cacheDir, "locked.hcb")
        file.writeBytes(bytes)
        try {
            Backup.restoreAny(ctx, Uri.fromFile(file), replace = true, password = "wrong")
            fail("wrong password must be rejected")
        } catch (e: BackupWrongPassword) { /* the UI asks again */ }

        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        Backup.restoreAny(ctx, Uri.fromFile(file), replace = true, password = "pw-42")
        assertEquals(80.0, dao.allMeasurements().single().waistCm, 0.001)
        assertTrue(photo.exists())
        assertTrue(photo.readText().contains("SECRET-PHOTO"))
    }
}
