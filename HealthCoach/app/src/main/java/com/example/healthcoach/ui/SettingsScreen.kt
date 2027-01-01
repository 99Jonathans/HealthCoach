package com.example.healthcoach.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.BuildConfig
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.data.DiagnosticsReport
import com.example.healthcoach.importHistoryUris
import android.app.AlarmManager
import com.example.healthcoach.data.AiConfig
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.AutoBackup
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.sync.HealthConnectSource
import com.example.healthcoach.widget.HealthWidgetReceiver

internal fun batteryOptimizationIgnored(ctx: Context): Boolean =
    (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)

/** Shows the system "Allow app to always run in background?" dialog; falls back to the settings list. */
internal fun requestIgnoreBatteryOptimization(ctx: Context) {
    try {
        ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
    } catch (e: Exception) {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }
}

/** App info page: on HyperOS/MIUI this is where "Autostart" and "Battery saver > No restrictions" live. */
internal fun openAppSettings(ctx: Context) {
    runCatching {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
    }
}

/** Lowercase search text with umlauts folded to their plain forms (Schlüssel -> schlussel, ß -> ss). */
internal fun normalizeSettingText(raw: String): String = raw.lowercase(java.util.Locale.ROOT)
    .replace("ä", "a").replace("ö", "o").replace("ü", "u").replace("ß", "ss")

/** Search words of a settings query, normalized (case, umlauts) and AND-combined. */
internal fun settingSearchWords(query: String): List<String> =
    normalizeSettingText(query).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

/** True when every word of [query] occurs in the title, keywords, id or group title of a settings card. */
internal fun settingEntryMatches(query: String, title: String, keywords: String, id: String, groupTitle: String = ""): Boolean {
    val words = settingSearchWords(query)
    if (words.isEmpty()) return true
    val hay = normalizeSettingText("$title $keywords $id $groupTitle")
    return words.all { hay.contains(it) }
}

/** True when the encrypted token store is not used and the plain fallback preferences exist. */
internal fun tokenFallbackUsed(ctx: Context): Boolean = runCatching {
    val dir = ctx.applicationInfo.dataDir + "/shared_prefs"
    java.io.File(dir, "secure_prefs_fallback.xml").exists() && !java.io.File(dir, "secure_prefs.xml").exists()
}.getOrDefault(false)

/** One searchable card inside a settings group. [keywords] are plain search terms in English and German. */
private class SettingsEntry(
    val id: String, val title: String, val keywords: String, val content: @Composable () -> Unit
)

/** A collapsible group of settings cards. */
private class SettingsGroup(val key: String, val title: String, val entries: List<SettingsEntry>)

