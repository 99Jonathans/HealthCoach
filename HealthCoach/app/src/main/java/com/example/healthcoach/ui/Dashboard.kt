package com.example.healthcoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.Targets
import com.example.healthcoach.addWaterToday
import com.example.healthcoach.askCoach
import com.example.healthcoach.askCoachIdea
import com.example.healthcoach.createWeeklyFocus
import com.example.healthcoach.deleteReport
import com.example.healthcoach.focusLabel
import com.example.healthcoach.generateReport
import com.example.healthcoach.loadBriefing
import com.example.healthcoach.logFoodUndoable
import com.example.healthcoach.openPlan
import com.example.healthcoach.saveTargets
import com.example.healthcoach.send
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.TargetAdjustment
import com.example.healthcoach.data.TargetAdjustmentReason
import com.example.healthcoach.data.TodayNextAction
import com.example.healthcoach.data.TodayNextKind
import com.example.healthcoach.data.todayNextAction
import com.example.healthcoach.data.averageIntakeCompletedDays
import com.example.healthcoach.data.consistencyDays
import com.example.healthcoach.data.evaluateMinimumDay
import com.example.healthcoach.data.evaluateWeeklyFocus
import com.example.healthcoach.data.keptMinimumDays
import com.example.healthcoach.data.weekStart
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.ReviewActionType
import com.example.healthcoach.data.buildProactiveSuggestions
import com.example.healthcoach.data.buildWeeklyReview
import com.example.healthcoach.data.RoutinePlanner
import com.example.healthcoach.data.fmt1
import com.example.healthcoach.data.habitFoods
import com.example.healthcoach.data.mealLabel
import com.example.healthcoach.data.parsedWorkout
import com.example.healthcoach.data.suggestedMeal
import com.example.healthcoach.data.wellbeingInsight
import com.example.healthcoach.data.routineExerciseTotal
import com.example.healthcoach.data.suggestTargetAdjustment
import com.example.healthcoach.data.weeklyRecap
import com.example.healthcoach.data.weightTrend
import com.example.healthcoach.data.WeightTrend
import java.time.DayOfWeek
import java.util.Locale
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/** Today tab: diary first (like common calorie trackers), then coach and the rest of the day at a glance. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(vm: MainViewModel, onNavigate: (Int) -> Unit, onOpenSettings: () -> Unit) {
    val daily by vm.daily.collectAsStateWithLifecycle()
    val body by vm.body.collectAsStateWithLifecycle()
    val workouts by vm.allWorkouts.collectAsStateWithLifecycle()
    val allSets by vm.workoutSets.collectAsStateWithLifecycle()
    val setsByWorkout = remember(allSets) { allSets.groupBy { it.workoutId } }
    val food by vm.food.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val lastSync by vm.lastSyncMs.collectAsStateWithLifecycle()
    val targets by vm.targets.collectAsStateWithLifecycle()
    val targetsToday by vm.targetsToday.collectAsStateWithLifecycle()
    val statsFood by vm.statsFood.collectAsStateWithLifecycle()
    val weightGoal by vm.weightGoal.collectAsStateWithLifecycle()
    val recent by vm.recentFoods.collectAsStateWithLifecycle()
    val favorites by vm.customFoods.collectAsStateWithLifecycle()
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
    val todayWater by vm.todayWater.collectAsStateWithLifecycle()
    val sleepGoal by vm.sleepGoal.collectAsStateWithLifecycle()
    val workoutGoal by vm.workoutGoal.collectAsStateWithLifecycle()
    val stepGoal by vm.stepGoal.collectAsStateWithLifecycle()
    val statsWater by vm.statsWater.collectAsStateWithLifecycle()
    val minimumDay by vm.minimumDay.collectAsStateWithLifecycle()
    val weeklyFocus by vm.weeklyFocus.collectAsStateWithLifecycle()
    val previousFocus by vm.previousFocus.collectAsStateWithLifecycle()
    val dataIssues by vm.dataIssues.collectAsStateWithLifecycle()
    val lastBackup by vm.lastBackupMs.collectAsStateWithLifecycle()
    val diet by vm.dietProfile.collectAsStateWithLifecycle()
    val updateUi by vm.update.collectAsStateWithLifecycle()
    val todayKey by vm.todayKey.collectAsStateWithLifecycle()
    val routines by vm.routines.collectAsStateWithLifecycle()
    val focusSuggestion by vm.focusSuggestion.collectAsStateWithLifecycle()
    val wellbeing by vm.wellbeing.collectAsStateWithLifecycle()
    // Secondary Today cards stay one tap away so the daily overview stays short (kept across tab switches/rotation).
    var showMore by rememberSaveable { mutableStateOf(false) }
    var showReports by rememberSaveable { mutableStateOf(false) }
    var showDataCheck by rememberSaveable { mutableStateOf(false) }
    var showWeight by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(dataIssues.isEmpty()) { if (dataIssues.isEmpty()) showDataCheck = false }

    val ctx = LocalContext.current
    val tokens = remember { Tokens(ctx) }
    var hour by remember { mutableIntStateOf(LocalTime.now().hour) }
    var batteryOk by remember { mutableStateOf(batteryOptimizationIgnored(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        batteryOk = batteryOptimizationIgnored(ctx)
        hour = LocalTime.now().hour
    }

    // The day and the hour are state, so the Today tab rolls over at midnight and evening cards appear on time.
    val today = remember(todayKey) { runCatching { LocalDate.parse(todayKey) }.getOrDefault(LocalDate.now()) }
    val todayStr = today.toString()
    // Keyed on todayStr so the dismissal on one day does not hide the reminder after midnight.
    var backupReminderHidden by rememberSaveable(todayStr) { mutableStateOf(tokens.str("backup_remind_hide") == todayStr) }
    // Optional Today cards can be hidden (device-local token today_hidden, not part of backups).
    val hideableCards = listOf(
        "usual" to R.string.r2ui_card_usual, "wellbeing" to R.string.r2ui_card_wellbeing,
        "hydration" to R.string.ft_card_hydration,
        "evening" to R.string.r2ui_card_evening, "proactive" to R.string.r2ui_card_proactive,
        "routine" to R.string.r2ui_card_routine
    )
    val hideableIds = remember { hideableCards.map { it.first }.toSet() }
    var hiddenCards by rememberSaveable {
        mutableStateOf(tokens.str("today_hidden").orEmpty().split(',').map { it.trim() }.filter { it in hideableIds }.toSet())
    }
    fun toggleCard(id: String) {
        val next = if (id in hiddenCards) hiddenCards - id else hiddenCards + id
        hiddenCards = next
        tokens.put("today_hidden", next.joinToString(","))
    }
    var tipSeen by rememberSaveable { mutableStateOf(tokens.long("tip_swap_seen") == 1L) }
    // Refreshes the hour at each full hour and only while the screen is in the foreground.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = LocalTime.now()
                hour = now.hour
                val waitMs = ((60 - now.minute) * 60_000L - now.second * 1000L - now.nano / 1_000_000L)
                    .coerceAtLeast(1_000L) + 500L
                delay(waitMs)
            }
        }
    }
    LaunchedEffect(today) { vm.refreshFocusSuggestion(today) }
    val td = daily.firstOrNull { it.date == todayStr }
    val lastSleep = daily.firstOrNull { it.sleepMin > 0 } // list is newest first
    val freshSleep = lastSleep?.takeIf { isFreshSleep(it, today) }
    val todays = workouts.filter { it.date == todayStr }
    // Routines planned for this weekday (Training tab -> Planen); shown as a small hint until a workout is logged.
    val plannedRoutines = runCatching { RoutinePlanner.plannedForToday(tokens, routines, today) }.getOrDefault(emptyList())
    // Without a matching weekly plan, still show the current training day from the rotation after the last workout.
    val shownRoutines = remember(routines, plannedRoutines, workouts) {
        plannedRoutines.ifEmpty {
            listOfNotNull(runCatching { RoutinePlanner.suggestedNext(routines, RoutinePlanner.order(tokens), workouts) }.getOrNull())
        }
    }
    val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
    val weekSessions = workouts.count { it.date in weekStart..todayStr }
    val weight = body.firstOrNull { it.weightKg != null }?.weightKg
    val weightTrendData = remember(body, weightGoal, todayStr) { weightTrend(body, weightGoal, System.currentTimeMillis()) }
    val autopilotMode by vm.autopilot.collectAsStateWithLifecycle()
    // Local proactive suggestions (no API call, works offline): readiness, hydration, stalled lifts, macro gap, sleep debt, review.
    // The readiness check only warns before a planned routine; a completed session is not a plan.
    val proactive = remember(
        daily, workouts, setsByWorkout, food, todayWater, waterGoal, targets, autopilotMode, sleepGoal, hour, today, plannedRoutines, todays.isEmpty()
    ) {
        buildProactiveSuggestions(
            ctx, daily, workouts, food, todayWater, waterGoal, targets, hour, today, sleepGoal.toLong(), autopilotMode,
            plannedToday = if (todays.isEmpty()) plannedRoutines.map { it.name } else emptyList(),
            setsByWorkout = setsByWorkout
        )
    }
    var hiddenProactive by rememberSaveable { mutableStateOf(listOf<String>()) }
    val shownProactive = proactive.filter { s ->
        s.id !in hiddenProactive && tokens.str("proactive_hide_${s.id}") != todayStr
    }

    val greeting = stringResource(
        when { hour < 12 -> R.string.dash_greeting_morning; hour < 18 -> R.string.dash_greeting_afternoon; else -> R.string.dash_greeting_evening }
    )
    val syncText = if (syncing) {
        if (syncStep.isBlank()) stringResource(R.string.dash_syncing) else stringResource(R.string.dash_syncing_step, syncStep)
    } else if (lastSync > 0) {
        val syncDay = runCatching { Instant.ofEpochMilli(lastSync).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
        val whenText = if (syncDay == today) formatLocalTime(lastSync) else formatLocalDateTime(lastSync)
        val stale = System.currentTimeMillis() - lastSync > 36L * 3_600_000L
        stringResource(R.string.dash_synced_at, whenText) + if (stale) " (" + stringResource(R.string.r2ui_stale) + ")" else ""
    } else stringResource(R.string.dash_not_synced)
    val hasProblem = status.contains("\u2717")
    val streakDesc = stringResource(R.string.r2ui_a11y_streak, streak)

    val eatenFood = food.filter { !it.planned }
    val plannedFood = food.filter { it.planned }
    val eaten = eatenFood.sumOf { it.kcal }
    val prot = eatenFood.sumOf { it.protein }
    val carbs = eatenFood.sumOf { it.carbs }
    val fat = eatenFood.sumOf { it.fat }
    val fiber = eatenFood.sumOf { it.fiber }
    val sugar = eatenFood.sumOf { it.sugar }
    val sodium = eatenFood.sumOf { it.sodium }
    val plannedKcal = plannedFood.sumOf { it.kcal }
    val plannedProt = plannedFood.sumOf { it.protein }
    val plannedFiber = plannedFood.sumOf { it.fiber }
    val trainingBonus = targetsToday.protein - targets.protein
    // One clear next step for today from local state (no API call, works offline).
    val nextStep = remember(
        hour, targetsToday.kcal, targetsToday.protein, eaten, prot, eatenFood.size, todayWater, waterGoal,
        plannedRoutines, todays.size
    ) {
        todayNextAction(
            hour = hour, hasTargets = targetsToday.kcal > 0, eatenKcal = eaten, kcalTarget = targetsToday.kcal,
            protein = prot, proteinTarget = targetsToday.protein, foodEntries = eatenFood.size,
            waterMl = todayWater, waterGoalMl = waterGoal,
            plannedRoutine = plannedRoutines.isNotEmpty() && todays.isEmpty(), workoutsToday = todays.size,
            routineName = plannedRoutines.firstOrNull()?.name.orEmpty()
        )
    }
    var adaptHidden by rememberSaveable { mutableStateOf(false) }
    // Keyed on todayStr so the snooze/apply state is re-read when the day rolls over while the app stays open.
    var adaptDismissed by rememberSaveable(todayStr) { mutableStateOf(tokens.long("adapt_until") > System.currentTimeMillis()) }
    val adapt = remember(body, statsFood, targets.kcal, weightGoal, todayStr, adaptDismissed) {
        if (tokens.long("adapt_until") > System.currentTimeMillis()) null
        else if (targets.kcal < 1200 || weightGoal == null) null else {
            val from = today.minusDays(13).toString()
            // Only completed days: today's half-finished diary must not distort the average.
            val (avg, loggedDays) = averageIntakeCompletedDays(statsFood, from, todayStr)
            suggestTargetAdjustment(body, weightGoal, avg, loggedDays, targets.kcal, System.currentTimeMillis())
        }
    }
    val recap = remember(weekFood, weekWater, workouts, daily, targets, waterGoal, todayStr) {
        weeklyRecap(today, weekFood, weekWater, workouts, daily, targets.protein, waterGoal)
    }
    val review = remember(weekFood, weekWater, workouts, daily, body, targets, waterGoal, workoutGoal, sleepGoal, todayStr) {
        buildWeeklyReview(
            today, weekFood, weekWater, workouts, daily, body, targets.kcal, targets.protein,
            waterGoal, workoutGoal, sleepGoal.toLong()
        )
    }
    // Weekly focus for this week and the review of last week's focus.
    val focus = weeklyFocus?.takeIf { it.weekStart == weekStart }
    val focusResults = remember(focus, daily, workouts, statsFood, statsWater, targets, waterGoal, sleepGoal, stepGoal, todayStr) {
        focus?.let {
            evaluateWeeklyFocus(it, today, daily, workouts, statsFood, statsWater, targets, waterGoal, sleepGoal.toLong(), stepGoal)
        }.orEmpty()
    }
    val lastWeekStart = LocalDate.parse(weekStart).minusWeeks(1)
    val prevFocus = previousFocus?.takeIf { it.weekStart == lastWeekStart.toString() }
    val prevFocusResults = remember(prevFocus, daily, workouts, statsFood, statsWater, targets, waterGoal, sleepGoal, stepGoal) {
        prevFocus?.let {
            evaluateWeeklyFocus(it, lastWeekStart.plusDays(6), daily, workouts, statsFood, statsWater, targets, waterGoal, sleepGoal.toLong(), stepGoal)
        }.orEmpty()
    }
    // Minimum day: today's small actions and how many of the last 7 days were kept (re-evaluated on day rollover).
    val minResults = remember(minimumDay, food, weekWater, waterGoal, workouts, daily, todayStr) {
        evaluateMinimumDay(today, minimumDay, food, weekWater, waterGoal, workouts, daily)
    }
    val minKept = minimumDay.isNotEmpty() && minResults.all { it.done }
    val minWeek = remember(minimumDay, weekFood, weekWater, waterGoal, workouts, daily, todayStr) {
        keptMinimumDays(today, 7, minimumDay, weekFood, weekWater, waterGoal, workouts, daily)
    }
    // Four-week consistency grid (oldest first, today last).
    val heatDays = remember(todayStr, statsFood, statsWater, minimumDay, waterGoal, workouts, daily) {
        consistencyDays(today, 28, minimumDay, statsFood, statsWater, waterGoal, workouts, daily)
    }
    val backupDays = if (lastBackup > 0L) ((System.currentTimeMillis() - lastBackup) / 86_400_000L).toInt() else null
    val hasAnyData = food.isNotEmpty() || statsFood.isNotEmpty() || workouts.isNotEmpty() || reports.isNotEmpty() ||
        daily.isNotEmpty() || body.isNotEmpty() || weekWater.isNotEmpty() || statsWater.isNotEmpty()
    // Usual food for this time of day from the last 30 days (same source as the widget "Usual" button).
    val usualMeal = remember(hour, todayStr) { suggestedMeal(LocalTime.of(hour, 0)) }
    val usualFood = remember(statsFood, diet, usualMeal, todayStr) {
        habitFoods(statsFood, usualMeal, today.minusDays(29).toString(), 1, diet).firstOrNull()
    }

    PullToRefreshBox(isRefreshing = syncing, onRefresh = { vm.sync() }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Green.copy(alpha = 0.16f), Color.Transparent)), RoundedCornerShape(24.dp))
                        .padding(12.dp)
                ) {
                    ScreenHeader(
                        greeting, formatLocalDate(today, "EEEEdMMMM") + " \u00B7 " + syncText
                    ) {
                        if (streak >= 2) AssistChip(
                            onClick = { onNavigate(1) },
                            modifier = Modifier.semantics { contentDescription = streakDesc },
                            label = { Text("\uD83D\uDD25 $streak", fontSize = 12.sp) }
                        )
                        if (syncing) CircularProgressIndicator(Modifier.padding(horizontal = 12.dp).size(22.dp), strokeWidth = 2.dp)
                        else IconButton(onClick = { vm.sync() }) { Icon(Icons.Filled.Refresh, stringResource(R.string.dash_sync)) }
                        IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, stringResource(R.string.ui_sources_settings)) }
                    }
                    if (hasProblem && !syncing) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(status.substringAfter("\u2014").trim(), Modifier.weight(1f), color = Warn, fontSize = 11.sp, maxLines = 2)
                            TextButton(onClick = onOpenSettings, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Text(stringResource(R.string.r2ui_fix), color = Warn, fontSize = 11.sp)
                            }
                        }
                    }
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

            // In-app update: the silent start check sets the banner; one tap downloads and opens the installer.
            if (updateUi.info != null) item { UpdateBanner(vm) }

            // One-time tip: hidden again for good after the user dismisses it.
            if (!tipSeen) item {
                AppCard(accent = Gold) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Restaurant, null, tint = Gold, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.r2ui_tip_swap), Modifier.weight(1f), fontSize = 13.sp)
                        TextButton(
                            onClick = { tokens.put("tip_swap_seen", 1L); tipSeen = true },
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) { Text(stringResource(R.string.r2ui_dismiss), color = Muted, fontSize = 11.sp) }
                    }
                }
            }

            // First-run helper: three concrete steps while there is no data at all.
            if (!hasAnyData) item {
                AppCard(stringResource(R.string.ft_start_title), Green) {
                    Text(stringResource(R.string.ft_start_note), color = Muted, fontSize = 13.sp)
                    StarterRow(stringResource(R.string.ft_start_targets)) { onNavigate(1) }
                    StarterRow(stringResource(R.string.ft_start_log)) { vm.requestPhoto(); onNavigate(1) }
                    StarterRow(stringResource(R.string.ft_start_weight)) { showWeight = true }
                }
            }

            // Stale-backup hint: only for real data, older than a week and not dismissed for today.
            val backupReminderDue = hasAnyData && (backupDays == null || backupDays >= 7) && !backupReminderHidden
            if (backupReminderDue) item {
                AppCard(stringResource(R.string.dash_backup_stale_title), Gold, onClick = onOpenSettings) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.CloudUpload, null, tint = Gold, modifier = Modifier.size(20.dp))
                        Text(
                            if (backupDays == null) stringResource(R.string.dash_backup_never)
                            else stringResource(R.string.dash_backup_stale, backupDays),
                            fontSize = 13.sp, modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { tokens.put("backup_remind_hide", todayStr); backupReminderHidden = true },
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) { Text(stringResource(R.string.r2ui_later), color = Muted, fontSize = 11.sp) }
                    }
                }
            }

            // Data check: suspicious rows can distort trends until reviewed.
            if (dataIssues.isNotEmpty()) item {
                AppCard(stringResource(R.string.x_check_title), Orange, onClick = { showDataCheck = true }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("\u26A0\uFE0F", fontSize = 16.sp)
                        Text(stringResource(R.string.x_check_found, dataIssues.size), fontSize = 13.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showDataCheck = true }) { Text(stringResource(R.string.x_check_review), fontSize = 12.sp) }
                    }
                }
            }

            // Diary-first hero card with quick logging (like Cronometer)
            item {
                TodayNutritionCard(
                    eaten = eaten, protein = prot, carbs = carbs, fat = fat, fiber = fiber, sugar = sugar, sodium = sodium,
                    t = targetsToday, plannedKcal = plannedKcal, trainingBonus = trainingBonus,
                    onOpen = { onNavigate(1) },
                    onPhoto = { vm.requestPhoto(); onNavigate(1) },
                    onWater = { vm.addWaterUndoable(250, todayStr) },
                    onWeight = { showWeight = true }
                )
            }

            // One clear next step for today (log food, water, planned workout, protein or on track).
            item {
                TodayNextStepCard(
                    nextStep,
                    onOpenNutrition = { onNavigate(1) },
                    onOpenTraining = { onNavigate(2) },
                    onWater = { vm.addWaterUndoable(nextStep.waterMl.coerceAtLeast(250), todayStr) }
                )
            }

            // One-tap repeat of the usual meal for this time of day (immediate Undo in the snackbar).
            if (usualFood != null && "usual" !in hiddenCards) item {
                AppCard(stringResource(R.string.dash_usual_title), Gold) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.Restaurant, null, tint = Gold, modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                usualFood.text + (if (usualFood.grams > 0) " \u00B7 ${usualFood.grams} g" else ""),
                                fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                stringResource(R.string.dash_usual_note, mealLabel(ctx, usualMeal), usualFood.kcal.fmt1()),
                                color = Muted, fontSize = 12.sp
                            )
                        }
                        FilledTonalButton(onClick = { vm.logFoodUndoable(usualFood, usualMeal, today) }) {
                            Text(stringResource(R.string.dash_usual_log), fontSize = 12.sp)
                        }
                    }
                }
            }

            // Hydration progress with two quick amounts (undoable like every water entry).
            if ("hydration" !in hiddenCards) item {
                HydrationCard(todayWater, waterGoal) { ml -> vm.addWaterUndoable(ml, todayStr) }
            }

            // Daily check-in: energy, mood and stress with a local correlation once enough days exist.
            if ("wellbeing" !in hiddenCards) item {
                WellbeingCard(
                    entry = wellbeing.firstOrNull { it.date == todayStr },
                    insight = remember(wellbeing, daily, workouts, todayStr) {
                        wellbeingInsight(wellbeing, daily, workouts, today)
                    },
                    onSave = { e, m, s -> vm.saveWellbeing(e, m, s) }
                )
            }

            // End of the day: snack suggestion from history and what is still open
            if ("evening" !in hiddenCards && hour >= 17 && targetsToday.kcal > 0 && eaten > 0) item {
                EveningSnackCard(
                    recent = recent, favorites = favorites, history = statsFood, diet = diet,
                    remKcal = targetsToday.kcal - eaten - plannedKcal,
                    remProtein = (targetsToday.protein - prot - plannedProt).coerceAtLeast(0.0),
                    remFiber = (targetsToday.fiber - fiber - plannedFiber).coerceAtLeast(0.0),
                    onLog = { s ->
                        vm.logFoodUndoable(
                            Food(
                                date = todayStr, text = s.name, kcal = s.kcal.toDouble(), protein = s.protein.toDouble(),
                                carbs = s.carbs.toDouble(), fat = s.fat.toDouble(), meal = "snack",
                                fiber = s.fiber.toDouble(), sugar = s.sugar.toDouble(), sodium = s.sodium.toDouble(), grams = s.grams
                            ),
                            "snack", today
                        )
                    },
                    onAsk = { vm.askCoachIdea(today) }
                )
            }

            // In-tab AI coach
            item { InlineCoach(vm, "general", Green, onOpenFull = { onNavigate(4) }) }

            // Routine hint for today (from the weekly routine plan on the Training tab)
            if ("routine" !in hiddenCards && shownRoutines.isNotEmpty() && todays.isEmpty()) item {
                AppCard(stringResource(R.string.t3_today_routine_title), Orange) {
                    shownRoutines.forEach { r ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                                val exCount = routineExerciseTotal(r.items)
                                Text(pluralStringResource(R.plurals.train_exercises_count, exCount, exCount), color = Muted, fontSize = 12.sp)
                            }
                            TextButton(onClick = { vm.requestTab(2) }) { Text(stringResource(R.string.t3_today_routine_open), fontSize = 12.sp) }
                        }
                    }
                }
            }

            // Proactive co-pilot suggestions with one-tap water (with Undo) or a ready-to-send coach question
            if (shownProactive.isNotEmpty() && "proactive" !in hiddenCards) item {
                AppCard(stringResource(R.string.data_proactive_title), Green, enterIndex = 1) {
                    shownProactive.forEachIndexed { i, s ->
                        if (i > 0) Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(s.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(s.text, color = Muted, fontSize = 13.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (s.kind == "water") {
                                    FilledTonalButton(onClick = { vm.addWaterUndoable(s.waterMl, todayStr) }) {
                                        Text(stringResource(R.string.data_proactive_add_water, s.waterMl))
                                    }
                                }
                                TextButton(onClick = { vm.askCoach(s.prompt); onNavigate(4) }) {
                                    Text(stringResource(R.string.data_proactive_ask))
                                }
                            }
                            TextButton(
                                onClick = {
                                    tokens.put("proactive_hide_${s.id}", todayStr)
                                    hiddenProactive = hiddenProactive + s.id
                                },
                                contentPadding = PaddingValues(horizontal = 4.dp)
                            ) { Text(stringResource(R.string.t2_proactive_hide), color = Muted, fontSize = 11.sp) }
                        }
                    }
                }
            }

            // Target adjustment from weight trend + intake
            val adj = adapt
            if (adj != null && !adaptDismissed && !adaptHidden) item {
                AdaptiveTargetCard(
                    adj = adj, currentKcal = targets.kcal,
                    onApply = {
                        vm.saveTargets(adj.newKcal, targets.protein, targets.carbs, targets.fat, targets.fiber, targets.sugar, targets.sodium)
                        vm.say(ctx.getString(R.string.dash_adapt_applied, adj.newKcal))
                        // Do not suggest another adjustment for two weeks after applying one.
                        tokens.put("adapt_until", System.currentTimeMillis() + 14L * 86_400_000L)
                        adaptHidden = true
                    },
                    onLater = {
                        // Short snooze: ask again in 3 days, not in two weeks.
                        tokens.put("adapt_until", System.currentTimeMillis() + 3L * 86_400_000L)
                        adaptDismissed = true
                    }
                )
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
                        todays.take(3).forEachIndexed { idx, w ->
                            val p = parsedWorkout(w, setsByWorkout[w.id].orEmpty())
                            if (idx > 0) Spacer(Modifier.height(8.dp))
                            Text(w.name, fontSize = if (idx == 0) 18.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                Stat(stringResource(R.string.dash_stat_duration), if (w.durationMin > 0) "${w.durationMin} min" else "\u2014")
                                if (p.volume > 0) Stat(stringResource(R.string.dash_stat_volume), "%,d ${p.unit}".format(p.volume))
                                if (idx == 0 && todays.size > 1) Stat(stringResource(R.string.dash_stat_sessions), "${todays.size}")
                            }
                        }
                        if (todays.size > 3) Text(
                            stringResource(R.string.dash_more_workouts, todays.size - 3), color = Muted, fontSize = 12.sp
                        )
                    }
                }
            }

            // Last night's sleep (older sessions show their actual date instead of "last night")
            item {
                val staleSleep = lastSleep != null && !isFreshSleep(lastSleep, today)
                val sleepTitle = if (staleSleep && lastSleep != null) {
                    val d = formatIsoDate(lastSleep.date, "MMMd")
                    stringResource(R.string.dash_sleep_old, d)
                } else stringResource(R.string.dash_last_sleep)
                AppCard(sleepTitle, Purple, onClick = { onNavigate(3) }, enterIndex = 4) {
                    if (lastSleep == null) Text(stringResource(R.string.dash_no_sleep), color = Muted, fontSize = 13.sp)
                    else {
                        val score = sleepScore(lastSleep, sleepGoal.toLong())
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Ring(score / 100f, scoreColor(score), Modifier.size(92.dp), 11.dp, contentDescription = stringResource(R.string.a11y_score_of_100, score)) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    AnimatedNumber(score, 24.sp)
                                    Text(stringResource(R.string.dash_score), color = Muted, fontSize = 10.sp)
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(hm(lastSleep.sleepMin), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                Text(scoreLabel(ctx, score), color = scoreColor(score), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                StackedBar(stageSlices(ctx, lastSleep), contentDescription = stringResource(R.string.a11y_sleep_stages))
                            }
                        }
                    }
                }
            }

            // Quick stats
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickStat(Icons.Filled.DirectionsWalk, stringResource(R.string.dash_steps), "%,d".format(td?.steps ?: 0L), Green, Modifier.weight(1f)) { onNavigate(3) }
                    QuickStat(Icons.Filled.MonitorWeight, stringResource(R.string.dash_weight), weight?.let { "%.1f kg".format(it) } ?: "\u2014", Blue, Modifier.weight(1f)) { showWeight = true }
                    QuickStat(
                        Icons.Filled.Favorite, stringResource(R.string.dash_readiness),
                        if (freshSleep != null) readiness(ctx, daily, workouts, sleepGoal.toLong())?.let { "${it.score}/100" } ?: "\u2014" else "\u2014",
                        Pink, Modifier.weight(1f)
                    ) { onNavigate(3) }
                }
            }
            // Declutter: focus, minimum day, briefing, reports, plan, review and recap stay one tap away.
            item {
                SectionToggle(
                    title = stringResource(R.string.dash_more_show),
                    subtitle = stringResource(R.string.dash_more_note) +
                        if (hiddenCards.isNotEmpty()) " \u00B7 " + stringResource(R.string.r2ui_hidden_count, hiddenCards.size) else "",
                    expanded = showMore, accent = Green
                ) { showMore = !showMore }
            }

            // Grouped "more" area (round 1aw): progress, week and goals, AI and reports.
            if (showMore) item { SectionTitle(stringResource(R.string.today_more_progress), Modifier.padding(horizontal = 4.dp)) }

            // Weight trend from the last 30 days with an estimated time to the weight goal.
            if (showMore && weightTrendData != null) item { WeightTrendCard(weight, weightTrendData, weightGoal) }

            // Four-week consistency grid: minimum day met or food logged.
            if (showMore) item { ConsistencyCard(heatDays) }

            // Grouped "more" area (round 1aw): progress, week and goals, AI and reports.
            if (showMore) item { SectionTitle(stringResource(R.string.today_more_week), Modifier.padding(horizontal = 4.dp)) }

            // Weekly focus: measurable commitments for this week with progress and last week's review.
            if (showMore) item {
                AppCard(stringResource(R.string.x_focus_title), Purple, enterIndex = 1) {
                    if (focus != null && focusResults.isNotEmpty()) {
                        focusResults.forEach { r ->
                            val target = r.item.target.coerceAtLeast(1)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(vm.focusLabel(r.item), Modifier.weight(1f), fontSize = 13.sp)
                                Text(
                                    stringResource(R.string.x_focus_progress, r.current, target),
                                    fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                                    color = if (r.done) Green else Muted
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (r.current.toFloat() / target).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(6.dp),
                                color = if (r.done) Green else Purple
                            )
                            Spacer(Modifier.height(2.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (prevFocusResults.isNotEmpty()) {
                                Text(
                                    stringResource(
                                        R.string.r2ui_focus_prev_done,
                                        prevFocusResults.count { it.done }, prevFocusResults.size
                                    ),
                                    color = Muted, fontSize = 11.sp, modifier = Modifier.weight(1f)
                                )
                            } else Spacer(Modifier.weight(1f))
                            TextButton(onClick = { vm.createWeeklyFocus(today) }) {
                                Text(stringResource(R.string.x_focus_new), fontSize = 12.sp)
                            }
                        }
                    } else {
                        if (focusSuggestion.isNotEmpty()) {
                            Text(stringResource(R.string.t2_focus_suggested), color = Muted, fontSize = 12.sp)
                            focusSuggestion.forEach { item ->
                                Text("\u2022 " + vm.focusLabel(item), fontSize = 13.sp)
                            }
                        } else {
                            Text(stringResource(R.string.x_focus_empty), color = Muted, fontSize = 13.sp)
                        }
                        if (prevFocusResults.isNotEmpty()) {
                            Text(
                                stringResource(
                                    R.string.r2ui_focus_prev_done,
                                    prevFocusResults.count { it.done }, prevFocusResults.size
                                ),
                                color = Muted, fontSize = 11.sp
                            )
                        }
                        FilledTonalButton(onClick = { vm.createWeeklyFocus(today) }) {
                            Text(stringResource(if (focusSuggestion.isNotEmpty()) R.string.t2_focus_adopt else R.string.x_focus_create))
                        }
                    }
                }
            }

            // Minimum day: small actions that make a day good enough.
            if (showMore && minimumDay.isNotEmpty()) item {
                AppCard(stringResource(R.string.x_min_title), Green, enterIndex = 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(if (minKept) R.string.x_min_kept else R.string.x_min_open),
                            Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                            color = if (minKept) Green else Orange
                        )
                        Text(stringResource(R.string.x_min_week, minWeek), color = Muted, fontSize = 11.sp)
                    }
                    minResults.forEach { r ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (r.done) "\u2713" else "\u25CB", color = if (r.done) Green else Muted, fontSize = 14.sp)
                            Text(stringResource(minActionLabel(r.action)), color = if (r.done) Green else Muted, fontSize = 13.sp)
                        }
                    }
                }
            }

            // Offline weekly review with concrete one-tap actions
            if (showMore) item {
                WeeklyReviewCard(
                    review,
                    onAction = { type ->
                        when (type) {
                            ReviewActionType.ADJUST_TARGETS -> onNavigate(1)
                            ReviewActionType.PLAN_MEALS, ReviewActionType.PROTEIN -> vm.openPlan()
                            ReviewActionType.TRAIN -> onNavigate(2)
                            ReviewActionType.SLEEP, ReviewActionType.HYDRATE -> onNavigate(3)
                        }
                    },
                    suggestedFocus = if (focus == null) focusSuggestion.map { vm.focusLabel(it) } else emptyList(),
                    onAdoptFocus = { vm.createWeeklyFocus(today) }
                )
            }

            // Week at a glance (offline, no AI)
            if (showMore) item {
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

            // Grouped "more" area (round 1aw): progress, week and goals, AI and reports.
            if (showMore) item { SectionTitle(stringResource(R.string.today_more_ai), Modifier.padding(horizontal = 4.dp)) }

            // AI briefing
            if (showMore) item {
                AppCard(
                    stringResource(R.string.dash_briefing_title), Green, enterIndex = 0,
                    trailing = {
                        if (briefing != null && !briefingLoading)
                            IconButton(onClick = { vm.loadBriefing() }, modifier = Modifier.size(48.dp)) {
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
                        briefing != null -> Text(formatMarkdown(briefing.orEmpty()), style = MaterialTheme.typography.bodyMedium)
                        else -> {
                            Text(stringResource(R.string.dash_briefing_empty), color = Muted, fontSize = 13.sp)
                            FilledTonalButton(onClick = { vm.loadBriefing() }) { Text(stringResource(R.string.dash_get_briefing)) }
                        }
                    }
                }
            }

            // Weekly AI report
            if (showMore) item {
                AppCard(stringResource(R.string.dash_reports_title), Purple, enterIndex = 1) {
                    val latest = reports.firstOrNull { it.kind != "daily" }
                    if (latest != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(shape = RoundedCornerShape(8.dp), color = Purple.copy(alpha = 0.14f)) {
                                Text(
                                    stringResource(
                                        when (latest.kind) {
                                            "monthly" -> R.string.dash_report_monthly
                                            "clinician" -> R.string.t2_report_doctor_title
                                            else -> R.string.dash_report_weekly
                                        }
                                    ),
                                    color = Purple, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Text(
                                formatLocalDateMillis(latest.createdTs),
                                color = Muted, fontSize = 11.sp
                            )
                        }
                        Text(formatMarkdown(latest.text), maxLines = 6, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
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

            // Weekly plan & shopping list entry
            if (showMore) item {
                AppCard(stringResource(R.string.dash_plan_title), Gold, onClick = { vm.openPlan() }, enterIndex = 2) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Filled.CalendarMonth, null, tint = Gold, modifier = Modifier.size(22.dp))
                        Text(stringResource(R.string.dash_plan_text), fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Icon(Icons.Filled.ChevronRight, null, tint = Muted, modifier = Modifier.size(18.dp))
                    }
                }
            }

            // Choose which optional cards appear on Today (kept across restarts).
            if (showMore) item {
                AppCard(stringResource(R.string.r2ui_today_customize), Muted, enterIndex = 1) {
                    Text(stringResource(R.string.r2ui_today_customize_note), color = Muted, fontSize = 11.sp)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        hideableCards.forEach { (id, label) ->
                            FilterChip(
                                selected = id !in hiddenCards,
                                onClick = { toggleCard(id) },
                                label = { Text(stringResource(label), fontSize = 11.sp, maxLines = 1) }
                            )
                        }
                    }
                }
            }

        }
    }

    if (showWeight) {
        WeightDialog(onDismiss = { showWeight = false }) { kg, fat, muscle ->
            vm.addWeight(kg, fat, muscle)
            showWeight = false
        }
    }
    if (showReports) ReportsDialog(vm, reports, onDelete = { vm.deleteReport(it) }) { showReports = false }
    if (showDataCheck && dataIssues.isNotEmpty()) {
        DataCheckDialog(vm, dataIssues, workouts) { showDataCheck = false }
    }
}

/** Compact weight trend card: current weight, weekly rate and (when reachable) estimated days to the goal. */
@Composable
private fun WeightTrendCard(weightKg: Double?, trend: WeightTrend, goalKg: Double?) {
    val rate = String.format(Locale.getDefault(), "%+.2f", trend.perWeekKg)
    AppCard(stringResource(R.string.ft_weight_title), Blue) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                weightKg?.let { stringResource(R.string.ft_weight_now, it.fmt1()) } ?: "\u2014",
                fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f)
            )
            Text(stringResource(R.string.ft_weight_rate, rate), fontSize = 12.sp, color = Muted)
        }
        if (goalKg != null) {
            Spacer(Modifier.height(4.dp))
            val eta = trend.daysToGoal
            Text(
                if (eta != null) pluralStringResource(R.plurals.ft_weight_eta, eta, goalKg.fmt1(), eta)
                else stringResource(R.string.ft_weight_goal, goalKg.fmt1()),
                fontSize = 12.sp, color = Muted
            )
        }
    }
}

