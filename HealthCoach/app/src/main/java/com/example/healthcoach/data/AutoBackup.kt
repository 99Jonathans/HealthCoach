package com.example.healthcoach.data

import android.content.Context
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Daily automatic JSON backup into the app's external files folder
 * (Android/data/com.example.healthcoach/files/backups). The newest [KEEP] files are kept.
 */
object AutoBackup {
    const val KEY = "auto_backup"
    const val WORK = "auto_backup_work"
    const val KEEP = 7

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

    /** Writes today's backup file and removes old files above [KEEP]. */
    suspend fun run(ctx: Context): String {
        val dir = folder(ctx)
        val file = File(dir, "healthcoach-auto-${LocalDate.now()}.json")
        val msg = Backup.exportJson(ctx, Uri.fromFile(file))
        dir.listFiles { f -> f.name.startsWith("healthcoach-auto-") && f.name.endsWith(".json") }
            ?.sortedByDescending { it.name }?.drop(KEEP)?.forEach { runCatching { it.delete() } }
        Tokens(ctx).put("auto_backup_last", System.currentTimeMillis())
        return msg
    }

    /** Newest automatic backup file, if any. */
    fun latest(ctx: Context): File? =
        folder(ctx).listFiles { f -> f.name.startsWith("healthcoach-auto-") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.lastModified() }
}

class AutoBackupWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = try {
        if (AutoBackup.enabled(applicationContext)) AutoBackup.run(applicationContext)
        Result.success()
    } catch (e: Exception) {
        Result.retry()
    }
}
