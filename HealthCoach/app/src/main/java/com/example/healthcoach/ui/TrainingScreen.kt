package com.example.healthcoach.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material.icons.filled.ListAlt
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.data.ExerciseHistory
import com.example.healthcoach.data.ExerciseStats
import com.example.healthcoach.data.ParsedWorkout
import com.example.healthcoach.data.Routine
import com.example.healthcoach.data.Workout
import com.example.healthcoach.data.parseWorkout
import kotlinx.coroutines.delay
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

private fun sourceLabel(s: String) = when (s) {
    "health_connect" -> "Watch"
    "csv" -> "CSV import"
    "manual" -> "Manual"
    "strava" -> "Strava"
    "liftoff" -> "LiftOff"
    else -> s
}

private fun editableSource(s: String) = s == "manual" || s == "csv" || s == "liftoff"

@Composable
fun TrainingScreen(vm: MainViewModel, snackbar: SnackbarHostState, onAskCoach: () -> Unit) {
    val workouts by vm.allWorkouts.collectAsStateWithLifecycle()
    val routines by vm.routines.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var showLog by remember { mutableStateOf(false) }
    var editWorkout by remember { mutableStateOf<Workout?>(null) }
    var routinePrefill by remember { mutableStateOf<Routine?>(null) }
    var showNewRoutine by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    // ---- rest timer ----
    var restLeft by remember { mutableStateOf<Int?>(null) }
    var restTotal by remember { mutableStateOf(90) }
    var restRunning by remember { mutableStateOf(false) }
    LaunchedEffect(restLeft, restRunning) {
        val left = restLeft
        if (left != null && left > 0 && restRunning) {
            delay(1000)
            val next = left - 1
            restLeft = next
            if (next == 0) {
                restRunning = false
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.say("Rest done \u2014 next set")
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importWorkoutsCsv(uri)
    }
    fun importCsv() = picker.launch(
        arrayOf("text/csv", "text/comma-separated-values", "application/csv", "application/vnd.ms-excel", "text/plain", "application/octet-stream")
    )

    val parsed = remember(workouts) { workouts.associate { it.id to parseWorkout(it.description) } }
    val progress = remember(workouts) { ExerciseStats.build(workouts) }
    var openEx by remember { mutableStateOf<ExerciseHistory?>(null) }
    val thisWeek = weekStart(LocalDate.now().toString())
    val byWeek = remember(workouts) {
        workouts.groupBy { weekStart(it.date) }.toSortedMap(compareByDescending<LocalDate> { it })
    }
    val shownByWeek = remember(workouts, query) {
        val q = query.trim().lowercase()
        workouts.filter { q.isEmpty() || it.name.lowercase().contains(q) || it.description.lowercase().contains(q) || it.date.contains(q) }
            .groupBy { weekStart(it.date) }.toSortedMap(compareByDescending<LocalDate> { it })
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
            if (snackbar.showSnackbar("Deleted ${w.name}", actionLabel = "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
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
                ScreenHeader("Training", "${workouts.size} workouts logged") {
                    IconButton(onClick = { importCsv() }) { Icon(Icons.Filled.UploadFile, "Import CSV") }
                    IconButton(onClick = onAskCoach) { Icon(Icons.Filled.AutoAwesome, "Ask Trainer") }
                }
            }
            if (workouts.isNotEmpty()) item {
                OutlinedTextField(
                    query, { query = it.take(50) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Search workouts or exercises") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) }
                )
            }
            if (workouts.isEmpty() && routines.isEmpty()) item {
                EmptyState(
                    Icons.Filled.FitnessCenter, "No workouts yet",
                    "Share a LiftOff export to Health Coach, import a CSV, let your watch sync a session, or log one manually. You can also build a routine and start it with one tap.",
                    "Import CSV"
                ) { importCsv() }
            } else {
                // routines
                item {
                    AppCard("ROUTINES", Green, trailing = {
                        TextButton(onClick = { showNewRoutine = true }, contentPadding = PaddingValues(0.dp)) { Text("+ New", fontSize = 12.sp) }
                    }) {
                        if (routines.isEmpty()) {
                            Text("Save your usual sessions as a routine and start them with one tap.", color = Muted, fontSize = 13.sp)
                        }
                        routines.forEach { r ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                                    Text("${r.items.lines().count { it.isNotBlank() }} exercises", color = Muted, fontSize = 12.sp)
                                }
                                TextButton(onClick = { routinePrefill = r }) { Text("Start") }
                                IconButton(onClick = {
                                    vm.deleteRoutine(r)
                                    scope.launch {
                                        if (snackbar.showSnackbar("Deleted routine ${r.name}", actionLabel = "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
                                            vm.restoreRoutine(r)
                                    }
                                }) { Icon(Icons.Filled.Delete, "Delete routine", tint = Muted) }
                            }
                        }
                    }
                }
                // rest timer
                item {
                    AppCard("REST TIMER", Orange, trailing = {
                        if (restLeft != null) TextButton(onClick = { restLeft = null; restRunning = false }, contentPadding = PaddingValues(0.dp)) {
                            Text("Reset", fontSize = 12.sp)
                        }
                    }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                restLeft?.let { "%d:%02d".format(it / 60, it % 60) } ?: "0:00",
                                fontSize = 28.sp, fontWeight = FontWeight.Bold,
                                color = if ((restLeft ?: 1) == 0) Green else Color.Unspecified
                            )
                            if (restLeft != null && restLeft!! > 0) {
                                FilledTonalButton(onClick = { restRunning = !restRunning }) {
                                    Text(if (restRunning) "Pause" else "Resume")
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Icon(Icons.Filled.Timer, null, tint = Muted)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(60, 90, 120, 180).forEach { sec ->
                                AssistChip(
                                    onClick = {
                                        restTotal = sec; restLeft = sec; restRunning = true
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                                    label = { Text("${sec}s") }
                                )
                            }
                        }
                    }
                }
                item {
                    val cur = byWeek[thisWeek]
                    AppCard("THIS WEEK", Orange) {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            Stat("Sessions", "${cur?.size ?: 0}")
                            Stat("Time", "${minutesOf(cur)} min")
                            Stat("Volume", if (volumeOf(cur) > 0) "%,d $unit".format(volumeOf(cur)) else "\u2014")
                        }
                        HorizontalDivider()
                        SectionTitle(if (useVolume) "Weekly volume \u00B7 last 8 weeks" else "Weekly minutes \u00B7 last 8 weeks")
                        BarChart(
                            series, weeks.map { "Week of ${it.format(SHORT_FMT)}" },
                            weeks.map { it.format(DateTimeFormatter.ofPattern("d/M")) }, Orange,
                            { if (useVolume) "%,d $unit".format(it.roundToInt()) else "${it.roundToInt()} min" }
                        )
                    }
                }
                item { ExerciseCard(progress, unit) { openEx = it } }
                if (shownByWeek.isEmpty()) item {
                    Text("No workouts match your search.", color = Muted, fontSize = 13.sp)
                }
                shownByWeek.forEach { (ws, list) ->
                    item(key = "week_$ws") {
                        val label = when (ws) {
                            thisWeek -> "This week"
                            thisWeek.minusWeeks(1) -> "Last week"
                            else -> "${ws.format(SHORT_FMT)} \u2013 ${ws.plusDays(6).format(SHORT_FMT)}"
                        }
                        val vol = volumeOf(list)
                        Column(Modifier.padding(top = 4.dp)) {
                            Text(label, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${list.size} session${if (list.size == 1) "" else "s"} \u00B7 ${minutesOf(list)} min" +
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
            text = { Text("Log workout") }, icon = { Icon(Icons.Filled.Add, null) },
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
    if (showNewRoutine) RoutineDialog(onDismiss = { showNewRoutine = false }) { name, items -> vm.saveRoutine(name, items) }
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
            Stat("Duration", if (w.durationMin > 0) "${w.durationMin} min" else "\u2014")
            if (p.volume > 0) Stat("Volume", "%,d ${p.unit}".format(p.volume))
            if (p.exercises.isNotEmpty()) Stat("Exercises", "${p.exercises.size}")
            if (w.kcal > 0) Stat("Energy", "${w.kcal.roundToInt()} kcal")
        }
        if (prs.isNotEmpty()) Text("\uD83C\uDFC6 PR: ${prs.joinToString(", ")}", color = Orange, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
                if (p.exercises.isEmpty() && p.notes.isBlank()) Text("No exercise details for this workout", color = Muted, fontSize = 13.sp)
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
                        Text("Edit", color = Blue)
                    }
                    if (onDelete != null) TextButton(onClick = onDelete, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Filled.Delete, null, Modifier.size(18.dp), tint = Warn)
                        Spacer(Modifier.width(6.dp))
                        Text("Delete", color = Warn)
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
        title = { Text(if (initial != null) "Edit workout" else "Log workout") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (initial == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = daysAgo == 0, onClick = { daysAgo = 0 }, label = { Text("Today") })
                        FilterChip(selected = daysAgo == 1, onClick = { daysAgo = 1 }, label = { Text("Yesterday") })
                        FilterChip(selected = daysAgo == 2, onClick = { daysAgo = 2 }, label = { Text("2 days ago") })
                    }
                } else {
                    Text("Date: ${LocalDate.parse(initial.date).format(DAY_FMT)} \u00B7 ${sourceLabel(initial.source)}", color = Muted, fontSize = 12.sp)
                }
                OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Name (e.g. Push day)") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumField("Minutes", minutes, Modifier.weight(1f)) { minutes = it }
                    NumField("Calories", kcal, Modifier.weight(1f)) { kcal = it }
                    NumField("RPE (opt.)", rpe, Modifier.weight(1f)) { rpe = it }
                }
                OutlinedTextField(
                    notes, { notes = it.take(1000) }, Modifier.fillMaxWidth(), minLines = 3,
                    label = { Text("Exercises, one per line (optional)") },
                    placeholder = { Text("Bench Press: 80x8, 80x8, 82.5x6") }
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
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun RoutineDialog(onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var items by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New routine") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Routine name (e.g. Push day)") }, singleLine = true)
                OutlinedTextField(
                    items, { items = it.take(1000) }, Modifier.fillMaxWidth(), minLines = 5,
                    label = { Text("Exercises, one per line") },
                    placeholder = { Text("Bench Press: 80x8, 80x8, 80x8\nIncline DB Press: 30x10, 30x10") }
                )
                Text("Starting a routine opens the workout form with these exercises filled in.", color = Muted, fontSize = 11.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && items.isNotBlank(), onClick = { onSave(name.trim(), items); onDismiss() }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
