package com.example.healthcoach

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.data.AppUpdate
import com.example.healthcoach.data.UpdateHistoryEntry
import com.example.healthcoach.data.UpdateInfo
import com.example.healthcoach.data.UpdateValidationException
import com.example.healthcoach.data.addUpdateHistory
import com.example.healthcoach.data.parseUpdateHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** State of the in-app update check and download (Settings card + Today banner). */
data class UpdateUi(
    val checking: Boolean = false,
    /** True after a successful check (so "up to date" is only shown then). */
    val checked: Boolean = false,
    /** Non-null when the release has a newer build than this app. */
    val info: UpdateInfo? = null,
    val downloading: Boolean = false,
    val progressPct: Int? = null,
    /** Bytes read so far and total size of the current download (for "12 MB of 112 MB"). */
    val progressRead: Long = 0L,
    val progressTotal: Long = 0L,
    /** Downloaded APK waiting for the system installer. */
    val readyFile: File? = null,
    val error: String? = null,
    /** The user skipped this exact version; the banner stays hidden until a newer build appears. */
    val skipped: Boolean = false,
    /** The user closed the Today banner for this version. */
    val bannerHidden: Boolean = false,
    /** Download only on WLAN (unmetered) networks. */
    val wifiOnly: Boolean = false,
    /** Time of the last finished update check (stored on the phone). */
    val lastCheckedMs: Long = 0L,
    /** Earlier releases with their release notes (newest first, at most five). */
    val history: List<UpdateHistoryEntry> = emptyList()
)

/** Active downloads per ViewModel so the user can cancel a running update download. */
private val updateDownloadJobs = ConcurrentHashMap<MainViewModel, Job>()

private const val TOKEN_SKIP = "update_skip_code"
private const val TOKEN_BANNER_HIDDEN = "update_banner_hidden_code"
private const val TOKEN_WIFI_ONLY = "update_wifi_only"
private const val TOKEN_LAST_CHECK = "update_last_check"
private const val TOKEN_HISTORY = "update_history"

private fun MainViewModel.refreshUpdateFlags() {
    val u = update.value
    val wifi = tokens.long(TOKEN_WIFI_ONLY) == 1L
    val last = tokens.long(TOKEN_LAST_CHECK)
    val history = parseUpdateHistory(tokens.str(TOKEN_HISTORY))
    if (u.wifiOnly != wifi || u.lastCheckedMs != last || u.history != history) {
        update.value = u.copy(wifiOnly = wifi, lastCheckedMs = last, history = history)
    }
}

private fun MainViewModel.applyVersionFlags(u: UpdateUi, info: UpdateInfo?): UpdateUi {
    val skip = tokens.long(TOKEN_SKIP)
    val hidden = tokens.long(TOKEN_BANNER_HIDDEN)
    val skipped = info != null && skip > 0L && info.versionCode.toLong() <= skip
    val bannerHidden = info != null && (hidden == info.versionCode.toLong() || skipped)
    return u.copy(skipped = skipped, bannerHidden = bannerHidden)
}

/** Silent update check at app start; runs at most once every 10 minutes per process. */
fun MainViewModel.autoCheckUpdate() {
    refreshUpdateFlags()
    val now = System.currentTimeMillis()
    if (now - updateLastCheckMs < 10 * 60_000L) return
    updateLastCheckMs = now
    checkForUpdate(manual = false)
}

/**
 * Checks again when the app comes back to the foreground (e.g. from the browser or another app).
 * Throttled to 10 minutes so quick app switches do not hammer GitHub.
 * Call this from MainActivity.onResume() / MainViewModel.onResumed().
 */
fun MainViewModel.checkUpdateOnResume() = autoCheckUpdate()

