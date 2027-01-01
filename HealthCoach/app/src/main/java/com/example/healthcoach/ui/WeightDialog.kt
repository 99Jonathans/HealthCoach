package com.example.healthcoach.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.healthcoach.R

@Composable
fun WeightDialog(onDismiss: () -> Unit, onSave: (Double, Double?, Double?) -> Unit) {
    var w by rememberSaveable { mutableStateOf("") }
    var f by rememberSaveable { mutableStateOf("") }
    var m by rememberSaveable { mutableStateOf("") }
    fun num(s: String) = s.replace(',', '.').toDoubleOrNull()
    val kg = num(w)
    val fat = num(f)
    val muscle = num(m)
    val valid = kg != null && kg in 20.0..400.0 && (f.isEmpty() || (fat != null && fat in 2.0..70.0)) &&
        (m.isEmpty() || (muscle != null && muscle in 5.0..100.0))
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    AppSheet(
        title = stringResource(R.string.weight_add_title), onDismiss = onDismiss, confirmEnabled = valid,
        onConfirm = { onSave(kg!!, if (f.isEmpty()) null else fat, if (m.isEmpty()) null else muscle) }
    ) {
        OutlinedTextField(
            w, { w = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.weight_kg)) }, singleLine = true, keyboardOptions = decimal
        )
        OutlinedTextField(
            f, { f = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(5) }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.weight_fat_optional)) }, singleLine = true, keyboardOptions = decimal
        )
        OutlinedTextField(
            m, { m = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(5) }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.weight_muscle_optional)) }, singleLine = true, keyboardOptions = decimal
        )
    }
}

/** Set or clear a goal weight (kg). */
@Composable
fun WeightGoalDialog(initial: Double?, onDismiss: () -> Unit, onSave: (Double?) -> Unit) {
    var w by rememberSaveable { mutableStateOf(initial?.let { "%.1f".format(it) } ?: "") }
    fun num(s: String) = s.replace(',', '.').toDoubleOrNull()
    val kg = num(w)
    val valid = kg != null && kg in 30.0..400.0
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    AppSheet(
        title = stringResource(R.string.health_goal_dialog_title), onDismiss = onDismiss, confirmEnabled = valid,
        onConfirm = { onSave(kg) }
    ) {
        OutlinedTextField(
            w, { w = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.health_goal_label)) }, singleLine = true, keyboardOptions = decimal
        )
        if (initial != null) {
            TextButton(onClick = { onSave(null); onDismiss() }, contentPadding = PaddingValues(0.dp)) {
                Text(stringResource(R.string.health_goal_remove), color = Warn)
            }
        }
    }
}
