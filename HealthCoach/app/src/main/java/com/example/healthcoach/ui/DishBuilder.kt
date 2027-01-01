package com.example.healthcoach.ui

import java.util.Locale

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LunchDining
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.lookupIngredient
import com.example.healthcoach.saveDish
import com.example.healthcoach.updateDish
import com.example.healthcoach.data.CustomFood
import com.example.healthcoach.data.Dish
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.fmt1
import com.example.healthcoach.data.input1
import com.example.healthcoach.data.parseDecimal
import com.example.healthcoach.data.round1
import com.example.healthcoach.data.splitAmount
import java.time.LocalDate
import kotlin.math.roundToInt

/** Stable reference weight/values so clearing the grams field does not lose the scaling base. */
private data class IngBase(
    val grams: Int, val kcal: String, val protein: String, val carbs: String, val fat: String,
    val fiber: String = "", val sugar: String = "", val sodium: String = ""
)

private data class IngRow(
    val key: Long, val foodId: Long = 0, val name: String, val grams: String,
    val kcal: String, val protein: String, val carbs: String, val fat: String,
    val fiber: String = "", val sugar: String = "", val sodium: String = "",
    val base: IngBase? = null
)

private fun baseOf(
    grams: Int, kcal: String, protein: String, carbs: String, fat: String,
    fiber: String = "", sugar: String = "", sodium: String = ""
): IngBase? = if (grams > 0) IngBase(grams, kcal, protein, carbs, fat, fiber, sugar, sodium) else null

/** Parses a typed nutrition value (comma or dot) into a one-decimal Double; blank or invalid = 0. */
private fun numOr0(v: String): Double = (parseDecimal(v) ?: 0.0).round1().coerceAtLeast(0.0)

private fun ingFromFood(f: Food, key: Long): IngRow {
    fun v(d: Double) = d.takeIf { it > 0 }?.input1().orEmpty()
    val grams = f.grams.takeIf { it > 0 }?.toString().orEmpty()
    val kcal = v(f.kcal)
    val protein = v(f.protein)
    val carbs = v(f.carbs)
    val fat = v(f.fat)
    val fiber = v(f.fiber)
    val sugar = v(f.sugar)
    val sodium = v(f.sodium)
    return IngRow(
        key = key, foodId = f.id, name = f.text, grams = grams,
        kcal = kcal, protein = protein, carbs = carbs, fat = fat, fiber = fiber, sugar = sugar, sodium = sodium,
        base = baseOf(f.grams, kcal, protein, carbs, fat, fiber, sugar, sodium)
    )
}

private fun ingFromCustom(c: CustomFood, key: Long) = IngRow(
    key = key, name = c.name, grams = "", kcal = c.kcal.input1(), protein = c.protein.input1(),
    carbs = c.carbs.input1(), fat = c.fat.input1(), fiber = c.fiber.takeIf { it > 0 }?.input1().orEmpty(),
    sugar = c.sugar.takeIf { it > 0 }?.input1().orEmpty(), sodium = c.sodium.takeIf { it > 0 }?.input1().orEmpty()
)

private fun ingFromRecent(f: Food, key: Long): IngRow {
    fun v(d: Double) = d.takeIf { it > 0 }?.input1().orEmpty()
    val grams = f.grams.takeIf { it > 0 }?.toString().orEmpty()
    val fiber = v(f.fiber)
    val sugar = v(f.sugar)
    val sodium = v(f.sodium)
    val kcal = f.kcal.input1()
    val protein = f.protein.input1()
    val carbs = f.carbs.input1()
    val fat = f.fat.input1()
    return IngRow(
        key = key, name = f.text, grams = grams,
        kcal = kcal, protein = protein, carbs = carbs, fat = fat,
        fiber = fiber, sugar = sugar, sodium = sodium,
        base = baseOf(f.grams, kcal, protein, carbs, fat, fiber, sugar, sodium)
    )
}

/** Remembers the currently shown values at the current weight as the new scaling base. */
private fun IngRow.rebased(): IngRow = copy(base = baseOf(grams.toIntOrNull() ?: 0, kcal, protein, carbs, fat, fiber, sugar, sodium))

