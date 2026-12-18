package com.example.healthcoach.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.example.healthcoach.data.CustomFood
import com.example.healthcoach.data.MealTemplate
import com.example.healthcoach.data.decodeItems
import com.example.healthcoach.data.mealLabel

@Composable
private fun LibraryRow(title: String, sub: String, onAdd: () -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(sub, color = Muted, fontSize = 12.sp, maxLines = 1)
        }
        IconButton(onClick = onAdd) { Icon(Icons.Filled.Add, "Add to today", tint = Green) }
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Delete", tint = Muted) }
    }
}

/** Favorite foods + meal templates; tap + to log, delete shows an Undo in the snackbar. */
@Composable
fun MyFoodsDialog(
    custom: List<CustomFood>, templates: List<MealTemplate>,
    onLogCustom: (CustomFood) -> Unit, onDeleteCustom: (CustomFood) -> Unit,
    onApplyTemplate: (MealTemplate) -> Unit, onDeleteTemplate: (MealTemplate) -> Unit,
    onNewRecipe: () -> Unit, onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("My foods & templates") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onNewRecipe, contentPadding = PaddingValues(0.dp)) { Text("+ New recipe\u2026") }
                SectionTitle("Meal templates")
                if (templates.isEmpty())
                    Text("Tap the bookmark icon on a meal to save it as a template, e.g. your usual breakfast.", color = Muted, fontSize = 13.sp)
                templates.forEach { t ->
                    val items = decodeItems(t.items)
                    LibraryRow(
                        t.name, "${mealLabel(t.meal)} \u00B7 ${items.size} items \u00B7 ${items.sumOf { it.kcal }} kcal",
                        { onApplyTemplate(t) }, { onDeleteTemplate(t) }
                    )
                }
                HorizontalDivider()
                SectionTitle("Favorite foods")
                if (custom.isEmpty())
                    Text("Tick \"Save to My foods\" when adding a food to keep it here for one-tap logging.", color = Muted, fontSize = 13.sp)
                custom.forEach { c ->
                    LibraryRow(
                        c.name, "${c.kcal} kcal \u00B7 P ${c.protein} \u00B7 C ${c.carbs} \u00B7 F ${c.fat}" + if (c.fiber > 0) " \u00B7 fiber ${c.fiber}" else "",
                        { onLogCustom(c) }, { onDeleteCustom(c) }
                    )
                }
            }
        }
    )
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(v, { v = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(enabled = v.isNotBlank(), onClick = { onSave(v.trim()); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Recipe = ingredient lines "name, kcal, protein, carbs, fat[, fiber]" (amounts as used in the whole recipe) divided by servings.
 * Saved as a favorite food with the per-serving values.
 */
@Composable
fun RecipeDialog(onDismiss: () -> Unit, onSave: (String, Int, Int, Int, Int, Int) -> Unit) {
    var name by remember { mutableStateOf("") }
    var servings by remember { mutableStateOf("1") }
    var lines by remember { mutableStateOf("") }
    val rows = lines.lines().mapNotNull { l ->
        val p = l.split(',').map { it.trim() }
        if (p.size < 5) null else (1..5).map { i -> p.getOrNull(i)?.replace(',', '.')?.toDoubleOrNull() ?: 0.0 }
    }
    val n = (servings.toIntOrNull() ?: 1).coerceAtLeast(1)
    fun per(i: Int) = (rows.sumOf { it[i] } / n).roundToInt()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New recipe") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(50) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Recipe name") })
                NumField("Servings", servings, Modifier.fillMaxWidth()) { servings = it }
                OutlinedTextField(
                    lines, { lines = it.take(2000) }, Modifier.fillMaxWidth(), minLines = 4,
                    label = { Text("Ingredients, one per line") },
                    placeholder = { Text("Oats 80g, 300, 10, 54, 6, 8") }
                )
                Text("name, kcal, protein, carbs, fat[, fiber]", color = Muted, fontSize = 11.sp)
                Text(
                    "Per serving: ${per(0)} kcal \u00B7 P ${per(1)} \u00B7 C ${per(2)} \u00B7 F ${per(3)} \u00B7 fiber ${per(4)}  (${rows.size} ingredients)",
                    color = Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                )
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && rows.isNotEmpty(), onClick = {
                onSave(name.trim(), per(0), per(1), per(2), per(3), per(4)); onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
