package com.example.healthcoach.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.clearAiActionLog
import com.example.healthcoach.undoLastAiAction
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.CachedProduct
import com.example.healthcoach.data.HcExport
import com.example.healthcoach.data.LiftOffExport
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.WatchFolder
import com.example.healthcoach.notify.ReminderControls
import com.example.healthcoach.notify.Reminders
import com.example.healthcoach.notify.intOr
import com.example.healthcoach.sync.HealthConnectSource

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

/**
 * LiftOff has no public API and no Health Connect support. File bridge in both directions:
 *  - LiftOff -> Health Coach: share target, CSV/JSON/TXT import and watched folder.
 *  - Health Coach -> LiftOff: Strong/Hevy CSV (manual save/share) plus an automatic Strong CSV in
 *    Download/HealthCoach/liftoff-import.csv after every workout change.
 */
@Composable
fun LiftOffCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val t = remember { Tokens(ctx) }
    // Reload token values after a backup restore or wipe.
    val epoch by vm.dataEpoch.collectAsStateWithLifecycle()
    val workouts by vm.allWorkouts.collectAsStateWithLifecycle()
    val allSets by vm.workoutSets.collectAsStateWithLifecycle()
    val setsByWorkout = remember(allSets) { allSets.groupBy { it.workoutId } }
    val scope = rememberCoroutineScope()
    var folder by remember(epoch) { mutableStateOf(t.str("watch_folder")?.takeIf { it.isNotBlank() }) }
    var last by remember(epoch) { mutableStateOf(t.str("wf_last")) }
    var auto by remember(epoch) { mutableStateOf(LiftOffExport.isAutoEnabled(t)) }
    var lastExport by remember(epoch) { mutableLongStateOf(t.long(LiftOffExport.LAST_AT_TOKEN)) }
    var checking by remember { mutableStateOf(false) }
    var exportMsg by remember { mutableStateOf<String?>(null) }
    var exportOk by remember { mutableStateOf(true) }
    fun exportResult(ok: Boolean) {
        exportOk = ok
        exportMsg = ctx.getString(if (ok) R.string.set_liftoff_export_done else R.string.set_liftoff_export_failed)
        lastExport = t.long(LiftOffExport.LAST_AT_TOKEN)
    }
    val strongSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            val ok = LiftOffExport.writeCsvToUri(ctx, uri, LiftOffExport.strongCsv(workouts, setsByWorkout))
            exportResult(ok)
        }
    }
    val hevySaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            val ok = LiftOffExport.writeCsvToUri(ctx, uri, LiftOffExport.hevyCsv(workouts, setsByWorkout))
            exportResult(ok)
        }
    }
    // First open after the update: create the auto-export file once so LiftOff can import it right away.
    LaunchedEffect(auto, epoch) {
        if (auto && workouts.isNotEmpty() && t.long(LiftOffExport.LAST_AT_TOKEN) == 0L) {
            val ok = LiftOffExport.autoExport(ctx, workouts, setsByWorkout)
            exportResult(ok)
        }
    }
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
            last = ctx.getString(R.string.set_folder_manual)
        }
    }
    AppCard(stringResource(R.string.set_liftoff_title), Orange) {
        Text(
            stringResource(R.string.set_liftoff_note),
            color = Muted, fontSize = 12.sp
        )
        HorizontalDivider()
        Text(stringResource(R.string.set_liftoff_out_title), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = Orange)
        Text(stringResource(R.string.set_liftoff_out_note), color = Muted, fontSize = 12.sp)
        SwitchRow(stringResource(R.string.set_liftoff_auto), stringResource(R.string.set_liftoff_auto_note), auto) { v ->
            auto = v
            t.put(LiftOffExport.AUTO_TOKEN, if (v) 1L else 0L)
            if (v) scope.launch {
                val ok = LiftOffExport.autoExport(ctx, workouts, setsByWorkout)
                exportResult(ok)
            }
        }
        if (auto) {
            Text(
                stringResource(
                    R.string.set_liftoff_auto_path,
                    t.str(LiftOffExport.LAST_PATH_TOKEN)?.takeIf { it.isNotBlank() } ?: LiftOffExport.AUTO_DISPLAY_PATH
                ),
                color = Muted, fontSize = 11.sp
            )
            if (lastExport > 0L) {
                val at = formatLocalDateTime(lastExport)
                if (at.isNotBlank()) Text(stringResource(R.string.set_liftoff_last_export, at), color = Muted, fontSize = 11.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { strongSaver.launch("healthcoach-liftoff-strong-${LocalDate.now()}.csv") },
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.set_liftoff_export_strong), fontSize = 12.sp, maxLines = 2) }
            OutlinedButton(
                onClick = { hevySaver.launch("healthcoach-liftoff-hevy-${LocalDate.now()}.csv") },
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.set_liftoff_export_hevy), fontSize = 12.sp, maxLines = 2) }
        }
        TextButton(
            onClick = {
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
                            val file = File(dir, "healthcoach-liftoff-strong-${LocalDate.now()}.csv")
                            file.writeText(LiftOffExport.strongCsv(workouts, setsByWorkout))
                            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.set_liftoff_share)))
                            true
                        }.getOrDefault(false)
                    }
                    exportResult(ok)
                }
            },
            contentPadding = PaddingValues(0.dp)
        ) { Text(stringResource(R.string.set_liftoff_share), fontSize = 12.sp) }
        exportMsg?.let { Text(it, color = if (exportOk) Green else Warn, fontSize = 12.sp) }
        HorizontalDivider()
        Text(stringResource(R.string.set_liftoff_in_title), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = Orange)
        if (folder == null) {
            Button(onClick = { picker.launch(null) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.set_choose_folder)) }
        } else {
            Text(stringResource(R.string.set_folder_current, treeDisplayName(folder.orEmpty())), color = Green, fontSize = 12.sp)
            Text(stringResource(R.string.set_folder_manual), color = Muted, fontSize = 11.sp)
            last?.takeIf { it.isNotBlank() }?.let { Text(it, color = Muted, fontSize = 11.sp) }
            Button(
                onClick = {
                    val f = folder ?: return@Button
                    checking = true
                    scope.launch {
                        // Only reads the folder here, on demand: no background WorkManager job.
                        val msg = withContext(Dispatchers.IO) {
                            runCatching { WatchFolder.scan(ctx, Uri.parse(f)) }.getOrNull()
                        }
                        val text = when {
                            msg == null -> ctx.getString(R.string.set_folder_check_failed)
                            msg.isBlank() -> ctx.getString(R.string.set_folder_check_none)
                            else -> msg
                        }
                        // wf_last keeps the last real import result (also shown in Diagnostics).
                        if (!msg.isNullOrBlank()) t.put("wf_last", text)
                        last = text
                        checking = false
                    }
                },
                enabled = !checking,
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(if (checking) R.string.set_folder_checking else R.string.set_folder_check)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picker.launch(null) }) { Text(stringResource(R.string.set_change_folder)) }
                TextButton(onClick = {
                    folder?.let { f ->
                        runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(f), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    }
                    t.put("watch_folder", ""); folder = null; last = null
                }) { Text(stringResource(R.string.set_stop_watching)) }
            }
        }
    }
}