/** Reads version.json from the GitHub release and compares its versionCode with this build. */
fun MainViewModel.checkForUpdate(manual: Boolean = false) = viewModelScope.launch {
    if (update.value.checking || update.value.downloading) return@launch
    val prev = update.value.copy(wifiOnly = tokens.long(TOKEN_WIFI_ONLY) == 1L)
    update.value = prev.copy(checking = true, error = null)
    try {
        val info = withContext(Dispatchers.IO) { AppUpdate.check(BuildConfig.VERSION_CODE) }
        val now = System.currentTimeMillis()
        tokens.put(TOKEN_LAST_CHECK, now)
        if (info == null) {
            // Current build installed: drop the old download so no stale APK stays on disk.
            AppUpdate.clearDownloaded(ctx)
            update.value = applyVersionFlags(
                prev.copy(
                    checking = false, checked = true, info = null, readyFile = null, progressPct = null,
                    progressRead = 0L, progressTotal = 0L, error = null, lastCheckedMs = now
                ),
                null
            )
        } else {
            val sameVersion = prev.info?.versionCode == info.versionCode
            val candidate = prev.readyFile?.takeIf { sameVersion && it.isFile }
            val ready = if (candidate != null && withContext(Dispatchers.IO) { AppUpdate.matchesInfo(candidate, info) }) candidate else null
            // Keep a short release-notes history (version name, code and notes) for earlier versions.
            val historyRaw = addUpdateHistory(tokens.str(TOKEN_HISTORY), info)
            tokens.put(TOKEN_HISTORY, historyRaw)
            update.value = applyVersionFlags(
                prev.copy(
                    checking = false, checked = true, info = info, readyFile = ready,
                    progressPct = if (ready != null) 100 else prev.progressPct, error = null, lastCheckedMs = now,
                    history = parseUpdateHistory(historyRaw)
                ),
                info
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Silent start check stays quiet when offline or the release is not reachable yet.
        update.value = prev.copy(
            checking = false, checked = false,
            error = if (manual || prev.info != null) ctx.getString(R.string.set_update_check_failed) else null
        )
    }
}

/** True when the device is on an unmetered network (WLAN / Ethernet). */
private fun isOnWifi(ctx: Context): Boolean {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
    return try {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    } catch (e: Exception) {
        true
    }
}

/** Downloads the newer APK, then opens the system installer (or the "install unknown apps" screen once). */
fun MainViewModel.downloadUpdate() {
    val info = update.value.info ?: return
    if (update.value.downloading) return
    val wifiOnly = tokens.long(TOKEN_WIFI_ONLY) == 1L
    if (wifiOnly && !isOnWifi(ctx)) {
        update.value = update.value.copy(
            wifiOnly = true, error = ctx.getString(R.string.backup2_update_wifi_only_error)
        )
        return
    }
    update.value = update.value.copy(
        downloading = true, progressPct = 0, progressRead = 0L,
        progressTotal = if (info.apkSize > 0) info.apkSize else 0L, error = null, wifiOnly = wifiOnly
    )
    val job = viewModelScope.launch {
        try {
            val file = withContext(Dispatchers.IO) {
                AppUpdate.download(AppUpdate.updateDir(ctx), info) { read, total ->
                    val size = if (total > 0) total else info.apkSize
                    val pct = if (size > 0) ((read * 100) / size).toInt().coerceIn(0, 100) else 0
                    update.value = update.value.copy(
                        progressPct = pct, progressRead = read, progressTotal = if (size > 0) size else 0L
                    )
                }
            }
            withContext(Dispatchers.IO) { AppUpdate.validateDownloaded(ctx, file, info) }
            update.value = update.value.copy(
                downloading = false, progressPct = 100, progressRead = file.length(),
                progressTotal = if (info.apkSize > 0) info.apkSize else file.length(), readyFile = file, error = null
            )
        } catch (e: CancellationException) {
            update.value = update.value.copy(
                downloading = false, progressPct = null, progressRead = 0L, progressTotal = 0L
            )
            throw e
        } catch (e: UpdateValidationException) {
            update.value = update.value.copy(
                downloading = false, progressPct = null, progressRead = 0L, progressTotal = 0L,
                readyFile = null, error = ctx.getString(R.string.backup2_update_bad_apk)
            )
            return@launch
        } catch (e: Exception) {
            update.value = update.value.copy(
                downloading = false, progressPct = null, progressRead = 0L, progressTotal = 0L,
                error = ctx.getString(R.string.set_update_download_failed)
            )
            return@launch
        }
        installUpdate()
    }
    updateDownloadJobs[this] = job
    job.invokeOnCompletion { updateDownloadJobs.remove(this, job) }
}

/** Stops a running update download; the partial `.part` file is removed by [AppUpdate.download]. */
fun MainViewModel.cancelUpdateDownload() {
    updateDownloadJobs.remove(this)?.cancel()
    update.value = update.value.copy(downloading = false, progressPct = null, progressRead = 0L, progressTotal = 0L)
}

/** Remembers that the user does not want this version; it stays skipped until a newer build appears. */
fun MainViewModel.skipUpdateVersion() {
    val info = update.value.info ?: return
    tokens.put(TOKEN_SKIP, info.versionCode.toLong())
    tokens.put(TOKEN_BANNER_HIDDEN, info.versionCode.toLong())
    update.value = update.value.copy(skipped = true, bannerHidden = true, error = null)
}

/** Shows an update that the user skipped before again (Settings card and Today banner). */
fun MainViewModel.unskipUpdateVersion() {
    tokens.put(TOKEN_SKIP, 0L)
    tokens.put(TOKEN_BANNER_HIDDEN, 0L)
    update.value = update.value.copy(skipped = false, bannerHidden = false, error = null)
}

/** Hides the Today update banner for this version only (the Settings card still shows the update). */
fun MainViewModel.dismissUpdateBanner() {
    val info = update.value.info ?: return
    tokens.put(TOKEN_BANNER_HIDDEN, info.versionCode.toLong())
    update.value = update.value.copy(bannerHidden = true)
}

/** Switches "download only on WLAN" on or off. */
fun MainViewModel.setUpdateWifiOnly(on: Boolean) {
    tokens.put(TOKEN_WIFI_ONLY, if (on) 1L else 0L)
    update.value = update.value.copy(wifiOnly = on, error = null)
}

/** Starts the system installer, or the per-app "allow installs" screen when that permission is still off. */
fun MainViewModel.installUpdate() {
    val file = update.value.readyFile ?: return
    if (!file.isFile) {
        update.value = update.value.copy(readyFile = null, progressPct = null)
        return
    }
    if (!AppUpdate.canInstall(ctx)) {
        runCatching { ctx.startActivity(AppUpdate.unknownSourcesSettingsIntent(ctx)) }
        say(ctx.getString(R.string.set_update_allow_install))
        return
    }
    val started = runCatching { ctx.startActivity(AppUpdate.installIntent(ctx, file)) }.isSuccess
    if (!started) {
        update.value = update.value.copy(error = ctx.getString(R.string.set_update_install_failed))
    }
}
