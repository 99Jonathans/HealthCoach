package com.example.healthcoach.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.BuildConfig
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import android.app.AlarmManager
import com.example.healthcoach.data.AiConfig
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.sync.HealthConnectSource
import com.example.healthcoach.widget.HealthWidgetReceiver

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
    val foodCsvPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFoodCsv(uri)
    }

    val ctx = LocalContext.current
    var batteryOk by remember { mutableStateOf(batteryOptimizationIgnored(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { batteryOk = batteryOptimizationIgnored(ctx) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { AppearanceCard(vm) }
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
        item { WebLookupCard() }
        item { CachedProductsCard() }
        item { GoalsCard(vm) }
        item { MinimumDaySettingsCard(vm) }
        item { AutopilotCard(vm) }
        item { CoachMemoryCard(vm) }
        item { FoodShortcutsCard(vm) }
        item { AiActionsCard(vm) }
        item { ReminderCard(vm) }
        item { BackupCard(vm) }
        item { WipeCard(vm) }
        item { AiSettingsCard(vm) }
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
                    Text(
                        stringResource(R.string.set_food_csv_note),
                        color = Muted, fontSize = 12.sp
                    )
                    OutlinedButton(
                        onClick = {
                            foodCsvPicker.launch(
                                arrayOf(
                                    "text/csv", "text/comma-separated-values", "application/csv",
                                    "application/vnd.ms-excel", "text/plain", "application/octet-stream"
                                )
                            )
                        },
                        Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.set_food_csv_button)) }
                }
            }
        }
        item { LiftOffCard() }
        item {
            Button(onClick = { vm.sync() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.set_sync_now)) }
            Spacer(Modifier.height(4.dp))
            Text(status, color = if (status.contains("\u2717")) Warn else Muted, fontSize = 12.sp)
        }
        item { DiagnosticsCard(vm) }
        item {
            Text(stringResource(R.string.set_profile_title), fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                draft, { draft = it }, Modifier.fillMaxWidth(), minLines = 3,
                placeholder = { Text(stringResource(R.string.set_profile_placeholder)) }
            )
            Spacer(Modifier.height(6.dp))
            Button(onClick = { vm.saveProfile(draft) }) { Text(stringResource(R.string.set_save_profile)) }
        }
        item { ClearChatCard(vm) }
        item { HelpAboutCard(vm) }
        item { PrivacyCard() }
    }
}

/** Theme selector: System follows the phone, Light and Dark override it for the whole app. */
@Composable
private fun AppearanceCard(vm: MainViewModel) {
    val mode by vm.themeMode.collectAsStateWithLifecycle()
    val options = listOf(
        "system" to R.string.set_theme_system,
        "light" to R.string.set_theme_light,
        "dark" to R.string.set_theme_dark
    )
    AppCard(stringResource(R.string.set_appearance_title), Gold) {
        Text(stringResource(R.string.set_appearance_note), color = Muted, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, label) ->
                FilterChip(
                    selected = mode == value,
                    onClick = { vm.saveThemeMode(value) },
                    label = { Text(stringResource(label), maxLines = 1, fontSize = 13.sp) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** Clear chat history with a confirmation dialog (it also removes chat photos). */
@Composable
private fun ClearChatCard(vm: MainViewModel) {
    var confirm by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { confirm = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.set_clear_chat)) }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.set_clear_chat_confirm_title)) },
            text = { Text(stringResource(R.string.set_clear_chat_confirm_note)) },
            confirmButton = {
                TextButton(onClick = { vm.clearChat(); confirm = false }) {
                    Text(stringResource(R.string.set_clear_chat_yes), color = Warn)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}

/** Concise in-app privacy summary (the full notes are in PRIVACY.md). */
@Composable
private fun PrivacyCard() {
    var open by remember { mutableStateOf(false) }
    AppCard(stringResource(R.string.set_privacy_title), Blue) {
        Text(stringResource(R.string.set_privacy_note), color = Muted, fontSize = 12.sp)
        OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.set_privacy_open))
        }
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.set_privacy_title)) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        R.string.set_privacy_p1, R.string.set_privacy_p2, R.string.set_privacy_p3,
                        R.string.set_privacy_p4, R.string.set_privacy_p5, R.string.set_privacy_p6
                    ).forEach { line -> Text(stringResource(line), fontSize = 13.sp) }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.common_ok)) } }
        )
    }
}

