package com.example.healthcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.example.healthcoach.data.parseRpe

/** Editable exercise with text fields for its sets (manual workout and routine editors). */
data class SetEditorExercise(val name: String, val sets: List<SetEditorSet>)

/** One editable set; weight, reps and the optional RPE stay text while the user types. */
data class SetEditorSet(
    val weight: String, val reps: String,
    val rpe: String = "", val warmup: Boolean = false
)

/** Parses a stored description ("Bench Press: 80x8, 82.5x6") into editor rows. */
fun setEditorFromText(text: String): List<SetEditorExercise> =
    setEditorFromExercises(exercisesFromDescription(text))

/** Builds editor rows from stored exercises (keeps RPE and warm-up flags of structured rows). */
fun setEditorFromExercises(list: List<WorkoutExercise>): List<SetEditorExercise> =
    list.map { e ->
        SetEditorExercise(
            e.name,
            e.sets.map { s ->
                SetEditorSet(
                    if (s.weight > 0.0) formatWeight(s.weight) else "",
                    s.reps.toString(),
                    s.rpe?.let { formatWeight(it) } ?: "",
                    s.warmup
                )
            }
        )
    }

/** True when the typed RPE is not blank and not a valid 1..10 value in 0.5 steps. */
fun setEditorRpeInvalid(s: SetEditorSet): Boolean = s.rpe.isNotBlank() && parseRpe(s.rpe) == null

/** True when the typed weight is not blank and not a number between 0 and 500 kg. */
fun setEditorWeightInvalid(s: SetEditorSet): Boolean {
    val t = s.weight.trim().replace(',', '.')
    if (t.isEmpty()) return false
    val v = t.toDoubleOrNull() ?: return true
    return v < 0.0 || v > 500.0
}

/** True when the typed reps are not blank and not between 0 and 1000. */
fun setEditorRepsInvalid(s: SetEditorSet): Boolean {
    val t = s.reps.trim()
    if (t.isEmpty()) return false
    val v = t.toIntOrNull() ?: return true
    return v !in 0..1000
}

/** True when any set row has an invalid RPE, weight or reps value; saving is blocked then. */
fun setEditorHasErrors(list: List<SetEditorExercise>): Boolean =
    list.any { ex ->
        ex.sets.any { setEditorRpeInvalid(it) || setEditorWeightInvalid(it) || setEditorRepsInvalid(it) }
    }

private fun SetEditorExercise.toWorkoutExercise(): WorkoutExercise? {
    val clean = name.trim().take(60)
    if (clean.isEmpty()) return null
    val parsed = sets.mapNotNull { s ->
        val reps = s.reps.trim().toIntOrNull()?.coerceIn(0, 1000) ?: 0
        if (reps <= 0) return@mapNotNull null
        val weight = s.weight.trim().replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 500.0) ?: 0.0
        val rpe = parseRpe(s.rpe)
        SetEntry(weight, reps, rpe, s.warmup)
    }
    if (parsed.isEmpty()) return null
    return WorkoutExercise(clean, parsed)
}

/** Structured exercises including RPE and warm-up flags, ready for storage. */
fun setEditorToExercises(list: List<SetEditorExercise>): List<WorkoutExercise> =
    list.mapNotNull { it.toWorkoutExercise() }

/** Serializes editor rows to the description format that workouts and routines store. */
fun setEditorToText(list: List<SetEditorExercise>): String =
    exercisesToDescription(setEditorToExercises(list))

// State save/restore for rememberSaveable (rotation, process death while a dialog is open).
fun encodeSetEditor(list: List<SetEditorExercise>): String =
    list.joinToString("\u001E") { e ->
        e.name + "\u001F" + e.sets.joinToString("\u001D") { s ->
            listOf(s.weight, s.reps, s.rpe, if (s.warmup) "1" else "0").joinToString("\u001F")
        }
    }

