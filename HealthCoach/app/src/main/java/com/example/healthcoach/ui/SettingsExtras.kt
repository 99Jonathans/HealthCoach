package com.example.healthcoach.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.data.HcExport
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.WatchFolder
import com.example.healthcoach.notify.Reminders
import com.example.healthcoach.notify.intOr

@Composable
private fun SwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(sub, color = Muted, fontSize = 12.sp)
        }
        Switch(checked, onChange)
    }
}

/** Short display name of a SAF tree folder, e.g. "primary:Download/LiftOff" -> "Download/LiftOff". */
private fun treeDisplayName(uriString: String): String {
    val seg = Uri.parse(uriString).lastPathSegment ?: return uriString
    val decoded = runCatching { java.net.URLDecoder.decode(seg, "UTF-8") }.getOrDefault(seg)
    return decoded.substringAfterLast(':').ifBlank { decoded }.substringAfterLast('/').ifBlank { decoded }
}

/** LiftOff has no public API and no Health Connect support: offer share target, watched folder and CSV import. */
@Composable
fun LiftOffCard() {
    val ctx = LocalContext.current
    val t = remember { Tokens(ctx) }
    var folder by remember { mutableStateOf(t.str("watch_folder")?.takeIf { it.isNotBlank() }) }
    var last by remember { mutableStateOf(t.str("wf_last")) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val old = t.str("watch_folder")
            if (!old.isNullOrBlank() && old != uri.toString()) {
                // Do not keep access to the old folder when the user picks a new one.
                runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            t.put("watch_folder", uri.toString())
            folder = uri.toString()
            WatchFolder.schedule(ctx)
            last = ctx.getString(R.string.set_folder_watching)
        }
    }
    AppCard(stringResource(R.string.set_liftoff_title), Orange) {
        Text(
            stringResource(R.string.set_liftoff_note),
            color = Muted, fontSize = 12.sp
        )
        if (folder == null) {
            Button(onClick = { picker.launch(null) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.set_choose_folder)) }
        } else {
            Text(stringResource(R.string.set_folder_current, treeDisplayName(folder.orEmpty())), color = Green, fontSize = 12.sp)
            last?.takeIf { it.isNotBlank() }?.let { Text(it, color = Muted, fontSize = 11.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picker.launch(null) }) { Text(stringResource(R.string.set_change_folder)) }
                TextButton(onClick = {
                    folder?.let { f ->
                        runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(f), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    }
                    WatchFolder.cancel(ctx); t.put("watch_folder", ""); folder = null; last = null
                }) { Text(stringResource(R.string.set_stop_watching)) }
            }
        }
    }
}

/** Settings switch: write food + water to Health Connect. Asks for the write permissions when enabled. */
@Composable
fun ExportCard() {
    val ctx = LocalContext.current
    val t = remember { Tokens(ctx) }
    var on by remember { mutableStateOf(t.long("hc_export") == 1L) }
    val perm = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        if (!granted.containsAll(HcExport.WRITE)) { on = false; t.put("hc_export", 0L) }
    }
    AppCard(stringResource(R.string.set_hc_export_title), Blue) {
        SwitchRow(
            stringResource(R.string.set_hc_export_switch),
            stringResource(R.string.set_hc_export_note), on
        ) { v ->
            on = v; t.put("hc_export", if (v) 1L else 0L)
            if (v) perm.launch(HcExport.WRITE)
        }
    }
}

private fun fmt(m: Int) = "%02d:%02d".format(m / 60, m % 60)

@Composable
private fun TimeRow(label: String, minutes: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        TextButton(onClick = onClick) { Text(fmt(minutes)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(initial: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val st = rememberTimePickerState(initial / 60, initial % 60, is24Hour = true)
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = CardShape, color = Surf2) {
            Column(
                Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                TimePicker(state = st)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                    TextButton(onClick = { onPick(st.hour * 60 + st.minute); onDismiss() }) { Text(stringResource(R.string.common_ok)) }
                }
            }
        }
    }
}

/** Opens the system screen where the user allows exact alarms ("Alarms & reminders") for this app. */
private fun openExactAlarmSettings(ctx: android.content.Context) {
    val pkg = android.net.Uri.parse("package:${ctx.packageName}")
    val details = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val intent = if (Build.VERSION.SDK_INT >= 31)
        Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    else details
    runCatching { ctx.startActivity(intent) }.onFailure { runCatching { ctx.startActivity(details) } }
}

