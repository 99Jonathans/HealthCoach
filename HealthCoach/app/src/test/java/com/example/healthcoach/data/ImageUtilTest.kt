package com.example.healthcoach.data

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ImageUtilTest {
    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        File(app.filesDir, DIR).deleteRecursively()
    }

    @After
    fun tearDown() {
        File(app.filesDir, DIR).deleteRecursively()
    }

    private fun png(w: Int, h: Int): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)
        return bos.toByteArray()
    }

    @Test
    fun shrinkJpegScalesDownAndRejectsNonImages() {
        assertNull(ImageUtil.shrinkJpeg(ByteArray(0)))
        // Text, JSON or HTML error bodies have no image signature, even if a decoder would guess a size.
        assertNull(ImageUtil.shrinkJpeg("not an image".toByteArray()))
        assertNull(ImageUtil.shrinkJpeg("{\"error\":\"bad model\"}".toByteArray()))
        assertNull(ImageUtil.shrinkJpeg(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2)))
        assertTrue(ImageUtil.looksLikeImage(png(4, 4)))

        val shrunk = ImageUtil.shrinkJpeg(png(640, 320), maxPx = 160, quality = 80)!!
        val bmp = BitmapFactory.decodeByteArray(shrunk, 0, shrunk.size)!!
        assertEquals(160, bmp.width)
        assertEquals(80, bmp.height)
        // JPEG magic bytes: the generated preview is no longer a large PNG.
        assertTrue(shrunk.size >= 2 && shrunk[0] == 0xFF.toByte() && shrunk[1] == 0xD8.toByte())

        // Images smaller than the limit keep their size and still become JPEG.
        val small = ImageUtil.shrinkJpeg(png(120, 60), maxPx = 160)!!
        val smallBmp = BitmapFactory.decodeByteArray(small, 0, small.size)!!
        assertEquals(120, smallBmp.width)
        assertEquals(60, smallBmp.height)
        assertTrue(small[0] == 0xFF.toByte() && small[1] == 0xD8.toByte())
    }

    @Test
    fun saveGeneratedImageStoresDecodableImagesAsDownscaledJpegAndFallsBackOtherwise() {
        val saved = ImageUtil.saveGeneratedImageTo(
            app, png(400, 200), DIR, "gen", ext = "png", maxPx = 100
        )!!
        assertTrue(saved.endsWith(".jpg"))
        val bmp = ImageUtil.thumbnail(saved, 1000)!!
        assertEquals(100, max(bmp.width, bmp.height))
        assertEquals(100, bmp.width)
        assertEquals(50, bmp.height)

        // A normal-size image keeps its dimensions but is stored as JPEG to save space.
        val normal = ImageUtil.saveGeneratedImageTo(app, png(120, 60), DIR, "normal", ext = "png")!!
        assertTrue(normal.endsWith(".jpg"))
        assertEquals(120, ImageUtil.thumbnail(normal, 1000)!!.width)

        // Undecodable bytes (e.g. a test stub) are stored unchanged instead of failing the save.
        val raw = ImageUtil.saveGeneratedImageTo(app, "FRONT".toByteArray(), DIR, "raw", ext = "png")!!
        assertTrue(raw.endsWith(".png"))
        assertEquals("FRONT", File(raw).readText())
    }

    private companion object {
        const val DIR = "test_generated_images"
    }
}
