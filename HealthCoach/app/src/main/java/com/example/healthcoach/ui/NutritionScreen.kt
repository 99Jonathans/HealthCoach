package com.example.healthcoach.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.example.healthcoach.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.Targets
import com.example.healthcoach.data.*
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private class Editor(val food: Food?, val meal: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NutritionScreen(vm: MainViewModel, snackbar: SnackbarHostState, onAskCoach: () -> Unit) {
    val food by vm.dayFood.collectAsStateWithLifecycle()
    val date by vm.selectedDate.collectAsStateWithLifecycle()
    val targets by vm.targets.collectAsStateWithLifecycle()
    val recent by vm.recentFoods.collectAsStateWithLifecycle()
    val water by vm.water.collectAsStateWithLifecycle()
    val scanned by vm.scanned.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val custom by vm.customFoods.collectAsStateWithLifecycle()
    val templates by vm.templates.collectAsStateWithLifecycle()
    val waterGoal by vm.waterGoal.collectAsStateWithLifecycle()
    val statsFood by vm.statsFood.collectAsStateWithLifecycle()
    val statsWater by vm.statsWater.collectAsStateWithLifecycle()
    val activeFast by vm.activeFast.collectAsStateWithLifecycle()
    val fastHistory by vm.fastHistory.collectAsStateWithLifecycle()
    val fastGoalMin by vm.fastGoalMin.collectAsStateWithLifecycle()
    val openPhotoReq by vm.openPhoto.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current

    var editor by remember { mutableStateOf<Editor?>(null) }
    var showTargets by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var fabOpen by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var showLibrary by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showRecipe by remember { mutableStateOf(false) }
    var lastMeal by remember { mutableStateOf(suggestedMeal()) } // keeps the meal preset while logging several foods
    var templateFor by remember { mutableStateOf<String?>(null) }
    var photoMenu by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf<String?>(null) } // source meal being copied
    var fastingOpen by rememberSaveable { mutableStateOf(false) }

    // widget action / shortcut: open the photo chooser
    LaunchedEffect(openPhotoReq) { if (openPhotoReq) { photoMenu = true; vm.consumePhoto() } }

    // ---- photo of a meal -> AI ----
    var photoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) photoUri?.let { vm.logPhoto(it, lastMeal) }
    }
    val pickGallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.logPhoto(uri, lastMeal)
    }
    fun startCamera() {
        val dir = File(ctx.cacheDir, "photos").apply { mkdirs() }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", File.createTempFile("meal_", ".jpg", dir))
        photoUri = uri
        takePicture.launch(uri)
    }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else vm.say(ctx.getString(R.string.nut_camera_permission))
    }
    val fastNotifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun photo() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else camPerm.launch(Manifest.permission.CAMERA)
    }
    BackHandler(enabled = scanning) { scanning = false }

    // ---- voice logging (system speech recognizer) -> Dietitian ----
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == Activity.RESULT_OK && !text.isNullOrBlank()) vm.voiceLog(text)
    }
    fun startVoice() {
        try {
            voice.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, ctx.getString(R.string.nut_voice_prompt))
            )
        } catch (e: ActivityNotFoundException) {
            vm.say(ctx.getString(R.string.nut_voice_unavailable))
        }
    }

    val today = LocalDate.now()
    val kcal = food.sumOf { it.kcal }
    val prot = food.sumOf { it.protein }
    val carbs = food.sumOf { it.carbs }
    val fat = food.sumOf { it.fat }
    val fiber = food.sumOf { it.fiber }
    val sugar = food.sumOf { it.sugar }
    val sodium = food.sumOf { it.sodium }

    fun delete(f: Food) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        vm.deleteFood(f)
        scope.launch {
            if (snackbar.showSnackbar(ctx.getString(R.string.nut_removed_food, f.text), actionLabel = ctx.getString(R.string.common_undo), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
                vm.restoreFood(f)
        }
    }

    fun savedHint() {
        scope.launch {
            if (snackbar.showSnackbar(ctx.getString(R.string.nut_saved_water_hint), actionLabel = ctx.getString(R.string.nut_add_250), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
                vm.addWater(250)
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { DateBar(date, today, { vm.shiftDay(-1) }, { vm.shiftDay(1) }, { vm.goToToday() }) }
            item {
                Surface(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { showSearch = true },
                    shape = RoundedCornerShape(14.dp), color = Surf, border = BorderStroke(1.dp, Line)
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Search, null, tint = Muted, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.nut_search_food), color = Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text(stringResource(R.string.nut_search_hint_short), color = Muted.copy(alpha = 0.7f), fontSize = 11.sp)
                    }
                }
            }
            item { DailySummaryCard(kcal, prot, carbs, fat, fiber, sugar, sodium, targets, onSetTargets = { showTargets = true }, onShowStats = { showStats = true }) }
            item {
                InlineCoach(
                    vm, "nutrition", Pink, onOpenFull = onAskCoach,
                    dateOverride = date.takeIf { it != today }?.toString()
                )
            }
            if (food.isEmpty()) item {
                AppCard(stringResource(R.string.nut_nothing_logged_title), Green) {
                    Text(stringResource(R.string.nut_nothing_logged_text), color = Muted, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            Triple(stringResource(R.string.nut_action_search), Icons.Filled.Search) { showSearch = true },
                            Triple(stringResource(R.string.nut_action_scan), Icons.Filled.QrCodeScanner) { scanning = true }
                        ).forEach { (label, icon, action) ->
                            FilledTonalButton(
                                onClick = action, Modifier.weight(1f).height(70.dp), shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(4.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(icon, null)
                                    Text(label, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            Triple(stringResource(R.string.nut_action_photo), Icons.Filled.PhotoCamera) { photoMenu = true },
                            Triple(stringResource(R.string.nut_action_manual), Icons.Filled.Add) { editor = Editor(null, lastMeal) }
                        ).forEach { (label, icon, action) ->
                            FilledTonalButton(
                                onClick = action, Modifier.weight(1f).height(70.dp), shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(4.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(icon, null)
                                    Text(label, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    OutlinedButton(onClick = { vm.copyYesterday() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.nut_copy_prev_day)) }
                }
            }
            items(MEALS, key = { it }) { meal ->
                MealCard(
                    meal, food.filter { (normalizeMeal(it.meal) ?: "snack") == meal },
                    onAdd = { lastMeal = meal; editor = Editor(null, meal) },
                    onEdit = { editor = Editor(it, meal) },
                    onDelete = { delete(it) },
                    onCopy = { copying = meal },
                    onSaveTemplate = { templateFor = meal }
                )
            }
            if (recent.isNotEmpty() || custom.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionTitle(stringResource(R.string.nut_quick_add_to, mealLabel(ctx, lastMeal)))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        custom.take(4).forEach { c ->
                            AssistChip(
                                onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.logCustom(c, lastMeal); savedHint() },
                                label = { Text(stringResource(R.string.nut_quick_custom, c.name, c.kcal.toString()), maxLines = 1) }
                            )
                        }
                        recent.take(6).forEach { f ->
                            AssistChip(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    vm.addFood(f.text, f.kcal, f.protein, f.carbs, f.fat, lastMeal, fiber = f.fiber, sugar = f.sugar, sodium = f.sodium)
                                    savedHint()
                                },
                                label = { Text("${f.text} \u00B7 ${f.kcal}", maxLines = 1) },
                                leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(16.dp)) }
                            )
                        }
                    }
                }
            }
            item {
                WaterCard(
                    water, waterGoal, { vm.addWater(it) }, { vm.undoWater() },
                    onSetGoal = { ml -> vm.saveWaterGoal(ml) }
                )
            }
            item {
                if (activeFast != null || fastingOpen) {
                    FastingCard(
                        activeFast, fastHistory, fastGoalMin,
                        onStart = {
                            if (Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) fastNotifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                            vm.startFast()
                        },
                        onEnd = { vm.endFast() },
                        onGoal = { vm.setFastGoal(it) }, onDelete = { vm.deleteFast(it) }
                    )
                } else {
                    AppCard(stringResource(R.string.nut_fast_title), Purple, trailing = {
                        TextButton(onClick = { fastingOpen = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Text(stringResource(R.string.nut_fast_open), fontSize = 12.sp)
                        }
                    }) {
                        Text(stringResource(R.string.nut_fast_sub), color = Muted, fontSize = 12.sp)
                    }
                }
            }
            item { Text(stringResource(R.string.nut_swipe_hint), color = Muted, fontSize = 11.sp) }
        }

        // Expandable FAB
        Column(
            Modifier.align(Alignment.BottomEnd).padding(16.dp),
            horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AnimatedVisibility(fabOpen, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExtendedFloatingActionButton(
                        text = { Text(stringResource(R.string.nut_fab_ask_dietitian)) }, icon = { Icon(Icons.Filled.AutoAwesome, null) },
                        onClick = { fabOpen = false; onAskCoach() }, containerColor = Surf2
                    )
                    ExtendedFloatingActionButton(
                        text = { Text(stringResource(R.string.nut_fab_photo)) }, icon = { Icon(Icons.Filled.PhotoCamera, null) },
                        onClick = { fabOpen = false; photoMenu = true }, containerColor = Surf2
                    )
                    ExtendedFloatingActionButton(
                        text = { Text(stringResource(R.string.nut_fab_scan)) }, icon = { Icon(Icons.Filled.QrCodeScanner, null) },
                        onClick = { fabOpen = false; scanning = true }, containerColor = Surf2
                    )
                    ExtendedFloatingActionButton(
                        text = { Text(stringResource(R.string.nut_fab_voice)) }, icon = { Icon(Icons.Filled.Mic, null) },
                        onClick = { fabOpen = false; startVoice() }, containerColor = Surf2
                    )
                    ExtendedFloatingActionButton(
                        text = { Text(stringResource(R.string.nut_fab_library)) }, icon = { Icon(Icons.Filled.Star, null) },
                        onClick = { fabOpen = false; showLibrary = true }, containerColor = Surf2
                    )
                    ExtendedFloatingActionButton(
                        text = { Text(stringResource(R.string.nut_fab_manual)) }, icon = { Icon(Icons.Filled.Add, null) },
                        onClick = { fabOpen = false; editor = Editor(null, lastMeal) }, containerColor = Surf2
                    )
                }
            }
            FloatingActionButton(
                onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); fabOpen = !fabOpen },
                containerColor = Green, contentColor = Color.Black
            ) { Icon(if (fabOpen) Icons.Filled.Close else Icons.Filled.Add, stringResource(if (fabOpen) R.string.common_close else R.string.nut_cd_add)) }
        }

        busy?.let {
            Surface(
                Modifier.align(Alignment.TopCenter).padding(top = 8.dp), shape = RoundedCornerShape(24.dp),
                color = Surf2, shadowElevation = 6.dp
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(it, fontSize = 13.sp)
                }
            }
        }
        if (scanning) BarcodeScannerScreen(onCode = { scanning = false; vm.lookupBarcode(it) }, onClose = { scanning = false })
    }

    editor?.let { e ->
        FoodEditorDialog(
            initial = e.food, defaultMeal = e.meal, onDismiss = { editor = null },
            onSave = { name, k, p, c, f, fib, sug, sod, meal, fav ->
                if (e.food == null) {
                    vm.addFood(name, k, p, c, f, meal, fiber = fib, sugar = sug, sodium = sod)
                    lastMeal = meal; savedHint()
                    if (fav) vm.saveFavorite(name, k, p, c, f, fib)
                } else vm.updateFood(e.food.copy(text = name, kcal = k, protein = p, carbs = c, fat = f, fiber = fib, sugar = sug, sodium = sod, meal = meal))
            },
            onDelete = e.food?.let { f -> { editor = null; delete(f) } }
        )
    }
    if (showTargets) TargetsDialog(targets, { showTargets = false }) { k, p, c, f -> vm.saveTargets(k, p, c, f) }
    if (showStats) NutritionStatsDialog(statsFood, statsWater, targets.protein, onDismiss = { showStats = false })
    scanned?.let { p ->
        PortionDialog(p, onDismiss = { vm.dismissScan() }) { n, k, pr, c, f, fib, sug, sod, m ->
            vm.addFood(n, k, pr, c, f, m, fiber = fib, sugar = sug, sodium = sod); lastMeal = m; savedHint()
        }
    }
    if (showSearch) FoodSearchDialog(
        recent, custom, online = vm.isOnline(), search = { vm.searchFoods(it) },
        onLogRecent = { f ->
            showSearch = false
            vm.addFood(f.text, f.kcal, f.protein, f.carbs, f.fat, lastMeal, fiber = f.fiber, sugar = f.sugar, sodium = f.sodium); savedHint()
        },
        onLogCustom = { c -> showSearch = false; vm.logCustom(c, lastMeal); savedHint() },
        onFavoriteRecent = { f ->
            if (custom.any { it.name.equals(f.text, ignoreCase = true) }) vm.say(ctx.getString(R.string.nut_favorite_exists))
            else {
                vm.saveFavorite(f.text, f.kcal, f.protein, f.carbs, f.fat, f.fiber)
                vm.say(ctx.getString(R.string.nut_favorite_saved))
            }
        },
        onPickProduct = { p -> showSearch = false; vm.scanned.value = p },
        onDismiss = { showSearch = false }
    )
    if (showRecipe) RecipeDialog(onDismiss = { showRecipe = false }) { n, k, p, c, f, fib ->
        vm.saveFavorite(n, k, p, c, f, fib)
        vm.say(ctx.getString(R.string.nut_recipe_saved))
    }
    if (showLibrary) MyFoodsDialog(
        custom, templates, onNewRecipe = { showLibrary = false; showRecipe = true },
        onToggleFavorite = { c -> vm.setCustomFavorite(c, !c.favorite) },
        onLogCustom = { vm.logCustom(it, lastMeal); savedHint() },
        onDeleteCustom = { c ->
            vm.deleteCustom(c)
            scope.launch {
                if (snackbar.showSnackbar(ctx.getString(R.string.nut_removed_food, c.name), actionLabel = ctx.getString(R.string.common_undo), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
                    vm.restoreCustom(c)
            }
        },
        onApplyTemplate = { vm.applyTemplate(it) },
        onDeleteTemplate = { t ->
            vm.deleteTemplate(t)
            scope.launch {
                if (snackbar.showSnackbar(ctx.getString(R.string.nut_removed_food, t.name), actionLabel = ctx.getString(R.string.common_undo), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
                    vm.restoreTemplate(t)
            }
        },
        onDismiss = { showLibrary = false }
    )
    templateFor?.let { m ->
        NameDialog(stringResource(R.string.nut_save_template_title), stringResource(R.string.nut_template_default_name, mealLabel(ctx, m)), onDismiss = { templateFor = null }) { name ->
            vm.saveTemplate(name, m, food.filter { (normalizeMeal(it.meal) ?: "snack") == m })
        }
    }
    if (photoMenu) {
        ModalBottomSheet(onDismissRequest = { photoMenu = false }, containerColor = Surf) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.nut_photo_sheet_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.nut_photo_sheet_text), color = Muted, fontSize = 12.sp)
                FilledTonalButton(onClick = { photoMenu = false; photo() }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.PhotoCamera, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.nut_take_photo))
                }
                OutlinedButton(
                    onClick = {
                        photoMenu = false
                        pickGallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }, Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.nut_choose_gallery)) }
                TextButton(onClick = { photoMenu = false }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.common_cancel)) }
            }
        }
    }
    copying?.let { source ->
        val entries = food.filter { (normalizeMeal(it.meal) ?: "snack") == source }
        AlertDialog(
            onDismissRequest = { copying = null },
            title = { Text(stringResource(R.string.nut_copy_title, mealLabel(ctx, source))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.nut_copy_count, entries.size), color = Muted, fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MEALS.forEach { m ->
                            FilterChip(selected = false, onClick = {
                                vm.copyMeal(entries, m); lastMeal = m; copying = null; savedHint()
                            }, label = { Text(mealLabel(ctx, m)) })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { copying = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}

@Composable
private fun DateBar(date: LocalDate, today: LocalDate, onPrev: () -> Unit, onNext: () -> Unit, onToday: () -> Unit) {
    val label = when (date) {
        today -> stringResource(R.string.nut_today)
        today.minusDays(1) -> stringResource(R.string.nut_yesterday)
        else -> date.format(DateTimeFormatter.ofPattern("EEE, d MMM"))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrev) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.nut_prev_day)) }
        Column(Modifier.weight(1f).clickable(onClick = onToday), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.nut_tab_title), color = Muted, fontSize = 12.sp)
        }
        IconButton(onClick = onNext, enabled = date < today) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.nut_next_day)) }
    }
}

