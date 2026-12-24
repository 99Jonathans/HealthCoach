package com.example.healthcoach.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.data.DataIssue
import com.example.healthcoach.data.MinAction
import com.example.healthcoach.data.Workout
import com.example.healthcoach.deleteFoodShortcut
import com.example.healthcoach.dismissDataIssue
import com.example.healthcoach.resolveDataIssue
import com.example.healthcoach.saveMinimumDay
import kotlin.math.abs

internal fun minActionLabel(action: MinAction): Int = when (action) {
    MinAction.MEAL -> R.string.x_min_action_meal
    MinAction.WATER_HALF -> R.string.x_min_action_water
    MinAction.MOVE_10 -> R.string.x_min_action_move
    MinAction.SLEEP_6 -> R.string.x_min_action_sleep
}

/** Settings card: choose the small actions that make a day a kept "minimum day". */
@Composable
fun MinimumDaySettingsCard(vm: MainViewModel) {
    val picked by vm.minimumDay.collectAsStateWithLifecycle()
    AppCard(stringResource(R.string.x_min_title), Blue) {
        Text(stringResource(R.string.x_min_settings_note), color = Muted, fontSize = 12.sp)
        MinAction.values().forEach { action ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = action in picked,
                    onCheckedChange = { on ->
                        val next = if (on) picked + action else picked - action
                        vm.saveMinimumDay(next)
                    }
                )
                Text(stringResource(minActionLabel(action)), Modifier.weight(1f), fontSize = 14.sp)
            }
        }
        if (picked.isEmpty()) Text(stringResource(R.string.x_min_off), color = Muted, fontSize = 12.sp)
    }
}

/** Settings card: saved one-phrase foods, logged locally from chat or voice. */
@Composable
fun FoodShortcutsCard(vm: MainViewModel) {
    val shortcuts by vm.foodShortcuts.collectAsStateWithLifecycle()
    AppCard(stringResource(R.string.x_shortcut_title), Green) {
        Text(stringResource(R.string.x_shortcut_note), color = Muted, fontSize = 12.sp)
        if (shortcuts.isEmpty()) {
            Text(stringResource(R.string.x_shortcut_empty), color = Muted, fontSize = 12.sp)
        } else {
            shortcuts.forEachIndexed { index, s ->
                if (index > 0) HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.phrase, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            stringResource(R.string.x_shortcut_use_hint, s.phrase) + " · " + s.name + " · " + s.kcal + " kcal",
                            color = Muted, fontSize = 11.sp
                        )
                    }
                    TextButton(onClick = { vm.deleteFoodShortcut(s.id) }) {
                        Text(stringResource(R.string.common_delete), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/** Review dialog for suspicious rows; deletion and hiding both refresh the warning card. */
@Composable
fun DataCheckDialog(vm: MainViewModel, issues: List<DataIssue>, workouts: List<Workout>, onDismiss: () -> Unit) {
    var confirm by remember { mutableStateOf<DataIssue?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.x_check_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                issues.forEach { issue ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        when (issue.kind) {
                            "weight_jump" -> {
                                val fromHealthConnect = issue.source == "health_connect"
                                Text(stringResource(R.string.x_check_weight_title), fontWeight = FontWeight.SemiBold)
                                Text(stringResource(R.string.x_check_weight_text, abs(issue.value), issue.date), fontSize = 13.sp)
                                if (fromHealthConnect) {
                                    Text(stringResource(R.string.x_check_weight_hc), color = Muted, fontSize = 12.sp)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!fromHealthConnect) {
                                        OutlinedButton(onClick = { confirm = issue }) {
                                            Text(stringResource(R.string.x_check_delete_weight), fontSize = 12.sp)
                                        }
                                    }
                                    TextButton(onClick = { vm.dismissDataIssue(issue.id) }) {
                                        Text(stringResource(R.string.x_check_hide), fontSize = 12.sp)
                                    }
                                }
                            }
                            "duplicate_workout" -> {
                                val name = workouts.firstOrNull { it.id == issue.rowId }?.name ?: "?"
                                Text(stringResource(R.string.x_check_dup_title), fontWeight = FontWeight.SemiBold)
                                Text(stringResource(R.string.x_check_dup_text, name, issue.date), fontSize = 13.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { confirm = issue }) {
                                        Text(stringResource(R.string.x_check_delete_workout), fontSize = 12.sp)
                                    }
                                    TextButton(onClick = { vm.dismissDataIssue(issue.id) }) {
                                        Text(stringResource(R.string.x_check_hide), fontSize = 12.sp)
                                    }
                                }
                            }
                            else -> {
                                Text(stringResource(R.string.x_check_zero_title), fontWeight = FontWeight.SemiBold)
                                Text(stringResource(R.string.x_check_zero_text, issue.date), fontSize = 13.sp)
                                TextButton(onClick = { vm.dismissDataIssue(issue.id) }) {
                                    Text(stringResource(R.string.x_check_hide), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    if (issue != issues.last()) HorizontalDivider()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        }
    )
    confirm?.let { issue ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.x_check_confirm_title)) },
            text = { Text(stringResource(R.string.x_check_confirm_text)) },
            confirmButton = {
                TextButton(onClick = { vm.resolveDataIssue(issue); confirm = null }) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }
}
