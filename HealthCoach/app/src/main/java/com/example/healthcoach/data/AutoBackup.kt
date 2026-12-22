package com.example.healthcoach.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.healthcoach.R
import java.io.File
import java.net.URLDecoder
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Daily automatic backup. Without a chosen folder it writes plain JSON into the app's external files folder
 * (Android/data/com.example.healthcoach/files/backups, newest [KEEP] files kept). When the user picks a SAF
 * folder (e.g. a Google Drive folder) it writes .hcb archives (ZIP with photos, optionally encrypted) there,
 * so the backups survive a phone change or uninstall.
 */
object AutoBackup {
    const val KEY = "auto_backup"
    const val WORK = "auto_backup_work"
    const val KEEP = 7
    const val TREE_KEY = "backup_tree"

    fun enabled(ctx: Context): Boolean = Tokens(ctx).long(KEY) == 1L

    fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        if (!enabled(ctx)) {
            wm.cancelUniqueWork(WORK)
            return
        }
        val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS).build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun folder(ctx: Context): File =
        File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "backups").apply { mkdirs() }

    /** SAF tree folder chosen by the user, or null. */
    fun folderUri(ctx: Context): Uri? =
        Tokens(ctx).str(TREE_KEY)?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }

    /** Display name of the chosen backup folder, or null when none is set. */
    fun folderName(ctx: Context): String? {
        val u = folderUri(ctx) ?: return null
        val seg = u.lastPathSegment ?: return u.toString()
        val decoded = runCatching { URLDecoder.decode(seg, "UTF-8") }.getOrDefault(seg)
        return decoded.substringAfterLast(':').substringAfterLast('/').ifBlank { decoded }
    }

    /** Remembers [uri] as backup folder and keeps read/write access across app restarts. */
    fun setFolder(ctx: Context, uri: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        Tokens(ctx).put(TREE_KEY, uri.toString())
    }

    /** Forgets the chosen folder and releases the persisted permission. */
    fun clearFolder(ctx: Context) {
        folderUri(ctx)?.let { u ->
            runCatching {
                ctx.contentResolver.releasePersistableUriPermission(
                    u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
        }
        Tokens(ctx).put(TREE_KEY, "")
    }

    /** Writes today's backup (to the chosen folder when set) and removes old files above [KEEP]. */
    suspend fun run(ctx: Context): String {
        val tree = folderUri(ctx)
        return if (tree != null) runToTree(ctx, tree) else runLocal(ctx)
    }

    private suspend fun runLocal(ctx: Context): String {
        val dir = folder(ctx)
        val file = File(dir, "healthcoach-auto-${LocalDate.now()}.json")
        val msg = Backup.exportJson(ctx, Uri.fromFile(file))
        val pw = Tokens(ctx).str("backup_pw")?.takeIf { it.isNotBlank() }
        if (pw != null) {
            val encrypted = BackupCrypto.encrypt(file.readText(), pw)
            file.writeText(encrypted)
        }
        dir.listFiles { f -> f.name.startsWith("healthcoach-auto-") && (f.name.endsWith(".json") || f.name.endsWith(".hcb")) }
            ?.sortedByDescending { it.name }?.drop(KEEP)?.forEach { runCatching { it.delete() } }
        Tokens(ctx).put("auto_backup_last", System.currentTimeMillis())
        return msg
    }

    private suspend fun runToTree(ctx: Context, tree: Uri): String {
        val dir = DocumentFile.fromTreeUri(ctx, tree) ?: error("Backup folder is not available")
        if (!dir.exists() || !dir.canWrite()) error("Backup folder is not writable")
        val name = "healthcoach-auto-${LocalDate.now()}.hcb"
        val bytes = Backup.archiveBytes(ctx)
        val file = dir.findFile(name) ?: dir.createFile("application/octet-stream", name)
            ?: error("Could not create the backup file")
        ctx.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(bytes) }
            ?: error(ctx.getString(R.string.data_could_not_open_file))
        dir.listFiles().filter { it.isFile && it.name?.startsWith("healthcoach-auto-") == true }
            .sortedByDescending { it.name ?: "" }.drop(KEEP).forEach { runCatching { it.delete() } }
        Tokens(ctx).put("auto_backup_last", System.currentTimeMillis())
        return ctx.getString(R.string.set_backup_saved_archive)
    }

    /** Newest automatic backup file in the app's external folder, if any. */
    fun latest(ctx: Context): File? =
        folder(ctx).listFiles { f -> f.name.startsWith("healthcoach-auto-") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.lastModified() }

    /** Time of the newest backup in any location (0 = none yet). */
    fun lastMs(ctx: Context): Long {
        var ms = Tokens(ctx).long("auto_backup_last")
        latest(ctx)?.lastModified()?.let { if (it > ms) ms = it }
        folderUri(ctx)?.let { u ->
            val tree = runCatching { DocumentFile.fromTreeUri(ctx, u) }.getOrNull()
            val t = runCatching {
                tree?.listFiles()?.filter { it.isFile && it.name?.startsWith("healthcoach-auto-") == true }
                    ?.maxOfOrNull { it.lastModified() } ?: 0L
            }.getOrDefault(0L)
            if (t > ms) ms = t
        }
        return ms
    }
}

class AutoBackupWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = try {
        if (AutoBackup.enabled(applicationContext)) AutoBackup.run(applicationContext)
        Result.success()
    } catch (e: Exception) {
        // A removed cloud folder / revoked permission would otherwise retry forever.
        if (runAttemptCount < 3) Result.retry() else Result.failure()
    }
}