@Composable
private fun DailySummaryCard(
    kcal: Int, p: Int, c: Int, f: Int, fiber: Int, sugar: Int, sodium: Int, t: Targets,
    onSetTargets: () -> Unit, onShowStats: () -> Unit
) {
    fun frac(v: Int, target: Int) = if (target > 0) v.toFloat() / target else 0f
    val over = t.kcal > 0 && kcal > t.kcal
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Ring(frac(kcal, t.kcal), if (over) Warn else Pink, Modifier.size(124.dp), 12.dp) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("%,d".format(kcal), fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (t.kcal > 0) stringResource(R.string.nut_of_target, "%,d".format(t.kcal)) else stringResource(R.string.nut_kcal),
                        color = Muted, fontSize = 11.sp
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryMacro(stringResource(R.string.nut_protein), p, t.protein, Blue)
                SummaryMacro(stringResource(R.string.nut_carbs), c, t.carbs, Orange)
                SummaryMacro(stringResource(R.string.nut_fat), f, t.fat, Purple)
            }
        }
        Text(
            when {
                t.kcal == 0 -> stringResource(R.string.nut_set_targets_hint)
                over -> stringResource(R.string.nut_kcal_over_line, abs(t.kcal - kcal))
                else -> stringResource(R.string.nut_kcal_left_line, t.kcal - kcal)
            },
            color = if (over) Warn else Muted, fontSize = 12.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NutrientCell(stringResource(R.string.nut_fiber), "$fiber g", Green, Modifier.weight(1f))
            NutrientCell(stringResource(R.string.nut_sugar), "$sugar g", Orange, Modifier.weight(1f))
            NutrientCell(stringResource(R.string.nut_sodium), "$sodium mg", Blue, Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onSetTargets, contentPadding = PaddingValues(0.dp)) {
                Text(stringResource(if (t.kcal == 0) R.string.nut_set_targets else R.string.nut_edit_targets), fontSize = 13.sp)
            }
            Spacer(Modifier.width(18.dp))
            TextButton(onClick = onShowStats, contentPadding = PaddingValues(0.dp)) {
                Text(stringResource(R.string.nut_stats_button), fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun SummaryMacro(label: String, value: Int, target: Int, color: Color) {
    Column {
        Row {
            Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(if (target > 0) "$value / $target g" else "$value g", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { if (target > 0) (value.toFloat() / target).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(5.dp), color = color, trackColor = color.copy(alpha = 0.16f),
            strokeCap = androidx.compose.ui.graphics.StrokeCap.Round, drawStopIndicator = {}
        )
    }
}

@Composable
private fun NutrientCell(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.background(accent.copy(alpha = 0.08f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(label.uppercase(), color = accent, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

private fun mealAccent(meal: String): Color = when (meal) {
    "breakfast" -> Orange
    "lunch" -> Green
    "dinner" -> Purple
    else -> Blue
}

@Composable
private fun MealCard(
    meal: String, entries: List<Food>, onAdd: () -> Unit, onEdit: (Food) -> Unit, onDelete: (Food) -> Unit,
    onCopy: () -> Unit, onSaveTemplate: () -> Unit
) {
    val ctx = LocalContext.current
    val accent = mealAccent(meal)
    var menu by remember { mutableStateOf(false) }
    val kcal = entries.sumOf { it.kcal }
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).background(accent.copy(alpha = 0.13f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) { Text(mealEmoji(meal), fontSize = 16.sp) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(mealLabel(ctx, meal), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (entries.isEmpty()) stringResource(R.string.nut_meal_empty)
                    else "$kcal kcal \u00B7 " + stringResource(
                        R.string.nut_macros_short, entries.sumOf { it.protein }, entries.sumOf { it.carbs }, entries.sumOf { it.fat }
                    ),
                    color = Muted, fontSize = 12.sp, maxLines = 1
                )
            }
            if (entries.isNotEmpty()) {
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.MoreVert, stringResource(R.string.chat_options), tint = Muted, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.nut_cd_copy_meal)) }, onClick = { menu = false; onCopy() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.nut_cd_save_template)) }, onClick = { menu = false; onSaveTemplate() })
                    }
                }
            }
            IconButton(onClick = onAdd, modifier = Modifier.size(36.dp)) {
                Box(
                    Modifier.size(30.dp).background(accent.copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Filled.Add, stringResource(R.string.nut_cd_add_to, mealLabel(ctx, meal)), tint = accent, modifier = Modifier.size(18.dp)) }
            }
        }
        if (entries.isNotEmpty()) {
            entries.forEachIndexed { index, f ->
                key(f.id) {
                    FoodEntryRow(f, { onEdit(f) }, { onDelete(f) })
                    if (index != entries.lastIndex) HorizontalDivider(color = Line.copy(alpha = 0.7f))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FoodEntryRow(f: Food, onEdit: () -> Unit, onDelete: () -> Unit) {
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
        when (v) {
            SwipeToDismissBoxValue.EndToStart -> { onDelete(); true }   // swipe left = delete (with Undo)
            SwipeToDismissBoxValue.StartToEnd -> { onEdit(); false }    // swipe right = edit, the row snaps back
            else -> false
        }
    })
    SwipeToDismissBox(
        state = state,
        backgroundContent = {
            if (state.dismissDirection != SwipeToDismissBoxValue.Settled) {
                val right = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
                val tint = if (right) Blue else Warn
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.22f)).padding(horizontal = 16.dp),
                    contentAlignment = if (right) Alignment.CenterStart else Alignment.CenterEnd
                ) { Icon(if (right) Icons.Filled.Edit else Icons.Filled.Delete, stringResource(if (right) R.string.common_edit else R.string.common_delete), tint = tint) }
            }
        }
    ) {
        Row(
            Modifier.fillMaxWidth().background(Color.Transparent).clickable(onClick = onEdit).padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(f.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                Text(
                    listOfNotNull(
                        stringResource(R.string.nut_macros_short, f.protein, f.carbs, f.fat),
                        if (f.fiber > 0) stringResource(R.string.nut_fiber_suffix, f.fiber) else null,
                        if (f.sugar > 0) stringResource(R.string.nut_sugar_suffix, f.sugar) else null,
                        if (f.sodium > 0) stringResource(R.string.nut_sodium_suffix, f.sodium) else null
                    ).joinToString(""),
                    color = Muted, fontSize = 11.sp
                )
            }
            Text(
                buildAnnotatedString {
                    append("${f.kcal}")
                    withStyle(SpanStyle(color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Normal)) { append(" kcal") }
                },
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun FoodEditorDialog(
    initial: Food?, defaultMeal: String, onDismiss: () -> Unit,
    onSave: (String, Int, Int, Int, Int, Int, Int, Int, String, Boolean) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var name by remember { mutableStateOf(initial?.text ?: "") }
    var kcal by remember { mutableStateOf(initial?.kcal?.toString() ?: "") }
    var protein by remember { mutableStateOf(initial?.protein?.toString() ?: "") }
    var carbs by remember { mutableStateOf(initial?.carbs?.toString() ?: "") }
    var fat by remember { mutableStateOf(initial?.fat?.toString() ?: "") }
    var fiber by remember { mutableStateOf(initial?.fiber?.takeIf { it > 0 }?.toString() ?: "") }
    var sugar by remember { mutableStateOf(initial?.sugar?.takeIf { it > 0 }?.toString() ?: "") }
    var sodium by remember { mutableStateOf(initial?.sodium?.takeIf { it > 0 }?.toString() ?: "") }
    var meal by remember { mutableStateOf(normalizeMeal(initial?.meal) ?: defaultMeal) }
    var fav by remember { mutableStateOf(false) }

    val ctx = LocalContext.current
    AppSheet(
        title = stringResource(if (initial == null) R.string.nut_add_food_title else R.string.nut_edit_food_title), onDismiss = onDismiss,
        confirmEnabled = name.isNotBlank() && kcal.isNotEmpty(),
        onConfirm = {
            onSave(
                name.trim(), kcal.toIntOrNull() ?: 0, protein.toIntOrNull() ?: 0,
                carbs.toIntOrNull() ?: 0, fat.toIntOrNull() ?: 0, fiber.toIntOrNull() ?: 0,
                sugar.toIntOrNull() ?: 0, sodium.toIntOrNull() ?: 0, meal, fav
            )
        }
    ) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MEALS.forEach { m -> FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(mealLabel(ctx, m)) }) }
        }
        OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.common_name)) }, singleLine = true)
        NumField(stringResource(R.string.nut_calories_kcal), kcal, Modifier.fillMaxWidth()) { kcal = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField(stringResource(R.string.nut_protein_g), protein, Modifier.weight(1f)) { protein = it }
            NumField(stringResource(R.string.nut_carbs_g), carbs, Modifier.weight(1f)) { carbs = it }
            NumField(stringResource(R.string.nut_fat_g), fat, Modifier.weight(1f)) { fat = it }
        }
        NumField(stringResource(R.string.nut_fiber_g_optional), fiber, Modifier.fillMaxWidth()) { fiber = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField(stringResource(R.string.nut_sugar_g_optional), sugar, Modifier.weight(1f)) { sugar = it }
            NumField(stringResource(R.string.nut_sodium_mg_optional), sodium, Modifier.weight(1f)) { sodium = it }
        }
        if (initial == null) Row(Modifier.fillMaxWidth().clickable { fav = !fav }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(fav, { fav = it })
            Text(stringResource(R.string.nut_save_to_my_foods), fontSize = 14.sp)
        }
        if (onDelete != null) {
            TextButton(onClick = onDelete, contentPadding = PaddingValues(0.dp)) {
                Icon(Icons.Filled.Delete, null, Modifier.size(18.dp), tint = Warn)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.nut_delete_food), color = Warn)
            }
        }
    }
}

