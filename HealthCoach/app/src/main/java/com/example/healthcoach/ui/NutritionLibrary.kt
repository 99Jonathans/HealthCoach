package com.example.healthcoach.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.example.healthcoach.data.fmt1
import com.example.healthcoach.data.hasStepHeading
import com.example.healthcoach.data.input1
import com.example.healthcoach.data.mealLabel
import com.example.healthcoach.data.parseDecimal
import com.example.healthcoach.data.parseRecipeIngredients
import com.example.healthcoach.data.recipeStepsText
import com.example.healthcoach.data.round1

@Composable
private fun LibraryRow(
    title: String, sub: String, onAdd: () -> Unit, onDelete: () -> Unit,
    favorite: Boolean? = null, onToggleFavorite: (() -> Unit)? = null, onEdit: (() -> Unit)? = null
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
        if (onEdit != null) IconButton(onClick = onEdit) {
            Icon(Icons.Filled.Edit, stringResource(R.string.common_edit), tint = Muted)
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
    onEditRecipe: (SavedRecipe) -> Unit = {}, onRestoreRecipe: (SavedRecipe) -> Unit = {},
    onApplyTemplate: (MealTemplate) -> Unit, onDeleteTemplate: (MealTemplate) -> Unit,
    onRestoreTemplate: (MealTemplate) -> Unit = {},
    onSaveCustom: (CustomFood) -> Unit = {}, onRenameTemplate: (MealTemplate, String) -> Unit = { _, _ -> },
    onNewRecipe: () -> Unit, onNewRecipeAi: () -> Unit, onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var undoC by remember { mutableStateOf<CustomFood?>(null) }
    var undoT by remember { mutableStateOf<MealTemplate?>(null) }
    var undoR by remember { mutableStateOf<SavedRecipe?>(null) }
    var editCustom by remember { mutableStateOf<CustomFood?>(null) }
    var editTemplate by remember { mutableStateOf<MealTemplate?>(null) }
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
                undoR?.let { r ->
                    UndoBanner(ctx.getString(R.string.n2_recipe_removed, r.name)) { onRestoreRecipe(r); undoR = null }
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
                                    stringResource(R.string.n2_recipe_sub, r.kcal.fmt1(), r.protein.fmt1(), r.carbs.fmt1(), r.fat.fmt1(), r.servings),
                                    color = Muted, fontSize = 12.sp
                                )
                            }
                            IconButton(onClick = { onEditRecipe(r) }) {
                                Icon(Icons.Filled.Edit, stringResource(R.string.n2_recipe_edit), tint = Muted)
                            }
                            IconButton(onClick = { undoC = null; undoT = null; undoR = r; onDeleteRecipe(r) }) {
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
                            mealLabel(ctx, t.meal), items.size, items.sumOf { it.kcal }.fmt1()
                        ),
                        { onApplyTemplate(t) }, { undoC = null; undoT = t; onDeleteTemplate(t) },
                        onEdit = { editTemplate = t }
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
                        val macro = stringResource(R.string.n2_macros_full, c.kcal.fmt1(), c.protein.fmt1(), c.carbs.fmt1(), c.fat.fmt1()) +
                            if (c.fiber > 0) " · " + stringResource(R.string.n2_fiber_short, c.fiber.fmt1()) else ""
                        LibraryRow(
                            c.name, macro, { onLogCustom(c) }, { undoT = null; undoC = c; onDeleteCustom(c) },
                            favorite = c.favorite, onToggleFavorite = { onToggleFavorite(c) },
                            onEdit = { editCustom = c }
                        )
                    }
                }
            }
        }
    )
    editTemplate?.let { t ->
        NameDialog(stringResource(R.string.r2_template_edit), t.name, onDismiss = { editTemplate = null }) { newName ->
            onRenameTemplate(t, newName); editTemplate = null
        }
    }
    editCustom?.let { c ->
        CustomFoodEditDialog(c, onDismiss = { editCustom = null }) { updated ->
            onSaveCustom(updated.copy(name = updated.name.trim().take(60))); editCustom = null
        }
    }
}

