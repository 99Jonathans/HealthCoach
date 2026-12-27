package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class DataSafetyTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
    }

    @Test
    fun chatImageCleanupDeletesOnlyUnreferencedFiles() = runBlocking {
        val dir = File(ctx.filesDir, "chat_images").apply { mkdirs() }
        val keep = File(dir, "keep.jpg").apply { writeText("keep") }
        val orphan = File(dir, "orphan.jpg").apply { writeText("orphan") }
        val outside = File(ctx.filesDir, "other.jpg").apply { writeText("other") }
        val thread = dao.addThread(ChatThread(title = "T", createdTs = 1, context = "nutrition"))
        dao.addChat(Chat(role = "user", content = "Lunch", ts = 2, context = "nutrition", threadId = thread, imagePath = keep.absolutePath))

        val deleted = ChatImageCleanup.cleanup(ctx, dao)
        assertEquals(1, deleted)
        assertTrue(keep.exists())
        assertFalse(orphan.exists())
        assertTrue(outside.exists())
    }

    @Test
    fun chatImageCleanupKeepsFilesAfterMessageIsRestored() = runBlocking {
        val dir = File(ctx.filesDir, "chat_images").apply { mkdirs() }
        val file = File(dir, "restored.jpg").apply { writeText("photo") }
        val thread = dao.addThread(ChatThread(title = "T", createdTs = 1, context = "general"))
        val chatId = dao.addChat(Chat(role = "user", content = "x", ts = 2, context = "general", threadId = thread, imagePath = file.absolutePath))
        assertEquals(0, ChatImageCleanup.cleanup(ctx, dao))
        assertTrue(file.exists())
        dao.deleteChat(chatId)
        assertEquals(1, ChatImageCleanup.cleanup(ctx, dao))
        assertFalse(file.exists())
    }

    @Test
    fun cleanupSweepsOldChatFilesAndTemporaryPhotosButKeepsRecentOnes() = runBlocking {
        val old = System.currentTimeMillis() - 25L * 60 * 60 * 1000
        val recent = System.currentTimeMillis()
        val chatFiles = File(ctx.filesDir, "chat_files").apply { mkdirs() }
        val oldDoc = File(chatFiles, "old.txt").apply { writeText("old"); setLastModified(old) }
        val oldDocReferenced = File(chatFiles, "kept.txt").apply { writeText("kept"); setLastModified(old) }
        val newDoc = File(chatFiles, "new.txt").apply { writeText("new"); setLastModified(recent) }
        val photos = File(ctx.cacheDir, "photos").apply { mkdirs() }
        val oldPhoto = File(photos, "tmp_old.jpg").apply { writeText("jpg"); setLastModified(old) }
        val newPhoto = File(photos, "tmp_new.jpg").apply { writeText("jpg"); setLastModified(recent) }
        val thread = dao.addThread(ChatThread(title = "T", createdTs = 1, context = "general"))
        dao.addChat(Chat(role = "user", content = "doc", ts = 2, context = "general", threadId = thread, imagePath = oldDocReferenced.absolutePath))

        val deleted = ChatImageCleanup.cleanup(ctx, dao, recent)
        assertEquals(2, deleted)
        assertFalse(oldDoc.exists())
        assertTrue(oldDocReferenced.exists())
        assertTrue(newDoc.exists())
        assertFalse(oldPhoto.exists())
        assertTrue(newPhoto.exists())
    }

    @Test
    fun healthConnectExportedWorkoutIdsArePruned() {
        val ids = (1L..600L).toList()
        assertEquals(500, HcExport.pruneExportedIds(ids).size)
        assertEquals(101L, HcExport.pruneExportedIds(ids).first())
        assertEquals(600L, HcExport.pruneExportedIds(ids).last())
        assertEquals(listOf(1L, 2L), HcExport.pruneExportedIds(listOf(1L, 2L)))
    }

    @Test
    fun autoBackupRetentionIsConfigurableAndDefaultsToSeven() = runBlocking {
        assertEquals(7, AutoBackup.keep(ctx))
        val dir = AutoBackup.folder(ctx)
        dir.mkdirs()
        for (i in 1..9) File(dir, "healthcoach-auto-2026-12-0$i.json").writeText("{}")
        AutoBackup.run(ctx)
        Tokens(ctx).put(AutoBackup.KEEP_KEY, 3L)
        assertEquals(3, AutoBackup.keep(ctx))
        // Another run writes today's file and trims the folder to the configured number.
        AutoBackup.run(ctx)
        assertTrue(AutoBackup.listLocal(ctx).size <= 3)
        Tokens(ctx).put(AutoBackup.KEEP_KEY, 999L)
        assertEquals(7, AutoBackup.keep(ctx))
    }

    @Test
    fun archiveRejectsTraversalEntriesAndOversizedEntries() {
        assertEquals(null, BackupArchive.safeEntry("../evil.txt"))
        assertEquals(null, BackupArchive.safeEntry("/abs.txt"))
        assertNotNull(BackupArchive.safeEntry("photos/ok.jpg"))
        val huge = ByteArray(26 * 1024 * 1024)
        val zip = BackupArchive.buildZip("{}", listOf("photos/huge.bin" to huge))
        try {
            BackupArchive.readZip(zip)
            fail("expected size limit")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("too large", ignoreCase = true))
        }
    }

    @Test
    fun backupCryptoRejectsEmptyPassword() {
        try {
            BackupCrypto.encrypt("data", " ")
            fail("expected empty password rejection")
        } catch (e: IllegalArgumentException) {
            assertEquals("empty_password", e.message)
        }
    }

    @Test
    fun plannedFoodIsExcludedFromRecentFoodsAndStreakDays() = runBlocking {
        val today = java.time.LocalDate.now().toString()
        dao.addFood(Food(date = today, text = "Planned pizza", kcal = 900.0, protein = 30.0, carbs = 90.0, fat = 40.0, meal = "dinner", planned = true))
        dao.addFood(Food(date = today, text = "Eaten oats", kcal = 300.0, protein = 10.0, carbs = 50.0, fat = 5.0, meal = "breakfast"))
        val recent = dao.recentFoods().first()
        assertEquals(listOf("Eaten oats"), recent.map { it.text })
        val days = dao.foodDays(java.time.LocalDate.now().minusDays(30).toString()).first()
        assertEquals(listOf(today), days)
        val yesterday = java.time.LocalDate.now().minusDays(1).toString()
        dao.addFood(Food(date = yesterday, text = "Planned only", kcal = 500.0, protein = 20.0, carbs = 50.0, fat = 20.0, meal = "lunch", planned = true))
        val days2 = dao.foodDays(java.time.LocalDate.now().minusDays(30).toString()).first()
        assertEquals(listOf(today), days2)
    }

    @Test
    fun manualMuscleMassIsStoredAndLookedUpByTimestamp() = runBlocking {
        dao.upsertBody(listOf(Body(1_700_000_000_000L, 82.5, 18.0, 64.0)))
        val row = dao.bodyAt(1_700_000_000_000L)!!
        assertEquals(64.0, row.muscleKg!!, 0.001)
        assertEquals(null, dao.bodyAt(1L))
    }
}