@Composable
private fun TargetsDialog(initial: Targets, onDismiss: () -> Unit, onSave: (Int, Int, Int, Int) -> Unit) {
    fun s(v: Int) = if (v > 0) v.toString() else ""
    var kcal by remember { mutableStateOf(s(initial.kcal)) }
    var protein by remember { mutableStateOf(s(initial.protein)) }
    var carbs by remember { mutableStateOf(s(initial.carbs)) }
    var fat by remember { mutableStateOf(s(initial.fat)) }
    AppSheet(
        title = stringResource(R.string.nut_daily_targets), onDismiss = onDismiss,
        onConfirm = { onSave(kcal.toIntOrNull() ?: 0, protein.toIntOrNull() ?: 0, carbs.toIntOrNull() ?: 0, fat.toIntOrNull() ?: 0) }
    ) {
        NumField(stringResource(R.string.nut_calories_kcal), kcal, Modifier.fillMaxWidth()) { kcal = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField(stringResource(R.string.nut_protein_g), protein, Modifier.weight(1f)) { protein = it }
            NumField(stringResource(R.string.nut_carbs_g), carbs, Modifier.weight(1f)) { carbs = it }
            NumField(stringResource(R.string.nut_fat_g), fat, Modifier.weight(1f)) { fat = it }
        }
        Text(stringResource(R.string.nut_targets_hint), color = Muted, fontSize = 12.sp)
    }
}
