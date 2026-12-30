package com.example.healthcoach.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R

@Composable
private fun GoalRow(label: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        Text(value, color = Blue, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

/** Settings card: step goal, sleep goal, workout goal per week and height (BMI). Tap a row to change it. */
@Composable
fun GoalsCard(vm: MainViewModel) {
    val stepGoal by vm.stepGoal.collectAsStateWithLifecycle()
    val sleepGoal by vm.sleepGoal.collectAsStateWithLifecycle()
    val height by vm.heightCm.collectAsStateWithLifecycle()
    val workoutGoal by vm.workoutGoal.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }

    AppCard(stringResource(R.string.set_goals_title), Blue) {
        GoalRow(stringResource(R.string.set_goal_steps), "%,d".format(stepGoal)) { editing = "steps" }
        GoalRow(stringResource(R.string.set_goal_sleep), hm(sleepGoal.toLong())) { editing = "sleep" }
        GoalRow(stringResource(R.string.set_goal_workouts), stringResource(R.string.set_goal_workouts_value, workoutGoal)) { editing = "workouts" }
        GoalRow(stringResource(R.string.set_goal_height), height?.let { "$it cm" } ?: stringResource(R.string.set_not_set)) { editing = "height" }
    }

    editing?.let { key ->
        val initial = when (key) {
            "steps" -> stepGoal.toString()
            "sleep" -> sleepGoal.toString()
            "workouts" -> workoutGoal.toString()
            else -> height?.toString() ?: ""
        }
        val min = when (key) { "steps" -> 1000; "sleep" -> 300; "workouts" -> 1; else -> 100 }
        val max = when (key) { "steps" -> 50000; "sleep" -> 720; "workouts" -> 14; else -> 250 }
        var v by rememberSaveable(key) { mutableStateOf(initial) }
        val n = v.trim().toIntOrNull()
        val valid = n != null && n in min..max
        val title = when (key) {
            "steps" -> R.string.set_goal_steps
            "sleep" -> R.string.set_goal_sleep
            "workouts" -> R.string.set_goal_workouts
            else -> R.string.set_goal_height
        }
        val label = when (key) {
            "steps" -> R.string.set_goal_steps_label
            "sleep" -> R.string.set_goal_sleep_label
            "workouts" -> R.string.set_goal_workouts_label
            else -> R.string.set_goal_height_label
        }
        val hint = when (key) {
            "steps" -> R.string.set_goal_steps_hint
            "sleep" -> R.string.set_goal_sleep_hint
            "workouts" -> R.string.set_goal_workouts_hint
            else -> R.string.set_goal_height_hint
        }
        AppSheet(
            title = stringResource(title), onDismiss = { editing = null },
            confirmEnabled = valid,
            onConfirm = {
                // Only valid values are saved; invalid input never wipes the stored goal.
                val value = n
                if (value != null && value in min..max) {
                    when (key) {
                        "steps" -> vm.saveStepGoal(value)
                        "sleep" -> vm.saveSleepGoal(value)
                        "workouts" -> vm.saveWorkoutGoal(value)
                        else -> vm.saveHeight(value)
                    }
                }
            }
        ) {
            NumField(stringResource(label), v, Modifier.fillMaxWidth()) { v = it }
            if (!valid && v.isNotBlank()) {
                Text(stringResource(R.string.t2_invalid_range, min, max), color = Warn, fontSize = 12.sp)
            } else {
                Text(stringResource(hint), color = Muted, fontSize = 12.sp)
            }
        }
    }
}
