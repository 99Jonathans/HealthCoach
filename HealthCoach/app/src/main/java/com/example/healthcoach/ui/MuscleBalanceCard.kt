package com.example.healthcoach.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.data.MuscleBalance
import com.example.healthcoach.data.MuscleGroup
import com.example.healthcoach.data.Workout
import com.example.healthcoach.data.WorkoutSet
import com.example.healthcoach.data.weeklyMuscleBalance
import java.time.LocalDate

@Composable
private fun muscleGroupLabel(g: MuscleGroup): String = stringResource(
    when (g) {
        MuscleGroup.CHEST -> R.string.muscle_group_chest
        MuscleGroup.BACK -> R.string.muscle_group_back
        MuscleGroup.LEGS -> R.string.muscle_group_legs
        MuscleGroup.SHOULDERS -> R.string.muscle_group_shoulders
        MuscleGroup.ARMS -> R.string.muscle_group_arms
        MuscleGroup.CORE -> R.string.muscle_group_core
    }
)

@Composable
private fun muscleGroupColor(g: MuscleGroup): Color = when (g) {
    MuscleGroup.CHEST -> Pink
    MuscleGroup.BACK -> Blue
    MuscleGroup.LEGS -> Orange
    MuscleGroup.SHOULDERS -> Purple
    MuscleGroup.ARMS -> Green
    MuscleGroup.CORE -> Gold
}

/**
 * Compact card with the weekly hard sets per muscle group: bars relative to the busiest group,
 * missing groups and unusually high volume at a glance, plus a suggested focus for the rest of the week.
 */
@Composable
fun MuscleBalanceCard(
    workouts: List<Workout>,
    setsByWorkout: Map<Long, List<WorkoutSet>>,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now()
) {
    val balance: MuscleBalance = remember(workouts, setsByWorkout, today) {
        weeklyMuscleBalance(workouts, setsByWorkout, today)
    }
    AppCard(stringResource(R.string.muscle_title), Purple, modifier = modifier) {
        if (!balance.hasData) {
            Text(stringResource(R.string.muscle_empty), color = Muted, fontSize = 13.sp)
            return@AppCard
        }
        val maxSets = balance.groups.maxOfOrNull { it.sets }?.coerceAtLeast(1) ?: 1
        Text(stringResource(R.string.muscle_total, balance.totalSets), color = Muted, fontSize = 12.sp)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            balance.groups.forEach { g ->
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        muscleGroupLabel(g.group),
                        fontSize = 13.sp,
                        fontWeight = if (g.sets > 0) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (g.sets > 0) Color.Unspecified else Muted,
                        modifier = Modifier.width(86.dp)
                    )
                    LinearProgressIndicator(
                        progress = { g.sets.toFloat() / maxSets.toFloat() },
                        modifier = Modifier.weight(1f).height(8.dp),
                        color = if (g.sets == 0) Muted.copy(alpha = 0.35f) else muscleGroupColor(g.group),
                        trackColor = Line.copy(alpha = 0.4f),
                        strokeCap = StrokeCap.Round,
                        drawStopIndicator = {}
                    )
                    Text(
                        stringResource(R.string.t2_muscle_sets_target, g.sets, g.target),
                        fontSize = 12.sp,
                        color = if (g.sets == 0) Orange else Muted,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(64.dp)
                    )
                }
                // Which logged exercises were counted for this group (transparency for the mapping).
                if (g.exercises.isNotEmpty()) {
                    Text(
                        stringResource(R.string.t2_muscle_counted, g.exercises.joinToString(", ")),
                        color = Muted, fontSize = 10.5.sp,
                        modifier = Modifier.padding(start = 94.dp)
                    )
                }
            }
        }
        if (balance.unmapped.isNotEmpty()) {
            Text(
                stringResource(R.string.r2_muscle_unmapped, balance.unmapped.joinToString(", ")),
                color = Muted, fontSize = 10.5.sp
            )
        }
        // Labels are resolved here because joinToString/let-lambdas are not composable contexts for map().
        val untrainedNames = balance.untrained.map { muscleGroupLabel(it) }.joinToString(", ")
        val highNames = balance.highVolume.map { muscleGroupLabel(it) }.joinToString(", ")
        val focusName = balance.focus?.let { muscleGroupLabel(it) }
        if (untrainedNames.isNotEmpty()) {
            Text(
                stringResource(R.string.muscle_hint_untrained, untrainedNames),
                color = Orange, fontSize = 12.sp
            )
        }
        if (highNames.isNotEmpty()) {
            Text(
                stringResource(R.string.muscle_hint_high, highNames),
                color = Purple, fontSize = 12.sp
            )
        }
        if (focusName != null) {
            Text(
                stringResource(R.string.muscle_hint_focus, focusName),
                color = Green, fontSize = 12.sp, fontWeight = FontWeight.Medium
            )
        } else {
            Text(stringResource(R.string.muscle_hint_balanced), color = Green, fontSize = 12.sp)
        }
        Text(stringResource(R.string.t2_muscle_sets_legend), color = Muted, fontSize = 10.5.sp)
        Text(stringResource(R.string.muscle_hint_note), color = Muted, fontSize = 10.5.sp)
    }
}
