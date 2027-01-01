package com.example.healthcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LunchDining
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.data.Dish
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.FoodShortcuts
import com.example.healthcoach.data.MEALS
import com.example.healthcoach.data.dishPlannedState
import com.example.healthcoach.data.dishTotals
import com.example.healthcoach.data.fmt1
import com.example.healthcoach.data.mealLabel
import com.example.healthcoach.data.normalizeMeal
import com.example.healthcoach.data.per100
import com.example.healthcoach.data.portionScales
import com.example.healthcoach.data.scaledTo
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun MacroTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.background(accent.copy(alpha = 0.09f), RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label.uppercase(Locale.ROOT), color = accent, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * Detail card for a single diary entry: every macro value, per-100 g values, meal and portion (with
 * quick scale chips). The portion is rescaled live; "Save changes" writes grams, meal and planned flag.
 */
/** The newest day an entry may be moved to: never later than the current day (re-evaluated when the day rolls over). */
internal fun foodMoveDate(picked: LocalDate, today: LocalDate): LocalDate = if (picked.isAfter(today)) today else picked

/** Date for "Log again": offsets 0 and -1 follow the current day across midnight. */
internal fun dishAgainDate(today: LocalDate, dayOffset: Int): LocalDate = today.plusDays(dayOffset.toLong())

@Composable
fun FoodDetailDialog(
    f: Food, dish: Dish?, onDismiss: () -> Unit, onSave: (Food) -> Unit,
    onEdit: () -> Unit, onDelete: () -> Unit, onEaten: () -> Unit,
    onSwap: (() -> Unit)? = null,
    onMove: ((Food) -> Unit)? = null,
    onSaveShortcut: ((Food, String) -> Unit)? = null,
    today: LocalDate = LocalDate.now()
) {
    val ctx = LocalContext.current
    var gramsText by remember(f.id) { mutableStateOf(f.grams.takeIf { it > 0 }?.toString() ?: "") }
    var meal by remember(f.id) { mutableStateOf(normalizeMeal(f.meal) ?: f.meal) }
    var planned by remember(f.id) { mutableStateOf(f.planned) }
    var moveOpen by remember(f.id) { mutableStateOf(false) }
    var moveDate by remember(f.id) {
        mutableStateOf(foodMoveDate(runCatching { LocalDate.parse(f.date) }.getOrElse { today }, today))
    }
    // A day change (or a time zone move backwards) must never leave the move picker on a future day.
    LaunchedEffect(today) { moveDate = foodMoveDate(moveDate, today) }
    var shortcutOpen by remember(f.id) { mutableStateOf(false) }
    var phrase by remember(f.id) { mutableStateOf(FoodShortcuts.normalizePhrase(f.text).take(40)) }
    val current = remember(f, gramsText, meal, planned) {
        val newG = gramsText.toIntOrNull() ?: 0
        val base = if (f.grams > 0 && newG > 0) scaledTo(f, newG) else f.copy(grams = newG.coerceIn(0, 5000))
        base.copy(meal = meal, planned = planned)
    }
    AppSheet(
        title = stringResource(R.string.food_detail_title), onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.food_detail_save_changes),
        onConfirm = { if (current != f) onSave(current) }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(f.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (dish != null) Text(stringResource(R.string.food_detail_of_dish, dish.name), color = Gold, fontSize = 12.sp)
            Text(listOf(f.date, mealLabel(ctx, meal)).joinToString(" · "), color = Muted, fontSize = 12.sp)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MEALS.forEach { m -> FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(mealLabel(ctx, m)) }) }
        }
        NumField(stringResource(R.string.food_detail_portion), gramsText, Modifier.fillMaxWidth()) { gramsText = it }
        val scales = portionScales(f.grams)
        if (scales.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                scales.forEach { (label, g) ->
                    FilterChip(
                        selected = gramsText == g.toString(), onClick = { gramsText = g.toString() },
                        label = { Text("$label · $g g", fontSize = 11.5.sp) }
                    )
                }
            }
        }
        SectionTitle(stringResource(R.string.food_detail_macros))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MacroTile(stringResource(R.string.nut_kcal), current.kcal.fmt1(), Pink, Modifier.weight(1f))
            MacroTile(stringResource(R.string.nut_protein), "${current.protein.fmt1()} g", Blue, Modifier.weight(1f))
            MacroTile(stringResource(R.string.nut_carbs), "${current.carbs.fmt1()} g", Orange, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MacroTile(stringResource(R.string.nut_fat), "${current.fat.fmt1()} g", Purple, Modifier.weight(1f))
            MacroTile(stringResource(R.string.nut_fiber), "${current.fiber.fmt1()} g", Green, Modifier.weight(1f))
            MacroTile(stringResource(R.string.nut_sugar), "${current.sugar.fmt1()} g", Orange, Modifier.weight(1f))
            MacroTile(stringResource(R.string.nut_sodium), "${current.sodium.fmt1()} mg", Blue, Modifier.weight(1f))
        }
        val p100 = per100(current)
        Text(
            if (p100 != null) stringResource(R.string.n2_food_detail_per100, p100.kcal.fmt1(), p100.protein.fmt1(), p100.carbs.fmt1(), p100.fat.fmt1())
            else stringResource(R.string.food_detail_per100_unknown),
            color = Muted, fontSize = 11.5.sp
        )
        Row(
            Modifier.fillMaxWidth().toggleable(value = planned, role = Role.Checkbox) { planned = it },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(planned, null)
            Text(stringResource(R.string.food_detail_planned), fontSize = 13.5.sp)
        }
        if (onSwap != null) {
            OutlinedButton(
                onClick = onSwap, modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Filled.SwapVert, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.food_detail_swap), fontSize = 13.sp)
            }
        }
        if (onMove != null) {
            OutlinedButton(
                onClick = {
                    moveDate = foodMoveDate(runCatching { LocalDate.parse(f.date) }.getOrElse { today }, today)
                    moveOpen = !moveOpen
                },
                modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Filled.CalendarMonth, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.fn_food_move), fontSize = 13.sp)
            }
            if (moveOpen) {
                Surface(shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.55f)) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.fn_food_move_title), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(onClick = { moveDate = moveDate.minusDays(1) }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.nut_prev_day))
                            }
                            Text(
                                moveDate.format(DateTimeFormatter.ofPattern("EEE, d. MMM yyyy", Locale.getDefault())),
                                Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center
                            )
                            IconButton(
                                onClick = { moveDate = foodMoveDate(moveDate.plusDays(1), today) },
                                enabled = moveDate.isBefore(today), modifier = Modifier.size(48.dp)
                            ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.nut_next_day)) }
                        }
                        Text(stringResource(R.string.fn_food_move_hint), color = Muted, fontSize = 11.sp)
                        Button(
                            onClick = { onMove(current.copy(date = moveDate.toString())); moveOpen = false },
                            enabled = moveDate.toString() != f.date, modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) { Text(stringResource(R.string.fn_food_move_confirm), fontSize = 13.sp) }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Icon(Icons.Filled.Edit, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.food_detail_edit), fontSize = 12.5.sp)
            }
            if (f.planned && !planned) TextButton(onClick = onEaten, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(stringResource(R.string.plan_eaten_action), fontSize = 12.5.sp)
            }
            if (onSaveShortcut != null) {
                TextButton(onClick = { phrase = FoodShortcuts.normalizePhrase(f.text).take(40); shortcutOpen = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(stringResource(R.string.x_shortcut_save_action), fontSize = 12.5.sp)
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Icon(Icons.Filled.Delete, null, Modifier.size(16.dp), tint = Warn)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.common_delete), color = Warn, fontSize = 12.5.sp)
            }
        }
    }
    if (shortcutOpen && onSaveShortcut != null) {
        AlertDialog(
            onDismissRequest = { shortcutOpen = false },
            title = { Text(stringResource(R.string.x_shortcut_save_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.x_shortcut_save_dialog_note), color = Muted, fontSize = 12.sp)
                    OutlinedTextField(
                        phrase, { phrase = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.x_shortcut_phrase), maxLines = 1) }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onSaveShortcut.invoke(current, phrase); shortcutOpen = false },
                    enabled = phrase.isNotBlank()
                ) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = { TextButton(onClick = { shortcutOpen = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}

/** Detail card for a dish: totals, macro tiles and every ingredient with its share of the dish calories. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun DishDetailDialog(
    dish: Dish, items: List<Food>, onDismiss: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit,
    onEaten: () -> Unit, onAgain: (LocalDate, String, Double) -> Unit, onIngredient: (Food) -> Unit,
    onSaveRecipe: () -> Unit = {},
    today: LocalDate = LocalDate.now()
) {
    val ctx = LocalContext.current
    val t = remember(items) { dishTotals(items) }
    val plannedState = remember(items) { dishPlannedState(items) }
    val planned = plannedState == 1
    val anyPlanned = plannedState != 0
    var confirmDelete by remember { mutableStateOf(false) }
    var againOpen by remember { mutableStateOf(false) }
    // Offset instead of a fixed date: a dialog left open over midnight still logs to the new "today".
    var againOffset by remember { mutableIntStateOf(0) }
    val againDate = dishAgainDate(today, againOffset)
    var againMeal by remember(dish.meal) { mutableStateOf(normalizeMeal(dish.meal) ?: dish.meal) }
    var againPortions by remember { mutableDoubleStateOf(1.0) }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.dish_delete_confirm_title)) },
            text = { Text(stringResource(R.string.dish_delete_confirm_text, dish.name)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text(stringResource(R.string.common_delete), color = Warn)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } },
        dismissButton = { TextButton(onClick = onEdit) { Text(stringResource(R.string.dish_edit)) } },
        title = { Text(stringResource(R.string.dish_detail_title), maxLines = 1) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.size(38.dp).background(Gold.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Filled.LunchDining, null, tint = Gold, modifier = Modifier.size(20.dp)) }
                    Column(Modifier.weight(1f)) {
                        Text(dish.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            listOf(dish.date, mealLabel(ctx, normalizeMeal(dish.meal) ?: dish.meal)).joinToString(" · "),
                            color = Muted, fontSize = 12.sp
                        )
                    }
                    if (planned || plannedState == 2) Surface(shape = RoundedCornerShape(6.dp), color = Blue.copy(alpha = 0.16f)) {
                        Text(
                            stringResource(if (planned) R.string.nut_planned_badge else R.string.n2_dish_partly_planned),
                            color = Blue, fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MacroTile(stringResource(R.string.nut_kcal), t.kcal.fmt1(), Pink, Modifier.weight(1f))
                    MacroTile(stringResource(R.string.nut_protein), "${t.protein.fmt1()} g", Blue, Modifier.weight(1f))
                    MacroTile(stringResource(R.string.nut_carbs), "${t.carbs.fmt1()} g", Orange, Modifier.weight(1f))
                    MacroTile(stringResource(R.string.nut_fat), "${t.fat.fmt1()} g", Purple, Modifier.weight(1f))
                }
                val detailParts = buildList {
                    if (t.grams > 0) add("${t.grams} g")
                    if (t.fiber > 0) add("${ctx.getString(R.string.nut_fiber)} ${t.fiber.fmt1()} g")
                    if (t.sugar > 0) add("${ctx.getString(R.string.nut_sugar)} ${t.sugar.fmt1()} g")
                    if (t.sodium > 0) add("${ctx.getString(R.string.nut_sodium)} ${t.sodium.fmt1()} mg")
                }
                if (detailParts.isNotEmpty()) Text(detailParts.joinToString(" · "), color = Muted, fontSize = 11.5.sp)
                HorizontalDivider(color = Line.copy(alpha = 0.6f))
                SectionTitle(stringResource(R.string.dish_ingredients_title) + " (${t.count})")
                items.forEach { f ->
                    val share = if (t.kcal > 0) f.kcal * 100.0 / t.kcal else 0.0
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onIngredient(f) }.padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                f.text, Modifier.weight(1f), fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (f.grams > 0) "${f.grams} g · ${f.kcal.fmt1()} kcal" else "${f.kcal.fmt1()} kcal",
                                color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            stringResource(R.string.n2_macros_short, f.protein.fmt1(), f.carbs.fmt1(), f.fat.fmt1()) + " · " +
                                stringResource(R.string.dish_ingredient_share, share.roundToInt()),
                            color = Muted, fontSize = 11.sp
                        )
                        LinearProgressIndicator(
                            progress = { (share / 100.0).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(4.dp),
                            color = Gold, trackColor = Gold.copy(alpha = 0.14f), strokeCap = StrokeCap.Round, drawStopIndicator = {}
                        )
                    }
                }
                Text(stringResource(R.string.dish_ingredient_edit_hint), color = Muted, fontSize = 10.5.sp)
                if (anyPlanned) FilledTonalButton(
                    onClick = onEaten, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) { Text(stringResource(R.string.dish_eaten_action), fontSize = 12.sp) }
                if (againOpen) {
                    Surface(shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.55f)) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.dish_again_details), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.dish_again_date), color = Muted, fontSize = 10.5.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = againOffset == 0, onClick = { againOffset = 0 }, label = { Text(stringResource(R.string.nut_today), fontSize = 11.5.sp) })
                                FilterChip(selected = againOffset == -1, onClick = { againOffset = -1 }, label = { Text(stringResource(R.string.nut_yesterday), fontSize = 11.5.sp) })
                            }
                            Text(stringResource(R.string.dish_again_meal), color = Muted, fontSize = 10.5.sp)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                                MEALS.forEach { m ->
                                    FilterChip(selected = againMeal == m, onClick = { againMeal = m }, label = { Text(mealLabel(ctx, m), fontSize = 11.5.sp, maxLines = 1, softWrap = false) })
                                }
                            }
                            Text(stringResource(R.string.dish_again_portion), color = Muted, fontSize = 10.5.sp)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                                listOf(0.5 to R.string.plan_half, 1.0 to R.string.plan_one, 2.0 to R.string.plan_two).forEach { (p, label) ->
                                    FilterChip(selected = againPortions == p, onClick = { againPortions = p }, label = { Text(stringResource(label), fontSize = 11.5.sp, maxLines = 1, softWrap = false) })
                                }
                            }
                            Button(
                                onClick = { onAgain(againDate, againMeal, againPortions) },
                                modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp)
                            ) { Text(stringResource(R.string.dish_again_confirm), fontSize = 12.5.sp) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { againOpen = !againOpen }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(stringResource(R.string.dish_again), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = onSaveRecipe, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(stringResource(R.string.dish_save_recipe), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { confirmDelete = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Icon(Icons.Filled.Delete, null, Modifier.size(16.dp), tint = Warn)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.dish_delete), color = Warn, fontSize = 12.sp)
                    }
                }
            }
        }
    )
}