/** Compact next-step card: one recommended action with one tap, or a calm on-track message. */
@Composable
private fun TodayNextStepCard(
    action: TodayNextAction, onOpenNutrition: () -> Unit, onOpenTraining: () -> Unit, onWater: () -> Unit
) {
    val title = stringResource(
        when (action.kind) {
            TodayNextKind.SET_TARGETS -> R.string.today_next_set_targets_title
            TodayNextKind.LOG_FOOD -> R.string.today_next_log_food_title
            TodayNextKind.DRINK_WATER -> R.string.today_next_water_title
            TodayNextKind.TRAIN -> R.string.today_next_train_title
            TodayNextKind.PROTEIN -> R.string.today_next_protein_title
            TodayNextKind.ON_TRACK -> R.string.today_next_ok_title
        }
    )
    val body = when (action.kind) {
        TodayNextKind.SET_TARGETS -> stringResource(R.string.today_next_set_targets_body)
        TodayNextKind.LOG_FOOD -> stringResource(R.string.today_next_log_food_body)
        TodayNextKind.DRINK_WATER -> stringResource(R.string.today_next_water_body, action.waterMl.coerceAtLeast(250))
        TodayNextKind.TRAIN -> if (action.routineName.isNotBlank()) {
            stringResource(R.string.today_next_train_body, action.routineName)
        } else stringResource(R.string.today_next_train_body_plain)
        TodayNextKind.PROTEIN -> stringResource(R.string.today_next_protein_body, action.proteinGap)
        TodayNextKind.ON_TRACK -> stringResource(R.string.today_next_ok_body)
    }
    val accent = when (action.kind) {
        TodayNextKind.SET_TARGETS -> Purple
        TodayNextKind.LOG_FOOD -> Green
        TodayNextKind.DRINK_WATER -> Blue
        TodayNextKind.TRAIN -> Orange
        TodayNextKind.PROTEIN -> Blue
        TodayNextKind.ON_TRACK -> Green
    }
    val icon = when (action.kind) {
        TodayNextKind.SET_TARGETS -> Icons.Filled.Settings
        TodayNextKind.LOG_FOOD, TodayNextKind.PROTEIN -> Icons.Filled.Restaurant
        TodayNextKind.DRINK_WATER -> Icons.Filled.WaterDrop
        TodayNextKind.TRAIN -> Icons.Filled.FitnessCenter
        TodayNextKind.ON_TRACK -> Icons.Filled.Favorite
    }
    AppCard(stringResource(R.string.today_next_title), accent, modifier = Modifier.testTag("today_next")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(shape = RoundedCornerShape(10.dp), color = accent.copy(alpha = 0.14f), modifier = Modifier.size(34.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = accent, modifier = Modifier.size(18.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(body, color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp)
            }
        }
        when (action.kind) {
            TodayNextKind.DRINK_WATER -> FilledTonalButton(onClick = onWater) {
                Text(stringResource(R.string.today_next_add_water))
            }
            TodayNextKind.SET_TARGETS, TodayNextKind.LOG_FOOD, TodayNextKind.PROTEIN -> FilledTonalButton(onClick = onOpenNutrition) {
                Text(stringResource(R.string.today_next_open_nutrition))
            }
            TodayNextKind.TRAIN -> FilledTonalButton(onClick = onOpenTraining) {
                Text(stringResource(R.string.today_next_open_training))
            }
            TodayNextKind.ON_TRACK -> {}
        }
    }
}

/** Cronometer-style hero card: calorie ring, what is left, macros, micro targets, macro split and quick actions. */
@Composable
private fun TodayNutritionCard(
    eaten: Double, protein: Double, carbs: Double, fat: Double, fiber: Double, sugar: Double, sodium: Double, t: Targets,
    plannedKcal: Double = 0.0, trainingBonus: Int = 0,
    onOpen: () -> Unit, onPhoto: () -> Unit, onWater: () -> Unit, onWeight: () -> Unit
) {
    val over = t.kcal > 0 && eaten > t.kcal
    AppCard(onClick = onOpen, enterIndex = 0) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.dash_nutrition_title), color = Pink, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(2.dp))
                Text(
                    when {
                        t.kcal == 0 -> stringResource(R.string.dash_set_targets_hint)
                        over -> stringResource(R.string.dash_kcal_over, abs(t.kcal - eaten).fmt1())
                        else -> stringResource(R.string.dash_kcal_left, (t.kcal - eaten).fmt1())
                    },
                    color = if (over) Warn else Green, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                )
                if (plannedKcal > 0) Text(
                    stringResource(R.string.dash_planned_free, plannedKcal.fmt1(), (t.kcal - eaten - plannedKcal).coerceAtLeast(0.0).fmt1()),
                    color = Blue, fontSize = 11.sp
                )
                if (trainingBonus > 0) Text(
                    stringResource(R.string.dash_training_bonus, trainingBonus),
                    color = Purple, fontSize = 11.sp
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.dash_open), color = Muted, fontSize = 12.sp)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Muted, modifier = Modifier.size(16.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Ring(
                if (t.kcal > 0) eaten.toFloat() / t.kcal else 0f, if (over) Warn else Pink, Modifier.size(124.dp), 12.dp,
                contentDescription = if (t.kcal > 0) stringResource(R.string.a11y_kcal_of_target, eaten.roundToInt(), t.kcal) else null
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // AnimatedNumber animates whole numbers (Components.kt); the macro bars below show decimals.
                    AnimatedNumber(eaten.roundToInt(), 24.sp)
                    Text(if (t.kcal > 0) stringResource(R.string.dash_of_kcal, "%,d".format(t.kcal)) else stringResource(R.string.dash_kcal), color = Muted, fontSize = 11.sp)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MacroBar(stringResource(R.string.dash_protein), protein, t.protein, Blue)
                MacroBar(stringResource(R.string.dash_carbs), carbs, t.carbs, Orange)
                MacroBar(stringResource(R.string.dash_fat), fat, t.fat, Purple)
                MacroBar(stringResource(R.string.dash_fiber), fiber, t.fiber, Green)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NutrientMini(
                stringResource(R.string.nut_sugar), "${sugar.fmt1()} / ${t.sugar} g",
                if (t.sugar > 0) sugar.toFloat() / t.sugar else 0f,
                if (t.sugar > 0 && sugar > t.sugar) Warn else Orange, Modifier.weight(1f)
            )
            NutrientMini(
                stringResource(R.string.nut_sodium), "${sodium.fmt1()} / ${t.sodium} mg",
                if (t.sodium > 0) sodium.toFloat() / t.sodium else 0f,
                if (t.sodium > 0 && sodium > t.sodium) Warn else Blue, Modifier.weight(1f)
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.nut_macro_split), color = Muted, style = MaterialTheme.typography.labelSmall)
            // MacroSplitBar (NutritionGap.kt) takes whole grams; the bars above show one decimal place.
            MacroSplitBar(protein.roundToInt(), carbs.roundToInt(), fat.roundToInt())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickAction(Icons.Filled.Restaurant, stringResource(R.string.dash_quick_food), Green, Modifier.weight(1f), onClick = onOpen)
            QuickAction(Icons.Filled.PhotoCamera, stringResource(R.string.dash_quick_photo), Orange, Modifier.weight(1f), onClick = onPhoto)
            QuickAction(Icons.Filled.WaterDrop, stringResource(R.string.dash_quick_water), Blue, Modifier.weight(1f), onClick = onWater)
            QuickAction(Icons.Filled.MonitorWeight, stringResource(R.string.dash_quick_weight), Purple, Modifier.weight(1f), onClick = onWeight)
        }
    }
}

