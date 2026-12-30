package com.example.healthcoach.ui

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.AppLanguage
import com.example.healthcoach.BuildConfig
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.data.AiConfig

/** The Activity behind a (possibly wrapped) Compose context, to recreate it after a language change. */
private tailrec fun Context.findHostActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

/** The manifest blocks cleartext traffic, so only https:// URLs can work in this app. */
private fun invalidAiBase(raw: String): Boolean {
    val t = raw.trim()
    if (t.isEmpty()) return false
    return t.startsWith("http://", ignoreCase = true) || !AiConfig.isValidBaseUrl(t)
}

private data class AiPreset(val label: Int, val base: String, val model: String, val imageModel: String)

/** Settings card: AI key, base URL and model entered in the app (stored encrypted, never in backups). */
@Composable
fun AiSettingsCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val ai by vm.aiSettings.collectAsStateWithLifecycle()
    val testing by vm.aiTesting.collectAsStateWithLifecycle()
    val result by vm.aiTestResult.collectAsStateWithLifecycle()
    // Never saved into the instance-state Bundle (it can be written to disk): the key is only kept in memory.
    var key by remember { mutableStateOf("") }
    val defaultBase = remember { AiConfig.normalizeBaseUrl("") }
    var base by rememberSaveable(ai) { mutableStateOf(if (ai.isCustom) ai.baseUrl.takeIf { it != defaultBase } ?: "" else "") }
    var model by rememberSaveable(ai) { mutableStateOf(if (ai.isCustom) ai.model.takeIf { it != BuildConfig.AI_MODEL } ?: "" else "") }
    var imageModel by rememberSaveable(ai) { mutableStateOf(ai.imageModel) }
    val defaultImageModel = remember(base, defaultBase) { AiConfig.defaultImageModel(AiConfig.normalizeBaseUrl(base)) }
    var saved by rememberSaveable { mutableStateOf(false) }
    var showKey by rememberSaveable { mutableStateOf(false) }
    var badUrl by rememberSaveable { mutableStateOf(false) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    val okPrefix = stringResource(R.string.ai_test_ok).substringBefore("%")
    // Quick presets: base URL, text model and image model. Blank values mean "use the build defaults".
    val presets = listOf(
        AiPreset(R.string.set_ai_preset_gemini, "", "", ""),
        AiPreset(R.string.set_ai_preset_openai, "https://api.openai.com/v1", "gpt-4o-mini", "gpt-image-1"),
        AiPreset(R.string.set_ai_preset_openrouter, "https://openrouter.ai/api/v1", "google/gemini-2.5-flash", "google/gemini-2.5-flash-image"),
        AiPreset(R.string.set_ai_preset_groq, "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", "")
    )

    AppCard(stringResource(R.string.set_ai_title), Purple) {
        Text(stringResource(R.string.set_ai_note), color = Muted, fontSize = 12.sp)
        OutlinedButton(onClick = {
            runCatching {
                ctx.startActivity(
                    android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://aistudio.google.com/app/apikey"))
                )
            }
        }) { Text(stringResource(R.string.ai_get_key), fontSize = 12.sp) }
        Text(
            stringResource(if (ai.isCustom) R.string.set_ai_custom else R.string.set_ai_build),
            color = if (ai.isCustom) Blue else Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
        )
        Text(stringResource(R.string.set_ai_presets), color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presets.forEach { preset ->
                FilterChip(
                    selected = base.trim() == preset.base && model.trim() == preset.model,
                    onClick = {
                        base = preset.base; model = preset.model; imageModel = preset.imageModel
                        saved = false; badUrl = false
                    },
                    label = { Text(stringResource(preset.label), fontSize = 11.sp) }
                )
            }
        }
        OutlinedTextField(
            key, { key = it; saved = false }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.set_ai_key)) },
            placeholder = { Text(stringResource(if (ai.hasKey) R.string.set_ai_key_set else R.string.set_ai_key_missing)) },
            visualTransformation = if (showKey) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(
                        if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        stringResource(if (showKey) R.string.set_ai_hide_key else R.string.set_ai_show_key)
                    )
                }
            }
        )
        OutlinedTextField(
            base, { base = it; saved = false; badUrl = false }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.set_ai_base)) },
            placeholder = { Text(defaultBase) },
            isError = badUrl
        )
        if (badUrl) Text(stringResource(R.string.set_ai_bad_url), color = Warn, fontSize = 11.sp)
        if (base.trim().startsWith("http://", ignoreCase = true)) {
            Text(stringResource(R.string.set_ai_cleartext_hint), color = Warn, fontSize = 11.sp)
        }
        OutlinedTextField(
            model, { model = it; saved = false }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.set_ai_model)) },
            placeholder = { Text(BuildConfig.AI_MODEL) }
        )
        OutlinedTextField(
            imageModel, { imageModel = it; saved = false }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.set_ai_image_model)) },
            placeholder = { Text(defaultImageModel) },
            supportingText = { Text(stringResource(R.string.set_ai_image_model_note), fontSize = 11.sp) }
        )
        Text(stringResource(R.string.set_ai_test_draft_hint), color = Muted, fontSize = 11.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (invalidAiBase(base)) {
                        badUrl = true
                    } else {
                        vm.saveAiSettings(key, base, model, imageModel)
                        key = ""; saved = true; badUrl = false
                    }
                },
                Modifier.weight(1f)
            ) { Text(stringResource(R.string.set_ai_save), fontSize = 12.sp) }
            OutlinedButton(
                onClick = {
                    if (invalidAiBase(base)) badUrl = true
                    else { badUrl = false; vm.testAi(key, base, model) }
                },
                modifier = Modifier.weight(1f), enabled = !testing
            ) {
                Text(stringResource(if (testing) R.string.set_ai_testing else R.string.set_ai_test), fontSize = 12.sp)
            }
        }
        if (saved) Text(stringResource(R.string.set_ai_saved), color = Green, fontSize = 12.sp)
        result?.let {
            Text(it, color = if (it.startsWith(okPrefix)) Green else Warn, fontSize = 12.sp)
        }
        TextButton(onClick = { confirmReset = true }, contentPadding = PaddingValues(0.dp)) {
            Text(stringResource(R.string.set_ai_reset), fontSize = 12.sp)
        }
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text(stringResource(R.string.set_ai_reset_confirm_title)) },
        text = { Text(stringResource(R.string.set_ai_reset_confirm_text)) },
        confirmButton = {
            TextButton(onClick = {
                vm.resetAiSettings(); key = ""; base = ""; model = ""; imageModel = ""; saved = false; badUrl = false; confirmReset = false
            }) { Text(stringResource(R.string.set_ai_reset), color = Warn) }
        },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.common_cancel)) } }
    )
}

