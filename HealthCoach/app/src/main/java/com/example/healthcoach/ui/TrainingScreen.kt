package com.example.healthcoach.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.data.ExerciseHistory
import com.example.healthcoach.data.ExerciseStats
import com.example.healthcoach.data.ParsedWorkout
import com.example.healthcoach.data.Routine
import com.example.healthcoach.data.Workout
import com.example.healthcoach.data.WorkoutSort
import com.example.healthcoach.data.exerciseNamesFromHistory
import com.example.healthcoach.data.parseWorkout
import com.example.healthcoach.data.sortWorkouts
import com.example.healthcoach.data.workoutMatchesSource
import com.example.healthcoach.data.workoutSummary
import com.example.healthcoach.notify.RestTimer
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

private val DAY_FMT = DateTimeFormatter.ofPattern("EEE d MMM")
private val SHORT_FMT = DateTimeFormatter.ofPattern("d MMM")

private fun weekStart(date: String): LocalDate =
    LocalDate.parse(date).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

@Composable
private fun sourceLabel(s: String): String = when (s) {
    "health_connect" -> stringResource(R.string.train_source_watch)
    "csv" -> stringResource(R.string.train_source_csv)
    "manual" -> stringResource(R.string.train_source_manual)
    "strava" -> stringResource(R.string.train_source_strava)
    "liftoff" -> stringResource(R.string.train_source_liftoff)
    else -> s
}

private fun editableSource(s: String) = s == "manual" || s == "csv" || s == "liftoff"

