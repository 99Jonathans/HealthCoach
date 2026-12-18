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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.BuildConfig
import com.example.healthcoach.MainViewModel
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
    val permLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        vm.refreshConnections(); vm.sync()
    }
    val aiReady = BuildConfig.AI_API_KEY.isNotBlank()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp).statusBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Text("Welcome to Health Coach", style = MaterialTheme.typography.headlineMedium)
        Text(
            "One calm place for food, training, sleep and a coach that knows your numbers. Everything stays on your phone.",
            color = Muted, fontSize = 14.sp
        )
        AppCard("WHAT YOU GET", Green) {
            OnboardRow(Icons.Filled.Favorite, "Nutrition & water", "Fast logging, barcode scan, photo and voice.")
            OnboardRow(Icons.Filled.FitnessCenter, "Training", "LiftOff import, last time, PRs, routines and rest timer.")
            OnboardRow(Icons.Filled.AutoAwesome, "AI Coach", "Chat threads, photos and safe app actions.")
        }
        AppCard("HEALTH CONNECT", Blue) {
            Text(
                if (!c.hcAvailable) "Health Connect is not available on this phone. You can still use everything manually."
                else if (c.hc) "Connected. Sleep, steps, heart rate, workouts and body data are synced."
                else "Connect Health Connect to read sleep, steps, heart rate and weight from your watch and scale.",
                color = if (c.hc) Green else Muted, fontSize = 13.sp
            )
            if (c.hcAvailable) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (c.hc) Text("\u2713 Connected", color = Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    else Button(onClick = { permLauncher.launch(HealthConnectSource.CORE) }) { Text("Connect Health Connect") }
                }
                Text(
                    "You can grant optional workout and body permissions later in Sources & settings.",
                    color = Muted, fontSize = 11.sp
                )
            }
        }
        AppCard("AI COACH KEY", if (aiReady) Green else Orange) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Filled.Key, null, tint = if (aiReady) Green else Orange)
                Column {
                    Text(if (aiReady) "AI key found" else "AI key missing", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (aiReady) "Coach, briefing, reports, photo and voice logging are ready."
                        else "Add AI_API_KEY (and optionally AI_BASE_URL, AI_MODEL) to local.properties, then rebuild. You can use the app without it.",
                        color = Muted, fontSize = 12.sp
                    )
                }
            }
        }
        AppCard("ABOUT YOU & GOALS", Purple) {
            OutlinedTextField(
                name, { name = it.take(300) }, Modifier.fillMaxWidth(), minLines = 2,
                label = { Text("Short profile (optional)") },
                placeholder = { Text("e.g. 31M, 182 cm, goal: lean bulk, lifts 4x/week, vegetarian") }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Calories", kcal, Modifier.weight(1f)) { kcal = it }
                NumField("Protein g", protein, Modifier.weight(1f)) { protein = it }
            }
            NumField("Water goal (ml)", water, Modifier.fillMaxWidth()) { water = it }
            Text("Leave fields empty to set them later in the app.", color = Muted, fontSize = 11.sp)
        }
        Button(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                if (name.isNotBlank()) vm.saveProfile(name.trim())
                if (kcal.isNotEmpty() || protein.isNotEmpty()) {
                    vm.saveTargets(kcal.toIntOrNull() ?: 0, protein.toIntOrNull() ?: 0, targets.carbs, targets.fat)
                }
                water.toIntOrNull()?.let { vm.saveWaterGoal(it) }
                vm.completeOnboarding()
            },
            Modifier.fillMaxWidth()
        ) { Text("Start using Health Coach") }
        TextButton(onClick = { vm.completeOnboarding() }, Modifier.fillMaxWidth()) {
            Text("Skip for now — I'll set this up in Settings")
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
