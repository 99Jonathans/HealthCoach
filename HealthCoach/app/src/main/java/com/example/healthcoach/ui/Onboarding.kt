package com.example.healthcoach.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.BuildConfig
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.saveTargets
import com.example.healthcoach.sync.HealthConnectSource

/** First-run flow: what the app does, Health Connect, AI key status, profile, targets and water goal. */
@Composable
fun OnboardingScreen(vm: MainViewModel) {
    val c by vm.connections.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val targets by vm.targets.collectAsStateWithLifecycle()
    val waterGoal by vm.waterGoal.collectAsStateWithLifecycle()
    var name by remember(profile) { mutableStateOf(profile) }
    var kcal by remember(targets) { mutableStateOf(targets.kcal.takeIf { it > 0 }?.toString() ?: "") }
    var protein by remember(targets) { mutableStateOf(targets.protein.takeIf { it > 0 }?.toString() ?: "") }
    var water by remember(waterGoal) { mutableStateOf(waterGoal.toString()) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val bgPermLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        vm.refreshConnections(); vm.sync()
    }
    val permLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { res ->
        vm.refreshConnections(); vm.sync()
        // Ask for background reading right after the core data types are allowed, so the hourly sync works.
        if (res.isNotEmpty()) runCatching { bgPermLauncher.launch(HealthConnectSource.BACKGROUND) }
    }
    val aiSettings by vm.aiSettings.collectAsStateWithLifecycle()
    val aiReady = aiSettings.apiKey.isNotBlank() || BuildConfig.AI_API_KEY.isNotBlank()
    val ctx = androidx.compose.ui.platform.LocalContext.current

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp)
            .statusBarsPadding().navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.onb_welcome), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(R.string.onb_subtitle),
            color = Muted, fontSize = 14.sp
        )
        AppCard(stringResource(R.string.onb_what_you_get), Green) {
            OnboardRow(Icons.Filled.Favorite, stringResource(R.string.onb_nutrition_title), stringResource(R.string.onb_nutrition_sub))
            OnboardRow(Icons.Filled.FitnessCenter, stringResource(R.string.onb_training_title), stringResource(R.string.onb_training_sub))
            OnboardRow(Icons.Filled.AutoAwesome, stringResource(R.string.onb_coach_title), stringResource(R.string.onb_coach_sub))
        }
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
                Text(
                    stringResource(R.string.onb_hc_optional_note),
                    color = Muted, fontSize = 11.sp
                )
            }
        }
        AppCard(stringResource(R.string.onb_ai_title), if (aiReady) Green else Orange) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Filled.Key, null, tint = if (aiReady) Green else Orange)
                Column {
                    Text(stringResource(if (aiReady) R.string.onb_ai_found else R.string.onb_ai_missing), fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(if (aiReady) R.string.onb_ai_ready else R.string.onb_ai_hint),
                        color = Muted, fontSize = 12.sp
                    )
                }
            }
            if (!aiReady) {
                Text(stringResource(R.string.onb_ai_open_settings), color = Muted, fontSize = 11.sp)
                Text(stringResource(R.string.onb_ai_inapp_hint), color = Muted, fontSize = 11.sp)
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
            }
        }
        AppCard(stringResource(R.string.onb_profile_title), Purple) {
            OutlinedTextField(
                name, { name = it.take(300) }, Modifier.fillMaxWidth(), minLines = 2,
                label = { Text(stringResource(R.string.onb_profile_label)) },
                placeholder = { Text(stringResource(R.string.onb_profile_placeholder)) }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField(stringResource(R.string.onb_calories), kcal, Modifier.weight(1f)) { kcal = it }
                NumField(stringResource(R.string.onb_protein), protein, Modifier.weight(1f)) { protein = it }
            }
            NumField(stringResource(R.string.onb_water_goal), water, Modifier.fillMaxWidth()) { water = it }
            Text(stringResource(R.string.onb_empty_hint), color = Muted, fontSize = 11.sp)
        }
        Text(stringResource(R.string.onb_hyperos_hint), color = Muted, fontSize = 11.sp)
        Button(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                if (name.isNotBlank()) vm.saveProfile(name.trim())
                // Only save valid targets; blank or invalid fields keep the existing values (never wipe them to 0).
                val k = kcal.trim().toIntOrNull()?.takeIf { it in 800..6000 } ?: targets.kcal
                val p = protein.trim().toIntOrNull()?.takeIf { it in 0..500 } ?: targets.protein
                if (k != targets.kcal || p != targets.protein) {
                    vm.saveTargets(k, p, targets.carbs, targets.fat, targets.fiber, targets.sugar, targets.sodium)
                }
                water.trim().toIntOrNull()?.takeIf { it in 500..10000 }?.let { vm.saveWaterGoal(it) }
                vm.completeOnboarding()
            },
            Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.onb_start)) }
        TextButton(onClick = { vm.completeOnboarding() }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.onb_skip))
        }
        Spacer(Modifier.height(16.dp))
    }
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
