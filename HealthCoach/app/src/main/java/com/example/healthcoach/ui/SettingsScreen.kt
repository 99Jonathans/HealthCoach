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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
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
        item { Text("Data sources", fontSize = 24.sp, fontWeight = FontWeight.Bold) }
        item {
            if (!batteryOk) {
                Card(
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Warn.copy(alpha = 0.14f))
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("\u26A0 Background sync is at risk", color = Warn, fontWeight = FontWeight.SemiBold)
                        Text(
                            "HyperOS (Xiaomi / Poco) aggressively kills background apps. Without an exemption the hourly sync will silently stop.",
                            fontSize = 13.sp
                        )
                        Button(
                            onClick = { requestIgnoreBatteryOptimization(ctx) }, Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Warn, contentColor = Color.Black)
                        ) { Text("Disable Battery Optimization for Background Sync") }
                        TextButton(onClick = { openAppSettings(ctx) }, contentPadding = PaddingValues(0.dp)) {
                            Text("Also enable Autostart: open app settings", fontSize = 12.sp)
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("\u2713 Battery optimization disabled", color = Green, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { openAppSettings(ctx) }) { Text("Autostart settings", fontSize = 12.sp) }
                }
            }
        }
        item {
            SourceRow(
                label = "Health Connect (Pixel Watch 2 + scale)",
                ok = c.hc,
                note = if (!c.hcAvailable) "Health Connect unavailable \u2014 install/update it from Play Store" else
                    "Sleep, steps, calories, heart rate, workouts, weight, body fat" +
                        (if (c.hc && (!c.hcExercise || !c.hcBody)) " \u00B7 some permissions missing (tap Re-check)" else "") +
                        (if (c.hc && !c.hcBg) " \u00B7 background access not granted" else ""),
                error = c.error,
                action = if (c.hc) "Re-check" else "Grant",
                enabled = c.hcAvailable
            ) { permLauncher.launch(HealthConnectSource.CORE) }
        }
        if (c.hc && !c.hcBg) item {
            SourceRow("Background sync for Health Connect", false, "Lets hourly sync read data while app is closed", null, "Allow") {
                permLauncher.launch(HealthConnectSource.BACKGROUND)
            }
        }
        item { ExportCard() }
        item { ReminderCard() }
        item { BackupCard(vm) }
        item {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Surf)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Workouts (LiftOff CSV)", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Export your workouts from LiftOff as CSV, then import the file here. Columns (date, name, duration, description) are detected automatically; per-set exports are summed up. Re-importing is safe and shows added / updated / skipped counts.",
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
                    ) { Text("Import Workouts (CSV)") }
                }
            }
        }
        item { LiftOffCard() }
        item {
            Button(onClick = { vm.sync() }, Modifier.fillMaxWidth()) { Text("Sync now") }
            Spacer(Modifier.height(4.dp))
            Text(status, color = if (status.contains("\u2717") || status.contains("expired")) Warn else Muted, fontSize = 12.sp)
        }
        item {
            Text("About you (sent to the Coach with every message)", fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                draft, { draft = it }, Modifier.fillMaxWidth(), minLines = 3,
                placeholder = { Text("e.g. 31M, 182 cm, goal: lean bulk, lifts 4x/week (PPL), vegetarian, target 150 g protein") }
            )
            Spacer(Modifier.height(6.dp))
            Button(onClick = { vm.saveProfile(draft) }) { Text("Save profile") }
        }
        item { OutlinedButton(onClick = { vm.clearChat() }) { Text("Clear chat history") } }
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
                    hasError -> Text("\u26A0 $error", color = Warn, fontSize = 12.sp)
                    ok -> Text("\u2713 Connected \u00B7 $note", color = Green, fontSize = 12.sp)
                    else -> Text("\u26A0 Not connected \u00B7 $note", color = Warn, fontSize = 12.sp)
                }
            }
            Button(onClick = onClick, enabled = enabled) { Text(action) }
        }
    }
}
