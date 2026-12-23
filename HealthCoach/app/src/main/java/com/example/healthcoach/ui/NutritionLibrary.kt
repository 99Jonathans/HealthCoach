package com.example.healthcoach.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.clearRecipeDraft
import com.example.healthcoach.importRecipe
import com.example.healthcoach.saveRecipeFull
import com.example.healthcoach.data.CustomFood
import com.example.healthcoach.data.MealTemplate
import com.example.healthcoach.data.SavedRecipe
import com.example.healthcoach.data.decodeItems
import com.example.healthcoach.data.mealLabel

@Composable
private fun LibraryRow(
    title: String, sub: String, onAdd: () -> Unit, onDelete: () -> Unit,
    favorite: Boolean? = null, onToggleFavorite: (() -> Unit)? = null
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(sub, color = Muted, fontSize = 12.sp, maxLines = 1)
        }
        if (onToggleFavorite != null) IconButton(onClick = onToggleFavorite) {
            Icon(
                if (favorite == true) Icons.Filled.Star else Icons.Filled.StarBorder,
                stringResource(if (favorite == true) R.string.nut_favorite_remove else R.string.nut_favorite_add),
                tint = if (favorite == true) Orange else Muted
            )
        }
        IconButton(onClick = onAdd) { Icon(Icons.Filled.Add, stringResource(R.string.nut_cd_add_today), tint = Green) }
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, stringResource(R.string.common_delete), tint = Muted) }
    }
}

@Composable
private fun UndoBanner(text: String, onUndo: () -> Unit) {
    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp), color = Surf2.copy(alpha = 0.7f)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text, Modifier.weight(1f), fontSize = 12.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = TextPrimary
            )
            TextButton(onClick = onUndo, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(stringResource(R.string.common_undo), fontSize = 12.sp)
            }
        }
    }
}

