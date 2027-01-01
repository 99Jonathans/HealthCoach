package com.example.healthcoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.data.LivePr
import com.example.healthcoach.data.LiveSessionSummary
import com.example.healthcoach.data.LiveWorkoutSnapshot
import com.example.healthcoach.data.MuscleGroup
import com.example.healthcoach.data.Routine
import com.example.healthcoach.data.TrainingInsights
import com.example.healthcoach.data.Workout
import com.example.healthcoach.data.fmtW
import com.example.healthcoach.data.formatWeight
import com.example.healthcoach.data.liveSetCount
import com.example.healthcoach.data.routineEstimatedMinutes
import com.example.healthcoach.data.routineExerciseNames
import com.example.healthcoach.data.routineWorkingSetCount
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

enum class TrainingSection { START, HISTORY, ANALYTICS, TOOLS }

@Composable
fun trainingMuscleLabel(g: MuscleGroup): String = stringResource(
    when (g) {
        MuscleGroup.CHEST -> R.string.muscle_group_chest
        MuscleGroup.BACK -> R.string.muscle_group_back
        MuscleGroup.LEGS -> R.string.muscle_group_legs
        MuscleGroup.SHOULDERS -> R.string.muscle_group_shoulders
        MuscleGroup.ARMS -> R.string.muscle_group_arms
        MuscleGroup.CORE -> R.string.muscle_group_core
    }
)

fun trainingMuscleColor(g: MuscleGroup): Color = when (g) {
    MuscleGroup.CHEST -> Pink
    MuscleGroup.BACK -> Blue
    MuscleGroup.LEGS -> Orange
    MuscleGroup.SHOULDERS -> Purple
    MuscleGroup.ARMS -> Green
    MuscleGroup.CORE -> Gold
}

/** Four clear sections: Start, History, Progress and Tools. */
@Composable
fun TrainingSectionBar(selected: TrainingSection, onSelect: (TrainingSection) -> Unit) {
    val tabs = listOf(
        TrainingSection.START to R.string.t5_tab_start,
        TrainingSection.HISTORY to R.string.t5_tab_history,
        TrainingSection.ANALYTICS to R.string.t5_tab_analytics,
        TrainingSection.TOOLS to R.string.t5_tab_tools
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Surf2.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, Line.copy(alpha = 0.6f))
    ) {
        Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            tabs.forEach { (section, label) ->
                val active = selected == section
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) Orange else Color.Transparent)
                        .semantics { role = Role.Tab; this.selected = active }
                        .clickable { if (!active) onSelect(section) }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        stringResource(label),
                        color = if (active) Color.Black else Muted,
                        fontSize = 12.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun TrainingSectionHeader(
    title: String, accent: Color = Orange,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).height(13.dp).background(accent, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(8.dp))
        Text(
            title.uppercase(Locale.ROOT),
            Modifier.weight(1f),
            color = accent,
            style = MaterialTheme.typography.labelSmall
        )
        actions()
    }
}

/** Banner for an unfinished live workout so it can be resumed with one tap. */
@Composable
fun ActiveWorkoutBanner(
    snapshot: LiveWorkoutSnapshot,
    elapsedSec: Int,
    onResume: () -> Unit,
    onDiscard: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp, Green.copy(alpha = 0.32f))
    ) {
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(Green.copy(alpha = 0.18f), Surf, Surf)))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(38.dp).background(Green.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Filled.FitnessCenter, null, tint = Green, modifier = Modifier.size(19.dp)) }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(7.dp).background(Green, CircleShape))
                        Text(stringResource(R.string.t5_active_title), color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        snapshot.name.ifBlank { stringResource(R.string.live_default_name) },
                        fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    val sets = liveSetCount(snapshot.exercises)
                    Text(
                        stringResource(R.string.t5_active_sets, sets) + " · " +
                            stringResource(R.string.t5_active_elapsed, "%d:%02d".format(elapsedSec / 60, elapsedSec % 60)),
                        color = Muted, fontSize = 11.5.sp
                    )
                }
                FilledTonalButton(
                    onClick = onResume,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(stringResource(R.string.t5_active_resume), fontSize = 12.sp, maxLines = 1)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.t5_live_finish_hint),
                    Modifier.weight(1f), color = Muted, fontSize = 11.sp
                )
                TextButton(onClick = onDiscard, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(stringResource(R.string.t5_active_discard), color = Warn, fontSize = 11.sp)
                }
            }
        }
    }
}