/** Settings switch: write food + water to Health Connect. Only shown when Health Connect is available. */
@Composable
fun ExportCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val available = remember {
        runCatching { androidx.health.connect.client.HealthConnectClient.getSdkStatus(ctx) == androidx.health.connect.client.HealthConnectClient.SDK_AVAILABLE }.getOrDefault(false)
    }
    if (!available) return
    val t = remember { Tokens(ctx) }
    val epoch by vm.dataEpoch.collectAsStateWithLifecycle()
    var on by remember(epoch) { mutableStateOf(t.long("hc_export") == 1L) }
    val perm = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        val ok = granted.containsAll(HcExport.WRITE)
        on = ok
        t.put("hc_export", if (ok) 1L else 0L)
    }
    AppCard(stringResource(R.string.set_hc_export_title), Blue) {
        SwitchRow(
            stringResource(R.string.set_hc_export_switch),
            stringResource(R.string.set_hc_export_note), on
        ) { v ->
            if (!v) {
                on = false
                t.put("hc_export", 0L)
            } else {
                // Ask first; write hc_export=1 only after all permissions are granted.
                runCatching { perm.launch(HcExport.WRITE) }.onFailure {
                    on = false
                    t.put("hc_export", 0L)
                }
            }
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
    var m1 by remember(epoch) { mutableIntStateOf(t.intOr("rem_m1", 720)) }
    var m2 by remember(epoch) { mutableIntStateOf(t.intOr("rem_m2", 1080)) }
    var ws by remember(epoch) { mutableIntStateOf(t.intOr("rem_ws", 540)) }
    var we by remember(epoch) { mutableIntStateOf(t.intOr("rem_we", 1260)) }
    var wi by remember(epoch) { mutableIntStateOf(t.intOr("rem_wi", 2)) }
    var evening by remember(epoch) { mutableStateOf(t.long("rem_evening") == 1L) }
    var et by remember(epoch) { mutableIntStateOf(t.intOr("rem_et", 1230)) }
    var planned by remember(epoch) { mutableStateOf(t.long("rem_planned") == 1L) }
    var pt by remember(epoch) { mutableIntStateOf(t.intOr("rem_pt", 1020)) }
    var workout by remember(epoch) { mutableStateOf(t.long("rem_workout") == 1L) }
    var wt by remember(epoch) { mutableIntStateOf(t.intOr("rem_wt", 1020)) }
    var sleepRem by remember(epoch) { mutableStateOf(t.long("rem_sleep") == 1L) }
    var st by remember(epoch) { mutableIntStateOf(t.intOr("rem_st", 1350)) }
    var wd by remember(epoch) { mutableIntStateOf(if (!t.has("rem_wd")) 0x1F else t.long("rem_wd").toInt()) }
    var pausedUntil by remember(epoch) { mutableLongStateOf(t.long(ReminderControls.PAUSE_UNTIL)) }
    var quiet by remember(epoch) { mutableStateOf(ReminderControls.quietEnabled(t)) }
    var qs by remember(epoch) { mutableIntStateOf(ReminderControls.quietStart(t)) }
    var qe by remember(epoch) { mutableIntStateOf(ReminderControls.quietEnd(t)) }
    var cap by remember(epoch) { mutableIntStateOf(ReminderControls.dailyCap(t)) }
    val dayNames = remember { java.text.DateFormatSymbols.getInstance().shortWeekdays }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    var exactOk by remember { mutableStateOf(Reminders.canExact(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { exactOk = Reminders.canExact(ctx) }
    val anyReminder = meals || water || evening || planned || workout || sleepRem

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
        HorizontalDivider()
        SwitchRow(stringResource(R.string.set_sleep_reminders), stringResource(R.string.set_sleep_reminders_note), sleepRem) {
            sleepRem = it; t.put("rem_sleep", if (it) 1L else 0L); if (it) askNotifications(); Reminders.reschedule(ctx)
        }
        if (sleepRem) TimeRow(stringResource(R.string.set_sleep_time), st) { picking = "rem_st" }

        HorizontalDivider()
        // Pause, quiet hours and daily cap suppress notifications only; the alarm chain keeps running.
        Text(stringResource(R.string.x_rem_pause_title), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Text(stringResource(R.string.x_rem_pause_note), color = Muted, fontSize = 11.sp)
        if (pausedUntil > System.currentTimeMillis()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.x_rem_paused), Modifier.weight(1f), color = Orange, fontSize = 12.sp)
                TextButton(onClick = {
                    ReminderControls.resumeNow(ctx); pausedUntil = t.long(ReminderControls.PAUSE_UNTIL)
                }) { Text(stringResource(R.string.x_rem_resume_button)) }
            }
        } else {
            OutlinedButton(onClick = {
                ReminderControls.pauseUntilTomorrow(ctx); pausedUntil = t.long(ReminderControls.PAUSE_UNTIL)
            }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.x_rem_pause_button)) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.x_rem_quiet_title), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(stringResource(R.string.x_rem_quiet_note), color = Muted, fontSize = 11.sp)
            }
            Switch(quiet, {
                ReminderControls.setQuietEnabled(t, it); quiet = it
            })
        }
        if (quiet) {
            TimeRow(stringResource(R.string.x_rem_quiet_from), qs) { picking = "rem_qs" }
            TimeRow(stringResource(R.string.x_rem_quiet_to), qe) { picking = "rem_qe" }
        }
        Text(stringResource(R.string.x_rem_cap_title), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Text(stringResource(R.string.x_rem_cap_note), color = Muted, fontSize = 11.sp)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(0, 2, 4, 6, 8, 12, 16, 20).forEach { n ->
                FilterChip(
                    selected = cap == n,
                    onClick = { ReminderControls.setDailyCap(t, n); cap = ReminderControls.dailyCap(t) },
                    label = { Text(if (n == 0) stringResource(R.string.x_rem_cap_off) else n.toString(), fontSize = 11.sp) }
                )
            }
        }
        Text(stringResource(R.string.x_rem_sent_today, ReminderControls.sentToday(t)), color = Muted, fontSize = 11.sp)
        OutlinedButton(
            onClick = {
                if (!Reminders.sendTest(ctx)) {
                    Toast.makeText(ctx, ctx.getString(R.string.r2d_reminder_test_failed), Toast.LENGTH_SHORT).show()
                }
            }, Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.r2d_reminder_test_button)) }
    }
    picking?.let { key ->
        TimeDialog(
            initial = when (key) {
                "rem_m1" -> m1; "rem_m2" -> m2; "rem_ws" -> ws; "rem_et" -> et
                "rem_pt" -> pt; "rem_wt" -> wt; "rem_st" -> st; "rem_qs" -> qs; "rem_qe" -> qe; else -> we
            },
            onDismiss = { picking = null }
        ) { v ->
            when (key) {
                "rem_qs" -> qs = v
                "rem_qe" -> qe = v
                else -> t.put(key, v.toLong())
            }
            when (key) {
                "rem_m1" -> m1 = v; "rem_m2" -> m2 = v; "rem_ws" -> ws = v; "rem_et" -> et = v
                "rem_pt" -> pt = v; "rem_wt" -> wt = v; "rem_st" -> st = v; "rem_qs", "rem_qe" -> ReminderControls.setQuietWindow(t, qs, qe)
                else -> we = v
            }
            Reminders.reschedule(ctx)
        }
    }
}


