package com.example.healthcoach

import androidx.lifecycle.viewModelScope
import com.example.healthcoach.data.AppUpdate
import com.example.healthcoach.data.UpdateInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

/** State of the in-app update check and download (Settings card + Today banner). */
data class UpdateUi(
    val checking: Boolean = false,
    /** True after a successful check (so "up to date" is only shown then). */
    val checked: Boolean = false,
    /** Non-null when the release has a newer build than this app. */
    val info: UpdateInfo? = null,
    val downloading: Boolean = false,
    val progressPct: Int? = null,
    /** Downloaded APK waiting for the system installer. */
    val readyFile: File? = null,
    val error: String? = null
)

/** Silent update check at app start; runs at most once every 10 minutes per process. */
fun MainViewModel.autoCheckUpdate() {
    val now = System.currentTimeMillis()
    if (now - updateLastCheckMs < 10 * 60_000L) return
    updateLastCheckMs = now
    checkForUpdate(manual = false)
}

/** Reads version.json from the GitHub release and compares its versionCode with this build. */
fun MainViewModel.checkForUpdate(manual: Boolean = false) = viewModelScope.launch {
    if (update.value.checking || update.value.downloading) return@launch
    val prev = update.value
    update.value = prev.copy(checking = true, error = null)
    try {
        val info = AppUpdate.check(BuildConfig.VERSION_CODE)
        if (info == null) {
            // Current build installed: drop the old download so no stale APK stays on disk.
            AppUpdate.clearDownloaded(ctx)
            update.value = prev.copy(checking = false, checked = true, info = null, readyFile = null, progressPct = null, error = null)
        } else {
            val sameVersion = prev.info?.versionCode == info.versionCode
            val ready = prev.readyFile?.takeIf { sameVersion && it.isFile }
            update.value = prev.copy(
                checking = false, checked = true, info = info, readyFile = ready,
                progressPct = if (ready != null) 100 else prev.progressPct, error = null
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

/** Downloads the newer APK, then opens the system installer (or the "install unknown apps" screen once). */
fun MainViewModel.downloadUpdate() = viewModelScope.launch {
    val info = update.value.info ?: return@launch
    if (update.value.downloading) return@launch
    update.value = update.value.copy(downloading = true, progressPct = 0, error = null)
    try {
        val file = AppUpdate.download(AppUpdate.updateDir(ctx), info) { read, total ->
            val size = if (total > 0) total else info.apkSize
            val pct = if (size > 0) ((read * 100) / size).toInt().coerceIn(0, 100) else 0
            update.value = update.value.copy(progressPct = pct)
        }
        update.value = update.value.copy(downloading = false, progressPct = 100, readyFile = file, error = null)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        update.value = update.value.copy(
            downloading = false, progressPct = null,
            error = ctx.getString(R.string.set_update_download_failed)
        )
        return@launch
    }
    installUpdate()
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