/** Group header: clickable to expand/collapse when [onClick] is set (always expanded while searching). */
@Composable
private fun SettingsGroupHeader(title: String, count: Int, expanded: Boolean, onClick: (() -> Unit)?) {
    Surface(
        modifier = Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        shape = RoundedCornerShape(14.dp), color = Surf, border = BorderStroke(1.dp, Line)
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(stringResource(R.string.settings_group_items, count), color = Muted, fontSize = 12.sp)
            if (onClick != null) {
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = stringResource(if (expanded) R.string.settings_collapse else R.string.settings_expand),
                    tint = Muted
                )
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val c by vm.connections.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    var draft by rememberSaveable(profile) { mutableStateOf(profile) }
    var profileSaved by rememberSaveable { mutableStateOf(false) }
    val permLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        vm.refreshConnections(); vm.sync()
    }
    val historyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importHistoryUris(uris)
    }

    val ctx = LocalContext.current
    var batteryOk by remember { mutableStateOf(batteryOptimizationIgnored(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { batteryOk = batteryOptimizationIgnored(ctx) }

    var query by rememberSaveable { mutableStateOf("") }
    // Accordion: only one group is open at a time so the list stays short. The first group starts open.
    var openGroup by rememberSaveable { mutableStateOf("daily") }

    val groups = listOf(
        SettingsGroup(
            "daily", stringResource(R.string.settings_group_daily), listOf(
                SettingsEntry(
                    "goals", stringResource(R.string.set_goals_title),
                    "goals ziele water steps sleep workouts weight fast wasser schritte schlaf training gewicht fasten"
                ) { GoalsCard(vm) },
                SettingsEntry(
                    "diet", stringResource(R.string.set_diet_title),
                    "diet nutrition allergies dislikes vegetarian vegan ernahrung allergien abneigungen vegetarisch"
                ) { DietProfileCard(vm) },
                SettingsEntry(
                    "minimum_day", stringResource(R.string.x_min_title),
                    "minimum day minimaltag small actions min tag"
                ) { MinimumDaySettingsCard(vm) },
                SettingsEntry(
                    "reminders", stringResource(R.string.set_reminders_title),
                    "reminders erinnerungen notifications pause quiet ruhezeiten benachrichtigungen"
                ) { ReminderCard(vm) },
                SettingsEntry(
                    "shortcuts", stringResource(R.string.x_shortcut_title),
                    "food shortcuts kurzel phrases abkurzungen"
                ) { FoodShortcutsCard(vm) },
                SettingsEntry(
                    "profile", stringResource(R.string.set_profile_title),
                    "profile about you profil uber dich personal"
                ) {
                    Column {
                        Text(stringResource(R.string.set_profile_title), fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            draft, { draft = it; profileSaved = false }, Modifier.fillMaxWidth(), minLines = 3,
                            placeholder = { Text(stringResource(R.string.set_profile_placeholder)) }
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { vm.saveProfile(draft.trim()); profileSaved = true }) {
                                Text(stringResource(R.string.set_save_profile))
                            }
                            if (profileSaved) Text(stringResource(R.string.t2_profile_saved), color = Green, fontSize = 12.sp)
                        }
                    }
                }
            )
        ),
        SettingsGroup(
            "ai", stringResource(R.string.settings_group_ai), listOf(
                SettingsEntry(
                    "ai_settings", stringResource(R.string.set_ai_title),
                    "ai ki connection key model base url api schlussel modell verbindung"
                ) { AiSettingsCard(vm) },
                SettingsEntry(
                    "web_lookup", stringResource(R.string.set_web_lookup_title),
                    "web product lookup web-suche produkte suche internet"
                ) { WebLookupCard(vm) },
                SettingsEntry(
                    "cached_products", stringResource(R.string.set_cache_title),
                    "cached products cache produkte gespeichert"
                ) { CachedProductsCard(vm) },
                SettingsEntry(
                    "autopilot", stringResource(R.string.set_autopilot_title),
                    "proactive copilot ki suggestions vorschlage benachrichtigungen autopilot"
                ) { AutopilotCard(vm) },
                SettingsEntry(
                    "memory", stringResource(R.string.set_memory_title),
                    "coach memory ki memory gedachtnis fakten known about me"
                ) { CoachMemoryCard(vm) },
                SettingsEntry(
                    "ai_actions", stringResource(R.string.set_actions_title),
                    "ai ki action history undo verlauf ruckgangig aktionen"
                ) { AiActionsCard(vm) }
            )
        ),
        SettingsGroup(
            "data", stringResource(R.string.settings_group_data), listOf(
                SettingsEntry(
                    "import", stringResource(R.string.set_import_title),
                    "import csv json pdf word history verlauf dateien food workouts rezept rezepte"
                ) {
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Surf)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.set_import_title), fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.set_import_note), color = Muted, fontSize = 12.sp)
                            Button(onClick = { historyPicker.launch(HISTORY_IMPORT_MIMES) }, Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.set_import_button))
                            }
                            ImportHistorySection()
                        }
                    }
                },
                SettingsEntry(
                    "backup", stringResource(R.string.set_backup_title),
                    "backup restore csv export sicherung wiederherstellen auto backup passwort password verschlusselung verschlusselt hcb"
                ) { BackupCard(vm) },
                SettingsEntry(
                    "export_hc", stringResource(R.string.set_hc_export_title),
                    "health connect export health connect"
                ) { ExportCard(vm) },
                SettingsEntry(
                    "liftoff", stringResource(R.string.set_liftoff_title),
                    "liftoff integration workouts"
                ) { LiftOffCard(vm) },
                SettingsEntry(
                    "sync", stringResource(R.string.set_sync_now),
                    "sync now jetzt synchronisieren status health connect"
                ) {
                    Column {
                        Button(onClick = { vm.sync() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.set_sync_now)) }
                        Spacer(Modifier.height(4.dp))
                        Text(status, color = if (status.contains("\u2717")) Warn else Muted, fontSize = 12.sp)
                    }
                },
                SettingsEntry(
                    "clear_chat", stringResource(R.string.set_clear_chat),
                    "clear chat history chats loschen veroffentlichen"
                ) { ClearChatCard(vm) },
                SettingsEntry(
                    "wipe", stringResource(R.string.set_wipe_title),
                    "delete all data wipe daten loschen reset passwort backup"
                ) { WipeCard(vm) }
            )
        ),
        SettingsGroup(
            "app", stringResource(R.string.settings_group_app), listOf(
                SettingsEntry(
                    "appearance", stringResource(R.string.set_appearance_title),
                    "appearance theme dark light design dunkel hell system farbe farben color akzent accent stil style aussehen auto schwarz black oled schrift schriftgrosse font text kontrast contrast systemfarben material you"
                ) { AppearanceCard(vm) },
                SettingsEntry(
                    "battery", stringResource(R.string.set_bg_title),
                    "battery background autostart akku hintergrund benachrichtigungen"
                ) {
                    if (!batteryOk) {
                        Card(
                            Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Warn.copy(alpha = 0.14f))
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.set_bg_title), color = Warn, fontWeight = FontWeight.SemiBold)
                                Text(
                                    stringResource(R.string.set_bg_text),
                                    fontSize = 13.sp
                                )
                                Button(
                                    onClick = { requestIgnoreBatteryOptimization(ctx) }, Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = Warn, contentColor = currentColors.onError)
                                ) { Text(stringResource(R.string.set_bg_button)) }
                                TextButton(onClick = { openAppSettings(ctx) }, contentPadding = PaddingValues(0.dp)) {
                                    Text(stringResource(R.string.set_autostart_link), fontSize = 12.sp)
                                }
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.set_bg_ok), color = Green, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { openAppSettings(ctx) }) { Text(stringResource(R.string.set_autostart_settings), fontSize = 12.sp) }
                        }
                    }
                },
                SettingsEntry(
                    "health_connect", stringResource(R.string.set_hc_label),
                    "health connect hc permissions berechtigungen verbinden daten freigabe"
                ) {
                    val hcNote = if (!c.hcAvailable) stringResource(R.string.set_hc_unavailable)
                    else stringResource(R.string.set_hc_note) +
                        (if (c.hc && (!c.hcExercise || !c.hcBody)) stringResource(R.string.set_hc_missing_perm) else "") +
                        (if (c.hc && !c.hcBg) stringResource(R.string.set_hc_no_bg) else "")
                    SourceRow(
                        label = stringResource(R.string.set_hc_label),
                        ok = c.hc,
                        note = hcNote,
                        error = c.error,
                        action = stringResource(if (c.hc) R.string.set_recheck else R.string.set_grant),
                        enabled = c.hcAvailable
                    ) { permLauncher.launch(HealthConnectSource.CORE) }
                    if (c.hc && !c.hcBg) {
                        Spacer(Modifier.height(8.dp))
                        SourceRow(
                            stringResource(R.string.set_hc_bg_label), false, stringResource(R.string.set_hc_bg_note),
                            null, stringResource(R.string.set_allow)
                        ) {
                            permLauncher.launch(HealthConnectSource.BACKGROUND)
                        }
                    }
                },
                SettingsEntry(
                    "app_lock", stringResource(R.string.app_lock_title),
                    "app lock pin biometric passwort muster sperre sicherheit fingerprint biometrie"
                ) { AppLockCard(vm) },
                SettingsEntry(
                    "update", stringResource(R.string.set_update_title),
                    "update aktualisieren version app neu update wlan wifi mobile daten daten sparen internet handy"
                ) { UpdateCard(vm) },
                SettingsEntry(
                    "diagnostics", stringResource(R.string.set_diag_title),
                    "diagnostics diagnose status sync widget prefs backup fehler fallback sicher sicherheit"
                ) { DiagnosticsCard(vm) }
            )
        ),
        SettingsGroup(
            "about", stringResource(R.string.settings_group_about), listOf(
                SettingsEntry(
                    "help", stringResource(R.string.set_about_title),
                    "help about hilfe uber version language sprache onboarding deutsch english english german"
                ) { HelpAboutCard(vm) },
                SettingsEntry(
                    "privacy", stringResource(R.string.set_privacy_title),
                    "privacy datenschutz data"
                ) { PrivacyCard() }
            )
        )
    )

    val qWords = settingSearchWords(query)
    fun SettingsEntry.matches(groupTitle: String): Boolean = settingEntryMatches(query, title, keywords, id, groupTitle)
    var fallbackUsed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        fallbackUsed = withContext(Dispatchers.IO) { tokenFallbackUsed(ctx) }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        OutlinedTextField(
            query, { query = it.take(60) },
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
            singleLine = true,
            placeholder = { Text(stringResource(R.string.settings_search)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, stringResource(R.string.settings_search_clear)) } }
            } else null
        )
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (fallbackUsed) item(key = "fallback_warning") {
                Card(
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Warn.copy(alpha = 0.14f))
                ) {
                    Text(
                        stringResource(R.string.set_diag_prefs_fallback), Modifier.padding(12.dp),
                        color = Warn, fontSize = 12.sp
                    )
                }
            }
            if (qWords.isNotEmpty()) {
                val any = groups.any { g -> g.entries.any { it.matches(g.title) } }
                if (!any) item { Text(stringResource(R.string.settings_search_empty), color = Muted, fontSize = 13.sp) }
                groups.forEach { g ->
                    val matching = g.entries.filter { it.matches(g.title) }
                    if (matching.isNotEmpty()) {
                        item(key = "search_head_${g.key}") { SettingsGroupHeader(g.title, matching.size, true, null) }
                        items(matching, key = { "search_${g.key}_${it.id}" }) { e -> e.content() }
                    }
                }
            } else {
                groups.forEach { g ->
                    val expanded = openGroup == g.key
                    item(key = "head_${g.key}") {
                        SettingsGroupHeader(g.title, g.entries.size, expanded) {
                            openGroup = if (expanded) "" else g.key
                        }
                    }
                    if (expanded) items(g.entries, key = { "${g.key}_${it.id}" }) { e -> e.content() }
                }
            }
        }
    }
}