fun decodeSetEditor(text: String): List<SetEditorExercise> {
    if (text.isEmpty()) return emptyList()
    return text.split('\u001E').mapNotNull { line ->
        val parts = line.split('\u001F')
        val name = parts.getOrNull(0) ?: return@mapNotNull null
        val sets = parts.drop(1).joinToString("\u001F").split('\u001D').mapNotNull { setText ->
            if (setText.isEmpty() && parts.size <= 1) return@mapNotNull null
            val f = setText.split('\u001F')
            if (f.size < 2) return@mapNotNull null
            SetEditorSet(f[0], f[1], f.getOrNull(2).orEmpty(), f.getOrNull(3) == "1")
        }
        if (name.isEmpty() && sets.isEmpty()) null else SetEditorExercise(name, sets)
    }
}

val SetEditorSaver: Saver<List<SetEditorExercise>, String> = Saver(
    save = { encodeSetEditor(it) },
    restore = { decodeSetEditor(it) }
)

/** Structured exercise/set editor: add exercises, set weight x reps, RPE and warm-up mark, remove sets. */
@Composable
fun SetEditor(
    exercises: List<SetEditorExercise>,
    onChange: (List<SetEditorExercise>) -> Unit,
    knownExercises: List<String> = emptyList()
) {
    var newName by rememberSaveable { mutableStateOf("") }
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
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(
                                s.weight,
                                { v ->
                                    val clean = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6)
                                    update(ei) { e -> e.copy(sets = e.sets.mapIndexed { i, st -> if (i == si) st.copy(weight = clean) else st }) }
                                },
                                Modifier.weight(1f), singleLine = true,
                                label = { Text(stringResource(R.string.live_weight_kg), fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                isError = setEditorWeightInvalid(s)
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
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                isError = setEditorRepsInvalid(s)
                            )
                            IconButton(
                                onClick = { update(ei) { e -> e.copy(sets = e.sets.filterIndexed { i, _ -> i != si }) } },
                                enabled = ex.sets.size > 1
                            ) {
                                Icon(Icons.Filled.Close, stringResource(R.string.live_remove_set), tint = Muted)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                s.rpe,
                                { v ->
                                    val clean = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(4)
                                    update(ei) { e -> e.copy(sets = e.sets.mapIndexed { i, st -> if (i == si) st.copy(rpe = clean) else st }) }
                                },
                                Modifier.width(92.dp), singleLine = true,
                                label = { Text(stringResource(R.string.t2_set_rpe), fontSize = 10.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                isError = setEditorRpeInvalid(s)
                            )
                            FilterChip(
                                selected = s.warmup,
                                onClick = {
                                    update(ei) { e -> e.copy(sets = e.sets.mapIndexed { i, st -> if (i == si) st.copy(warmup = !st.warmup) else st }) }
                                },
                                label = { Text(stringResource(R.string.t2_set_warmup), fontSize = 11.sp) }
                            )
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = {
                                    update(ei) { e ->
                                        val next = e.sets.toMutableList()
                                        next.add(si + 1, s.copy())
                                        e.copy(sets = next)
                                    }
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Filled.ContentCopy, stringResource(R.string.r2_duplicate_set), tint = Muted, modifier = Modifier.size(17.dp))
                            }
                        }
                        // Validation stays visible while typing instead of silently dropping the value on save.
                        val errors = listOfNotNull(
                            stringResource(R.string.r2_rpe_invalid).takeIf { setEditorRpeInvalid(s) },
                            stringResource(R.string.r2_weight_invalid).takeIf { setEditorWeightInvalid(s) },
                            stringResource(R.string.r2_reps_invalid).takeIf { setEditorRepsInvalid(s) }
                        )
                        if (errors.isNotEmpty()) Text(errors.joinToString(" · "), color = Warn, fontSize = 10.sp)
                    }
                }
                TextButton(
                    onClick = { update(ei) { it.copy(sets = it.sets + SetEditorSet("", "")) } },
                    contentPadding = PaddingValues(horizontal = 4.dp)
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
