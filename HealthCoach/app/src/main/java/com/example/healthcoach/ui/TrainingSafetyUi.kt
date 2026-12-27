package com.example.healthcoach.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.addTrainingFlag
import com.example.healthcoach.data.Routine

/** User report of pain or a missed lift; saved locally as a training flag. */
@Composable
fun TrainingSafetyDialog(vm: MainViewModel, knownExercises: List<String>, onDismiss: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf("stall") }
    var exercise by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.x_safety_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.x_safety_kind), fontSize = 12.sp, color = Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = kind == "stall", onClick = { kind = "stall" }, label = { Text(stringResource(R.string.x_safety_kind_stall), fontSize = 12.sp) })
                    FilterChip(selected = kind == "pain", onClick = { kind = "pain" }, label = { Text(stringResource(R.string.x_safety_kind_pain), fontSize = 12.sp) })
                }
                OutlinedTextField(
                    exercise, { exercise = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.x_safety_exercise), maxLines = 1) }
                )
                if (knownExercises.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        knownExercises.take(8).forEach { name ->
                            FilterChip(selected = exercise == name, onClick = { exercise = name }, label = { Text(name, fontSize = 11.sp) })
                        }
                    }
                }
                OutlinedTextField(
                    note, { note = it.take(200) }, Modifier.fillMaxWidth(), maxLines = 3,
                    label = { Text(stringResource(R.string.x_safety_note_label)) }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.addTrainingFlag(exercise, kind, note)
                onDismiss()
            }, enabled = exercise.isNotBlank()) { Text(stringResource(R.string.x_safety_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}

/** Picks a routine to copy as a lighter week (about 70 % of the weight). */
@Composable
fun LighterRoutineDialog(routines: List<Routine>, onPick: (Routine) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.x_safety_lighter_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.x_safety_lighter_note), fontSize = 13.sp)
                if (routines.isEmpty()) {
                    Text(stringResource(R.string.train_routines_empty), fontSize = 13.sp, color = Muted)
                } else {
                    Text(stringResource(R.string.x_safety_pick_routine), fontSize = 12.sp, color = Muted)
                    routines.forEach { r ->
                        OutlinedButton(onClick = { onPick(r) }, Modifier.fillMaxWidth()) {
                            Text(r.name, fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } }
    )
}
