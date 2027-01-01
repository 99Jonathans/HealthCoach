package com.example.healthcoach.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.data.ExerciseGoal
import com.example.healthcoach.data.ExerciseGoals
import com.example.healthcoach.data.ExerciseHistory
import com.example.healthcoach.data.ExerciseStats
import com.example.healthcoach.data.OneRmFormula
import com.example.healthcoach.data.Progress
import com.example.healthcoach.data.RecentPrDay
import com.example.healthcoach.data.Workout
import com.example.healthcoach.data.fmtW
import com.example.healthcoach.data.oneRepMax
import com.example.healthcoach.data.recentPrDays
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val SHORT = DateTimeFormatter.ofPattern("d MMM")
private val LONG = DateTimeFormatter.ofPattern("EEE d MMM")

/** Formats an ISO date; invalid dates fall back to the raw text instead of crashing the progress tab. */
private fun safeDateText(date: String, fmt: DateTimeFormatter): String =
    runCatching { LocalDate.parse(date).format(fmt) }.getOrElse { date }

/** "Last time" per exercise, PR badge and a progressive-overload suggestion. */
@Composable
fun ExerciseCard(progress: Progress, unit: String, goals: Map<String, ExerciseGoal> = emptyMap(), onOpen: (ExerciseHistory) -> Unit) {
    val ctx = LocalContext.current
    var all by remember { mutableStateOf(false) }
    val list = if (all) progress.exercises else progress.exercises.take(5)
    AppCard(stringResource(R.string.ex_title), Green) {
        if (progress.exercises.isEmpty()) {
            Text(
                stringResource(R.string.ex_empty),
                color = Muted, fontSize = 13.sp
            )
        }
        list.forEach { h ->
            Column(Modifier.fillMaxWidth().clickable { onOpen(h) }.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(h.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (h.last.date in h.prDates) Text(stringResource(R.string.ex_pr_badge), color = Orange, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    stringResource(R.string.ex_last, h.last.text(ctx), safeDateText(h.last.date, SHORT)),
                    color = Muted, fontSize = 12.sp, maxLines = 1
                )
                Text(ExerciseStats.suggest(ctx, h, unit), color = Green, fontSize = 12.sp)
                goals[ExerciseGoals.keyOf(h.name)]?.let { g ->
                    Text(
                        stringResource(R.string.tp_goal_line, ExerciseGoals.summary(g, unit), (ExerciseGoals.progress(g, h) * 100).toInt()),
                        color = Orange, fontSize = 11.sp, maxLines = 1
                    )
                }
            }
        }
        if (progress.exercises.size > 5) {
            TextButton(onClick = { all = !all }, contentPadding = PaddingValues(0.dp)) {
                Text(
                    if (all) stringResource(R.string.ex_show_less) else stringResource(R.string.ex_show_all, progress.exercises.size),
                    fontSize = 13.sp
                )
            }
        }
    }
}

/** Compact board with the best lifts (estimated 1RM) and best bodyweight sets (reps). */
@Composable
fun RecordsCard(progress: Progress, unit: String, onOpen: (ExerciseHistory) -> Unit) {
    var all by remember { mutableStateOf(false) }
    val records = progress.exercises
        .filter { it.hasWeight || it.bestReps > 0 }
        .sortedWith(
            compareByDescending<ExerciseHistory> { it.bestE1rm }
                .thenByDescending { it.bestReps }
                .thenBy { it.name.lowercase(Locale.ROOT) }
        )
    if (records.isEmpty()) return
    AppCard(stringResource(R.string.ex_records_title), Gold) {
        (if (all) records else records.take(5)).forEach { h ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(h) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(h.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                Text(
                    if (h.bestE1rm > 0) stringResource(R.string.ex_record_e1rm, fmtW(h.bestE1rm), unit)
                    else stringResource(R.string.ex_record_reps, h.bestReps),
                    color = Gold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                )
            }
        }
        if (records.size > 5) {
            TextButton(onClick = { all = !all }, contentPadding = PaddingValues(0.dp)) {
                Text(
                    if (all) stringResource(R.string.ex_show_less) else stringResource(R.string.ex_show_all, records.size),
                    fontSize = 13.sp
                )
            }
        }
    }
}

/** Latest workouts that set a record (one row per workout, newest first). */
@Composable
fun RecentPrCard(days: List<RecentPrDay>) {
    if (days.isEmpty()) return
    AppCard(stringResource(R.string.t6_recent_prs_title), Gold) {
        days.forEach { d ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(formatIsoDate(d.date, "MMMd"), color = Muted, fontSize = 12.sp)
                Spacer(Modifier.width(10.dp))
                Text(
                    d.exercises.joinToString(", "), Modifier.weight(1f),
                    fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Inline note/cue editor for one exercise (stored in Tokens via the caller). */
@Composable
fun ExerciseNoteSection(exercise: String, note: String, onSave: (String) -> Unit) {
    var editing by remember(exercise, note) { mutableStateOf(false) }
    var text by rememberSaveable(exercise, note) { mutableStateOf(note) }
    HorizontalDivider()
    SectionTitle(stringResource(R.string.t6_note_title, exercise))
    if (!editing) {
        if (note.isNotBlank()) {
            Text(note, color = Blue, fontSize = 13.sp, lineHeight = 18.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { text = note; editing = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(stringResource(R.string.t6_note_edit), fontSize = 12.sp)
                }
                TextButton(onClick = { onSave("") }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(stringResource(R.string.t6_note_remove), color = Warn, fontSize = 12.sp)
                }
            }
        } else {
            OutlinedButton(
                onClick = { text = ""; editing = true },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) { Text(stringResource(R.string.t6_note_add), fontSize = 12.sp) }
        }
    } else {
        OutlinedTextField(
            text, { v -> text = v.take(300) }, Modifier.fillMaxWidth(), minLines = 2,
            label = { Text(stringResource(R.string.t6_exercise_note), fontSize = 12.sp) },
            placeholder = { Text(stringResource(R.string.t6_note_hint), fontSize = 11.sp) },
            shape = RoundedCornerShape(12.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onSave(text.trim()); editing = false },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) { Text(stringResource(R.string.common_save), fontSize = 12.sp) }
            OutlinedButton(
                onClick = { editing = false },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) { Text(stringResource(R.string.common_cancel), fontSize = 12.sp) }
        }
    }
}

@Composable
fun ExerciseDialog(
    h: ExerciseHistory, unit: String, goal: ExerciseGoal? = null,
    onSaveGoal: ((ExerciseGoal?) -> Unit)? = null,
    note: String = "", onSaveNote: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val recent = h.sessions.takeLast(12)
    // 1RM calculator with selectable formula (Epley / Brzycki).
    var ormWeight by rememberSaveable(h.name) { mutableStateOf("") }
    var ormReps by rememberSaveable(h.name) { mutableStateOf("") }
    var ormFormula by rememberSaveable(h.name) { mutableStateOf(OneRmFormula.EPLEY.name) }
    val axis = recent.map { safeDateText(it.date, DateTimeFormatter.ofPattern("d/M")) }
    val labels = recent.map { safeDateText(it.date, LONG) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } },
        title = { Text(h.name, maxLines = 2) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Stat(stringResource(R.string.ex_best_e1rm), if (h.bestE1rm > 0) "${fmtW(h.bestE1rm)} $unit" else "\u2014")
                    Stat(stringResource(R.string.ex_heaviest), if (h.bestWeight > 0) "${fmtW(h.bestWeight)} $unit" else "\u2014")
                    Stat(stringResource(R.string.ex_sessions), "${h.sessions.size}")
                }
                if (h.bestReps > 0) Text(ctx.getString(R.string.ex_best_reps, h.bestReps), color = Muted, fontSize = 12.sp)
                if (h.bestVolume > 0) Text(ctx.getString(R.string.ex_best_volume, h.bestVolume, unit), color = Muted, fontSize = 12.sp)
                Text(ExerciseStats.suggest(ctx, h, unit), color = Green, fontSize = 13.sp)
                HorizontalDivider()
                SectionTitle(stringResource(R.string.r2_orm_title))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        ormWeight,
                        { v -> ormWeight = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) },
                        Modifier.weight(1f), singleLine = true,
                        label = { Text(stringResource(R.string.r2_orm_weight, unit), fontSize = 11.sp, maxLines = 1) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                    OutlinedTextField(
                        ormReps,
                        { v -> ormReps = v.filter(Char::isDigit).take(2) },
                        Modifier.weight(1f), singleLine = true,
                        label = { Text(stringResource(R.string.r2_orm_reps), fontSize = 11.sp, maxLines = 1) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = ormFormula == OneRmFormula.EPLEY.name,
                        onClick = { ormFormula = OneRmFormula.EPLEY.name },
                        label = { Text(stringResource(R.string.r2_orm_epley), fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = ormFormula == OneRmFormula.BRZYCKI.name,
                        onClick = { ormFormula = OneRmFormula.BRZYCKI.name },
                        label = { Text(stringResource(R.string.r2_orm_brzycki), fontSize = 12.sp) }
                    )
                }
                run {
                    val w = ormWeight.trim().replace(',', '.').toDoubleOrNull()
                    val r = ormReps.trim().toIntOrNull()
                    val formula = runCatching { OneRmFormula.valueOf(ormFormula) }.getOrDefault(OneRmFormula.EPLEY)
                    val oneRm = if (w != null && r != null) oneRepMax(w, r, formula) else 0.0
                    when {
                        oneRm > 0.0 -> Text(
                            stringResource(R.string.r2_orm_result, fmtW((oneRm * 10).roundToInt() / 10.0), unit),
                            color = Orange, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                        )
                        ormWeight.isNotBlank() || ormReps.isNotBlank() -> Text(
                            stringResource(R.string.r2_orm_invalid), color = Warn, fontSize = 11.sp
                        )
                    }
                }
                if (onSaveGoal != null) ExerciseGoalSection(h.name, goal, h, unit, onSaveGoal)
                if (onSaveNote != null) ExerciseNoteSection(h.name, note, onSaveNote)
                if (recent.size >= 2 && recent.any { it.e1rm > 0 }) {
                    SectionTitle(stringResource(R.string.ex_trend))
                    LineChart(
                        recent.map { it.e1rm.toFloat().takeIf { v -> v > 0f } },
                        labels, axis, Green, format = { "${fmtW(it.toDouble())} $unit" }, zeroBased = false, height = 110.dp
                    )
                }
                if (recent.size >= 2 && recent.any { it.volume > 0 }) {
                    SectionTitle(stringResource(R.string.ex_volume_trend))
                    BarChart(
                        recent.map { it.volume.toFloat() }, labels, axis, Purple,
                        { "%,d $unit".format(it.roundToInt()) }, height = 110.dp
                    )
                }
                if (recent.size >= 2 && recent.none { it.e1rm > 0 } && recent.any { it.bestReps > 0 }) {
                    SectionTitle(stringResource(R.string.ex_reps_trend))
                    LineChart(
                        recent.map { it.bestReps.toFloat() }, labels, axis, Orange,
                        format = { ctx.getString(R.string.ex_reps, it.roundToInt()) }, zeroBased = false, height = 110.dp
                    )
                }
                // Long-term progress across all logged sessions (not only the last 12).
                if (h.sessions.size > 12) {
                    val long = h.sessions
                    val step = (long.size / 6).coerceAtLeast(1)
                    val monthFmt = DateTimeFormatter.ofPattern("MMM yy")
                    val longLabels = long.map { safeDateText(it.date, monthFmt) }
                    val longAxis = long.mapIndexed { i, s ->
                        if (i % step == 0 || i == long.lastIndex) safeDateText(s.date, DateTimeFormatter.ofPattern("MM/yy")) else ""
                    }
                    SectionTitle(stringResource(R.string.t2_long_trend, long.size))
                    if (long.any { it.e1rm > 0 }) {
                        LineChart(
                            long.map { it.e1rm.toFloat().takeIf { v -> v > 0f } }, longLabels, longAxis, Green,
                            format = { "${fmtW(it.toDouble())} $unit" }, zeroBased = false, height = 110.dp
                        )
                    } else if (long.any { it.volume > 0 }) {
                        BarChart(
                            long.map { it.volume.toFloat() }, longLabels, longAxis, Purple,
                            { "%,d $unit".format(it.roundToInt()) }, height = 110.dp
                        )
                    } else if (long.any { it.bestReps > 0 }) {
                        LineChart(
                            long.map { it.bestReps.toFloat() }, longLabels, longAxis, Orange,
                            format = { ctx.getString(R.string.ex_reps, it.roundToInt()) }, zeroBased = false, height = 110.dp
                        )
                    }
                }
                HorizontalDivider()
                SectionTitle(stringResource(R.string.ex_recent))
                recent.asReversed().forEach { s ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            safeDateText(s.date, SHORT) + if (s.date in h.prDates) "  \uD83C\uDFC6" else "",
                            color = Muted, fontSize = 13.sp
                        )
                        Text(
                            s.text(ctx) + if (s.volume > 0) "  \u00B7 ${s.volume} $unit" else "",
                            Modifier.weight(1f).padding(start = 12.dp), fontSize = 13.sp, maxLines = 2
                        )
                    }
                }
            }
        }
    )
}
