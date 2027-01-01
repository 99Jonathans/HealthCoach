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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LunchDining
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import com.example.healthcoach.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.Targets
import com.example.healthcoach.addFood
import com.example.healthcoach.aiLogText
import com.example.healthcoach.addWater
import com.example.healthcoach.addWaterToday
import com.example.healthcoach.applyTemplate
import com.example.healthcoach.askCoachIdea
import com.example.healthcoach.copyMeal
import com.example.healthcoach.copyYesterday
import com.example.healthcoach.deleteCustom
import com.example.healthcoach.deleteDish
import com.example.healthcoach.deleteFast
import com.example.healthcoach.deleteFood
import com.example.healthcoach.deletePortion
import com.example.healthcoach.deleteRecipe
import com.example.healthcoach.deleteTemplate
import com.example.healthcoach.deleteWaterEntry
import com.example.healthcoach.editRecipe
import com.example.healthcoach.renameTemplate
import com.example.healthcoach.restoreRecipe
import com.example.healthcoach.restoreWaterEntry
import com.example.healthcoach.updateFast
import com.example.healthcoach.updateWaterEntry
import com.example.healthcoach.dismissScan
import com.example.healthcoach.endFast
import com.example.healthcoach.estimateFoodEntry
import com.example.healthcoach.goToToday
import com.example.healthcoach.isOnline
import com.example.healthcoach.lastGrams
import com.example.healthcoach.logCustomFood
import com.example.healthcoach.logDishAgain
import com.example.healthcoach.logFoodUndoable
import com.example.healthcoach.logPhoto
import com.example.healthcoach.logRecipe
import com.example.healthcoach.lookupBarcode
import com.example.healthcoach.openPlan
import com.example.healthcoach.readLabel
import com.example.healthcoach.rememberGrams
import com.example.healthcoach.restoreCustom
import com.example.healthcoach.restoreFood
import com.example.healthcoach.restoreTemplate
import com.example.healthcoach.addFastManual
import com.example.healthcoach.saveCustomEdit
import com.example.healthcoach.saveDishAsRecipe
import com.example.healthcoach.saveFavoriteFull
import com.example.healthcoach.savePortion
import com.example.healthcoach.saveRecipeFull
import com.example.healthcoach.saveTargets
import com.example.healthcoach.saveTemplate
import com.example.healthcoach.searchFoods
import com.example.healthcoach.selectDate
import com.example.healthcoach.setCustomFavorite
import com.example.healthcoach.setDishPlanned
import com.example.healthcoach.setFastGoal
import com.example.healthcoach.setFoodPlanned
import com.example.healthcoach.shiftDay
import com.example.healthcoach.startFast
import com.example.healthcoach.undoWater
import com.example.healthcoach.updateFood
import com.example.healthcoach.saveFoodShortcut
import com.example.healthcoach.data.*
import kotlinx.coroutines.launch
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private class Editor(val food: Food?, val meal: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NutritionScreen(vm: MainViewModel, snackbar: SnackbarHostState, onAskCoach: () -> Unit) {
    val food by vm.dayFood.collectAsStateWithLifecycle()
    val dishes by vm.dayDishes.collectAsStateWithLifecycle()
    val date by vm.selectedDate.collectAsStateWithLifecycle()
    val todayKey by vm.todayKey.collectAsStateWithLifecycle()
    val targets by vm.targets.collectAsStateWithLifecycle()
    val recent by vm.recentFoods.collectAsStateWithLifecycle()
    val water by vm.water.collectAsStateWithLifecycle()
    val scanned by vm.scanned.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val custom by vm.customFoods.collectAsStateWithLifecycle()
    val templates by vm.templates.collectAsStateWithLifecycle()
    val portions by vm.portions.collectAsStateWithLifecycle()
    val allWorkouts by vm.allWorkouts.collectAsStateWithLifecycle()
    val waterGoal by vm.waterGoal.collectAsStateWithLifecycle()
    val statsFood by vm.dayStatsFood.collectAsStateWithLifecycle()
    val statsWater by vm.dayStatsWater.collectAsStateWithLifecycle()
    val activeFast by vm.activeFast.collectAsStateWithLifecycle()
    val fastHistory by vm.fastHistory.collectAsStateWithLifecycle()
    val fastGoalMin by vm.fastGoalMin.collectAsStateWithLifecycle()
    val openPhotoReq by vm.openPhoto.collectAsStateWithLifecycle()
    val pendingAction by vm.pendingAction.collectAsStateWithLifecycle()
    val recipes by vm.recipes.collectAsStateWithLifecycle()
    val diet by vm.dietProfile.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current

    var editor by remember { mutableStateOf<Editor?>(null) }
    // IDs (not objects) keep an open detail card across rotation and always resolve the live database row.
    var detailFoodId by rememberSaveable { mutableStateOf<Long?>(null) }
    var detailDishId by rememberSaveable { mutableStateOf<Long?>(null) }
    val detailFood = detailFoodId?.let { id -> food.firstOrNull { it.id == id } }
    val detailDish = detailDishId?.let { id ->
        dishes.firstOrNull { it.id == id } ?: food.filter { it.dishId == id }.takeIf { it.isNotEmpty() }?.let { items ->
            Dish(id = id, date = items.first().date, meal = items.first().meal, name = items.first().text, grams = items.sumOf { it.grams })
        }
    }
    // Changing the viewed day closes the card; a past day's row can never pop back on another day.
    LaunchedEffect(date) { detailFoodId = null; detailDishId = null }
    // Swap flow: [swapTarget] is the logged entry waiting for a replacement; [swapSheet] shows the source picker.
    var swapTarget by remember { mutableStateOf<Food?>(null) }
    var swapSheet by remember { mutableStateOf(false) }
    /** null = new dish (value = default meal), else the dish being edited and its meal */
    var dishEditor by remember { mutableStateOf<Pair<Dish?, String>?>(null) }
    var showTargets by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var fabSheet by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var showLibrary by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showRecipe by remember { mutableStateOf(false) }
    var editRecipe by remember { mutableStateOf<SavedRecipe?>(null) }
    var showRecipeAi by remember { mutableStateOf(false) }
    var aiLogOpen by remember { mutableStateOf(false) }
    var aiLogPrefill by rememberSaveable { mutableStateOf("") }
    val storedMeal by vm.lastMeal.collectAsStateWithLifecycle()
    var lastMeal by remember { mutableStateOf(storedMeal) } // keeps the meal preset while logging several foods
    LaunchedEffect(storedMeal) { if (storedMeal != lastMeal) lastMeal = storedMeal }
    var templateFor by remember { mutableStateOf<String?>(null) }
    var photoMenu by remember { mutableStateOf(false) }
    var labelMenu by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf<String?>(null) } // source meal being copied
    var fastingOpen by rememberSaveable { mutableStateOf(false) }
    // Plan and suggestion cards stay one tap away so the diary stays the focus.
    var showWeek by remember { mutableStateOf(false) }

    // widget action / shortcut: open the photo chooser
    LaunchedEffect(openPhotoReq) { if (openPhotoReq) { photoMenu = true; vm.consumePhoto() } }
    // shortcuts: open the label sheet or log 250 ml water
    LaunchedEffect(pendingAction) {
        when (pendingAction) {
            "label" -> { labelMenu = true; vm.consumeAction() }
            "water" -> { vm.addWaterToday(250); vm.consumeAction() }
            "add_food" -> { fabSheet = true; vm.consumeAction() }
        }
    }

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
    // Back from the scanner returns to the swap source picker when a swap is in progress.
    BackHandler(enabled = scanning) { scanning = false; if (swapTarget != null) swapSheet = true }

    // ---- nutrition label photo -> AI -> portion dialog ----
    var labelUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val takeLabelPicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = labelUri
        val swapping = swapTarget != null
        if (ok && uri != null) vm.readLabel(uri) { done -> if (!done && swapping) swapSheet = true }
        else if (swapping) swapSheet = true
    }
    val pickLabelGallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val swapping = swapTarget != null
        if (uri != null) vm.readLabel(uri) { done -> if (!done && swapping) swapSheet = true }
        else if (swapping) swapSheet = true
    }
    fun startLabelCamera() {
        val dir = File(ctx.cacheDir, "photos").apply { mkdirs() }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", File.createTempFile("label_", ".jpg", dir))
        labelUri = uri
        takeLabelPicture.launch(uri)
    }
    val labelCamPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startLabelCamera()
        else {
            vm.say(ctx.getString(R.string.nut_camera_permission))
            if (swapTarget != null) swapSheet = true
        }
    }
    fun labelPhoto() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startLabelCamera()
        else labelCamPerm.launch(Manifest.permission.CAMERA)
    }

    // ---- voice logging (system speech recognizer) -> Dietitian ----
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == Activity.RESULT_OK && !text.isNullOrBlank()) vm.aiLogText(text, lastMeal)
    }
    fun startVoice() {
        try {
            voice.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toLanguageTag())
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, ctx.getString(R.string.nut_voice_prompt))
            )
        } catch (e: ActivityNotFoundException) {
            vm.say(ctx.getString(R.string.nut_voice_unavailable))
        }
    }

    val today = remember(todayKey) { runCatching { LocalDate.parse(todayKey) }.getOrDefault(LocalDate.now()) }
    val eatenFood = food.filter { !it.planned }
    val plannedFood = food.filter { it.planned }
    val kcal = eatenFood.sumOf { it.kcal }
    val prot = eatenFood.sumOf { it.protein }
    val carbs = eatenFood.sumOf { it.carbs }
    val fat = eatenFood.sumOf { it.fat }
    val fiber = eatenFood.sumOf { it.fiber }
    val sugar = eatenFood.sumOf { it.sugar }
    val sodium = eatenFood.sumOf { it.sodium }
    val plannedKcal = plannedFood.sumOf { it.kcal }
    val plannedProt = plannedFood.sumOf { it.protein }
    val plannedFiber = plannedFood.sumOf { it.fiber }
    // Training day = a workout is logged on the viewed day (also for past days, not only today).
    val isTrainingDay = allWorkouts.any { it.date == date.toString() }
    val effTargets = remember(targets, isTrainingDay) { targets.forTrainingDay(isTrainingDay) }
    val trainingBonus = effTargets.protein - targets.protein
    val usual = remember(statsFood, lastMeal, date, diet) {
        // Entries logged after the viewed day must not count as "usual" for a past day.
        habitFoods(statsFood.filter { it.date <= date.toString() }, lastMeal, date.minusDays(29).toString(), 4, diet = diet)
    }
    // Planned entries do not count as logged food (day dots, copy-previous-day chip).
    val kcalByDay = remember(statsFood) {
        statsFood.filter { !it.planned }.groupBy { it.date }.mapValues { e -> e.value.sumOf { it.kcal }.round1() }
    }
    val prevDayKcal = kcalByDay[date.minusDays(1).toString()] ?: 0.0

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
            Modifier.fillMaxSize().imePadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { DateBar(date, today, { vm.shiftDay(-1) }, { vm.shiftDay(1) }, { vm.goToToday() }) }
            item { WeekStrip(date, today, kcalByDay) { vm.selectDate(it) } }
            if (showWeek) item {
                OutlinedButton(
                    onClick = { vm.openPlan() }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Filled.CalendarMonth, null, tint = Gold, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.plan_entry_button), fontSize = 13.sp)
                }
            }
            item {
                Surface(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { showSearch = true },
                    shape = RoundedCornerShape(14.dp), color = Surf, border = BorderStroke(1.dp, Line)
                ) {
                    Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Search, null, tint = Muted, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.nut_search_food), color = Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { scanning = true }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.QrCodeScanner, stringResource(R.string.nut_action_scan), tint = Muted, modifier = Modifier.size(19.dp))
                        }
                    }
                }
            }
            item {
                // Describe a meal in own words: the AI estimates it, the confirmation card shows every item.
                Surface(
                    onClick = { aiLogPrefill = ""; aiLogOpen = true },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)),
                    shape = RoundedCornerShape(14.dp), color = Pink.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, Pink.copy(alpha = 0.35f))
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.AutoAwesome, null, tint = Pink, modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.nut_ai_log_row_title), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                stringResource(R.string.nut_ai_log_hint), color = Muted, fontSize = 11.5.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Pink, modifier = Modifier.size(18.dp))
                    }
                }
            }
            item {
                SectionToggle(
                    title = stringResource(R.string.nut_section_week),
                    expanded = showWeek, accent = Pink
                ) { showWeek = !showWeek }
            }
            item {
                DailySummaryCard(
                    kcal, prot, carbs, fat, fiber, sugar, sodium, effTargets,
                    plannedKcal = plannedKcal, trainingBonus = trainingBonus,
                    onSetTargets = { showTargets = true }, onShowStats = { showStats = true }
                )
            }
            if (showWeek) item {
                NutritionFitCard(
                    recent = recent, favorites = custom, history = statsFood, diet = diet,
                    eatenKcal = kcal, eatenProtein = prot, eatenFiber = fiber,
                    plannedKcal = plannedKcal, plannedProtein = plannedProt, plannedFiber = plannedFiber,
                    targets = effTargets,
                    onLog = { s ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.addFood(
                            s.name, s.kcal.toDouble().round1(), s.protein.toDouble().round1(),
                            s.carbs.toDouble().round1(), s.fat.toDouble().round1(), lastMeal, date = date,
                            fiber = s.fiber.toDouble().round1(), sugar = s.sugar.toDouble().round1(),
                            sodium = s.sodium.toDouble().round1(), grams = s.grams
                        )
                        savedHint()
                    },
                    onAsk = { vm.askCoachIdea(date); onAskCoach() }
                )
            }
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { dishEditor = null to lastMeal }, Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Filled.LunchDining, null, modifier = Modifier.size(16.dp), tint = Gold)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.nut_action_dish), fontSize = 12.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { vm.copyYesterday() }, Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) { Text(stringResource(R.string.nut_copy_prev_day), fontSize = 12.sp, maxLines = 1) }
                    }
                }
            }
            items(MEALS, key = { it }) { meal ->
                MealCard(
                    meal, food.filter { (normalizeMeal(it.meal) ?: "snack") == meal }, dishes,
                    onAdd = { lastMeal = meal; fabSheet = true },
                    onAddDish = { lastMeal = meal; dishEditor = null to meal },
                    onOpenFood = { detailFoodId = it.id },
                    onOpenDish = { g -> detailDishId = g.dishId },
                    onEdit = { editor = Editor(it, meal) },
                    onDelete = { delete(it) },
                    onEaten = { vm.setFoodPlanned(it, false) },
                    onCopy = { copying = meal },
                    onSaveTemplate = { templateFor = meal }
                )
            }
            if (usual.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.nut_usual_for, mealLabel(ctx, lastMeal)))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        usual.forEach { f ->
                            QuickAddTile(
                                f.text, f.kcal, stringResource(R.string.n2_macros_short, f.protein.fmt1(), f.carbs.fmt1(), f.fat.fmt1()),
                                Blue, favorite = false, grams = f.grams
                            ) {
                                vm.logFoodUndoable(f, lastMeal, date)
                                savedHint()
                            }
                        }
                    }
                }
            }
            if (recent.isNotEmpty() || custom.isNotEmpty() || prevDayKcal > 0) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle(stringResource(R.string.nut_quick_add_to, mealLabel(ctx, lastMeal)), Modifier.weight(1f))
                        if (prevDayKcal > 0) TextButton(
                            onClick = { vm.copyYesterday() }, contentPadding = PaddingValues(horizontal = 6.dp)
                        ) { Text(stringResource(R.string.nut_copy_prev_short), fontSize = 12.sp) }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        custom.take(4).forEach { c ->
                            QuickAddTile(
                                c.name, c.kcal, stringResource(R.string.n2_macros_short, c.protein.fmt1(), c.carbs.fmt1(), c.fat.fmt1()),
                                Orange, favorite = true
                            ) { vm.logCustomFood(c, lastMeal); savedHint() }
                        }
                        recent.take(6).forEach { f ->
                            QuickAddTile(
                                f.text, f.kcal, stringResource(R.string.n2_macros_short, f.protein.fmt1(), f.carbs.fmt1(), f.fat.fmt1()),
                                Green, favorite = false, grams = f.grams
                            ) {
                                vm.logFoodUndoable(f, lastMeal, date)
                                savedHint()
                            }
                        }
                    }
                }
            }
            item {
                WaterCard(
                    water, waterGoal, { vm.addWater(it) }, { vm.undoWater() },
                    onSetGoal = { ml -> vm.saveWaterGoal(ml) },
                    entries = statsWater.filter { it.date == date.toString() }.sortedByDescending { it.ts },
                    onEditEntry = { w -> vm.updateWaterEntry(w) },
                    onDeleteEntry = { w -> vm.deleteWaterEntry(w) },
                    onRestoreEntry = { w -> vm.restoreWaterEntry(w) }
                )
            }
            item {
                if (activeFast != null || fastingOpen) {
                    FastingCard(
                        activeFast, fastHistory, fastGoalMin, today = today,
                        onStart = {
                            if (Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) fastNotifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                            vm.startFast()
                        },
                        onEnd = { vm.endFast() },
                        onGoal = { vm.setFastGoal(it) }, onDelete = { vm.deleteFast(it) },
                        onEdit = { f, start, end -> vm.updateFast(f, start, end) },
                        onAddManual = { start, end -> vm.addFastManual(start, end) }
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

        // One FAB -> clean action sheet with every logging option (no stacked FABs)
        FloatingActionButton(
            onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); fabSheet = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            containerColor = Green, contentColor = Color.Black
        ) { Icon(Icons.Filled.Add, stringResource(R.string.nut_cd_add)) }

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
        if (scanning) BarcodeScannerScreen(
            onCode = { code ->
                scanning = false
                val swapping = swapTarget != null
                vm.lookupBarcode(code) { ok -> if (!ok && swapping) swapSheet = true }
            },
            onClose = { scanning = false; if (swapTarget != null) swapSheet = true }
        )
    }

    if (fabSheet) {
        ModalBottomSheet(onDismissRequest = { fabSheet = false }, containerColor = Surf) {
            Column(
                Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(stringResource(R.string.nut_sheet_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.nut_sheet_sub_meal, mealLabel(ctx, lastMeal)), color = Muted, fontSize = 12.sp)
                val actions = listOf(
                    SheetAction(Icons.Filled.AutoAwesome, stringResource(R.string.nut_ai_log_short), Pink) { aiLogPrefill = ""; aiLogOpen = true },
                    SheetAction(Icons.Filled.Search, stringResource(R.string.nut_action_search), Green) { showSearch = true },
                    SheetAction(Icons.Filled.QrCodeScanner, stringResource(R.string.nut_action_scan), Blue) { scanning = true },
                    SheetAction(Icons.Filled.PhotoCamera, stringResource(R.string.nut_action_photo), Orange) { photoMenu = true },
                    SheetAction(Icons.AutoMirrored.Filled.ReceiptLong, stringResource(R.string.nut_action_label), Blue) { labelMenu = true },
                    SheetAction(Icons.Filled.Mic, stringResource(R.string.nut_fab_voice), Pink) { startVoice() },
                    SheetAction(Icons.Filled.Star, stringResource(R.string.nut_fab_library), Purple) { showLibrary = true },
                    SheetAction(Icons.Filled.LunchDining, stringResource(R.string.nut_action_dish), Gold) { dishEditor = null to lastMeal },
                    SheetAction(Icons.Filled.Add, stringResource(R.string.nut_fab_manual), Green) { editor = Editor(null, lastMeal) }
                )
                Spacer(Modifier.height(2.dp))
                actions.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { a -> SheetActionTile(a, Modifier.weight(1f)) { fabSheet = false; a.action() } }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                SheetActionTile(
                    SheetAction(Icons.Filled.AutoAwesome, stringResource(R.string.nut_fab_ask_dietitian), Pink) { onAskCoach() },
                    Modifier.fillMaxWidth()
                ) { fabSheet = false; onAskCoach() }
            }
        }
    }

    editor?.let { e ->
        FoodEditorDialog(
            vm = vm, initial = e.food, defaultMeal = e.meal, onDismiss = { editor = null },
            onSave = { name, k, p, c, f, fib, sug, sod, gr, meal, planned, fav ->
                if (e.food == null) {
                    vm.addFood(name, k, p, c, f, meal, date = date, fiber = fib, sugar = sug, sodium = sod, grams = gr, planned = planned)
                    lastMeal = meal; savedHint()
                    if (fav) vm.saveFavoriteFull(name, k, p, c, f, fib, sug, sod)
                } else vm.updateFood(e.food.copy(text = name, kcal = k, protein = p, carbs = c, fat = f, fiber = fib, sugar = sug, sodium = sod, grams = gr, meal = meal, planned = planned))
            },
            onDelete = e.food?.let { f -> { editor = null; delete(f) } }
        )
    }
    if (showTargets) TargetsDialog(targets, { showTargets = false }) { k, p, c, f, fib, sug, sod -> vm.saveTargets(k, p, c, f, fib, sug, sod) }
    // Statistics count goal days over the whole window, so they compare against the base targets (no training-day bonus).
    if (showStats) NutritionStatsDialog(statsFood, statsWater, targets, onDismiss = { showStats = false }, today = date)
    scanned?.let { p ->
        val swapFrom = swapTarget
        val key = foodKey(p.name)
        PortionDialog(
            p = p,
            initialGrams = swapFrom?.grams?.takeIf { it > 0 } ?: vm.lastGrams(key) ?: p.servingG,
            savedPortions = portions.filter { it.foodKey == key },
            defaultMeal = swapFrom?.meal?.let { normalizeMeal(it) } ?: lastMeal,
            onSavePortion = { label, g -> vm.savePortion(p.name, label, g) },
            onDeletePortion = { vm.deletePortion(it) },
            onDismiss = {
                vm.dismissScan()
                // Cancel keeps the swap target and returns to the source picker; confirm cleared it already.
                if (swapFrom != null && swapTarget?.id == swapFrom.id) swapSheet = true
            }
        ) { n, g, k, pr, c, f, fib, sug, sod, m ->
            vm.rememberGrams(key, g)
            if (swapFrom != null) {
                vm.updateFood(swappedFood(swapFrom, n, k, pr, c, f, fib, sug, sod, grams = g, meal = m))
                swapTarget = null
                swapSheet = false
                vm.say(ctx.getString(R.string.food_swap_done, n))
            } else {
                vm.addFood(
                    n, k, pr, c, f, m,
                    date = date, fiber = fib, sugar = sug,
                    sodium = sod, grams = g
                )
                lastMeal = m; savedHint()
            }
        }
    }
    if (showSearch) FoodSearchDialog(
        recent, custom, online = vm.isOnline(), search = { vm.searchFoods(it) }, history = statsFood,
        onLogRecent = { f ->
            showSearch = false
            val target = swapTarget
            if (target != null) {
                // Keep the old portion size and rescale the picked food's values to it.
                val g = target.grams.takeIf { it > 0 } ?: f.grams
                val v = if (f.grams > 0 && g > 0 && f.grams != g) com.example.healthcoach.data.scaledTo(f, g) else f
                vm.updateFood(
                    swappedFood(
                        target, f.text, v.kcal, v.protein, v.carbs, v.fat, v.fiber, v.sugar, v.sodium,
                        grams = g, meal = target.meal
                    )
                )
                swapTarget = null; swapSheet = false
                vm.say(ctx.getString(R.string.food_swap_done, f.text))
            } else {
                vm.logFoodUndoable(f, lastMeal, date); savedHint()
            }
        },
        onLogCustom = { c ->
            showSearch = false
            val target = swapTarget
            if (target != null) {
                // Favorites have no gram basis: keep the macros and clear grams so no wrong per-100 g value is shown.
                vm.updateFood(swappedFood(target, c.name, c.kcal, c.protein, c.carbs, c.fat, fiber = c.fiber, sugar = c.sugar, sodium = c.sodium, grams = 0, meal = target.meal))
                swapTarget = null; swapSheet = false
                vm.say(ctx.getString(R.string.food_swap_done, c.name))
            } else { vm.logCustomFood(c, lastMeal); savedHint() }
        },
        onFavoriteRecent = { f ->
            if (custom.any { it.name.equals(f.text, ignoreCase = true) }) vm.say(ctx.getString(R.string.nut_favorite_exists))
            else {
                vm.saveFavoriteFull(f.text, f.kcal, f.protein, f.carbs, f.fat, f.fiber, f.sugar, f.sodium)
                vm.say(ctx.getString(R.string.nut_favorite_saved))
            }
        },
        onPickProduct = { p -> showSearch = false; vm.scanned.value = p },
        onAiDescribe = { q ->
            showSearch = false
            val target = swapTarget
            if (target != null) {
                swapTarget = null
                // The manual editor has the AI estimate button: estimate the described product, then save.
                editor = Editor(target.copy(text = q.ifBlank { target.text }), normalizeMeal(target.meal) ?: "snack")
            } else { aiLogPrefill = q; aiLogOpen = true }
        },
        // Cancelling the search keeps a pending swap and returns to its source picker.
        onDismiss = { showSearch = false; if (swapTarget != null) swapSheet = true }
    )
    if (showRecipe || editRecipe != null) {
        val editing = editRecipe
        RecipeDialog(initial = editing, onDismiss = { showRecipe = false; editRecipe = null }) { n, srv, k, p, c, f, fib, sug, sod, text ->
            if (editing != null) vm.editRecipe(editing.name, n, srv, k, p, c, f, fib, text, sug, sod)
            else vm.saveRecipeFull(n, srv, k, p, c, f, fib, input = text, sugar = sug, sodium = sod)
        }
    }
    if (showRecipeAi) RecipeAiDialog(vm, onDismiss = { showRecipeAi = false })
    if (showLibrary) MyFoodsDialog(
        custom, templates, recipes,
        onLogRecipe = { r, p -> vm.logRecipe(r, p, lastMeal); savedHint() },
        onDeleteRecipe = { r -> vm.deleteRecipe(r) },
        onEditRecipe = { r -> showLibrary = false; editRecipe = r },
        onRestoreRecipe = { r -> vm.restoreRecipe(r) },
        onNewRecipe = { showLibrary = false; editRecipe = null; showRecipe = true },
        onNewRecipeAi = { showLibrary = false; showRecipeAi = true },
        onToggleFavorite = { c -> vm.setCustomFavorite(c, !c.favorite) },
        onLogCustom = { vm.logCustomFood(it, lastMeal); savedHint() },
        onDeleteCustom = { c -> vm.deleteCustom(c) },
        onRestoreCustom = { c -> vm.restoreCustom(c) },
        onApplyTemplate = { vm.applyTemplate(it) },
        onDeleteTemplate = { t -> vm.deleteTemplate(t) },
        onRestoreTemplate = { t -> vm.restoreTemplate(t) },
        onSaveCustom = { c -> vm.saveCustomEdit(c) },
        onRenameTemplate = { t, n -> vm.renameTemplate(t, n) },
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
    if (labelMenu) {
        ModalBottomSheet(
            onDismissRequest = { labelMenu = false; if (swapTarget != null) swapSheet = true }, containerColor = Surf
        ) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.nut_label_sheet_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.nut_label_sheet_text), color = Muted, fontSize = 12.sp)
                FilledTonalButton(onClick = { labelMenu = false; labelPhoto() }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.PhotoCamera, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.nut_label_take))
                }
                OutlinedButton(
                    onClick = {
                        labelMenu = false
                        pickLabelGallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }, Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.nut_label_gallery)) }
                TextButton(
                    onClick = { labelMenu = false; if (swapTarget != null) swapSheet = true }, Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.common_cancel)) }
            }
        }
    }
    // ---- swap a logged product: same place in the diary, new product from any logging source ----
    swapTarget?.let { target ->
        if (swapSheet) {
            ModalBottomSheet(onDismissRequest = { swapSheet = false; swapTarget = null }, containerColor = Surf) {
                Column(
                    Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(stringResource(R.string.food_swap_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.food_swap_note, target.text), color = Muted, fontSize = 12.sp)
                    val actions = listOf(
                        SheetAction(Icons.Filled.Search, stringResource(R.string.food_swap_search), Green) { swapSheet = false; showSearch = true },
                        SheetAction(Icons.Filled.QrCodeScanner, stringResource(R.string.nut_action_scan), Blue) { swapSheet = false; scanning = true },
                        SheetAction(Icons.AutoMirrored.Filled.ReceiptLong, stringResource(R.string.food_swap_label), Blue) { swapSheet = false; labelMenu = true },
                        SheetAction(Icons.Filled.Edit, stringResource(R.string.food_swap_manual), Green) {
                            swapSheet = false; swapTarget = null
                            editor = Editor(target, normalizeMeal(target.meal) ?: "snack")
                        }
                    )
                    actions.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { a -> SheetActionTile(a, Modifier.weight(1f)) { a.action() } }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    TextButton(
                        onClick = { swapSheet = false; swapTarget = null }, Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.common_cancel)) }
                }
            }
        }
    }
    copying?.let { source ->
        // Only eaten entries are copied, so the count and the chips match what copyMeal really copies.
        val entries = food.filter { (normalizeMeal(it.meal) ?: "snack") == source && !it.planned }
        AlertDialog(
            onDismissRequest = { copying = null },
            title = { Text(stringResource(R.string.nut_copy_title, mealLabel(ctx, source))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.nut_copy_count, entries.size), color = Muted, fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MEALS.forEach { m ->
                            FilterChip(
                                selected = false, enabled = m != source,
                                onClick = { vm.copyMeal(entries, m); lastMeal = m; copying = null; savedHint() },
                                label = { Text(mealLabel(ctx, m)) }
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { copying = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }

    // ---- detail cards and dish builder ----
    detailFood?.let { f ->
        FoodDetailDialog(
            f = f, dish = dishes.firstOrNull { it.id == f.dishId && it.id > 0 },
            onDismiss = { detailFoodId = null },
            onSave = { n -> vm.updateFood(n); savedHint() },
            onEdit = { detailFoodId = null; editor = Editor(f, normalizeMeal(f.meal) ?: "snack") },
            onDelete = { detailFoodId = null; delete(f) },
            onEaten = { detailFoodId = null; vm.setFoodPlanned(f, false) },
            onSwap = { detailFoodId = null; swapTarget = f; swapSheet = true },
            // A dish ingredient may not move alone: it would split the dish across two days.
            onMove = if (f.dishId > 0) null else ({ moved: Food ->
                detailFoodId = null
                vm.updateFood(moved)
                val label = runCatching {
                    LocalDate.parse(moved.date).format(DateTimeFormatter.ofPattern("EEE, d. MMM", Locale.getDefault()))
                }.getOrDefault(moved.date)
                vm.say(ctx.getString(R.string.fn_food_moved, moved.text, label))
            }),
            onSaveShortcut = { food, phrase -> vm.saveFoodShortcut(phrase, food) },
            today = today
        )
    }
    detailDish?.let { d ->
        DishDetailDialog(
            dish = d, items = food.filter { it.dishId == d.id },
            onDismiss = { detailDishId = null },
            onEdit = { detailDishId = null; dishEditor = d to (normalizeMeal(d.meal) ?: "snack") },
            onDelete = { detailDishId = null; vm.deleteDish(d) },
            onEaten = { detailDishId = null; vm.setDishPlanned(d, false) },
            onAgain = { pickDate, pickMeal, pickPortions ->
                detailDishId = null; lastMeal = pickMeal
                vm.logDishAgain(d, pickDate, pickMeal, pickPortions); savedHint()
            },
            onIngredient = { f -> detailDishId = null; detailFoodId = f.id },
            onSaveRecipe = { detailDishId = null; vm.saveDishAsRecipe(d) },
            today = today
        )
    }
    dishEditor?.let { (d, meal) ->
        DishBuilderDialog(
            vm = vm, date = date, initialDish = d,
            initialItems = if (d != null) food.filter { it.dishId == d.id } else emptyList(),
            defaultMeal = meal, onDismiss = { dishEditor = null },
            onSaved = { lastMeal = meal }
        )
    }
    if (aiLogOpen) {
        AiLogSheet(
            vm = vm, initialText = aiLogPrefill, date = date, defaultMeal = lastMeal,
            onDismiss = { aiLogOpen = false; aiLogPrefill = "" },
            onLog = { text, meal -> vm.aiLogText(text, meal, date); meal?.let { lastMeal = it } }
        )
    }
}

private data class SheetAction(val icon: ImageVector, val label: String, val accent: Color, val action: () -> Unit)

@Composable
private fun SheetActionTile(item: SheetAction, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick, modifier = modifier, shape = RoundedCornerShape(16.dp),
        color = Surf2.copy(alpha = 0.6f), border = BorderStroke(1.dp, Line)
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier.size(32.dp).background(item.accent.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) { Icon(item.icon, null, tint = item.accent, modifier = Modifier.size(17.dp)) }
            Text(item.label, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun QuickAddTile(name: String, kcal: Double, macros: String, accent: Color, favorite: Boolean, grams: Int = 0, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Surface(
        onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onClick() },
        shape = RoundedCornerShape(16.dp), color = Surf, border = BorderStroke(1.dp, Line),
        modifier = Modifier.width(158.dp)
    ) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (favorite) Text("\u2605", color = Orange, fontSize = 12.sp)
                Text(name, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Box(Modifier.size(20.dp).background(accent.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Add, null, tint = accent, modifier = Modifier.size(13.dp))
                }
            }
            Text(if (grams > 0) stringResource(R.string.n2_quick_kcal_grams, grams, kcal.fmt1()) else "${kcal.fmt1()} kcal", color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(macros, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Cronometer-style week strip: tap a day to jump, dots mark days with logged food. */
@Composable
private fun WeekStrip(selected: LocalDate, today: LocalDate, kcalByDay: Map<String, Double>, onSelect: (LocalDate) -> Unit) {
    val weekStart = selected.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val locale = Locale.getDefault()
    val days = remember(weekStart) { (0L..6L).map { weekStart.plusDays(it) } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        days.forEach { d ->
            val future = d.isAfter(today)
            val sel = d == selected
            val kcal = kcalByDay[d.toString()] ?: 0.0
            val dayLabel = remember(d, locale) { d.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).take(3).trimEnd('.') }
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(enabled = !future) { onSelect(d) }.padding(vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(dayLabel, color = if (sel) Green else Muted, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                Box(
                    Modifier.size(32.dp).background(if (sel) Green else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        d.dayOfMonth.toString(),
                        color = when {
                            sel -> Color(0xFF06140F)
                            future -> Muted.copy(alpha = 0.35f)
                            d == today -> Green
                            else -> TextPrimary
                        },
                        fontSize = 13.sp, fontWeight = if (sel || d == today) FontWeight.Bold else FontWeight.Medium
                    )
                }
                Box(Modifier.size(4.dp).background(if (kcal > 0.0) (if (sel) Green else Pink) else Color.Transparent, CircleShape))
            }
        }
    }
}

@Composable
private fun DateBar(date: LocalDate, today: LocalDate, onPrev: () -> Unit, onNext: () -> Unit, onToday: () -> Unit) {
    val dateText = formatLocalDate(date, "EEEdMMM")
    val label = when (date) {
        today -> stringResource(R.string.nut_today)
        today.minusDays(1) -> stringResource(R.string.nut_yesterday)
        else -> dateText
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrev) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.nut_prev_day)) }
        Column(Modifier.weight(1f).clickable(onClick = onToday), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.titleLarge)
            Text(if (label == dateText) stringResource(R.string.nut_tab_title) else dateText, color = Muted, fontSize = 12.sp)
        }
        IconButton(onClick = onNext, enabled = date < today) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.nut_next_day)) }
    }
}

