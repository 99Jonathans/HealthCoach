package com.example.healthcoach.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.addTrainingFlag
import com.example.healthcoach.deleteRoutine
import com.example.healthcoach.deleteWorkout
import com.example.healthcoach.duplicateRoutine
import com.example.healthcoach.importHistoryUris
import com.example.healthcoach.makeLighterRoutine
import com.example.healthcoach.moveRoutine
import com.example.healthcoach.removeTrainingFlag
import com.example.healthcoach.setRoutineSchedule
import com.example.healthcoach.logWorkout
import com.example.healthcoach.restoreRoutine
import com.example.healthcoach.restoreWorkout
import com.example.healthcoach.saveRoutine
import com.example.healthcoach.updateRoutine
import com.example.healthcoach.updateWorkout
import com.example.healthcoach.data.ExerciseGoals
import com.example.healthcoach.data.ExerciseHistory
import com.example.healthcoach.data.ExerciseStats
import com.example.healthcoach.data.ParsedWorkout
import com.example.healthcoach.data.Routine
import com.example.healthcoach.data.RoutinePlanner
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.Workout
import com.example.healthcoach.data.WorkoutExercise
import com.example.healthcoach.data.WorkoutSet
import com.example.healthcoach.data.WorkoutSort
import com.example.healthcoach.data.exerciseNamesFromHistory
import com.example.healthcoach.data.exercisesFor
import com.example.healthcoach.data.routineExerciseCount
import com.example.healthcoach.data.muscleRecovery
import com.example.healthcoach.data.offerLighterWeek
import com.example.healthcoach.data.stalledLifts
import com.example.healthcoach.data.trainingHabits
import com.example.healthcoach.data.suggestedSwap
import com.example.healthcoach.data.parseWorkout
import com.example.healthcoach.data.parsedWorkout
import com.example.healthcoach.data.sortWorkouts
import com.example.healthcoach.data.workoutMatchesSource
import com.example.healthcoach.data.workoutSummary
import com.example.healthcoach.notify.RestTimer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

private val DAY_FMT = DateTimeFormatter.ofPattern("EEE d MMM")
private val SHORT_FMT = DateTimeFormatter.ofPattern("d MMM")

/** Whole days between [d] and today (never negative). */
private fun daysAgoFor(d: LocalDate): Int =
    runCatching { java.time.temporal.ChronoUnit.DAYS.between(d, LocalDate.now()).toInt() }.getOrDefault(0).coerceAtLeast(0)

