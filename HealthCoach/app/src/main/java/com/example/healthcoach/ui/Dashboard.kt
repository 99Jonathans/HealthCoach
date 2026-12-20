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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.data.parseWorkout
import com.example.healthcoach.data.weeklyRecap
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
    val weekFood by vm.weekFood.collectAsStateWithLifecycle()
    val weekWater by vm.weekWater.collectAsStateWithLifecycle()
    val waterGoal by vm.waterGoal.collectAsStateWithLifecycle()
    val sleepGoal by vm.sleepGoal.collectAsStateWithLifecycle()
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
    val greeting = stringResource(
        when { hour < 12 -> R.string.dash_greeting_morning; hour < 18 -> R.string.dash_greeting_afternoon; else -> R.string.dash_greeting_evening }
    )
    val syncText = if (syncing) {
        if (syncStep.isBlank()) stringResource(R.string.dash_syncing) else stringResource(R.string.dash_syncing_step, syncStep)
    } else if (lastSync > 0) {
        stringResource(
            R.string.dash_synced_at,
            Instant.ofEpochMilli(lastSync).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
        )
    } else stringResource(R.string.dash_not_synced)
    val hasProblem = status.contains("\u2717") || status.contains("expired")

    val eaten = food.sumOf { it.kcal }
    val prot = food.sumOf { it.protein }
    val carbs = food.sumOf { it.carbs }
    val fat = food.sumOf { it.fat }
    val fiber = food.sumOf { it.fiber }
    val recap = remember(weekFood, weekWater, workouts, daily, targets, waterGoal, todayStr) {
        weeklyRecap(today, weekFood, weekWater, workouts, daily, targets.protein, waterGoal)
    }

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
                        greeting, today.format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEEdMMMM"), java.util.Locale.getDefault())) + " \u00B7 " + syncText
                    ) {
                        if (streak >= 2) AssistChip(onClick = {}, label = { Text("\uD83D\uDD25 $streak", fontSize = 12.sp) })
                        if (syncing) CircularProgressIndicator(Modifier.padding(horizontal = 12.dp).size(22.dp), strokeWidth = 2.dp)
                        else IconButton(onClick = { vm.sync() }) { Icon(Icons.Filled.Refresh, stringResource(R.string.dash_sync)) }
                        IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, stringResource(R.string.ui_sources_settings)) }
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
                        Text(stringResource(R.string.dash_bg_warning), Modifier.weight(1f), fontSize = 13.sp, color = Warn)
                        TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.dash_fix)) }
                    }
                }
            }

            // In-tab AI coach
            item { InlineCoach(vm, "general", Green, onOpenFull = { onNavigate(4) }) }

            // AI briefing
            item {
                AppCard(
                    stringResource(R.string.dash_briefing_title), Green, enterIndex = 0,
                    trailing = {
                        if (briefing != null && !briefingLoading)
                            IconButton(onClick = { vm.loadBriefing() }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Filled.Refresh, stringResource(R.string.dash_refresh_briefing), tint = Muted, modifier = Modifier.size(18.dp))
                            }
                    }
                ) {
                    when {
                        briefingLoading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(stringResource(R.string.dash_briefing_loading), color = Muted, fontSize = 13.sp)
                        }
                        briefingError != null -> {
                            Text(stringResource(R.string.dash_briefing_error, briefingError.orEmpty()), color = Warn, fontSize = 13.sp)
                            FilledTonalButton(onClick = { vm.loadBriefing() }) { Text(stringResource(R.string.common_retry)) }
                        }
                        briefing != null -> Text(briefing.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                        else -> {
                            Text(stringResource(R.string.dash_briefing_empty), color = Muted, fontSize = 13.sp)
                            FilledTonalButton(onClick = { vm.loadBriefing() }) { Text(stringResource(R.string.dash_get_briefing)) }
                        }
                    }
                }
            }

            // Weekly AI report
            item {
                AppCard(stringResource(R.string.dash_reports_title), Purple, enterIndex = 1) {
                    val latest = reports.firstOrNull { it.kind != "daily" }
                    if (latest != null) {
                        Text(
                            stringResource(if (latest.kind == "monthly") R.string.dash_report_monthly else R.string.dash_report_weekly) + "\n" + latest.text,
                            maxLines = 6, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        Text(stringResource(R.string.dash_reports_empty), color = Muted, fontSize = 13.sp)
                    }
                    if (reportLoading) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.dash_analysing), color = Muted, fontSize = 13.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = { vm.generateReport() }, enabled = !reportLoading) { Text(stringResource(R.string.dash_weekly)) }
                        FilledTonalButton(onClick = { vm.generateReport(monthly = true) }, enabled = !reportLoading) { Text(stringResource(R.string.dash_monthly)) }
                        if (reports.isNotEmpty()) TextButton(onClick = { showReports = true }) { Text(stringResource(R.string.dash_all_reports, reports.size)) }
                    }
                }
            }

            // Week at a glance (offline, no AI)
            item {
                AppCard(stringResource(R.string.dash_recap_title), Blue, enterIndex = 2) {
                    if (!recap.hasAnyData) {
                        Text(stringResource(R.string.dash_recap_empty), color = Muted, fontSize = 13.sp)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            RecapCell(stringResource(R.string.dash_recap_logged), "${recap.loggedDays} / ${recap.days}", Green, Modifier.weight(1f))
                            RecapCell(stringResource(R.string.dash_recap_kcal), recap.avgKcal?.let { "%,d".format(it) } ?: "\u2014", Pink, Modifier.weight(1f))
                            RecapCell(stringResource(R.string.dash_recap_sleep), recap.avgSleepMin?.let { hm(it) } ?: "\u2014", Purple, Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            RecapCell(
                                stringResource(R.string.dash_recap_training),
                                if (recap.workoutCount == 0) "\u2014" else "${recap.workoutCount} \u00B7 ${recap.workoutMinutes} min",
                                Orange, Modifier.weight(1f)
                            )
                            RecapCell(
                                stringResource(R.string.dash_recap_protein),
                                if (recap.proteinTargetSet) "${recap.proteinHitDays} / ${recap.days}" else "\u2014",
                                Blue, Modifier.weight(1f)
                            )
                            RecapCell(stringResource(R.string.dash_recap_water), "${recap.waterGoalDays} / ${recap.days}", Green, Modifier.weight(1f))
                        }
                    }
                }
            }

            // Calories ring
            item {
                val over = targets.kcal > 0 && eaten > targets.kcal
                AppCard(stringResource(R.string.dash_calories_title), Pink, onClick = { onNavigate(1) }, enterIndex = 2) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        Ring(if (targets.kcal > 0) eaten.toFloat() / targets.kcal else 0f, if (over) Warn else Pink, Modifier.size(116.dp), 13.dp) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                AnimatedNumber(eaten, 24.sp)
                                Text(if (targets.kcal > 0) stringResource(R.string.dash_of_kcal, targets.kcal) else stringResource(R.string.dash_kcal), color = Muted, fontSize = 11.sp)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            MacroBar(stringResource(R.string.dash_protein), prot, targets.protein, Blue)
                            MacroBar(stringResource(R.string.dash_carbs), carbs, targets.carbs, Orange)
                            MacroBar(stringResource(R.string.dash_fat), fat, targets.fat, Purple)
                            MacroBar(stringResource(R.string.dash_fiber), fiber, 30, Green)
                        }
                    }
                    Text(
                        when {
                            targets.kcal == 0 -> stringResource(R.string.dash_set_targets_hint)
                            over -> stringResource(R.string.dash_kcal_over, abs(targets.kcal - eaten))
                            else -> stringResource(R.string.dash_kcal_left, targets.kcal - eaten)
                        },
                        color = Muted, fontSize = 12.sp
                    )
                }
            }

            // Today's workout
            item {
                AppCard(stringResource(R.string.dash_todays_workout), Orange, onClick = { onNavigate(2) }, enterIndex = 3) {
                    if (todays.isEmpty()) {
                        Text(stringResource(R.string.dash_rest_day), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (weekSessions == 0) stringResource(R.string.dash_no_sessions_week)
                            else pluralStringResource(R.plurals.dash_sessions_week, weekSessions, weekSessions),
                            color = Muted, fontSize = 13.sp
                        )
                    } else {
                        val w = todays.first()
                        val p = parseWorkout(w.description)
                        Text(w.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            Stat(stringResource(R.string.dash_stat_duration), if (w.durationMin > 0) "${w.durationMin} min" else "\u2014")
                            if (p.volume > 0) Stat(stringResource(R.string.dash_stat_volume), "%,d ${p.unit}".format(p.volume))
                            if (todays.size > 1) Stat(stringResource(R.string.dash_stat_sessions), "${todays.size}")
                        }
                    }
                }
            }

            // Last night's sleep
            item {
                AppCard(stringResource(R.string.dash_last_sleep), Purple, onClick = { onNavigate(3) }, enterIndex = 4) {
                    if (lastSleep == null) Text(stringResource(R.string.dash_no_sleep), color = Muted, fontSize = 13.sp)
                    else {
                        val score = sleepScore(lastSleep, sleepGoal.toLong())
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Ring(score / 100f, scoreColor(score), Modifier.size(92.dp), 11.dp) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    AnimatedNumber(score, 24.sp)
                                    Text(stringResource(R.string.dash_score), color = Muted, fontSize = 10.sp)
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(hm(lastSleep.sleepMin), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                Text(scoreLabel(ctx, score), color = scoreColor(score), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                StackedBar(stageSlices(ctx, lastSleep))
                            }
                        }
                    }
                }
            }

            // Quick stats
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MiniStat(stringResource(R.string.dash_steps), "%,d".format(td?.steps ?: 0L), Green, Modifier.weight(1f)) { onNavigate(3) }
                    MiniStat(stringResource(R.string.dash_weight), weight?.let { "%.1f kg".format(it) } ?: "\u2014", Blue, Modifier.weight(1f)) { onNavigate(3) }
                    MiniStat(stringResource(R.string.dash_readiness), readiness(ctx, daily, workouts, sleepGoal.toLong())?.let { "${it.score}/100" } ?: "\u2014", Pink, Modifier.weight(1f)) { onNavigate(3) }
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
            strokeCap = StrokeCap.Round, drawStopIndicator = {}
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

@Composable
private fun RecapCell(label: String, value: String, accent: Color, modifier: Modifier) {
    Column(modifier) {
        Text(label.uppercase(), color = accent, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
