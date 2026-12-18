package com.example.healthcoach.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType

@Composable
fun WeightDialog(onDismiss: () -> Unit, onSave: (Double, Double?) -> Unit) {
    var w by remember { mutableStateOf("") }
    var f by remember { mutableStateOf("") }
    fun num(s: String) = s.replace(',', '.').toDoubleOrNull()
    val kg = num(w)
    val fat = num(f)
    val valid = kg != null && kg in 20.0..400.0 && (f.isEmpty() || (fat != null && fat in 2.0..70.0))
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    AppSheet(
        title = "Add weight", onDismiss = onDismiss, confirmEnabled = valid,
        onConfirm = { onSave(kg!!, if (f.isEmpty()) null else fat) }
    ) {
        OutlinedTextField(
            w, { w = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) }, Modifier.fillMaxWidth(),
            label = { Text("Weight (kg)") }, singleLine = true, keyboardOptions = decimal
        )
        OutlinedTextField(
            f, { f = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(5) }, Modifier.fillMaxWidth(),
            label = { Text("Body fat % (optional)") }, singleLine = true, keyboardOptions = decimal
        )
    }
}