private fun accentLabel(id: String): Int = when (id) {
    "ocean" -> R.string.color_ocean
    "violet" -> R.string.color_violet
    "rose" -> R.string.color_rose
    "sunset" -> R.string.color_sunset
    "graphite" -> R.string.color_graphite
    "system" -> R.string.color_system
    else -> R.string.color_jade
}

private fun designLabel(id: String): Int = when (id) {
    "modern" -> R.string.design_modern
    "soft" -> R.string.design_soft
    else -> R.string.design_editorial
}

private fun designNote(id: String): Int = when (id) {
    "modern" -> R.string.design_modern_note
    "soft" -> R.string.design_soft_note
    else -> R.string.design_editorial_note
}

/** Appearance preview: shows the current palette, typography, corners and contrast in a small sample card. */
@Composable
private fun AppearancePreview() {
    Surface(
        Modifier.fillMaxWidth(), shape = CardShape, color = Surf,
        border = BorderStroke(1.dp, Line)
    ) {
        Column(
            Modifier.background(CardGradient).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(stringResource(R.string.appearance_preview_title), color = Green, style = MaterialTheme.typography.labelSmall)
            Text(stringResource(R.string.appearance_preview_heading), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.appearance_preview_body), color = Muted, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(Radius.s), color = Green) {
                    Text(
                        stringResource(R.string.appearance_preview_button), color = currentColors.onAccent,
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                Surface(shape = RoundedCornerShape(Radius.s), color = Purple.copy(alpha = 0.18f)) {
                    Text(
                        stringResource(R.string.appearance_preview_chip), color = Purple, fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            LinearProgressIndicator(
                progress = { 0.64f }, modifier = Modifier.fillMaxWidth().height(5.dp),
                color = Green, trackColor = Green.copy(alpha = 0.18f), drawStopIndicator = {}
            )
        }
    }
}

/** Appearance: mode (system/light/dark/auto/black), accent color, design, text size, contrast and a live preview. */
@Composable
private fun AppearanceCard(vm: MainViewModel) {
    val mode by vm.themeMode.collectAsStateWithLifecycle()
    val accent by vm.themeColor.collectAsStateWithLifecycle()
    val design by vm.themeDesign.collectAsStateWithLifecycle()
    val textScale by vm.textScale.collectAsStateWithLifecycle()
    val contrast by vm.textContrast.collectAsStateWithLifecycle()
    val dark = currentColors.dark
    val options = listOf(
        "system" to R.string.set_theme_system,
        "light" to R.string.set_theme_light,
        "dark" to R.string.set_theme_dark,
        "auto" to R.string.set_theme_auto,
        "black" to R.string.set_theme_black
    )
    val accents = if (Build.VERSION.SDK_INT >= 31) AccentIds + SYSTEM_ACCENT else AccentIds
    val systemPreview = dynamicPreviewPalette(dark)
    AppCard(stringResource(R.string.set_appearance_title), Gold) {
        Text(stringResource(R.string.set_appearance_note), color = Muted, fontSize = 12.sp)
        options.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (value, label) ->
                    FilterChip(
                        selected = mode == value,
                        onClick = { vm.saveThemeMode(value) },
                        label = { Text(stringResource(label), maxLines = 2, fontSize = 12.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (mode == "auto") Text(stringResource(R.string.appearance_mode_auto_note), color = Muted, fontSize = 11.sp)
        if (mode == "black") Text(stringResource(R.string.appearance_mode_black_note), color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.appearance_color_label), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(stringResource(R.string.appearance_color_note), color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            accents.chunked(2).forEach { rowIds ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    Modifier.size(16.dp).clip(CircleShape).background(pal.green),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(Modifier.size(6.dp).clip(CircleShape).background(pal.gold))
                                }
                                Text(
                                    stringResource(accentLabel(id)), fontSize = 12.sp, maxLines = 2,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                    if (rowIds.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.appearance_design_label), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(stringResource(R.string.appearance_design_note), color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        stringResource(designLabel(id)), Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 9.dp),
                        textAlign = TextAlign.Center, fontSize = 12.sp, maxLines = 2,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(designNote(design)), color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.appearance_text_label), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(stringResource(R.string.appearance_text_note), color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "normal" to R.string.text_normal, "large" to R.string.text_large, "xlarge" to R.string.text_xlarge
            ).forEach { (value, label) ->
                FilterChip(
                    selected = textScale == value,
                    onClick = { vm.saveTextScale(value) },
                    label = { Text(stringResource(label), maxLines = 1, fontSize = 13.sp) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.appearance_contrast_label), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(stringResource(R.string.appearance_contrast_note), color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("normal" to R.string.contrast_normal, "high" to R.string.contrast_high).forEach { (value, label) ->
                FilterChip(
                    selected = contrast == value,
                    onClick = { vm.saveTextContrast(value) },
                    label = { Text(stringResource(label), maxLines = 1, fontSize = 13.sp) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        AppearancePreview()
    }
}

/** Clear chat history with a confirmation dialog (it also removes chat photos). */
@Composable
private fun ClearChatCard(vm: MainViewModel) {
    var confirm by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { confirm = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.set_clear_chat)) }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.set_clear_chat_confirm_title)) },
            text = { Text(stringResource(R.string.set_clear_chat_confirm_note)) },
            confirmButton = {
                TextButton(onClick = { vm.clearChat(); confirm = false }) {
                    Text(stringResource(R.string.set_clear_chat_yes), color = Warn)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}

/** Concise in-app privacy summary (the full notes are in PRIVACY.md). */
@Composable
private fun PrivacyCard() {
    var open by remember { mutableStateOf(false) }
    AppCard(stringResource(R.string.set_privacy_title), Blue) {
        Text(stringResource(R.string.set_privacy_note), color = Muted, fontSize = 12.sp)
        OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.set_privacy_open))
        }
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.set_privacy_title)) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        R.string.set_privacy_p1, R.string.set_privacy_p2, R.string.set_privacy_p3,
                        R.string.set_privacy_p4, R.string.set_privacy_p5, R.string.set_privacy_p6
                    ).forEach { line -> Text(stringResource(line), fontSize = 13.sp) }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.common_ok)) } }
        )
    }
}

