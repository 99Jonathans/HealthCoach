package com.example.healthcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.aiErrorText
import com.example.healthcoach.aiTrainingAnalysis
import com.example.healthcoach.aiTrainingPlan
import com.example.healthcoach.data.AiConfig
import com.example.healthcoach.data.AiPlanRequest
import com.example.healthcoach.data.AiPlanRoutine
import com.example.healthcoach.data.ExerciseGoal
import com.example.healthcoach.data.ExerciseGoals
import com.example.healthcoach.data.ExerciseHistory
import com.example.healthcoach.data.MuscleGroup
import com.example.healthcoach.data.MuscleRecoveryInfo
import com.example.healthcoach.data.RecoveryStatus
import com.example.healthcoach.data.Routine
import com.example.healthcoach.data.TrainingHabits
import com.example.healthcoach.data.WorkoutSummary
import com.example.healthcoach.data.routineExerciseNames
import com.example.healthcoach.saveAiPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter

@Composable
fun weekdayLabel(day: Int): String = stringResource(
    when (day) {
        1 -> R.string.tp_day_mo
        2 -> R.string.tp_day_di
        3 -> R.string.tp_day_mi
        4 -> R.string.tp_day_do
        5 -> R.string.tp_day_fr
        6 -> R.string.tp_day_sa
        else -> R.string.tp_day_so
    }
)

@Composable
fun weekdayLabel(day: DayOfWeek): String = weekdayLabel(day.value)

@Composable
fun planDaysText(days: Set<Int>): String {
    if (days.isEmpty()) return stringResource(R.string.tp_plan_no_days)
    val labels = ArrayList<String>()
    for (d in days.sorted()) labels += weekdayLabel(d)
    return labels.joinToString(", ")
}