@Composable
private fun DailySummaryCard(
    kcal: Double, p: Double, c: Double, f: Double, fiber: Double, sugar: Double, sodium: Double, t: Targets,
    plannedKcal: Double = 0.0, trainingBonus: Int = 0,
    onSetTargets: () -> Unit, onShowStats: () -> Unit
) {
    fun frac(v: Double, target: Int) = if (target > 0) v.toFloat() / target else 0f
    val over = t.kcal > 0 && kcal > t.kcal
    AppCard(stringResource(R.string.nut_summary_title), Pink) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Ring(
                frac(kcal, t.kcal), if (over) Warn else Pink, Modifier.size(132.dp), 12.dp,
                contentDescription = if (t.kcal > 0) stringResource(R.string.a11y_kcal_of_target, kcal.roundToInt(), t.kcal) else null
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(kcal.fmt1(), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (t.kcal > 0) stringResource(R.string.nut_of_target, "%,d".format(t.kcal)) else stringResource(R.string.nut_kcal),
                        color = Muted, fontSize = 11.sp
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(
                    when {
                        t.kcal == 0 -> stringResource(R.string.nut_set_targets_hint)
                        over -> stringResource(R.string.nut_kcal_over_line, abs(t.kcal - kcal).fmt1())
                        else -> stringResource(R.string.nut_kcal_left_line, (t.kcal - kcal).fmt1())
                    },
                    color = if (over) Warn else Green, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                )
                if (plannedKcal > 0) Text(
                    stringResource(
                        R.string.nut_planned_free,
                        plannedKcal.fmt1(), (t.kcal - kcal - plannedKcal).coerceAtLeast(0.0).fmt1()
                    ),
                    color = Blue, fontSize = 11.5.sp
                )
                if (trainingBonus > 0) Text(
                    stringResource(R.string.nut_training_bonus, trainingBonus),
                    color = Purple, fontSize = 11.sp
                )
                SummaryMacro(stringResource(R.string.nut_protein), p, t.protein, Blue)
                SummaryMacro(stringResource(R.string.nut_carbs), c, t.carbs, Orange)
                SummaryMacro(stringResource(R.string.nut_fat), f, t.fat, Purple)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NutrientCell(stringResource(R.string.nut_fiber), "${fiber.fmt1()} / ${t.fiber} g", frac(fiber, t.fiber), Green, Modifier.weight(1f))
            NutrientCell(
                stringResource(R.string.nut_sugar), "${sugar.fmt1()} / ${t.sugar} g", frac(sugar, t.sugar),
                if (t.sugar > 0 && sugar > t.sugar) Warn else Orange, Modifier.weight(1f)
            )
            NutrientCell(
                stringResource(R.string.nut_sodium), "${sodium.fmt1()} / ${t.sodium} mg", frac(sodium, t.sodium),
                if (t.sodium > 0 && sodium > t.sodium) Warn else Blue, Modifier.weight(1f)
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.nut_macro_split), color = Muted, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(4.dp))
            MacroSplitBar(p.roundToInt(), c.roundToInt(), f.roundToInt())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onSetTargets, modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp), shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Filled.Tune, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.nut_targets_btn), fontSize = 12.sp, maxLines = 1)
            }
            OutlinedButton(
                onClick = onShowStats, modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp), shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Filled.BarChart, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.nut_stats_button), fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SummaryMacro(label: String, value: Double, target: Int, color: Color) {
    Column {
        Row {
            Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(if (target > 0) "${value.fmt1()} / $target g" else "${value.fmt1()} g", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
private fun NutrientCell(label: String, value: String, progress: Float, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.background(accent.copy(alpha = 0.08f), RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(label.uppercase(Locale.ROOT), color = accent, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(value, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(3.5.dp),
            color = accent, trackColor = accent.copy(alpha = 0.18f), strokeCap = StrokeCap.Round, drawStopIndicator = {}
        )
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
    meal: String, entries: List<Food>, dishes: List<Dish>, onAdd: () -> Unit, onAddDish: () -> Unit,
    onOpenFood: (Food) -> Unit, onOpenDish: (MealGroup.DishGroup) -> Unit,
    onEdit: (Food) -> Unit, onDelete: (Food) -> Unit,
    onCopy: () -> Unit, onSaveTemplate: () -> Unit, onEaten: (Food) -> Unit = {}
) {
    val ctx = LocalContext.current
    val accent = mealAccent(meal)
    var menu by remember { mutableStateOf(false) }
    val eaten = entries.filter { !it.planned }
    val kcal = eaten.sumOf { it.kcal }
    val plannedKcal = entries.filter { it.planned }.sumOf { it.kcal }
    val groups = remember(entries, dishes) { groupMealEntries(entries, dishes) }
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
                    else "${kcal.fmt1()} kcal \u00B7 " + stringResource(
                        R.string.n2_macros_short, eaten.sumOf { it.protein }.fmt1(), eaten.sumOf { it.carbs }.fmt1(), eaten.sumOf { it.fat }.fmt1()
                    ) + if (plannedKcal > 0) stringResource(R.string.nut_planned_suffix, plannedKcal.fmt1()) else "",
                    color = Muted, fontSize = 12.sp, maxLines = 1
                )
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.MoreVert, stringResource(R.string.chat_options), tint = Muted, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.nut_cd_add_dish)) },
                        leadingIcon = { Icon(Icons.Filled.LunchDining, null, tint = Gold, modifier = Modifier.size(18.dp)) },
                        onClick = { menu = false; onAddDish() }
                    )
                    if (entries.isNotEmpty()) {
                        if (entries.any { !it.planned }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.nut_cd_copy_meal)) }, onClick = { menu = false; onCopy() })
                        }
                        DropdownMenuItem(text = { Text(stringResource(R.string.nut_cd_save_template)) }, onClick = { menu = false; onSaveTemplate() })
                    }
                }
            }
            IconButton(onClick = onAdd, modifier = Modifier.size(48.dp)) {
                Box(
                    Modifier.size(30.dp).background(accent.copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Filled.Add, stringResource(R.string.nut_cd_add_to, mealLabel(ctx, meal)), tint = accent, modifier = Modifier.size(18.dp)) }
            }
        }
        if (entries.isNotEmpty()) {
            groups.forEachIndexed { index, g ->
                val groupKey = when (g) {
                    is MealGroup.Single -> "f${g.food.id}"
                    is MealGroup.DishGroup -> "d${g.dishId}"
                }
                key(groupKey) {
                    when (g) {
                        is MealGroup.Single -> FoodEntryRow(
                            g.food, { onOpenFood(g.food) }, { onEdit(g.food) }, { onDelete(g.food) }, onEaten = { onEaten(g.food) }
                        )
                        is MealGroup.DishGroup -> DishEntryRow(g, onOpen = { onOpenDish(g) }, onIngredient = onOpenFood)
                    }
                    if (index != groups.lastIndex) HorizontalDivider(color = Line.copy(alpha = 0.7f))
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = 0.08f)).clickable(onClick = onAdd).padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Add, null, tint = accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.nut_add_to_meal, mealLabel(ctx, meal)), color = accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** Dish row in the diary: name, ingredient count and totals; the chevron expands the single ingredients. */
@Composable
private fun DishEntryRow(g: MealGroup.DishGroup, onOpen: () -> Unit, onIngredient: (Food) -> Unit) {
    var open by rememberSaveable(g.dishId) { mutableStateOf(false) }
    val t = remember(g.items) { dishTotals(g.items) }
    val allPlanned = g.items.isNotEmpty() && g.items.all { it.planned }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(34.dp).background(Gold.copy(alpha = 0.16f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.LunchDining, null, tint = Gold, modifier = Modifier.size(18.dp)) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).padding(end = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        g.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                    )
                    if (allPlanned) Surface(shape = RoundedCornerShape(6.dp), color = Blue.copy(alpha = 0.16f)) {
                        Text(
                            stringResource(R.string.nut_planned_badge), color = Blue, fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                val gramsText = if (t.grams > 0) stringResource(R.string.nut_grams, t.grams.toString()) + " \u00B7 " else ""
                Text(
                    pluralStringResource(R.plurals.dish_ingredients_count, t.count, t.count) + " \u00B7 " + gramsText +
                        stringResource(R.string.n2_macros_short, t.protein.fmt1(), t.carbs.fmt1(), t.fat.fmt1()),
                    color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Surface(shape = RoundedCornerShape(10.dp), color = Surf2.copy(alpha = 0.55f)) {
                Text(
                    buildAnnotatedString {
                        append(t.kcal.fmt1())
                        withStyle(SpanStyle(color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Normal)) { append(" kcal") }
                    },
                    fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }
            IconButton(onClick = { open = !open }, modifier = Modifier.size(48.dp)) {
                Icon(
                    if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    stringResource(if (open) R.string.dish_hide_ingredients else R.string.dish_show_ingredients),
                    tint = Muted, modifier = Modifier.size(20.dp)
                )
            }
        }
        if (open) {
            Column(Modifier.fillMaxWidth().padding(start = 44.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                g.items.forEach { f ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onIngredient(f) }.padding(vertical = 5.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(f.text, Modifier.weight(1f), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            (if (f.grams > 0) "${f.grams} g \u00B7 " else "") + "${f.kcal.fmt1()} kcal",
                            color = Muted, fontSize = 11.5.sp
                        )
                    }
                }
                Text(stringResource(R.string.dish_tap_hint), color = Muted, fontSize = 10.sp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FoodEntryRow(f: Food, onTap: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, onEaten: (() -> Unit)? = null) {
    // The dismiss state keeps its first confirmValueChange lambda: always call the current callbacks
    // so an edited entry is deleted or edited with its new values, not the old snapshot.
    val currentDelete by rememberUpdatedState(onDelete)
    val currentEdit by rememberUpdatedState(onEdit)
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
        when (v) {
            SwipeToDismissBoxValue.EndToStart -> { currentDelete(); true }   // swipe left = delete (with Undo)
            SwipeToDismissBoxValue.StartToEnd -> { currentEdit(); false }    // swipe right = edit, the row snaps back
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
            Modifier.fillMaxWidth().background(Color.Transparent).clickable(onClick = onTap).padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val gramsText = if (f.grams > 0) stringResource(R.string.nut_grams, f.grams.toString()) + " \u00B7 " else ""
            val macroText = stringResource(R.string.n2_macros_short, f.protein.fmt1(), f.carbs.fmt1(), f.fat.fmt1())
            val fiberText = if (f.fiber > 0) " \u00B7 " + stringResource(R.string.nut_fiber) + " " + f.fiber.fmt1() + " g" else ""
            val sugarText = if (f.sugar > 0) " \u00B7 " + stringResource(R.string.nut_sugar) + " " + f.sugar.fmt1() + " g" else ""
            val sodiumText = if (f.sodium > 0) " \u00B7 " + stringResource(R.string.nut_sodium) + " " + f.sodium.fmt1() + " mg" else ""
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        f.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                    )
                    if (f.planned) Surface(shape = RoundedCornerShape(6.dp), color = Blue.copy(alpha = 0.16f)) {
                        Text(
                            stringResource(R.string.nut_planned_badge), color = Blue, fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    gramsText + macroText + fiberText + sugarText + sodiumText, color = Muted, fontSize = 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (f.planned && onEaten != null) {
                    TextButton(
                        onClick = onEaten, contentPadding = PaddingValues(horizontal = 0.dp),
                        modifier = Modifier.heightIn(min = 26.dp)
                    ) { Text(stringResource(R.string.plan_eaten_action), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
            Surface(shape = RoundedCornerShape(10.dp), color = Surf2.copy(alpha = 0.55f)) {
                Text(
                    buildAnnotatedString {
                        append(f.kcal.fmt1())
                        withStyle(SpanStyle(color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Normal)) { append(" kcal") }
                    },
                    fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }
        }
    }
}

/** Snapshot of the food values at [grams]; used to rescale when the gram amount changes. */
private data class EditorBase(
    val grams: Int, val kcal: String, val protein: String, val carbs: String, val fat: String,
    val fiber: String, val sugar: String, val sodium: String
)

@Composable
private fun FoodEditorDialog(
    vm: MainViewModel, initial: Food?, defaultMeal: String, onDismiss: () -> Unit,
    onSave: (String, Double, Double, Double, Double, Double, Double, Double, Int, String, Boolean, Boolean) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var name by remember { mutableStateOf(initial?.text ?: "") }
    var grams by remember { mutableStateOf(initial?.grams?.takeIf { it > 0 }?.toString() ?: "") }
    var kcal by remember { mutableStateOf(initial?.kcal?.input1() ?: "") }
    var protein by remember { mutableStateOf(initial?.protein?.input1() ?: "") }
    var carbs by remember { mutableStateOf(initial?.carbs?.input1() ?: "") }
    var fat by remember { mutableStateOf(initial?.fat?.input1() ?: "") }
    var fiber by remember { mutableStateOf(initial?.fiber?.takeIf { it > 0 }?.input1() ?: "") }
    var sugar by remember { mutableStateOf(initial?.sugar?.takeIf { it > 0 }?.input1() ?: "") }
    var sodium by remember { mutableStateOf(initial?.sodium?.takeIf { it > 0 }?.input1() ?: "") }
    var meal by remember { mutableStateOf(normalizeMeal(initial?.meal) ?: defaultMeal) }
    var planned by remember { mutableStateOf(initial?.planned ?: false) }
    var fav by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var aiLoading by remember { mutableStateOf(false) }
    // Snapshot of the values at [grams]; changing grams rescales from this snapshot, manual macro edits update it.
    var base by remember { mutableStateOf(EditorBase(initial?.grams?.takeIf { it > 0 } ?: 0, kcal, protein, carbs, fat, fiber, sugar, sodium)) }
    fun markBase(sel: (EditorBase) -> EditorBase) {
        val g = grams.toIntOrNull()?.takeIf { it > 0 } ?: base.grams
        base = sel(base.copy(grams = g))
    }

    val ctx = LocalContext.current
    AppSheet(
        title = stringResource(if (initial == null) R.string.nut_add_food_title else R.string.nut_edit_food_title), onDismiss = onDismiss,
        confirmEnabled = name.isNotBlank() && kcal.isNotEmpty(),
        onConfirm = {
            onSave(
                name.trim(), (parseDecimal(kcal) ?: 0.0).round1().coerceAtLeast(0.0),
                (parseDecimal(protein) ?: 0.0).round1().coerceAtLeast(0.0),
                (parseDecimal(carbs) ?: 0.0).round1().coerceAtLeast(0.0),
                (parseDecimal(fat) ?: 0.0).round1().coerceAtLeast(0.0),
                (parseDecimal(fiber) ?: 0.0).round1().coerceAtLeast(0.0),
                (parseDecimal(sugar) ?: 0.0).round1().coerceAtLeast(0.0),
                (parseDecimal(sodium) ?: 0.0).round1().coerceAtLeast(0.0),
                (grams.toIntOrNull() ?: 0).coerceIn(0, 5000), meal, planned, fav
            )
        }
    ) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MEALS.forEach { m -> FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(mealLabel(ctx, m)) }) }
        }
        OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.common_name)) }, singleLine = true)
        NumField(stringResource(R.string.nut_amount_g_optional), grams, Modifier.fillMaxWidth()) { newText ->
            grams = newText
            val newG = newText.toIntOrNull() ?: 0
            val b = base
            if (newG > 0 && b.grams > 0 && newG != b.grams) {
                val ratio = newG.toDouble() / b.grams
                fun s(v: String): String {
                    if (v.isBlank()) return ""
                    val d = parseDecimal(v) ?: return ""
                    return (d * ratio).round1().coerceAtLeast(0.0).input1()
                }
                // Scale from the current snapshot, so manual macro corrections are never overwritten.
                kcal = s(b.kcal); protein = s(b.protein); carbs = s(b.carbs); fat = s(b.fat)
                fiber = s(b.fiber); sugar = s(b.sugar); sodium = s(b.sodium)
            }
        }
        OutlinedButton(
            onClick = {
                if (name.isBlank() || aiLoading) return@OutlinedButton
                aiLoading = true
                scope.launch {
                    try {
                        val g = grams.toIntOrNull()?.takeIf { it > 0 } ?: 100
                        val e = vm.estimateFoodEntry(name.trim(), g)
                        if (grams.isBlank()) grams = g.toString()
                        kcal = e.kcal.input1(); protein = e.protein.input1(); carbs = e.carbs.input1(); fat = e.fat.input1()
                        fiber = e.fiber.takeIf { it > 0 }?.input1() ?: ""
                        sugar = e.sugar.takeIf { it > 0 }?.input1() ?: ""
                        sodium = e.sodium.takeIf { it > 0 }?.input1() ?: ""
                        base = EditorBase(g, kcal, protein, carbs, fat, fiber, sugar, sodium)
                        vm.say(ctx.getString(R.string.nut_ai_estimate_done))
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        vm.say(vm.coach.friendly(e))
                    } finally {
                        aiLoading = false
                    }
                }
            },
            enabled = name.isNotBlank() && !aiLoading,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (aiLoading) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Filled.AutoAwesome, null, Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(stringResource(if (aiLoading) R.string.nut_ai_estimate_loading else R.string.nut_ai_estimate_button))
        }
        DecimalField(stringResource(R.string.nut_calories_kcal), kcal, Modifier.fillMaxWidth()) { v -> kcal = v; markBase { it.copy(kcal = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DecimalField(stringResource(R.string.nut_protein_g), protein, Modifier.weight(1f)) { v -> protein = v; markBase { b -> b.copy(protein = v) } }
            DecimalField(stringResource(R.string.nut_carbs_g), carbs, Modifier.weight(1f)) { v -> carbs = v; markBase { b -> b.copy(carbs = v) } }
            DecimalField(stringResource(R.string.nut_fat_g), fat, Modifier.weight(1f)) { v -> fat = v; markBase { b -> b.copy(fat = v) } }
        }
        DecimalField(stringResource(R.string.nut_fiber_g_optional), fiber, Modifier.fillMaxWidth()) { v -> fiber = v; markBase { b -> b.copy(fiber = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DecimalField(stringResource(R.string.nut_sugar_g_optional), sugar, Modifier.weight(1f)) { v -> sugar = v; markBase { b -> b.copy(sugar = v) } }
            DecimalField(stringResource(R.string.nut_sodium_mg_optional), sodium, Modifier.weight(1f)) { v -> sodium = v; markBase { b -> b.copy(sodium = v) } }
        }
        Row(
            Modifier.fillMaxWidth().toggleable(value = planned, role = Role.Checkbox) { planned = it },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(planned, null)
            Text(stringResource(R.string.nut_planned_toggle), fontSize = 14.sp)
        }
        if (initial == null) Row(
            Modifier.fillMaxWidth().toggleable(value = fav, role = Role.Checkbox) { fav = it },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(fav, null)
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
private fun TargetsDialog(initial: Targets, onDismiss: () -> Unit, onSave: (Int, Int, Int, Int, Int, Int, Int) -> Unit) {
    fun s(v: Int) = if (v > 0) v.toString() else ""
    var kcal by remember { mutableStateOf(s(initial.kcal)) }
    var protein by remember { mutableStateOf(s(initial.protein)) }
    var carbs by remember { mutableStateOf(s(initial.carbs)) }
    var fat by remember { mutableStateOf(s(initial.fat)) }
    var fiber by remember { mutableStateOf(s(initial.fiber)) }
    var sugar by remember { mutableStateOf(s(initial.sugar)) }
    var sodium by remember { mutableStateOf(s(initial.sodium)) }
    AppSheet(
        title = stringResource(R.string.nut_daily_targets), onDismiss = onDismiss,
        onConfirm = {
            onSave(
                kcal.toIntOrNull() ?: 0, protein.toIntOrNull() ?: 0, carbs.toIntOrNull() ?: 0, fat.toIntOrNull() ?: 0,
                (fiber.toIntOrNull() ?: 30).coerceIn(1, 300), (sugar.toIntOrNull() ?: 50).coerceIn(1, 500),
                (sodium.toIntOrNull() ?: 2300).coerceIn(500, 10000)
            )
        }
    ) {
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
        Text(stringResource(R.string.nut_targets_hint), color = Muted, fontSize = 12.sp)
    }
}
