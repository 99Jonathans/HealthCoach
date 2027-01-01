package com.example.healthcoach.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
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
import com.example.healthcoach.R
import com.example.healthcoach.data.Fast
import com.example.healthcoach.data.fastGoalText
import com.example.healthcoach.data.fastStats
import com.example.healthcoach.data.parseFastDateTime
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

private val FAST_PRESETS = listOf(720 to "12:12", 840 to "14:10", 960 to "16:8", 1080 to "18:6", 1200 to "20:4")

private fun hms(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.ROOT, "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
}

@Composable
private fun durText(min: Long): String =
    if (min >= 60) stringResource(R.string.data_fast_duration_h, (min / 60).toInt(), (min % 60).toInt())
    else stringResource(R.string.data_fast_duration_m, min.toInt())

@Composable
private fun timeLabel(ts: Long): String =
    DateFormat.getTimeFormat(LocalContext.current).format(Date(ts))

private fun dateLabel(ts: Long): String =
    SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMM"), Locale.getDefault()).format(Date(ts))

/** Intermittent fasting timer: start/stop a fast with a goal (14:10, 16:8, 18:6) and recent history. */
@Composable
fun FastingCard(
    active: Fast?, history: List<Fast>, goalMin: Int,
    onStart: () -> Unit, onEnd: () -> Unit, onGoal: (Int) -> Unit, onDelete: (Fast) -> Unit,
    onEdit: ((Fast, Long, Long?) -> Unit)? = null,
    onAddManual: ((Long, Long?) -> Unit)? = null,
    today: LocalDate = LocalDate.now()
) {
    // Ticks once per second only while a fast is running and the card is on screen in the foreground.
    val now = rememberStartedClock(1000L, active != null)
    var showAllHistory by remember { mutableStateOf(false) }
    var showCustom by remember { mutableStateOf(false) }
    var deleteFor by remember { mutableStateOf<Fast?>(null) }
    var editFor by remember { mutableStateOf<Fast?>(null) }
    var statsDays by remember { mutableIntStateOf(30) }
    var addManual by remember { mutableStateOf(false) }
    val isCustomGoal = FAST_PRESETS.none { it.first == goalMin }
    AppCard(stringResource(R.string.nut_fast_title), Purple) {
        if (active == null) {
            Text(stringResource(R.string.nut_fast_sub), color = Muted, fontSize = 13.sp)
            val presetRows = FAST_PRESETS.chunked(3)
            presetRows.forEachIndexed { idx, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (min, label) ->
                        FilterChip(selected = goalMin == min, onClick = { onGoal(min) }, label = { Text(label) })
                    }
                    if (idx == presetRows.lastIndex) {
                        FilterChip(
                            selected = isCustomGoal,
                            onClick = { showCustom = true },
                            label = { Text(if (isCustomGoal) String.format(Locale.ROOT, "%d:%02d", goalMin / 60, goalMin % 60) else stringResource(R.string.nut_fast_custom)) }
                        )
                    }
                }
            }
            FilledTonalButton(onClick = onStart, Modifier.fillMaxWidth()) { Text(stringResource(R.string.nut_fast_start)) }
            if (onAddManual != null) TextButton(
                onClick = { addManual = true }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(4.dp)
            ) { Text(stringResource(R.string.r2_fast_add), fontSize = 12.sp) }
            if (history.isEmpty()) {
                Text(stringResource(R.string.nut_fast_none), color = Muted, fontSize = 12.sp)
            } else {
                SectionTitle(stringResource(R.string.nut_fast_recent))
                history.take(if (showAllHistory) 100 else 3).forEach { f ->
                    val mins = f.endTs?.let { ((it - f.startTs) / 60000).coerceAtLeast(0) } ?: 0
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.nut_fast_history_item, durText(mins), dateLabel(f.startTs)),
                            Modifier.weight(1f), fontSize = 13.sp
                        )
                        if (onEdit != null) IconButton(onClick = { editFor = f }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Edit, stringResource(R.string.n2_fast_edit), tint = Muted, modifier = Modifier.size(15.dp))
                        }
                        IconButton(onClick = { deleteFor = f }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Close, stringResource(R.string.nut_fast_delete), tint = Muted, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                if (history.size > 3) {
                    TextButton(onClick = { showAllHistory = !showAllHistory }, contentPadding = PaddingValues(0.dp)) {
                        Text(
                            if (showAllHistory) stringResource(R.string.nut_fast_show_less)
                            else stringResource(R.string.nut_fast_show_all, history.size),
                            fontSize = 13.sp
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(7, 14, 30).forEach { d ->
                        FilterChip(selected = statsDays == d, onClick = { statsDays = d }, label = { Text(stringResource(R.string.r2_fast_stats_days, d), fontSize = 11.sp) })
                    }
                }
                val stats = remember(history, statsDays) { fastStats(history, System.currentTimeMillis(), statsDays) }
                if (stats.completed > 0) {
                    SectionTitle(stringResource(R.string.nut_fast_stats_title))
                    Text(
                        stringResource(R.string.nut_fast_stats_avg, durText(stats.avgMin.toLong()), durText(stats.longestMin.toLong())),
                        fontSize = 13.sp
                    )
                    Text(
                        stringResource(R.string.nut_fast_stats_goals, stats.goalHits, stats.completed),
                        color = Muted, fontSize = 12.sp
                    )
                }
            }
        } else {
            val elapsedMs = (now - active.startTs).coerceAtLeast(0)
            val elapsedMin = elapsedMs / 60000
            val reached = elapsedMin >= active.goalMin
            val remainingMs = (active.goalMin * 60000L - elapsedMs).coerceAtLeast(0)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Ring(
                    if (active.goalMin > 0) elapsedMs.toFloat() / (active.goalMin * 60000f) else 0f,
                    if (reached) Green else Purple, Modifier.size(112.dp), 12.dp,
                    contentDescription = stringResource(R.string.a11y_fast_progress, hms(elapsedMs), fastGoalText(active.goalMin))
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(hms(elapsedMs), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.nut_fast_goal_value, fastGoalText(active.goalMin)), color = Muted, fontSize = 11.sp)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (reached) stringResource(R.string.nut_fast_goal_reached)
                        else stringResource(R.string.nut_fast_remaining, hms(remainingMs)),
                        fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        color = if (reached) Green else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        stringResource(R.string.nut_fast_started_at, timeLabel(active.startTs)),
                        color = Muted, fontSize = 12.sp
                    )
                }
            }
            OutlinedButton(onClick = onEnd, Modifier.fillMaxWidth()) { Text(stringResource(R.string.nut_fast_end)) }
            if (onEdit != null) TextButton(
                onClick = { editFor = active }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(4.dp)
            ) { Text(stringResource(R.string.n2_fast_edit), fontSize = 12.sp) }
        }
    }
    editFor?.let { f ->
        if (onEdit != null) {
            var startShift by remember(f.id) { mutableLongStateOf(0L) }
            var endShift by remember(f.id) { mutableLongStateOf(0L) }
            val running = f.endTs == null
            val start = f.startTs + startShift * 60000L
            val end = if (running) null else (f.endTs ?: f.startTs) + endShift * 60000L
            val valid = end == null || end > start
            AlertDialog(
                onDismissRequest = { editFor = null },
                title = { Text(stringResource(R.string.n2_fast_edit_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.n2_fast_edit_hint), color = Muted, fontSize = 12.sp)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.n2_fast_start_label), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("${dateLabel(start)} · ${timeLabel(start)}", fontSize = 14.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(-60L to "−1 h", -15L to "−15 min", 15L to "+15 min", 60L to "+1 h").forEach { (d, label) ->
                                    OutlinedButton(
                                        onClick = { startShift += d }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                        modifier = Modifier.weight(1f)
                                    ) { Text(label, fontSize = 10.5.sp, maxLines = 1) }
                                }
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.n2_fast_end_label), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            if (end == null) Text(stringResource(R.string.n2_fast_running), color = Purple, fontSize = 14.sp)
                            else {
                                Text("${dateLabel(end)} · ${timeLabel(end)}", fontSize = 14.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(-60L to "−1 h", -15L to "−15 min", 15L to "+15 min", 60L to "+1 h").forEach { (d, label) ->
                                        OutlinedButton(
                                            onClick = { endShift += d }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                            modifier = Modifier.weight(1f)
                                        ) { Text(label, fontSize = 10.5.sp, maxLines = 1) }
                                    }
                                }
                            }
                        }
                        if (!valid) Text(stringResource(R.string.n2_fast_edit_invalid), color = Warn, fontSize = 12.sp)
                    }
                },
                confirmButton = {
                    TextButton(enabled = valid, onClick = { onEdit.invoke(f, start, end); editFor = null }) {
                        Text(stringResource(R.string.common_save))
                    }
                },
                dismissButton = { TextButton(onClick = { editFor = null }) { Text(stringResource(R.string.common_cancel)) } }
            )
        }
    }
    if (addManual && onAddManual != null) {
        val yesterday = today.minusDays(1).toString()
        val todayDate = today.toString()
        // Defaults follow midnight while the manual-entry dialog is open.
        var startDate by remember(todayDate) { mutableStateOf(yesterday) }
        var startTime by rememberSaveable { mutableStateOf("20:00") }
        var endDate by remember(todayDate) { mutableStateOf(todayDate) }
        var endTime by rememberSaveable { mutableStateOf("12:00") }
        val startTs = parseFastDateTime(startDate, startTime)
        val endBlank = endDate.isBlank() && endTime.isBlank()
        val endTs = if (endBlank) null else parseFastDateTime(endDate, endTime)
        val valid = startTs != null && (endBlank || (endTs != null && endTs > startTs))
        val badInput = startTs == null || (!endBlank && endTs == null)
        AlertDialog(
            onDismissRequest = { addManual = false },
            title = { Text(stringResource(R.string.r2_fast_add_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.r2_fast_add_hint), color = Muted, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(startDate, { startDate = it.take(10) }, Modifier.weight(1.3f), singleLine = true, label = { Text(stringResource(R.string.r2_fast_start_date), fontSize = 10.sp) })
                        OutlinedTextField(startTime, { startTime = it.take(5) }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.r2_fast_start_time), fontSize = 10.sp) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(endDate, { endDate = it.take(10) }, Modifier.weight(1.3f), singleLine = true, label = { Text(stringResource(R.string.r2_fast_end_date), fontSize = 10.sp) })
                        OutlinedTextField(endTime, { endTime = it.take(5) }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.r2_fast_end_time), fontSize = 10.sp) })
                    }
                    if (badInput) Text(stringResource(R.string.r2_fast_time_invalid), color = Warn, fontSize = 11.sp)
                    else if (!valid) Text(stringResource(R.string.r2_fast_invalid), color = Warn, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = { onAddManual.invoke(startTs!!, endTs); addManual = false }) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = { TextButton(onClick = { addManual = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
    deleteFor?.let { f ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text(stringResource(R.string.nut_fast_delete_confirm_title)) },
            text = { Text(stringResource(R.string.nut_fast_delete_confirm_text)) },
            confirmButton = {
                TextButton(onClick = { deleteFor = null; onDelete(f) }) {
                    Text(stringResource(R.string.common_delete), color = Warn)
                }
            },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
    if (showCustom) {
        var h by remember(goalMin) { mutableStateOf((goalMin / 60).toString()) }
        var m by remember(goalMin) { mutableStateOf((goalMin % 60).toString()) }
        val total = (h.toIntOrNull() ?: 0) * 60 + (m.toIntOrNull() ?: 0)
        AlertDialog(
            onDismissRequest = { showCustom = false },
            title = { Text(stringResource(R.string.nut_fast_custom_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumField(stringResource(R.string.nut_fast_hours), h, Modifier.weight(1f)) { h = it }
                        NumField(stringResource(R.string.nut_fast_minutes), m, Modifier.weight(1f)) { m = it }
                    }
                    Text(stringResource(R.string.nut_fast_custom_hint), color = Muted, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(enabled = total in 600..1440, onClick = { onGoal(total); showCustom = false }) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = { TextButton(onClick = { showCustom = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}