/** Changes the portion and rescales the ingredient values from the stable base weight. */
private fun IngRow.rescaled(newText: String): IngRow {
    val typed = newText.filter(Char::isDigit).take(4)
    val raw = typed.toIntOrNull() ?: 0
    val new = raw.coerceIn(0, 5000)
    val clean = if (new > 0) new.toString() else ""
    val b = base
    if (b != null && b.grams > 0 && new > 0) {
        if (new == b.grams) return copy(
            grams = clean, kcal = b.kcal, protein = b.protein, carbs = b.carbs, fat = b.fat,
            fiber = b.fiber, sugar = b.sugar, sodium = b.sodium
        )
        val r = new.toDouble() / b.grams
        fun s(v: String): String = parseDecimal(v)?.let { (it * r).round1().coerceAtLeast(0.0).input1() } ?: v
        return copy(
            grams = clean, kcal = s(b.kcal), protein = s(b.protein), carbs = s(b.carbs), fat = s(b.fat),
            fiber = s(b.fiber), sugar = s(b.sugar), sodium = s(b.sodium)
        )
    }
    return copy(grams = clean)
}

/**
 * Builds or edits a dish: name, meal, planned flag and any number of ingredients. An ingredient can be
 * looked up by text ("Migros Bio Joghurt 150 g" -> online/history/remembered products), picked from
 * recent foods or favorites, or added manually with fully editable values.
 */
