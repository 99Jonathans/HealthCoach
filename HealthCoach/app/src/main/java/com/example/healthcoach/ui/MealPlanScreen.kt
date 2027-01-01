package com.example.healthcoach.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.PlanUndo
import com.example.healthcoach.addPlanEntry
import com.example.healthcoach.addPlanFromFood
import com.example.healthcoach.addPlanFromRecipe
import com.example.healthcoach.addShoppingItem
import com.example.healthcoach.autoFillPlanWeek
import com.example.healthcoach.batchCook
import com.example.healthcoach.clearDoneShopping
import com.example.healthcoach.clearPlanShopping
import com.example.healthcoach.clearPlanWeek
import com.example.healthcoach.copyPlanDay
import com.example.healthcoach.copyPlanMeal
import com.example.healthcoach.copyPreviousPlanWeek
import com.example.healthcoach.deletePlanEntry
import com.example.healthcoach.deleteShoppingItem
import com.example.healthcoach.fillShoppingFromPlan
import com.example.healthcoach.openPlan
import com.example.healthcoach.planEntryEaten
import com.example.healthcoach.planWeekToday
import com.example.healthcoach.restoreShoppingItem
import com.example.healthcoach.shiftPlanWeek
import com.example.healthcoach.toggleShopping
import com.example.healthcoach.undoPlanEntryEaten
import com.example.healthcoach.updatePlanServings
import com.example.healthcoach.updateShoppingItem
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.PlanEntry
import com.example.healthcoach.data.SavedRecipe
import com.example.healthcoach.data.ShoppingItem
import com.example.healthcoach.data.fmt1
import com.example.healthcoach.data.mealLabel
import com.example.healthcoach.data.normalizeMeal
import com.example.healthcoach.data.parseDecimal
import com.example.healthcoach.data.shoppingText
import com.example.healthcoach.data.weekStart
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Selected plan day after a day rollover: follows today only when today was selected before. */
internal fun mealPlanDayAfterRollover(selectedDay: String, previousToday: String, newToday: String): String =
    if (selectedDay == previousToday) newToday else selectedDay

