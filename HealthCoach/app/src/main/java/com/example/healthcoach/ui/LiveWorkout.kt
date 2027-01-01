package com.example.healthcoach.ui

import java.util.Locale

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.logWorkout
import com.example.healthcoach.data.DEFAULT_REST_SEC
import com.example.healthcoach.data.EXERCISE_LIBRARY
import com.example.healthcoach.data.ExerciseGoal
import com.example.healthcoach.data.ExerciseGoals
import com.example.healthcoach.data.ExerciseHistory
import com.example.healthcoach.data.ExerciseNotes
import com.example.healthcoach.data.ExerciseStats
import com.example.healthcoach.data.LiveExercise
import com.example.healthcoach.data.LiveSessionSummary
import com.example.healthcoach.data.LiveSet
import com.example.healthcoach.data.LiveWorkoutSnapshot
import com.example.healthcoach.data.REST_TIMER_PRESETS
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.applySupersets
import com.example.healthcoach.data.decodeLiveSnapshot
import com.example.healthcoach.data.dropWeightKg
import com.example.healthcoach.data.encodeLiveSnapshot
import com.example.healthcoach.data.formatWeight
import com.example.healthcoach.data.linkSupersets
import com.example.healthcoach.data.liveDescription
import com.example.healthcoach.data.liveSessionPrs
import com.example.healthcoach.data.liveSessionSummary
import com.example.healthcoach.data.liveSetCount
import com.example.healthcoach.data.liveSetsToUse
import com.example.healthcoach.data.liveToExercises
import com.example.healthcoach.data.liveVolume
import com.example.healthcoach.data.normalizeSupersets
import com.example.healthcoach.data.parseRpe
import com.example.healthcoach.data.restAfterDone
import com.example.healthcoach.data.routineToLiveExercises
import com.example.healthcoach.data.splitNonAdjacentSupersets
import com.example.healthcoach.data.unlinkSuperset
import com.example.healthcoach.data.warmupSets
import com.example.healthcoach.notify.RestTimer
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId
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

private data class ExerciseInput(val name: String, val sets: List<SetInput>, val superset: Int = 0) {
    fun toLiveExercise(unit: String): LiveExercise = LiveExercise(name.trim(), sets.map { it.toLiveSet(unit) }, superset)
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
 * Live workout: focused session screen with elapsed time, set progress, rest countdown, previous
 * performance, smart auto-fill, exercise library, set options, notes and a summary after saving.
 * [prefillItems] are routine lines ("Bench Press: 80x8, 80x8\n...") used to start a routine live.
 * An unfinished active session is saved continuously and restored when the dialog is opened again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveWorkoutDialog(
    vm: MainViewModel, onDismiss: () -> Unit,
    prefillName: String = "", prefillItems: String = "",
    prefillSupersets: List<List<String>> = emptyList(), prefillLive: List<LiveExercise> = emptyList(),
    knownExercises: List<String> = emptyList(),
    progress: List<ExerciseHistory> = emptyList(), goals: Map<String, ExerciseGoal> = emptyMap(),
    exerciseNotes: Map<String, String> = emptyMap(), onSaveExerciseNote: ((String, String) -> Unit)? = null,
    onRest: (Int) -> Unit, resumeSaved: Boolean = false,
    onSaved: ((LiveSessionSummary) -> Unit)? = null
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val prefs = remember { ctx.getSharedPreferences("live_workout", android.content.Context.MODE_PRIVATE) }
    // Only a session with at least one named exercise and reps counts as unfinished; stale empty
    // snapshots must never block a freshly started routine.
    val saved = remember { decodeLiveSnapshot(prefs.getString("state", null))?.takeIf { it.hasContent } }

    fun lastHint(name: String): ExerciseHistory? =
        progress.firstOrNull { it.name.trim().equals(name.trim(), ignoreCase = true) }

    fun inputsFromLive(list: List<LiveExercise>, unitName: String): List<ExerciseInput> {
        val groups = normalizeSupersets(list.map { it.superset })
        return list.mapIndexed { idx, e ->
            val sets = e.sets.map { st ->
                SetInput(
                    weightText(st.weightKg, unitName), if (st.reps > 0) st.reps.toString() else "", st.done,
                    st.rpe?.let { formatWeight(it) } ?: "", st.warmup
                )
            }
            ExerciseInput(e.name, sets.ifEmpty { listOf(SetInput("", "")) }, groups[idx])
        }
    }

    // Stored exercises of an earlier workout as a fresh live session (nothing ticked yet).
    fun inputsFromPrevious(list: List<LiveExercise>, unitName: String): List<ExerciseInput> =
        inputsFromLive(list.map { e -> e.copy(sets = e.sets.map { it.copy(done = false) }) }, unitName)

    // Routine lines with sets keep their plan; lines without sets are filled from the last session.
    fun inputsFromRoutine(items: String, unitName: String, supersets: List<List<String>>): List<ExerciseInput> =
        applySupersets(routineToLiveExercises(items), supersets).map { e ->
            val hint = lastHint(e.name)?.last
            val planned = if (e.sets.isNotEmpty()) e.sets else hint?.sets?.map {
                LiveSet(it.weight, it.reps, false, it.rpe, it.warmup)
            }.orEmpty()
            val sets = if (planned.isEmpty()) listOf(SetInput("", "")) else planned.map { st ->
                SetInput(
                    weightText(st.weightKg, unitName), if (st.reps > 0) st.reps.toString() else "",
                    rpe = st.rpe?.let { formatWeight(it) } ?: "", warmup = st.warmup
                )
            }
            ExerciseInput(e.name, sets, e.superset)
        }

    fun freshInputs(unitName: String): List<ExerciseInput> = when {
        prefillLive.isNotEmpty() -> inputsFromPrevious(prefillLive, unitName)
        prefillItems.isNotBlank() -> inputsFromRoutine(prefillItems, unitName, prefillSupersets)
        else -> emptyList()
    }

    // A saved session must not silently replace a freshly started workout (routine or empty start).
    val hasConflict = saved != null && !resumeSaved
    var showConflict by remember { mutableStateOf(hasConflict) }
    var unit by remember {
        mutableStateOf(saved?.unit ?: prefs.getString("unit", "kg")?.takeIf { it == "kg" || it == "lb" } ?: "kg")
    }
    val exercises = remember {
        mutableStateListOf<ExerciseInput>().also { list ->
            if (saved != null) list.addAll(inputsFromLive(saved.exercises, saved.unit))
            else list.addAll(freshInputs(unit))
        }
    }
    var restored by remember { mutableStateOf(saved != null) }
    val defaultName = stringResource(R.string.live_default_name)
    var name by remember { mutableStateOf(saved?.name?.takeIf { it.isNotBlank() } ?: prefillName.ifBlank { defaultName }) }
    var kcal by remember { mutableStateOf(saved?.kcal ?: "") }
    var notes by remember { mutableStateOf(saved?.notes.orEmpty()) }
    var newName by rememberSaveable { mutableStateOf("") }
    var restSec by remember {
        mutableIntStateOf(
            saved?.restSec ?: prefs.getInt("rest", DEFAULT_REST_SEC).takeIf { it in 15..600 } ?: DEFAULT_REST_SEC
        )
    }
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmDrop by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var showLibrary by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(true) }
    var expandedSet by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var setMenu by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var restDone by remember { mutableStateOf(false) }
    var noteExercise by remember { mutableStateOf<String?>(null) }
    var noteDraft by rememberSaveable { mutableStateOf("") }
    var confirmRemoveEx by remember { mutableStateOf<Int?>(null) }