@Composable
fun DishBuilderDialog(
    vm: MainViewModel, date: LocalDate, initialDish: Dish? = null, initialItems: List<Food> = emptyList(),
    defaultMeal: String, onDismiss: () -> Unit, onSaved: (String) -> Unit = {}
) {
    val ctx = LocalContext.current
    val recent by vm.recentFoods.collectAsStateWithLifecycle()
    val custom by vm.customFoods.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf(initialDish?.name ?: "") }
    var meal by remember { mutableStateOf(com.example.healthcoach.data.normalizeMeal(initialDish?.meal ?: defaultMeal) ?: defaultMeal) }
    // Only a fully planned dish starts checked; a mixed dish keeps eaten ingredients eaten by default.
    var planned by remember { mutableStateOf(initialItems.isNotEmpty() && initialItems.all { it.planned }) }
    var seq by remember { mutableLongStateOf(1L) }
    var rows by remember { mutableStateOf(initialItems.map { ingFromFood(it, seq++) }) }
    var expandedKey by remember { mutableStateOf<Long?>(null) }
    var input by rememberSaveable { mutableStateOf("") }
    var inputGrams by rememberSaveable { mutableStateOf("") }
    var looking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun rInt(v: String) = v.toIntOrNull() ?: 0
    fun addRow(r: IngRow) { rows = rows + r; expandedKey = r.key; message = null }

    fun addManual() {
        val text = input.trim()
        if (text.isBlank()) return
        val split = splitAmount(text)
        val g = inputGrams.toIntOrNull() ?: split?.second ?: 100
        addRow(IngRow(seq++, name = split?.first ?: text, grams = g.coerceIn(1, 5000).toString(), kcal = "", protein = "", carbs = "", fat = ""))
        input = ""; inputGrams = ""
    }

    fun lookup() {
        val text = input.trim()
        if (text.isBlank() || looking) return
        val g = inputGrams.toIntOrNull() ?: splitAmount(text)?.second ?: 0
        looking = true; message = null
        vm.lookupIngredient(text, g) { m ->
            looking = false
            if (m != null && (m.kcal > 0 || m.protein > 0 || m.carbs > 0 || m.fat > 0)) {
                val fiber = m.fiber.takeIf { it > 0 }?.input1().orEmpty()
                val sugar = m.sugar.takeIf { it > 0 }?.input1().orEmpty()
                val sodium = m.sodium.takeIf { it > 0 }?.input1().orEmpty()
                val kText = m.kcal.input1()
                val pText = m.protein.input1()
                val cText = m.carbs.input1()
                val fText = m.fat.input1()
                addRow(
                    IngRow(
                        seq++, name = m.displayName, grams = m.grams.toString(), kcal = kText,
                        protein = pText, carbs = cText, fat = fText,
                        fiber = fiber, sugar = sugar, sodium = sodium,
                        base = baseOf(m.grams, kText, pText, cText, fText, fiber, sugar, sodium)
                    )
                )
                input = ""; inputGrams = ""
            } else {
                val split = splitAmount(text)
                val fallbackGrams = g.takeIf { it > 0 } ?: split?.second ?: 100
                addRow(IngRow(seq++, name = split?.first ?: text, grams = fallbackGrams.toString(), kcal = "", protein = "", carbs = "", fat = ""))
                input = ""; inputGrams = ""
                message = ctx.getString(R.string.dish_ingredient_lookup_failed)
            }
        }
    }

    val totalKcal = rows.sumOf { numOr0(it.kcal) }
    val totalP = rows.sumOf { numOr0(it.protein) }
    val totalC = rows.sumOf { numOr0(it.carbs) }
    val totalF = rows.sumOf { numOr0(it.fat) }
    val totalFib = rows.sumOf { numOr0(it.fiber) }
    val totalSug = rows.sumOf { numOr0(it.sugar) }
    val totalSod = rows.sumOf { numOr0(it.sodium) }
    val totalGrams = rows.sumOf { rInt(it.grams) }

    AppSheet(
        title = stringResource(if (initialDish == null) R.string.dish_builder_new_title else R.string.dish_builder_edit_title),
        onDismiss = onDismiss, confirmLabel = stringResource(R.string.dish_save), confirmEnabled = rows.isNotEmpty(),
        onConfirm = {
            val items = rows.mapNotNull { r ->
                val n = r.name.trim()
                if (n.isBlank()) null else Food(
                    id = r.foodId, date = date.toString(), text = n.take(70),
                    kcal = numOr0(r.kcal), protein = numOr0(r.protein),
                    carbs = numOr0(r.carbs), fat = numOr0(r.fat),
                    fiber = numOr0(r.fiber), sugar = numOr0(r.sugar),
                    sodium = numOr0(r.sodium), meal = meal,
                    grams = rInt(r.grams).coerceIn(0, 5000), planned = planned, dishId = initialDish?.id ?: 0
                )
            }
            if (items.isEmpty()) return@AppSheet
            val dishName = name.trim().take(70).ifBlank { items.first().text }
            if (initialDish == null) vm.saveDish(dishName, meal, planned, items)
            else vm.updateDish(initialDish, dishName, meal, planned, items)
            onSaved(dishName)
        }
    ) {
        OutlinedTextField(
            name, { name = it.take(70) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.dish_name_label)) },
            placeholder = { Text(stringResource(R.string.dish_name_placeholder)) },
            leadingIcon = { Icon(Icons.Filled.LunchDining, null, tint = Gold) }
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            com.example.healthcoach.data.MEALS.forEach { m ->
                FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(com.example.healthcoach.data.mealLabel(ctx, m)) })
            }
        }

        // ---- add ingredient ----
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surf2.copy(alpha = 0.45f))
                .border(1.dp, Line, RoundedCornerShape(16.dp)).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                input, { input = it.take(70) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.dish_ingredient_hint), fontSize = 11.sp, maxLines = 1) },
                enabled = !looking
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                NumField(stringResource(R.string.dish_ingredient_grams), inputGrams, Modifier.width(104.dp)) { inputGrams = it }
                Button(
                    onClick = { lookup() }, enabled = input.isNotBlank() && !looking,
                    modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    if (looking) {
                        CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.dish_ingredient_looking), fontSize = 12.5.sp, maxLines = 1)
                    } else {
                        Icon(Icons.Filled.Search, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.dish_ingredient_add), fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
            OutlinedButton(
                onClick = { addManual() }, enabled = input.isNotBlank() && !looking,
                modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Icon(Icons.Filled.Add, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.dish_manual_add), fontSize = 12.5.sp, maxLines = 1)
            }
            message?.let { Text(it, color = Orange, fontSize = 11.5.sp) }
            if (custom.isNotEmpty() || recent.isNotEmpty()) {
                Text(stringResource(R.string.dish_quick_add), color = Muted, style = MaterialTheme.typography.labelSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    custom.take(6).forEach { c ->
                        AssistChip(
                            onClick = { addRow(ingFromCustom(c, seq++)) },
                            label = { Text(c.name, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 130.dp)) }
                        )
                    }
                    recent.take(8).forEach { f ->
                        AssistChip(
                            onClick = { addRow(ingFromRecent(f, seq++)) },
                            label = { Text(f.text, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 130.dp)) }
                        )
                    }
                }
            }
        }

        // ---- ingredients ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.dish_ingredients_title).uppercase(Locale.ROOT) + if (rows.isNotEmpty()) " (${rows.size})" else "",
                Modifier.weight(1f), color = Muted, style = MaterialTheme.typography.labelSmall
            )
            if (rows.isNotEmpty()) Text(stringResource(R.string.dish_ingredient_edit_hint), color = Muted, fontSize = 10.sp, maxLines = 1)
        }
        if (rows.isEmpty()) {
            Text(stringResource(R.string.dish_ingredients_empty), color = Muted, fontSize = 13.sp)
        }
        rows.forEachIndexed { i, r ->
            val expanded = expandedKey == r.key
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surf2.copy(alpha = 0.5f))
                    .clickable { expandedKey = if (expanded) null else r.key }.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            r.name.ifBlank { stringResource(R.string.dish_ingredient_field_name) },
                            fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        val missing = r.kcal.isBlank() && r.protein.isBlank() && r.carbs.isBlank() && r.fat.isBlank()
                        val summary = if (missing) stringResource(R.string.dish_value_missing)
                        else listOfNotNull(
                            r.grams.takeIf { it.isNotBlank() }?.let { "$it g" },
                            "${numOr0(r.kcal).fmt1()} kcal",
                            "P ${numOr0(r.protein).fmt1()} · C ${numOr0(r.carbs).fmt1()} · F ${numOr0(r.fat).fmt1()}"
                        ).joinToString(" · ")
                        Text(summary, color = if (missing) Orange else Muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(
                        onClick = { rows = rows.filterIndexed { idx, _ -> idx != i }; if (expandedKey == r.key) expandedKey = null },
                        modifier = Modifier.size(48.dp)
                    ) { Icon(Icons.Filled.Close, stringResource(R.string.pending_remove_item), tint = Muted, modifier = Modifier.size(17.dp)) }
                }
                if (expanded) {
                    OutlinedTextField(
                        r.name, { v -> rows = rows.mapIndexed { idx, x -> if (idx == i) x.copy(name = v.take(60)) else x } },
                        Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.dish_ingredient_field_name), fontSize = 11.sp) }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumField(stringResource(R.string.dish_ingredient_grams), r.grams, Modifier.weight(1f)) { v ->
                            rows = rows.mapIndexed { idx, x -> if (idx == i) x.rescaled(v) else x }
                        }
                        DecimalField(stringResource(R.string.nut_kcal), r.kcal, Modifier.weight(1f)) { v ->
                            rows = rows.mapIndexed { idx, x -> if (idx == i) x.copy(kcal = v).rebased() else x }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DecimalField(stringResource(R.string.nut_protein), r.protein, Modifier.weight(1f)) { v ->
                            rows = rows.mapIndexed { idx, x -> if (idx == i) x.copy(protein = v).rebased() else x }
                        }
                        DecimalField(stringResource(R.string.nut_carbs), r.carbs, Modifier.weight(1f)) { v ->
                            rows = rows.mapIndexed { idx, x -> if (idx == i) x.copy(carbs = v).rebased() else x }
                        }
                        DecimalField(stringResource(R.string.nut_fat), r.fat, Modifier.weight(1f)) { v ->
                            rows = rows.mapIndexed { idx, x -> if (idx == i) x.copy(fat = v).rebased() else x }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DecimalField(stringResource(R.string.dish_fiber_short), r.fiber, Modifier.weight(1f)) { v ->
                            rows = rows.mapIndexed { idx, x -> if (idx == i) x.copy(fiber = v).rebased() else x }
                        }
                        DecimalField(stringResource(R.string.dish_sugar_short), r.sugar, Modifier.weight(1f)) { v ->
                            rows = rows.mapIndexed { idx, x -> if (idx == i) x.copy(sugar = v).rebased() else x }
                        }
                        DecimalField(stringResource(R.string.dish_sodium_short), r.sodium, Modifier.weight(1f)) { v ->
                            rows = rows.mapIndexed { idx, x -> if (idx == i) x.copy(sodium = v).rebased() else x }
                        }
                    }
                }
            }
        }

        // ---- totals ----
        if (rows.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(16.dp), color = Gold.copy(alpha = 0.10f), border = BorderStroke(1.dp, Gold.copy(alpha = 0.35f))) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.dish_total), Modifier.weight(1f), color = Gold, style = MaterialTheme.typography.labelSmall)
                        Text(pluralStringResource(R.plurals.dish_ingredients_count, rows.size, rows.size), color = Muted, fontSize = 11.sp)
                    }
                    Text(
                        "${totalKcal.fmt1()} kcal" + if (totalGrams > 0) " · $totalGrams g" else "",
                        fontSize = 19.sp, fontWeight = FontWeight.Bold, color = TextPrimary
                    )
                    Text(
                        stringResource(R.string.n2_macros_short, totalP.fmt1(), totalC.fmt1(), totalF.fmt1()),
                        color = Muted, fontSize = 12.sp
                    )
                    if (totalFib > 0 || totalSug > 0 || totalSod > 0) Text(
                        stringResource(R.string.n2_totals_extra, totalFib.fmt1(), totalSug.fmt1(), totalSod.fmt1()),
                        color = Muted, fontSize = 11.sp
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().toggleable(value = planned, role = Role.Checkbox) { planned = it },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(planned, null)
            Text(stringResource(R.string.food_detail_planned), fontSize = 13.5.sp)
        }
    }
}