/** Settings switch: allow the web fallback (retailer/nutrition pages) when Open Food Facts has no match. */
@Composable
fun WebLookupCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val t = remember { Tokens(ctx) }
    val epoch by vm.dataEpoch.collectAsStateWithLifecycle()
    var on by remember(epoch) { mutableStateOf(!t.has("web_lookup") || t.long("web_lookup") != 0L) }
    AppCard(stringResource(R.string.set_web_lookup_title), Green) {
        SwitchRow(
            stringResource(R.string.set_web_lookup_switch),
            stringResource(R.string.set_web_lookup_note), on
        ) { v -> on = v; t.put("web_lookup", if (v) 1L else 0L) }
    }
}

/** Manage remembered products from the lookup cache (view, delete one, clear all). */
@Composable
fun CachedProductsCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val dao = remember { AppDb.get(ctx).dao() }
    val scope = rememberCoroutineScope()
    val epoch by vm.dataEpoch.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<CachedProduct>>(emptyList()) }
    LaunchedEffect(tick, epoch) { items = runCatching { dao.allCachedProducts() }.getOrDefault(emptyList()) }
    AppCard(stringResource(R.string.set_cache_title), Blue) {
        Text(stringResource(R.string.set_cache_note, items.size), color = Muted, fontSize = 12.sp)
        if (items.isEmpty()) {
            Text(stringResource(R.string.set_cache_empty), color = Muted, fontSize = 12.sp)
        } else {
            items.take(40).forEach { p ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val meta = listOf(p.brand, p.store).filter { it.isNotBlank() }.joinToString(" ")
                        Text(
                            (if (meta.isBlank()) p.source else "$meta · ${p.source}") + " · ${p.kcal100.roundToInt()} kcal/100 g",
                            color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = {
                        scope.launch { runCatching { dao.deleteCachedProduct(p.id) }; tick++ }
                    }) { Text(stringResource(R.string.common_delete), fontSize = 12.sp) }
                }
                HorizontalDivider(color = Line)
            }
            if (items.size > 40) Text(stringResource(R.string.set_cache_more, items.size - 40), color = Muted, fontSize = 11.sp)
            OutlinedButton(onClick = {
                scope.launch { runCatching { dao.clearCachedProducts() }; tick++ }
            }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.set_cache_clear)) }
        }
    }
}