/** Meal, water, evening, planned-meal and training reminders with exact alarms. Times, intervals and weekdays are customisable. */
@Composable
fun ReminderCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val t = remember { Tokens(ctx) }
    // Reload after a backup restore changed the reminder settings.
    val epoch by vm.dataEpoch.collectAsStateWithLifecycle()
    var meals by remember(epoch) { mutableStateOf(t.long("rem_meals") == 1L) }
    var water by remember(epoch) { mutableStateOf(t.long("rem_water") == 1L) }
    var m1 by remember(epoch) { mutableStateOf(t.intOr("rem_m1", 720)) }
    var m2 by remember(epoch) { mutableStateOf(t.intOr("rem_m2", 1080)) }
    var ws by remember(epoch) { mutableStateOf(t.intOr("rem_ws", 540)) }
    var we by remember(epoch) { mutableStateOf(t.intOr("rem_we", 1260)) }
    var wi by remember(epoch) { mutableStateOf(t.intOr("rem_wi", 2)) }
    var evening by remember(epoch) { mutableStateOf(t.long("rem_evening") == 1L) }
    var et by remember(epoch) { mutableStateOf(t.intOr("rem_et", 1230)) }
    var planned by remember(epoch) { mutableStateOf(t.long("rem_planned") == 1L) }
    var pt by remember(epoch) { mutableStateOf(t.intOr("rem_pt", 1020)) }
    var workout by remember(epoch) { mutableStateOf(t.long("rem_workout") == 1L) }
    var wt by remember(epoch) { mutableStateOf(t.intOr("rem_wt", 1020)) }
    var wd by remember(epoch) { mutableStateOf(if (!t.has("rem_wd")) 0x1F else t.long("rem_wd").toInt()) }
    val dayNames = remember { java.text.DateFormatSymbols.getInstance().shortWeekdays }
    var picking by remember { mutableStateOf<String?>(null) }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    var exactOk by remember { mutableStateOf(Reminders.canExact(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { exactOk = Reminders.canExact(ctx) }
    val anyReminder = meals || water || evening || planned || workout

    AppCard(stringResource(R.string.set_reminders_title), Orange) {
        if (anyReminder && !exactOk) {
            Card(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Orange.copy(alpha = 0.14f))
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.set_exact_title), color = Orange, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(stringResource(R.string.set_exact_note), color = Muted, fontSize = 12.sp)
                    TextButton(onClick = { openExactAlarmSettings(ctx) }, contentPadding = PaddingValues(0.dp)) {
                        Text(stringResource(R.string.set_exact_button), fontSize = 12.sp)
                    }
                }
            }
        }
        SwitchRow(stringResource(R.string.set_meal_reminders), stringResource(R.string.set_meal_reminders_note), meals) {
            meals = it; t.put("rem_meals", if (it) 1L else 0L); if (it) askNotifications(); Reminders.reschedule(ctx)
        }
        if (meals) {
            TimeRow(stringResource(R.string.set_reminder_1), m1) { picking = "rem_m1" }
            TimeRow(stringResource(R.string.set_reminder_2), m2) { picking = "rem_m2" }
        }
        HorizontalDivider()
        SwitchRow(stringResource(R.string.set_water_reminders), stringResource(R.string.set_water_reminders_note), water) {
            water = it; t.put("rem_water", if (it) 1L else 0L); if (it) askNotifications(); Reminders.reschedule(ctx)
        }
        if (water) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.set_every), Modifier.padding(end = 4.dp), fontSize = 14.sp)
                listOf(1, 2, 3).forEach { h ->
                    FilterChip(selected = wi == h, onClick = { wi = h; t.put("rem_wi", h.toLong()); Reminders.reschedule(ctx) }, label = { Text(stringResource(R.string.set_hours, h)) })
                }
            }
            TimeRow(stringResource(R.string.set_from), ws) { picking = "rem_ws" }
            TimeRow(stringResource(R.string.set_until), we) { picking = "rem_we" }
        }
        HorizontalDivider()
        SwitchRow(stringResource(R.string.set_evening_reminders), stringResource(R.string.set_evening_reminders_note), evening) {
            evening = it; t.put("rem_evening", if (it) 1L else 0L); if (it) askNotifications(); Reminders.reschedule(ctx)
        }
        if (evening) TimeRow(stringResource(R.string.set_evening_time), et) { picking = "rem_et" }
        HorizontalDivider()
        SwitchRow(stringResource(R.string.set_planned_reminders), stringResource(R.string.set_planned_reminders_note), planned) {
            planned = it; t.put("rem_planned", if (it) 1L else 0L); if (it) askNotifications(); Reminders.reschedule(ctx)
        }
        if (planned) TimeRow(stringResource(R.string.set_planned_time), pt) { picking = "rem_pt" }
        HorizontalDivider()
        SwitchRow(stringResource(R.string.set_workout_reminders), stringResource(R.string.set_workout_reminders_note), workout) {
            workout = it; t.put("rem_workout", if (it) 1L else 0L); if (it) askNotifications(); Reminders.reschedule(ctx)
        }
        if (workout) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Monday = bit 0 .. Sunday = bit 6; Calendar short weekdays are Sunday = 1, Monday = 2 ...
                for (i in 0..6) {
                    val calDay = if (i == 6) 1 else i + 2
                    FilterChip(
                        selected = (wd and (1 shl i)) != 0,
                        onClick = {
                            wd = wd xor (1 shl i); t.put("rem_wd", wd.toLong()); Reminders.reschedule(ctx)
                        },
                        label = { Text(dayNames[calDay], fontSize = 11.sp) }
                    )
                }
            }
            TimeRow(stringResource(R.string.set_workout_time), wt) { picking = "rem_wt" }
        }
    }
    picking?.let { key ->
        TimeDialog(
            initial = when (key) {
                "rem_m1" -> m1; "rem_m2" -> m2; "rem_ws" -> ws; "rem_et" -> et
                "rem_pt" -> pt; "rem_wt" -> wt; else -> we
            },
            onDismiss = { picking = null }
        ) { v ->
            t.put(key, v.toLong())
            when (key) {
                "rem_m1" -> m1 = v; "rem_m2" -> m2 = v; "rem_ws" -> ws = v; "rem_et" -> et = v
                "rem_pt" -> pt = v; "rem_wt" -> wt = v; else -> we = v
            }
            Reminders.reschedule(ctx)
        }
    }
}