@Composable
private fun NutrientMini(label: String, value: String, progress: Float, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.background(Surf2.copy(alpha = 0.5f), RoundedCornerShape(12.dp)).padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(label.uppercase(Locale.ROOT), color = color, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(3.dp),
            color = color, trackColor = color.copy(alpha = 0.16f), strokeCap = StrokeCap.Round, drawStopIndicator = {}
        )
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Surf2.copy(alpha = 0.5f)).clickable(role = Role.Button) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress); onClick()
        }.padding(vertical = 9.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(19.dp))
        Text(label, fontSize = 10.5.sp, color = TextPrimary, maxLines = 1)
    }
}

@Composable
private fun AdaptiveTargetCard(adj: TargetAdjustment, currentKcal: Int, onApply: () -> Unit, onLater: () -> Unit) {
    val reasonText = when (adj.reason) {
        TargetAdjustmentReason.SLOW_LOSS -> R.string.dash_adapt_slow_loss
        TargetAdjustmentReason.TOO_FAST_LOSS -> R.string.dash_adapt_too_fast_loss
        TargetAdjustmentReason.NO_GAIN -> R.string.dash_adapt_no_gain
        TargetAdjustmentReason.TOO_FAST_GAIN -> R.string.dash_adapt_too_fast_gain
    }
    AppCard(stringResource(R.string.dash_adapt_title), Purple) {
        Text(stringResource(reasonText, "%,d".format(adj.newKcal), "%,d".format(currentKcal)), fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onApply) { Text(stringResource(R.string.dash_adapt_apply)) }
            TextButton(onClick = onLater) { Text(stringResource(R.string.dash_adapt_later)) }
        }
    }
}