/** Friendly card when the user has no routines yet. */
@Composable
fun RoutinesEmptyCard(onTemplates: () -> Unit, onCreateRoutine: () -> Unit) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(48.dp).background(Orange.copy(alpha = 0.14f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.FitnessCenter, null, tint = Orange, modifier = Modifier.size(24.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.t5_routines_empty_title), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(stringResource(R.string.t5_routines_empty_text), color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onTemplates, modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp), shape = RoundedCornerShape(13.dp)
            ) { Text(stringResource(R.string.t5_routine_use_template), fontSize = 12.sp, maxLines = 1) }
            OutlinedButton(
                onClick = onCreateRoutine, modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp), shape = RoundedCornerShape(13.dp)
            ) { Text(stringResource(R.string.t5_routine_create), fontSize = 12.sp, maxLines = 1) }
        }
    }
}

/** Rich routine card with exercise preview, duration estimate, last time and a compact action menu. */
@Composable
fun RoutineCard(
    routine: Routine, index: Int, total: Int,
    days: Set<Int>, dayLabels: List<String>, lastWorkout: Workout?,
    supersets: Int = 0,
    onStart: () -> Unit, onPlan: () -> Unit, onEdit: () -> Unit, onDuplicate: () -> Unit,
    onMoveUp: () -> Unit, onMoveDown: () -> Unit, onDelete: () -> Unit
) {
    val accents = listOf(Orange, Green, Blue, Purple, Gold, Pink)
    val accent = accents[index % accents.size]
    var menu by remember { mutableStateOf(false) }
    val names = remember(routine.items) { routineExerciseNames(routine.items) }
    val count = names.size
    val minutes = remember(routine.items) { routineEstimatedMinutes(routine.items) }
    val workingSets = remember(routine.items) { routineWorkingSetCount(routine.items) }
    androidx.compose.material3.Card(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp, Line.copy(alpha = 0.9f))
    ) {
        Column(
            Modifier.fillMaxWidth().background(CardGradient).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(38.dp).background(accent.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) { Text("${index + 1}", color = accent, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                Column(Modifier.weight(1f)) {
                    Text(
                        routine.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        pluralStringResource(R.plurals.train_exercises_count, count, count) +
                            (if (minutes > 0) " · " + stringResource(R.string.t5_routine_estimated, minutes) else "") +
                            (if (workingSets > 0) " · " + stringResource(R.string.t5_routine_sets, workingSets) else "") +
                            (if (supersets > 0) " · " + pluralStringResource(R.plurals.t6_routine_supersets, supersets, supersets) else ""),
                        color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.MoreVert, stringResource(R.string.t5_routine_more), tint = Muted)
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.t5_routine_plan)) },
                            onClick = { menu = false; onPlan() }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.t5_routine_edit)) },
                            leadingIcon = { Icon(Icons.Filled.Edit, null, Modifier.size(18.dp)) },
                            onClick = { menu = false; onEdit() }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.t5_routine_duplicate)) },
                            leadingIcon = { Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp)) },
                            onClick = { menu = false; onDuplicate() }
                        )
                        if (index > 0) DropdownMenuItem(
                            text = { Text(stringResource(R.string.t5_routine_move_up)) },
                            leadingIcon = { Icon(Icons.Filled.KeyboardArrowUp, null, Modifier.size(18.dp)) },
                            onClick = { menu = false; onMoveUp() }
                        )
                        if (index < total - 1) DropdownMenuItem(
                            text = { Text(stringResource(R.string.t5_routine_move_down)) },
                            leadingIcon = { Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(18.dp)) },
                            onClick = { menu = false; onMoveDown() }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.t5_routine_delete), color = Warn) },
                            leadingIcon = { Icon(Icons.Filled.Delete, null, Modifier.size(18.dp), tint = Warn) },
                            onClick = { menu = false; onDelete() }
                        )
                    }
                }
            }
            if (names.isNotEmpty()) {
                Text(
                    names.take(3).joinToString(" · ") + if (names.size > 3) "  +${names.size - 3}" else "",
                    color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    lineHeight = 16.sp
                )
            }
            if (days.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    days.sorted().forEach { d ->
                        Surface(shape = RoundedCornerShape(8.dp), color = accent.copy(alpha = 0.14f)) {
                            Text(
                                dayLabels.getOrElse(d - 1) { d.toString() },
                                Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                color = accent, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (lastWorkout != null) stringResource(
                        R.string.t5_routine_last, formatIsoDate(lastWorkout.date, "MMMd")
                    ) else stringResource(R.string.t5_routine_never),
                    Modifier.weight(1f), color = Muted, fontSize = 11.5.sp, maxLines = 1
                )
                Button(
                    onClick = onStart,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                    shape = RoundedCornerShape(13.dp)
                ) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.t5_routine_start), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Repeat the last workout with one tap. */
@Composable
fun RepeatLastCard(lastWorkout: Workout, accent: Color = Green, onRepeat: () -> Unit) {
    androidx.compose.material3.Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onRepeat),
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp, Line.copy(alpha = 0.9f))
    ) {
        Row(
            Modifier.fillMaxWidth().background(CardGradient).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier.size(36.dp).background(accent.copy(alpha = 0.15f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.ContentCopy, null, tint = accent, modifier = Modifier.size(18.dp)) }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.t5_repeat_title), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    stringResource(
                        R.string.t5_repeat_sub, lastWorkout.name, formatIsoDate(lastWorkout.date, "MMMd")
                    ),
                    color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Icon(Icons.Filled.PlayArrow, null, tint = accent, modifier = Modifier.size(22.dp))
        }
    }
}

