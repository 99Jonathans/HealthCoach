package com.example.healthcoach.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.healthcoach.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.time.LocalDate
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Daily automatic backup. Without a chosen folder it writes an encrypted backup into app-private storage
 * (files/backups, newest files kept per setting). The backup is encrypted with the user's backup password or,
 * when none is set, with a random device-bound key kept in the encrypted token store. When the user picks a
 * SAF folder (e.g. a Google Drive folder) it writes .hcb archives (ZIP with photos, optionally encrypted) there,
 * so the backups survive a phone change or uninstall.
 */
object AutoBackup {
    const val KEY = "auto_backup"
    const val WORK = "auto_backup_work"
    const val KEEP = 7
    const val KEEP_KEY = "auto_backup_keep"
    const val TREE_KEY = "backup_tree"
    /** Device-bound key for local automatic backups when no user password is set (never exported). */
    const val LOCAL_KEY = "auto_backup_key"
    /** Token that stores the last failed automatic/manual backup message for Diagnostics. */
    const val KEY_ERROR = "auto_backup_error"
    /** Prefix of the encrypted safety archives written before a restore; separate from automatic backups. */
    const val SAFETY_PREFIX = "healthcoach-safety-"
    /** How many pre-restore safety archives are kept (newest first). */
    const val SAFETY_KEEP = 3

    fun enabled(ctx: Context): Boolean = Tokens(ctx).long(KEY) == 1L

    /** How many automatic backups stay in the backup folder (user setting, default [KEEP], 1..30). */
    fun keep(ctx: Context): Int = Tokens(ctx).long(KEEP_KEY).toInt().takeIf { it in 1..30 } ?: KEEP

    /** Automatic backup files in the app-private local backup folder, newest first. */
    fun listLocal(ctx: Context): List<File> =
        folder(ctx).listFiles { f -> f.isFile && f.name.startsWith("healthcoach-auto-") && (f.name.endsWith(".json") || f.name.endsWith(".hcb")) }
            ?.sortedByDescending { it.name }.orEmpty()

    private fun safetyStamp(f: File): Long =
        f.name.removePrefix(SAFETY_PREFIX).substringBeforeLast('.').toLongOrNull() ?: f.lastModified()

    /** Pre-restore safety archives in the private backup folder, newest first. Never part of automatic backups. */
    fun listSafety(ctx: Context): List<File> =
        folder(ctx).listFiles { f -> f.isFile && f.name.startsWith(SAFETY_PREFIX) && f.name.endsWith(".hcb") }
            ?.sortedWith(compareByDescending<File> { safetyStamp(it) }.thenByDescending { it.lastModified() }.thenByDescending { it.name })
            .orEmpty()

    /**
     * Writes an encrypted archive (data plus chat photos) before a restore changes anything. It uses the
     * backup password or the device-bound key, keeps the newest [SAFETY_KEEP] archives and never deletes
     * [protect], the file currently selected for restore. Safety files are excluded from [listLocal],
     * [latest], [lastMs] and automatic-backup retention.
     */
    suspend fun snapshotBeforeRestore(ctx: Context, protect: File? = null): File = withContext(Dispatchers.IO) {
        val dir = folder(ctx)
        val newest = listSafety(ctx).firstOrNull()?.let { safetyStamp(it) } ?: 0L
        // Keep names strictly increasing even when two snapshots are taken in the same millisecond.
        val stamp = maxOf(System.currentTimeMillis(), newest + 1)
        val file = File(dir, "$SAFETY_PREFIX$stamp.hcb")
        val pw = Tokens(ctx).str("backup_pw")?.takeIf { it.isNotBlank() } ?: localKey(ctx)
        writeAtomic(ctx, file, Backup.archiveBytes(ctx, pw))
        val protected = protect?.let { runCatching { it.canonicalFile }.getOrNull() }
        listSafety(ctx).drop(SAFETY_KEEP).forEach { old ->
            val canon = runCatching { old.canonicalFile }.getOrNull()
            if (canon == null || canon != protected) runCatching { old.delete() }
        }
        file
    }

    fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        if (!enabled(ctx)) {
            wm.cancelUniqueWork(WORK)
            return
        }
        // Backups into a user-chosen (cloud) folder can include photos: only run them on unmetered networks.
        val constraints = Constraints.Builder().setRequiresBatteryNotLow(true)
        if (folderUri(ctx) != null) constraints.setRequiredNetworkType(NetworkType.UNMETERED)
        val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS)
            .setConstraints(constraints.build()).build()
        // UPDATE replaces an existing job: a newly chosen (or removed) cloud folder changes the constraints.
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** Some cloud providers report length 0/-1 even after a successful write; only a positive short size is an error. */
    internal fun writeSizeOk(written: Long, expected: Long): Boolean = written <= 0L || written >= expected

    /** App-private backup folder. Older versions wrote to Android/data; those files are moved in once. */
    fun folder(ctx: Context): File {
        val dir = File(ctx.filesDir, "backups").apply { mkdirs() }
        runCatching { migrateLegacy(ctx, dir) }
        return dir
    }

    /** Moves old external auto-backup JSON files into private storage; plaintext files are encrypted on the way. */
    private fun migrateLegacy(ctx: Context, dir: File) {
        val legacy = ctx.getExternalFilesDir(null)?.let { File(it, "backups") } ?: return
        if (!legacy.isDirectory) return
        legacy.listFiles()?.filter { it.isFile && it.name.startsWith("healthcoach-auto-") && it.name.endsWith(".json") }?.forEach { f ->
            val target = File(dir, f.name)
            if (!target.exists()) {
                val tmp = File(dir, f.name + ".mig")
                runCatching {
                    val text = f.readText()
                    val payload = if (BackupCrypto.isEncrypted(text)) text else {
                        val pw = Tokens(ctx).str("backup_pw")?.takeIf { it.isNotBlank() } ?: localKey(ctx)
                        BackupCrypto.encrypt(text, pw)
                    }
                    tmp.writeText(payload)
                    if (tmp.renameTo(target)) f.delete()
                }
                if (tmp.exists()) runCatching { tmp.delete() }
            } else f.delete()
        }
        runCatching { legacy.delete() }
    }

    /** Existing device key for automatic backups, or null when none was created yet (does not create one). */
    fun storedLocalKey(ctx: Context): String? = Tokens(ctx).str(LOCAL_KEY)?.takeIf { it.length >= 32 }

    /** Message of the last failed automatic backup, if any (for diagnostics). */
    fun lastError(ctx: Context): String? = Tokens(ctx).str(KEY_ERROR)?.takeIf { it.isNotBlank() }

    /** Random key for local automatic backups when no backup password is set; created on first use. */
    fun localKey(ctx: Context): String {
        val t = Tokens(ctx)
        t.str(LOCAL_KEY)?.takeIf { it.length >= 32 }?.let { return it }
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val key = Base64.getEncoder().encodeToString(bytes)
        t.put(LOCAL_KEY, key)
        return key
    }

    /** Local file behind [uri] when it is inside the app-private backup folder, otherwise null. */
    fun localFile(ctx: Context, uri: Uri): File? {
        if (uri.scheme != "file") return null
        val path = uri.path ?: return null
        val dir = runCatching { folder(ctx).canonicalFile }.getOrNull() ?: return null
        val f = runCatching { File(path).canonicalFile }.getOrNull() ?: return null
        return f.takeIf { it.parentFile == dir }
    }

    /** True when [uri] points to a file inside the app-private backup folder. */
    fun isLocal(ctx: Context, uri: Uri): Boolean = localFile(ctx, uri) != null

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
        val message = if (tree != null) runToTree(ctx, tree) else runLocal(ctx)
        // A successful manual or scheduled run clears the error of an earlier failed attempt (Diagnostics).
        runCatching { Tokens(ctx).remove(KEY_ERROR) }
        return message
    }

    private suspend fun runLocal(ctx: Context): String = withContext(Dispatchers.IO) {
        val dir = folder(ctx)
        val file = File(dir, "healthcoach-auto-${LocalDate.now()}.json")
        val json = Backup.plainJson(ctx)
        // Always encrypted: user password when set, otherwise a random device-bound key.
        val pw = Tokens(ctx).str("backup_pw")?.takeIf { it.isNotBlank() } ?: localKey(ctx)
        writeAtomic(ctx, file, BackupCrypto.encrypt(json, pw).toByteArray(Charsets.UTF_8))
        listLocal(ctx).drop(keep(ctx)).forEach { runCatching { it.delete() } }
        Tokens(ctx).put("auto_backup_last", System.currentTimeMillis())
        Backup.savedMessage(ctx)
    }

    /** Writes [bytes] through a temporary file and atomically replaces [file]; the old file stays until the swap. */
    private fun writeAtomic(ctx: Context, file: File, bytes: ByteArray) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        try {
            tmp.writeBytes(bytes)
            if (tmp.length() != bytes.size.toLong()) error(ctx.getString(R.string.data_backup_write_failed))
            try {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: IOException) {
            error(ctx.getString(R.string.data_backup_write_failed))
        } finally {
            if (tmp.exists()) runCatching { tmp.delete() }
        }
    }

    private suspend fun runToTree(ctx: Context, tree: Uri): String = withContext(Dispatchers.IO) {
        val dir = DocumentFile.fromTreeUri(ctx, tree) ?: error(ctx.getString(R.string.data_backup_folder_missing))
        if (!dir.exists() || !dir.canWrite()) error(ctx.getString(R.string.data_backup_folder_not_writable))
        val name = "healthcoach-auto-${LocalDate.now()}.hcb"
        // Always encrypted (zip with photos included): user password when set, otherwise the device-bound key.
        val pw = Tokens(ctx).str("backup_pw")?.takeIf { it.isNotBlank() } ?: localKey(ctx)
        val bytes = Backup.archiveBytes(ctx, pw)
        val tmpName = "$name.tmp"
        dir.findFile(tmpName)?.let { runCatching { it.delete() } }
        val tmp = dir.createFile("application/octet-stream", tmpName)
            ?: error(ctx.getString(R.string.data_backup_create_failed))
        try {
            ctx.contentResolver.openOutputStream(tmp.uri, "wt")?.use { it.write(bytes) }
                ?: error(ctx.getString(R.string.data_could_not_open_file))
            if (!writeSizeOk(tmp.length(), bytes.size.toLong())) error(ctx.getString(R.string.data_backup_write_failed))
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            throw e
        }
        val old = dir.findFile(name)
        var oldBackup: DocumentFile? = null
        if (old != null) {
            // A stale rollback file is never the active backup; clear it so the active one can move aside.
            dir.findFile("$name.old")?.let { runCatching { it.delete() } }
            if (!old.renameTo("$name.old")) {
                // Never delete the previous backup before the new one is safely written to `name`.
                runCatching { tmp.delete() }
                error(ctx.getString(R.string.data_backup_write_failed))
            }
            oldBackup = dir.findFile("$name.old") ?: old
        }
        if (!tmp.renameTo(name)) {
            oldBackup?.renameTo(name)
            runCatching { tmp.delete() }
            error(ctx.getString(R.string.data_backup_write_failed))
        }
        runCatching { oldBackup?.delete() }
        dir.listFiles().filter { it.isFile && it.name?.startsWith("healthcoach-auto-") == true }
            .sortedByDescending { it.name ?: "" }.drop(keep(ctx)).forEach { runCatching { it.delete() } }
        Tokens(ctx).put("auto_backup_last", System.currentTimeMillis())
        ctx.getString(R.string.set_backup_saved_archive)
    }

    /** Newest automatic backup file in the app-private folder, if any. */
    fun latest(ctx: Context): File? = listLocal(ctx).maxByOrNull { it.lastModified() }

    /** Time of the newest backup in any location (0 = none yet). */
    /** Last backup time from tokens, local backups and the chosen SAF folder. The SAF listing can block (cloud provider), so it always runs on IO. */
    suspend fun lastMs(ctx: Context): Long = withContext(Dispatchers.IO) {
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
        ms
    }
}

class AutoBackupWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = try {
        if (AutoBackup.enabled(applicationContext)) {
            AutoBackup.run(applicationContext)
            Tokens(applicationContext).remove(AutoBackup.KEY_ERROR)
        }
        Result.success()
    } catch (e: Exception) {
        Tokens(applicationContext).put(AutoBackup.KEY_ERROR, e.message?.take(160) ?: "Backup failed")
        // A removed cloud folder / revoked permission would otherwise retry forever.
        if (runAttemptCount < 3) Result.retry() else Result.failure()
    }
}