@Composable
fun TrainingScreen(vm: MainViewModel, snackbar: SnackbarHostState, onAskCoach: () -> Unit) {
    val ctx = LocalContext.current
    val workouts by vm.allWorkouts.collectAsStateWithLifecycle()
    val routines by vm.routines.collectAsStateWithLifecycle()
    val workoutGoal by vm.workoutGoal.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var showLog by remember { mutableStateOf(false) }
    var editWorkout by remember { mutableStateOf<Workout?>(null) }
    var routinePrefill by remember { mutableStateOf<Routine?>(null) }
    var showNewRoutine by remember { mutableStateOf(false) }
    var showLive by remember { mutableStateOf(false) }
    var liveRoutine by remember { mutableStateOf<Routine?>(null) }
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(WorkoutSort.NEWEST) }
    var sourceFilter by remember { mutableStateOf<String?>(null) }

    // ---- rest timer (state lives in a singleton; shows a countdown notification with Skip) ----
    val rest by RestTimer.state.collectAsStateWithLifecycle()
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

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importWorkoutsCsv(uri)
    }
    fun importCsv() = picker.launch(
        arrayOf("text/csv", "text/comma-separated-values", "application/csv", "application/vnd.ms-excel", "text/plain", "application/octet-stream")
    )

    val parsed = remember(workouts) { workouts.associate { it.id to parseWorkout(it.description) } }
    val knownExercises = remember(workouts) { exerciseNamesFromHistory(workouts) }
    val progress = remember(workouts) { ExerciseStats.build(workouts) }
    var openEx by remember { mutableStateOf<ExerciseHistory?>(null) }
    val today = LocalDate.now()
    val thisWeek = weekStart(today.toString())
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

    fun deleteWorkout(w: Workout) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        vm.deleteWorkout(w)
        scope.launch {
            if (snackbar.showSnackbar(ctx.getString(R.string.train_deleted_workout, w.name), actionLabel = ctx.getString(R.string.common_undo), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
                vm.restoreWorkout(w)
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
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
                // routines
                item {
                    AppCard(stringResource(R.string.train_routines_title), Green, trailing = {
                        TextButton(onClick = { showNewRoutine = true }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.train_new), fontSize = 12.sp) }
                    }) {
                        if (routines.isEmpty()) {
                            Text(stringResource(R.string.train_routines_empty), color = Muted, fontSize = 13.sp)
                        }
                        routines.forEach { r ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                                    Text(stringResource(R.string.train_exercises_count, r.items.lines().count { it.isNotBlank() }), color = Muted, fontSize = 12.sp)
                                }
                                TextButton(onClick = { liveRoutine = r; showLive = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Text(stringResource(R.string.live_start), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                TextButton(onClick = { routinePrefill = r }) { Text(stringResource(R.string.train_start)) }
                                IconButton(onClick = {
                                    vm.deleteRoutine(r)
                                    scope.launch {
                                        if (snackbar.showSnackbar(ctx.getString(R.string.train_deleted_routine, r.name), actionLabel = ctx.getString(R.string.common_undo), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
                                            vm.restoreRoutine(r)
                                    }
                                }) { Icon(Icons.Filled.Delete, stringResource(R.string.train_delete_routine), tint = Muted) }
                            }
                        }
                    }
                }
                // rest timer
                item {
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
                    }
                }
                item {
                    val cur = byWeek[thisWeek]
                    AppCard(stringResource(R.string.train_this_week), Orange) {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            Stat(stringResource(R.string.train_stat_sessions), "${cur?.size ?: 0}")
                            Stat(stringResource(R.string.train_stat_time), stringResource(R.string.train_min, minutesOf(cur)))
                            Stat(stringResource(R.string.train_stat_volume), if (volumeOf(cur) > 0) "%,d $unit".format(volumeOf(cur)) else "\u2014")
                        }
                        Text(stringResource(R.string.train_week_goal, summary.weekSessions, workoutGoal), color = Muted, fontSize = 12.sp)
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
                            { if (useVolume) "%,d $unit".format(it.roundToInt()) else ctx.getString(R.string.train_min, it.roundToInt()) }
                        )
                    }
                }
                item {
                    AppCard(stringResource(R.string.train_alltime_title), Purple) {
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            Stat(stringResource(R.string.train_stat_sessions), "${summary.totalSessions}")
                            Stat(stringResource(R.string.train_stat_time), stringResource(R.string.train_min, summary.totalMinutes))
                            Stat(stringResource(R.string.train_stat_energy), if (summary.totalKcal > 0) "%,d kcal".format(summary.totalKcal) else "\u2014")
                        }
                        Text(
                            stringResource(R.string.train_month_value, summary.thisMonthSessions, ctx.getString(R.string.train_min, summary.thisMonthMinutes)),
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
                item { ExerciseCard(progress, unit) { openEx = it } }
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
                            onDelete = if (editableSource(w.source)) ({ deleteWorkout(w) }) else null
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

    if (showLog) LogWorkoutDialog(onDismiss = { showLog = false }) { n, m, k, notes, ago -> vm.logWorkout(n, m, k, notes, ago) }
    routinePrefill?.let { r ->
        LogWorkoutDialog(
            onDismiss = { routinePrefill = null }, prefillName = r.name, prefillNotes = r.items
        ) { n, m, k, notes, ago -> vm.logWorkout(n, m, k, notes, ago) }
    }
    editWorkout?.let { w ->
        LogWorkoutDialog(
            onDismiss = { editWorkout = null }, initial = w, prefillName = w.name, prefillNotes = w.description
        ) { n, m, k, notes, _ ->
            vm.updateWorkout(w.copy(name = n, durationMin = m, kcal = k.toDouble(), description = notes))
        }
    }
    if (showNewRoutine) RoutineDialog(onDismiss = { showNewRoutine = false }, knownExercises = knownExercises) { name, items -> vm.saveRoutine(name, items) }
    if (showLive) {
        val r = liveRoutine
        LiveWorkoutDialog(
            vm, onDismiss = { showLive = false },
            prefillName = r?.name.orEmpty(), prefillItems = r?.items.orEmpty(),
            knownExercises = knownExercises, onRest = { startRest(it) }
        )
    }
    openEx?.let { ExerciseDialog(it, unit) { openEx = null } }
}

@Composable
private fun WorkoutCard(
    w: Workout, p: ParsedWorkout, prs: List<String>, onEdit: (() -> Unit)?, onDelete: (() -> Unit)?
) {
    var open by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    AppCard(onClick = { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(w.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1)
                Text("${LocalDate.parse(w.date).format(DAY_FMT)} \u00B7 ${sourceLabel(w.source)}", color = Muted, fontSize = 12.sp)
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
                if (onEdit != null || onDelete != null) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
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

@Composable
private fun LogWorkoutDialog(
    onDismiss: () -> Unit, initial: Workout? = null, prefillName: String = "", prefillNotes: String = "",
    onSave: (String, Int, Int, String, Int) -> Unit
) {
    var name by remember { mutableStateOf(if (initial != null) initial.name else prefillName) }
    var minutes by remember { mutableStateOf(initial?.durationMin?.takeIf { it > 0 }?.toString() ?: "") }
    var kcal by remember { mutableStateOf(initial?.kcal?.takeIf { it > 0 }?.roundToInt()?.toString() ?: "") }
    var notes by remember { mutableStateOf(if (initial != null) initial.description else prefillNotes) }
    var rpe by remember { mutableStateOf("") }
    var daysAgo by remember {
        mutableStateOf(
            if (initial != null) runCatching { java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(initial.date), LocalDate.now()).toInt() }.getOrDefault(0) else 0
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial != null) R.string.train_edit_workout else R.string.train_log_workout)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (initial == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = daysAgo == 0, onClick = { daysAgo = 0 }, label = { Text(stringResource(R.string.train_today)) })
                        FilterChip(selected = daysAgo == 1, onClick = { daysAgo = 1 }, label = { Text(stringResource(R.string.train_yesterday)) })
                        FilterChip(selected = daysAgo == 2, onClick = { daysAgo = 2 }, label = { Text(stringResource(R.string.train_days_ago_2)) })
                    }
                } else {
                    Text(stringResource(R.string.train_date_source, LocalDate.parse(initial.date).format(DAY_FMT), sourceLabel(initial.source)), color = Muted, fontSize = 12.sp)
                }
                OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.train_name_hint)) }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumField(stringResource(R.string.train_minutes), minutes, Modifier.weight(1f)) { minutes = it }
                    NumField(stringResource(R.string.train_calories), kcal, Modifier.weight(1f)) { kcal = it }
                    NumField(stringResource(R.string.train_rpe_opt), rpe, Modifier.weight(1f)) { rpe = it }
                }
                OutlinedTextField(
                    notes, { notes = it.take(1000) }, Modifier.fillMaxWidth(), minLines = 3,
                    label = { Text(stringResource(R.string.train_exercises_hint)) },
                    placeholder = { Text(stringResource(R.string.train_exercises_placeholder)) }
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && minutes.isNotEmpty(),
                onClick = {
                    val rpeVal = rpe.toIntOrNull()?.takeIf { it in 1..10 }
                    val fullNotes = notes.trim().let { base ->
                        if (rpeVal != null) (if (base.isBlank()) "RPE $rpeVal" else "$base; RPE $rpeVal") else base
                    }
                    onSave(name.trim(), minutes.toIntOrNull() ?: 0, kcal.toIntOrNull() ?: 0, fullNotes, daysAgo)
                    onDismiss()
                }
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}

@Composable
private fun RoutineDialog(onDismiss: () -> Unit, knownExercises: List<String> = emptyList(), onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var items by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.train_new_routine)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.train_routine_name)) }, singleLine = true)
                OutlinedTextField(
                    items, { items = it.take(1000) }, Modifier.fillMaxWidth(), minLines = 5,
                    label = { Text(stringResource(R.string.train_routine_items)) },
                    placeholder = { Text(stringResource(R.string.train_routine_placeholder)) }
                )
                if (knownExercises.isNotEmpty()) {
                    Text(stringResource(R.string.live_suggestions), color = Muted, fontSize = 11.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        knownExercises.take(10).forEach { n ->
                            AssistChip(
                                onClick = { items = (if (items.isBlank()) "" else items.trimEnd() + "\n") + n + ": " },
                                label = { Text(n, fontSize = 12.sp) }
                            )
                        }
                    }
                }
                Text(stringResource(R.string.train_routine_hint), color = Muted, fontSize = 11.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && items.isNotBlank(), onClick = { onSave(name.trim(), items); onDismiss() }) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}