    // A saved session from an earlier day starts its timer fresh today instead of counting overnight hours.
    val dayStartMs = remember { LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }
    var startMs by remember {
        mutableLongStateOf(saved?.startMs?.takeIf { it > 0L && it >= dayStartMs } ?: System.currentTimeMillis())
    }
    // Ticks once per second only while the workout dialog is in the foreground.
    val now = rememberStartedClock(1000L)
    LaunchedEffect(Unit) { RestTimer.restore(ctx) }
    LaunchedEffect(Unit) {
        RestTimer.done.collect {
            restDone = true
            delay(3500)
            restDone = false
        }
    }
    val rest by RestTimer.state.collectAsStateWithLifecycle()
    // While the keyboard is open, hide the summary strip and compact the rest card so set fields stay visible.
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val elapsedSec = ((now - startMs) / 1000).toInt().coerceIn(0, 24 * 3600)

    fun updateExercise(idx: Int, f: (ExerciseInput) -> ExerciseInput) {
        if (idx in exercises.indices) exercises[idx] = f(exercises[idx])
    }
    fun updateSet(ei: Int, si: Int, f: (SetInput) -> SetInput) =
        updateExercise(ei) { e -> e.copy(sets = e.sets.mapIndexed { i, s -> if (i == si) f(s) else s }) }

    fun applyGroups(groups: List<Int>) {
        val clean = normalizeSupersets(groups)
        exercises.indices.forEach { i ->
            if (exercises[i].superset != clean[i]) exercises[i] = exercises[i].copy(superset = clean[i])
        }
    }
    fun linkWithNext(ei: Int) = applyGroups(linkSupersets(exercises.map { it.superset }, ei))
    fun unlinkFromSuperset(ei: Int) = applyGroups(unlinkSuperset(exercises.map { it.superset }, ei))
    fun moveExercise(ei: Int, dir: Int) {
        val to = ei + dir
        if (ei in exercises.indices && to in exercises.indices) {
            val tmp = exercises[ei]
            exercises[ei] = exercises[to]
            exercises[to] = tmp
            expandedSet = null
            setMenu = null
            // A moved exercise must not leave superset partners separated by another exercise.
            applyGroups(splitNonAdjacentSupersets(exercises.map { it.superset }))
        }
    }

    fun addExercise(n: String, fromLibrary: Boolean = false) {
        val clean = n.trim().take(60)
        if (clean.isEmpty()) return
        val hint = lastHint(clean)
        val sets = if (hint != null && hint.last.sets.isNotEmpty()) {
            hint.last.sets.map { st ->
                SetInput(
                    weightText(st.weight, unit), st.reps.toString(), false,
                    st.rpe?.let { formatWeight(it) } ?: "", st.warmup
                )
            }
        } else listOf(SetInput("", ""))
        exercises.add(ExerciseInput(clean, if (sets.isEmpty()) listOf(SetInput("", "")) else sets))
        newName = ""
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (fromLibrary) showLibrary = false
    }

    fun removeExercise(ei: Int) {
        if (ei in exercises.indices) {
            exercises.removeAt(ei)
            expandedSet = null
            setMenu = null
            // A superset needs at least two exercises; the partner of a removed exercise becomes normal.
            applyGroups(exercises.map { it.superset })
        }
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
        val nowMs = System.currentTimeMillis()
        val liveNow = exercises.map { it.toLiveExercise(unit) }
        val summary = liveSessionSummary(liveNow, startMs, nowMs, progress).copy(unit = unit)
        val finalName = name.trim().ifBlank { ctx.getString(R.string.live_default_name) }
        val description = listOf(liveDescription(liveNow), notes.trim()).filter { it.isNotBlank() }.joinToString("; ")
        clearSaved()
        RestTimer.reset(ctx)
        vm.logWorkout(
            finalName, summary.minutes, kcal.toIntOrNull() ?: 0, description, 0,
            exercises = liveToExercises(liveNow)
        )
        onSaved?.invoke(summary)
        onDismiss()
    }

