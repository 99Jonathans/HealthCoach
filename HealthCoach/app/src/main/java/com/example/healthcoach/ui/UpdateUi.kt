package com.example.healthcoach.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.BuildConfig
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.cancelUpdateDownload
import com.example.healthcoach.checkForUpdate
import com.example.healthcoach.data.AppUpdate
import com.example.healthcoach.data.UpdateInfo
import com.example.healthcoach.dismissUpdateBanner
import com.example.healthcoach.downloadUpdate
import com.example.healthcoach.installUpdate
import com.example.healthcoach.setUpdateWifiOnly
import com.example.healthcoach.skipUpdateVersion
import com.example.healthcoach.unskipUpdateVersion

/** Version name shown in update texts; a generic label when version.json has none (never the installed name). */
@Composable
private fun updateName(info: UpdateInfo): String =
    info.versionName.ifBlank { stringResource(R.string.fs_update_unknown_version) }

/** Settings card: check for a new build, read the release notes, download it and hand it to the system installer. */
@Composable
fun UpdateCard(vm: MainViewModel) {
    val u by vm.update.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    // Refreshed on resume so the permission hint disappears right after the user returns from settings.
    var canInstall by remember { mutableStateOf(AppUpdate.canInstall(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { canInstall = AppUpdate.canInstall(ctx) }
    val info = u.info
    AppCard(stringResource(R.string.set_update_title), Green) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.set_update_current, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                fontWeight = FontWeight.SemiBold, fontSize = 14.sp
            )
            Text(stringResource(R.string.set_update_note), color = Muted, fontSize = 12.sp)
            if (info != null) {
                Text(
                    stringResource(R.string.set_update_available, updateName(info), info.versionCode),
                    color = Green, fontSize = 13.sp
                )
                if (info.apkSize > 0) {
                    Text(
                        stringResource(R.string.backup2_update_size, AppUpdate.formatSize(info.apkSize)),
                        color = Muted, fontSize = 12.sp
                    )
                }
                if (info.releaseNotes.isNotBlank()) {
                    Text(stringResource(R.string.backup2_update_whats_new), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(info.releaseNotes, color = Muted, fontSize = 12.sp)
                }
                if (u.skipped) {
                    Text(stringResource(R.string.backup2_update_skipped), color = Orange, fontSize = 12.sp)
                    TextButton(onClick = { vm.unskipUpdateVersion() }) {
                        Text(stringResource(R.string.fs_update_unskip), fontSize = 12.sp)
                    }
                }
                // Release-notes history of earlier versions (newest first, without the current update).
                val earlier = u.history.filter { it.versionCode != info.versionCode }.take(3)
                if (earlier.isNotEmpty()) {
                    Text(stringResource(R.string.fs_update_history_title), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    earlier.forEach { h ->
                        val name = h.versionName.ifBlank { stringResource(R.string.fs_update_unknown_version) }
                        Text(
                            stringResource(R.string.fs_update_history_entry, name, h.versionCode),
                            color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                        )
                        if (h.notes.isNotBlank()) {
                            Text(h.notes, color = Muted, fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (!u.wifiOnly && info.apkSize > 0) {
                    Text(
                        stringResource(R.string.backup2_update_mobile_warning, AppUpdate.formatSize(info.apkSize)),
                        color = Orange, fontSize = 11.sp
                    )
                }
            }
            u.error?.let { Text(it, color = Warn, fontSize = 12.sp) }
            when {
                u.downloading -> {
                    LinearProgressIndicator(
                        progress = { (u.progressPct ?: 0) / 100f },
                        modifier = Modifier.fillMaxWidth().height(6.dp)
                    )
                    if (u.progressTotal > 0) {
                        Text(
                            stringResource(
                                R.string.backup2_update_progress, u.progressPct ?: 0,
                                AppUpdate.formatSize(u.progressRead), AppUpdate.formatSize(u.progressTotal)
                            ),
                            color = Muted, fontSize = 12.sp
                        )
                    } else {
                        Text(stringResource(R.string.set_update_downloading, u.progressPct ?: 0), color = Muted, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { vm.cancelUpdateDownload() }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.backup2_update_cancel))
                    }
                }
                info != null && u.readyFile != null -> {
                    if (!canInstall) Text(stringResource(R.string.set_update_allow_install), color = Orange, fontSize = 12.sp)
                    Button(onClick = { vm.installUpdate() }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.set_update_install))
                    }
                }
                info != null -> {
                    Button(onClick = { vm.downloadUpdate() }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.set_update_now))
                    }
                }
                else -> {
                    if (u.checked && u.error == null) {
                        Text(stringResource(R.string.set_update_up_to_date), color = Green, fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = { vm.checkForUpdate(manual = true) },
                        modifier = Modifier.fillMaxWidth(), enabled = !u.checking
                    ) {
                        Text(stringResource(if (u.checking) R.string.set_update_checking else R.string.set_update_check))
                    }
                }
            }
            if (info != null && !u.downloading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { vm.checkForUpdate(manual = true) }, enabled = !u.checking) {
                        Text(stringResource(if (u.checking) R.string.set_update_checking else R.string.set_update_check), fontSize = 12.sp)
                    }
                    if (!u.skipped) {
                        TextButton(onClick = { vm.skipUpdateVersion() }) {
                            Text(stringResource(R.string.backup2_update_skip), fontSize = 12.sp)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.backup2_update_wifi_only), Modifier.weight(1f), fontSize = 12.sp)
                Switch(checked = u.wifiOnly, onCheckedChange = { vm.setUpdateWifiOnly(it) })
            }
            if (u.lastCheckedMs > 0L) {
                Text(
                    stringResource(R.string.backup2_update_last_check, formatLocalDateTime(u.lastCheckedMs)),
                    color = Muted, fontSize = 11.sp
                )
            }
        }
    }
}

/** Compact Today banner shown when the silent check found a newer build. Can be hidden or skipped. */
@Composable
fun UpdateBanner(vm: MainViewModel) {
    val u by vm.update.collectAsStateWithLifecycle()
    val info = u.info ?: return
    if (u.bannerHidden) return
    AppCard(stringResource(R.string.dash_update_title), Green, enterIndex = 0) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.dash_update_text, updateName(info), info.versionCode), fontSize = 13.sp)
                    if (info.apkSize > 0) {
                        Text(
                            stringResource(R.string.backup2_update_size, AppUpdate.formatSize(info.apkSize)),
                            color = Muted, fontSize = 11.sp
                        )
                    }
                }
                IconButton(onClick = { vm.dismissUpdateBanner() }) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.backup2_update_hide), tint = Muted)
                }
            }
            if (info.releaseNotes.isNotBlank()) {
                Text(info.releaseNotes, color = Muted, fontSize = 11.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            u.error?.let { Text(it, color = Warn, fontSize = 12.sp) }
            when {
                u.downloading -> {
                    LinearProgressIndicator(
                        progress = { (u.progressPct ?: 0) / 100f },
                        modifier = Modifier.fillMaxWidth().height(6.dp)
                    )
                    if (u.progressTotal > 0) {
                        Text(
                            stringResource(
                                R.string.backup2_update_progress, u.progressPct ?: 0,
                                AppUpdate.formatSize(u.progressRead), AppUpdate.formatSize(u.progressTotal)
                            ),
                            color = Muted, fontSize = 12.sp
                        )
                    } else {
                        Text(stringResource(R.string.set_update_downloading, u.progressPct ?: 0), color = Muted, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { vm.cancelUpdateDownload() }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.backup2_update_cancel))
                    }
                }
                u.readyFile != null -> {
                    Button(onClick = { vm.installUpdate() }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.set_update_install))
                    }
                }
                else -> {
                    if (!u.wifiOnly && info.apkSize > 0) {
                        Text(
                            stringResource(R.string.backup2_update_mobile_warning, AppUpdate.formatSize(info.apkSize)),
                            color = Orange, fontSize = 11.sp
                        )
                    }
                    Button(onClick = { vm.downloadUpdate() }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.dash_update_button))
                    }
                    TextButton(onClick = { vm.skipUpdateVersion() }, Modifier.align(Alignment.CenterHorizontally)) {
                        Text(stringResource(R.string.backup2_update_skip), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
