package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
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
class ProgressPhotosTest {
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
        // Deterministic image "encoding": write small test bytes instead of decoding a real bitmap.
        ProgressPhotos.saver = { c, _ ->
            val dir = File(c.filesDir, ProgressPhotos.DIR).apply { mkdirs() }
            val f = File(dir, "pp_${System.nanoTime()}.jpg")
            f.writeBytes(byteArrayOf(1, 2, 3, 4))
            f.absolutePath
        }
    }

    @After
    fun tearDown() {
        ProgressPhotos.resetHooks()
    }

    @Test
    fun validDateAcceptsPastAndTodayOnly() {
        val today = LocalDate.of(2026, 12, 26)
        assertEquals("2026-12-20", ProgressPhotos.validDate(" 2026-12-20 ", today))
        assertEquals("2026-12-26", ProgressPhotos.validDate("2026-12-26", today))
        assertNull(ProgressPhotos.validDate("2026-12-27", today))
        assertNull(ProgressPhotos.validDate("not-a-date", today))
        assertNull(ProgressPhotos.validDate("", today))
    }

    @Test
    fun saveStoresRowAndFileUnderProgressFolder() = runBlocking {
        val saved = ProgressPhotos.save(ctx, Uri.EMPTY, "2026-12-20", "  morning check-in  ", nowMs = 1700000000000L)
        assertNotNull(saved)
        val row = dao.allProgressPhotos().single()
        assertEquals(saved!!.id, row.id)
        assertEquals("2026-12-20", row.date)
        assertEquals("morning check-in", row.note)
        assertEquals(1700000000000L, row.ts)
        assertTrue(row.path.startsWith(File(ctx.filesDir, ProgressPhotos.DIR).absolutePath))
        assertTrue(File(row.path).isFile)
    }

    @Test
    fun invalidDateOrMissingImageSavesNothing() = runBlocking {
        assertNull(ProgressPhotos.save(ctx, Uri.EMPTY, "not-a-date", "x"))
        assertNull(ProgressPhotos.save(ctx, Uri.EMPTY, LocalDate.now().plusDays(1).toString(), "x"))
        assertTrue(dao.allProgressPhotos().isEmpty())
        assertEquals(0, File(ctx.filesDir, ProgressPhotos.DIR).listFiles()?.size ?: 0)
        // The production saver returns null for an unreadable image and leaves no row behind.
        ProgressPhotos.resetHooks()
        assertNull(ProgressPhotos.save(ctx, Uri.parse("file:///does/not/exist.jpg"), "2026-12-20", "x"))
        assertTrue(dao.allProgressPhotos().isEmpty())
    }

    @Test
    fun noteIsClampedToMaxLength() = runBlocking {
        val long = "x".repeat(300)
        val saved = ProgressPhotos.save(ctx, Uri.EMPTY, "2026-12-20", long)
        assertNotNull(saved)
        assertEquals(ProgressPhotos.MAX_NOTE, dao.allProgressPhotos().single().note.length)
    }

    @Test
    fun deleteRemovesRowAndFile() = runBlocking {
        val saved = ProgressPhotos.save(ctx, Uri.EMPTY, "2026-12-20", "note")!!
        val file = File(saved.path)
        assertTrue(file.exists())
        ProgressPhotos.delete(ctx, saved)
        assertTrue(dao.allProgressPhotos().isEmpty())
        assertFalse(file.exists())
    }

    @Test
    fun cleanupOrphansKeepsReferencedFilesAndRemovesOthers() = runBlocking {
        val saved = ProgressPhotos.save(ctx, Uri.EMPTY, "2026-12-20", "keep")!!
        val orphan = File(ctx.filesDir, "${ProgressPhotos.DIR}/orphan.jpg").apply { writeBytes(byteArrayOf(9)) }
        assertTrue(orphan.exists())
        val removed = ProgressPhotos.cleanupOrphans(ctx, dao)
        assertEquals(1, removed)
        assertTrue(File(saved.path).exists())
        assertFalse(orphan.exists())
        assertEquals(1, dao.allProgressPhotos().size)
        // A second run finds nothing left to delete.
        assertEquals(0, ProgressPhotos.cleanupOrphans(ctx, dao))
    }
}
