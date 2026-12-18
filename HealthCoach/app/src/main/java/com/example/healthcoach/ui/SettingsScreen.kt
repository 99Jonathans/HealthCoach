package com.example.healthcoach.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.sync.HealthConnectSource

internal val Warn = Color(0xFFF87171)

internal fun batteryOptimizationIgnored(ctx: Context): Boolean =
    (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)

/** Shows the system "Allow app to always run in background?" dialog; falls back to the settings list. */
internal fun requestIgnoreBatteryOptimization(ctx: Context) {
    try {
        ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
    } catch (e: Exception) {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }
}

/** App info page: on HyperOS/MIUI this is where "Autostart" and "Battery saver > No restrictions" live. */
internal fun openAppSettings(ctx: Context) {
    runCatching {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
    }
}

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val c by vm.connections.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    var draft by remember(profile) { mutableStateOf(profile) }
    val permLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        vm.refreshConnections(); vm.sync()
    }
    val csvPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importWorkoutsCsv(uri)
    }

    val ctx = LocalContext.current
    var batteryOk by remember { mutableStateOf(batteryOptimizationIgnored(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { batteryOk = batteryOptimizationIgnored(ctx) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(stringResource(R.string.set_header), fontSize = 24.sp, fontWeight = FontWeight.Bold) }
        item {
            if (!batteryOk) {
                Card(
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Warn.copy(alpha = 0.14f))
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.set_bg_title), color = Warn, fontWeight = FontWeight.SemiBold)
                        Text(
                            stringResource(R.string.set_bg_text),
                            fontSize = 13.sp
                        )
                        Button(
                            onClick = { requestIgnoreBatteryOptimization(ctx) }, Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Warn, contentColor = Color.Black)
                        ) { Text(stringResource(R.string.set_bg_button)) }
                        TextButton(onClick = { openAppSettings(ctx) }, contentPadding = PaddingValues(0.dp)) {
                            Text(stringResource(R.string.set_autostart_link), fontSize = 12.sp)
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.set_bg_ok), color = Green, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { openAppSettings(ctx) }) { Text(stringResource(R.string.set_autostart_settings), fontSize = 12.sp) }
                }
            }
        }
        item {
            val hcNote = if (!c.hcAvailable) stringResource(R.string.set_hc_unavailable)
            else stringResource(R.string.set_hc_note) +
                (if (c.hc && (!c.hcExercise || !c.hcBody)) stringResource(R.string.set_hc_missing_perm) else "") +
                (if (c.hc && !c.hcBg) stringResource(R.string.set_hc_no_bg) else "")
            SourceRow(
                label = stringResource(R.string.set_hc_label),
                ok = c.hc,
                note = hcNote,
                error = c.error,
                action = stringResource(if (c.hc) R.string.set_recheck else R.string.set_grant),
                enabled = c.hcAvailable
            ) { permLauncher.launch(HealthConnectSource.CORE) }
        }
        if (c.hc && !c.hcBg) item {
            SourceRow(
                stringResource(R.string.set_hc_bg_label), false, stringResource(R.string.set_hc_bg_note),
                null, stringResource(R.string.set_allow)
            ) {
                permLauncher.launch(HealthConnectSource.BACKGROUND)
            }
        }
        item { ExportCard() }
        item { ReminderCard() }
        item { BackupCard(vm) }
        item {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Surf)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.set_csv_title), fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(R.string.set_csv_note),
                        color = Muted, fontSize = 12.sp
                    )
                    Button(
                        onClick = {
                            csvPicker.launch(
                                arrayOf(
                                    "text/csv", "text/comma-separated-values", "application/csv",
                                    "application/vnd.ms-excel", "text/plain", "application/octet-stream"
                                )
                            )
                        },
                        Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.set_csv_button)) }
                }
            }
        }
        item { LiftOffCard() }
        item {
            Button(onClick = { vm.sync() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.set_sync_now)) }
            Spacer(Modifier.height(4.dp))
            Text(status, color = if (status.contains("\u2717")) Warn else Muted, fontSize = 12.sp)
        }
        item {
            Text(stringResource(R.string.set_profile_title), fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                draft, { draft = it }, Modifier.fillMaxWidth(), minLines = 3,
                placeholder = { Text(stringResource(R.string.set_profile_placeholder)) }
            )
            Spacer(Modifier.height(6.dp))
            Button(onClick = { vm.saveProfile(draft) }) { Text(stringResource(R.string.set_save_profile)) }
        }
        item { OutlinedButton(onClick = { vm.clearChat() }) { Text(stringResource(R.string.set_clear_chat)) } }
    }
}

@Composable
private fun SourceRow(
    label: String, ok: Boolean, note: String, error: String?, action: String,
    enabled: Boolean = true, onClick: () -> Unit
) {
    val hasError = !error.isNullOrBlank()
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Surf)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, fontWeight = FontWeight.SemiBold)
                when {
                    hasError -> Text(stringResource(R.string.set_error, error.orEmpty()), color = Warn, fontSize = 12.sp)
                    ok -> Text(stringResource(R.string.set_connected, note), color = Green, fontSize = 12.sp)
                    else -> Text(stringResource(R.string.set_not_connected, note), color = Warn, fontSize = 12.sp)
                }
            }
            Button(onClick = onClick, enabled = enabled) { Text(action) }
        }
    }
}
