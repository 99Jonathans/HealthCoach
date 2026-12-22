package com.example.healthcoach.sync

import android.content.Context
import androidx.work.*
import com.example.healthcoach.R
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Tokens
import kotlinx.coroutines.CancellationException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

object SyncManager {
    /**
     * Syncs Health Connect (sleep, steps, calories, HR, workouts, weight, body fat).
     * The result of the last run is stored in Tokens as "err_hc" (empty string = OK) for the UI.
     */
    suspend fun syncAll(ctx: Context, onProgress: (String) -> Unit = {}): String {
        val dao = AppDb.get(ctx).dao()
        val tokens = Tokens(ctx)
        val parts = mutableListOf<String>()

        val hc = HealthConnectSource(ctx, dao)
        if (hc.granted().containsAll(HealthConnectSource.REQUIRED)) {
            parts += try {
                val firstRun = tokens.long("hc_backfill") == 0L // first sync pulls 90 days for the 30/90-day trends
                // Body history: pull a full year once (in the background of the same sync), then only 14 days.
                val bodyFirst = tokens.long("hc_body_backfill") == 0L
                val n = hc.sync(if (firstRun) 90 else 30, if (bodyFirst) 365 else 30, onProgress)
                if (firstRun) tokens.put("hc_backfill", 1L)
                if (bodyFirst) tokens.put("hc_body_backfill", 1L)
                tokens.put("err_hc", "")
                ctx.getString(R.string.data_sync_hc_ok, n)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val m = ctx.getString(R.string.data_sync_hc_error, e.message?.take(90).orEmpty())
                tokens.put("err_hc", m)
                m
            }
        } else tokens.put("err_hc", "")

        val now = System.currentTimeMillis()
        tokens.put("last_sync_ms", now)
        val msg = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now)) + " \u2014 " +
            (if (parts.isEmpty()) ctx.getString(R.string.data_sync_not_connected) else parts.joinToString(" | "))
        tokens.put("last_sync", msg)
        return msg
    }

    fun schedule(ctx: Context) {
        // Health Connect is local, so hourly sync must also run offline.
        val req = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("auto_sync", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class SyncWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = try {
        SyncManager.syncAll(applicationContext); Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.retry()
    }
}