private fun weekStart(date: String): LocalDate =
    runCatching { LocalDate.parse(date).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
        .getOrElse { LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }

@Composable
private fun sourceLabel(s: String): String = when (s) {
    "health_connect" -> stringResource(R.string.train_source_watch)
    "csv" -> stringResource(R.string.train_source_csv)
    "manual" -> stringResource(R.string.train_source_manual)
    "strava" -> stringResource(R.string.train_source_strava)
    "liftoff" -> stringResource(R.string.train_source_liftoff)
    "import_ai" -> stringResource(R.string.train_source_ai)
    else -> s
}

private fun editableSource(s: String) = s == "manual" || s == "csv" || s == "liftoff" || s == "import_ai"

@Composable
fun TrainingScreen(vm: MainViewModel, snackbar: SnackbarHostState, onAskCoach: () -> Unit) {
    val ctx = LocalContext.current
    val workouts by vm.allWorkouts.collectAsStateWithLifecycle()
    val allSets by vm.workoutSets.collectAsStateWithLifecycle()
    val setsByWorkout = remember(allSets) { allSets.groupBy { it.workoutId } }
    val routines by vm.routines.collectAsStateWithLifecycle()
    val tokens = remember { Tokens(ctx) }
    // Saved routine order and weekly routine plan (stored in Tokens, no database change).
    var routineOrder by remember { mutableStateOf(RoutinePlanner.order(tokens)) }
    var routineSchedule by remember { mutableStateOf(RoutinePlanner.schedule(tokens)) }
    val orderedRoutines = remember(routines, routineOrder) { RoutinePlanner.ordered(routines, routineOrder) }
    var planningRoutine by remember { mutableStateOf<Routine?>(null) }
    var planDraft by remember { mutableStateOf<Set<Int>>(emptySet()) }
    val dayLabels = listOf(
        stringResource(R.string.t3_day_mo), stringResource(R.string.t3_day_tu), stringResource(R.string.t3_day_we),
        stringResource(R.string.t3_day_th), stringResource(R.string.t3_day_fr), stringResource(R.string.t3_day_sa),
        stringResource(R.string.t3_day_su)
    )
    val flags by vm.trainingFlags.collectAsStateWithLifecycle()
    val workoutGoal by vm.workoutGoal.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var showSafety by remember { mutableStateOf(false) }
    var showLighterPicker by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    var editWorkout by remember { mutableStateOf<Workout?>(null) }
    var repeatSource by remember { mutableStateOf<Workout?>(null) }
    var routinePrefill by remember { mutableStateOf<Routine?>(null) }
    var showNewRoutine by remember { mutableStateOf(false) }
    var editRoutine by remember { mutableStateOf<Routine?>(null) }
    var showLive by remember { mutableStateOf(false) }
    var liveRoutine by remember { mutableStateOf<Routine?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(WorkoutSort.NEWEST) }
    var sourceFilter by remember { mutableStateOf<String?>(null) }
    // Secondary training cards stay one tap away so the overview shows the sessions first.
    var showTools by rememberSaveable { mutableStateOf(false) }
    var showStats by rememberSaveable { mutableStateOf(false) }
    var showAiPlan by remember { mutableStateOf(false) }
    var showAnalysis by remember { mutableStateOf(false) }
    // Exercise goals live in Tokens; saving updates this map right away, restores reload it.
    var goals by remember { mutableStateOf(ExerciseGoals.load(tokens)) }
    val dataEpoch by vm.dataEpoch.collectAsStateWithLifecycle()
    LaunchedEffect(dataEpoch) {
        goals = ExerciseGoals.load(tokens)
        // Restore/backup can change routine order and weekday plan: reload them as well.
        routineOrder = RoutinePlanner.order(tokens)
        routineSchedule = RoutinePlanner.schedule(tokens)
    }

    // ---- rest timer (state lives in a singleton; shows a countdown notification with Skip) ----
    val rest by RestTimer.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { RestTimer.restore(ctx) }
    fun exactAlarmBlockedNow(): Boolean =
        Build.VERSION.SDK_INT >= 31 &&
            ctx.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == false
    var exactAlarmBlocked by remember { mutableStateOf(exactAlarmBlockedNow()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { exactAlarmBlocked = exactAlarmBlockedNow() }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) RestTimer.refreshNotification(ctx)
    }
    fun startRest(sec: Int) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        RestTimer.start(ctx, sec)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importHistoryUris(uris)
    }
    fun importCsv() = picker.launch(HISTORY_IMPORT_MIMES)

    val parsed = remember(workouts, setsByWorkout) {
        workouts.associate { w -> w.id to parsedWorkout(w, setsByWorkout[w.id].orEmpty()) }
    }
    val knownExercises = remember(workouts, setsByWorkout) { exerciseNamesFromHistory(workouts, setsByWorkout) }
    val progress = remember(workouts, setsByWorkout) { ExerciseStats.build(workouts, setsByWorkout) }
    var openEx by remember { mutableStateOf<ExerciseHistory?>(null) }
    // Today and the current time are live state: recovery, weekday plan and "trained today" roll over without a restart.
    val todayKey by vm.todayKey.collectAsStateWithLifecycle()
    val today = remember(todayKey) { runCatching { LocalDate.parse(todayKey) }.getOrDefault(LocalDate.now()) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            nowMs = System.currentTimeMillis()
        }
    }
    val thisWeek = weekStart(today.toString())
    val stalls = remember(workouts, setsByWorkout, today) { stalledLifts(workouts, setsByWorkout, today = today) }
    val offerLighter = remember(stalls, flags, today) { offerLighterWeek(flags, stalls, today) }
    val summary = remember(workouts, workoutGoal, today) { workoutSummary(workouts, today, workoutGoal) }
    val sources = remember(workouts) { workouts.map { it.source }.distinct().sorted() }
    val byWeek = remember(workouts) {
        workouts.groupBy { weekStart(it.date) }.toSortedMap(compareByDescending<LocalDate> { it })
    }
    val shownByWeek = remember(workouts, query, sort, sourceFilter) {
        val q = query.trim().lowercase()
        val filtered = workouts.filter {
            (q.isEmpty() || it.name.lowercase().contains(q) || it.description.lowercase().contains(q) || it.date.contains(q)) &&
                workoutMatchesSource(it, sourceFilter)
        }
        val weekOrder = if (sort == WorkoutSort.OLDEST) compareBy<LocalDate> { it } else compareByDescending<LocalDate> { it }
        sortWorkouts(filtered, sort).groupBy { weekStart(it.date) }.toSortedMap(weekOrder)
    }

    fun volumeOf(list: List<Workout>?) = list?.sumOf { parsed[it.id]?.volume ?: 0 } ?: 0
    fun minutesOf(list: List<Workout>?) = list?.sumOf { it.durationMin } ?: 0

    val weeks = (7 downTo 0).map { thisWeek.minusWeeks(it.toLong()) }
    val volumes = weeks.map { volumeOf(byWeek[it]).toFloat() }
    val useVolume = volumes.any { it > 0f }
    val series = if (useVolume) volumes else weeks.map { minutesOf(byWeek[it]).toFloat() }
    val unit = parsed.values.firstOrNull { it.volume > 0 }?.unit ?: "kg"

    val lastWorkout = remember(workouts) { workouts.maxByOrNull { it.startTs } }
    val habits = remember(workouts, setsByWorkout, today, workoutGoal) { trainingHabits(workouts, setsByWorkout, today, workoutGoal) }
    val recovery = remember(workouts, setsByWorkout, nowMs) { muscleRecovery(workouts, setsByWorkout, nowMs = nowMs) }
    val plannedToday = remember(routines, routineSchedule, today) { RoutinePlanner.plannedForToday(tokens, routines, today) }
    val nextPlan = remember(routines, routineSchedule, today) { RoutinePlanner.nextPlanned(tokens, routines, today) }
    val trainedToday = workouts.any { it.date == today.toString() }

    fun deleteWorkout(w: Workout) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        // Keep the exact stored rows (RPE, warm-up flags) so Undo restores them instead of re-parsing the text.
        val snapshotSets = setsByWorkout[w.id].orEmpty()
        vm.deleteWorkout(w)
        scope.launch {
            if (snackbar.showSnackbar(ctx.getString(R.string.train_deleted_workout, w.name), actionLabel = ctx.getString(R.string.common_undo), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
                vm.restoreWorkout(w, snapshotSets)
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().imePadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ScreenHeader(stringResource(R.string.train_tab_title), stringResource(R.string.train_header_sub, workouts.size)) {
                    IconButton(onClick = { liveRoutine = null; showLive = true }) { Icon(Icons.Filled.PlayArrow, stringResource(R.string.live_title)) }
                    IconButton(onClick = { importCsv() }) { Icon(Icons.Filled.UploadFile, stringResource(R.string.train_import_csv)) }
                    IconButton(onClick = onAskCoach) { Icon(Icons.Filled.AutoAwesome, stringResource(R.string.train_ask_trainer)) }
                }
            }
            item { InlineCoach(vm, "training", Orange, onOpenFull = onAskCoach) }
            // Weekly hero: goal ring, volume and the three main actions (live, AI plan, AI analysis).
            item {
                TrainingHeroCard(
                    summary, habits,
                    onStartLive = { liveRoutine = null; showLive = true },
                    onOpenPlan = { showAiPlan = true },
                    onOpenAnalysis = { showAnalysis = true }
                )
            }
            if (plannedToday.isNotEmpty()) item {
                TodayPlanCard(plannedToday, trainedToday) { r -> liveRoutine = r; showLive = true }
            } else if (nextPlan != null) item {
                NextPlanCard(nextPlan.first.format(SHORT_FMT), nextPlan.second) { r -> liveRoutine = r; showLive = true }
            }
            // Repeat the most recent workout with one tap (opens a prefilled copy for today).
            if (lastWorkout != null) item {
                OutlinedButton(
                    onClick = { repeatSource = lastWorkout },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.t2_repeat_last, lastWorkout.name), fontSize = 12.sp, maxLines = 1)
                }
            }
            // Routines, rest timer and training safety are grouped behind one tap for a shorter overview.
            item {
                SectionToggle(
                    title = stringResource(R.string.train_section_tools),
                    expanded = showTools, accent = Orange
                ) { showTools = !showTools }
            }
            // Training safety: pain flags, stalled lifts and lighter-week guidance (not medical advice).
            if (showTools) item {
                AppCard(stringResource(R.string.x_safety_title), Orange) {
                    Text(stringResource(R.string.x_safety_note), color = Muted, fontSize = 11.sp)
                    if (stalls.isNotEmpty()) {
                        Text(stringResource(R.string.x_safety_stalls_title), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        stalls.take(3).forEach { s ->
                            Text(
                                stringResource(
                                    R.string.x_safety_stall_line, s.exercise,
                                    "%.1f".format(s.bestE1Rm), "%.1f".format(s.latestE1Rm), s.sessions
                                ),
                                fontSize = 12.sp
                            )
                            val swap = suggestedSwap(s.exercise)
                            Text(
                                if (swap != null) stringResource(R.string.x_safety_stall_advice, swap)
                                else stringResource(R.string.x_safety_stall_no_swap),
                                color = Muted, fontSize = 11.sp
                            )
                        }
                    }
                    val shownFlags = flags.takeLast(6).reversed()
                    shownFlags.forEach { f ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    if (f.kind == "pain") stringResource(R.string.x_safety_pain_line, f.exercise, f.date)
                                    else "${f.exercise} · ${f.date}",
                                    fontSize = 12.sp, fontWeight = FontWeight.Medium
                                )
                                if (f.note.isNotBlank()) Text(f.note, color = Muted, fontSize = 11.sp)
                                if (f.kind == "pain") {
                                    val swap = suggestedSwap(f.exercise)
                                    Text(
                                        if (swap != null) stringResource(R.string.x_safety_pain_advice, swap)
                                        else stringResource(R.string.x_safety_pain_no_swap),
                                        color = Muted, fontSize = 11.sp
                                    )
                                }
                            }
                            TextButton(onClick = { vm.removeTrainingFlag(f.id) }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Text(stringResource(R.string.x_safety_remove), fontSize = 11.sp)
                            }
                        }
                    }
                    if (flags.isEmpty() && stalls.isEmpty()) {
                        Text(stringResource(R.string.x_safety_no_flags), color = Muted, fontSize = 12.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showSafety = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(stringResource(R.string.x_safety_add), fontSize = 12.sp)
                        }
                        if (offerLighter) TextButton(
                            onClick = { showLighterPicker = true }, contentPadding = PaddingValues(horizontal = 6.dp)
                        ) { Text(stringResource(R.string.x_safety_make_lighter), fontSize = 12.sp) }
                    }
                    if (offerLighter) Text(stringResource(R.string.x_safety_lighter_note), color = Muted, fontSize = 11.sp)
                }
            }
            if (workouts.isNotEmpty()) item {
                OutlinedTextField(
                    query, { query = it.take(50) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.train_search_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) }
                )
            }
            if (workouts.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = sourceFilter == null, onClick = { sourceFilter = null }, label = { Text(stringResource(R.string.train_filter_all)) })
                        sources.forEach { s ->
                            FilterChip(selected = sourceFilter == s, onClick = { sourceFilter = s }, label = { Text(sourceLabel(s)) })
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            WorkoutSort.NEWEST to R.string.train_sort_newest,
                            WorkoutSort.OLDEST to R.string.train_sort_oldest,
                            WorkoutSort.LONGEST to R.string.train_sort_longest,
                            WorkoutSort.CALORIES to R.string.train_sort_calories,
                            WorkoutSort.NAME to R.string.train_sort_name
                        ).forEach { (s, label) ->
                            FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(stringResource(label)) })
                        }
                    }
                }
            }
            if (workouts.isEmpty() && routines.isEmpty()) item {
                EmptyState(
                    Icons.Filled.FitnessCenter, stringResource(R.string.train_empty_title),
                    stringResource(R.string.train_empty_text),
                    stringResource(R.string.train_import_csv)
                ) { importCsv() }
            } else {
                // routines (always visible now: the main starting point of the training tab)
                item {
                    AppCard(stringResource(R.string.train_routines_title), Green, trailing = {
                        TextButton(onClick = { showNewRoutine = true }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.train_new), fontSize = 12.sp) }
                    }) {
                        if (orderedRoutines.isEmpty()) {
                            Text(stringResource(R.string.train_routines_empty), color = Muted, fontSize = 13.sp)
                        }
                        orderedRoutines.forEachIndexed { idx, r ->
                            // Free-text notes and RPE lines are not exercises.
                            val exCount = routineExerciseCount(r.items)
                            val days = routineSchedule[r.id].orEmpty()
                            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(r.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                                        val count = pluralStringResource(R.plurals.train_exercises_count, exCount, exCount)
                                        val scheduleText = if (days.isNotEmpty())
                                            " \u00B7 " + stringResource(
                                                R.string.t3_scheduled_on,
                                                days.sorted().joinToString(", ") { d -> dayLabels.getOrElse(d - 1) { d.toString() } }
                                            )
                                        else ""
                                        Text(count + scheduleText, color = Muted, fontSize = 12.sp)
                                    }
                                    // Move routine up/down: saves the new order in Tokens so it survives restarts.
                                    IconButton(
                                        onClick = { routineOrder = vm.moveRoutine(orderedRoutines, routineOrder, r, -1) },
                                        enabled = idx > 0, modifier = Modifier.size(34.dp)
                                    ) { Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.t3_move_up), tint = Muted, modifier = Modifier.size(20.dp)) }
                                    IconButton(
                                        onClick = { routineOrder = vm.moveRoutine(orderedRoutines, routineOrder, r, 1) },
                                        enabled = idx < orderedRoutines.lastIndex, modifier = Modifier.size(34.dp)
                                    ) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.t3_move_down), tint = Muted, modifier = Modifier.size(20.dp)) }
                                }
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(onClick = { planDraft = days; planningRoutine = r }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                        Text(stringResource(R.string.t3_plan), fontSize = 12.sp)
                                    }
                                    TextButton(onClick = { liveRoutine = r; showLive = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                        Text(stringResource(R.string.live_start), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    TextButton(onClick = { routinePrefill = r }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                        Text(stringResource(R.string.train_start), fontSize = 12.sp)
                                    }
                                    IconButton(onClick = { editRoutine = r }, modifier = Modifier.size(40.dp)) {
                                        Icon(Icons.Filled.Edit, stringResource(R.string.train_edit_routine), tint = Muted, modifier = Modifier.size(20.dp))
                                    }
                                    IconButton(onClick = { vm.duplicateRoutine(r) }, modifier = Modifier.size(40.dp)) {
                                        Icon(Icons.Filled.ContentCopy, stringResource(R.string.train_copy_routine), tint = Muted, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = {
                                        // Keep the old position and weekdays so Undo brings the routine back exactly as it was.
                                        val prevOrder = routineOrder
                                        val prevSchedule = routineSchedule
                                        vm.deleteRoutine(r)
                                        routineSchedule = prevSchedule - r.id
                                        routineOrder = prevOrder - r.id
                                        scope.launch {
                                            if (snackbar.showSnackbar(ctx.getString(R.string.train_deleted_routine, r.name), actionLabel = ctx.getString(R.string.common_undo), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                                                vm.restoreRoutine(r, prevOrder, prevSchedule)
                                                routineOrder = prevOrder
                                                routineSchedule = prevSchedule
                                            }
                                        }
                                    }, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.Delete, stringResource(R.string.train_delete_routine), tint = Muted, modifier = Modifier.size(20.dp)) }
                                }
                            }
                        }
                    }
                }
                if (workouts.isNotEmpty()) item { TrainingHabitCard(habits) }
                if (workouts.isNotEmpty()) item { MuscleRecoveryCard(recovery) }
                // rest timer
                if (showTools) item {
                    AppCard(stringResource(R.string.train_rest_title), Orange, trailing = {
                        if (rest != null) TextButton(onClick = { RestTimer.reset(ctx) }, contentPadding = PaddingValues(0.dp)) {
                            Text(stringResource(R.string.train_reset), fontSize = 12.sp)
                        }
                    }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                rest?.let { "%d:%02d".format(it.remainingSec / 60, it.remainingSec % 60) } ?: "0:00",
                                fontSize = 28.sp, fontWeight = FontWeight.Bold,
                                color = if ((rest?.remainingSec ?: 1) == 0) Green else Color.Unspecified
                            )
                            val current = rest
                            if (current != null && current.remainingSec > 0) {
                                FilledTonalButton(onClick = {
                                    if (current.running) RestTimer.pause(ctx) else RestTimer.resume(ctx)
                                }) {
                                    Text(if (current.running) stringResource(R.string.train_pause) else stringResource(R.string.train_resume))
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Icon(Icons.Filled.Timer, null, tint = Muted)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(60, 90, 120, 180).forEach { sec ->
                                AssistChip(
                                    onClick = { startRest(sec) },
                                    label = { Text("${sec}s") }
                                )
                            }
                        }
                        // Android 14+ often blocks exact alarms: the rest end may ring late without this permission.
                        if (exactAlarmBlocked) {
                            Text(stringResource(R.string.t2_exact_alarm_hint), color = Warn, fontSize = 11.sp)
                            TextButton(
                                onClick = {
                                    runCatching {
                                        ctx.startActivity(
                                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                },
                                contentPadding = PaddingValues(0.dp)
                            ) { Text(stringResource(R.string.t2_exact_alarm_open), fontSize = 12.sp) }
                        }
                    }
                }
                item {
                    SectionToggle(
                        title = stringResource(R.string.train_section_stats),
                        expanded = showStats, accent = Orange
                    ) { showStats = !showStats }
                }
                if (showStats) item {
                    val cur = byWeek[thisWeek]
                    AppCard(stringResource(R.string.train_this_week), Orange) {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            Stat(stringResource(R.string.train_stat_sessions), "${cur?.size ?: 0}")
                            Stat(stringResource(R.string.train_stat_time), stringResource(R.string.train_min, minutesOf(cur)))
                            Stat(stringResource(R.string.train_stat_volume), if (volumeOf(cur) > 0) "%,d $unit".format(volumeOf(cur)) else "\u2014")
                        }
                        Text(pluralStringResource(R.plurals.train_week_goal, summary.weekSessions, summary.weekSessions, workoutGoal), color = Muted, fontSize = 12.sp)
                        LinearProgressIndicator(
                            progress = { if (workoutGoal > 0) (summary.weekSessions.toFloat() / workoutGoal).coerceIn(0f, 1f) else 0f },
                            modifier = Modifier.fillMaxWidth().height(6.dp), color = Orange,
                            trackColor = Orange.copy(alpha = 0.16f), strokeCap = androidx.compose.ui.graphics.StrokeCap.Round, drawStopIndicator = {}
                        )
                        HorizontalDivider()
                        SectionTitle(stringResource(if (useVolume) R.string.train_weekly_volume else R.string.train_weekly_minutes))
                        BarChart(
                            series, weeks.map { stringResource(R.string.train_week_of, it.format(SHORT_FMT)) },
                            weeks.map { it.format(DateTimeFormatter.ofPattern("d/M")) }, Orange,
                            { if (useVolume) "%,d $unit".format(it.roundToInt()) else ctx.getString(R.string.train_min, it.roundToInt()) },
                            contentDescription = stringResource(R.string.a11y_chart_training)
                        )
                    }
                }
                if (showStats) item {
                    AppCard(stringResource(R.string.train_alltime_title), Purple) {
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            Stat(stringResource(R.string.train_stat_sessions), "${summary.totalSessions}")
                            Stat(stringResource(R.string.train_stat_time), stringResource(R.string.train_min, summary.totalMinutes))
                            Stat(stringResource(R.string.train_stat_energy), if (summary.totalKcal > 0) "%,d kcal".format(summary.totalKcal) else "\u2014")
                        }
                        Text(
                            pluralStringResource(
                                R.plurals.train_month_value, summary.thisMonthSessions,
                                summary.thisMonthSessions, ctx.getString(R.string.train_min, summary.thisMonthMinutes)
                            ),
                            color = Muted, fontSize = 12.sp
                        )
                        if (summary.totalDistanceKm > 0) Text(stringResource(R.string.train_stat_distance, "%.1f km".format(summary.totalDistanceKm)), color = Muted, fontSize = 12.sp)
                        if (summary.weekStreak > 1) Text(
                            pluralStringResource(R.plurals.train_streak_weeks, summary.weekStreak, summary.weekStreak),
                            color = Orange, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                        )
                        summary.topName?.let { Text(stringResource(R.string.train_top_workout, it), color = Muted, fontSize = 12.sp) }
                    }
                }
                if (showStats) item { ExerciseCard(progress, unit, goals = goals) { openEx = it } }
                if (showStats) item { RecordsCard(progress, unit) { openEx = it } }
                // Weekly muscle-group balance: sets per group, gaps and over-weighted groups at a glance.
                if (showStats) item { MuscleBalanceCard(workouts, setsByWorkout) }
                if (shownByWeek.isEmpty()) item {
                    Text(stringResource(R.string.train_no_match), color = Muted, fontSize = 13.sp)
                }
                shownByWeek.forEach { (ws, list) ->
                    item(key = "week_$ws") {
                        val label = when (ws) {
                            thisWeek -> stringResource(R.string.train_this_week_label)
                            thisWeek.minusWeeks(1) -> stringResource(R.string.train_last_week_label)
                            else -> stringResource(R.string.train_week_range, ws.format(SHORT_FMT), ws.plusDays(6).format(SHORT_FMT))
                        }
                        val vol = volumeOf(list)
                        val sessions = ctx.getString(if (list.size == 1) R.string.train_session_count else R.string.train_session_count_plural, list.size)
                        Column(Modifier.padding(top = 4.dp)) {
                            Text(label, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "$sessions \u00B7 ${ctx.getString(R.string.train_min, minutesOf(list))}" +
                                    if (vol > 0) " \u00B7 %,d $unit".format(vol) else "",
                                color = Muted, fontSize = 12.sp
                            )
                        }
                    }
                    items(list, key = { it.id }) { w ->
                        WorkoutCard(
                            w, parsed[w.id] ?: ParsedWorkout(emptyList(), 0, "kg", ""),
                            prs = progress.prByWorkout[w.id].orEmpty(),
                            onEdit = if (editableSource(w.source)) ({ editWorkout = w }) else null,
                            onDelete = if (editableSource(w.source)) ({ deleteWorkout(w) }) else null,
                            onRepeat = { repeatSource = w }
                        )
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            text = { Text(stringResource(R.string.train_log_workout)) }, icon = { Icon(Icons.Filled.Add, null) },
            onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); showLog = true },
            containerColor = Orange, contentColor = Color.Black,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        )
    }

    if (showLog) LogWorkoutDialog(onDismiss = { showLog = false }, knownExercises = knownExercises) { n, m, k, notes, dist, date, ex ->
        vm.logWorkout(n, m, k, notes, daysAgoFor(date), dist, exercises = ex)
    }
    routinePrefill?.let { r ->
        LogWorkoutDialog(
            onDismiss = { routinePrefill = null }, prefillName = r.name, prefillNotes = r.items, knownExercises = knownExercises
        ) { n, m, k, notes, dist, date, ex ->
            vm.logWorkout(n, m, k, notes, daysAgoFor(date), dist, exercises = ex)
        }
    }
    editWorkout?.let { w ->
        LogWorkoutDialog(
            onDismiss = { editWorkout = null }, initial = w, prefillName = w.name, prefillNotes = w.description,
            initialSets = setsByWorkout[w.id].orEmpty(), knownExercises = knownExercises
        ) { n, m, k, notes, dist, date, ex ->
            val dateStr = date.toString()
            // Editing the date moves the start time to the same clock time on the new day.
            val newStart = if (dateStr == w.date) w.startTs else runCatching {
                val t = java.time.Instant.ofEpochMilli(w.startTs).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withSecond(0).withNano(0)
                date.atTime(t).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrElse {
                date.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            }
            vm.updateWorkout(
                w.copy(name = n, durationMin = m, kcal = k.toDouble(), description = notes, distanceKm = dist, date = dateStr, startTs = newStart),
                ex
            )
        }
    }
    repeatSource?.let { src ->
        LogWorkoutDialog(
            onDismiss = { repeatSource = null }, prefillName = src.name, prefillNotes = src.description,
            prefillExercises = exercisesFor(src, setsByWorkout[src.id].orEmpty()),
            prefillDate = LocalDate.now(), knownExercises = knownExercises
        ) { n, m, k, notes, dist, date, ex ->
            vm.logWorkout(n, m, k, notes, daysAgoFor(date), dist, exercises = ex)
        }
    }
    if (showSafety) TrainingSafetyDialog(vm, knownExercises) { showSafety = false }
    if (showLighterPicker) LighterRoutineDialog(routines, onPick = { r ->
        vm.makeLighterRoutine(r); showLighterPicker = false
    }) { showLighterPicker = false }
    if (showNewRoutine) RoutineDialog(onDismiss = { showNewRoutine = false }, knownExercises = knownExercises) { name, items -> vm.saveRoutine(name, items) }
    editRoutine?.let { r ->
        RoutineDialog(onDismiss = { editRoutine = null }, knownExercises = knownExercises, initial = r) { name, items ->
            vm.updateRoutine(r, name, items)
        }
    }
    // Weekly routine planning: pick the weekdays on which this routine shows up as a hint.
    planningRoutine?.let { r ->
        AlertDialog(
            onDismissRequest = { planningRoutine = null },
            title = { Text(stringResource(R.string.t3_plan_title, r.name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.t3_plan_note), color = Muted, fontSize = 12.sp)
                    (1..7).forEach { d ->
                        val on = d in planDraft
                        FilterChip(
                            selected = on,
                            onClick = { planDraft = if (on) planDraft - d else planDraft + d },
                            label = { Text(dayLabels[d - 1]) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    routineSchedule = vm.setRoutineSchedule(r.id, planDraft)
                    planningRoutine = null
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                TextButton(onClick = { planningRoutine = null }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }
    if (showLive) {
        val r = liveRoutine
        LiveWorkoutDialog(
            vm, onDismiss = { showLive = false },
            prefillName = r?.name.orEmpty(), prefillItems = r?.items.orEmpty(),
            knownExercises = knownExercises, progress = progress.exercises, goals = goals, onRest = { startRest(it) }
        )
    }
    if (showAiPlan) AiPlanDialog(vm) { showAiPlan = false }
    if (showAnalysis) AiAnalysisDialog(vm, onDismiss = { showAnalysis = false }, onAskCoach = onAskCoach)
    openEx?.let { ex ->
        ExerciseDialog(
            ex, unit,
            goal = goals[ExerciseGoals.keyOf(ex.name)],
            onSaveGoal = { g ->
                goals = if (g == null) ExerciseGoals.without(goals, ex.name) else ExerciseGoals.withGoal(goals, g)
                ExerciseGoals.save(tokens, goals)
            }
        ) { openEx = null }
    }
}

@Composable
private fun WorkoutCard(
    w: Workout, p: ParsedWorkout, prs: List<String>, onEdit: (() -> Unit)?, onDelete: (() -> Unit)?,
    onRepeat: (() -> Unit)? = null
) {
    var open by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    AppCard(onClick = { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(w.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1)
                Text("${runCatching { LocalDate.parse(w.date).format(DAY_FMT) }.getOrDefault(w.date)} \u00B7 ${sourceLabel(w.source)}", color = Muted, fontSize = 12.sp)
            }
            Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.rotate(rotation), tint = Muted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Stat(stringResource(R.string.train_stat_duration), if (w.durationMin > 0) stringResource(R.string.train_min, w.durationMin) else "\u2014")
            if (p.volume > 0) Stat(stringResource(R.string.train_stat_volume), "%,d ${p.unit}".format(p.volume))
            if (p.exercises.isNotEmpty()) Stat(stringResource(R.string.train_stat_exercises), "${p.exercises.size}")
            if (w.kcal > 0) Stat(stringResource(R.string.train_stat_energy), stringResource(R.string.train_kcal, w.kcal.roundToInt()))
        }
        if (prs.isNotEmpty()) Text(stringResource(R.string.train_pr, prs.joinToString(", ")), color = Orange, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        if (!open && p.exercises.isNotEmpty()) {
            Text(
                p.exercises.take(3).joinToString(" \u00B7 ") { it.first } +
                    if (p.exercises.size > 3) "  +${p.exercises.size - 3}" else "",
                color = Muted, fontSize = 12.sp, maxLines = 1
            )
        }
        AnimatedVisibility(open) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HorizontalDivider()
                if (p.exercises.isEmpty() && p.notes.isBlank()) Text(stringResource(R.string.train_no_details), color = Muted, fontSize = 13.sp)
                p.exercises.forEach { (name, sets) ->
                    Column {
                        Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(sets, color = Muted, fontSize = 12.sp)
                    }
                }
                if (p.notes.isNotBlank()) Text(p.notes, color = Muted, fontSize = 12.sp)
                if (onEdit != null || onDelete != null || onRepeat != null) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (onRepeat != null) TextButton(onClick = onRepeat, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp), tint = Green)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.t2_repeat), color = Green)
                    }
                    if (onEdit != null) TextButton(onClick = onEdit, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Filled.Edit, null, Modifier.size(18.dp), tint = Blue)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.common_edit), color = Blue)
                    }
                    if (onDelete != null) TextButton(onClick = onDelete, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Filled.Delete, null, Modifier.size(18.dp), tint = Warn)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.common_delete), color = Warn)
                    }
                }
            }
        }
    }
}

