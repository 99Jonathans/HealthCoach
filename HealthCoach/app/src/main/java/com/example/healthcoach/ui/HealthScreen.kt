package com.example.healthcoach.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.health.connect.client.PermissionController
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.addProgressPhoto
import com.example.healthcoach.deleteProgressPhoto
import com.example.healthcoach.updateProgressPhoto
import com.example.healthcoach.saveWeightGoal
import com.example.healthcoach.data.BmiCategory
import com.example.healthcoach.data.Daily
import com.example.healthcoach.data.EnergyProfile
import com.example.healthcoach.data.HcExport
import com.example.healthcoach.data.ImageUtil
import com.example.healthcoach.data.Measurement
import com.example.healthcoach.data.ProgressPhoto
import com.example.healthcoach.data.ProgressPhotos
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.adaptiveEnergy
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.healthcoach.data.WhtrCategory
import com.example.healthcoach.data.bmi
import com.example.healthcoach.data.bmiCategory
import com.example.healthcoach.data.healthyWeightRange
import com.example.healthcoach.data.leanBodyMassKg
import com.example.healthcoach.data.waistToHeightRatio
import com.example.healthcoach.data.weightTrend
import com.example.healthcoach.data.whtrCategory
import com.example.healthcoach.sync.HcBodyExport
import com.example.healthcoach.sync.SyncManager
import com.example.healthcoach.sync.parseSleepTimesToken
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import java.time.format.TextStyle as DayStyle

/** Weekly averages for long ranges (30 / 90 days) so charts stay readable. */
private fun weeklyBuckets(ctx: Context, days: List<LocalDate>, values: List<Float?>): Triple<List<Float?>, List<String>, List<String>> {
    val long = DateTimeFormatter.ofPattern(ctx.getString(R.string.health_week_of_pattern) + " d MMM", Locale.getDefault())
    val short = DateTimeFormatter.ofPattern("d/M")
    val groups = LinkedHashMap<LocalDate, MutableList<Float>>()
    days.forEachIndexed { i, d ->
        val key = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val list = groups.getOrPut(key) { mutableListOf() }
        values.getOrNull(i)?.let { list.add(it) }
    }
    return Triple(
        groups.values.map { if (it.isEmpty()) null else it.average().toFloat() },
        groups.keys.map { it.format(long) }, groups.keys.map { it.format(short) }
    )
}

@Composable
private fun ScoreBar(label: String, value: Int, max: Int, color: Color, trailing: String = "$value/$max") {
    Column {
        Row {
            Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(trailing, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(3.dp))
        LinearProgressIndicator(
            progress = { if (max > 0) (value.toFloat() / max).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(5.dp), color = color, trackColor = color.copy(alpha = 0.16f),
            strokeCap = StrokeCap.Round, drawStopIndicator = {}
        )
    }
}

@Composable
private fun VitalCell(
    label: String, value: String, date: String?, trend: List<Float>, color: Color, modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = Muted, fontSize = 11.sp, maxLines = 1)
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (date != null) Text(date, color = Muted, fontSize = 9.5.sp, maxLines = 1)
        if (trend.size >= 2) Sparkline(trend, color, height = 28.dp, contentDescription = "$label $value")
    }
}

private fun shortDay(date: String, loc: Locale): String =
    runCatching { LocalDate.parse(date).format(DateTimeFormatter.ofPattern("d MMM", loc)) }.getOrDefault(date)

/** Accepts ISO (yyyy-MM-dd) and German (dd.MM.yyyy) dates for progress photos; rejects future or invalid dates. */
private fun parsePhotoDate(raw: String, today: LocalDate = LocalDate.now()): String? {
    val t = raw.trim()
    val direct = runCatching { LocalDate.parse(t) }.getOrNull()
    if (direct != null) return ProgressPhotos.validDate(direct.toString(), today)
    val m = Regex("^(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})$").matchEntire(t) ?: return null
    val d = runCatching {
        LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt())
    }.getOrNull() ?: return null
    return ProgressPhotos.validDate(d.toString(), today)
}

/** Clock text HH:mm for a minute of day (wraps around midnight). */
private fun clockText(minOfDay: Int): String {
    val m = ((minOfDay % 1440) + 1440) % 1440
    return String.format(Locale.getDefault(), "%02d:%02d", m / 60, m % 60)
}

/** Short readable label for a Health Connect data origin package. */
private fun sourceLabel(pkg: String): String = when (pkg) {
    "com.google.android.apps.fitness" -> "Fitbit"
    "com.google.android.apps.fitness.wear" -> "Fitbit Watch"
    "com.google.android.apps.healthdata" -> "Health Connect"
    else -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase(Locale.getDefault()) }
}