/** Proactive suggestion mode: off, suggest only (default) or suggest with quick actions. */
@Composable
fun AutopilotCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val mode by vm.autopilot.collectAsStateWithLifecycle()
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    AppCard(stringResource(R.string.set_autopilot_title), Green) {
        Text(stringResource(R.string.set_autopilot_note), color = Muted, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                0 to R.string.set_autopilot_off,
                1 to R.string.set_autopilot_suggest,
                2 to R.string.set_autopilot_quick
            ).forEach { (value, label) ->
                FilterChip(
                    selected = mode == value, onClick = { vm.saveAutopilot(value); if (value > 0) askNotifications() },
                    label = { Text(stringResource(label), maxLines = 1, fontSize = 12.sp) }, modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** "What the coach knows about me": editable long-term memory injected into every coach prompt. */
@Composable
fun CoachMemoryCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    // Reload the restored memory after a backup restore or wipe.
    val epoch by vm.dataEpoch.collectAsStateWithLifecycle()
    var facts by remember(epoch) { mutableStateOf(Tokens(ctx).str("coach_facts").orEmpty()) }
    AppCard(stringResource(R.string.set_memory_title), Purple) {
        Text(stringResource(R.string.set_memory_note), color = Muted, fontSize = 12.sp)
        OutlinedTextField(
            facts, { facts = it.take(2000) }, Modifier.fillMaxWidth(), minLines = 3,
            placeholder = { Text(stringResource(R.string.set_memory_placeholder)) }
        )
        Button(onClick = { vm.saveCoachFacts(facts) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.set_memory_save)) }
    }
}

/** Audit log of AI-executed changes with undo for the newest action. */
@Composable
fun AiActionsCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val actions by vm.aiActions.collectAsStateWithLifecycle()
    AppCard(stringResource(R.string.set_actions_title), Gold) {
        Text(stringResource(R.string.set_actions_note), color = Muted, fontSize = 12.sp)
        if (actions.isEmpty()) {
            Text(stringResource(R.string.set_actions_none), color = Muted, fontSize = 12.sp)
        } else {
            val fmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT) }
            actions.takeLast(8).reversed().forEach { a ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.summary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(fmt.format(java.util.Date(a.ts)), color = Muted, fontSize = 11.sp)
                    }
                    if (!a.undoable) Text(stringResource(R.string.set_actions_not_undoable), color = Muted, fontSize = 10.sp)
                }
            }
            val canUndo = actions.any { it.undoable }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.undoLastAiAction() }, enabled = canUndo) { Text(stringResource(R.string.set_actions_undo)) }
                TextButton(onClick = { vm.clearAiActionLog() }) { Text(stringResource(R.string.set_actions_clear)) }
            }
        }
    }
}
