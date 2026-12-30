package com.example.healthcoach.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.max

object ImageUtil {
    /** Decodes [uri], fixes EXIF rotation, scales to [maxPx] and returns JPEG bytes, or null. */
    private fun jpegBytes(ctx: Context, uri: Uri, maxPx: Int, quality: Int): ByteArray? {
        val cr = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxPx * 2) sample *= 2
        val bmp = cr.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val rot = cr.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
        val m = Matrix().apply {
            when (rot) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            }
            val s = maxPx.toFloat() / max(bmp.width, bmp.height)
            if (s < 1f) postScale(s, s)
        }
        val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        val bos = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, quality, bos)
        return bos.toByteArray()
    }

    /** Loads [uri], fixes EXIF rotation, scales to [maxPx] and returns a base64 JPEG (no line wraps), or null. */
    fun jpegBase64(ctx: Context, uri: Uri, maxPx: Int = 1024): String? {
        val bytes = jpegBytes(ctx, uri, maxPx, 80) ?: return null
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    /** Saves a downscaled JPEG copy of [uri] under filesDir/[dirName] with a unique file name, or null. */
    fun saveJpegTo(
        ctx: Context, uri: Uri, dirName: String, prefix: String = "img",
        maxPx: Int = 1024, quality: Int = 80
    ): String? {
        val bytes = jpegBytes(ctx, uri, maxPx, quality) ?: return null
        val dir = java.io.File(ctx.filesDir, dirName).apply { mkdirs() }
        // Unique name: two photos saved in the same millisecond must not overwrite each other.
        val f = java.io.File(dir, "${prefix}_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(8)}.jpg")
        f.writeBytes(bytes)
        return f.absolutePath
    }

    /** Writes [bytes] to a new file under filesDir/[dirName] and returns its absolute path, or null. */
    fun saveBytesTo(ctx: Context, bytes: ByteArray, dirName: String, prefix: String, ext: String = "jpg"): String? =
        runCatching {
            if (bytes.isEmpty()) return@runCatching null
            val dir = java.io.File(ctx.filesDir, dirName).apply { mkdirs() }
            val safeExt = ext.lowercase().filter { it.isLetterOrDigit() }.ifBlank { "jpg" }
            val f = java.io.File(
                dir, "${prefix}_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(8)}.$safeExt"
            )
            f.writeBytes(bytes)
            f.absolutePath
        }.getOrNull()

    /** Saves a downscaled JPEG copy of [uri] under filesDir/chat_images and returns its absolute path (or null). */
    fun saveJpeg(ctx: Context, uri: Uri, maxPx: Int = 1024): String? =
        saveJpegTo(ctx, uri, "chat_images", "img", maxPx, 80)

    fun fileBase64(path: String): String? =
        runCatching { Base64.encodeToString(java.io.File(path).readBytes(), Base64.NO_WRAP) }.getOrNull()

    /** Small bitmap for chat bubbles. */
    fun thumbnail(path: String, maxPx: Int = 240): Bitmap? = runCatching {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, b)
        var sample = 1
        while (max(b.outWidth, b.outHeight) / sample > maxPx * 2) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()
}