/** Weekly overview: gradient hero with progress ring, streak, volume and the main training actions. */
@Composable
fun TrainingHeroCard(
    summary: WorkoutSummary, habits: TrainingHabits,
    onStartLive: () -> Unit, onOpenPlan: () -> Unit, onOpenAnalysis: () -> Unit
) {
    val progress = if (habits.weekGoal > 0) habits.weekSessions.toFloat() / habits.weekGoal else 0f
    val remaining = (habits.weekGoal - habits.weekSessions).coerceAtLeast(0)
    val doneColor = if (habits.goalMetThisWeek) Green else Orange
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = androidx.compose.foundation.BorderStroke(1.dp, Orange.copy(alpha = 0.24f)),
        elevation = CardDefaults.cardElevation(defaultElevation = Elevation.low)
    ) {
        Column(
            Modifier.fillMaxWidth()
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(
                        listOf(Orange.copy(alpha = 0.17f), Surf, Purple.copy(alpha = 0.10f))
                    )
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(12.dp).background(Orange, RoundedCornerShape(2.dp)))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.tp_hero_title),
                    Modifier.weight(1f), color = Orange, style = MaterialTheme.typography.labelSmall
                )
                if (habits.streakWeeks > 1) {
                    Surface(shape = RoundedCornerShape(50), color = Orange.copy(alpha = 0.16f)) {
                        Text(
                            pluralStringResource(R.plurals.train_streak_weeks, habits.streakWeeks, habits.streakWeeks),
                            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            color = Orange, fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Ring(
                    progress = progress, color = doneColor,
                    modifier = Modifier.size(104.dp), stroke = 11.dp,
                    contentDescription = stringResource(R.string.tp_hero_ring_a11y, habits.weekSessions, habits.weekGoal)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${habits.weekSessions}/${habits.weekGoal}", fontSize = 25.sp, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.tp_hero_week), color = Muted, fontSize = 10.sp)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        when {
                            habits.goalMetThisWeek && habits.weekSessions > 0 -> stringResource(R.string.tp_hero_goal_done)
                            habits.weekSessions > 0 -> pluralStringResource(R.plurals.tp_hero_goal_progress, remaining, remaining)
                            else -> stringResource(R.string.tp_hero_goal_none)
                        },
                        fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp
                    )
                }
            }
            // Full-width row: never squeezed next to the ring on narrow screens.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                if (habits.weekVolumeKg > 0) {
                    HeroMetric("%,d kg".format(habits.weekVolumeKg), stringResource(R.string.train_stat_volume))
                }
                HeroMetric("${habits.weekSets}", stringResource(R.string.tp_hero_sets))
                HeroMetric("${summary.weekSessions}", stringResource(R.string.train_stat_sessions))
            }
            Button(
                onClick = onStartLive, modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(15.dp)
            ) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(21.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.tp_start_live), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = onOpenPlan, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp), shape = RoundedCornerShape(13.dp)
                ) {
                    Icon(Icons.Filled.AutoAwesome, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.tp_ai_plan), maxLines = 1, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onOpenAnalysis, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp), shape = RoundedCornerShape(13.dp)
                ) {
                    Text(stringResource(R.string.tp_ai_analysis), maxLines = 1, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun HeroMetric(value: String, label: String) {
    Column {
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Routines planned for today (weekly schedule); one tap starts the live workout. */
@Composable
fun TodayPlanCard(planned: List<Routine>, trainedToday: Boolean, onStartLive: (Routine) -> Unit) {
    if (planned.isEmpty()) return
    AppCard(title = stringResource(R.string.tp_today_title), accent = Orange) {
        if (trainedToday) {
            Text(stringResource(R.string.tp_today_done), color = Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        planned.forEach { r ->
            val count = com.example.healthcoach.data.routineExerciseTotal(r.items)
            val minutes = com.example.healthcoach.data.routineEstimatedMinutes(r.items)
            val names = remember(r.items) { routineExerciseNames(r.items) }
            Row(
                Modifier.fillMaxWidth().background(Surf2.copy(alpha = 0.45f), RoundedCornerShape(14.dp)).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier.size(38.dp).background(Orange.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Filled.FitnessCenter, null, tint = Orange, modifier = Modifier.size(19.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(
                        r.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        pluralStringResource(R.plurals.train_exercises_count, count, count) +
                            if (minutes > 0) " · " + stringResource(R.string.t5_routine_estimated, minutes) else "",
                        color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (names.isNotEmpty()) {
                        Text(
                            names.joinToString(" · "), color = Muted, fontSize = 11.sp, lineHeight = 14.sp
                        )
                    }
                }
                FilledTonalButton(
                    onClick = { onStartLive(r) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(2.dp))
                    Text(stringResource(R.string.t5_routine_start), fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

/** Small card with the next planned routine after today (weekday plan). */
@Composable
fun NextPlanCard(dateLabel: String, routine: Routine, onStartLive: (Routine) -> Unit) {
    val count = com.example.healthcoach.data.routineExerciseTotal(routine.items)
    val minutes = com.example.healthcoach.data.routineEstimatedMinutes(routine.items)
    val names = remember(routine.items) { routineExerciseNames(routine.items) }
    AppCard(title = stringResource(R.string.r2_next_plan_title), accent = Orange) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(38.dp).background(Orange.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.PlayArrow, null, tint = Orange, modifier = Modifier.size(20.dp)) }
            Column(Modifier.weight(1f)) {
                Text(
                    routine.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    dateLabel + " · " + pluralStringResource(R.plurals.train_exercises_count, count, count) +
                        if (minutes > 0) " · " + stringResource(R.string.t5_routine_estimated, minutes) else "",
                    color = Muted, fontSize = 12.sp
                )
                if (names.isNotEmpty()) {
                    Text(names.joinToString(" · "), color = Muted, fontSize = 11.sp, lineHeight = 14.sp)
                }
            }
            FilledTonalButton(
                onClick = { onStartLive(routine) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.t5_routine_start), fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

/** 8-week consistency grid, streaks, best weekday and weekly goal hit rate. */
@Composable
fun TrainingHabitCard(habits: TrainingHabits) {
    val weekFmt = remember { DateTimeFormatter.ofPattern("d.M.") }
    AppCard(title = stringResource(R.string.tp_habits_title), accent = Green) {
        Text(stringResource(R.string.tp_habits_note), color = Muted, fontSize = 11.sp)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            habits.grid.forEachIndexed { wi, week ->
                val current = wi == habits.grid.lastIndex
                Column(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .then(if (current) Modifier.border(1.dp, Green.copy(alpha = 0.45f), RoundedCornerShape(8.dp)) else Modifier)
                        .padding(3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    week.forEach { trained ->
                        Box(
                            Modifier
                                .size(15.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (trained) Green else Surf2)
                                .then(if (!trained) Modifier.border(1.dp, Line.copy(alpha = 0.6f), RoundedCornerShape(4.dp)) else Modifier)
                        )
                    }
                    Text(
                        habits.gridWeekStarts.getOrNull(wi)?.format(weekFmt)?.removeSuffix(".") ?: "",
                        color = Muted, fontSize = 8.5.sp, maxLines = 1
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            HabitStat(stringResource(R.string.tp_habits_streak), "${habits.streakWeeks}", Orange)
            HabitStat(stringResource(R.string.tp_habits_avg), "%.1f".format(habits.avgPerWeek4), Green)
            HabitStat(
                stringResource(R.string.tp_habits_best_day),
                habits.bestWeekday?.let { weekdayLabel(it) } ?: stringResource(R.string.tp_day_none), Blue
            )
            HabitStat(
                stringResource(R.string.tp_habits_goal_weeks),
                stringResource(R.string.tp_habits_weeks_value, habits.weeksGoalMet, habits.weeksInGrid), Purple
            )
        }
    }
}

@Composable
private fun HabitStat(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
        Text(label, color = Muted, fontSize = 9.5.sp, maxLines = 1)
    }
}

@Composable
private fun muscleLabel(g: MuscleGroup): String = stringResource(
    when (g) {
        MuscleGroup.CHEST -> R.string.muscle_group_chest
        MuscleGroup.BACK -> R.string.muscle_group_back
        MuscleGroup.LEGS -> R.string.muscle_group_legs
        MuscleGroup.SHOULDERS -> R.string.muscle_group_shoulders
        MuscleGroup.ARMS -> R.string.muscle_group_arms
        MuscleGroup.CORE -> R.string.muscle_group_core
    }
)

/** Rough recovery per muscle group from the last working sets (48-hour rule, not medical advice). */
@Composable
fun MuscleRecoveryCard(recovery: List<MuscleRecoveryInfo>) {
    AppCard(title = stringResource(R.string.tp_recovery_title), accent = Blue) {
        recovery.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { info ->
                    val color = when (info.status) {
                        RecoveryStatus.READY -> Green
                        RecoveryStatus.RECOVERING -> Orange
                        RecoveryStatus.SORE -> Warn
                    }
                    val statusText = when (info.status) {
                        RecoveryStatus.READY -> stringResource(R.string.tp_recovery_ready)
                        RecoveryStatus.RECOVERING -> stringResource(R.string.tp_recovery_recovering, info.hoursUntilReady.toInt().coerceAtLeast(1))
                        RecoveryStatus.SORE -> stringResource(R.string.tp_recovery_sore)
                    }
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Surf2).padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
                            Text(muscleLabel(info.group), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                        Text(statusText, color = color, fontSize = 10.5.sp, maxLines = 1)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Text(stringResource(R.string.tp_recovery_note), color = Muted, fontSize = 10.sp)
    }
}

/** Goal block inside the exercise dialog: progress bar plus inline editor for weight, reps and sets. */
@Composable
fun ExerciseGoalSection(
    exercise: String, goal: ExerciseGoal?, history: ExerciseHistory?, unit: String,
    onSave: (ExerciseGoal?) -> Unit
) {
    var editing by remember(exercise) { mutableStateOf(false) }
    var weight by rememberSaveable(exercise, goal?.weightKg) {
        mutableStateOf(goal?.weightKg?.takeIf { it > 0 }?.let { com.example.healthcoach.data.formatWeight(it) } ?: "0")
    }
    var reps by rememberSaveable(exercise, goal?.reps) { mutableStateOf((goal?.reps ?: 8).toString()) }
    var sets by rememberSaveable(exercise, goal?.sets) { mutableStateOf((goal?.sets ?: 3).toString()) }
    HorizontalDivider()
    SectionTitle(stringResource(R.string.tp_goal_title))
    if (goal != null && !editing) {
        val progress = ExerciseGoals.progress(goal, history)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ExerciseGoals.summary(goal, unit), Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.tp_goal_progress, (progress * 100).toInt()), color = if (progress >= 1f) Green else Orange, fontSize = 12.sp)
        }
        LinearProgressIndicator(
            progress = { progress }, modifier = Modifier.fillMaxWidth().height(6.dp),
            color = if (progress >= 1f) Green else Orange, trackColor = Orange.copy(alpha = 0.16f),
            strokeCap = StrokeCap.Round, drawStopIndicator = {}
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { editing = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(stringResource(R.string.tp_goal_edit), fontSize = 12.sp)
            }
        }
    } else if (!editing) {
        Text(stringResource(R.string.tp_goal_none), color = Muted, fontSize = 12.sp)
        OutlinedButton(onClick = { editing = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
            Text(stringResource(R.string.tp_goal_add), fontSize = 12.sp)
        }
    }
    if (editing) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                weight, { v -> weight = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) },
                Modifier.weight(1.2f), singleLine = true,
                label = { Text(stringResource(R.string.tp_goal_weight), fontSize = 9.5.sp, maxLines = 2) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            OutlinedTextField(
                reps, { v -> reps = v.filter(Char::isDigit).take(3) },
                Modifier.weight(0.8f), singleLine = true,
                label = { Text(stringResource(R.string.tp_goal_reps), fontSize = 10.sp, maxLines = 1) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            OutlinedTextField(
                sets, { v -> sets = v.filter(Char::isDigit).take(2) },
                Modifier.weight(0.8f), singleLine = true,
                label = { Text(stringResource(R.string.tp_goal_sets), fontSize = 10.sp, maxLines = 1) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
        }
        val w = weight.trim().replace(',', '.').toDoubleOrNull() ?: 0.0
        val r = reps.toIntOrNull() ?: 0
        val s = sets.toIntOrNull() ?: 0
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    onSave(ExerciseGoal(exercise, w, r.coerceAtLeast(1), s.coerceAtLeast(1)))
                    editing = false
                },
                enabled = r in 1..100 && s in 1..20,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) { Text(stringResource(R.string.common_save), fontSize = 12.sp) }
            OutlinedButton(
                onClick = { editing = false },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) { Text(stringResource(R.string.common_cancel), fontSize = 12.sp) }
            if (goal != null) TextButton(onClick = { onSave(null); editing = false }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(stringResource(R.string.tp_goal_remove), color = Warn, fontSize = 12.sp)
            }
        }
        Text(stringResource(R.string.tp_goal_weight_hint), color = Muted, fontSize = 10.sp)
    }
}

/** AI plan builder: collects goal, days, split and equipment, calls the AI once and previews routines. */
@Composable
fun AiPlanDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasKey = remember { AiConfig.read(ctx).hasKey }
    var goal by rememberSaveable { mutableIntStateOf(0) }
    var days by rememberSaveable { mutableIntStateOf(3) }
    var split by rememberSaveable { mutableIntStateOf(0) }
    var equipment by rememberSaveable { mutableIntStateOf(0) }
    var notes by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<List<AiPlanRoutine>?>(null) }
    val goalLabels = listOf(
        R.string.tp_plan_goal_muscle, R.string.tp_plan_goal_strength, R.string.tp_plan_goal_fat, R.string.tp_plan_goal_fitness
    )
    val splitLabels = listOf(R.string.tp_plan_split_full, R.string.tp_plan_split_ppl, R.string.tp_plan_split_ul)
    val eqLabels = listOf(R.string.tp_plan_eq_gym, R.string.tp_plan_eq_db, R.string.tp_plan_eq_home)

    fun generate() {
        if (loading) return
        loading = true; error = null
        scope.launch {
            try {
                val plan = vm.aiTrainingPlan(
                    AiPlanRequest(
                        goal = ctx.getString(goalLabels[goal]), daysPerWeek = days,
                        split = ctx.getString(splitLabels[split]), equipment = ctx.getString(eqLabels[equipment]),
                        notes = notes.trim()
                    )
                )
                if (plan.isEmpty()) error = ctx.getString(R.string.tp_plan_empty) else result = plan
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = vm.aiErrorText(e)
            } finally {
                loading = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text(stringResource(R.string.tp_plan_title), maxLines = 2) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val plan = result
                if (plan != null) {
                    Text(stringResource(R.string.tp_plan_preview, plan.size), color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    plan.forEach { r ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(r.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(planDaysText(r.days), color = Orange, fontSize = 11.sp)
                            r.items.lines().forEach { line -> Text(" • $line", fontSize = 12.sp) }
                        }
                        HorizontalDivider()
                    }
                    Text(stringResource(R.string.tp_plan_ai_note), color = Muted, fontSize = 10.5.sp)
                } else {
                    if (!hasKey) Text(stringResource(R.string.tp_ai_missing), color = Warn, fontSize = 12.sp)
                    Text(stringResource(R.string.tp_plan_goal), color = Muted, fontSize = 11.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        goalLabels.forEachIndexed { i, label ->
                            FilterChip(selected = goal == i, onClick = { goal = i }, label = { Text(stringResource(label), fontSize = 12.sp) })
                        }
                    }
                    Text(stringResource(R.string.tp_plan_days), color = Muted, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (2..6).forEach { d ->
                            FilterChip(selected = days == d, onClick = { days = d }, label = { Text("$d", fontSize = 12.sp) })
                        }
                    }
                    Text(stringResource(R.string.tp_plan_split), color = Muted, fontSize = 11.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        splitLabels.forEachIndexed { i, label ->
                            FilterChip(selected = split == i, onClick = { split = i }, label = { Text(stringResource(label), fontSize = 12.sp) })
                        }
                    }
                    Text(stringResource(R.string.tp_plan_equipment), color = Muted, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        eqLabels.forEachIndexed { i, label ->
                            FilterChip(selected = equipment == i, onClick = { equipment = i }, label = { Text(stringResource(label), fontSize = 12.sp) })
                        }
                    }
                    OutlinedTextField(
                        notes, { notes = it.take(800) }, Modifier.fillMaxWidth(), minLines = 3,
                        label = { Text(stringResource(R.string.tp_plan_notes), fontSize = 12.sp) }
                    )
                    if (loading) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Orange)
                            Text(stringResource(R.string.tp_plan_generating), color = Muted, fontSize = 12.sp)
                        }
                    }
                    error?.let { Text(it, color = Warn, fontSize = 12.sp) }
                    Text(stringResource(R.string.tp_plan_ai_note), color = Muted, fontSize = 10.5.sp)
                }
            }
        },
        confirmButton = {
            val plan = result
            if (plan != null) {
                Button(onClick = { vm.saveAiPlan(plan); onDismiss() }) {
                    Text(stringResource(R.string.tp_plan_save))
                }
            } else {
                Button(onClick = { generate() }, enabled = hasKey && !loading) {
                    Text(stringResource(if (loading) R.string.tp_plan_generating else R.string.tp_plan_generate))
                }
            }
        },
        dismissButton = {
            if (result != null) TextButton(onClick = { result = null; error = null }, enabled = !loading) {
                Text(stringResource(R.string.tp_plan_back))
            } else TextButton(onClick = onDismiss, enabled = !loading) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

/** One-shot AI analysis of the logged training with local facts; opens automatically. */
@Composable
fun AiAnalysisDialog(vm: MainViewModel, onDismiss: () -> Unit, onAskCoach: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf<String?>(null) }
    fun run() {
        loading = true; error = null
        scope.launch {
            try {
                val out = vm.aiTrainingAnalysis()
                if (out.isBlank()) error = ctx.getString(R.string.data_ai_empty_answer) else text = out
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = vm.aiErrorText(e)
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(Unit) { run() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tp_analysis_title), maxLines = 2) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Orange)
                        Text(stringResource(R.string.tp_analysis_running), color = Muted, fontSize = 12.sp)
                    }
                }
                error?.let { Text(it, color = Warn, fontSize = 13.sp) }
                text?.let { Text(formatMarkdown(it), fontSize = 14.sp) }
                Text(stringResource(R.string.tp_analysis_note), color = Muted, fontSize = 10.5.sp)
            }
        },
        confirmButton = {
            if (text != null) Button(onClick = { onDismiss(); onAskCoach() }) { Text(stringResource(R.string.tp_analysis_ask)) }
            else if (error != null) Button(onClick = { run() }) { Text(stringResource(R.string.common_retry)) }
            else Button(onClick = {}, enabled = false) { Text(stringResource(R.string.tp_analysis_title)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } }
    )
}