/** Compact preview of the most recent sessions; "Show all" switches to the history tab. */
@Composable
fun RecentWorkoutsCard(
    workouts: List<Workout>, volumeOf: (Workout) -> Int, unit: String = "kg",
    onOpenAll: () -> Unit
) {
    if (workouts.isEmpty()) return
    AppCard(
        title = stringResource(R.string.t5_recent_title), accent = Blue,
        trailing = {
            TextButton(onClick = onOpenAll, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(stringResource(R.string.t5_recent_all), fontSize = 12.sp)
            }
        }
    ) {
        workouts.take(3).forEachIndexed { i, w ->
            if (i > 0) HorizontalDivider(color = Line.copy(alpha = 0.6f))
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpenAll).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier.size(36.dp).background(Blue.copy(alpha = 0.13f), RoundedCornerShape(11.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        dayOfMonth(w.date), color = Blue, fontSize = 13.sp, fontWeight = FontWeight.Bold
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(w.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        formatIsoDate(w.date, "MMMd") +
                            (if (w.durationMin > 0) " · " + w.durationMin + " min" else "") +
                            (if (volumeOf(w) > 0) " · %,d %s".format(volumeOf(w), unit) else ""),
                        color = Muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun dayOfMonth(date: String): String =
    runCatching { LocalDate.parse(date).dayOfMonth.toString() }.getOrDefault("–")

/** All-round progress card with six key metrics and highlights. */
@Composable
fun TrainingInsightsCard(insights: TrainingInsights, unit: String, accent: Color = Orange) {
    AppCard(title = stringResource(R.string.t5_insights_title), accent = accent) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.t5_insights_28), color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.t5_insights_sessions_28, insights.sessions28), color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        val durationText = if (insights.avgDurationMin > 0) stringResource(R.string.t5_insights_duration_value, insights.avgDurationMin) else "—"
        val setsText = if (insights.avgSetsPerSession > 0) String.format(Locale.getDefault(), "%.1f", insights.avgSetsPerSession) else "—"
        val rpeText = insights.avgRpe?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "—"
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InsightTile(
                stringResource(R.string.t5_insights_consistency),
                "${insights.activeDays28}/28", "${insights.consistencyPct} %", Green, Modifier.weight(1f)
            )
            InsightTile(stringResource(R.string.t5_insights_avg_duration), durationText, null, Blue, Modifier.weight(1f))
            InsightTile(stringResource(R.string.t5_insights_avg_rpe), rpeText, null, Purple, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InsightTile(stringResource(R.string.t5_insights_avg_sets), setsText, null, Orange, Modifier.weight(1f))
            InsightTile(stringResource(R.string.t5_insights_prs), "${insights.prCount}", null, Gold, Modifier.weight(1f))
            InsightTile(stringResource(R.string.tp_hero_sets), "${insights.totalWorkingSets}", null, Blue, Modifier.weight(1f))
        }
        if (insights.bestWeekVolumeKg > 0) {
            Text(
                stringResource(R.string.t5_insights_best_week, "%,d %s".format(insights.bestWeekVolumeKg, unit)),
                color = Muted, fontSize = 11.5.sp
            )
        }
        insights.busiestWeekday?.let { day ->
            Text(
                stringResource(R.string.t5_insights_busiest_day, weekdayLabel(day)),
                color = Muted, fontSize = 11.5.sp
            )
        }
        if (insights.mostImproved != null || insights.topLift != null) {
            HorizontalDivider(color = Line.copy(alpha = 0.6f))
            insights.mostImproved?.let { t ->
                HighlightRow(
                    label = stringResource(R.string.t5_insights_most_improved),
                    value = stringResource(
                        R.string.t5_insights_change, String.format(Locale.getDefault(), "+%.1f", t.changePct)
                    ) + " · " + t.name,
                    color = Green
                )
            }
            insights.topLift?.let { h ->
                HighlightRow(
                    label = stringResource(R.string.t5_insights_top_lift),
                    value = h.name + " · " + stringResource(
                        R.string.t5_insights_best_weight, fmtW((h.bestE1rm * 10).roundToInt() / 10.0), unit
                    ),
                    color = Gold
                )
            }
        } else {
            Text(stringResource(R.string.t5_insights_none), color = Muted, fontSize = 11.5.sp)
        }
    }
}

@Composable
private fun InsightTile(label: String, value: String, sub: String?, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Surf2.copy(alpha = 0.5f)).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(label, color = Muted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = color, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        if (sub != null) Text(sub, color = Muted, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun HighlightRow(label: String, value: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Text(label, color = Muted, fontSize = 11.5.sp)
        Text(
            value, Modifier.weight(1f), color = color, fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}

/** Post-workout summary: stats, new records, muscle groups and exercises. */
@Composable
fun WorkoutCompleteDialog(
    summary: LiveSessionSummary,
    onDismiss: () -> Unit,
    onOpenHistory: () -> Unit
) {
    val unit = summary.unit
    val shownVolume = if (unit == "lb") (summary.volumeKg * 2.20462262).roundToInt() else summary.volumeKg
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Star, null, tint = Gold, modifier = Modifier.size(24.dp))
                Text(stringResource(R.string.t5_complete_title), maxLines = 2)
            }
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(stringResource(R.string.t5_complete_sub), color = Muted, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InsighStatTile(
                        stringResource(R.string.t5_complete_time),
                        stringResource(R.string.t5_complete_minutes, summary.minutes), Orange, Modifier.weight(1f)
                    )
                    InsighStatTile(
                        stringResource(R.string.t5_complete_sets),
                        "${summary.workingSets}" +
                            if (summary.warmupSets > 0) " +${summary.warmupSets}" else "",
                        Green, Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InsighStatTile(
                        stringResource(R.string.t5_complete_volume),
                        if (shownVolume > 0) stringResource(R.string.t5_complete_volume_value, shownVolume, unit) else "—",
                        Purple, Modifier.weight(1f)
                    )
                    InsighStatTile(
                        stringResource(R.string.t5_complete_reps),
                        "${summary.totalReps}", Blue, Modifier.weight(1f)
                    )
                }
                if (summary.warmupSets > 0) {
                    Text(stringResource(R.string.t5_complete_warmup, summary.warmupSets), color = Muted, fontSize = 11.sp)
                }
                if (summary.prs.isNotEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().background(Gold.copy(alpha = 0.12f), RoundedCornerShape(14.dp)).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            stringResource(R.string.t5_complete_prs),
                            color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold
                        )
                        summary.prs.forEach { pr -> Text(prText(pr, unit), color = TextPrimary, fontSize = 12.sp) }
                    }
                } else {
                    Text(stringResource(R.string.t5_complete_no_prs), color = Muted, fontSize = 12.sp)
                }
                if (summary.muscleGroups.isNotEmpty()) {
                    Text(stringResource(R.string.t5_complete_muscles), color = Muted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        summary.muscleGroups.forEach { g ->
                            val color = trainingMuscleColor(g)
                            Surface(shape = RoundedCornerShape(9.dp), color = color.copy(alpha = 0.14f)) {
                                Text(
                                    trainingMuscleLabel(g), Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
                if (summary.exercises.isNotEmpty()) {
                    HorizontalDivider(color = Line.copy(alpha = 0.6f))
                    Text(stringResource(R.string.t5_complete_exercises), color = Muted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    summary.exercises.forEach { (name, sets) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f), fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                            Text(
                                stringResource(R.string.t5_complete_exercise_sets, sets),
                                color = Muted, fontSize = 11.5.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onOpenHistory() }) { Text(stringResource(R.string.t5_complete_history)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.t5_complete_done)) }
        }
    )
}

@Composable
private fun InsighStatTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Surf2.copy(alpha = 0.5f)).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, color = Muted, fontSize = 10.5.sp, maxLines = 1)
        Text(value, color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun prText(pr: LivePr, unit: String): String = when (pr.kind) {
    "e1rm" -> stringResource(
        R.string.t5_complete_pr_e1rm, pr.exercise,
        fmtW(((pr.weightKg * (1.0 + pr.reps / 30.0)) * 10).roundToInt() / 10.0), unit
    )
    "reps" -> stringResource(R.string.t5_complete_pr_reps, pr.exercise, pr.reps)
    else -> {
        val shownVolume = if (unit == "lb") (pr.volumeKg * 2.20462262).roundToInt() else pr.volumeKg
        stringResource(R.string.t5_complete_pr_volume, pr.exercise, shownVolume, unit)
    }
}