/** Newest HRV, oxygen, respiratory rate and resting heart rate with dates and mini trends, plus workout write-back. */
@Composable
private fun VitalsCard(vm: MainViewModel, daily: List<Daily>) {
    val ctx = LocalContext.current
    val loc = Locale.getDefault()
    val scope = rememberCoroutineScope()
    val c by vm.connections.collectAsStateWithLifecycle()
    val workouts by vm.allWorkouts.collectAsStateWithLifecycle()
    val tokens = remember { Tokens(ctx) }
    var pushedTick by remember { mutableIntStateOf(0) }
    val hrvDay = daily.firstOrNull { it.hrvMs > 0.0 }
    val spo2Day = daily.firstOrNull { it.spo2 > 0.0 }
    val respDay = daily.firstOrNull { it.respRate > 0.0 }
    val rhrDay = daily.firstOrNull { it.restingHr > 0L }
    val any = hrvDay != null || spo2Day != null || respDay != null || rhrDay != null
    fun series(pick: (Daily) -> Float?): List<Float> = daily.mapNotNull(pick).take(14).reversed()
    val manual = remember(workouts, pushedTick) {
        val exported = tokens.str("hc_exported_workouts").orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
        workouts.count { it.source == "manual" && it.durationMin > 0 && it.hcId == null && it.id !in exported }
    }
    val push: suspend () -> Unit = {
        val n = HcExport.pushWorkouts(ctx)
        pushedTick++
        vm.say(if (n == null) ctx.getString(R.string.health_hc_workout_no_perm) else ctx.getString(R.string.health_hc_workout_done, n))
    }
    val permLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { res ->
        if (res.containsAll(HcExport.WRITE_WORKOUTS)) scope.launch { push() }
        else vm.say(ctx.getString(R.string.health_hc_workout_no_perm))
    }
    var autoExport by remember { mutableStateOf(tokens.long("hc_auto_export_workouts") == 1L) }
    val autoLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { res ->
        if (res.containsAll(HcExport.WRITE_WORKOUTS)) {
            tokens.put("hc_auto_export_workouts", 1L)
            autoExport = true
            scope.launch { push() }
        } else {
            autoExport = false
            tokens.put("hc_auto_export_workouts", 0L)
            vm.say(ctx.getString(R.string.health_hc_workout_no_perm))
        }
    }
    var autoBody by remember { mutableStateOf(tokens.long("hc_export_body") == 1L) }
    val bodyLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { res ->
        if (res.containsAll(HcBodyExport.WRITE)) scope.launch {
            val n = HcBodyExport.push(ctx)
            vm.say(if (n == null) ctx.getString(R.string.h2_hc_body_none) else ctx.getString(R.string.h2_hc_body_done, n))
        } else vm.say(ctx.getString(R.string.health_hc_workout_no_perm))
    }
    val bodyAutoLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { res ->
        if (res.containsAll(HcBodyExport.WRITE)) {
            tokens.put("hc_export_body", 1L)
            autoBody = true
            scope.launch {
                val n = HcBodyExport.push(ctx)
                if (n != null) vm.say(ctx.getString(R.string.h2_hc_body_done, n))
            }
        } else {
            autoBody = false
            tokens.put("hc_export_body", 0L)
            vm.say(ctx.getString(R.string.health_hc_workout_no_perm))
        }
    }
    // Sync state is re-read whenever c or syncing changes (manual sync ends, background sync, resume).
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val statusText by vm.status.collectAsStateWithLifecycle()
    val syncDetail = SyncManager.detail(tokens)
    val syncState = SyncManager.state(tokens)
    val syncError = remember(c, syncState, syncing) { tokens.str("err_hc")?.takeIf { it.isNotBlank() } }
    AppCard(stringResource(R.string.health_vitals), Gold) {
        Text(stringResource(R.string.health_vitals_sub), color = Muted, fontSize = 11.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            VitalCell(
                stringResource(R.string.health_vitals_hrv),
                hrvDay?.let { stringResource(R.string.health_vitals_ms, it.hrvMs.roundToInt()) } ?: "\u2014",
                hrvDay?.date?.let { shortDay(it, loc) }, series { d -> d.hrvMs.takeIf { it > 0.0 }?.toFloat() },
                Purple, Modifier.weight(1f)
            )
            VitalCell(
                stringResource(R.string.health_vitals_spo2),
                spo2Day?.let { stringResource(R.string.health_vitals_percent, it.spo2.roundToInt()) } ?: "\u2014",
                spo2Day?.date?.let { shortDay(it, loc) }, series { d -> d.spo2.takeIf { it > 0.0 }?.toFloat() },
                Blue, Modifier.weight(1f)
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            VitalCell(
                stringResource(R.string.health_vitals_resp),
                respDay?.let { stringResource(R.string.health_vitals_per_min, it.respRate.roundToInt()) } ?: "\u2014",
                respDay?.date?.let { shortDay(it, loc) }, series { d -> d.respRate.takeIf { it > 0.0 }?.toFloat() },
                Green, Modifier.weight(1f)
            )
            VitalCell(
                stringResource(R.string.health_vitals_rhr),
                rhrDay?.let { stringResource(R.string.health_vitals_bpm, it.restingHr) } ?: "\u2014",
                rhrDay?.date?.let { shortDay(it, loc) }, series { d -> d.restingHr.takeIf { it > 0L }?.toFloat() },
                Pink, Modifier.weight(1f)
            )
        }
        if (!any) Text(stringResource(R.string.health_vitals_hint), color = Muted, fontSize = 11.sp)
        if (c.hcAvailable) {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.health_hc_workout_title), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.health_hc_workout_note, manual), color = Muted, fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = { permLauncher.launch(HcExport.WRITE_WORKOUTS) },
                    enabled = manual > 0
                ) { Text(stringResource(R.string.health_hc_workout_button), fontSize = 12.sp) }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.h2_hc_auto_export_title), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.h2_hc_auto_export_note), color = Muted, fontSize = 11.sp)
                }
                Switch(
                    checked = autoExport,
                    onCheckedChange = { on ->
                        if (on) autoLauncher.launch(HcExport.WRITE_WORKOUTS)
                        else { autoExport = false; tokens.put("hc_auto_export_workouts", 0L) }
                    }
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.h2_hc_body_export_title), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.r2h_hc_body_auto_note), color = Muted, fontSize = 11.sp)
                }
                Switch(
                    checked = autoBody,
                    onCheckedChange = { on ->
                        if (on) bodyAutoLauncher.launch(HcBodyExport.WRITE)
                        else { autoBody = false; tokens.put("hc_export_body", 0L) }
                    }
                )
            }
            TextButton(onClick = { bodyLauncher.launch(HcBodyExport.WRITE) }, contentPadding = PaddingValues(0.dp)) {
                Text(stringResource(R.string.health_hc_workout_button), fontSize = 12.sp)
            }
            // Source selection: pick one app/device (e.g. watch or phone) when data is counted twice.
            HorizontalDivider()
            Text(stringResource(R.string.h3_source_title), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            val origins = remember(c, syncState, syncing) {
                tokens.str("hc_origins").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            }
            val currentSource = remember(c, syncState, syncing) {
                tokens.str("hc_source")?.trim()?.takeIf { it.isNotEmpty() && it != "all" } ?: "all"
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = currentSource == "all",
                    onClick = { if (currentSource != "all") { tokens.put("hc_source", "all"); vm.sync() } },
                    label = { Text(stringResource(R.string.h3_source_all), fontSize = 12.sp) }
                )
                origins.forEach { pkg ->
                    FilterChip(
                        selected = currentSource == pkg,
                        onClick = { if (currentSource != pkg) { tokens.put("hc_source", pkg); vm.sync() } },
                        label = { Text(sourceLabel(pkg), fontSize = 12.sp) }
                    )
                }
            }
            Text(stringResource(R.string.h3_source_note), color = Muted, fontSize = 11.sp)
            if (c.hc || syncState.isNotEmpty() || syncDetail.isNotEmpty()) {
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.h2_hc_sync_title), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { vm.sync() }, enabled = !syncing && c.hc) {
                        Text(stringResource(R.string.fh_sync_now), fontSize = 12.sp)
                    }
                }
                val notSynced = stringResource(R.string.data_not_synced_yet)
                Text(
                    if (statusText.isNotBlank() && statusText != notSynced) stringResource(R.string.fh_sync_last, statusText)
                    else stringResource(R.string.fh_sync_never),
                    color = Muted, fontSize = 11.sp
                )
                if (syncState == "partial") Text(stringResource(R.string.h2_hc_sync_partial), color = Orange, fontSize = 11.sp)
                if (syncState == "none") Text(stringResource(R.string.h2_hc_sync_none), color = Muted, fontSize = 11.sp)
                if (syncState == "error" || (syncState == "partial" && syncError != null)) {
                    Text(syncError ?: stringResource(R.string.h2_status_error), color = Warn, fontSize = 11.sp)
                }
                val rows = listOf(
                    "sleep" to R.string.h2_sync_sleep, "steps" to R.string.h2_sync_steps,
                    "calories" to R.string.h2_sync_calories, "heart" to R.string.h2_sync_heart,
                    "workouts" to R.string.h2_sync_workouts, "body" to R.string.h2_sync_body,
                    "vitals" to R.string.h2_sync_vitals
                )
                rows.forEach { (key, label) ->
                    val st = syncDetail[key] ?: return@forEach
                    val statusRes = when (st) {
                        "ok" -> R.string.h2_status_ok
                        "error" -> R.string.h2_status_error
                        else -> R.string.h2_status_off
                    }
                    val statusColor = when (st) { "ok" -> Green; "error" -> Warn; else -> Muted }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(label), modifier = Modifier.weight(1f), fontSize = 12.sp)
                        Text(stringResource(statusRes), color = statusColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

private val MEASURE_KEYS = listOf("waist", "hip", "chest", "neck", "arm")

private fun measureValue(m: Measurement, key: String): Double = when (key) {
    "waist" -> m.waistCm
    "hip" -> m.hipCm
    "chest" -> m.chestCm
    "neck" -> m.neckCm
    else -> m.armCm
}

@Composable
private fun measureLabel(key: String): String = stringResource(
    when (key) {
        "waist" -> R.string.health_measurement_waist
        "hip" -> R.string.health_measurement_hip
        "chest" -> R.string.health_measurement_chest
        "neck" -> R.string.health_measurement_neck
        else -> R.string.health_measurement_arm
    }
)

private fun parseCm(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 20.0..300.0 }

@Composable
private fun CmField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { onChange(it.replace(',', '.').filter { c -> c.isDigit() || c == '.' }.take(5)) }, modifier, singleLine = true,
        label = { Text(label, maxLines = 1) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    )
}