/** Full-screen weekly meal plan (Mon-Sun) with recipe/food picker, auto-fill and a checkable shopping list. */
@Composable
fun MealPlanScreen(vm: MainViewModel, onBack: () -> Unit) {
    val weekStart by vm.planWeekStart.collectAsStateWithLifecycle()
    val todayKey by vm.todayKey.collectAsStateWithLifecycle()
    val today = remember(todayKey) { runCatching { LocalDate.parse(todayKey) }.getOrDefault(LocalDate.now()) }
    val entries by vm.planEntries.collectAsStateWithLifecycle()
    val shopping by vm.shopping.collectAsStateWithLifecycle()
    val recipes by vm.recipes.collectAsStateWithLifecycle()
    val custom by vm.customFoods.collectAsStateWithLifecycle()
    val statsFood by vm.dayStatsFood.collectAsStateWithLifecycle()
    val targets by vm.targets.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selectedDay by rememberSaveable { mutableStateOf(todayKey) }
    var lastTodayKey by rememberSaveable { mutableStateOf(todayKey) }
    var addFor by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var copyDayOpen by remember { mutableStateOf(false) }
    var servingsFor by remember { mutableStateOf<PlanEntry?>(null) }
    var batchFor by remember { mutableStateOf<PlanEntry?>(null) }
    val weekDays = remember(weekStart) { (0..6).map { weekStart.plusDays(it.toLong()) } }
    // Keep "today" selected across midnight; a day the user picked on purpose stays put.
    LaunchedEffect(todayKey) {
        selectedDay = mealPlanDayAfterRollover(selectedDay, lastTodayKey, todayKey)
        lastTodayKey = todayKey
    }
    // When switching weeks keep a day inside the shown week selected.
    LaunchedEffect(weekStart) {
        if (selectedDay < weekStart.toString() || selectedDay > weekStart.plusDays(6).toString()) {
            selectedDay = if (today in weekDays) today.toString() else weekStart.toString()
        }
    }
    BackHandler(enabled = true, onBack = onBack)

    Surface(Modifier.fillMaxSize(), color = Color.Transparent, contentColor = TextPrimary) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.ui_back)) }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.plan_title), style = MaterialTheme.typography.titleLarge)
                val fmt = DateTimeFormatter.ofPattern("d. MMM", Locale.getDefault())
                Text(
                    "${weekDays.first().format(fmt)} – ${weekDays.last().format(fmt)}",
                    color = Muted, fontSize = 12.sp
                )
            }
            IconButton(onClick = { vm.planWeekToday(); selectedDay = today.toString() }) {
                Icon(Icons.Filled.CalendarMonth, stringResource(R.string.plan_today), tint = Gold)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.shiftPlanWeek(-1) }) { Icon(Icons.Filled.ChevronLeft, stringResource(R.string.plan_prev_week)) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { vm.planWeekToday(); selectedDay = today.toString() }) { Text(stringResource(R.string.plan_today)) }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { vm.shiftPlanWeek(1) }) { Icon(Icons.Filled.ChevronRight, stringResource(R.string.plan_next_week)) }
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            SegmentedButton(
                selected = tab == 0, onClick = { tab = 0 },
                shape = SegmentedButtonDefaults.itemShape(0, 2)
            ) { Text(stringResource(R.string.plan_tab_plan), fontSize = 13.sp) }
            SegmentedButton(
                selected = tab == 1, onClick = { tab = 1 },
                shape = SegmentedButtonDefaults.itemShape(1, 2)
            ) { Text(stringResource(R.string.plan_tab_shopping) + if (shopping.isNotEmpty()) " (${shopping.count { !it.done }})" else "", fontSize = 13.sp) }
        }

        if (tab == 0) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        weekDays.forEach { d ->
                            val sel = d.toString() == selectedDay
                            val planned = entries.filter { it.date == d.toString() }.sumOf { it.kcal }
                            val accent = if (d == today) Gold else Green
                            Surface(
                                modifier = Modifier.weight(1f).clickable { selectedDay = d.toString() },
                                shape = RoundedCornerShape(14.dp),
                                color = if (sel) accent.copy(alpha = 0.2f) else Surf,
                                border = BorderStroke(1.dp, if (sel) accent else Line)
                            ) {
                                Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        d.format(DateTimeFormatter.ofPattern("EE", Locale.getDefault())).take(2),
                                        color = if (sel) accent else Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold
                                    )
                                    Text("${d.dayOfMonth}", fontSize = 16.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                                    Text(
                                        if (planned > 0) planned.fmt1() else "·",
                                        color = if (planned > 0 && targets.kcal > 0 && planned > targets.kcal) Warn else Muted,
                                        fontSize = 9.sp, maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.autoFillPlanWeek() }, Modifier.weight(1f)) {
                            Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.plan_week_autofill), fontSize = 12.sp, maxLines = 1)
                        }
                        OutlinedButton(onClick = { vm.openPlan(); tab = 1 }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Icon(Icons.Filled.ShoppingCart, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.plan_tab_shopping), fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { vm.copyPreviousPlanWeek() }, Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) { Text(stringResource(R.string.plan_copy_prev), fontSize = 11.5.sp, maxLines = 2) }
                        OutlinedButton(
                            onClick = { copyDayOpen = true }, Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) { Text(stringResource(R.string.n2_plan_copy_day), fontSize = 11.5.sp, maxLines = 2) }
                        OutlinedButton(
                            onClick = { confirmClear = true }, Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) { Text(stringResource(R.string.plan_clear_week), fontSize = 11.5.sp, maxLines = 2) }
                    }
                }
                PlanUndo.lastEaten?.let { (p, _) ->
                    item {
                        Row(
                            Modifier.fillMaxWidth().background(Surf2.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(R.string.n2_plan_undo_eaten) + ": " + p.name, Modifier.weight(1f),
                                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            TextButton(onClick = { vm.undoPlanEntryEaten() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Text(stringResource(R.string.common_undo), fontSize = 12.sp)
                            }
                        }
                    }
                }
                item {
                    val weekK = entries.sumOf { it.kcal } / 7
                    val weekP = entries.sumOf { it.protein } / 7
                    val weekC = entries.sumOf { it.carbs } / 7
                    val weekF = entries.sumOf { it.fat } / 7
                    val daySum = entries.filter { it.date == selectedDay }
                    Surface(shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.45f)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            // The string resources below use %d; round only for the shown totals.
                            Text(
                                stringResource(R.string.plan_week_totals, weekK.roundToInt(), weekP.roundToInt(), weekC.roundToInt(), weekF.roundToInt()),
                                color = Muted, fontSize = 11.sp
                            )
                            if (daySum.isNotEmpty()) Text(
                                stringResource(
                                    R.string.plan_week_totals_day, daySum.sumOf { it.kcal }.roundToInt(), daySum.sumOf { it.protein }.roundToInt(),
                                    daySum.sumOf { it.carbs }.roundToInt(), daySum.sumOf { it.fat }.roundToInt()
                                ),
                                color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium
                            )
                            if (daySum.isNotEmpty() && targets.kcal > 0) {
                                val plannedKcal = daySum.sumOf { it.kcal }
                                Text(
                                    stringResource(R.string.fn_plan_day_target, plannedKcal.fmt1(), targets.kcal),
                                    color = if (plannedKcal > targets.kcal) Warn else Muted, fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
                val day = LocalDate.parse(selectedDay)
                val dayEntries = entries.filter { it.date == selectedDay }
                if (dayEntries.isEmpty()) item {
                    AppCard(stringResource(R.string.plan_title), Gold) {
                        Text(stringResource(R.string.plan_empty_day), color = Muted, fontSize = 13.sp)
                    }
                }
                items(listOf("breakfast", "lunch", "dinner", "snack")) { meal ->
                    MealSection(
                        vm = vm, date = day, meal = meal, entries = dayEntries.filter { it.meal == meal },
                        onAdd = { addFor = selectedDay to meal }, onEditServings = { servingsFor = it },
                        onBatch = { batchFor = it },
                        onCopyMeal = { vm.copyPlanMeal(day, meal, day.plusDays(1), meal) }
                    )
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        } else {
            ShoppingTab(
                vm = vm, shopping = shopping,
                onShare = {
                    val text = shoppingText(shopping)
                    if (text.isBlank()) android.widget.Toast.makeText(ctx, ctx.getString(R.string.shop_share_empty), android.widget.Toast.LENGTH_SHORT).show()
                    else runCatching {
                        ctx.startActivity(
                            Intent.createChooser(
                                Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, ctx.getString(R.string.shop_share_header))
                                    putExtra(Intent.EXTRA_TEXT, ctx.getString(R.string.shop_share_header) + "\n\n" + text)
                                }, ctx.getString(R.string.plan_share_title)
                            )
                        )
                    }
                }
            )
        }
    }

    addFor?.let { (dateStr, meal) ->
        val recentPlanFoods = statsFood.filter { !it.planned }.sortedByDescending { it.id }.distinctBy { it.text.trim().lowercase(Locale.ROOT) }.take(8)
        AddPlanDialog(vm, LocalDate.parse(dateStr), meal, recipes, custom, recentPlanFoods) { addFor = null }
    }
    if (copyDayOpen) {
        val from = LocalDate.parse(selectedDay)
        var target by remember(selectedDay) { mutableStateOf(from.plusDays(1)) }
        AlertDialog(
            onDismissRequest = { copyDayOpen = false },
            title = { Text(stringResource(R.string.n2_plan_copy_day)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.n2_plan_copy_to_date), color = Muted, fontSize = 12.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1L..7L).forEach { off ->
                            val d = from.plusDays(off)
                            FilterChip(
                                selected = target == d, onClick = { target = d },
                                label = { Text(d.format(DateTimeFormatter.ofPattern("EEE d.M.", Locale.getDefault())), fontSize = 11.5.sp) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.copyPlanDay(from, target); copyDayOpen = false }) {
                    Text(stringResource(R.string.n2_plan_copy_start))
                }
            },
            dismissButton = { TextButton(onClick = { copyDayOpen = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.plan_clear_confirm_title)) },
            text = { Text(stringResource(R.string.plan_clear_confirm_text)) },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; vm.clearPlanWeek() }) {
                    Text(stringResource(R.string.plan_clear_week), color = Warn)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
    batchFor?.let { p ->
        var portions by remember(p.id) { mutableIntStateOf(2) }
        AlertDialog(
            onDismissRequest = { batchFor = null },
            title = { Text(stringResource(R.string.x_plan_batch_dialog_title, p.name), maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.x_plan_batch_dialog_note), fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (2..8).forEach { n ->
                            FilterChip(
                                selected = portions == n, onClick = { portions = n },
                                label = { Text(stringResource(R.string.x_plan_batch_portions, n), fontSize = 12.sp) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.batchCook(p, portions); batchFor = null }) {
                    Text(stringResource(R.string.x_plan_batch_confirm))
                }
            },
            dismissButton = { TextButton(onClick = { batchFor = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
    servingsFor?.let { p ->
        AlertDialog(
            onDismissRequest = { servingsFor = null },
            title = { Text(stringResource(R.string.plan_servings_pick_title, p.name), maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.5, 1.0, 1.5, 2.0, 3.0).chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { v ->
                                FilterChip(
                                    selected = p.servingsX100 == (v * 100).toInt(),
                                    onClick = { vm.updatePlanServings(p, v); servingsFor = null },
                                    label = { Text(com.example.healthcoach.data.servingsLabel((v * 100).toInt())) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { servingsFor = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
    }
}

@Composable
private fun MealSection(
    vm: MainViewModel, date: LocalDate, meal: String, entries: List<PlanEntry>, onAdd: () -> Unit,
    onEditServings: (PlanEntry) -> Unit = {}, onBatch: (PlanEntry) -> Unit = {},
    onCopyMeal: () -> Unit = {}
) {
    val accent = when (meal) {
        "breakfast" -> Orange
        "lunch" -> Green
        "dinner" -> Blue
        else -> Pink
    }
    AppCard(mealLabel(LocalContext.current, meal), accent) {
        if (entries.isEmpty()) {
            Text(stringResource(R.string.plan_empty_day), color = Muted, fontSize = 12.sp)
        }
        entries.forEach { p ->
            Row(
                Modifier.fillMaxWidth().background(Surf2.copy(alpha = 0.5f), RoundedCornerShape(14.dp)).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(p.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${p.kcal.fmt1()} kcal · P ${p.protein.fmt1()} · C ${p.carbs.fmt1()} · F ${p.fat.fmt1()}",
                        color = Muted, fontSize = 11.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.plan_edit_portions, com.example.healthcoach.data.servingsLabel(p.servingsX100)),
                            color = accent, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable { onEditServings(p) }
                        )
                        if (p.ingredients.isNotBlank()) {
                            TextButton(
                                onClick = { onBatch(p) },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier.height(24.dp)
                            ) { Text(stringResource(R.string.x_plan_batch_action), fontSize = 11.sp) }
                        }
                    }
                }
                IconButton(onClick = { vm.planEntryEaten(p) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Check, stringResource(R.string.plan_eaten_action), tint = Green)
                }
                IconButton(onClick = { vm.deletePlanEntry(p) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.DeleteOutline, stringResource(R.string.plan_delete), tint = Muted)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onAdd, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.plan_add_meal), fontSize = 13.sp)
            }
            if (entries.isNotEmpty()) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onCopyMeal, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.n2_plan_copy_meal), fontSize = 11.5.sp, maxLines = 1)
                }
            }
        }
    }
}

/** Simple shopping category from the item name (display grouping only, nothing stored). German and English names. */
internal fun shopCategory(name: String): Int {
    val n = name.lowercase(Locale.ROOT)
    fun has(vararg keys: String) = keys.any { n.contains(it) }
    return when {
        has(
            "apfel", "banane", "tomate", "gurke", "salat", "karotte", "möhre", "zwiebel", "kartoffel", "paprika",
            "zucchini", "beere", "obst", "gemüse", "brokkoli", "spinat", "pilz", "champignon", "avocado", "zitrone",
            "orange", "birne", "traube", "lauch", "knoblauch", "kräuter", "petersilie", "basilikum",
            "apple", "banana", "tomato", "cucumber", "salad", "lettuce", "carrot", "onion", "potato", "pepper",
            "zucchini", "berr", "fruit", "vegetable", "veggie", "broccoli", "spinach", "mushroom", "avocado",
            "lemon", "lime", "orange", "pear", "grape", "leek", "garlic", "herb", "parsley", "basil"
        ) -> 0
        has("milch", "joghurt", "käse", "quark", "butter", "sahne", "skyr", "kefir", "milk", "yogurt", "yoghurt", "cheese", "curd", "cream", "egg") -> 1
        has(
            "hähnchen", "huhn", "rind", "schwein", "hack", "fisch", "lachs", "thunfisch", "garnele", "steak", "wurst",
            "schinken", "pute", "tofu", "bacon", "fleisch", "chicken", "beef", "pork", "mince", "fish", "salmon",
            "tuna", "shrimp", "prawn", "sausage", "ham", "turkey", "meat", "lamb"
        ) -> 2
        has("brot", "brötchen", "baguette", "toast", "brezel", "croissant", "bread", "roll", "bun", "pretzel") -> 3
        has(
            "nudel", "pasta", "spaghetti", "reis", "mehl", "hafer", "müsli", "öl", "essig", "salz", "pfeffer", "zucker",
            "sauce", "passata", "kichererbse", "bohne", "linse", "honig", "nuss", "mandel", "senf", "ketchup", "dose",
            "noodle", "rice", "flour", "oat", "muesli", "cereal", "oil", "vinegar", "salt", "sugar", "sauce",
            "chickpea", "bean", "lentil", "honey", "nut", "almond", "mustard", "can", "tin", "canned"
        ) -> 4
        else -> 5
    }
}

@Composable
private fun shopGroupLabel(cat: Int): String = stringResource(
    when (cat) {
        0 -> R.string.n2_shop_group_produce
        1 -> R.string.n2_shop_group_dairy
        2 -> R.string.n2_shop_group_meat
        3 -> R.string.n2_shop_group_bakery
        4 -> R.string.n2_shop_group_pantry
        else -> R.string.n2_shop_group_other
    }
)

@Composable
private fun ShoppingTab(vm: MainViewModel, shopping: List<ShoppingItem>, onShare: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var editItem by remember { mutableStateOf<ShoppingItem?>(null) }
    val groups = (0..5).map { cat -> cat to shopping.filter { shopCategory(it.name) == cat } }.filter { it.second.isNotEmpty() }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            AppCard(stringResource(R.string.shop_title), Gold) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name, { name = it.take(60) }, Modifier.weight(1.4f),
                        placeholder = { Text(stringResource(R.string.shop_item_name), fontSize = 12.sp, maxLines = 1) },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = amount, { amount = it.take(20) }, Modifier.weight(0.7f),
                        placeholder = { Text(stringResource(R.string.shop_item_amount), fontSize = 12.sp, maxLines = 1) },
                        singleLine = true
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.addShoppingItem(name, amount); name = ""; amount = "" },
                        modifier = Modifier.weight(1f), enabled = name.isNotBlank()
                    ) { Text(stringResource(R.string.shop_add), fontSize = 12.sp) }
                    OutlinedButton(onClick = { vm.fillShoppingFromPlan() }, modifier = Modifier.weight(1.5f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text(stringResource(R.string.shop_fill_from_plan), fontSize = 11.sp, maxLines = 2)
                    }
                }
            }
        }
        PlanUndo.lastShopping?.let { removed ->
            item {
                Row(
                    Modifier.fillMaxWidth().background(Surf2.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.n2_shop_item_removed, removed.name), Modifier.weight(1f),
                        fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    TextButton(onClick = { vm.restoreShoppingItem() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text(stringResource(R.string.common_undo), fontSize = 12.sp)
                    }
                }
            }
        }
        if (shopping.isEmpty()) item {
            Text(
                stringResource(R.string.shop_empty), color = Muted, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
            )
        } else item {
            Text(stringResource(R.string.n2_shop_tap_hint), color = Muted, fontSize = 11.sp)
        }
        groups.forEach { (cat, list) ->
            item(key = "shop-head-$cat") {
                Text(
                    shopGroupLabel(cat).uppercase(Locale.ROOT), color = Gold, fontSize = 10.5.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                )
            }
            items(list, key = { it.id }) { s ->
                Row(
                    Modifier.fillMaxWidth().background(Surf, RoundedCornerShape(14.dp))
                        .clickable { editItem = s }.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = s.done,
                        onCheckedChange = { vm.toggleShopping(s) },
                        colors = CheckboxDefaults.colors(checkedColor = Green, uncheckedColor = Muted)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            s.name,
                            fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            textDecoration = if (s.done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                            color = if (s.done) Muted else TextPrimary
                        )
                        if (s.amount.isNotBlank()) Text(s.amount, color = Muted, fontSize = 11.sp)
                    }
                    IconButton(onClick = { editItem = s }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Edit, stringResource(R.string.common_edit), tint = Muted, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = { vm.deleteShoppingItem(s) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.DeleteOutline, stringResource(R.string.plan_delete), tint = Muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        if (shopping.isNotEmpty()) item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (shopping.any { it.done }) {
                    TextButton(onClick = { vm.clearDoneShopping() }, Modifier.weight(1f)) {
                        Text(stringResource(R.string.shop_clear_done), fontSize = 12.sp, maxLines = 1)
                    }
                }
                if (shopping.any { it.fromPlan }) {
                    TextButton(onClick = { vm.clearPlanShopping() }, Modifier.weight(1f)) {
                        Text(stringResource(R.string.shop_clear_planned), fontSize = 12.sp, maxLines = 1)
                    }
                }
                Button(onClick = onShare, Modifier.weight(1f)) {
                    Icon(Icons.Filled.Share, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.shop_share), fontSize = 12.sp, maxLines = 1)
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
    editItem?.let { item ->
        var editName by remember(item.id) { mutableStateOf(item.name) }
        var editAmount by remember(item.id) { mutableStateOf(item.amount) }
        AlertDialog(
            onDismissRequest = { editItem = null },
            title = { Text(stringResource(R.string.n2_shop_edit_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(editName, { editName = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.shop_item_name)) })
                    OutlinedTextField(editAmount, { editAmount = it.take(20) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.shop_item_amount)) })
                }
            },
            confirmButton = {
                TextButton(enabled = editName.isNotBlank(), onClick = {
                    vm.updateShoppingItem(item, editName, editAmount); editItem = null
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = { TextButton(onClick = { editItem = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}

@Composable
private fun AddPlanDialog(
    vm: MainViewModel, date: LocalDate, meal: String, recipes: List<SavedRecipe>,
    custom: List<com.example.healthcoach.data.CustomFood>, recent: List<Food> = emptyList(), onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var name by rememberSaveable { mutableStateOf("") }
    var kcal by rememberSaveable { mutableStateOf("") }
    var protein by rememberSaveable { mutableStateOf("") }
    var carbs by rememberSaveable { mutableStateOf("") }
    var fat by rememberSaveable { mutableStateOf("") }
    var fiber by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.plan_pick_title, mealLabel(ctx, meal))) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (recipes.isNotEmpty()) {
                    Text(stringResource(R.string.plan_pick_recipes).uppercase(Locale.ROOT), color = Gold, style = MaterialTheme.typography.labelSmall)
                    recipes.forEach { r ->
                        Row(
                            Modifier.fillMaxWidth().background(Surf2.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                                .clickable { vm.addPlanFromRecipe(r, date, meal, 1.0); onDismiss() }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Restaurant, null, tint = Green, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(r.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${r.kcal.fmt1()} kcal · " + stringResource(R.string.n2_macros_short, r.protein.fmt1(), r.carbs.fmt1(), r.fat.fmt1()),
                                    color = Muted, fontSize = 11.sp
                                )
                            }
                            TextButton(onClick = { vm.addPlanFromRecipe(r, date, meal, 0.5); onDismiss() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Text(stringResource(R.string.plan_half), fontSize = 10.sp, maxLines = 1)
                            }
                        }
                    }
                }
                if (custom.isNotEmpty()) {
                    Text(stringResource(R.string.plan_pick_favorites).uppercase(Locale.ROOT), color = Gold, style = MaterialTheme.typography.labelSmall)
                    custom.take(12).forEach { c ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.addPlanEntry(c.name, c.kcal, c.protein, c.carbs, c.fat, fiber = c.fiber, date = date, meal = meal, sugar = c.sugar, sodium = c.sodium); onDismiss() }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(c.name, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${c.kcal.fmt1()} kcal", color = Muted, fontSize = 11.sp)
                        }
                    }
                }
                if (recent.isNotEmpty()) {
                    Text(stringResource(R.string.n2_plan_pick_recent).uppercase(Locale.ROOT), color = Gold, style = MaterialTheme.typography.labelSmall)
                    recent.forEach { f ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.addPlanFromFood(f, date, meal); onDismiss() }
                                .padding(horizontal = 4.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(f.text, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${f.kcal.fmt1()} kcal", color = Muted, fontSize = 11.sp)
                        }
                    }
                }
                if (recipes.isEmpty() && custom.isEmpty() && recent.isEmpty()) {
                    Text(stringResource(R.string.plan_pick_empty), color = Muted, fontSize = 12.sp)
                }
                HorizontalDivider(color = Line)
                Text(stringResource(R.string.plan_pick_manual).uppercase(Locale.ROOT), color = Gold, style = MaterialTheme.typography.labelSmall)
                OutlinedTextField(
                    value = name, { name = it.take(60) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.plan_pick_name), fontSize = 12.sp) }, singleLine = true
                )
                fun decimalFilter(s: String) = s.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(6)
                OutlinedTextField(
                    value = kcal, { kcal = decimalFilter(it) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.plan_pick_kcal), fontSize = 12.sp) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(protein, { protein = decimalFilter(it) }, Modifier.weight(1f), singleLine = true,
                        label = { Text(stringResource(R.string.nut_protein_g), fontSize = 11.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(carbs, { carbs = decimalFilter(it) }, Modifier.weight(1f), singleLine = true,
                        label = { Text(stringResource(R.string.nut_carbs_g), fontSize = 11.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(fat, { fat = decimalFilter(it) }, Modifier.weight(1f), singleLine = true,
                        label = { Text(stringResource(R.string.nut_fat_g), fontSize = 11.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
                OutlinedTextField(fiber, { fiber = decimalFilter(it) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.nut_fiber_g_optional), fontSize = 12.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    vm.addPlanEntry(
                        name, parseDecimal(kcal) ?: 0.0, parseDecimal(protein) ?: 0.0, parseDecimal(carbs) ?: 0.0,
                        parseDecimal(fat) ?: 0.0, fiber = parseDecimal(fiber) ?: 0.0, date = date, meal = meal
                    )
                    onDismiss()
                },
                enabled = name.isNotBlank() && ((parseDecimal(kcal) ?: 0.0) > 0.0 || (parseDecimal(protein) ?: 0.0) > 0.0)
            ) { Text(stringResource(R.string.plan_pick_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}
