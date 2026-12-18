package com.example.healthcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.data.parseWorkout
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs

/** Today tab: a calm high-level summary. Each card opens its detail tab. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(vm: MainViewModel, onNavigate: (Int) -> Unit, onOpenSettings: () -> Unit) {
    val daily by vm.daily.collectAsStateWithLifecycle()
    val body by vm.body.collectAsStateWithLifecycle()
    val workouts by vm.allWorkouts.collectAsStateWithLifecycle()
    val food by vm.food.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val lastSync by vm.lastSyncMs.collectAsStateWithLifecycle()
    val targets by vm.targets.collectAsStateWithLifecycle()
    val streak by vm.streak.collectAsStateWithLifecycle()
    val briefing by vm.briefing.collectAsStateWithLifecycle()
    val briefingLoading by vm.briefingLoading.collectAsStateWithLifecycle()
    val briefingError by vm.briefingError.collectAsStateWithLifecycle()
    val syncStep by vm.syncStep.collectAsStateWithLifecycle()
    val reports by vm.reports.collectAsStateWithLifecycle()
    val reportLoading by vm.reportLoading.collectAsStateWithLifecycle()
    var showReports by remember { mutableStateOf(false) }

    val ctx = LocalContext.current
    var batteryOk by remember { mutableStateOf(batteryOptimizationIgnored(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { batteryOk = batteryOptimizationIgnored(ctx) }

    val today = LocalDate.now()
    val todayStr = today.toString()
    val td = daily.firstOrNull { it.date == todayStr }
    val lastSleep = daily.firstOrNull { it.sleepMin > 0 } // list is newest first
    val todays = workouts.filter { it.date == todayStr }
    val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
    val weekSessions = workouts.count { it.date >= weekStart }
    val weight = body.firstOrNull { it.weightKg != null }?.weightKg

    val hour = LocalTime.now().hour
    val greeting = when { hour < 12 -> "Good morning"; hour < 18 -> "Good afternoon"; else -> "Good evening" }
    val syncText = if (syncing) (if (syncStep.isBlank()) "Syncing\u2026" else "Syncing \u00B7 $syncStep") else if (lastSync > 0)
        "Synced " + Instant.ofEpochMilli(lastSync).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
    else "Not synced yet"
    val hasProblem = status.contains("\u2717") || status.contains("expired")

    val eaten = food.sumOf { it.kcal }
    val prot = food.sumOf { it.protein }
    val carbs = food.sumOf { it.carbs }
    val fat = food.sumOf { it.fat }
    val fiber = food.sumOf { it.fiber }

    PullToRefreshBox(isRefreshing = syncing, onRefresh = { vm.sync() }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Green.copy(alpha = 0.16f), Color.Transparent)), RoundedCornerShape(24.dp))
                        .padding(12.dp)
                ) {
                    ScreenHeader(
                        greeting, today.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")) + " \u00B7 " + syncText
                    ) {
                        if (streak >= 2) AssistChip(onClick = {}, label = { Text("\uD83D\uDD25 $streak", fontSize = 12.sp) })
                        if (syncing) CircularProgressIndicator(Modifier.padding(horizontal = 12.dp).size(22.dp), strokeWidth = 2.dp)
                        else IconButton(onClick = { vm.sync() }) { Icon(Icons.Filled.Refresh, "Sync") }
                        IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, "Sources & settings") }
                    }
                    if (hasProblem && !syncing)
                        Text(status.substringAfter("\u2014").trim(), color = Warn, fontSize = 11.sp, maxLines = 2)
                }
            }
            if (!batteryOk) item {
                Card(
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Warn.copy(alpha = 0.14f))
                ) {
                    Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("\u26A0 Background sync may be killed by HyperOS", Modifier.weight(1f), fontSize = 13.sp, color = Warn)
                        TextButton(onClick = onOpenSettings) { Text("Fix") }
                    }
                }
            }

            // AI briefing
            item {
                AppCard(
                    "COACH BRIEFING", Green, enterIndex = 0,
                    trailing = {
                        if (briefing != null && !briefingLoading)
                            IconButton(onClick = { vm.loadBriefing() }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Filled.Refresh, "Refresh briefing", tint = Muted, modifier = Modifier.size(18.dp))
                            }
                    }
                ) {
                    when {
                        briefingLoading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Reading your sleep, training and food\u2026", color = Muted, fontSize = 13.sp)
                        }
                        briefingError != null -> {
                            Text("\u26A0 $briefingError", color = Warn, fontSize = 13.sp)
                            FilledTonalButton(onClick = { vm.loadBriefing() }) { Text("Retry") }
                        }
                        briefing != null -> Text(briefing.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                        else -> {
                            Text("A 20-second summary of your recovery, today's training and nutrition focus.", color = Muted, fontSize = 13.sp)
                            FilledTonalButton(onClick = { vm.loadBriefing() }) { Text("Get my briefing") }
                        }
                    }
                }
            }

            // Weekly AI report
            item {
                AppCard("REPORTS", Purple, enterIndex = 1) {
                    val latest = reports.firstOrNull { it.kind != "daily" }
                    if (latest != null) {
                        Text(
                            (if (latest.kind == "monthly") "Monthly report\n" else "Weekly report\n") + latest.text,
                            maxLines = 6, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        Text("A full review of your last 7 days: sleep, training, nutrition & water, plus 3 goals for next week. Monthly reports show the bigger trend.", color = Muted, fontSize = 13.sp)
                    }
                    if (reportLoading) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("Analysing your data\u2026", color = Muted, fontSize = 13.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = { vm.generateReport() }, enabled = !reportLoading) { Text("Weekly") }
                        FilledTonalButton(onClick = { vm.generateReport(monthly = true) }, enabled = !reportLoading) { Text("Monthly") }
                        if (reports.isNotEmpty()) TextButton(onClick = { showReports = true }) { Text("All (${reports.size})") }
                    }
                }
            }

            // Calories ring
            item {
                val over = targets.kcal > 0 && eaten > targets.kcal
                AppCard("CALORIES", Pink, onClick = { onNavigate(1) }, enterIndex = 2) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        Ring(if (targets.kcal > 0) eaten.toFloat() / targets.kcal else 0f, if (over) Warn else Pink, Modifier.size(116.dp), 13.dp) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                AnimatedNumber(eaten, 24.sp)
                                Text(if (targets.kcal > 0) "of ${targets.kcal}" else "kcal", color = Muted, fontSize = 11.sp)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            MacroBar("Protein", prot, targets.protein, Blue)
                            MacroBar("Carbs", carbs, targets.carbs, Orange)
                            MacroBar("Fat", fat, targets.fat, Purple)
                            MacroBar("Fiber", fiber, 30, Green)
                        }
                    }
                    Text(
                        when {
                            targets.kcal == 0 -> "Set your daily targets in the Nutrition tab"
                            over -> "${abs(targets.kcal - eaten)} kcal over today's target"
                            else -> "${targets.kcal - eaten} kcal left today"
                        },
                        color = Muted, fontSize = 12.sp
                    )
                }
            }

            // Today's workout
            item {
                AppCard("TODAY'S WORKOUT", Orange, onClick = { onNavigate(2) }, enterIndex = 3) {
                    if (todays.isEmpty()) {
                        Text("Rest day so far", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (weekSessions == 0) "No sessions this week yet \u2014 tap to log or import one"
                            else "$weekSessions session${if (weekSessions == 1) "" else "s"} this week",
                            color = Muted, fontSize = 13.sp
                        )
                    } else {
                        val w = todays.first()
                        val p = parseWorkout(w.description)
                        Text(w.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            Stat("Duration", if (w.durationMin > 0) "${w.durationMin} min" else "\u2014")
                            if (p.volume > 0) Stat("Volume", "%,d ${p.unit}".format(p.volume))
                            if (todays.size > 1) Stat("Sessions", "${todays.size}")
                        }
                    }
                }
            }

            // Last night's sleep
            item {
                AppCard("LAST NIGHT'S SLEEP", Purple, onClick = { onNavigate(3) }, enterIndex = 4) {
                    if (lastSleep == null) Text("No sleep recorded yet \u2014 wear your watch tonight", color = Muted, fontSize = 13.sp)
                    else {
                        val score = sleepScore(lastSleep)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Ring(score / 100f, scoreColor(score), Modifier.size(92.dp), 11.dp) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    AnimatedNumber(score, 24.sp)
                                    Text("score", color = Muted, fontSize = 10.sp)
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(hm(lastSleep.sleepMin), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                Text(scoreLabel(score), color = scoreColor(score), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                StackedBar(stageSlices(lastSleep))
                            }
                        }
                    }
                }
            }

            // Quick stats
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MiniStat("Steps", "%,d".format(td?.steps ?: 0L), Green, Modifier.weight(1f)) { onNavigate(3) }
                    MiniStat("Weight", weight?.let { "%.1f kg".format(it) } ?: "\u2014", Blue, Modifier.weight(1f)) { onNavigate(3) }
                    MiniStat("Readiness", readiness(daily, workouts)?.let { "${it.score}/100" } ?: "\u2014", Pink, Modifier.weight(1f)) { onNavigate(3) }
                }
            }
        }
    }

    if (showReports) ReportsDialog(reports, onDelete = { vm.deleteReport(it) }) { showReports = false }
}

@Composable
private fun MacroBar(label: String, value: Int, target: Int, color: Color) {
    Column {
        Row {
            Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(if (target > 0) "$value / $target g" else "$value g", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(3.dp))
        LinearProgressIndicator(
            progress = { if (target > 0) (value.toFloat() / target).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(6.dp), color = color, trackColor = color.copy(alpha = 0.16f),
            strokeCap = StrokeCap.Round
        )
    }
}

@Composable
private fun MiniStat(label: String, value: String, accent: Color, modifier: Modifier, onClick: () -> Unit) {
    Card(
        modifier.clickable(onClick = onClick), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Surf)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(label.uppercase(), color = accent, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(4.dp))
            Text(value, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}
