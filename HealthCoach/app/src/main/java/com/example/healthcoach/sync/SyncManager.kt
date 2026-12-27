package com.example.healthcoach.sync

import android.content.Context
import androidx.work.*
import com.example.healthcoach.R
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.HcExport
import com.example.healthcoach.data.Tokens
import kotlinx.coroutines.CancellationException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

object SyncManager {
    /** Device-local status per data type of the last sync, e.g. "sleep:ok,steps:off". */
    const val KEY_DETAIL = "hc_sync_detail"
    /** "ok", "partial", "none" or "error". */
    const val KEY_STATE = "hc_sync_state"

    /**
     * Syncs Health Connect (sleep, steps, calories, HR, workouts, weight, body fat) with the granted
     * permissions only. Partial permissions sync the permitted data types instead of blocking everything.
     * The result of the last run is stored in Tokens as "err_hc" (empty string = OK) for the UI.
     */
    suspend fun syncAll(ctx: Context, onProgress: (String) -> Unit = {}): String {
        val dao = AppDb.get(ctx).dao()
        val tokens = Tokens(ctx)
        val parts = mutableListOf<String>()

        val hc = HealthConnectSource(ctx, dao)
        // A failing Health Connect provider must never crash the sync (protected call).
        val granted = runCatching { hc.granted() }.getOrElse { e ->
            val m = ctx.getString(R.string.data_sync_hc_error, e.message?.take(90).orEmpty())
            tokens.put("err_hc", m)
            tokens.put(KEY_STATE, "error")
            emptySet()
        }
        if (granted.any { it in HealthConnectSource.CORE }) {
            parts += try {
                val firstRun = tokens.long("hc_backfill") == 0L // first sync pulls 90 days for the 30/90-day trends
                // Body history: pull a full year once (in the background of the same sync), then only 14 days.
                val bodyFirst = tokens.long("hc_body_backfill") == 0L
                // Regular hourly runs only refresh the last week; the first run backfills 90 days.
                val detail = hc.syncDetailed(if (firstRun) 90 else 7, if (bodyFirst) 365 else 14, onProgress)
                if (firstRun) tokens.put("hc_backfill", 1L)
                if (bodyFirst) tokens.put("hc_body_backfill", 1L)
                tokens.put(KEY_DETAIL, detail.parts.entries.joinToString(",") { "${it.key}:${it.value}" })
                // Remember every source seen in this sync for the source picker in the Health tab.
                val known = tokens.str("hc_origins").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet()
                known += hc.discoveredOrigins
                tokens.str("hc_source")?.trim()?.takeIf { it.isNotEmpty() && it != "all" }?.let { known += it }
                if (known.isNotEmpty()) tokens.put("hc_origins", known.sorted().joinToString(","))
                val partial = !granted.containsAll(HealthConnectSource.REQUIRED)
                tokens.put(KEY_STATE, if (partial) "partial" else "ok")
                tokens.put("err_hc", "")
                if (partial) ctx.getString(R.string.h2_sync_hc_partial, detail.days)
                else ctx.getString(R.string.data_sync_hc_ok, detail.days)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val m = ctx.getString(R.string.data_sync_hc_error, e.message?.take(90).orEmpty())
                tokens.put("err_hc", m)
                tokens.put(KEY_STATE, "error")
                m
            }
            // Optional write-back switches (best effort; permissions are checked inside the helpers).
            if (tokens.long("hc_auto_export_workouts") == 1L) runCatching { HcExport.pushWorkouts(ctx) }
            if (tokens.long("hc_export_body") == 1L) runCatching { HcBodyExport.push(ctx) }
        } else {
            // No usable permission: keep stored data and report the state for the UI.
            tokens.put(KEY_STATE, if (granted.isEmpty()) "none" else "partial")
            if (granted.isEmpty()) {
                tokens.put(KEY_DETAIL, "")
                tokens.put("err_hc", "")
            }
        }

        val now = System.currentTimeMillis()
        tokens.put("last_sync_ms", now)
        val msg = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now)) + " \u2014 " +
            (if (parts.isEmpty()) ctx.getString(R.string.data_sync_not_connected) else parts.joinToString(" | "))
        tokens.put("last_sync", msg)
        return msg
    }

    /** Parsed per-type status of the last sync (keys: sleep, steps, calories, heart, workouts, body, vitals). */
    fun detail(tokens: Tokens): Map<String, String> =
        tokens.str(KEY_DETAIL).orEmpty().split(',').mapNotNull { part ->
            val i = part.indexOf(':')
            if (i <= 0) null else part.substring(0, i) to part.substring(i + 1)
        }.toMap()

    /** Overall state of the last sync: "ok", "partial", "none", "error" or empty. */
    fun state(tokens: Tokens): String = tokens.str(KEY_STATE).orEmpty()

    fun schedule(ctx: Context) {
        // Health Connect is local, so hourly sync must also run offline, but only when the battery is not low.
        val req = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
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
