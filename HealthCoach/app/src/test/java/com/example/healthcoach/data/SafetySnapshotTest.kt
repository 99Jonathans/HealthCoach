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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SafetySnapshotTest {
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
        AutoBackup.folder(ctx).listFiles()?.forEach { it.delete() }
    }

    @Test
    fun snapshotIsEncryptedSeparateFromAutoBackupsAndRestorable() = runBlocking {
        dao.addFood(Food(date = "2026-12-20", text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast"))
        val file = AutoBackup.snapshotBeforeRestore(ctx)
        val dir = AutoBackup.folder(ctx).canonicalFile
        assertEquals(dir, file.parentFile!!.canonicalFile)
        assertTrue(file.name.startsWith(AutoBackup.SAFETY_PREFIX))
        assertTrue(file.name.endsWith(".hcb"))
        val text = file.readText()
        assertTrue(BackupCrypto.isEncrypted(text))
        assertFalse(text.contains("Oats"))
        assertTrue(BackupCrypto.decrypt(text, AutoBackup.localKey(ctx)).isNotBlank())

        // Safety snapshots are listed separately and never count as auto backups.
        assertTrue(AutoBackup.listSafety(ctx).any { it.name == file.name })
        assertFalse(AutoBackup.listLocal(ctx).any { it.name == file.name })
        assertNull(AutoBackup.latest(ctx))
        assertEquals(0L, AutoBackup.lastMs(ctx))

        // Preview and restore both work with the device key.
        val preview = Backup.preview(ctx, Uri.fromFile(file))
        assertTrue(preview.isEncrypted)
        assertTrue(preview.isArchive)
        assertEquals(1, preview.food)
        withContext(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        Backup.restoreAny(ctx, Uri.fromFile(file), replace = false, password = AutoBackup.localKey(ctx))
        assertEquals("Oats", dao.allFood().single().text)
    }

    @Test
    fun snapshotKeepsOnlyTheNewestThree() = runBlocking {
        dao.addFood(Food(date = "2026-12-20", text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "snack"))
        val made = (1..5).map { AutoBackup.snapshotBeforeRestore(ctx) }
        val listed = AutoBackup.listSafety(ctx)
        assertEquals(AutoBackup.SAFETY_KEEP, listed.size)
        assertEquals(made.takeLast(AutoBackup.SAFETY_KEEP).map { it.name }.reversed(), listed.map { it.name })
        assertFalse(made.first().exists())
        assertFalse(made[1].exists())
        assertEquals(3, AutoBackup.folder(ctx).listFiles().orEmpty().count { it.name.startsWith(AutoBackup.SAFETY_PREFIX) })
        // Existing automatic backup retention still only sees automatic backups.
        assertTrue(AutoBackup.listLocal(ctx).isEmpty())
    }

    @Test
    fun snapshotUsesUserBackupPasswordWhenSet() = runBlocking {
        Tokens(ctx).put("backup_pw", "pw-123")
        dao.addFood(Food(date = "2026-12-20", text = "Quark", kcal = 140.0, protein = 24.0, carbs = 8.0, fat = 1.0, meal = "snack"))
        val file = AutoBackup.snapshotBeforeRestore(ctx)
        val text = file.readText()
        assertTrue(BackupCrypto.isEncrypted(text))
        assertTrue(BackupCrypto.decrypt(text, "pw-123").isNotBlank())
        val deviceKey = AutoBackup.localKey(ctx)
        assertFalse(runCatching { BackupCrypto.decrypt(text, deviceKey) }.isSuccess)
        withContext(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        Backup.restoreAny(ctx, Uri.fromFile(file), replace = false, password = "pw-123")
        assertEquals("Quark", dao.allFood().single().text)
        // A local snapshot encrypted with the password can be previewed without typing it again.
        val preview = Backup.preview(ctx, Uri.fromFile(file), password = null)
        assertNotNull(preview)
        assertTrue(preview.isArchive)
        assertEquals(1, preview.food)
    }

    @Test
    fun snapshotKeepsChatPhotos() = runBlocking {
        val photo = File(ctx.filesDir, "chat_images/meal.jpg").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        val threadId = dao.addThread(ChatThread(title = "Chat", createdTs = 1L, context = "general"))
        dao.addChat(Chat(role = "user", content = "Lunch", ts = 2L, context = "general", threadId = threadId, imagePath = photo.absolutePath))
        dao.addFood(Food(date = "2026-12-20", text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast"))
        val file = AutoBackup.snapshotBeforeRestore(ctx)

        // Simulate replace-restore wiping the database and chat photo files.
        withContext(Dispatchers.IO) {
            AppDb.get(ctx).clearAllTables()
            File(ctx.filesDir, "chat_images").deleteRecursively()
        }
        assertFalse(photo.exists())
        Backup.restoreAny(ctx, Uri.fromFile(file), replace = false, password = AutoBackup.localKey(ctx))
        assertEquals("Oats", dao.allFood().single().text)
        val restoredPath = dao.allChats().first { it.imagePath != null }.imagePath!!
        assertTrue(File(restoredPath).exists())
        assertEquals(listOf<Byte>(1, 2, 3, 4), File(restoredPath).readBytes().toList())
    }

    @Test
    fun selectedSafetyCopyIsNotDeletedDuringSnapshotRotation() = runBlocking {
        dao.addFood(Food(date = "2026-12-20", text = "First", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast"))
        val oldest = AutoBackup.snapshotBeforeRestore(ctx)
        dao.addFood(Food(date = "2026-12-21", text = "Second", kcal = 200.0, protein = 10.0, carbs = 20.0, fat = 5.0, meal = "snack"))
        repeat(2) { AutoBackup.snapshotBeforeRestore(ctx) }
        assertEquals(AutoBackup.SAFETY_KEEP, AutoBackup.listSafety(ctx).size)

        // Rotating to make room for the new snapshot must protect the file selected for restore.
        AutoBackup.snapshotBeforeRestore(ctx, protect = oldest)
        assertTrue(oldest.exists())
        withContext(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        Backup.restoreAny(ctx, Uri.fromFile(oldest), replace = false, password = AutoBackup.localKey(ctx))
        assertEquals("First", dao.allFood().single().text)
    }
}