/** Edits a favorite food (name and all macro values), keeping its id and favorite flag. */
@Composable
private fun CustomFoodEditDialog(c: CustomFood, onDismiss: () -> Unit, onSave: (CustomFood) -> Unit) {
    var name by remember(c.id) { mutableStateOf(c.name) }
    var kcal by remember(c.id) { mutableStateOf(c.kcal.takeIf { it > 0 }?.input1() ?: "") }
    var protein by remember(c.id) { mutableStateOf(c.protein.takeIf { it > 0 }?.input1() ?: "") }
    var carbs by remember(c.id) { mutableStateOf(c.carbs.takeIf { it > 0 }?.input1() ?: "") }
    var fat by remember(c.id) { mutableStateOf(c.fat.takeIf { it > 0 }?.input1() ?: "") }
    var fiber by remember(c.id) { mutableStateOf(c.fiber.takeIf { it > 0 }?.input1() ?: "") }
    var sugar by remember(c.id) { mutableStateOf(c.sugar.takeIf { it > 0 }?.input1() ?: "") }
    var sodium by remember(c.id) { mutableStateOf(c.sodium.takeIf { it > 0 }?.input1() ?: "") }
    fun n(s: String) = (parseDecimal(s) ?: 0.0).round1().coerceAtLeast(0.0)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.r2_favorite_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.common_name)) })
                DecimalField(stringResource(R.string.nut_calories_kcal), kcal, Modifier.fillMaxWidth()) { kcal = it }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DecimalField(stringResource(R.string.nut_protein_g), protein, Modifier.weight(1f)) { protein = it }
                    DecimalField(stringResource(R.string.nut_carbs_g), carbs, Modifier.weight(1f)) { carbs = it }
                    DecimalField(stringResource(R.string.nut_fat_g), fat, Modifier.weight(1f)) { fat = it }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DecimalField(stringResource(R.string.nut_fiber_g_optional), fiber, Modifier.weight(1f)) { fiber = it }
                    DecimalField(stringResource(R.string.nut_sugar_g_optional), sugar, Modifier.weight(1f)) { sugar = it }
                }
                DecimalField(stringResource(R.string.nut_sodium_mg_optional), sodium, Modifier.fillMaxWidth()) { sodium = it }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onSave(c.copy(name = name.trim(), kcal = n(kcal), protein = n(protein), carbs = n(carbs), fat = n(fat), fiber = n(fiber), sugar = n(sugar), sodium = n(sodium)))
            }) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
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

private data class RecipeRowInput(
    val amount: String = "", val name: String = "",
    val kcal: String = "", val protein: String = "", val carbs: String = "", val fat: String = "", val fiber: String = "",
    val sugar: String = "", val sodium: String = ""
) {
    val hasMacros: Boolean get() = listOf(kcal, protein, carbs, fat).any { it.isNotBlank() }
    val completeMacros: Boolean get() = kcal.isNotBlank() && protein.isNotBlank() && carbs.isNotBlank() && fat.isNotBlank()
}

/**
 * Structured recipe editor: amount first, then the ingredient name; optional nutrition values per ingredient
 * (amounts for the whole recipe). Values per serving are the sum divided by the servings. When no ingredient has
 * nutrition values, the per-serving fields below are used. Ingredient rows are stored as "amount name" lines,
 * which the shopping-list parser understands.
 */
