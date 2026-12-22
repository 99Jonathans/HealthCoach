package com.example.healthcoach.data

import android.content.Context
import java.io.File

/**
 * Deletes photo files in `filesDir/chat_images` that no chat message references any more.
 * Referenced files (any row with a non-blank imagePath) are never deleted.
 * Called after deleting messages/threads/chats, wipe and restore.
 */
object ChatImageCleanup {
    /** Canonical paths of all photos still referenced by a chat row. */
    suspend fun referencedPaths(dao: HealthDao): Set<String> =
        dao.allChats().mapNotNull { it.imagePath }.filter { it.isNotBlank() }
            .map { runCatching { File(it).canonicalPath }.getOrDefault(it) }
            .toSet()

    /** Removes unreferenced files from `chat_images` and returns the number of deleted files. */
    suspend fun cleanup(ctx: Context, dao: HealthDao = AppDb.get(ctx).dao()): Int {
        val dir = File(ctx.filesDir, "chat_images")
        if (!dir.isDirectory) return 0
        val keep = referencedPaths(dao)
        var deleted = 0
        dir.listFiles()?.forEach { f ->
            if (!f.isFile) return@forEach
            val canon = runCatching { f.canonicalPath }.getOrDefault(f.absolutePath)
            if (canon !in keep && runCatching { f.delete() }.getOrDefault(false)) deleted++
        }
        return deleted
    }
}