/** Favorite foods + meal templates; tap + to log, delete shows an inline Undo (visible inside the dialog). */
@Composable
fun MyFoodsDialog(
    custom: List<CustomFood>, templates: List<MealTemplate>, recipes: List<SavedRecipe>,
    onToggleFavorite: (CustomFood) -> Unit,
    onLogCustom: (CustomFood) -> Unit, onDeleteCustom: (CustomFood) -> Unit,
    onRestoreCustom: (CustomFood) -> Unit = {},
    onLogRecipe: (SavedRecipe, Double) -> Unit, onDeleteRecipe: (SavedRecipe) -> Unit,
    onApplyTemplate: (MealTemplate) -> Unit, onDeleteTemplate: (MealTemplate) -> Unit,
    onRestoreTemplate: (MealTemplate) -> Unit = {},
    onNewRecipe: () -> Unit, onNewRecipeAi: () -> Unit, onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var undoC by remember { mutableStateOf<CustomFood?>(null) }
    var undoT by remember { mutableStateOf<MealTemplate?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } },
        title = { Text(stringResource(R.string.nut_library_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Column {
                    TextButton(onClick = onNewRecipe, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.nut_new_recipe)) }
                    TextButton(onClick = onNewRecipeAi, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.nut_new_recipe_ai)) }
                }
                undoC?.let { c ->
                    UndoBanner(ctx.getString(R.string.nut_removed_food, c.name)) { onRestoreCustom(c); undoC = null }
                }
                undoT?.let { t ->
                    UndoBanner(ctx.getString(R.string.nut_removed_food, t.name)) { onRestoreTemplate(t); undoT = null }
                }
                HorizontalDivider()
                SectionTitle(stringResource(R.string.plan_recipes_title))
                if (recipes.isEmpty())
                    Text(stringResource(R.string.plan_recipes_empty), color = Muted, fontSize = 13.sp)
                recipes.forEach { r ->
                    var open by remember(r.name) { mutableStateOf(false) }
                    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { open = !open }) {
                                Text(r.name, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(
                                    stringResource(R.string.plan_recipe_sub, r.kcal, r.protein, r.carbs, r.fat, r.servings),
                                    color = Muted, fontSize = 12.sp
                                )
                            }
                            IconButton(onClick = { onDeleteRecipe(r) }) {
                                Icon(Icons.Filled.Delete, stringResource(R.string.common_delete), tint = Muted)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            listOf(
                                0.5 to R.string.plan_half, 1.0 to R.string.plan_one, 2.0 to R.string.plan_two
                            ).forEach { (portions, label) ->
                                AssistChip(onClick = { onLogRecipe(r, portions) }, label = { Text(stringResource(label), fontSize = 11.sp) })
                            }
                        }
                        if (open && r.text.isNotBlank()) Text(
                            r.text.take(1500) + if (r.text.length > 1500) "…" else "",
                            color = Muted, fontSize = 11.sp
                        )
                    }
                    HorizontalDivider(color = Line.copy(alpha = 0.5f))
                }
                SectionTitle(stringResource(R.string.nut_meal_templates))
                if (templates.isEmpty())
                    Text(stringResource(R.string.nut_templates_empty), color = Muted, fontSize = 13.sp)
                templates.forEach { t ->
                    val items = decodeItems(t.items)
                    LibraryRow(
                        t.name,
                        stringResource(
                            R.string.nut_template_sub,
                            mealLabel(ctx, t.meal), items.size, items.sumOf { it.kcal }.toString()
                        ),
                        { onApplyTemplate(t) }, { undoC = null; undoT = t; onDeleteTemplate(t) }
                    )
                }
                HorizontalDivider()
                SectionTitle(stringResource(R.string.nut_favorite_foods))
                if (custom.isEmpty()) {
                    Text(stringResource(R.string.nut_favorites_empty), color = Muted, fontSize = 13.sp)
                } else {
                    OutlinedTextField(
                        query, { query = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.nut_search_food)) },
                        leadingIcon = { Icon(Icons.Filled.Search, null, tint = Muted) }
                    )
                    val matches = custom.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
                    if (matches.isEmpty()) Text(stringResource(R.string.nut_my_foods_empty_search), color = Muted, fontSize = 13.sp)
                    matches.forEach { c ->
                        val macro = stringResource(R.string.nut_macros_full, c.kcal.toString(), c.protein, c.carbs, c.fat) +
                            if (c.fiber > 0) stringResource(R.string.nut_fiber_suffix, c.fiber) else ""
                        LibraryRow(
                            c.name, macro, { onLogCustom(c) }, { undoT = null; undoC = c; onDeleteCustom(c) },
                            favorite = c.favorite, onToggleFavorite = { onToggleFavorite(c) }
                        )
                    }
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
        text = { OutlinedTextField(v, { v = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.common_name)) }) },
        confirmButton = { TextButton(enabled = v.isNotBlank(), onClick = { onSave(v.trim()); onDismiss() }) { Text(stringResource(R.string.common_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}

/**
 * Recipe = ingredient lines "name, kcal, protein, carbs, fat[, fiber]" (amounts as used in the whole recipe) divided by servings.
 * Saved as a favorite food with the per-serving values.
 */
@Composable
fun RecipeDialog(onDismiss: () -> Unit, onSave: (String, Int, Int, Int, Int, Int, Int, String) -> Unit) {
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
        title = { Text(stringResource(R.string.nut_new_recipe_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(50) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.nut_recipe_name)) })
                NumField(stringResource(R.string.nut_servings), servings, Modifier.fillMaxWidth()) { servings = it }
                OutlinedTextField(
                    lines, { lines = it.take(2000) }, Modifier.fillMaxWidth(), minLines = 4,
                    label = { Text(stringResource(R.string.nut_ingredients_label)) },
                    placeholder = { Text(stringResource(R.string.nut_ingredients_placeholder)) }
                )
                Text(stringResource(R.string.nut_ingredients_format), color = Muted, fontSize = 11.sp)
                Text(
                    stringResource(
                        R.string.nut_per_serving,
                        per(0).toString(), per(1).toString(), per(2).toString(), per(3).toString(), per(4).toString(), rows.size
                    ),
                    color = Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                )
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && rows.isNotEmpty(), onClick = {
                onSave(name.trim(), n, per(0), per(1), per(2), per(3), per(4), lines.trim()); onDismiss()
            }) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}

/** Recipe from a link or pasted text: the AI fills in the values per serving, the user saves it to My foods. */
@Composable
fun RecipeAiDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    val draft by vm.recipeDraft.collectAsStateWithLifecycle()
    val loading by vm.recipeLoading.collectAsStateWithLifecycle()
    val error by vm.recipeError.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    fun close() { vm.clearRecipeDraft(); onDismiss() }
    AlertDialog(
        onDismissRequest = { if (!loading) close() },
        title = { Text(stringResource(R.string.nut_recipe_ai_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.nut_recipe_ai_hint), color = Muted, fontSize = 12.sp)
                OutlinedTextField(
                    input, { input = it.take(6000) }, Modifier.fillMaxWidth(), minLines = 4,
                    label = { Text(stringResource(R.string.nut_recipe_ai_label)) },
                    placeholder = { Text(stringResource(R.string.nut_recipe_ai_placeholder)) }
                )
                if (loading) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.nut_recipe_ai_loading), color = Muted, fontSize = 13.sp)
                }
                if (error != null) Text(stringResource(R.string.nut_recipe_ai_error, error.orEmpty()), color = Warn, fontSize = 13.sp)
                val d = draft
                if (d != null) {
                    SectionTitle(stringResource(R.string.nut_recipe_ai_result))
                    Text(d.name, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(R.string.nut_recipe_ai_macros, d.kcal.toString(), d.protein, d.carbs, d.fat, d.fiber, d.servings),
                        color = Green, fontSize = 13.sp
                    )
                    Text(stringResource(R.string.plan_recipe_saved_text), color = Muted, fontSize = 11.sp)
                }
            }
        },
        confirmButton = {
            val d = draft
            if (d != null) TextButton(onClick = {
                vm.saveRecipeFull(d.name, d.servings, d.kcal, d.protein, d.carbs, d.fat, d.fiber, input = vm.recipeInput.value)
                vm.clearRecipeDraft()
                onDismiss()
            }) { Text(stringResource(R.string.common_save)) }
            else TextButton(enabled = input.trim().length >= 20 && !loading, onClick = { vm.importRecipe(input) }) {
                Text(stringResource(R.string.nut_recipe_ai_run))
            }
        },
        dismissButton = { TextButton(onClick = { close() }) { Text(stringResource(R.string.common_cancel)) } }
    )
}