    // Persist the active session on every change so rotation or a process kill never loses it.
    val snapshotKey = Triple(exercises.toList(), Triple(name, kcal, restSec), Triple(unit, notes, startMs))
    LaunchedEffect(snapshotKey) {
        prefs.edit()
            .putString("state", encodeLiveSnapshot(LiveWorkoutSnapshot(name, kcal, restSec, startMs, live, unit, notes)))
            .putInt("rest", restSec)
            .putString("unit", unit)
            .apply()
    }

    fun requestClose() {
        if (hasContent) confirmDiscard = true else {
            clearSaved(); RestTimer.reset(ctx); onDismiss()
        }
    }

    // Keep the saved bar/plates when the options sheet is closed (the calculator writes to Tokens itself).
    LaunchedEffect(showOptions) {
        if (!showOptions) {
            // no-op trigger to persist restSec in prefs alongside unit
            prefs.edit().putInt("rest", restSec).apply()
        }
    }

    val doneSets = exercises.sumOf { e -> e.sets.count { it.done && (it.reps.trim().toIntOrNull() ?: 0) > 0 } }
    val totalSets = exercises.sumOf { e -> e.sets.count { (it.reps.trim().toIntOrNull() ?: 0) > 0 } }
    val workingSets = liveSetCount(live)
    val volume = liveVolume(live)
    val volumeShown = if (unit == "lb") (volume * LB_PER_KG).roundToInt() else volume
    val progressFrac = if (totalSets > 0) doneSets.toFloat() / totalSets else 0f

    Dialog(
        onDismissRequest = { requestClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = Bg) {
            Column(
                Modifier.fillMaxSize().background(AppGradient)
                    .statusBarsPadding().navigationBarsPadding().imePadding()
            ) {
                // ---- header ----
                Row(
                    Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { requestClose() }) {
                        Icon(Icons.Filled.Close, stringResource(R.string.live_close), tint = Muted)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.live_title).uppercase(Locale.ROOT),
                            color = Orange, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp
                        )
                        Text(
                            name.ifBlank { defaultName }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { showOptions = true }) {
                        Icon(Icons.Filled.Tune, stringResource(R.string.t5_live_options), tint = Muted)
                    }
                }

                // ---- summary strip (hidden while typing so the set fields keep enough room) ----
                if (!imeVisible) {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = CardShape,
                        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                        border = BorderStroke(1.dp, Orange.copy(alpha = 0.22f))
                    ) {
                        Column(
                            Modifier.fillMaxWidth()
                                .background(Brush.linearGradient(listOf(Orange.copy(alpha = 0.14f), Surf, Purple.copy(alpha = 0.08f))))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LiveMetric(fmtElapsed(elapsedSec), stringResource(R.string.live_stat_time), Modifier.weight(1f), big = true)
                                LiveMetric("$doneSets/$totalSets", stringResource(R.string.t5_live_sets_total), Modifier.weight(1f))
                                LiveMetric(
                                    if (volume > 0) "%,d $unit".format(volumeShown) else "—",
                                    stringResource(R.string.live_stat_volume), Modifier.weight(1f)
                                )
                            }
                            LinearProgressIndicator(
                                progress = { progressFrac.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(6.dp),
                                color = if (progressFrac >= 1f && totalSets > 0) Green else Orange,
                                trackColor = Orange.copy(alpha = 0.16f),
                                strokeCap = StrokeCap.Round,
                                drawStopIndicator = {}
                            )
                        }
                    }
                }

