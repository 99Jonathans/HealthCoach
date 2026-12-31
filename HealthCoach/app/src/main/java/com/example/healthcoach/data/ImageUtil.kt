package com.example.healthcoach.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.util.Locale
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
            val safeExt = ext.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }.ifBlank { "jpg" }
            val f = java.io.File(
                dir, "${prefix}_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(8)}.$safeExt"
            )
            f.writeBytes(bytes)
            f.absolutePath
        }.getOrNull()

    /** True when [bytes] start with the signature of a JPEG, PNG or WebP image (rejects text/JSON/HTML). */
    internal fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) return true
        if (bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() && bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte()
        ) return true
        if (bytes.size >= 12 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() && bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) return true
        return false
    }

    /**
     * Decodes [bytes] (JPEG/PNG/WebP), scales the longer edge to at most [maxPx] and returns JPEG bytes.
     * Returns null for bytes without an image signature or that cannot be decoded as an image.
     */
    fun shrinkJpeg(bytes: ByteArray, maxPx: Int = 1280, quality: Int = 86): ByteArray? = runCatching {
        if (!looksLikeImage(bytes)) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxPx * 2) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return@runCatching null
        val s = maxPx.toFloat() / max(bmp.width, bmp.height)
        val out = if (s < 1f) {
            Bitmap.createScaledBitmap(bmp, max(1, (bmp.width * s).toInt()), max(1, (bmp.height * s).toInt()), true)
        } else bmp
        val bos = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(40, 95), bos)
        bos.toByteArray()
    }.getOrNull()

    /**
     * Saves an AI-generated image as a JPEG (longer edge at most [maxPx]) to keep storage small, or the
     * original bytes with [ext] when they are not a decodable image. Returns the file path or null.
     */
    fun saveGeneratedImageTo(
        ctx: Context, bytes: ByteArray, dirName: String, prefix: String, ext: String = "jpg",
        maxPx: Int = 1280, quality: Int = 86
    ): String? {
        val shrunk = shrinkJpeg(bytes, maxPx, quality)
        return if (shrunk != null) saveBytesTo(ctx, shrunk, dirName, prefix, "jpg")
        else saveBytesTo(ctx, bytes, dirName, prefix, ext)
    }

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
