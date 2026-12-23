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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.logWorkout
import com.example.healthcoach.data.EXERCISE_LIBRARY
import com.example.healthcoach.data.ExerciseHistory
import com.example.healthcoach.data.ExerciseStats
import com.example.healthcoach.data.LiveExercise
import com.example.healthcoach.data.LiveSet
import com.example.healthcoach.data.LiveWorkoutSnapshot
import com.example.healthcoach.data.decodeLiveSnapshot
import com.example.healthcoach.data.encodeLiveSnapshot
import com.example.healthcoach.data.formatWeight
import com.example.healthcoach.data.liveDescription
import com.example.healthcoach.data.liveSetCount
import com.example.healthcoach.data.liveToExercises
import com.example.healthcoach.data.liveVolume
import com.example.healthcoach.data.routineToLiveExercises
import com.example.healthcoach.notify.RestTimer
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.ceil

/** Editable set text fields; converted to [LiveSet] on the fly. */
private data class SetInput(val weight: String, val reps: String, val done: Boolean = false) {
    fun toLiveSet(): LiveSet = LiveSet(
        weightKg = weight.trim().replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 500.0) ?: 0.0,
        reps = reps.toIntOrNull()?.coerceIn(0, 1000) ?: 0,
        done = done
    )
    val filled: Boolean get() = (reps.toIntOrNull() ?: 0) > 0
}

private data class ExerciseInput(val name: String, val sets: List<SetInput>) {
    fun toLiveExercise(): LiveExercise = LiveExercise(name.trim(), sets.map { it.toLiveSet() })
    val hasSet: Boolean get() = name.isNotBlank() && sets.any { it.filled }
}

private fun fmtElapsed(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)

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
    progress: List<ExerciseHistory> = emptyList(), onRest: (Int) -> Unit
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val prefs = remember { ctx.getSharedPreferences("live_workout", android.content.Context.MODE_PRIVATE) }
    val saved = remember { decodeLiveSnapshot(prefs.getString("state", null))?.takeIf { it.exercises.isNotEmpty() } }
    val exercises = remember {
        mutableStateListOf<ExerciseInput>().also { list ->
            if (saved != null) {
                saved.exercises.forEach { e ->
                    val sets = e.sets.map { st ->
                        SetInput(formatWeight(st.weightKg), if (st.reps > 0) st.reps.toString() else "", st.done)
                    }
                    list.add(ExerciseInput(e.name, sets.ifEmpty { listOf(SetInput("", "")) }))
                }
            } else if (prefillItems.isNotBlank()) {
                routineToLiveExercises(prefillItems).forEach { e ->
                    val sets = e.sets.map { st ->
                        SetInput(formatWeight(st.weightKg), if (st.reps > 0) st.reps.toString() else "")
                    }
                    list.add(ExerciseInput(e.name, sets.ifEmpty { listOf(SetInput("", "")) }))
                }
            }
        }
    }
    val restored = saved != null
    val defaultName = stringResource(R.string.live_default_name)
    var name by remember { mutableStateOf(saved?.name?.takeIf { it.isNotBlank() } ?: prefillName.ifBlank { defaultName }) }
    var kcal by remember { mutableStateOf(saved?.kcal ?: "") }
    var newName by remember { mutableStateOf("") }
    var restSec by remember {
        mutableStateOf(saved?.restSec ?: prefs.getInt("rest", 90).takeIf { it in listOf(60, 90, 120, 180) } ?: 90)
    }
    var libGroup by remember { mutableStateOf(0) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val startMs = remember { saved?.startMs?.takeIf { it > 0 } ?: System.currentTimeMillis() }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    val elapsedSec = ((now - startMs) / 1000).toInt().coerceAtLeast(0)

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
    val live = exercises.map { it.toLiveExercise() }
    val hasContent = live.any { it.name.isNotBlank() && it.sets.any { s -> s.reps > 0 } }

    fun clearSaved() {
        prefs.edit().remove("state").putInt("rest", restSec).apply()
    }

    // Persist the active session on every change so rotation or a process kill never loses it.
    val snapshotKey = exercises.toList() to Triple(name, kcal, restSec)
    LaunchedEffect(snapshotKey) {
        prefs.edit()
            .putString("state", encodeLiveSnapshot(LiveWorkoutSnapshot(name, kcal, restSec, startMs, live)))
            .putInt("rest", restSec)
            .apply()
    }

    fun requestClose() {
        if (hasContent) confirmDiscard = true else { clearSaved(); onDismiss() }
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
                AppCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Stat(stringResource(R.string.live_stat_sets), "$sets")
                        Stat(stringResource(R.string.live_stat_volume), if (volume > 0) "%,d kg".format(volume) else "\u2014")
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
                                                SetInput(formatWeight(st.weight), st.reps.toString())
                                            })
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp)
                                ) { Text(stringResource(R.string.live_use_last), fontSize = 11.sp) }
                            }
                            Text(ExerciseStats.suggest(ctx, hint), color = Green, fontSize = 11.sp)
                        }
                        ex.sets.forEachIndexed { si, s ->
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
                                    label = { Text(stringResource(R.string.live_weight_kg), fontSize = 11.sp, maxLines = 1) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                )
                                Text("\u00D7", color = Muted, fontSize = 13.sp)
                                OutlinedTextField(
                                    s.reps,
                                    { v -> updateSet(ei, si) { it.copy(reps = v.filter(Char::isDigit).take(4)) } },
                                    Modifier.weight(1f), singleLine = true,
                                    label = { Text(stringResource(R.string.live_reps), fontSize = 11.sp, maxLines = 1) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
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
                            val minutes = ceil((System.currentTimeMillis() - startMs) / 60_000.0).toInt().coerceAtLeast(1)
                            val finalName = name.trim().ifBlank { ctx.getString(R.string.live_default_name) }
                            clearSaved()
                            RestTimer.reset(ctx)
                            vm.logWorkout(finalName, minutes, kcal.toIntOrNull() ?: 0, liveDescription(live), 0, exercises = liveToExercises(live))
                            onDismiss()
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

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.live_discard_title)) },
            text = { Text(stringResource(R.string.live_discard_note)) },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; clearSaved(); onDismiss() }) { Text(stringResource(R.string.live_discard_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}