/** Read-only diagnostics: connection states, last sync, AI key presence (never the key), widget/tile, watched folder. */
@Composable
private fun DiagnosticsCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val c by vm.connections.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val tokens = remember { Tokens(ctx) }
    val widgetPlaced = remember(refresh) {
        runCatching {
            AppWidgetManager.getInstance(ctx)
                .getAppWidgetIds(ComponentName(ctx, HealthWidgetReceiver::class.java)).isNotEmpty()
        }.getOrDefault(false)
    }
    val folder = remember(refresh) { tokens.str("watch_folder")?.takeIf { it.isNotBlank() } }
    val folderLast = remember(refresh) { tokens.str("wf_last")?.takeIf { it.isNotBlank() } }
    val syncError = remember(refresh) { tokens.str("err_hc")?.takeIf { it.isNotBlank() } }
    // Listing a SAF backup folder can touch the network/disk provider: never on the main thread.
    var backupInfo by remember(refresh) { mutableStateOf(Triple<Long, String?, Boolean>(0L, null, false)) }
    LaunchedEffect(refresh) {
        backupInfo = withContext(Dispatchers.IO) {
            Triple(
                runCatching { AutoBackup.lastMs(ctx) }.getOrDefault(0L),
                runCatching { AutoBackup.lastError(ctx) }.getOrNull(),
                runCatching { AutoBackup.storedLocalKey(ctx) != null }.getOrDefault(false)
            )
        }
    }
    val backupLast = backupInfo.first
    val backupError = backupInfo.second
    val backupKeyReady = backupInfo.third
    val backupLastText = remember(backupLast) {
        if (backupLast > 0L) runCatching {
            java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                .format(java.util.Date(backupLast))
        }.getOrNull() else null
    }
    val notificationsOn = Build.VERSION.SDK_INT < 33 || runCatching {
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)
    val aiReady = AiConfig.read(ctx).hasKey
    var fallbackPrefs by remember(refresh) { mutableStateOf(false) }
    LaunchedEffect(refresh) {
        fallbackPrefs = withContext(Dispatchers.IO) { tokenFallbackUsed(ctx) }
    }
    val exactOk = remember(refresh) {
        if (Build.VERSION.SDK_INT < 31) true else runCatching {
            (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        }.getOrDefault(false)
    }
    val hcLine = when {
        !c.hcAvailable -> stringResource(R.string.set_diag_hc_unavailable)
        c.hc -> stringResource(R.string.set_diag_hc_connected)
        else -> stringResource(R.string.set_diag_hc_disconnected)
    }

    AppCard(stringResource(R.string.set_diag_title), Muted) {
        Text(hcLine, fontSize = 12.sp)
        Text(stringResource(R.string.set_diag_last_sync, status), fontSize = 12.sp, color = if (status.contains("\u2717")) Warn else Muted)
        if (syncError != null) Text(stringResource(R.string.set_diag_last_sync_error, syncError), fontSize = 12.sp, color = Warn)
        Text(
            if (backupLastText != null) stringResource(R.string.t2_diag_backup_last, backupLastText)
            else stringResource(R.string.t2_diag_backup_never),
            fontSize = 12.sp, color = Muted
        )
        Text(
            stringResource(if (backupKeyReady) R.string.t2_diag_backup_key else R.string.t2_diag_backup_key_none),
            fontSize = 12.sp, color = Muted
        )
        if (backupError != null) {
            Text(stringResource(R.string.t2_diag_backup_error, backupError.take(160)), fontSize = 12.sp, color = Warn)
        }
        Text(stringResource(if (aiReady) R.string.set_diag_ai_yes else R.string.set_diag_ai_no), fontSize = 12.sp)
        Text(stringResource(if (widgetPlaced) R.string.set_diag_widget_placed else R.string.set_diag_widget_not_placed), fontSize = 12.sp)
        Text(stringResource(R.string.set_diag_tile), fontSize = 12.sp)
        Text(stringResource(if (notificationsOn) R.string.set_diag_notifications_on else R.string.set_diag_notifications_off), fontSize = 12.sp)
        Text(stringResource(if (folder != null) R.string.set_diag_folder_set else R.string.set_diag_folder_not_set), fontSize = 12.sp)
        if (folder != null && folderLast != null) Text(stringResource(R.string.set_diag_folder_last, folderLast), fontSize = 11.sp, color = Muted)
        Text(stringResource(R.string.set_diag_db, AppDb.VERSION), fontSize = 12.sp)
        Text(
            stringResource(if (fallbackPrefs) R.string.set_diag_prefs_fallback else R.string.set_diag_prefs_encrypted),
            fontSize = 12.sp, color = if (fallbackPrefs) Warn else Muted
        )
        Text(
            stringResource(if (exactOk) R.string.set_diag_exact_ok else R.string.set_diag_exact_off),
            fontSize = 12.sp, color = if (exactOk) Muted else Warn
        )
        if (!exactOk && Build.VERSION.SDK_INT >= 31) {
            TextButton(
                onClick = {
                    runCatching {
                        ctx.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))
                        )
                    }
                }, contentPadding = PaddingValues(0.dp)
            ) { Text(stringResource(R.string.set_diag_exact_fix), fontSize = 12.sp) }
        }
        // Support copy: the same technical status lines as plain text (no personal entries).
        val diagLines = listOf(
            hcLine,
            stringResource(R.string.set_diag_last_sync, status),
            syncError?.let { stringResource(R.string.set_diag_last_sync_error, it) }.orEmpty(),
            if (backupLastText != null) stringResource(R.string.t2_diag_backup_last, backupLastText) else stringResource(R.string.t2_diag_backup_never),
            stringResource(if (backupKeyReady) R.string.t2_diag_backup_key else R.string.t2_diag_backup_key_none),
            backupError?.let { stringResource(R.string.t2_diag_backup_error, it.take(160)) }.orEmpty(),
            stringResource(if (aiReady) R.string.set_diag_ai_yes else R.string.set_diag_ai_no),
            stringResource(if (widgetPlaced) R.string.set_diag_widget_placed else R.string.set_diag_widget_not_placed),
            stringResource(R.string.set_diag_tile),
            stringResource(if (notificationsOn) R.string.set_diag_notifications_on else R.string.set_diag_notifications_off),
            stringResource(if (folder != null) R.string.set_diag_folder_set else R.string.set_diag_folder_not_set),
            if (folder != null && folderLast != null) stringResource(R.string.set_diag_folder_last, folderLast) else "",
            stringResource(R.string.set_diag_db, AppDb.VERSION),
            stringResource(if (fallbackPrefs) R.string.set_diag_prefs_fallback else R.string.set_diag_prefs_encrypted),
            stringResource(if (exactOk) R.string.set_diag_exact_ok else R.string.set_diag_exact_off)
        )
        OutlinedButton(
            onClick = {
                val text = DiagnosticsReport.build(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, diagLines)
                val clip = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                val copied = runCatching {
                    if (clip == null) false else {
                        clip.setPrimaryClip(android.content.ClipData.newPlainText("HealthCoach diagnostics", text)); true
                    }
                }.getOrDefault(false)
                android.widget.Toast.makeText(
                    ctx, ctx.getString(if (copied) R.string.fs_diag_copied else R.string.fs_diag_copy), android.widget.Toast.LENGTH_SHORT
                ).show()
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.fs_diag_copy), fontSize = 12.sp) }
        Text(stringResource(R.string.fs_diag_copy_note), color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun SourceRow(
    label: String, ok: Boolean, note: String, error: String?, action: String,
    enabled: Boolean = true, onClick: () -> Unit
) {
    val hasError = !error.isNullOrBlank()
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Surf)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, fontWeight = FontWeight.SemiBold)
                when {
                    hasError -> Text(stringResource(R.string.set_error, error.orEmpty()), color = Warn, fontSize = 12.sp)
                    ok -> Text(stringResource(R.string.set_connected, note), color = Green, fontSize = 12.sp)
                    else -> Text(stringResource(R.string.set_not_connected, note), color = Warn, fontSize = 12.sp)
                }
            }
            Button(onClick = onClick, enabled = enabled) { Text(action) }
        }
    }
}
