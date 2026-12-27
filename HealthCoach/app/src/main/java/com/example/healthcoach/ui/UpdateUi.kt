package com.example.healthcoach.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.BuildConfig
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.checkForUpdate
import com.example.healthcoach.data.AppUpdate
import com.example.healthcoach.data.UpdateInfo
import com.example.healthcoach.downloadUpdate
import com.example.healthcoach.installUpdate

/** Version name shown in update texts; falls back to this build's name when version.json has none. */
private fun updateName(info: UpdateInfo): String =
    info.versionName.ifBlank { BuildConfig.VERSION_NAME }

/** Settings card: check for a new build, download it and hand it to the system installer. */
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
            }
            u.error?.let { Text(it, color = Warn, fontSize = 12.sp) }
            when {
                u.downloading -> {
                    LinearProgressIndicator(
                        progress = { (u.progressPct ?: 0) / 100f },
                        modifier = Modifier.fillMaxWidth().height(6.dp)
                    )
                    Text(stringResource(R.string.set_update_downloading, u.progressPct ?: 0), color = Muted, fontSize = 12.sp)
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
                TextButton(onClick = { vm.checkForUpdate(manual = true) }, enabled = !u.checking) {
                    Text(stringResource(if (u.checking) R.string.set_update_checking else R.string.set_update_check), fontSize = 12.sp)
                }
            }
        }
    }
}

/** Compact Today banner shown when the silent start check found a newer build. */
@Composable
fun UpdateBanner(vm: MainViewModel) {
    val u by vm.update.collectAsStateWithLifecycle()
    val info = u.info ?: return
    AppCard(stringResource(R.string.dash_update_title), Green, enterIndex = 0) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.dash_update_text, updateName(info), info.versionCode), fontSize = 13.sp)
            u.error?.let { Text(it, color = Warn, fontSize = 12.sp) }
            if (u.downloading) {
                LinearProgressIndicator(
                    progress = { (u.progressPct ?: 0) / 100f },
                    modifier = Modifier.fillMaxWidth().height(6.dp)
                )
                Text(stringResource(R.string.set_update_downloading, u.progressPct ?: 0), color = Muted, fontSize = 12.sp)
            } else if (u.readyFile != null) {
                Button(onClick = { vm.installUpdate() }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.set_update_install))
                }
            } else {
                Button(onClick = { vm.downloadUpdate() }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.dash_update_button))
                }
            }
        }
    }
}