/** Removes all complete "RPE n" tokens from a note so saving never appends a duplicate. */
private fun stripRpeTokens(text: String): String =
    text.split(';', '\n').map { it.trim() }
        .filter { it.isNotEmpty() && !Regex("""^RPE\s*\d{1,2}$""", RegexOption.IGNORE_CASE).matches(it) }
        .joinToString("; ")

@Composable
private fun LogWorkoutDialog(
    onDismiss: () -> Unit, initial: Workout? = null, prefillName: String = "", prefillNotes: String = "",
    prefillExercises: List<WorkoutExercise> = emptyList(), initialSets: List<WorkoutSet> = emptyList(),
    prefillDate: LocalDate? = null, knownExercises: List<String> = emptyList(),
    onSave: (String, Int, Int, String, Double, LocalDate, List<WorkoutExercise>) -> Unit
) {
    val rpeRegex = remember { Regex("""\bRPE\s*(\d{1,2})\b""", RegexOption.IGNORE_CASE) }
    // Prefill the RPE field from an existing "RPE n" token instead of adding a second one on save.
    val initialRpe = remember(initial?.id) {
        rpeRegex.findAll(if (initial != null) initial.description else prefillNotes)
            .mapNotNull { it.groupValues[1].toIntOrNull()?.takeIf { v -> v in 1..10 } }
            .lastOrNull()?.toString().orEmpty()
    }
    var name by rememberSaveable(initial?.id) { mutableStateOf(if (initial != null) initial.name else prefillName) }
    var minutes by rememberSaveable(initial?.id) { mutableStateOf(initial?.durationMin?.takeIf { it > 0 }?.toString() ?: "") }
    var kcal by rememberSaveable(initial?.id) { mutableStateOf(initial?.kcal?.takeIf { it > 0 }?.roundToInt()?.toString() ?: "") }
    var rpe by rememberSaveable(initial?.id) { mutableStateOf(initialRpe) }
    var distance by rememberSaveable(initial?.id) {
        mutableStateOf(
            initial?.distanceKm?.takeIf { it > 0 }?.let { v ->
                if (v % 1.0 == 0.0) v.toInt().toString() else String.format(java.util.Locale.US, "%.1f", v)
            } ?: ""
        )
    }
    val initialDesc = if (initial != null) stripRpeTokens(initial.description) else prefillNotes
    // Exercise lines are edited as structured sets; the remaining free text stays in the notes field.
    val initialExercises = remember(initial?.id) {
        when {
            initial != null -> setEditorFromExercises(exercisesFor(initial, initialSets))
            prefillExercises.isNotEmpty() -> setEditorFromExercises(prefillExercises)
            else -> setEditorFromText(initialDesc)
        }
    }
    // Typed values survive rotation/process death (exercises are stored as encoded text).
    var exercises by rememberSaveable(initial?.id, stateSaver = SetEditorSaver) { mutableStateOf(initialExercises) }
    var notes by rememberSaveable(initial?.id) { mutableStateOf(parseWorkout(initialDesc).notes) }
    val today = LocalDate.now()
    var dateText by rememberSaveable(initial?.id) {
        mutableStateOf(
            (initial?.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: prefillDate ?: today).toString()
        )
    }
    val parsedDate = remember(dateText) { runCatching { LocalDate.parse(dateText.trim()) }.getOrNull() }
    val dateValid = parsedDate != null && !parsedDate.isAfter(today)
    val minutesVal = minutes.trim().toIntOrNull()
    val minutesValid = minutes.isBlank() || (minutesVal != null && minutesVal in 0..1440)
    val kcalVal = kcal.trim().toIntOrNull()
    val kcalValid = kcal.isBlank() || (kcalVal != null && kcalVal in 0..20_000)
    val distVal = distance.trim().replace(',', '.').toDoubleOrNull()
    val distanceValid = distance.isBlank() || (distVal != null && distVal in 0.0..1000.0)
    val rpeTextVal = rpe.trim().toIntOrNull()
    val rpeValid = rpe.isBlank() || (rpeTextVal != null && rpeTextVal in 1..10)
    AppSheet(
        title = stringResource(if (initial != null) R.string.train_edit_workout else R.string.train_log_workout),
        onDismiss = onDismiss,
        confirmEnabled = name.isNotBlank() && dateValid && minutesValid && kcalValid && distanceValid && rpeValid,
        onConfirm = {
            val date = parsedDate
            if (date != null) {
                val base = listOf(setEditorToText(exercises), notes.trim()).filter { it.isNotBlank() }.joinToString("\n")
                val rpeVal = rpeTextVal?.takeIf { it in 1..10 }
                val fullNotes = base.trim().let { b ->
                    if (rpeVal != null) (if (b.isBlank()) "RPE $rpeVal" else "$b; RPE $rpeVal") else b
                }
                val dist = (distVal ?: 0.0).coerceIn(0.0, 1000.0)
                onSave(
                    name.trim(), (minutesVal ?: 0).coerceIn(0, 1440), (kcalVal ?: 0).coerceIn(0, 20_000),
                    fullNotes, dist, date, setEditorToExercises(exercises)
                )
            }
        }
    ) {
        if (initial == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = parsedDate == today, onClick = { dateText = today.toString() }, label = { Text(stringResource(R.string.train_today)) })
                FilterChip(selected = parsedDate == today.minusDays(1), onClick = { dateText = today.minusDays(1).toString() }, label = { Text(stringResource(R.string.train_yesterday)) })
                FilterChip(selected = parsedDate == today.minusDays(2), onClick = { dateText = today.minusDays(2).toString() }, label = { Text(stringResource(R.string.train_days_ago_2)) })
            }
        }
        OutlinedTextField(
            dateText, { v -> dateText = v.filter { c -> c.isDigit() || c == '-' }.take(10) },
            Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.t2_date_label)) },
            supportingText = {
                if (initial != null) {
                    Text(
                        stringResource(R.string.train_date_source, parsedDate?.format(DAY_FMT) ?: "\u2014", sourceLabel(initial.source)),
                        fontSize = 11.sp
                    )
                } else if (!dateValid) {
                    Text(stringResource(R.string.t2_date_invalid), fontSize = 11.sp)
                }
            }
        )
        OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.train_name_hint)) }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField(stringResource(R.string.train_minutes), minutes, Modifier.weight(1f)) { minutes = it }
            NumField(stringResource(R.string.train_calories), kcal, Modifier.weight(1f)) { kcal = it }
        }
        if (!minutesValid || !kcalValid) {
            Text(
                listOfNotNull(
                    if (!minutesValid) stringResource(R.string.r2_minutes_invalid) else null,
                    if (!kcalValid) stringResource(R.string.r2_kcal_invalid) else null
                ).joinToString(" \u00B7 "),
                color = Warn, fontSize = 11.sp
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                distance, { v -> distance = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) },
                Modifier.weight(1f), singleLine = true,
                label = { Text(stringResource(R.string.train_distance_km), maxLines = 1, fontSize = 12.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            OutlinedTextField(
                rpe, { v -> rpe = v.filter(Char::isDigit).take(2) },
                Modifier.weight(1f), singleLine = true,
                label = { Text(stringResource(R.string.train_rpe_opt), maxLines = 1, fontSize = 12.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = !rpeValid
            )
        }
        if (!distanceValid || !rpeValid) {
            Text(
                listOfNotNull(
                    if (!distanceValid) stringResource(R.string.r2_distance_invalid) else null,
                    if (!rpeValid) stringResource(R.string.r2_rpe_invalid) else null
                ).joinToString(" \u00B7 "),
                color = Warn, fontSize = 11.sp
            )
        }
        Text(stringResource(R.string.train_sets_title), color = Muted, fontSize = 12.sp)
        SetEditor(exercises, { exercises = it }, knownExercises)
        OutlinedTextField(
            notes, { notes = it.take(1000) }, Modifier.fillMaxWidth(), minLines = 2,
            label = { Text(stringResource(R.string.train_notes_label)) }
        )
    }
}

@Composable
private fun RoutineDialog(
    onDismiss: () -> Unit, knownExercises: List<String> = emptyList(), initial: Routine? = null,
    onSave: (String, String) -> Unit
) {
    var name by rememberSaveable(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    val initialItems = initial?.items.orEmpty()
    var exercises by rememberSaveable(initial?.id, stateSaver = SetEditorSaver) { mutableStateOf(setEditorFromText(initialItems)) }
    // Free-text routine lines (legacy items without sets) stay visible and are saved back unchanged.
    var notes by rememberSaveable(initial?.id) { mutableStateOf(parseWorkout(initialItems).notes) }
    val combined = listOf(setEditorToText(exercises), notes.trim()).filter { it.isNotBlank() }.joinToString("\n")
    AppSheet(
        title = stringResource(if (initial != null) R.string.train_edit_routine else R.string.train_new_routine),
        onDismiss = onDismiss,
        confirmEnabled = name.isNotBlank() && combined.isNotBlank(),
        onConfirm = { onSave(name.trim(), combined) }
    ) {
        OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.train_routine_name)) }, singleLine = true)
        Text(stringResource(R.string.train_sets_title), color = Muted, fontSize = 12.sp)
        // Change the exercise order before saving with up/down arrows.
        if (exercises.size > 1) {
            Text(stringResource(R.string.t3_exercise_order), color = Muted, fontSize = 12.sp)
            exercises.forEachIndexed { i, ex ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(ex.name.ifBlank { "\u2013" }, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1)
                    IconButton(
                        onClick = {
                            if (i > 0) exercises = exercises.toMutableList().also {
                                val tmp = it[i - 1]; it[i - 1] = it[i]; it[i] = tmp
                            }
                        },
                        enabled = i > 0, modifier = Modifier.size(34.dp)
                    ) { Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.t3_move_up), modifier = Modifier.size(18.dp)) }
                    IconButton(
                        onClick = {
                            if (i < exercises.lastIndex) exercises = exercises.toMutableList().also {
                                val tmp = it[i + 1]; it[i + 1] = it[i]; it[i] = tmp
                            }
                        },
                        enabled = i < exercises.lastIndex, modifier = Modifier.size(34.dp)
                    ) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.t3_move_down), modifier = Modifier.size(18.dp)) }
                }
            }
        }
        SetEditor(exercises, { exercises = it }, knownExercises)
        OutlinedTextField(
            notes, { notes = it.take(1000) }, Modifier.fillMaxWidth(), minLines = 2,
            label = { Text(stringResource(R.string.train_notes_label)) }
        )
        Text(stringResource(R.string.train_routine_hint), color = Muted, fontSize = 11.sp)
    }
}
