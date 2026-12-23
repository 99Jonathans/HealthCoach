package com.example.healthcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.data.SetEntry
import com.example.healthcoach.data.WorkoutExercise
import com.example.healthcoach.data.exercisesFromDescription
import com.example.healthcoach.data.exercisesToDescription
import com.example.healthcoach.data.formatWeight

/** Editable exercise with text fields for its sets (manual workout and routine editors). */
data class SetEditorExercise(val name: String, val sets: List<SetEditorSet>)

/** One editable set; weight and reps stay text while the user types. */
data class SetEditorSet(val weight: String, val reps: String)

/** Parses a stored description ("Bench Press: 80x8, 82.5x6") into editor rows. */
fun setEditorFromText(text: String): List<SetEditorExercise> =
    exercisesFromDescription(text).map { e ->
        SetEditorExercise(
            e.name,
            e.sets.map { s -> SetEditorSet(if (s.weight > 0.0) formatWeight(s.weight) else "", s.reps.toString()) }
        )
    }

private fun SetEditorExercise.toWorkoutExercise(): WorkoutExercise? {
    val clean = name.trim().take(60)
    if (clean.isEmpty()) return null
    val parsed = sets.mapNotNull { s ->
        val reps = s.reps.trim().toIntOrNull()?.coerceIn(0, 1000) ?: 0
        if (reps <= 0) return@mapNotNull null
        val weight = s.weight.trim().replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 1000.0) ?: 0.0
        SetEntry(weight, reps)
    }
    if (parsed.isEmpty()) return null
    return WorkoutExercise(clean, parsed)
}

/** Serializes editor rows to the description format that workouts and routines store. */
fun setEditorToText(list: List<SetEditorExercise>): String =
    exercisesToDescription(list.mapNotNull { it.toWorkoutExercise() })

/** Structured exercise/set editor: add exercises, set weight x reps, remove sets or exercises. */
@Composable
fun SetEditor(
    exercises: List<SetEditorExercise>,
    onChange: (List<SetEditorExercise>) -> Unit,
    knownExercises: List<String> = emptyList()
) {
    var newName by remember { mutableStateOf("") }
    fun update(index: Int, f: (SetEditorExercise) -> SetEditorExercise) {
        if (index in exercises.indices) {
            onChange(exercises.mapIndexed { i, e -> if (i == index) f(e) else e })
        }
    }
    fun add(name: String) {
        val clean = name.trim().take(60)
        if (clean.isEmpty()) return
        onChange(exercises + SetEditorExercise(clean, listOf(SetEditorSet("", ""))))
        newName = ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        exercises.forEachIndexed { ei, ex ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(Surf2.copy(alpha = 0.45f)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        ex.name, { v -> update(ei) { it.copy(name = v.take(60)) } },
                        Modifier.weight(1f), singleLine = true,
                        label = { Text(stringResource(R.string.live_exercise), fontSize = 11.sp) }
                    )
                    IconButton(onClick = { onChange(exercises.filterIndexed { i, _ -> i != ei }) }) {
                        Icon(Icons.Filled.Delete, stringResource(R.string.live_remove), tint = Muted)
                    }
                }
                ex.sets.forEachIndexed { si, s ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(
                            s.weight,
                            { v ->
                                val clean = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6)
                                update(ei) { e -> e.copy(sets = e.sets.mapIndexed { i, st -> if (i == si) st.copy(weight = clean) else st }) }
                            },
                            Modifier.weight(1f), singleLine = true,
                            label = { Text(stringResource(R.string.live_weight_kg), fontSize = 11.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                        Text("\u00D7", color = Muted, fontSize = 13.sp)
                        OutlinedTextField(
                            s.reps,
                            { v ->
                                val clean = v.filter(Char::isDigit).take(4)
                                update(ei) { e -> e.copy(sets = e.sets.mapIndexed { i, st -> if (i == si) st.copy(reps = clean) else st }) }
                            },
                            Modifier.weight(1f), singleLine = true,
                            label = { Text(stringResource(R.string.live_reps), fontSize = 11.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                        IconButton(
                            onClick = { update(ei) { e -> e.copy(sets = e.sets.filterIndexed { i, _ -> i != si }) } },
                            enabled = ex.sets.size > 1
                        ) {
                            Icon(Icons.Filled.Close, stringResource(R.string.live_remove_set), tint = Muted)
                        }
                    }
                }
                TextButton(
                    onClick = { update(ei) { it.copy(sets = it.sets + SetEditorSet("", "")) } },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)
                ) {
                    Icon(Icons.Filled.Add, stringResource(R.string.live_add_set), Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.live_add_set), fontSize = 13.sp)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                newName, { newName = it.take(60) }, Modifier.weight(1f), singleLine = true,
                label = { Text(stringResource(R.string.live_add_exercise), fontSize = 11.sp) }
            )
            Button(onClick = { add(newName) }, enabled = newName.isNotBlank()) { Text(stringResource(R.string.live_add)) }
        }
        val suggestions = knownExercises.filter { newName.isBlank() || it.contains(newName.trim(), ignoreCase = true) }.take(10)
        if (suggestions.isNotEmpty()) {
            Text(stringResource(R.string.live_suggestions), color = Muted, fontSize = 11.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                suggestions.forEach { n -> AssistChip(onClick = { add(n) }, label = { Text(n, fontSize = 12.sp) }) }
            }
        }
    }
}
