package com.example.healthcoach.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Removes local photo/document files the app no longer needs:
 * - `filesDir/chat_images`: unreferenced photos (deleted right away); referenced files are never deleted.
 * - `filesDir/chat_files`: unreferenced extracted document texts older than 24 h.
 * - `cacheDir/photos`: temporary camera/search photos older than 24 h.
 * Called after deleting messages/threads/chats, wipe, restore, and on app start/resume.
 */
object ChatImageCleanup {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** Canonical paths of all photos/documents still referenced by a chat row (a message may carry several). */
    suspend fun referencedPaths(dao: HealthDao): Set<String> =
        dao.allChats().flatMap { splitImagePaths(it.imagePath) }
            .map { runCatching { File(it).canonicalPath }.getOrDefault(it) }
            .toSet()

    /** Removes unneeded files and returns the number of deleted files. */
    suspend fun cleanup(ctx: Context, dao: HealthDao = AppDb.get(ctx).dao(), now: Long = System.currentTimeMillis()): Int = withContext(Dispatchers.IO) {
        val keep = referencedPaths(dao)
        var deleted = 0
        fun sweep(dir: File, onlyUnreferenced: Boolean, minAgeMs: Long) {
            if (!dir.isDirectory) return
            dir.listFiles()?.forEach { f ->
                if (!f.isFile) return@forEach
                val canon = runCatching { f.canonicalPath }.getOrDefault(f.absolutePath)
                if (onlyUnreferenced && canon in keep) return@forEach
                if (minAgeMs > 0 && now - f.lastModified() < minAgeMs) return@forEach
                if (runCatching { f.delete() }.getOrDefault(false)) deleted++
            }
        }
        sweep(File(ctx.filesDir, "chat_images"), onlyUnreferenced = true, minAgeMs = 0)
        sweep(File(ctx.filesDir, "chat_files"), onlyUnreferenced = true, minAgeMs = DAY_MS)
        sweep(File(ctx.cacheDir, "photos"), onlyUnreferenced = false, minAgeMs = DAY_MS)
        deleted
    }
}
