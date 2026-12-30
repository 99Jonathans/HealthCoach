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
    /** Data groups that already received the 90-day / one-year backfill (comma separated). */
    const val KEY_TYPES = "hc_backfill_types"
    /** Body values (weight, fat) that already received the one-year backfill. */
    const val KEY_BODY_TYPES = "hc_body_types"
    /** Data source ("all" or package name) the last backfill ran for. */
    const val KEY_SOURCE = "hc_source_synced"
    /** 1 when Health Connect has at least one usable permission, 0 when not connected. */
    const val KEY_ENABLED = "hc_sync_enabled"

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
        var grantErr: String? = null
        val granted = runCatching { hc.granted() }.getOrElse { e ->
            val m = ctx.getString(R.string.data_sync_hc_error, e.message?.take(90).orEmpty())
            grantErr = m
            tokens.put("err_hc", m)
            tokens.put(KEY_STATE, "error")
            emptySet()
        }
        if (grantErr == null) {
            // Background sync only runs while Health Connect is connected; schedule/cancel accordingly.
            val connectedNow = granted.any { it in HealthConnectSource.CORE && it !in HealthConnectSource.HISTORY }
            tokens.put(KEY_ENABLED, if (connectedNow) 1L else 0L)
            runCatching { schedule(ctx) }
        }
        if (granted.any { it in HealthConnectSource.CORE && it !in HealthConnectSource.HISTORY }) {
            parts += try {
                // Backfill 90 days (and one year of body data) once per data group. Newly granted groups
                // (e.g. sleep added later) get a fresh backfill without blocking the other groups.
                val types = HealthConnectSource.typesOf(granted)
                val done = tokens.str(KEY_TYPES).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                val newTypes = types - done
                // Changing the source (watch/phone/all) invalidates older days, so they are backfilled again.
                val sourceNow = tokens.str("hc_source")?.trim()?.takeIf { it.isNotEmpty() } ?: "all"
                val sourceSynced = tokens.str(KEY_SOURCE)
                val sourceChanged = sourceSynced != null && sourceSynced != sourceNow
                val firstRun = done.isEmpty() || newTypes.isNotEmpty() || sourceChanged
                // Body has two permissions (weight, body fat); the second one gets its own one-year backfill.
                val bodyTypes = HealthConnectSource.bodyTypesOf(granted)
                val bodyDone = tokens.str(KEY_BODY_TYPES).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                val bodyNew = bodyTypes - bodyDone
                val bodyFirst = "body" in newTypes || (done.isEmpty() && "body" in types) || bodyNew.isNotEmpty() || sourceChanged
                val detail = hc.syncDetailed(if (firstRun) 90 else 7, if (bodyFirst) 365 else 14, onProgress)
                if (types.isNotEmpty()) tokens.put(KEY_TYPES, (done + types).sorted().joinToString(","))
                if (bodyTypes.isNotEmpty()) tokens.put(KEY_BODY_TYPES, (bodyDone + bodyTypes).sorted().joinToString(","))
                tokens.put(KEY_SOURCE, sourceNow)
                if (done.isEmpty()) tokens.put("hc_backfill", 1L)
                if (bodyFirst) tokens.put("hc_body_backfill", 1L)
                tokens.put(KEY_DETAIL, detail.parts.entries.joinToString(",") { "${it.key}:${it.value}" })
                // Remember every source seen in this sync for the source picker in the Health tab.
                val known = tokens.str("hc_origins").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet()
                known += hc.discoveredOrigins
                tokens.str("hc_source")?.trim()?.takeIf { it.isNotEmpty() && it != "all" }?.let { known += it }
                if (known.isNotEmpty()) tokens.put("hc_origins", known.sorted().joinToString(","))
                val failed = detail.parts.filterValues { it == "error" }.keys.toList()
                val partial = !granted.containsAll(HealthConnectSource.REQUIRED) || failed.isNotEmpty()
                tokens.put(KEY_STATE, if (partial) "partial" else "ok")
                if (failed.isNotEmpty()) {
                    // A failed data type must never look like a clean sync.
                    val labels = failed.map { key -> ctx.getString(syncPartLabel(key)) }
                    val m = ctx.getString(R.string.r2h_sync_partial_error, labels.joinToString(", "))
                    tokens.put("err_hc", m)
                    ctx.getString(R.string.data_sync_finished_errors, m)
                } else {
                    tokens.put("err_hc", "")
                    if (partial) ctx.getString(R.string.h2_sync_hc_partial, detail.days)
                    else ctx.getString(R.string.data_sync_hc_ok, detail.days)
                }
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
            // A provider error must stay visible instead of being overwritten with "none".
            grantErr?.let { err ->
                tokens.put("last_sync", err)
                return err
            }
            // No usable permission: keep stored data, do not update last_sync_ms (retry on next resume).
            tokens.put(KEY_STATE, if (granted.isEmpty()) "none" else "partial")
            if (granted.isEmpty()) {
                tokens.put(KEY_DETAIL, "")
                tokens.put("err_hc", "")
            }
            val msg = ctx.getString(R.string.data_sync_not_connected)
            tokens.put("last_sync", msg)
            return msg
        }

        val now = System.currentTimeMillis()
        tokens.put("last_sync_ms", now)
        val msg = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now)) + " \u2014 " +
            (if (parts.isEmpty()) ctx.getString(R.string.data_sync_not_connected) else parts.joinToString(" | "))
        tokens.put("last_sync", msg)
        return msg
    }

    /** Localized label for a per-type sync key (sleep, steps, calories, heart, workouts, body, vitals). */
    fun syncPartLabel(key: String): Int = when (key) {
        "sleep" -> R.string.h2_sync_sleep
        "steps" -> R.string.h2_sync_steps
        "calories" -> R.string.h2_sync_calories
        "heart" -> R.string.h2_sync_heart
        "workouts" -> R.string.h2_sync_workouts
        "body" -> R.string.h2_sync_body
        "vitals" -> R.string.h2_sync_vitals
        else -> R.string.r2h_sync_other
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
        val wm = runCatching { WorkManager.getInstance(ctx) }.getOrNull() ?: return
        val t = Tokens(ctx)
        // Without granted Health Connect permissions the periodic worker is cancelled: no hourly wakeups.
        val enabled = if (t.has(KEY_ENABLED)) t.long(KEY_ENABLED) == 1L else t.long("last_sync_ms") > 0L
        if (!enabled) {
            runCatching { wm.cancelUniqueWork("auto_sync") }
            return
        }
        // Health Connect is local, so the sync also runs offline; every 2 hours keeps battery use low.
        val req = PeriodicWorkRequestBuilder<SyncWorker>(2, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
            .build()
        wm.enqueueUniquePeriodicWork("auto_sync", ExistingPeriodicWorkPolicy.UPDATE, req)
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