/** Read-only diagnostics: connection states, last sync, AI key presence (never the key), widget/tile, watched folder. */
@Composable
private fun DiagnosticsCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val c by vm.connections.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    var refresh by remember { mutableStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val tokens = remember { Tokens(ctx) }
    val widgetPlaced = remember(refresh) {
        runCatching {
            AppWidgetManager.getInstance(ctx)
                .getAppWidgetIds(ComponentName(ctx, HealthWidgetReceiver::class.java)).isNotEmpty()
        }.getOrDefault(false)
    }
    val folder = remember(refresh) { tokens.str("watch_folder")?.takeIf { it.isNotBlank() } }
    val folderLast = remember(refresh) { tokens.str("wf_last")?.takeIf { it.isNotBlank() } }
    val syncError = remember(refresh) { tokens.str("err_hc")?.takeIf { it.isNotBlank() } }
    val notificationsOn = Build.VERSION.SDK_INT < 33 || runCatching {
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)
    val aiReady = AiConfig.read(ctx).hasKey
    val fallbackPrefs = remember(refresh) {
        runCatching {
            val dir = ctx.applicationInfo.dataDir + "/shared_prefs"
            java.io.File(dir, "secure_prefs_fallback.xml").exists() && !java.io.File(dir, "secure_prefs.xml").exists()
        }.getOrDefault(false)
    }
    val exactOk = remember(refresh) {
        if (Build.VERSION.SDK_INT < 31) true else runCatching {
            (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        }.getOrDefault(false)
    }
    val hcLine = when {
        !c.hcAvailable -> stringResource(R.string.set_diag_hc_unavailable)
        c.hc -> stringResource(R.string.set_diag_hc_connected)
        else -> stringResource(R.string.set_diag_hc_disconnected)
    }

    AppCard(stringResource(R.string.set_diag_title), Muted) {
        Text(hcLine, fontSize = 12.sp)
        Text(stringResource(R.string.set_diag_last_sync, status), fontSize = 12.sp, color = if (status.contains("\u2717")) Warn else Muted)
        if (syncError != null) Text(stringResource(R.string.set_diag_last_sync_error, syncError), fontSize = 12.sp, color = Warn)
        Text(stringResource(if (aiReady) R.string.set_diag_ai_yes else R.string.set_diag_ai_no), fontSize = 12.sp)
        Text(stringResource(if (widgetPlaced) R.string.set_diag_widget_placed else R.string.set_diag_widget_not_placed), fontSize = 12.sp)
        Text(stringResource(R.string.set_diag_tile), fontSize = 12.sp)
        Text(stringResource(if (notificationsOn) R.string.set_diag_notifications_on else R.string.set_diag_notifications_off), fontSize = 12.sp)
        Text(stringResource(if (folder != null) R.string.set_diag_folder_set else R.string.set_diag_folder_not_set), fontSize = 12.sp)
        if (folder != null && folderLast != null) Text(stringResource(R.string.set_diag_folder_last, folderLast), fontSize = 11.sp, color = Muted)
        Text(stringResource(R.string.set_diag_db, AppDb.VERSION), fontSize = 12.sp)
        Text(
            stringResource(if (fallbackPrefs) R.string.set_diag_prefs_fallback else R.string.set_diag_prefs_encrypted),
            fontSize = 12.sp, color = if (fallbackPrefs) Warn else Muted
        )
        Text(
            stringResource(if (exactOk) R.string.set_diag_exact_ok else R.string.set_diag_exact_off),
            fontSize = 12.sp, color = if (exactOk) Muted else Warn
        )
        if (!exactOk && Build.VERSION.SDK_INT >= 31) {
            TextButton(
                onClick = {
                    runCatching {
                        ctx.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))
                        )
                    }
                }, contentPadding = PaddingValues(0.dp)
            ) { Text(stringResource(R.string.set_diag_exact_fix), fontSize = 12.sp) }
        }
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