                // ---- rest timer and rest-done banner stay visible while scrolling ----
                val currentRest = rest
                if (currentRest != null && currentRest.remainingSec > 0) {
                    val frac = currentRest.remainingSec.toFloat() / currentRest.totalSec.coerceAtLeast(1)
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = Orange.copy(alpha = 0.12f)),
                        border = BorderStroke(1.dp, Orange.copy(alpha = 0.30f))
                    ) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(
                                        progress = { frac.coerceIn(0f, 1f) },
                                        modifier = Modifier.size(46.dp), strokeWidth = 4.dp,
                                        color = if (currentRest.running) Orange else Muted,
                                        trackColor = Orange.copy(alpha = 0.18f),
                                        strokeCap = StrokeCap.Round
                                    )
                                    Text(fmtElapsed(currentRest.remainingSec), fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        stringResource(R.string.t2_live_rest_running),
                                        fontWeight = FontWeight.SemiBold, fontSize = 13.sp
                                    )
                                    Text(
                                        if (currentRest.running) stringResource(R.string.live_rest)
                                        else stringResource(R.string.train_pause),
                                        color = Muted, fontSize = 10.5.sp
                                    )
                                }
                                TextButton(
                                    onClick = { RestTimer.reset(ctx) },
                                    contentPadding = PaddingValues(horizontal = 6.dp)
                                ) { Text(stringResource(R.string.t5_live_skip_rest), fontSize = 12.sp) }
                            }
                            // The ±15 s and pause chips need extra height; while typing only the countdown row stays.
                            if (!imeVisible) {
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    AssistChip(
                                        onClick = { RestTimer.extend(ctx, -15) },
                                        label = { Text(stringResource(R.string.t5_live_sub_rest), fontSize = 12.sp) }
                                    )
                                    AssistChip(
                                        onClick = { RestTimer.extend(ctx, 15) },
                                        label = { Text(stringResource(R.string.t5_live_add_rest), fontSize = 12.sp) }
                                    )
                                    AssistChip(
                                        onClick = {
                                            if (currentRest.running) RestTimer.pause(ctx) else RestTimer.resume(ctx)
                                        },
                                        label = {
                                            Text(
                                                stringResource(
                                                    if (currentRest.running) R.string.t5_live_pause_short else R.string.t5_live_resume_short
                                                ), fontSize = 12.sp
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                if (restDone && !imeVisible) {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Green.copy(alpha = 0.16f)),
                        border = BorderStroke(1.dp, Green.copy(alpha = 0.35f))
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.CheckCircle, null, tint = Green, modifier = Modifier.size(20.dp))
                            Text(
                                stringResource(R.string.t5_live_rest_done), color = Green,
                                fontWeight = FontWeight.SemiBold, fontSize = 13.sp
                            )
                        }
                    }
                }

                // ---- scrollable session content ----
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (restored && hasContent) {
                        Surface(shape = RoundedCornerShape(10.dp), color = Green.copy(alpha = 0.12f)) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Filled.CheckCircle, null, tint = Green, modifier = Modifier.size(14.dp))
                                Text(
                                    stringResource(R.string.live_restored), color = Green,
                                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    if (exercises.isEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier.size(56.dp).background(Orange.copy(alpha = 0.14f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Filled.FitnessCenter, null, tint = Orange, modifier = Modifier.size(26.dp)) }
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(R.string.t5_live_empty_title), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text(
                                stringResource(R.string.live_empty_hint),
                                color = Muted, fontSize = 12.5.sp, textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), lineHeight = 17.sp
                            )
                        }
                    }

                    exercises.forEachIndexed { ei, ex ->
                        val liveEx = ex.toLiveExercise(unit)
                        val hint = lastHint(ex.name)
                        val goal = goals[ExerciseGoals.keyOf(ex.name)]
                        val topWorking = ex.sets.map { it.toLiveSet(unit) }
                            .filter { !it.warmup && it.reps > 0 }.maxOfOrNull { it.weightKg } ?: 0.0
                        val livePr = if (ex.name.isNotBlank()) liveSessionPrs(listOf(liveEx), progress).firstOrNull() else null
                        val canWarmup = topWorking > 20.0 && ex.sets.none { it.warmup }
                        var exMenu by remember(ex.name, ei) { mutableStateOf(false) }
                        Card(
                            modifier = Modifier.fillMaxWidth().testTag("live_exercise_$ei"),
                            shape = CardShape,
                            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                            border = BorderStroke(1.dp, Line.copy(alpha = 0.9f))
                        ) {
                            Column(
                                Modifier.fillMaxWidth().background(CardGradient).padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        Modifier.size(32.dp).background(Orange.copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
                                        contentAlignment = Alignment.Center
                                    ) { Text("${ei + 1}", color = Orange, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                                    BasicTextField(
                                        value = ex.name,
                                        onValueChange = { v -> updateExercise(ei) { it.copy(name = v.take(60)) } },
                                        textStyle = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.SemiBold, color = TextPrimary
                                        ),
                                        singleLine = true,
                                        cursorBrush = SolidColor(Orange),
                                        modifier = Modifier.weight(1f).padding(vertical = 6.dp).testTag("live_exercise_name_$ei"),
                                        decorationBox = { inner ->
                                            Box {
                                                if (ex.name.isEmpty()) Text(
                                                    stringResource(R.string.live_exercise),
                                                    color = Muted, fontSize = 16.sp
                                                )
                                                inner()
                                            }
                                        }
                                    )
                                    if (livePr != null) {
                                        Surface(shape = RoundedCornerShape(8.dp), color = Gold.copy(alpha = 0.16f)) {
                                            Text(
                                                stringResource(R.string.ex_pr_badge),
                                                Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                                color = Gold, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, maxLines = 1
                                            )
                                        }
                                    }
                                    Box {
                                        IconButton(onClick = { exMenu = true }, modifier = Modifier.size(48.dp)) {
                                            Icon(
                                                Icons.Filled.MoreVert,
                                                stringResource(R.string.t5_live_exercise_options),
                                                tint = Muted, modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        DropdownMenu(exMenu, { exMenu = false }) {
                                            if (canWarmup) DropdownMenuItem(
                                                text = { Text(stringResource(R.string.tp_warmup_add)) },
                                                onClick = {
                                                    exMenu = false
                                                    val warmups = warmupSets(topWorking, unit)
                                                    if (warmups.isNotEmpty()) {
                                                        val newSets = warmups.map { w ->
                                                            SetInput(weightText(w.weightKg, unit), w.reps.toString(), warmup = true)
                                                        } + ex.sets
                                                        updateExercise(ei) { it.copy(sets = newSets) }
                                                    }
                                                }
                                            )
                                            if (ei < exercises.lastIndex) {
                                                val nextLinked = ex.superset > 0 && exercises[ei + 1].superset == ex.superset
                                                if (!nextLinked) DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.t6_superset_link_next)) },
                                                    onClick = { exMenu = false; linkWithNext(ei) }
                                                )
                                            }
                                            if (ex.superset > 0) DropdownMenuItem(
                                                text = { Text(stringResource(R.string.t6_superset_unlink)) },
                                                onClick = { exMenu = false; unlinkFromSuperset(ei) }
                                            )
                                            if (ei > 0) DropdownMenuItem(
                                                text = { Text(stringResource(R.string.t3_move_up)) },
                                                onClick = { exMenu = false; moveExercise(ei, -1) }
                                            )
                                            if (ei < exercises.lastIndex) DropdownMenuItem(
                                                text = { Text(stringResource(R.string.t3_move_down)) },
                                                onClick = { exMenu = false; moveExercise(ei, 1) }
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        stringResource(
                                                            if (ExerciseNotes.noteFor(exerciseNotes, ex.name).isBlank()) R.string.t6_note_add
                                                            else R.string.t6_note_edit
                                                        )
                                                    )
                                                },
                                                onClick = {
                                                    exMenu = false
                                                    noteDraft = ExerciseNotes.noteFor(exerciseNotes, ex.name)
                                                    noteExercise = ex.name
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.live_remove), color = Warn) },
                                                leadingIcon = { Icon(Icons.Filled.Delete, null, Modifier.size(18.dp), tint = Warn) },
                                                onClick = {
                                                    exMenu = false
                                                    if (ex.sets.any { it.filled }) confirmRemoveEx = ei else removeExercise(ei)
                                                }
                                            )
                                        }
                                    }
                                }

                                if (ex.superset > 0) {
                                    val letter = if (ex.superset in 1..26) ('A' + (ex.superset - 1)).toString() else ex.superset.toString()
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Surface(shape = RoundedCornerShape(8.dp), color = Purple.copy(alpha = 0.16f)) {
                                            Text(
                                                stringResource(R.string.t6_superset_chip, letter),
                                                Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                                color = Purple, fontSize = 10.sp, fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            stringResource(R.string.t6_superset_hint), color = Muted,
                                            fontSize = 10.5.sp, lineHeight = 14.sp
                                        )
                                    }
                                }

                                if (hint != null) {
                                    val dateText = formatIsoDate(hint.last.date, "MMMd")
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            stringResource(R.string.t5_live_prev_date, hint.last.text(ctx), dateText),
                                            color = Muted, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 2
                                        )
                                        TextButton(
                                            onClick = {
                                                updateExercise(ei) {
                                                    it.copy(sets = hint.last.sets.map { st ->
                                                        SetInput(
                                                            weightText(st.weight, unit), st.reps.toString(),
                                                            rpe = st.rpe?.let { r -> formatWeight(r) } ?: "", warmup = st.warmup
                                                        )
                                                    })
                                                }
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                        ) { Text(stringResource(R.string.live_use_last), fontSize = 11.sp) }
                                    }
                                    Text(
                                        ExerciseStats.suggest(ctx, hint, unit), color = Green, fontSize = 11.sp, lineHeight = 15.sp
                                    )
                                }
                                goal?.let { g ->
                                    Text(
                                        stringResource(R.string.tp_goal_live, ExerciseGoals.summary(g, unit)),
                                        color = Blue, fontSize = 11.sp, fontWeight = FontWeight.Medium
                                    )
                                }
                                val exNote = ExerciseNotes.noteFor(exerciseNotes, ex.name)
                                if (exNote.isNotBlank()) {
                                    Text(
                                        stringResource(R.string.t6_exercise_note_line, exNote),
                                        color = Blue, fontSize = 11.sp, lineHeight = 15.sp
                                    )
                                }

                                ex.sets.forEachIndexed { si, s ->
                                    val prev = hint?.last?.sets?.getOrNull(si)
                                    val workingNumber = ex.sets.take(si).count { !it.warmup } + 1
                                    val setPad = 12.dp
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            Modifier.fillMaxWidth()
                                                .background(
                                                    if (s.done) Green.copy(alpha = 0.10f) else Surf2.copy(alpha = 0.35f),
                                                    RoundedCornerShape(12.dp)
                                                ).padding(horizontal = 4.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                                                Text(
                                                    if (s.warmup) "W" else "$workingNumber",
                                                    color = if (s.warmup) Orange else Muted,
                                                    fontSize = 11.sp, fontWeight = FontWeight.Bold
                                                )
                                            }
                                            OutlinedTextField(
                                                s.weight,
                                                { v ->
                                                    updateSet(ei, si) {
                                                        it.copy(weight = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6))
                                                    }
                                                },
                                                singleLine = true,
                                                label = { Text(unit, fontSize = 10.sp, maxLines = 1) },
                                                placeholder = {
                                                    if (prev != null && prev.weight > 0.0) Text(
                                                        weightText(prev.weight, unit),
                                                        color = Muted.copy(alpha = 0.55f), fontSize = 14.sp
                                                    )
                                                },
                                                textStyle = LocalTextStyle.current.copy(
                                                    textAlign = TextAlign.Center, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                                                ),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                isError = liveWeightInvalid(s.weight, unit),
                                                shape = RoundedCornerShape(11.dp),
                                                modifier = Modifier.weight(1f).testTag("live_set_weight_${ei}_$si")
                                            )
                                            Text("×", color = Muted, fontSize = 12.sp)
                                            OutlinedTextField(
                                                s.reps,
                                                { v ->
                                                    updateSet(ei, si) {
                                                        it.copy(reps = v.filter(Char::isDigit).take(4))
                                                    }
                                                },
                                                singleLine = true,
                                                label = { Text(stringResource(R.string.live_reps), fontSize = 10.sp, maxLines = 1) },
                                                placeholder = {
                                                    if (prev != null && prev.reps > 0) Text(
                                                        "${prev.reps}",
                                                        color = Muted.copy(alpha = 0.55f), fontSize = 14.sp
                                                    )
                                                },
                                                textStyle = LocalTextStyle.current.copy(
                                                    textAlign = TextAlign.Center, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                                                ),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                isError = liveRepsInvalid(s.reps),
                                                shape = RoundedCornerShape(11.dp),
                                                modifier = Modifier.weight(0.72f).testTag("live_set_reps_${ei}_$si")
                                            )
                                            IconButton(
                                                onClick = {
                                                    val nextDone = !s.done
                                                    updateSet(ei, si) { it.copy(done = nextDone) }
                                                    if (nextDone) {
                                                        restDone = false
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        if (s.filled) {
                                                            // In a superset the rest starts after the last exercise of the round.
                                                            val groups = exercises.map { it.superset }
                                                            val doneCounts = exercises.map { ex ->
                                                                ex.sets.count { it.done && (it.reps.trim().toIntOrNull() ?: 0) > 0 }
                                                            }
                                                            val setCounts = exercises.map { ex ->
                                                                ex.sets.count { (it.reps.trim().toIntOrNull() ?: 0) > 0 }
                                                            }
                                                            if (restAfterDone(groups, doneCounts, setCounts, ei)) onRest(restSec)
                                                        }
                                                    } else {
                                                        RestTimer.reset(ctx)
                                                    }
                                                },
                                                modifier = Modifier.size(44.dp)
                                            ) {
                                                Icon(
                                                    if (s.done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                                                    stringResource(R.string.live_done),
                                                    tint = if (s.done) Green else Muted,
                                                    modifier = Modifier.size(26.dp)
                                                )
                                            }
                                            Box {
                                                IconButton(
                                                    onClick = { setMenu = Pair(ei, si) },
                                                    modifier = Modifier.size(48.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Filled.MoreVert,
                                                        stringResource(R.string.t5_live_set_options),
                                                        tint = Muted, modifier = Modifier.size(17.dp)
                                                    )
                                                }
                                                DropdownMenu(setMenu == Pair(ei, si), { setMenu = null }) {
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.t5_live_set_details)) },
                                                        onClick = {
                                                            setMenu = null
                                                            expandedSet = if (expandedSet == Pair(ei, si)) null else Pair(ei, si)
                                                        }
                                                    )
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                stringResource(
                                                                    if (s.warmup) R.string.t5_live_unmark_warmup else R.string.t5_live_mark_warmup
                                                                )
                                                            )
                                                        },
                                                        onClick = {
                                                            setMenu = null
                                                            updateSet(ei, si) { it.copy(warmup = !it.warmup) }
                                                        }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.r2_duplicate_set)) },
                                                        onClick = {
                                                            setMenu = null
                                                            updateExercise(ei) { e ->
                                                                val next = e.sets.toMutableList()
                                                                next.add(si + 1, s.copy(done = false))
                                                                e.copy(sets = next)
                                                            }
                                                        }
                                                    )
                                                    run {
                                                        val failure = parseRpe(s.rpe) == 10.0
                                                        DropdownMenuItem(
                                                            text = {
                                                                Text(
                                                                    stringResource(
                                                                        if (failure) R.string.t6_unmark_failure else R.string.t6_mark_failure
                                                                    )
                                                                )
                                                            },
                                                            onClick = {
                                                                setMenu = null
                                                                updateSet(ei, si) { it.copy(rpe = if (failure) "" else "10") }
                                                            }
                                                        )
                                                        val liveSetNow = s.toLiveSet(unit)
                                                        if (liveSetNow.weightKg > 0.0 && liveSetNow.reps > 0) {
                                                            DropdownMenuItem(
                                                                text = { Text(stringResource(R.string.t6_drop_set)) },
                                                                onClick = {
                                                                    setMenu = null
                                                                    val drop = SetInput(
                                                                        weightText(dropWeightKg(liveSetNow.weightKg), unit), s.reps,
                                                                        done = false, rpe = "", warmup = false
                                                                    )
                                                                    updateExercise(ei) { e ->
                                                                        val next = e.sets.toMutableList()
                                                                        next.add(si + 1, drop)
                                                                        e.copy(sets = next)
                                                                    }
                                                                    expandedSet = null
                                                                }
                                                            )
                                                        }
                                                    }
                                                    if (ex.sets.size > 1) DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.live_remove_set), color = Warn) },
                                                        onClick = {
                                                            setMenu = null
                                                            updateExercise(ei) { e ->
                                                                e.copy(sets = e.sets.filterIndexed { i, _ -> i != si })
                                                            }
                                                            // Indices after the deleted set shift, so close any expanded row of this exercise.
                                                            if (expandedSet?.first == ei) expandedSet = null
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                        if (expandedSet == Pair(ei, si)) {
                                            Row(
                                                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp)
                                                    .background(Surf2.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedTextField(
                                                    s.rpe,
                                                    { v ->
                                                        updateSet(ei, si) {
                                                            it.copy(rpe = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(4))
                                                        }
                                                    },
                                                    Modifier.width(92.dp), singleLine = true,
                                                    label = { Text(stringResource(R.string.t5_live_set_rpe), fontSize = 10.sp, maxLines = 1) },
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                    isError = s.rpe.isNotBlank() && parseRpe(s.rpe) == null,
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                                FilterChip(
                                                    selected = s.warmup,
                                                    onClick = { updateSet(ei, si) { it.copy(warmup = !it.warmup) } },
                                                    label = { Text(stringResource(R.string.t2_set_warmup), fontSize = 11.sp) }
                                                )
                                            }
                                        }
                                        val errors = buildList {
                                            if (s.rpe.isNotBlank() && parseRpe(s.rpe) == null) add(stringResource(R.string.r2_rpe_invalid))
                                            if (liveWeightInvalid(s.weight, unit)) add(stringResource(R.string.r2_weight_invalid))
                                            if (liveRepsInvalid(s.reps)) add(stringResource(R.string.r2_reps_invalid))
                                        }
                                        val meta = buildList {
                                            if (s.warmup) add(stringResource(R.string.t2_set_warmup))
                                            if (s.rpe.isNotBlank() && parseRpe(s.rpe) != null) {
                                                add(stringResource(R.string.t5_live_set_rpe) + " " + s.rpe.trim())
                                            }
                                        }
                                        if (errors.isNotEmpty() || (meta.isNotEmpty() && !s.done)) {
                                            Row(
                                                Modifier.fillMaxWidth().padding(start = setPad),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                if (meta.isNotEmpty()) Text(
                                                    meta.joinToString(" · "), color = if (s.warmup) Orange else Muted, fontSize = 10.sp
                                                )
                                                if (errors.isNotEmpty()) Text(
                                                    errors.joinToString(" · "), color = Warn, fontSize = 10.sp, modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = {
                                            updateExercise(ei) { it.copy(sets = it.sets + SetInput("", "")) }
                                            expandedSet = null
                                        },
                                        contentPadding = PaddingValues(horizontal = 4.dp)
                                    ) {
                                        Icon(Icons.Filled.Add, null, Modifier.size(17.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text(stringResource(R.string.live_add_set), fontSize = 13.sp)
                                    }
                                    Spacer(Modifier.weight(1f))
                                    if (liveEx.sets.any { it.done }) {
                                        val exDone = ex.sets.count { it.done }
                                        Text(
                                            "$exDone/${ex.sets.size}", color = Green, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ---- add exercise (quick add + library sheet) ----
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = CardShape,
                        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                        border = BorderStroke(1.dp, Line.copy(alpha = 0.9f))
                    ) {
                        Column(
                            Modifier.fillMaxWidth().background(CardGradient).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                stringResource(R.string.live_add_exercise).uppercase(Locale.ROOT),
                                color = Purple, style = MaterialTheme.typography.labelSmall
                            )
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    newName, { newName = it.take(60) },
                                    Modifier.weight(1f).testTag("live_new_exercise"),
                                    singleLine = true,
                                    label = { Text(stringResource(R.string.live_exercise), maxLines = 1) },
                                    shape = RoundedCornerShape(12.dp)
                                )
                                Button(
                                    onClick = { addExercise(newName) },
                                    enabled = newName.isNotBlank(),
                                    modifier = Modifier.testTag("live_add_exercise_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text(stringResource(R.string.live_add)) }
                            }
                            val suggestions = knownExercises.filter {
                                newName.isBlank() || it.contains(newName.trim(), ignoreCase = true)
                            }.take(10)
                            if (suggestions.isNotEmpty()) {
                                Text(stringResource(R.string.live_suggestions), color = Muted, fontSize = 11.sp)
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    suggestions.forEach { n ->
                                        AssistChip(onClick = { addExercise(n) }, label = { Text(n, fontSize = 12.sp) })
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = { showLibrary = true },
                                Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(vertical = 9.dp)
                            ) {
                                Icon(Icons.Filled.Search, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.live_library), fontSize = 12.5.sp)
                            }
                        }
                    }

                    // ---- details, name, calories and notes ----
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = CardShape,
                        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                        border = BorderStroke(1.dp, Line.copy(alpha = 0.9f))
                    ) {
                        Column(
                            Modifier.fillMaxWidth().background(CardGradient).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { showDetails = !showDetails },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    stringResource(R.string.t5_live_details),
                                    Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp
                                )
                                Icon(
                                    if (showDetails) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                    stringResource(R.string.t5_live_collapse), tint = Muted
                                )
                            }
                            if (showDetails) {
                                OutlinedTextField(
                                    name, { name = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text(stringResource(R.string.live_name)) },
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    kcal, { v -> kcal = v.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text(stringResource(R.string.live_kcal), maxLines = 1) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    notes, { notes = it.take(1000) }, Modifier.fillMaxWidth(), minLines = 2,
                                    label = { Text(stringResource(R.string.t5_live_notes), maxLines = 1) },
                                    placeholder = { Text(stringResource(R.string.t5_live_notes_hint), fontSize = 12.sp) },
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }

                // ---- fixed action bar ----
                Surface(color = Surf.copy(alpha = 0.97f), shadowElevation = 10.dp) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (!hasContent) Text(stringResource(R.string.live_need_exercise), color = Warn, fontSize = 11.5.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { requestClose() }, Modifier.weight(0.8f),
                                shape = RoundedCornerShape(13.dp), contentPadding = PaddingValues(vertical = 11.dp)
                            ) { Text(stringResource(R.string.live_discard), maxLines = 1, fontSize = 13.sp) }
                            Button(
                                enabled = hasContent,
                                onClick = { if (wouldDrop > 0) confirmDrop = true else finish() },
                                modifier = Modifier.weight(1.5f).testTag("live_finish_button"),
                                shape = RoundedCornerShape(13.dp), contentPadding = PaddingValues(vertical = 11.dp)
                            ) {
                                Icon(Icons.Filled.CheckCircle, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(stringResource(R.string.live_finish), fontWeight = FontWeight.SemiBold, maxLines = 1, fontSize = 13.5.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- live options: unit, rest presets, plate calculator ----
    if (showOptions) {
        ModalBottomSheet(
            onDismissRequest = { showOptions = false }, containerColor = Surf,
            shape = RoundedCornerShape(topStart = Radius.xl, topEnd = Radius.xl)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)
                    .navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(stringResource(R.string.t5_live_options), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.t2_live_unit), color = Muted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = unit == "kg", onClick = { changeUnit("kg") }, label = { Text("kg") })
                    FilterChip(selected = unit == "lb", onClick = { changeUnit("lb") }, label = { Text("lb") })
                }
                Text(stringResource(R.string.t5_live_rest_preset), color = Muted, fontSize = 12.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    REST_TIMER_PRESETS.forEach { sec ->
                        FilterChip(
                            selected = restSec == sec,
                            onClick = {
                                restSec = sec
                                prefs.edit().putInt("rest", sec).apply()
                            },
                            label = { Text("${sec}s", fontSize = 12.sp) }
                        )
                    }
                }
                HorizontalDivider(color = Line.copy(alpha = 0.7f))
                Text(stringResource(R.string.r2_plate_title), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                PlateCalculatorContent()
                Button(
                    onClick = { showOptions = false }, Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(13.dp), contentPadding = PaddingValues(vertical = 11.dp)
                ) { Text(stringResource(R.string.t5_live_settings_done)) }
            }
        }
    }

    // ---- exercise library sheet ----
    if (showLibrary) {
        AddExerciseSheet(
            knownExercises = knownExercises,
            onAdd = { n -> addExercise(n, fromLibrary = true) },
            onDismiss = { showLibrary = false }
        )
    }

    if (showConflict) {
        AlertDialog(
            // Back closes the question and keeps the saved session visible behind it.
            onDismissRequest = { showConflict = false },
            title = { Text(stringResource(R.string.t2_live_conflict_title)) },
            text = { Text(stringResource(R.string.t2_live_conflict_note, saved?.name.orEmpty(), prefillName)) },
            confirmButton = {
                TextButton(onClick = { showConflict = false }) {
                    Text(stringResource(R.string.t2_live_conflict_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    // Start the chosen routine fresh: replace the saved exercises in place.
                    exercises.clear()
                    exercises.addAll(freshInputs(unit))
                    name = prefillName.ifBlank { defaultName }
                    kcal = ""
                    notes = ""
                    startMs = System.currentTimeMillis()
                    restored = false
                    expandedSet = null
                    setMenu = null
                    RestTimer.reset(ctx)
                    restDone = false
                    showConflict = false
                }) { Text(stringResource(R.string.t2_live_conflict_new)) }
            }
        )
    }

    noteExercise?.let { exName ->
        AlertDialog(
            onDismissRequest = { noteExercise = null },
            title = { Text(stringResource(R.string.t6_note_title, exName.ifBlank { "\u2013" }), maxLines = 2) },
            text = {
                OutlinedTextField(
                    noteDraft, { v -> noteDraft = v.take(300) }, Modifier.fillMaxWidth(), minLines = 2,
                    label = { Text(stringResource(R.string.t6_exercise_note), fontSize = 12.sp) },
                    placeholder = { Text(stringResource(R.string.t6_note_hint), fontSize = 11.sp) },
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveExerciseNote?.invoke(exName, noteDraft)
                    noteExercise = null
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                Row {
                    if (ExerciseNotes.noteFor(exerciseNotes, exName).isNotBlank()) TextButton(onClick = {
                        onSaveExerciseNote?.invoke(exName, "")
                        noteExercise = null
                    }) { Text(stringResource(R.string.t6_note_remove), color = Warn) }
                    TextButton(onClick = { noteExercise = null }) { Text(stringResource(R.string.common_cancel)) }
                }
            }
        )
    }

    confirmRemoveEx?.let { idx ->
        val exName = exercises.getOrNull(idx)?.name?.trim().orEmpty().ifBlank { "\u2013" }
        AlertDialog(
            onDismissRequest = { confirmRemoveEx = null },
            title = { Text(stringResource(R.string.t6_remove_exercise_title)) },
            text = { Text(stringResource(R.string.t6_remove_exercise_note, exName)) },
            confirmButton = {
                TextButton(onClick = { confirmRemoveEx = null; removeExercise(idx) }) {
                    Text(stringResource(R.string.t6_remove_exercise_yes), color = Warn)
                }
            },
            dismissButton = { TextButton(onClick = { confirmRemoveEx = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }

    if (confirmDrop) {
        AlertDialog(
            onDismissRequest = { confirmDrop = false },
            title = { Text(stringResource(R.string.t2_live_unchecked_title)) },
            text = { Text(stringResource(R.string.t2_live_unchecked_note, wouldDrop)) },
            confirmButton = {
                TextButton(onClick = { confirmDrop = false; finish() }) {
                    Text(stringResource(R.string.t2_live_unchecked_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDrop = false }) { Text(stringResource(R.string.t2_live_unchecked_back)) }
            }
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
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }
}

@Composable
private fun LiveMetric(value: String, label: String, modifier: Modifier = Modifier, big: Boolean = false) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = if (big) 21.sp else 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, color = Muted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Searchable exercise library with recents and muscle groups. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddExerciseSheet(
    knownExercises: List<String>,
    onAdd: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableIntStateOf(0) }
    val q = query.trim()
    val libraryAll = remember { EXERCISE_LIBRARY.flatMap { it.exercises }.distinct() }
    val results = remember(q) {
        if (q.isEmpty()) emptyList()
        else (knownExercises.filter { it.contains(q, ignoreCase = true) } + libraryAll.filter { it.contains(q, ignoreCase = true) })
            .distinct().take(30)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = Surf,
        shape = RoundedCornerShape(topStart = Radius.xl, topEnd = Radius.xl)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)
                .navigationBarsPadding().imePadding().heightIn(max = 640.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(stringResource(R.string.live_add_exercise), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                query, { query = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.t5_live_search_exercise)) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                shape = RoundedCornerShape(14.dp)
            )
            if (q.isNotEmpty()) {
                if (results.isEmpty()) Text(
                    stringResource(R.string.t5_live_no_results), color = Muted, fontSize = 12.sp
                )
                results.forEach { name -> LibraryRow(name) { onAdd(name) } }
            } else {
                if (knownExercises.isNotEmpty()) {
                    Text(stringResource(R.string.t5_live_recent), color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        knownExercises.take(10).forEach { n ->
                            AssistChip(onClick = { onAdd(n) }, label = { Text(n, fontSize = 12.sp) })
                        }
                    }
                }
                Text(stringResource(R.string.live_library), color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EXERCISE_LIBRARY.forEachIndexed { idx, g ->
                        FilterChip(
                            selected = group == idx,
                            onClick = { group = idx },
                            label = { Text(libraryGroupLabel(g.key), fontSize = 12.sp) }
                        )
                    }
                }
                EXERCISE_LIBRARY.getOrNull(group)?.exercises.orEmpty().forEach { name ->
                    LibraryRow(name) { onAdd(name) }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun LibraryRow(name: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(Surf2.copy(alpha = 0.4f)).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, Modifier.weight(1f), fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
        Icon(Icons.Filled.Add, null, tint = Orange, modifier = Modifier.size(19.dp))
    }
}
