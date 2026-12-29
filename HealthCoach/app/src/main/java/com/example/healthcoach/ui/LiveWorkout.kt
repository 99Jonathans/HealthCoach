package com.example.healthcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.logWorkout
import com.example.healthcoach.data.DEFAULT_PLATES_KG
import com.example.healthcoach.data.EXERCISE_LIBRARY
import com.example.healthcoach.data.ExerciseGoal
import com.example.healthcoach.data.ExerciseGoals
import com.example.healthcoach.data.ExerciseHistory
import com.example.healthcoach.data.ExerciseStats
import com.example.healthcoach.data.LiveExercise
import com.example.healthcoach.data.LiveSet
import com.example.healthcoach.data.LiveWorkoutSnapshot
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.decodeLiveSnapshot
import com.example.healthcoach.data.encodeLiveSnapshot
import com.example.healthcoach.data.formatSet
import com.example.healthcoach.data.formatWeight
import com.example.healthcoach.data.liveDescription
import com.example.healthcoach.data.liveSetCount
import com.example.healthcoach.data.liveToExercises
import com.example.healthcoach.data.liveVolume
import com.example.healthcoach.data.liveWorkoutMinutes
import com.example.healthcoach.data.parseRpe
import com.example.healthcoach.data.platesPerSide
import com.example.healthcoach.data.routineToLiveExercises
import com.example.healthcoach.data.warmupSets
import com.example.healthcoach.notify.RestTimer
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private const val LB_PER_KG = 2.20462262
private const val KG_PER_LB = 0.45359237

/** Editable set text fields; converted to [LiveSet] on the fly. Weights are in the shown unit. */
private data class SetInput(
    val weight: String, val reps: String, val done: Boolean = false,
    val rpe: String = "", val warmup: Boolean = false
) {
    fun toLiveSet(unit: String): LiveSet {
        val raw = weight.trim().replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, if (unit == "lb") 1100.0 else 500.0) ?: 0.0
        val kg = if (unit == "lb") raw * KG_PER_LB else raw
        return LiveSet(
            weightKg = kg.coerceIn(0.0, 500.0),
            reps = reps.toIntOrNull()?.coerceIn(0, 1000) ?: 0,
            done = done,
            rpe = parseRpe(rpe),
            warmup = warmup
        )
    }
    val filled: Boolean get() = (reps.toIntOrNull() ?: 0) > 0
}

private data class ExerciseInput(val name: String, val sets: List<SetInput>) {
    fun toLiveExercise(unit: String): LiveExercise = LiveExercise(name.trim(), sets.map { it.toLiveSet(unit) })
    val hasSet: Boolean get() = name.isNotBlank() && sets.any { it.filled }
}

private fun fmtElapsed(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)

/** Weight text for the chosen display unit from a stored kg value. */
private fun weightText(kg: Double, unit: String): String =
    if (unit == "lb") formatWeight((kg * LB_PER_KG * 10).roundToInt() / 10.0) else formatWeight(kg)

private fun convertWeightText(text: String, from: String, to: String): String {
    if (from == to) return text
    val raw = text.trim().replace(',', '.').toDoubleOrNull() ?: return text
    if (raw <= 0.0) return text
    val kg = if (from == "lb") raw * KG_PER_LB else raw
    val out = if (to == "lb") kg * LB_PER_KG else kg
    return formatWeight((out * 10).roundToInt() / 10.0)
}

/** Parses a plate list like "25 20 15 10 5 2.5 1.25" (spaces or semicolons; decimal comma allowed per value). */
private fun parsePlates(text: String): List<Double> =
    text.split(Regex("[;\\s]+")).mapNotNull { it.trim().replace(',', '.').toDoubleOrNull()?.takeIf { v -> v > 0.0 && v <= 500.0 } }
        .distinct().sortedDescending()

/** Weight input text is not blank and not a valid number within the display-unit limit. */
private fun liveWeightInvalid(text: String, unit: String): Boolean {
    val t = text.trim().replace(',', '.')
    if (t.isEmpty()) return false
    val v = t.toDoubleOrNull() ?: return true
    return v < 0.0 || v > (if (unit == "lb") 1100.0 else 500.0)
}