/** Help/FAQ, version, privacy note and "show introduction again". */
@Composable
fun HelpAboutCard(vm: MainViewModel) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    fun toggle(key: String) { open = if (open == key) null else key }
    val help = listOf(
        Triple("food", R.string.set_help_food_title, R.string.set_help_food_text),
        Triple("ai", R.string.set_help_ai_title, R.string.set_help_ai_text),
        Triple("backup", R.string.set_help_backup_title, R.string.set_help_backup_text),
        Triple("health", R.string.set_help_health_title, R.string.set_help_health_text),
        Triple("privacy", R.string.set_help_privacy_title, R.string.set_help_privacy_text)
    )
    AppCard(stringResource(R.string.set_about_title), Blue) {
        Text(
            stringResource(R.string.set_about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
            fontWeight = FontWeight.SemiBold, fontSize = 14.sp
        )
        help.forEach { (key, title, text) ->
            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                TextButton(onClick = { toggle(key) }, contentPadding = PaddingValues(0.dp)) {
                    Text((if (open == key) "▾ " else "▸ ") + stringResource(title), fontSize = 14.sp)
                }
                if (open == key) Text(stringResource(text), color = Muted, fontSize = 12.sp)
            }
        }
        OutlinedButton(onClick = {
            vm.resetOnboarding()
            android.widget.Toast.makeText(ctx, ctx.getString(R.string.set_about_done), android.widget.Toast.LENGTH_SHORT).show()
        }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.set_about_replay)) }
        // In-app language switch for every Android version (English/German), stored in Tokens 'app_lang'.
        val language = AppLanguage.current(ctx)
        var selectedLanguage by remember(language) { mutableStateOf(language) }
        Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.lang_title), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(stringResource(R.string.lang_note), color = Muted, fontSize = 11.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "system" to R.string.lang_system,
                    "de" to R.string.lang_de,
                    "en" to R.string.lang_en
                ).forEach { (code, label) ->
                    FilterChip(
                        selected = selectedLanguage == code,
                        onClick = {
                            if (selectedLanguage != code) {
                                AppLanguage.save(ctx, code)
                                selectedLanguage = code
                                ctx.findHostActivity()?.recreate()
                            }
                        },
                        label = { Text(stringResource(label), fontSize = 12.sp) }
                    )
                }
            }
        }
        // Android 13+: optional shortcut to the system per-app language screen (used when the choice is "System").
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            TextButton(onClick = {
                runCatching {
                    ctx.startActivity(
                        android.content.Intent("android.settings.APP_LOCALE_SETTINGS", android.net.Uri.parse("package:${ctx.packageName}"))
                    )
                }.onFailure { openAppSettings(ctx) }
            }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.set_app_language), fontSize = 12.sp) }
            Text(stringResource(R.string.set_app_language_note), color = Muted, fontSize = 11.sp)
        }
        Text(stringResource(R.string.set_about_licenses), color = Muted, fontSize = 10.sp)
    }
}