@Composable
private fun MacroBar(label: String, value: Double, target: Int, color: Color) {
    Column {
        Row {
            Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(if (target > 0) "${value.fmt1()} / $target g" else "${value.fmt1()} g", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
private fun QuickStat(icon: ImageVector, label: String, value: String, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Card(
        modifier.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
        },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp, Line)
    ) {
        Column(
            Modifier.background(Brush.verticalGradient(listOf(SurfTop, Surf))).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(24.dp).background(accent.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = accent, modifier = Modifier.size(14.dp))
                }
                Text(label.uppercase(Locale.ROOT), color = accent, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(value, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun RecapCell(label: String, value: String, accent: Color, modifier: Modifier) {
    Column(modifier) {
        Text(label.uppercase(Locale.ROOT), color = accent, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun StarterRow(label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 13.sp)
        TextButton(onClick = onClick) { Text(stringResource(R.string.ft_start_open), fontSize = 12.sp) }
    }
}

@Composable
private fun HydrationCard(waterMl: Int, goalMl: Int, onAdd: (Int) -> Unit) {
    val done = goalMl > 0 && waterMl >= goalMl
    AppCard(stringResource(R.string.ft_hydration_title), Blue) {
        if (goalMl <= 0) {
            Text(stringResource(R.string.ft_hydration_no_goal), color = Muted, fontSize = 13.sp)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ft_hydration_value, waterMl, goalMl),
                    Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                )
                if (done) Text(
                    stringResource(R.string.ft_hydration_done), color = Green, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                )
            }
            LinearProgressIndicator(
                progress = { (waterMl.toFloat() / goalMl).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = Blue, trackColor = Blue.copy(alpha = 0.16f), strokeCap = StrokeCap.Round, drawStopIndicator = {}
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { onAdd(250) }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.ft_hydration_add250), fontSize = 12.sp)
            }
            FilledTonalButton(onClick = { onAdd(500) }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.ft_hydration_add500), fontSize = 12.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConsistencyCard(days: List<Boolean>) {
    if (days.isEmpty()) return
    val kept = days.count { it }
    val desc = stringResource(R.string.ft_heat_a11y, kept, days.size)
    AppCard(stringResource(R.string.ft_heat_title), Green) {
        Text(stringResource(R.string.ft_heat_note, kept, days.size), color = Muted, fontSize = 12.sp)
        FlowRow(
            Modifier.fillMaxWidth().semantics { contentDescription = desc },
            maxItemsInEachRow = 7,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            days.forEach { keptDay ->
                Box(Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)).background(if (keptDay) Green else Surf2))
            }
        }
        Text(stringResource(R.string.ft_heat_legend), color = Muted, fontSize = 11.sp)
    }
}