private fun liveRepsInvalid(text: String): Boolean {
    val t = text.trim()
    if (t.isEmpty()) return false
    val v = t.toIntOrNull() ?: return true
    return v !in 0..1000
}

@Composable
private fun libraryGroupLabel(key: String): String = stringResource(
    when (key) {
        "chest" -> R.string.live_group_chest
        "back" -> R.string.live_group_back
        "legs" -> R.string.live_group_legs
        "shoulders" -> R.string.live_group_shoulders
        "arms" -> R.string.live_group_arms
        "core" -> R.string.live_group_core
        else -> R.string.live_group_cardio
    }
)

/**
 * Live workout: add exercises, enter weight x reps per set, mark sets as done (starts the rest timer),
 * see elapsed time, volume and set count, then save as a normal manual workout.
 * [prefillItems] are routine lines ("Bench Press: 80x8, 80x8\n...") used to start a routine live.
 * An unfinished active session is saved continuously and restored when the dialog is opened again.
 */
@Composable
fun LiveWorkoutDialog(
    vm: MainViewModel, onDismiss: () -> Unit,
    prefillName: String = "", prefillItems: String = "", knownExercises: List<String> = emptyList(),
    progress: List<ExerciseHistory> = emptyList(), goals: Map<String, ExerciseGoal> = emptyMap(), onRest: (Int) -> Unit
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val prefs = remember { ctx.getSharedPreferences("live_workout", android.content.Context.MODE_PRIVATE) }
    val saved = remember { decodeLiveSnapshot(prefs.getString("state", null))?.takeIf { it.exercises.isNotEmpty() } }
    // A saved session must not silently replace a freshly started workout (routine or empty start).
    val hasConflict = saved != null && saved.hasContent && (prefillName.isBlank() || saved.name.trim() != prefillName.trim())
    var showConflict by remember { mutableStateOf(hasConflict) }
    var unit by remember { mutableStateOf(saved?.unit ?: prefs.getString("unit", "kg").takeIf { it == "kg" || it == "lb" } ?: "kg") }
    val exercises = remember {
        mutableStateListOf<ExerciseInput>().also { list ->
            if (saved != null) {
                saved.exercises.forEach { e ->
                    val sets = e.sets.map { st ->
                        SetInput(
                            weightText(st.weightKg, saved.unit),
                            if (st.reps > 0) st.reps.toString() else "", st.done,
                            st.rpe?.let { formatWeight(it) } ?: "", st.warmup
                        )
                    }
                    list.add(ExerciseInput(e.name, sets.ifEmpty { listOf(SetInput("", "")) }))
                }
            } else if (prefillItems.isNotBlank()) {
                routineToLiveExercises(prefillItems).forEach { e ->
                    val sets = e.sets.map { st ->
                        SetInput(weightText(st.weightKg, unit), if (st.reps > 0) st.reps.toString() else "")
                    }
                    list.add(ExerciseInput(e.name, sets.ifEmpty { listOf(SetInput("", "")) }))
                }
            }
        }
    }
    var restored by remember { mutableStateOf(saved != null) }
    val defaultName = stringResource(R.string.live_default_name)
    var name by remember { mutableStateOf(saved?.name?.takeIf { it.isNotBlank() } ?: prefillName.ifBlank { defaultName }) }
    var kcal by remember { mutableStateOf(saved?.kcal ?: "") }
    var newName by remember { mutableStateOf("") }
    var restSec by remember {
        mutableStateOf(saved?.restSec ?: prefs.getInt("rest", 90).takeIf { it in listOf(60, 90, 120, 180) } ?: 90)
    }
    var libGroup by remember { mutableStateOf(0) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmDrop by remember { mutableStateOf(false) }
    var plateTarget by rememberSaveable { mutableStateOf("") }
    val plateTokens = remember { Tokens(ctx) }
    var plateBarText by rememberSaveable {
        mutableStateOf(plateTokens.str("plate_bar_kg")?.toDoubleOrNull()?.takeIf { it in 1.0..100.0 }?.let { formatWeight(it) } ?: "20")
    }
    var platePlatesText by rememberSaveable {
        mutableStateOf(
            plateTokens.str("plate_plates_kg")?.takeIf { it.isNotBlank() }
                ?: DEFAULT_PLATES_KG.joinToString(" ") { formatWeight(it) }
        )
    }
    // A saved session from an earlier day starts its timer fresh today instead of counting overnight hours.
    val dayStartMs = remember { LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }
    var startMs by remember { mutableStateOf(saved?.startMs?.takeIf { it > 0L && it >= dayStartMs } ?: System.currentTimeMillis()) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        RestTimer.restore(ctx)
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    val rest by RestTimer.state.collectAsStateWithLifecycle()
    val elapsedSec = ((now - startMs) / 1000).toInt().coerceIn(0, 24 * 3600)

    fun updateExercise(idx: Int, f: (ExerciseInput) -> ExerciseInput) {
        if (idx in exercises.indices) exercises[idx] = f(exercises[idx])
    }
    fun updateSet(ei: Int, si: Int, f: (SetInput) -> SetInput) =
        updateExercise(ei) { e -> e.copy(sets = e.sets.mapIndexed { i, s -> if (i == si) f(s) else s }) }
    fun addExercise(n: String) {
        val clean = n.trim().take(60)
        if (clean.isEmpty()) return
        exercises.add(ExerciseInput(clean, listOf(SetInput("", ""))))
        newName = ""
    }
    fun changeUnit(next: String) {
        if (next == unit) return
        for (ei in exercises.indices) {
            updateExercise(ei) { e ->
                e.copy(sets = e.sets.map { it.copy(weight = convertWeightText(it.weight, unit, next)) })
            }
        }
        unit = next
        prefs.edit().putString("unit", next).apply()
    }
    val live = exercises.map { it.toLiveExercise(unit) }
    val hasContent = live.any { it.name.isNotBlank() && it.sets.any { s -> s.reps > 0 } }
    // In an exercise with at least one ticked set, filled but unticked sets would be dropped on save.
    val wouldDrop = live.sumOf { e ->
        if (e.sets.any { it.done && it.reps > 0 }) e.sets.count { it.reps > 0 && !it.done } else 0
    }

    fun clearSaved() {
        prefs.edit().remove("state").putInt("rest", restSec).putString("unit", unit).apply()
    }
    fun finish() {
        val minutes = liveWorkoutMinutes(startMs, System.currentTimeMillis())
        val finalName = name.trim().ifBlank { ctx.getString(R.string.live_default_name) }
        clearSaved()
        RestTimer.reset(ctx)
        vm.logWorkout(finalName, minutes, kcal.toIntOrNull() ?: 0, liveDescription(live), 0, exercises = liveToExercises(live))
        onDismiss()
    }

    // Remember the user's bar and plate set in Tokens (included in backups).
    LaunchedEffect(plateBarText, platePlatesText) {
        val bar = plateBarText.trim().replace(',', '.').toDoubleOrNull()
        if (bar != null && bar in 0.0..500.0) plateTokens.put("plate_bar_kg", bar.toString())
        val plates = parsePlates(platePlatesText)
        if (plates.isNotEmpty()) plateTokens.put("plate_plates_kg", plates.joinToString(" "))
    }

    // Persist the active session on every change so rotation or a process kill never loses it.
    val snapshotKey = Triple(exercises.toList(), Triple(name, kcal, restSec), unit)
    LaunchedEffect(snapshotKey) {
        prefs.edit()
            .putString("state", encodeLiveSnapshot(LiveWorkoutSnapshot(name, kcal, restSec, startMs, live, unit)))
            .putInt("rest", restSec)
            .putString("unit", unit)
            .apply()
    }

    fun requestClose() {
        if (hasContent) confirmDiscard = true else { clearSaved(); RestTimer.reset(ctx); onDismiss() }
    }

    Dialog(
        onDismissRequest = { requestClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = Bg) {
            Column(
                Modifier.fillMaxSize().background(AppGradient)
                    .statusBarsPadding().navigationBarsPadding().imePadding()
                    .verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ScreenHeader(stringResource(R.string.live_title), stringResource(R.string.live_elapsed, fmtElapsed(elapsedSec))) {
                    IconButton(onClick = { requestClose() }) {
                        Icon(Icons.Filled.Close, stringResource(R.string.live_close), tint = Muted)
                    }
                }

                val sets = liveSetCount(live)
                val volume = liveVolume(live)
                val volumeShown = if (unit == "lb") (volume * LB_PER_KG).roundToInt() else volume
                AppCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Stat(stringResource(R.string.live_stat_sets), "$sets")
                        Stat(stringResource(R.string.live_stat_volume), if (volume > 0) "%,d $unit".format(volumeShown) else "\u2014")
                        Stat(stringResource(R.string.live_stat_time), fmtElapsed(elapsedSec))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.live_rest), color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        listOf(60, 90, 120, 180).forEach { sec ->
                            FilterChip(
                                selected = restSec == sec,
                                onClick = { restSec = sec; prefs.edit().putInt("rest", sec).apply() },
                                label = { Text("${sec}s", fontSize = 11.sp) }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.t2_live_unit), color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        FilterChip(selected = unit == "kg", onClick = { changeUnit("kg") }, label = { Text("kg", fontSize = 11.sp) })
                        FilterChip(selected = unit == "lb", onClick = { changeUnit("lb") }, label = { Text("lb", fontSize = 11.sp) })
                    }
                }

                // Rest countdown directly inside the live dialog (the notification alone is easy to miss).
                val r = rest
                if (r != null && r.remainingSec > 0) {
                    AppCard(stringResource(R.string.t2_live_rest_running), Orange) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                fmtElapsed(r.remainingSec), fontSize = 26.sp, fontWeight = FontWeight.Bold,
                                color = if (r.running) Orange else Muted
                            )
                            if (r.running) {
                                FilledTonalButton(onClick = { RestTimer.pause(ctx) }) { Text(stringResource(R.string.train_pause), fontSize = 12.sp) }
                            } else {
                                FilledTonalButton(onClick = { RestTimer.resume(ctx) }) { Text(stringResource(R.string.train_resume), fontSize = 12.sp) }
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { RestTimer.reset(ctx) }) { Text(stringResource(R.string.train_reset), fontSize = 12.sp) }
                        }
                    }
                }

                if (restored && hasContent) {
                    Text(stringResource(R.string.live_restored), color = Muted, fontSize = 11.sp)
                }
                if (exercises.isEmpty()) {
                    Text(stringResource(R.string.live_empty_hint), color = Muted, fontSize = 13.sp)
                }

                exercises.forEachIndexed { ei, ex ->
                    AppCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(
                                ex.name, { v -> updateExercise(ei) { it.copy(name = v.take(60)) } },
                                Modifier.weight(1f), singleLine = true,
                                label = { Text(stringResource(R.string.live_exercise), maxLines = 1) }
                            )
                            IconButton(onClick = { exercises.removeAt(ei) }) {
                                Icon(Icons.Filled.Delete, stringResource(R.string.live_remove), tint = Muted)
                            }
                        }
                        val hint = progress.firstOrNull { it.name.equals(ex.name.trim(), ignoreCase = true) }
                        if (hint != null) {
                            val dateText = runCatching {
                                LocalDate.parse(hint.last.date).format(DateTimeFormatter.ofPattern("d MMM"))
                            }.getOrDefault(hint.last.date)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    stringResource(R.string.live_last_time, hint.last.text(ctx), dateText),
                                    color = Muted, fontSize = 11.sp, modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        updateExercise(ei) {
                                            it.copy(sets = hint.last.sets.map { st ->
                                                // RPE and warm-up marks stay attached; a warm-up set never turns into a hard set.
                                                SetInput(
                                                    weightText(st.weight, unit), st.reps.toString(),
                                                    rpe = st.rpe?.let { r -> formatWeight(r) } ?: "", warmup = st.warmup
                                                )
                                            })
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp)
                                ) { Text(stringResource(R.string.live_use_last), fontSize = 11.sp) }
                            }
                            Text(ExerciseStats.suggest(ctx, hint, unit), color = Green, fontSize = 11.sp)
                        }
                        goals[ExerciseGoals.keyOf(ex.name)]?.let { g ->
                            Text(
                                stringResource(R.string.tp_goal_live, ExerciseGoals.summary(g, unit)),
                                color = Blue, fontSize = 11.sp, fontWeight = FontWeight.Medium
                            )
                        }
                        ex.sets.forEachIndexed { si, s ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    Modifier.fillMaxWidth().background(
                                        if (s.done) Green.copy(alpha = 0.09f) else Color.Transparent,
                                        MaterialTheme.shapes.small
                                    ).padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    OutlinedTextField(
                                        s.weight,
                                        { v ->
                                            updateSet(ei, si) {
                                                it.copy(weight = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6))
                                            }
                                        },
                                        Modifier.weight(1f), singleLine = true,
                                        label = { Text(unit, fontSize = 11.sp, maxLines = 1) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        isError = liveWeightInvalid(s.weight, unit)
                                    )
                                    Text("\u00D7", color = Muted, fontSize = 13.sp)
                                    OutlinedTextField(
                                        s.reps,
                                        { v -> updateSet(ei, si) { it.copy(reps = v.filter(Char::isDigit).take(4)) } },
                                        Modifier.weight(1f), singleLine = true,
                                        label = { Text(stringResource(R.string.live_reps), fontSize = 11.sp, maxLines = 1) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        isError = liveRepsInvalid(s.reps)
                                    )
                                    if (ex.sets.size > 1) {
                                        IconButton(
                                            onClick = { updateExercise(ei) { it.copy(sets = it.sets.filterIndexed { i, _ -> i != si }) } },
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(Icons.Filled.Close, stringResource(R.string.live_remove_set), tint = Muted, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            val nextDone = !s.done
                                            updateSet(ei, si) { it.copy(done = nextDone) }
                                            if (nextDone) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                if (s.filled) onRest(restSec)
                                            } else {
                                                // Un-ticking a done set cancels the rest timer it started.
                                                RestTimer.reset(ctx)
                                            }
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            if (s.done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                                            stringResource(R.string.live_done),
                                            tint = if (s.done) Green else Muted,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedTextField(
                                        s.rpe,
                                        { v -> updateSet(ei, si) { it.copy(rpe = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(4)) } },
                                        Modifier.width(92.dp), singleLine = true,
                                        label = { Text(stringResource(R.string.t2_set_rpe), fontSize = 10.sp, maxLines = 1) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        isError = s.rpe.isNotBlank() && parseRpe(s.rpe) == null
                                    )
                                    FilterChip(
                                        selected = s.warmup,
                                        onClick = { updateSet(ei, si) { it.copy(warmup = !it.warmup) } },
                                        label = { Text(stringResource(R.string.t2_set_warmup), fontSize = 11.sp) }
                                    )
                                    Spacer(Modifier.weight(1f))
                                    IconButton(
                                        onClick = {
                                            updateExercise(ei) { e ->
                                                val next = e.sets.toMutableList()
                                                next.add(si + 1, s.copy(done = false))
                                                e.copy(sets = next)
                                            }
                                        },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, stringResource(R.string.r2_duplicate_set), tint = Muted, modifier = Modifier.size(17.dp))
                                    }
                                }
                                // Validation messages stay visible instead of silently dropping the value.
                                val errors = buildList {
                                    if (s.rpe.isNotBlank() && parseRpe(s.rpe) == null) add(stringResource(R.string.r2_rpe_invalid))
                                    if (liveWeightInvalid(s.weight, unit)) add(stringResource(R.string.r2_weight_invalid))
                                    if (liveRepsInvalid(s.reps)) add(stringResource(R.string.r2_reps_invalid))
                                }
                                if (errors.isNotEmpty()) Text(errors.joinToString(" \u00B7 "), color = Warn, fontSize = 10.sp)
                                // Previous performance for this set position (Hevy/Strong style), with RPE/warm-up marks.
                                hint?.last?.sets?.getOrNull(si)?.let { prev ->
                                    Text(
                                        stringResource(R.string.r2_live_last_set, formatSet(prev)),
                                        color = Muted, fontSize = 10.sp
                                    )
                                }
                            }
                        }
                        // Warm-up ramp from the heaviest typed working set (40% x 8, 60% x 5, 80% x 3).
                        run {
                            val topWorking = ex.sets.map { it.toLiveSet(unit) }
                                .filter { !it.warmup && it.reps > 0 }.maxOfOrNull { it.weightKg } ?: 0.0
                            if (topWorking > 20.0 && ex.sets.none { it.warmup }) {
                                TextButton(
                                    onClick = {
                                        val warmups = warmupSets(topWorking, unit)
                                        if (warmups.isNotEmpty()) {
                                            val newSets = warmups.map { w ->
                                                SetInput(weightText(w.weightKg, unit), w.reps.toString(), warmup = true)
                                            } + ex.sets
                                            updateExercise(ei) { it.copy(sets = newSets) }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 4.dp)
                                ) { Text(stringResource(R.string.tp_warmup_add), fontSize = 12.sp) }
                            }
                        }
                        TextButton(
                            onClick = { updateExercise(ei) { it.copy(sets = it.sets + SetInput("", "")) } },
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            Icon(Icons.Filled.Add, stringResource(R.string.live_add_set), Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.live_add_set), fontSize = 13.sp)
                        }
                    }
                }

                // Plate calculator with the user's own bar and plates, shown in the selected unit.
                AppCard(stringResource(R.string.r2_plate_title), Purple) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            plateTarget,
                            { v -> plateTarget = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) },
                            Modifier.weight(1f), singleLine = true,
                            label = { Text(stringResource(R.string.r2_plate_target, "kg"), maxLines = 1, fontSize = 12.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            plateBarText,
                            { v -> plateBarText = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(5) },
                            Modifier.weight(0.7f), singleLine = true,
                            label = { Text(stringResource(R.string.r2_plate_bar, "kg"), maxLines = 1, fontSize = 11.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                        OutlinedTextField(
                            platePlatesText,
                            { v -> platePlatesText = v.filter { c -> c.isDigit() || c == '.' || c == ',' || c == ' ' || c == ';' }.take(60) },
                            Modifier.weight(1.3f), singleLine = true,
                            label = { Text(stringResource(R.string.r2_plate_plates, "kg"), maxLines = 1, fontSize = 11.sp) }
                        )
                    }
                    val target = plateTarget.trim().replace(',', '.').toDoubleOrNull()
                    if (target != null && target > 0.0) {
                        val barKg = (plateBarText.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 1.0..500.0 } ?: 20.0)
                        val plateList = parsePlates(platePlatesText).ifEmpty { DEFAULT_PLATES_KG }
                        val (plates, left) = platesPerSide(target, barKg, plateList)
                        val text = when {
                            target <= barKg -> stringResource(R.string.r2_plate_bar_only, formatWeight(barKg), "kg")
                            plates.isEmpty() -> stringResource(R.string.t2_plate_none)
                            else -> {
                                val list = plates.joinToString(" + ") { formatWeight(it) }
                                if (left > 0.01) stringResource(R.string.r2_plate_result_left, list, "kg", formatWeight((left * 100).roundToInt() / 100.0))
                                else stringResource(R.string.r2_plate_result, list, "kg")
                            }
                        }
                        Text(text, color = Muted, fontSize = 12.sp)
                    }
                    Text(stringResource(R.string.r2_plate_note), color = Muted, fontSize = 10.5.sp)
                }

                AppCard(stringResource(R.string.live_add_exercise), Purple) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            newName, { newName = it.take(60) }, Modifier.weight(1f), singleLine = true,
                            label = { Text(stringResource(R.string.live_exercise), maxLines = 1) }
                        )
                        Button(onClick = { addExercise(newName) }, enabled = newName.isNotBlank()) {
                            Text(stringResource(R.string.live_add))
                        }
                    }
                    val suggestions = remember(newName, knownExercises) {
                        knownExercises.filter { newName.isBlank() || it.contains(newName.trim(), ignoreCase = true) }.take(10)
                    }
                    if (suggestions.isNotEmpty()) {
                        Text(stringResource(R.string.live_suggestions), color = Muted, fontSize = 11.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            suggestions.forEach { n ->
                                AssistChip(onClick = { addExercise(n) }, label = { Text(n, fontSize = 12.sp) })
                            }
                        }
                    }
                    // Built-in exercise library: muscle group chips plus exercises of the chosen group.
                    Text(stringResource(R.string.live_library), color = Muted, fontSize = 11.sp)
                    val q = newName.trim()
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EXERCISE_LIBRARY.forEachIndexed { idx, g ->
                            FilterChip(
                                selected = q.isEmpty() && libGroup == idx,
                                onClick = { libGroup = idx },
                                label = { Text(libraryGroupLabel(g.key), fontSize = 12.sp) }
                            )
                        }
                    }
                    val libraryList = if (q.isNotEmpty()) EXERCISE_LIBRARY.flatMap { it.exercises }.filter { it.contains(q, ignoreCase = true) }.take(12)
                    else EXERCISE_LIBRARY.getOrNull(libGroup)?.exercises.orEmpty()
                    if (libraryList.isNotEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            libraryList.forEach { n ->
                                AssistChip(onClick = { addExercise(n) }, label = { Text(n, fontSize = 12.sp) })
                            }
                        }
                    }
                }

                OutlinedTextField(
                    name, { name = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.live_name)) }
                )
                NumField(stringResource(R.string.live_kcal), kcal, Modifier.fillMaxWidth()) { kcal = it }

                if (!hasContent) Text(stringResource(R.string.live_need_exercise), color = Warn, fontSize = 12.sp)

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { requestClose() }, Modifier.weight(1f)) {
                        Text(stringResource(R.string.live_discard), maxLines = 1, fontSize = 13.sp)
                    }
                    Button(
                        enabled = hasContent,
                        onClick = {
                            if (wouldDrop > 0) confirmDrop = true else finish()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.live_finish), fontWeight = FontWeight.SemiBold, maxLines = 1, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (showConflict) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text(stringResource(R.string.t2_live_conflict_title)) },
            text = { Text(stringResource(R.string.t2_live_conflict_note, saved?.name.orEmpty(), prefillName)) },
            confirmButton = {
                TextButton(onClick = {
                    // Continue the saved session.
                    showConflict = false
                }) { Text(stringResource(R.string.t2_live_conflict_continue)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    // Start the chosen routine fresh: replace the saved exercises in place.
                    exercises.clear()
                    routineToLiveExercises(prefillItems).forEach { e ->
                        val sets = e.sets.map { st -> SetInput(weightText(st.weightKg, unit), st.reps.toString()) }
                        exercises.add(ExerciseInput(e.name, sets.ifEmpty { listOf(SetInput("", "")) }))
                    }
                    name = prefillName.ifBlank { defaultName }
                    kcal = ""
                    startMs = System.currentTimeMillis()
                    restored = false
                    showConflict = false
                }) { Text(stringResource(R.string.t2_live_conflict_new)) }
            }
        )
    }

    if (confirmDrop) {
        AlertDialog(
            onDismissRequest = { confirmDrop = false },
            title = { Text(stringResource(R.string.t2_live_unchecked_title)) },
            text = { Text(stringResource(R.string.t2_live_unchecked_note, wouldDrop)) },
            confirmButton = {
                TextButton(onClick = { confirmDrop = false; finish() }) { Text(stringResource(R.string.t2_live_unchecked_save)) }
            },
            dismissButton = { TextButton(onClick = { confirmDrop = false }) { Text(stringResource(R.string.t2_live_unchecked_back)) } }
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.live_discard_title)) },
            text = { Text(stringResource(R.string.live_discard_note)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false; clearSaved(); RestTimer.reset(ctx); onDismiss()
                }) { Text(stringResource(R.string.live_discard_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}
