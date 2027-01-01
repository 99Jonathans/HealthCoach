package com.example.healthcoach.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.BuildConfig
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.data.ActivityLevel
import com.example.healthcoach.data.EnergyGoal
import com.example.healthcoach.data.EnergyInput
import com.example.healthcoach.data.EnergyProfile
import com.example.healthcoach.data.EnergyResult
import com.example.healthcoach.RestorePreviewState
import com.example.healthcoach.clearRestorePreview
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.previewRestore
import com.example.healthcoach.restoreBackup
import com.example.healthcoach.saveTargets
import com.example.healthcoach.submitRestorePassword
import com.example.healthcoach.sync.HealthConnectSource

/** Number of onboarding steps (welcome, Health Connect, AI key, appearance, profile, goals). */
private const val ONB_STEPS = 6

/**
 * First-run flow in short steps with progress: what the app does, Health Connect, AI key (enter and
 * test right here), profile and targets, and optional step / sleep / workout goals.
 */
@Composable
fun OnboardingScreen(vm: MainViewModel) {
    val c by vm.connections.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val targets by vm.targets.collectAsStateWithLifecycle()
    val waterGoal by vm.waterGoal.collectAsStateWithLifecycle()
    val sleepGoal by vm.sleepGoal.collectAsStateWithLifecycle()
    val stepGoal by vm.stepGoal.collectAsStateWithLifecycle()
    val workoutGoal by vm.workoutGoal.collectAsStateWithLifecycle()
    val aiSettings by vm.aiSettings.collectAsStateWithLifecycle()
    val aiTesting by vm.aiTesting.collectAsStateWithLifecycle()
    val aiTestResult by vm.aiTestResult.collectAsStateWithLifecycle()
    val mode by vm.themeMode.collectAsStateWithLifecycle()
    val accent by vm.themeColor.collectAsStateWithLifecycle()
    val design by vm.themeDesign.collectAsStateWithLifecycle()
    val textScale by vm.textScale.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var step by rememberSaveable { mutableIntStateOf(0) }
    var name by rememberSaveable { mutableStateOf(profile) }
    var kcal by rememberSaveable { mutableStateOf(targets.kcal.takeIf { it > 0 }?.toString() ?: "") }
    var protein by rememberSaveable { mutableStateOf(targets.protein.takeIf { it > 0 }?.toString() ?: "") }
    var water by rememberSaveable { mutableStateOf(waterGoal.toString()) }
    var sleepMin by rememberSaveable { mutableStateOf(sleepGoal.toString()) }
    var stepsGoal by rememberSaveable { mutableStateOf(stepGoal.toString()) }
    var workoutsGoal by rememberSaveable { mutableStateOf(workoutGoal.toString()) }
    // The API key stays in memory only and is never written into the saved instance state.
    var aiKey by rememberSaveable { mutableStateOf("") }
    var aiSaved by rememberSaveable { mutableStateOf(false) }
    var showKey by rememberSaveable { mutableStateOf(false) }
    val tokens = remember(ctx) { Tokens(ctx) }
    // Quick target estimate (Mifflin-St Jeor) on the profile step.
    val calcYear = remember { java.time.LocalDate.now().year }
    var calcSex by rememberSaveable { mutableStateOf("m") }
    var calcAge by rememberSaveable { mutableStateOf("") }
    var calcHeight by rememberSaveable { mutableStateOf("") }
    var calcWeight by rememberSaveable { mutableStateOf("") }
    var calcActivity by rememberSaveable { mutableIntStateOf(ActivityLevel.MODERATE.ordinal) }
    var calcGoal by rememberSaveable { mutableIntStateOf(EnergyGoal.MAINTAIN.ordinal) }
    // Saved across rotation (and process recreation) as seven integers.
    var calcResult by rememberSaveable(
        stateSaver = androidx.compose.runtime.saveable.listSaver<EnergyResult?, Any>(
            save = { r -> if (r == null) emptyList() else listOf(r.bmr, r.tdee, r.kcal, r.protein, r.carbs, r.fat, r.fiber) },
            restore = { l ->
                if (l.size == 7 && l.all { it is Int }) EnergyResult(l[0] as Int, l[1] as Int, l[2] as Int, l[3] as Int, l[4] as Int, l[5] as Int, l[6] as Int)
                else null
            }
        )
    ) { mutableStateOf<EnergyResult?>(null) }
    var calcError by rememberSaveable { mutableStateOf(false) }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { vm.clearRestorePreview(); vm.previewRestore(uri) }
    }
    val restoreState by vm.restorePreview.collectAsStateWithLifecycle()

    /** True when a field has text but it is not a valid number in [range] (saving would skip it silently). */
    fun badInt(raw: String, range: IntRange): Boolean =
        raw.trim().isNotEmpty() && raw.trim().toIntOrNull()?.let { it in range } != true

    val bgPermLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        vm.refreshConnections(); vm.sync()
    }
    val permLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { res ->
        vm.refreshConnections(); vm.sync()
        // Ask for background reading right after the core data types are allowed, so the hourly sync works.
        if (res.isNotEmpty()) runCatching { bgPermLauncher.launch(HealthConnectSource.BACKGROUND) }
    }
    val aiReady = aiSettings.apiKey.isNotBlank() || BuildConfig.AI_API_KEY.isNotBlank()
    val okPrefix = stringResource(R.string.ai_test_ok).substringBefore("%")

    fun saveProfileTargets() {
        if (name.isNotBlank()) vm.saveProfile(name.trim())
        // Only save valid targets; blank or invalid fields keep the existing values (never wipe them to 0).
        val k = kcal.trim().toIntOrNull()?.takeIf { it in 800..6000 } ?: targets.kcal
        val p = protein.trim().toIntOrNull()?.takeIf { it in 0..500 } ?: targets.protein
        if (k != targets.kcal || p != targets.protein) {
            vm.saveTargets(k, p, targets.carbs, targets.fat, targets.fiber, targets.sugar, targets.sodium)
        }
        water.trim().toIntOrNull()?.takeIf { it in 500..10000 }?.let { vm.saveWaterGoal(it) }
    }

    fun saveGoalFields() {
        sleepMin.trim().toIntOrNull()?.takeIf { it in 300..720 }?.let { vm.saveSleepGoal(it) }
        stepsGoal.trim().toIntOrNull()?.takeIf { it in 1000..50000 }?.let { vm.saveStepGoal(it) }
        workoutsGoal.trim().toIntOrNull()?.takeIf { it in 1..14 }?.let { vm.saveWorkoutGoal(it) }
    }

    fun saveAiKey() {
        if (aiKey.isNotBlank()) {
            vm.saveAiSettings(aiKey.trim(), aiSettings.baseUrl, aiSettings.model)
            aiKey = ""
            aiSaved = true
        }
    }

    // Skip keeps everything that was already filled in; only the missing steps stay untouched.
    fun skipOnboarding() {
        saveProfileTargets(); saveGoalFields(); saveAiKey()
        vm.completeOnboarding()
    }

    // System back goes one step back instead of closing the app.
    BackHandler(enabled = step > 0) { step-- }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp)
            .statusBarsPadding().navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.t2_step_of, step + 1, ONB_STEPS),
                Modifier.weight(1f), color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
            if (step < ONB_STEPS - 1) {
                TextButton(onClick = { skipOnboarding() }, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.onb_skip), fontSize = 12.sp)
                }
            }
        }
        LinearProgressIndicator(
            progress = { (step + 1f) / ONB_STEPS },
            modifier = Modifier.fillMaxWidth().height(4.dp),
            color = Green, trackColor = Green.copy(alpha = 0.15f), drawStopIndicator = {}
        )

        when (step) {
            0 -> {
                Text(stringResource(R.string.onb_welcome), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.onb_subtitle), color = Muted, fontSize = 14.sp)
                AppCard(stringResource(R.string.onb_what_you_get), Green) {
                    OnboardRow(Icons.Filled.Favorite, stringResource(R.string.onb_nutrition_title), stringResource(R.string.onb_nutrition_sub))
                    OnboardRow(Icons.Filled.FitnessCenter, stringResource(R.string.onb_training_title), stringResource(R.string.onb_training_sub))
                    OnboardRow(Icons.Filled.AutoAwesome, stringResource(R.string.onb_coach_title), stringResource(R.string.onb_coach_sub))
                }
                Text(stringResource(R.string.onb_hyperos_hint), color = Muted, fontSize = 11.sp)
                OutlinedButton(
                    onClick = {
                        restorePicker.launch(
                            arrayOf(
                                "application/zip", "application/x-zip-compressed", "application/x-zip",
                                "application/json", "application/octet-stream", "text/plain"
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.fs_onb_restore)) }
                Text(stringResource(R.string.fs_onb_restore_note), color = Muted, fontSize = 11.sp)
            }
            1 -> {
                Text(stringResource(R.string.onb_hc_title), style = MaterialTheme.typography.titleLarge)
                AppCard(stringResource(R.string.onb_hc_title), Blue) {
                    Text(
                        if (!c.hcAvailable) stringResource(R.string.onb_hc_unavailable)
                        else if (c.hc) stringResource(R.string.onb_hc_connected_note)
                        else stringResource(R.string.onb_hc_prompt),
                        color = if (c.hc) Green else Muted, fontSize = 13.sp
                    )
                    if (c.hcAvailable) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (c.hc) Text(stringResource(R.string.onb_hc_connected), color = Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            else Button(onClick = { permLauncher.launch(HealthConnectSource.CORE) }) { Text(stringResource(R.string.onb_hc_connect)) }
                        }
                        if (c.hc && !c.hcBg) {
                            TextButton(onClick = { bgPermLauncher.launch(HealthConnectSource.BACKGROUND) }, contentPadding = PaddingValues(0.dp)) {
                                Text(stringResource(R.string.onb_hc_bg_button), fontSize = 12.sp)
                            }
                        }
                        Text(stringResource(R.string.onb_hc_optional_note), color = Muted, fontSize = 11.sp)
                    }
                }
            }
            2 -> {
                Text(stringResource(R.string.onb_ai_title), style = MaterialTheme.typography.titleLarge)
                AppCard(stringResource(R.string.onb_ai_title), if (aiReady) Green else Orange) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.Key, null, tint = if (aiReady) Green else Orange)
                        Column {
                            Text(stringResource(if (aiReady) R.string.onb_ai_found else R.string.onb_ai_missing), fontWeight = FontWeight.SemiBold)
                            Text(
                                stringResource(if (aiReady) R.string.onb_ai_ready else R.string.t2_ai_missing_note),
                                color = Muted, fontSize = 12.sp
                            )
                        }
                    }
                    OutlinedTextField(
                        aiKey, { aiKey = it.take(200); aiSaved = false }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.t2_ai_key_label)) },
                        placeholder = { Text(stringResource(if (aiReady) R.string.set_ai_key_set else R.string.set_ai_key_missing)) },
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    stringResource(if (showKey) R.string.set_ai_hide_key else R.string.set_ai_show_key)
                                )
                            }
                        }
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { saveAiKey() },
                            enabled = aiKey.isNotBlank(), modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.t2_ai_save), fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = { vm.testAi(aiKey.trim(), aiSettings.baseUrl, aiSettings.model) },
                            enabled = !aiTesting, modifier = Modifier.weight(1f)
                        ) { Text(stringResource(if (aiTesting) R.string.t2_ai_testing else R.string.set_ai_test), fontSize = 12.sp) }
                    }
                    if (aiSaved) Text(stringResource(R.string.t2_ai_saved), color = Green, fontSize = 12.sp)
                    aiTestResult?.let {
                        Text(it, color = if (it.startsWith(okPrefix)) Green else Warn, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                ctx.startActivity(
                                    android.content.Intent(
                                        android.content.Intent.ACTION_VIEW,
                                        android.net.Uri.parse("https://aistudio.google.com/app/apikey")
                                    )
                                )
                            }
                        }
                    ) { Text(stringResource(R.string.ai_get_key), fontSize = 12.sp) }
                    // Developer wording (local.properties) is only shown in debug builds.
                    if (BuildConfig.DEBUG) Text(stringResource(R.string.onb_ai_hint), color = Muted, fontSize = 11.sp)
                }
            }
            3 -> {
                val dark = currentColors.dark
                val systemPreview = dynamicPreviewPalette(dark)
                val accents = if (Build.VERSION.SDK_INT >= 31) AccentIds + SYSTEM_ACCENT else AccentIds
                Text(stringResource(R.string.onb_appearance_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.onb_appearance_note), color = Muted, fontSize = 12.sp)
                AppCard(stringResource(R.string.onb_appearance_title), Gold) {
                    Text(stringResource(R.string.appearance_mode_label), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    listOf(
                        "system" to R.string.set_theme_system, "light" to R.string.set_theme_light,
                        "dark" to R.string.set_theme_dark, "auto" to R.string.set_theme_auto,
                        "black" to R.string.set_theme_black
                    ).chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { (value, label) ->
                                FilterChip(
                                    selected = mode == value, onClick = { vm.saveThemeMode(value) },
                                    label = { Text(stringResource(label), maxLines = 1, fontSize = 12.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    if (mode == "auto") Text(stringResource(R.string.appearance_mode_auto_note), color = Muted, fontSize = 11.sp)
                    if (mode == "black") Text(stringResource(R.string.appearance_mode_black_note), color = Muted, fontSize = 11.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.appearance_color_label), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    accents.chunked(2).forEach { rowIds ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowIds.forEach { id ->
                                val pal = if (id == SYSTEM_ACCENT && systemPreview != null) systemPreview else paletteFor(id, dark)
                                val selected = accent == id
                                val shape = RoundedCornerShape(12.dp)
                                Surface(
                                    modifier = Modifier.weight(1f).clip(shape).selectable(selected = selected, role = Role.RadioButton) { vm.saveThemeColor(id) },
                                    shape = shape,
                                    color = if (selected) currentColors.primaryContainer else Surf2,
                                    border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Green else Line)
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(Modifier.size(14.dp).clip(CircleShape).background(pal.green))
                                        Text(
                                            stringResource(onbAccentLabel(id)), fontSize = 11.sp, maxLines = 2,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                            if (rowIds.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.appearance_design_label), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DesignIds.forEach { id ->
                            val selected = design == id
                            val shape = RoundedCornerShape(12.dp)
                            Surface(
                                modifier = Modifier.weight(1f).clip(shape).selectable(selected = selected, role = Role.RadioButton) { vm.saveThemeDesign(id) },
                                shape = shape,
                                color = if (selected) currentColors.primaryContainer else Surf2,
                                border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Green else Line)
                            ) {
                                Text(
                                    stringResource(
                                        when (id) { "modern" -> R.string.design_modern; "soft" -> R.string.design_soft; else -> R.string.design_editorial }
                                    ),
                                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 11.sp, maxLines = 2,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.appearance_text_label), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("normal" to R.string.text_normal, "large" to R.string.text_large, "xlarge" to R.string.text_xlarge).forEach { (value, label) ->
                            FilterChip(
                                selected = textScale == value, onClick = { vm.saveTextScale(value) },
                                label = { Text(stringResource(label), maxLines = 1, fontSize = 12.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
            4 -> {
                Text(stringResource(R.string.onb_profile_title), style = MaterialTheme.typography.titleLarge)
                AppCard(stringResource(R.string.onb_profile_title), Purple) {
                    OutlinedTextField(
                        name, { name = it.take(300) }, Modifier.fillMaxWidth(), minLines = 2,
                        label = { Text(stringResource(R.string.onb_profile_label)) },
                        placeholder = { Text(stringResource(R.string.onb_profile_placeholder)) }
                    )
                    // Quick estimate instead of guessing calories and protein.
                    HorizontalDivider()
                    Text(stringResource(R.string.r2ui_calc_title), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(stringResource(R.string.r2ui_calc_note), color = Muted, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = calcSex == "m", onClick = { calcSex = "m"; calcResult = null; calcError = false }, label = { Text(stringResource(R.string.en_male), fontSize = 12.sp) })
                        FilterChip(selected = calcSex == "f", onClick = { calcSex = "f"; calcResult = null; calcError = false }, label = { Text(stringResource(R.string.en_female), fontSize = 12.sp) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumField(stringResource(R.string.en_age), calcAge, Modifier.weight(1f)) { calcAge = it; calcResult = null; calcError = false }
                        NumField(stringResource(R.string.en_height), calcHeight, Modifier.weight(1f)) { calcHeight = it; calcResult = null; calcError = false }
                        OutlinedTextField(
                            calcWeight,
                            { calcWeight = it.replace(',', '.').filter { c -> c.isDigit() || c == '.' }.take(6); calcResult = null; calcError = false },
                            Modifier.weight(1f), singleLine = true,
                            label = { Text(stringResource(R.string.en_weight), maxLines = 1) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                    }
                    Text(stringResource(R.string.en_activity), color = Muted, fontSize = 11.sp)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActivityLevel.entries.forEachIndexed { i, a ->
                            FilterChip(
                                selected = calcActivity == i,
                                onClick = { calcActivity = i; calcResult = null; calcError = false },
                                label = { Text(stringResource(onbActivityLabel(a)), fontSize = 11.sp, maxLines = 1) }
                            )
                        }
                    }
                    Text(stringResource(R.string.en_goal), color = Muted, fontSize = 11.sp)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EnergyGoal.entries.forEachIndexed { i, g ->
                            FilterChip(
                                selected = calcGoal == i,
                                onClick = { calcGoal = i; calcResult = null; calcError = false },
                                label = { Text(stringResource(onbGoalLabel(g)), fontSize = 11.sp, maxLines = 1) }
                            )
                        }
                    }
                    Button(
                        onClick = {
                            val a = calcAge.toIntOrNull()
                            val h = calcHeight.toIntOrNull()
                            val w = calcWeight.replace(',', '.').toDoubleOrNull()
                            val r = if (a != null && h != null && w != null)
                                EnergyProfile.suggest(EnergyInput(calcSex, a, h, w, ActivityLevel.fromIndex(calcActivity), EnergyGoal.entries[calcGoal]))
                            else null
                            calcResult = r
                            calcError = r == null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.en_calc_button), fontSize = 12.sp) }
                    if (calcError) Text(stringResource(R.string.en_invalid), color = Warn, fontSize = 11.sp)
                    calcResult?.let { r ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                stringResource(R.string.en_result, r.kcal, r.protein, r.carbs, r.fat, r.fiber),
                                color = Green, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                            )
                            FilledTonalButton(
                                onClick = {
                                    kcal = r.kcal.toString(); protein = r.protein.toString()
                                    calcAge.toIntOrNull()?.takeIf { EnergyProfile.validAge(it) }?.let {
                                        tokens.put("birth_year", EnergyProfile.birthYearFromAge(it, calcYear))
                                    }
                                    calcHeight.toIntOrNull()?.takeIf { EnergyProfile.validHeight(it) }?.let { vm.saveHeight(it) }
                                    tokens.put("sex", calcSex)
                                    tokens.put("activity_level", calcActivity.toLong())
                                    tokens.put("energy_goal", calcGoal.toLong())
                                    calcResult = null; calcError = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(stringResource(R.string.r2ui_calc_apply), fontSize = 12.sp) }
                        }
                    }
                    HorizontalDivider()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumField(stringResource(R.string.onb_calories), kcal, Modifier.weight(1f)) { kcal = it }
                        NumField(stringResource(R.string.onb_protein), protein, Modifier.weight(1f)) { protein = it }
                    }
                    if (badInt(kcal, 800..6000)) Text(stringResource(R.string.fs_onb_hint_kcal), color = Warn, fontSize = 11.sp)
                    if (badInt(protein, 0..500)) Text(stringResource(R.string.fs_onb_hint_protein), color = Warn, fontSize = 11.sp)
                    NumField(stringResource(R.string.onb_water_goal), water, Modifier.fillMaxWidth()) { water = it }
                    if (badInt(water, 500..10000)) Text(stringResource(R.string.fs_onb_hint_water), color = Warn, fontSize = 11.sp)
                    Text(stringResource(R.string.onb_empty_hint), color = Muted, fontSize = 11.sp)
                }
            }
            else -> {
                Text(stringResource(R.string.t2_goals_title), style = MaterialTheme.typography.titleLarge)
                AppCard(stringResource(R.string.t2_goals_title), Blue) {
                    Text(stringResource(R.string.t2_goals_note), color = Muted, fontSize = 12.sp)
                    NumField(stringResource(R.string.t2_sleep_goal), sleepMin, Modifier.fillMaxWidth()) { sleepMin = it }
                    Text(stringResource(R.string.set_goal_sleep_hint), color = Muted, fontSize = 11.sp)
                    if (badInt(sleepMin, 300..720)) Text(stringResource(R.string.fs_onb_hint_sleep), color = Warn, fontSize = 11.sp)
                    NumField(stringResource(R.string.t2_steps_goal), stepsGoal, Modifier.fillMaxWidth()) { stepsGoal = it }
                    Text(stringResource(R.string.set_goal_steps_hint), color = Muted, fontSize = 11.sp)
                    if (badInt(stepsGoal, 1000..50000)) Text(stringResource(R.string.fs_onb_hint_steps), color = Warn, fontSize = 11.sp)
                    NumField(stringResource(R.string.t2_workouts_goal), workoutsGoal, Modifier.fillMaxWidth()) { workoutsGoal = it }
                    Text(stringResource(R.string.set_goal_workouts_hint), color = Muted, fontSize = 11.sp)
                    if (badInt(workoutsGoal, 1..14)) Text(stringResource(R.string.fs_onb_hint_workouts), color = Warn, fontSize = 11.sp)
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (step > 0) {
                OutlinedButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        step--
                    }, Modifier.weight(1f)
                ) { Text(stringResource(R.string.t2_back)) }
            }
            Button(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    when (step) {
                        2 -> saveAiKey()
                        4 -> saveProfileTargets()
                    }
                    if (step < ONB_STEPS - 1) {
                        step++
                    } else {
                        saveProfileTargets(); saveGoalFields(); saveAiKey()
                        vm.completeOnboarding()
                    }
                },
                Modifier.weight(1f)
            ) { Text(stringResource(if (step < ONB_STEPS - 1) R.string.t2_next else R.string.t2_finish)) }
        }
        if (step == ONB_STEPS - 1) {
            TextButton(onClick = { skipOnboarding() }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.onb_skip))
            }
        }
        Spacer(Modifier.height(16.dp))
    }
    restoreState?.let { OnboardingRestoreDialog(vm, it) }
}

/** Compact restore flow for new phones: preview, optional password and merge restore into the empty app. */
@Composable
private fun OnboardingRestoreDialog(vm: MainViewModel, state: RestorePreviewState) {
    var pw by rememberSaveable { mutableStateOf("") }
    when (state) {
        is RestorePreviewState.Loading -> AlertDialog(
            onDismissRequest = { vm.clearRestorePreview() },
            title = { Text(stringResource(R.string.fs_onb_restore)) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.fs_onb_restore_reading), fontSize = 13.sp)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { vm.clearRestorePreview() }) { Text(stringResource(R.string.common_cancel)) } }
        )
        is RestorePreviewState.NeedsPassword -> AlertDialog(
            onDismissRequest = { vm.clearRestorePreview() },
            title = { Text(stringResource(R.string.fs_onb_restore_password)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (state.wrong) Text(stringResource(R.string.fs_onb_restore_wrong_pw), color = Warn, fontSize = 12.sp)
                    OutlinedTextField(
                        pw, { pw = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.fs_onb_restore_password)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.submitRestorePassword(pw) }, enabled = pw.isNotBlank()) {
                    Text(stringResource(R.string.common_ok))
                }
            },
            dismissButton = { TextButton(onClick = { vm.clearRestorePreview() }) { Text(stringResource(R.string.common_cancel)) } }
        )
        is RestorePreviewState.Ready -> AlertDialog(
            onDismissRequest = { vm.clearRestorePreview() },
            title = { Text(stringResource(R.string.fs_onb_restore_ready_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(
                            R.string.fs_onb_restore_summary, state.preview.food, state.preview.workouts,
                            state.preview.water, state.preview.body
                        ),
                        fontSize = 13.sp
                    )
                    Text(stringResource(R.string.fs_onb_restore_note_merge), color = Muted, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    // Restored data, targets and goals replace the onboarding fields: finish onboarding directly.
                    vm.restoreBackup(state.uri, replace = false, includeSettings = true) { vm.completeOnboarding() }
                }) {
                    Text(stringResource(R.string.fs_onb_restore_confirm))
                }
            },
            dismissButton = { TextButton(onClick = { vm.clearRestorePreview() }) { Text(stringResource(R.string.common_cancel)) } }
        )
        is RestorePreviewState.Error -> AlertDialog(
            onDismissRequest = { vm.clearRestorePreview() },
            title = { Text(stringResource(R.string.fs_onb_restore_failed)) },
            text = { Text(state.message.ifBlank { stringResource(R.string.fs_onb_restore_failed) }, fontSize = 13.sp) },
            confirmButton = { TextButton(onClick = { vm.clearRestorePreview() }) { Text(stringResource(R.string.common_ok)) } }
        )
    }
}

private fun onbActivityLabel(a: ActivityLevel): Int = when (a) {
    ActivityLevel.SEDENTARY -> R.string.en_act_sedentary
    ActivityLevel.LIGHT -> R.string.en_act_light
    ActivityLevel.MODERATE -> R.string.en_act_moderate
    ActivityLevel.ACTIVE -> R.string.en_act_active
    ActivityLevel.VERY_ACTIVE -> R.string.en_act_very
}

private fun onbGoalLabel(g: EnergyGoal): Int = when (g) {
    EnergyGoal.LOSE -> R.string.en_goal_lose
    EnergyGoal.MAINTAIN -> R.string.en_goal_maintain
    EnergyGoal.GAIN -> R.string.en_goal_gain
}

private fun onbAccentLabel(id: String): Int = when (id) {
    "ocean" -> R.string.color_ocean
    "violet" -> R.string.color_violet
    "rose" -> R.string.color_rose
    "sunset" -> R.string.color_sunset
    "graphite" -> R.string.color_graphite
    "system" -> R.string.color_system
    else -> R.string.color_jade
}

@Composable
private fun OnboardRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, tint = Green, modifier = Modifier.size(22.dp))
        Column {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(sub, color = Muted, fontSize = 12.sp)
        }
    }
}
