package com.example.healthcoach.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.time.LocalDate

/**
 * Optional progress photos: downscaled JPEGs in app-private `filesDir/progress_photos`, one
 * [ProgressPhoto] row each. Photos are never uploaded and only leave the phone inside encrypted
 * .hcb backup archives.
 */
object ProgressPhotos {
    const val DIR = "progress_photos"
    const val MAX_NOTE = 120

    /** Test seam: saves the image file and returns its absolute path (production: downscaled JPEG). */
    internal var saver: (Context, Uri) -> String? = { c, uri -> ImageUtil.saveJpegTo(c, uri, DIR, "pp", 1280, 85) }
    internal fun resetHooks() {
        saver = { c, uri -> ImageUtil.saveJpegTo(c, uri, DIR, "pp", 1280, 85) }
    }

    /** Valid ISO date (yyyy-MM-dd) not in the future as a normalized string, or null when invalid. */
    fun validDate(raw: String, today: LocalDate = LocalDate.now()): String? {
        val d = runCatching { LocalDate.parse(raw.trim()) }.getOrNull() ?: return null
        return if (d.isAfter(today)) null else d.toString()
    }

    /** Saves [uri] as a downscaled JPEG and stores the row; null for unreadable images or bad dates. */
    suspend fun save(
        ctx: Context, uri: Uri, date: String, note: String = "", nowMs: Long = System.currentTimeMillis()
    ): ProgressPhoto? {
        val day = validDate(date) ?: return null
        val path = runCatching { saver(ctx, uri) }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val photo = ProgressPhoto(date = day, ts = nowMs, path = path, note = note.trim().take(MAX_NOTE))
        val id = runCatching { AppDb.get(ctx).dao().addProgressPhoto(photo) }.getOrNull() ?: run {
            runCatching { File(path).delete() }
            return null
        }
        return photo.copy(id = id)
    }

    /**
     * Changes the date and note of an existing photo without touching its file or creation timestamp.
     * Returns the updated row, or null for an invalid/future date or an unknown row.
     */
    suspend fun update(
        ctx: Context, photo: ProgressPhoto, date: String, note: String, today: LocalDate = LocalDate.now()
    ): ProgressPhoto? {
        val day = validDate(date, today) ?: return null
        val clean = note.trim().take(MAX_NOTE)
        val changed = runCatching { AppDb.get(ctx).dao().updateProgressPhoto(photo.id, day, clean) }.getOrNull() ?: return null
        return if (changed > 0) photo.copy(date = day, note = clean) else null
    }

    /**
     * Deletes the database row first, then the local file unless another row still uses it.
     * With [keepFile] = true (e.g. a running AI preview may still read the photo) only the row is removed;
     * [cleanupOrphans] deletes the file later.
     */
    suspend fun delete(ctx: Context, photo: ProgressPhoto, keepFile: Boolean = false) {
        val dao = AppDb.get(ctx).dao()
        dao.deleteProgressPhoto(photo.id)
        if (keepFile) return
        val stillUsed = runCatching { dao.allProgressPhotos().any { it.path == photo.path } }.getOrDefault(true)
        if (!stillUsed) runCatching { File(photo.path).delete() }
    }

    fun file(photo: ProgressPhoto): File = File(photo.path)

    fun dir(ctx: Context): File = File(ctx.filesDir, DIR)

    /** Deletes files in progress_photos that no row references any more; returns the number of removed files. */
    suspend fun cleanupOrphans(ctx: Context, dao: HealthDao = AppDb.get(ctx).dao()): Int {
        val keep = dao.allProgressPhotos().map { runCatching { File(it.path).canonicalPath }.getOrDefault(it.path) }.toSet()
        val d = dir(ctx)
        if (!d.isDirectory) return 0
        var removed = 0
        d.listFiles()?.forEach { f ->
            if (!f.isFile) return@forEach
            val canon = runCatching { f.canonicalPath }.getOrDefault(f.absolutePath)
            if (canon !in keep && runCatching { f.delete() }.getOrDefault(false)) removed++
        }
        return removed
    }
}