/** Body measurements card: latest values, selectable trend chart and recent entries with delete. */
@Composable
private fun MeasurementsCard(
    measurements: List<Measurement>, days: List<LocalDate>, readout: List<String>, axis: List<String>, range: Int,
    onAdd: () -> Unit, onDelete: (Measurement) -> Unit
) {
    val ctx = LocalContext.current
    val loc = Locale.getDefault()
    var metric by rememberSaveable { mutableStateOf("waist") }
    var askDelete by remember { mutableStateOf<Measurement?>(null) }
    val available = MEASURE_KEYS.filter { key -> measurements.any { measureValue(it, key) > 0.0 } }
    val active = if (metric in available) metric else available.firstOrNull() ?: "waist"
    AppCard(stringResource(R.string.health_measurements), Pink) {
        if (measurements.isEmpty()) {
            Text(stringResource(R.string.health_measurements_none), color = Muted, fontSize = 13.sp)
        } else {
            val latest = measurements.first()
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MEASURE_KEYS.forEach { key ->
                    val v = measureValue(latest, key)
                    if (v > 0.0) Stat(measureLabel(key), ctx.getString(R.string.health_measurement_cm, "%.1f".format(v)))
                }
            }
            Text(
                stringResource(R.string.health_measurement_latest) + " · " + shortDay(latest.date, loc),
                color = Muted, fontSize = 11.sp
            )
            if (available.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    available.forEach { key ->
                        FilterChip(selected = active == key, onClick = { metric = key }, label = { Text(measureLabel(key)) })
                    }
                }
                val wanted = days.map { it.toString() }.toSet()
                val byDay = measurements.filter { it.date in wanted && measureValue(it, active) > 0.0 }
                    .groupBy { it.date }.mapValues { (_, l) -> measureValue(l.maxByOrNull { it.ts }!!, active).toFloat() }
                val values = days.map { byDay[it.toString()] }
                if (values.count { it != null } >= 2) {
                    SectionTitle(stringResource(R.string.health_measurement_trend, measureLabel(active)) + if (range >= 30) stringResource(R.string.health_weekly_avg) else "")
                    val chart = if (range >= 30) weeklyBuckets(ctx, days, values) else Triple(values, readout, axis)
                    LineChart(chart.first, chart.second, chart.third, Pink, format = { ctx.getString(R.string.health_measurement_cm, "%.1f".format(it)) }, zeroBased = false)
                }
            }
            measurements.take(3).forEach { m ->
                val parts = MEASURE_KEYS.mapNotNull { key ->
                    val v = measureValue(m, key)
                    if (v > 0.0) measureLabel(key) + " " + ctx.getString(R.string.health_measurement_cm, "%.1f".format(v)) else null
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(shortDay(m.date, loc), color = Muted, fontSize = 11.sp)
                        Text(parts.joinToString(" · " ), fontSize = 12.sp, maxLines = 2)
                    }
                    IconButton(onClick = { askDelete = m }) {
                        Icon(Icons.Filled.Delete, stringResource(R.string.health_measurement_delete_title), tint = Muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        FilledTonalButton(onClick = onAdd) { Text(stringResource(R.string.health_measurement_add)) }
    }
    askDelete?.let { m ->
        AlertDialog(
            onDismissRequest = { askDelete = null },
            title = { Text(stringResource(R.string.health_measurement_delete_title)) },
            text = { Text(stringResource(R.string.health_measurement_delete_text, shortDay(m.date, loc))) },
            confirmButton = { TextButton(onClick = { onDelete(m); askDelete = null }) { Text(stringResource(R.string.common_delete)) } },
            dismissButton = { TextButton(onClick = { askDelete = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}

@Composable
private fun MeasurementSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    var waist by rememberSaveable { mutableStateOf("") }
    var hip by rememberSaveable { mutableStateOf("") }
    var chest by rememberSaveable { mutableStateOf("") }
    var neck by rememberSaveable { mutableStateOf("") }
    var arm by rememberSaveable { mutableStateOf("") }
    val anyValid = listOf(waist, hip, chest, neck, arm).any { parseCm(it) != null }
    AppSheet(
        title = stringResource(R.string.health_measurement_sheet_title), onDismiss = onDismiss, confirmEnabled = anyValid,
        onConfirm = {
            vm.addMeasurement(LocalDate.now(), parseCm(waist), parseCm(hip), parseCm(chest), parseCm(neck), parseCm(arm))
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CmField(stringResource(R.string.health_measurement_waist), waist, Modifier.weight(1f)) { waist = it }
            CmField(stringResource(R.string.health_measurement_hip), hip, Modifier.weight(1f)) { hip = it }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CmField(stringResource(R.string.health_measurement_chest), chest, Modifier.weight(1f)) { chest = it }
            CmField(stringResource(R.string.health_measurement_neck), neck, Modifier.weight(1f)) { neck = it }
        }
        CmField(stringResource(R.string.health_measurement_arm), arm, Modifier.fillMaxWidth()) { arm = it }
        Text(stringResource(R.string.health_measurement_hint), color = Muted, fontSize = 12.sp)
    }
}

/** Optional progress photos: local-only thumbnails, add with date/note, view and delete. */
@Composable
private fun ProgressPhotosCard(vm: MainViewModel) {
    val photos by vm.progressPhotos.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val loc = Locale.getDefault()
    var picked by remember { mutableStateOf<Uri?>(null) }
    var open by remember { mutableStateOf<ProgressPhoto?>(null) }
    var editPhoto by remember { mutableStateOf<ProgressPhoto?>(null) }
    var askDelete by remember { mutableStateOf<ProgressPhoto?>(null) }
    var compare by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) picked = uri
    }
    // Remove image files that were left behind without a database row (e.g. after an interrupted delete).
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { ProgressPhotos.cleanupOrphans(ctx) } }
    }
    AppCard(stringResource(R.string.health_progress_photos), Blue, trailing = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (photos.size >= 2) {
                TextButton(onClick = { compare = !compare }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(stringResource(R.string.h2_photos_compare), fontSize = 12.sp)
                }
            }
            TextButton(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                contentPadding = PaddingValues(horizontal = 4.dp)
            ) {
                Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(3.dp))
                Text(stringResource(R.string.health_progress_add), fontSize = 12.sp)
            }
        }
    }) {
        Text(stringResource(R.string.health_progress_note), color = Muted, fontSize = 11.sp)
        if (photos.isEmpty()) {
            Text(stringResource(R.string.health_progress_empty), color = Muted, fontSize = 13.sp)
        } else {
            if (compare && photos.size >= 2) {
                val oldest = photos.minWithOrNull(compareBy<ProgressPhoto> { it.date }.thenBy { it.ts }) ?: photos.last()
                val newest = photos.maxWithOrNull(compareBy<ProgressPhoto> { it.date }.thenBy { it.ts }) ?: photos.first()
                Text(stringResource(R.string.h2_photos_compare_hint), color = Muted, fontSize = 10.5.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(oldest to stringResource(R.string.h2_photos_before), newest to stringResource(R.string.h2_photos_after)).forEach { (p, label) ->
                        var bmp by remember(p.path) { mutableStateOf<Bitmap?>(null) }
                        LaunchedEffect(p.path) { bmp = withContext(Dispatchers.IO) { ImageUtil.thumbnail(p.path, 360) } }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                onClick = { open = p }, shape = RoundedCornerShape(12.dp),
                                color = Surf2, modifier = Modifier.fillMaxWidth().aspectRatio(0.8f)
                            ) {
                                bmp?.let {
                                    Image(
                                        it.asImageBitmap(), null,
                                        Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop
                                    )
                                }
                            }
                            Text("$label · ${shortDay(p.date, loc)}", color = Muted, fontSize = 10.5.sp, maxLines = 1)
                        }
                    }
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(photos, key = { it.id }) { p ->
                    var bmp by remember(p.path) { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(p.path) { bmp = withContext(Dispatchers.IO) { ImageUtil.thumbnail(p.path, 240) } }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(92.dp)) {
                        Surface(
                            onClick = { open = p }, shape = RoundedCornerShape(12.dp),
                            color = Surf2, modifier = Modifier.size(92.dp)
                        ) {
                            bmp?.let {
                                Image(
                                    it.asImageBitmap(), null,
                                    Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop
                                )
                            }
                        }
                        Text(shortDay(p.date, loc), color = Muted, fontSize = 10.5.sp, maxLines = 1)
                    }
                }
            }
        }
    }
    picked?.let { uri ->
        var date by remember(uri) { mutableStateOf(LocalDate.now().toString()) }
        var note by remember(uri) { mutableStateOf("") }
        val dateIso = parsePhotoDate(date)
        val dateOk = dateIso != null
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text(stringResource(R.string.health_progress_add)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        date, { date = it.take(10) }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.health_progress_date)) }, isError = !dateOk,
                        supportingText = { Text(stringResource(R.string.r2h_photo_date_hint), fontSize = 11.sp) }
                    )
                    OutlinedTextField(
                        note, { note = it.take(ProgressPhotos.MAX_NOTE) }, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.health_progress_caption)) }
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = dateOk, onClick = { vm.addProgressPhoto(uri, dateIso!!, note); picked = null }) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = { TextButton(onClick = { picked = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
    open?.let { p ->
        val current = photos.firstOrNull { it.id == p.id } ?: p
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(shortDay(current.date, loc)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    var bmp by remember(current.path) { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(current.path) { bmp = withContext(Dispatchers.IO) { ImageUtil.thumbnail(current.path, 900) } }
                    bmp?.let {
                        Image(
                            it.asImageBitmap(), null,
                            Modifier.fillMaxWidth().heightIn(max = 360.dp).clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Fit
                        )
                    }
                    if (current.note.isNotBlank()) Text(current.note, fontSize = 13.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { editPhoto = current; open = null }) {
                    Text(stringResource(R.string.common_edit))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { askDelete = current; open = null }) {
                        Text(stringResource(R.string.health_progress_delete), color = Warn)
                    }
                    TextButton(onClick = { open = null }) { Text(stringResource(R.string.common_close)) }
                }
            }
        )
    }
    editPhoto?.let { p ->
        val current = photos.firstOrNull { it.id == p.id } ?: p
        var date by remember(current.id) { mutableStateOf(current.date) }
        var note by remember(current.id) { mutableStateOf(current.note) }
        val dateIso = parsePhotoDate(date)
        AlertDialog(
            onDismissRequest = { editPhoto = null },
            title = { Text(stringResource(R.string.look_form_photo_edit_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        date, { date = it.take(10) }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.health_progress_date)) }, isError = dateIso == null,
                        supportingText = { Text(stringResource(R.string.r2h_photo_date_hint), fontSize = 11.sp) }
                    )
                    OutlinedTextField(
                        note, { note = it.take(ProgressPhotos.MAX_NOTE) }, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.health_progress_caption)) }
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = dateIso != null, onClick = {
                    vm.updateProgressPhoto(current, dateIso!!, note)
                    editPhoto = null
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = { TextButton(onClick = { editPhoto = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
    askDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { askDelete = null },
            title = { Text(stringResource(R.string.r2h_photo_delete_title)) },
            text = { Text(stringResource(R.string.r2h_photo_delete_text, shortDay(p.date, loc))) },
            confirmButton = {
                TextButton(onClick = { vm.deleteProgressPhoto(p); askDelete = null }) {
                    Text(stringResource(R.string.common_delete), color = Warn)
                }
            },
            dismissButton = { TextButton(onClick = { askDelete = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}

@Composable
private fun WellbeingTrendRow(label: String, values: List<Float>, color: Color) {
    if (values.size < 2) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = Muted, fontSize = 11.sp)
        Sparkline(values, color, height = 30.dp, contentDescription = label)
    }
}

/** Health tab: readiness, sleep (score breakdown, debt, consistency), activity, body trends and progress photos (7/14/30/90 days). */
@Composable
fun HealthScreen(vm: MainViewModel, onAskCoach: () -> Unit, onOpenSettings: () -> Unit) {
    val daily by vm.daily.collectAsStateWithLifecycle()
    val body by vm.body.collectAsStateWithLifecycle()
    val workouts by vm.allWorkouts.collectAsStateWithLifecycle()
    val weightGoal by vm.weightGoal.collectAsStateWithLifecycle()
    val stepGoal by vm.stepGoal.collectAsStateWithLifecycle()
    val sleepGoal by vm.sleepGoal.collectAsStateWithLifecycle()
    val heightCm by vm.heightCm.collectAsStateWithLifecycle()
    val measurements by vm.measurements.collectAsStateWithLifecycle()
    val todayFood by vm.food.collectAsStateWithLifecycle()
    val todayKey by vm.todayKey.collectAsStateWithLifecycle()
    val recentFood by vm.statsFood.collectAsStateWithLifecycle()
    val recentWater by vm.statsWater.collectAsStateWithLifecycle()
    val waterGoal by vm.waterGoal.collectAsStateWithLifecycle()
    val wellbeing by vm.wellbeing.collectAsStateWithLifecycle()
    var range by rememberSaveable { mutableIntStateOf(7) }
    var showWeight by remember { mutableStateOf(false) }
    var showGoal by remember { mutableStateOf(false) }
    var showHeight by remember { mutableStateOf(false) }
    var showMeasurement by remember { mutableStateOf(false) }
    // Secondary health cards stay behind one tap so the tab keeps a clear overview.
    var showMore by rememberSaveable { mutableStateOf(false) }
    val ctx = LocalContext.current

    val today = remember(todayKey) { runCatching { LocalDate.parse(todayKey) }.getOrDefault(LocalDate.now()) }
    val loc = Locale.getDefault()
    val adaptive = remember(body, recentFood, todayKey) { adaptiveEnergy(body, recentFood, today.minusDays(29), today) }
    val byDate = daily.associateBy { it.date }
    val days = (range - 1 downTo 0).map { today.minusDays(it.toLong()) }
    val rows = days.map { byDate[it.toString()] }
    val readout = days.map { it.format(DateTimeFormatter.ofPattern("EEE d MMM", loc)) }
    val axis = days.map {
        when {
            range <= 7 -> it.dayOfWeek.getDisplayName(DayStyle.NARROW, loc)
            range <= 14 -> it.dayOfMonth.toString()
            else -> it.format(DateTimeFormatter.ofPattern("d/M"))
        }
    }
    val sleepHours = rows.map { r -> r?.sleepMin?.takeIf { it > 0 }?.let { it / 60f } }
    val steps = rows.map { r -> r?.steps?.takeIf { it > 0 }?.toFloat() }
    val lowHr = rows.map { r -> r?.minHr?.takeIf { it > 0 }?.toFloat() }
    val lastSleep = daily.firstOrNull { it.sleepMin > 0 }
    val td = byDate[today.toString()]
    val eatenToday = todayFood.filter { !it.planned && it.date == today.toString() }.sumOf { it.kcal }
    val burnedToday = (td?.kcalBurned ?: 0.0).roundToInt()
    // Readiness is only meaningful with sleep from last night; older sleep is shown with its date in the sleep card.
    val freshSleep = lastSleep?.takeIf { isFreshSleep(it, today) }
    val ready = remember(daily, workouts, ctx, sleepGoal, freshSleep?.date) {
        if (freshSleep != null) readiness(ctx, daily, workouts, sleepGoal.toLong()) else null
    }
    val debt = remember(daily, sleepGoal) { sleepDebtMin(daily, need = sleepGoal.toLong()) }
    val consistency = remember(daily) { sleepConsistency(daily) }
    val sleepTimes = remember(daily) { parseSleepTimesToken(Tokens(ctx).str("sleep_times")) }
    val insight = remember(daily, workouts, ctx, sleepGoal) { sleepTrainingInsight(ctx, daily, workouts, goodSleepMin = sleepGoal.toLong()) }
    val trend = remember(body, weightGoal) { weightTrend(body, weightGoal, System.currentTimeMillis()) }
    // Readiness history over the selected range (same formula as today's readiness).
    val readyHistory = remember(daily, workouts, sleepGoal, range) {
        val map = readinessHistory(ctx, daily, workouts, sleepGoal.toLong()).toMap()
        days.map { map[it.toString()]?.toFloat() }
    }
    // Basal rate from the saved profile (sex, birth year, height, latest weight), if all values are known.
    val basalToday = remember(body, heightCm, today) {
        val t = Tokens(ctx)
        val sex = t.str("sex")?.takeIf { it == "m" || it == "f" }
        val age = EnergyProfile.ageFromBirthYear(t.long("birth_year"), today.year)
        val w = body.firstOrNull { it.weightKg != null }?.weightKg
        val h = heightCm
        if (sex != null && age != null && h != null && w != null &&
            EnergyProfile.validAge(age) && EnergyProfile.validHeight(h) && EnergyProfile.validWeight(w)
        ) EnergyProfile.bmr(sex, age, h, w) else null
    }

    LazyColumn(
        Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ScreenHeader(stringResource(R.string.health_title), stringResource(R.string.health_subtitle)) {
                IconButton(onClick = onAskCoach) { Icon(Icons.Filled.AutoAwesome, stringResource(R.string.health_ask_sleep_coach)) }
            }
        }
        item { InlineCoach(vm, "health", Purple, onOpenFull = onAskCoach) }
        if (daily.isEmpty() && body.isEmpty()) {
            item {
                EmptyState(
                    Icons.Filled.Favorite, stringResource(R.string.health_empty_title),
                    stringResource(R.string.health_empty_text),
                    stringResource(R.string.health_open_sources), onOpenSettings
                )
            }
            item {
                AppCard(stringResource(R.string.health_body), Blue) {
                    Text(stringResource(R.string.health_body_add_manual), color = Muted, fontSize = 13.sp)
                    FilledTonalButton(onClick = { showWeight = true }) { Text(stringResource(R.string.health_add_weight)) }
                }
            }
        } else {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7, 14, 30, 90).forEach { r ->
                        FilterChip(selected = range == r, onClick = { range = r }, label = { Text(stringResource(R.string.health_days, r)) })
                    }
                }
            }

            // ---- Readiness ----
            if (ready != null) item {
                AppCard(stringResource(R.string.health_readiness), Green) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Ring(ready.score / 100f, scoreColor(ready.score), Modifier.size(104.dp), 12.dp, contentDescription = stringResource(R.string.a11y_score_of_100, ready.score)) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${ready.score}", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                Text(scoreLabel(ctx, ready.score), color = Muted, fontSize = 11.sp)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ready.parts.forEach { p -> ScoreBar(p.label, p.score, 100, scoreColor(p.score), "${p.score} · ${p.weight}%") }
                        }
                    }
                    ready.parts.forEach { Text("${it.label}: ${it.detail}", color = Muted, fontSize = 11.sp) }
                    if (readyHistory.count { it != null } >= 2) {
                        SectionTitle(stringResource(R.string.h2_readiness_history))
                        LineChart(
                            readyHistory, readout, axis, Green, format = { "${it.roundToInt()} / 100" },
                            zeroBased = false, height = 110.dp
                        )
                    }
                    Text(stringResource(R.string.health_estimate_note), color = Muted, fontSize = 10.sp)
                    Text(stringResource(R.string.en_readiness_disclaimer), color = Muted, fontSize = 10.sp)
                }
            }

            // ---- Sleep ----
            item {
                AppCard(stringResource(R.string.health_sleep), Purple) {
                    if (lastSleep == null) Text(stringResource(R.string.health_no_sleep), color = Muted, fontSize = 13.sp)
                    else {
                        val slices = stageSlices(ctx, lastSleep)
                        val total = slices.sumOf { it.minutes }.coerceAtLeast(1L)
                        val score = sleepScore(lastSleep, sleepGoal.toLong())
                        if (!isFreshSleep(lastSleep, today)) {
                            Text(
                                stringResource(R.string.health_sleep_old, shortDay(lastSleep.date, loc)),
                                color = Orange, fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                            )
                            Text(stringResource(R.string.h2_sleep_stale_note), color = Muted, fontSize = 10.sp)
                        }
                        var sleepSel by remember(lastSleep.date) { mutableStateOf<Int?>(null) }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Donut(
                                slices, Modifier.size(130.dp), selected = sleepSel, onSelect = { sleepSel = it },
                                contentDescription = stringResource(R.string.a11y_sleep_stages)
                            ) {
                                val selSlice = sleepSel?.let { slices.getOrNull(it) }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(hm(selSlice?.minutes ?: lastSleep.sleepMin), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        if (selSlice != null) "${selSlice.label} · ${selSlice.minutes * 100 / total}%" else stringResource(R.string.health_asleep),
                                        color = if (selSlice != null) selSlice.color else Muted, fontSize = 11.sp, maxLines = 1
                                    )
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                slices.forEachIndexed { i, s ->
                                    val selected = sleepSel == i
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) s.color.copy(alpha = 0.16f) else Color.Transparent)
                                            .clickable { sleepSel = if (selected) null else i }
                                            .padding(vertical = 3.dp, horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(Modifier.size(8.dp).background(s.color, CircleShape))
                                        Spacer(Modifier.width(8.dp))
                                        Text(s.label, Modifier.weight(1f), fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                                        Text(stringResource(R.string.health_stage_value, hm(s.minutes), s.minutes * 100 / total), color = Muted, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                        Text(stringResource(R.string.health_sleep_tap_hint), color = Muted, fontSize = 10.5.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.health_sleep_score), color = Muted, fontSize = 13.sp)
                            Text("$score", color = scoreColor(score), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(" · " + scoreLabel(ctx, score), fontSize = 13.sp)
                            Spacer(Modifier.weight(1f))
                            Text(
                                runCatching {
                                    LocalDate.parse(lastSleep.date).format(DateTimeFormatter.ofPattern(ctx.getString(R.string.health_night_ending_pattern) + " EEE d MMM", loc))
                                }.getOrDefault(shortDay(lastSleep.date, loc)),
                                color = Muted, fontSize = 11.sp
                            )
                        }
                        sleepParts(ctx, lastSleep, sleepGoal.toLong()).forEach { ScoreBar(it.label, it.points, it.max, Purple) }
                        if (!hasSleepStages(lastSleep)) Text(stringResource(R.string.insight_missing_stages_note), color = Muted, fontSize = 10.sp)
                        HorizontalDivider()
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            Stat(stringResource(R.string.health_sleep_debt), if (debt == 0L) stringResource(R.string.health_none) else hm(debt))
                            Stat(
                                stringResource(R.string.health_consistency),
                                consistency?.let { "$it / 100" } ?: "—",
                                if (consistency == null) stringResource(R.string.health_needs_nights) else ""
                            )
                        }
                        Text(
                            if (debt == 0L) stringResource(R.string.health_no_debt)
                            else stringResource(R.string.health_debt_short, hm(debt), daily.filter { it.sleepMin > 0 }.take(7).size, hm(sleepGoal.toLong())),
                            color = Muted, fontSize = 12.sp
                        )
                        if (consistency != null) Text(
                            when {
                                consistency >= 80 -> stringResource(R.string.health_regular)
                                consistency >= 60 -> stringResource(R.string.health_varies)
                                else -> stringResource(R.string.health_irregular)
                            },
                            color = Muted, fontSize = 12.sp
                        )
                    }
                    // Bedtime rhythm from Health Connect sleep sessions (own clock times, stored locally).
                    HorizontalDivider()
                    SectionTitle(stringResource(R.string.h3_sleep_regular_title))
                    val bedReg = remember(sleepTimes, days) { sleepRegularity(sleepTimes, days.map { it.toString() }) }
                    if (bedReg == null) {
                        Text(stringResource(R.string.h3_sleep_regular_none), color = Muted, fontSize = 12.sp)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            Stat(stringResource(R.string.h3_sleep_bedtime_avg), clockText(bedReg.avgBedMin))
                            Stat(stringResource(R.string.h3_sleep_wake_avg), clockText(bedReg.avgWakeMin))
                            Stat(stringResource(R.string.h3_sleep_spread), stringResource(R.string.h3_minutes_plus_minus, bedReg.spreadMin))
                        }
                        if (bedReg.score != null) Text(
                            stringResource(R.string.h3_sleep_regular_score, bedReg.score) + " · " + when {
                                bedReg.spreadMin <= 20 -> stringResource(R.string.h3_sleep_regular)
                                bedReg.spreadMin <= 45 -> stringResource(R.string.h3_sleep_varies)
                                else -> stringResource(R.string.h3_sleep_irregular)
                            },
                            color = Muted, fontSize = 12.sp
                        )
                        Text(stringResource(R.string.h3_sleep_regular_basis, bedReg.nights), color = Muted, fontSize = 11.sp)
                        lastSleep?.let { ls ->
                            if (isFreshSleep(ls, today)) {
                                val plan = sleepPlan(bedReg.avgWakeMin, sleepGoal.toLong(), debt)
                                Text(
                                    stringResource(R.string.fh_sleep_plan, clockText(plan.bedMin), clockText(plan.wakeMin)) +
                                        if (plan.extraMin > 0) " " + stringResource(R.string.fh_sleep_plan_extra, plan.extraMin) else "",
                                    color = Green, fontSize = 12.sp, fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        val bedChart = days.map { d ->
                            sleepTimes[d.toString()]?.first?.let { bedtimeShiftMin(it).toFloat() }
                        }
                        if (bedChart.count { it != null } >= 2) {
                            SectionTitle(stringResource(R.string.h3_sleep_bedtime_chart))
                            LineChart(
                                bedChart, readout, axis, Purple,
                                format = { clockText(1080 + it.roundToInt()) },
                                zeroBased = false, height = 100.dp,
                                contentDescription = stringResource(R.string.h3_sleep_bedtime_a11y)
                            )
                        }
                    }
                    HorizontalDivider()
                    val sleepChart = if (range >= 30) weeklyBuckets(ctx, days, sleepHours) else Triple(sleepHours, readout, axis)
                    SectionTitle(stringResource(R.string.health_sleep_duration, hm(sleepGoal.toLong())) + if (range >= 30) stringResource(R.string.health_weekly_avg) else "")
                    LineChart(
                        sleepChart.first, sleepChart.second, sleepChart.third, Purple,
                        format = { hm((it * 60).roundToInt().toLong()) }, goal = sleepGoal / 60f,
                        contentDescription = stringResource(R.string.a11y_chart_sleep)
                    )
                    val logged = sleepChart.first.filterNotNull()
                    if (logged.isNotEmpty()) {
                        val avg = hm((logged.average() * 60).roundToInt().toLong())
                        Text(
                            stringResource(
                                if (range >= 30) R.string.health_average_weeks else R.string.health_average_nights,
                                avg, logged.size
                            ),
                            color = Muted, fontSize = 12.sp
                        )
                    }
                }
            }

            // ---- Activity ----
            item {
                AppCard(stringResource(R.string.health_activity), Green) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Ring(
                            (td?.steps ?: 0L) / stepGoal.toFloat(), Green, Modifier.size(104.dp), 12.dp,
                            contentDescription = stringResource(R.string.a11y_steps_of_goal, td?.steps ?: 0L, stepGoal)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("%,d".format(td?.steps ?: 0L), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                Text(stringResource(R.string.health_steps_today), color = Muted, fontSize = 10.sp)
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val burnedTotal = (td?.kcalBurned ?: 0.0).roundToInt()
                            Stat(stringResource(R.string.h2_burned_total), stringResource(R.string.health_kcal_value, burnedTotal))
                            if (basalToday != null && burnedTotal > 0) {
                                Stat(stringResource(R.string.h2_burned_basal), stringResource(R.string.health_kcal_value, basalToday))
                                Stat(
                                    stringResource(R.string.h2_burned_active),
                                    stringResource(R.string.health_kcal_value, (burnedTotal - basalToday).coerceAtLeast(0))
                                )
                            }
                            Stat(
                                stringResource(R.string.health_heart_rate),
                                if ((td?.avgHr ?: 0L) > 0) stringResource(R.string.health_hr_avg, td?.avgHr ?: 0L, td?.minHr ?: 0L, td?.maxHr ?: 0L) else "—"
                            )
                        }
                    }
                    Text(stringResource(R.string.h2_burned_note), color = Muted, fontSize = 10.sp)
                    HorizontalDivider()
                    val stepChart = if (range >= 30) weeklyBuckets(ctx, days, steps) else Triple(steps, readout, axis)
                    SectionTitle(stringResource(R.string.health_steps_goal, "%,d".format(stepGoal)) + if (range >= 30) stringResource(R.string.health_weekly_avg) else "")
                    LineChart(
                        stepChart.first, stepChart.second, stepChart.third, Green,
                        format = { ctx.getString(R.string.health_steps_unit, "%,d".format(it.roundToInt())) }, goal = stepGoal.toFloat(),
                        contentDescription = stringResource(R.string.a11y_chart_steps)
                    )
                    val logged = stepChart.first.filterNotNull()
                    if (logged.isNotEmpty()) {
                        Text(
                            stringResource(
                                if (range >= 30) R.string.health_avg_steps_weekday else R.string.health_avg_steps_day,
                                "%,d".format(logged.average().roundToInt())
                            ),
                            color = Muted, fontSize = 12.sp
                        )
                    }
                }
            }

            // ---- Body ----
            item {
                val zone = ZoneId.systemDefault()
                val byDay = body.filter { it.weightKg != null }
                    .groupBy { Instant.ofEpochMilli(it.ts).atZone(zone).toLocalDate() }
                    .mapValues { (_, l) -> l.maxByOrNull { it.ts }!!.weightKg!!.toFloat() }
                val fatByDay = body.filter { it.fatPct != null }
                    .groupBy { Instant.ofEpochMilli(it.ts).atZone(zone).toLocalDate() }
                    .mapValues { (_, l) -> l.maxByOrNull { it.ts }!!.fatPct!!.toFloat() }
                val span = range
                val spanDays = days
                val weights = spanDays.map { byDay[it] }
                val fats = spanDays.map { fatByDay[it] }
                // Waist circumference overlaid on the weight chart, muscle mass as its own trend.
                val waistByDay = measurements.filter { it.waistCm > 0.0 }
                    .groupBy { it.date }.mapValues { (_, l) -> l.maxByOrNull { it.ts }!!.waistCm.toFloat() }
                val waists = spanDays.map { waistByDay[it.toString()] }
                val showWaist = waists.count { it != null } >= 2
                val muscleByDay = body.filter { it.muscleKg != null }
                    .groupBy { Instant.ofEpochMilli(it.ts).atZone(zone).toLocalDate() }
                    .mapValues { (_, l) -> l.maxByOrNull { it.ts }!!.muscleKg!!.toFloat() }
                val muscles = spanDays.map { muscleByDay[it] }
                val latest = body.firstOrNull { it.weightKg != null }
                val earliestWeight = body.lastOrNull { it.weightKg != null }?.weightKg
                val fat = body.firstOrNull { it.fatPct != null }
                val muscle = body.firstOrNull { it.muscleKg != null }
                AppCard(stringResource(R.string.health_body), Blue) {
                    if (latest == null) Text(stringResource(R.string.health_no_weight), color = Muted, fontSize = 13.sp)
                    else {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            Stat(stringResource(R.string.health_weight), "%.1f kg".format(latest.weightKg))
                            if (fat != null) Stat(stringResource(R.string.health_body_fat), "%.1f %%".format(fat.fatPct))
                            if (muscle != null) Stat(stringResource(R.string.en_muscle), "%.1f kg".format(muscle.muscleKg))
                        }
                        // Derived body values from existing data: lean mass (weight + body fat) and waist-to-height ratio.
                        leanBodyMassKg(latest.weightKg, fat?.fatPct)?.let { lean ->
                            Text(stringResource(R.string.fh_lean_mass, "%.1f".format(lean)), color = Muted, fontSize = 12.sp)
                        }
                        val waistLatest = measurements.firstOrNull { it.waistCm > 0.0 }
                        waistToHeightRatio(waistLatest?.waistCm, heightCm)?.let { whtr ->
                            val cat = when (whtrCategory(whtr)) {
                                WhtrCategory.LOW -> stringResource(R.string.fh_whtr_low)
                                WhtrCategory.HEALTHY -> stringResource(R.string.fh_whtr_healthy)
                                WhtrCategory.INCREASED -> stringResource(R.string.fh_whtr_increased)
                                WhtrCategory.HIGH -> stringResource(R.string.fh_whtr_high)
                            }
                            Text(stringResource(R.string.fh_whtr_value, "%.2f".format(whtr), cat), color = Blue, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                        val height = heightCm
                        val bmiValue = bmi(latest.weightKg, height)
                        if (bmiValue != null && height != null) {
                            val cat = when (bmiCategory(bmiValue)) {
                                BmiCategory.UNDERWEIGHT -> stringResource(R.string.health_bmi_underweight)
                                BmiCategory.NORMAL -> stringResource(R.string.health_bmi_normal)
                                BmiCategory.OVERWEIGHT -> stringResource(R.string.health_bmi_overweight)
                                BmiCategory.OBESE -> stringResource(R.string.health_bmi_obese)
                            }
                            Text(
                                stringResource(R.string.health_bmi_value, stringResource(R.string.health_bmi) + " " + "%.1f".format(bmiValue), cat),
                                color = Blue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                            )
                            healthyWeightRange(height)?.let { r ->
                                Text(
                                    stringResource(R.string.health_bmi_range, height, "%.1f".format(r.start), "%.1f".format(r.endInclusive)),
                                    color = Muted, fontSize = 12.sp
                                )
                            }
                        }
                        LineChart(
                            weights, readout, axis, Blue,
                            format = { "%.1f kg".format(it) }, zeroBased = false,
                            secondValues = if (showWaist) waists else null, secondColor = Pink,
                            secondFormat = { "%.1f cm".format(it) },
                            name = if (showWaist) stringResource(R.string.h2_chart_weight) else null,
                            secondName = if (showWaist) stringResource(R.string.h2_chart_waist) else null
                        )
                        if (muscles.count { it != null } >= 2) {
                            SectionTitle(stringResource(R.string.h2_muscle_trend))
                            LineChart(
                                muscles, readout, axis, Purple,
                                format = { "%.1f kg".format(it) }, zeroBased = false, height = 110.dp
                            )
                        }
                        val first = weights.firstOrNull { it != null }
                        val last = weights.lastOrNull { it != null }
                        if (first != null && last != null) Text(
                            stringResource(R.string.health_weight_change, "%+.1f".format(last - first), span),
                            color = Muted, fontSize = 12.sp
                        )
                        if (trend != null) Text(
                            stringResource(R.string.health_weight_trend, String.format(Locale.getDefault(), "%+.1f", trend.perWeekKg)),
                            color = Muted, fontSize = 12.sp
                        )
                        val ff = fats.firstOrNull { it != null }
                        val lf = fats.lastOrNull { it != null }
                        if (ff != null && lf != null && fats.count { it != null } >= 2)
                            Text(
                                stringResource(R.string.health_fat_change, "%+.1f".format(lf - ff), span),
                                color = Muted, fontSize = 12.sp
                            )
                        val goal = weightGoal
                        if (goal != null) {
                            val start = earliestWeight ?: latest.weightKg!!
                            val cur = latest.weightKg!!
                            val dir = when { goal < start - 0.05 -> -1; goal > start + 0.05 -> 1; else -> 0 }
                            val total = abs(goal - start)
                            val toGo = abs(goal - cur)
                            val reached = toGo < 0.05
                            // Passed the goal (e.g. 78 kg while cutting to 80 kg) is shown separately, never as "to go".
                            val passed = !reached && ((dir < 0 && cur < goal) || (dir > 0 && cur > goal))
                            val done = when {
                                reached || passed -> 1f
                                dir == 0 -> 0f
                                else -> (((cur - start) * dir) / total).coerceIn(0.0, 1.0).toFloat()
                            }
                            HorizontalDivider()
                            Text(
                                stringResource(R.string.health_goal_summary, "%.1f".format(start), "%.1f".format(goal)),
                                fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                            )
                            LinearProgressIndicator(
                                progress = { done }, modifier = Modifier.fillMaxWidth().height(6.dp),
                                color = if (reached || passed) Green else Blue, trackColor = Blue.copy(alpha = 0.16f),
                                strokeCap = StrokeCap.Round, drawStopIndicator = {}
                            )
                            Text(
                                when {
                                    reached -> stringResource(R.string.health_goal_reached)
                                    passed -> stringResource(R.string.r2h_goal_exceeded, "%.1f".format(toGo))
                                    else -> stringResource(R.string.health_goal_progress, "%.1f".format(toGo))
                                },
                                color = if (reached || passed) Green else Muted, fontSize = 12.sp
                            )
                            val eta = trend?.daysToGoal
                            if (!reached && !passed && eta != null && eta > 0) {
                                Text(
                                    if (eta < 14) pluralStringResource(R.plurals.health_goal_eta_days, eta, eta)
                                    else {
                                        val weeks = ((eta + 6) / 7).coerceAtLeast(1)
                                        pluralStringResource(R.plurals.health_goal_eta_weeks, weeks, weeks)
                                    },
                                    color = Green, fontSize = 12.sp
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = { showWeight = true }) { Text(stringResource(R.string.health_add_weight)) }
                        if (latest != null) TextButton(onClick = { showGoal = true }) {
                            Text(stringResource(if (weightGoal == null) R.string.health_set_goal else R.string.health_edit_goal))
                        }
                    }
                    TextButton(onClick = { showHeight = true }, contentPadding = PaddingValues(0.dp)) {
                        Text(
                            stringResource(if (heightCm == null) R.string.health_height_button_set else R.string.health_height_button_edit) +
                                if (heightCm != null) " ($heightCm cm)" else "",
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
        // ---- Optional progress photos (local only) ----
        item { ProgressPhotosCard(vm) }
        // ---- One tap reveals the secondary health cards (vitals, balance, heart rate, measurements, calculator) ----
        item {
            val label = stringResource(if (showMore) R.string.dash_more_hide else R.string.health_section_more)
            AppCard(label, Muted, onClick = { showMore = !showMore }) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Icon(if (showMore) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = Muted, modifier = Modifier.size(20.dp))
                }
            }
        }
        if (showMore) {
            // ---- Recovery vitals from Health Connect: HRV, SpO2, breathing rate, resting heart rate ----
            item { VitalsCard(vm, daily) }
            // ---- Today: eaten vs. burned ----
            item {
                AppCard(stringResource(R.string.en_balance_title), Orange) {
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Stat(stringResource(R.string.en_eaten), stringResource(R.string.health_kcal_value, eatenToday.roundToInt()))
                        Stat(stringResource(R.string.en_burned), stringResource(R.string.health_kcal_value, burnedToday))
                        Stat(
                            stringResource(R.string.en_diff),
                            if (burnedToday > 0 || eatenToday > 0) "%+,d kcal".format((eatenToday - burnedToday).roundToInt()) else "\u2014"
                        )
                    }
                    Text(stringResource(R.string.en_balance_note), color = Muted, fontSize = 11.sp)
                }
            }
            if (insight != null) item {
                AppCard(stringResource(R.string.health_trend_insight), Blue) {
                    Text(insight, style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.health_trend_note), color = Muted, fontSize = 11.sp)
                }
            }
            // ---- Heart rate ----
            item {
                AppCard(stringResource(R.string.health_lowest_hr), Pink) {
                    val hrChart = if (range >= 30) weeklyBuckets(ctx, days, lowHr) else Triple(lowHr, readout, axis)
                    if (range >= 30) Text(stringResource(R.string.health_hr_weekly_avg).trim(), color = Muted, fontSize = 11.sp)
                    LineChart(
                        hrChart.first, hrChart.second, hrChart.third, Pink,
                        format = { ctx.getString(R.string.health_bpm_value, it.roundToInt()) },
                        zeroBased = false, height = 110.dp, contentDescription = stringResource(R.string.a11y_chart_hr)
                    )
                    val logged = hrChart.first.filterNotNull()
                    if (logged.isNotEmpty()) Text(
                        stringResource(R.string.health_avg_bpm_note, logged.average().roundToInt()),
                        color = Muted, fontSize = 12.sp
                    )
                }
            }
            // ---- Body measurements ----
            item {
                MeasurementsCard(
                    measurements, days, readout, axis, range,
                    onAdd = { showMeasurement = true },
                    onDelete = { vm.deleteMeasurement(it) }
                )
            }
            item {
                val waterByDay = remember(recentWater) {
                    recentWater.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.amountMl }.toFloat() }
                }
                val waterValues = days.map { waterByDay[it.toString()] }
                val waterChart = if (range >= 30) weeklyBuckets(ctx, days, waterValues) else Triple(waterValues, readout, axis)
                AppCard(stringResource(R.string.r2h_water_history_title), Blue) {
                    LineChart(
                        waterChart.first, waterChart.second, waterChart.third, Blue,
                        format = { ctx.getString(R.string.r2h_water_value, it.roundToInt()) },
                        goal = waterGoal.toFloat(), zeroBased = true, height = 110.dp,
                        contentDescription = stringResource(R.string.r2h_water_history_title)
                    )
                    val logged = waterChart.first.filterNotNull()
                    if (logged.isNotEmpty()) {
                        Text(
                            stringResource(R.string.r2h_water_avg, "%,d".format(logged.average().roundToInt()) + " ml", logged.size),
                            color = Muted, fontSize = 12.sp
                        )
                    }
                }
            }
            item {
                AppCard(stringResource(R.string.r2h_adaptive_title), Orange) {
                    val a = adaptive
                    if (a != null) {
                        Text(stringResource(R.string.r2h_adaptive_value, a.tdeeKcal), fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                        Text(
                            stringResource(R.string.r2h_adaptive_note, a.days) + " · " +
                                stringResource(R.string.r2h_adaptive_trend, String.format(Locale.getDefault(), "%+.1f", a.perWeekKg)),
                            color = Muted, fontSize = 11.sp
                        )
                    } else {
                        Text(stringResource(R.string.r2h_adaptive_missing), color = Muted, fontSize = 12.sp)
                    }
                }
            }
            if (wellbeing.size >= 2) item {
                AppCard(stringResource(R.string.r2h_wellbeing_history_title), Blue) {
                    WellbeingTrendRow(stringResource(R.string.r2h_wellbeing_energy), wellbeing.takeLast(14).map { it.energy.toFloat() }, Green)
                    WellbeingTrendRow(stringResource(R.string.r2h_wellbeing_mood), wellbeing.takeLast(14).map { it.mood.toFloat() }, Blue)
                    WellbeingTrendRow(stringResource(R.string.r2h_wellbeing_stress), wellbeing.takeLast(14).map { it.stress.toFloat() }, Orange)
                }
            }
            item { TargetCalculatorCard(vm) }
        }
    }

    if (showWeight) WeightDialog(onDismiss = { showWeight = false }) { kg, fat, muscle -> vm.addWeight(kg, fat, muscle) }
    if (showGoal) WeightGoalDialog(weightGoal, onDismiss = { showGoal = false }) { kg -> vm.saveWeightGoal(kg) }
    if (showHeight) {
        var v by remember { mutableStateOf(heightCm?.toString() ?: "") }
        val parsed = v.toIntOrNull()
        val valid = parsed != null && parsed in 100..250
        AppSheet(
            title = stringResource(R.string.health_height_title), onDismiss = { showHeight = false },
            confirmEnabled = valid,
            onConfirm = { if (valid) vm.saveHeight(parsed) }
        ) {
            NumField(stringResource(R.string.health_height_label), v, Modifier.fillMaxWidth()) { v = it }
            // An empty or invalid field never clears the saved height silently.
            Text(
                if (v.isNotBlank() && !valid) stringResource(R.string.r2h_height_invalid) else stringResource(R.string.health_height_hint),
                color = if (v.isNotBlank() && !valid) Warn else Muted, fontSize = 12.sp
            )
        }
    }
    if (showMeasurement) MeasurementSheet(vm, onDismiss = { showMeasurement = false })
}