@Composable
fun RecipeDialog(
    initial: SavedRecipe? = null, onDismiss: () -> Unit,
    onSave: (String, Int, Double, Double, Double, Double, Double, Double, Double, String) -> Unit
) {
    var name by remember(initial?.name) { mutableStateOf(initial?.name ?: "") }
    var servings by remember(initial?.name) { mutableStateOf((initial?.servings ?: 1).toString()) }
    val rows = remember(initial?.name) {
        val parsed = initial?.text?.let { parseRecipeIngredients(it) }.orEmpty()
        mutableStateListOf<RecipeRowInput>().apply {
            if (parsed.isEmpty()) add(RecipeRowInput())
            else parsed.forEach { add(RecipeRowInput(amount = it.amount, name = it.name)) }
        }
    }
    // Preparation steps are kept as free text and are never parsed as ingredients.
    var steps by remember(initial?.name) { mutableStateOf(initial?.text?.let { recipeStepsText(it) } ?: "") }
    var manualKcal by remember(initial?.name) { mutableStateOf(initial?.kcal?.takeIf { it > 0 }?.input1() ?: "") }
    var manualProtein by remember(initial?.name) { mutableStateOf(initial?.protein?.takeIf { it > 0 }?.input1() ?: "") }
    var manualCarbs by remember(initial?.name) { mutableStateOf(initial?.carbs?.takeIf { it > 0 }?.input1() ?: "") }
    var manualFat by remember(initial?.name) { mutableStateOf(initial?.fat?.takeIf { it > 0 }?.input1() ?: "") }
    var manualFiber by remember(initial?.name) { mutableStateOf(initial?.fiber?.takeIf { it > 0 }?.input1() ?: "") }
    var manualSugar by remember(initial?.name) { mutableStateOf(initial?.sugar?.takeIf { it > 0 }?.input1() ?: "") }
    var manualSodium by remember(initial?.name) { mutableStateOf(initial?.sodium?.takeIf { it > 0 }?.input1() ?: "") }
    val filled = rows.filter { it.name.isNotBlank() }
    // Only sum the ingredient rows when every row has complete macros; partial rows would silently count as 0.
    val byRows = filled.isNotEmpty() && filled.all { it.completeMacros }
    val partialRows = filled.any { it.hasMacros } && !byRows
    val n = (servings.toIntOrNull() ?: 1).coerceIn(1, 50)
    fun num(s: String) = parseDecimal(s) ?: 0.0
    fun perRow(sel: (RecipeRowInput) -> String) = (filled.sumOf { num(sel(it)) } / n).round1().coerceAtLeast(0.0)
    val perKcal = if (byRows) perRow { it.kcal } else num(manualKcal).round1().coerceAtLeast(0.0)
    val perProtein = if (byRows) perRow { it.protein } else num(manualProtein).round1().coerceAtLeast(0.0)
    val perCarbs = if (byRows) perRow { it.carbs } else num(manualCarbs).round1().coerceAtLeast(0.0)
    val perFat = if (byRows) perRow { it.fat } else num(manualFat).round1().coerceAtLeast(0.0)
    val perFiber = if (byRows) perRow { it.fiber } else num(manualFiber).round1().coerceAtLeast(0.0)
    val perSugar = if (byRows) perRow { it.sugar } else num(manualSugar).round1().coerceAtLeast(0.0)
    val perSodium = if (byRows) perRow { it.sodium } else num(manualSodium).round1().coerceAtLeast(0.0)
    fun rowUpdate(i: Int, f: (RecipeRowInput) -> RecipeRowInput) { if (i in rows.indices) rows[i] = f(rows[i]) }
    val lines = filled.joinToString("\n") { r ->
        listOf(r.amount.trim(), r.name.trim()).filter { it.isNotBlank() }.joinToString(" ")
    }
    val stepsClean = steps.trim()
    val stepsBlock = if (stepsClean.isBlank()) "" else if (hasStepHeading(stepsClean)) stepsClean else {
        val heading = androidx.compose.ui.platform.LocalContext.current.getString(R.string.r2_recipe_steps_heading)
        "$heading\n$stepsClean"
    }
    val fullText = listOf(lines, stepsBlock).filter { it.isNotBlank() }.joinToString("\n\n")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.nut_new_recipe_title else R.string.n2_recipe_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(50) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.nut_recipe_name)) })
                NumField(stringResource(R.string.nut_servings), servings, Modifier.fillMaxWidth()) { servings = it.filter(Char::isDigit).take(2) }
                SectionTitle(stringResource(R.string.n2_ingredients_title))
                rows.forEachIndexed { i, row ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(
                                row.amount, { v -> rowUpdate(i) { it.copy(amount = v.take(16)) } }, Modifier.weight(0.9f),
                                singleLine = true, label = { Text(stringResource(R.string.n2_ingredient_amount), fontSize = 10.sp, maxLines = 1) }
                            )
                            OutlinedTextField(
                                row.name, { v -> rowUpdate(i) { it.copy(name = v.take(50)) } }, Modifier.weight(1.5f),
                                singleLine = true, label = { Text(stringResource(R.string.n2_ingredient_name), fontSize = 10.sp, maxLines = 1) }
                            )
                            IconButton(onClick = { if (rows.size > 1) rows.removeAt(i) else rows[0] = RecipeRowInput() }) {
                                Icon(Icons.Filled.Delete, stringResource(R.string.n2_remove_ingredient), tint = Muted, modifier = Modifier.size(18.dp))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DecimalField(stringResource(R.string.nut_calories_kcal), row.kcal, Modifier.weight(1f)) { v -> rowUpdate(i) { it.copy(kcal = v) } }
                            DecimalField(stringResource(R.string.nut_protein_g), row.protein, Modifier.weight(1f)) { v -> rowUpdate(i) { it.copy(protein = v) } }
                            DecimalField(stringResource(R.string.nut_carbs_g), row.carbs, Modifier.weight(1f)) { v -> rowUpdate(i) { it.copy(carbs = v) } }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DecimalField(stringResource(R.string.nut_fat_g), row.fat, Modifier.weight(1f)) { v -> rowUpdate(i) { it.copy(fat = v) } }
                            DecimalField(stringResource(R.string.nut_fiber_g_optional), row.fiber, Modifier.weight(1f)) { v -> rowUpdate(i) { it.copy(fiber = v) } }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DecimalField(stringResource(R.string.nut_sugar_g_optional), row.sugar, Modifier.weight(1f)) { v -> rowUpdate(i) { it.copy(sugar = v) } }
                            DecimalField(stringResource(R.string.nut_sodium_mg_optional), row.sodium, Modifier.weight(1f)) { v -> rowUpdate(i) { it.copy(sodium = v) } }
                        }
                    }
                }
                TextButton(onClick = { rows.add(RecipeRowInput()) }, contentPadding = PaddingValues(0.dp)) {
                    Icon(Icons.Filled.Add, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.n2_add_ingredient))
                }
                Text(stringResource(R.string.n2_ingredient_hint), color = Muted, fontSize = 10.5.sp)
                OutlinedTextField(
                    steps, { steps = it.take(4000) }, Modifier.fillMaxWidth(), minLines = 2,
                    label = { Text(stringResource(R.string.r2_recipe_steps), fontSize = 11.sp) }
                )
                Text(stringResource(R.string.r2_recipe_steps_hint), color = Muted, fontSize = 10.5.sp)
                if (partialRows) Text(stringResource(R.string.r2_recipe_partial_macros), color = Warn, fontSize = 11.sp)
                if (!byRows) {
                    SectionTitle(stringResource(R.string.n2_macros_per_serving))
                    DecimalField(stringResource(R.string.nut_calories_kcal), manualKcal, Modifier.fillMaxWidth()) { manualKcal = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DecimalField(stringResource(R.string.nut_protein_g), manualProtein, Modifier.weight(1f)) { manualProtein = it }
                        DecimalField(stringResource(R.string.nut_carbs_g), manualCarbs, Modifier.weight(1f)) { manualCarbs = it }
                        DecimalField(stringResource(R.string.nut_fat_g), manualFat, Modifier.weight(1f)) { manualFat = it }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DecimalField(stringResource(R.string.nut_fiber_g_optional), manualFiber, Modifier.weight(1f)) { manualFiber = it }
                        DecimalField(stringResource(R.string.nut_sugar_g_optional), manualSugar, Modifier.weight(1f)) { manualSugar = it }
                    }
                    DecimalField(stringResource(R.string.nut_sodium_mg_optional), manualSodium, Modifier.weight(1f)) { manualSodium = it }
                    Text(stringResource(R.string.n2_macros_per_serving_hint), color = Muted, fontSize = 10.5.sp)
                }
                Text(
                    stringResource(
                        R.string.nut_per_serving,
                        perKcal.fmt1(), perProtein.fmt1(), perCarbs.fmt1(), perFat.fmt1(), perFiber.fmt1(), filled.size
                    ),
                    color = Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                )
                if (filled.isEmpty()) Text(stringResource(R.string.n2_no_ingredients), color = Warn, fontSize = 11.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && filled.isNotEmpty(), onClick = {
                onSave(name.trim(), n, perKcal, perProtein, perCarbs, perFat, perFiber, perSugar, perSodium, fullText); onDismiss()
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
    var input by rememberSaveable { mutableStateOf("") }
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
                        stringResource(R.string.nut_recipe_ai_macros, d.kcal.fmt1(), d.protein.fmt1(), d.carbs.fmt1(), d.fat.fmt1(), d.fiber.fmt1(), d.servings),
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
