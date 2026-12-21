package com.example.healthcoach.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.BuildConfig
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R

/** Settings card: AI key, base URL and model entered in the app (stored encrypted, never in backups). */
@Composable
fun AiSettingsCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val ai by vm.aiSettings.collectAsStateWithLifecycle()
    val testing by vm.aiTesting.collectAsStateWithLifecycle()
    val result by vm.aiTestResult.collectAsStateWithLifecycle()
    var key by remember { mutableStateOf("") }
    var base by remember(ai) { mutableStateOf(if (ai.isCustom) ai.baseUrl.takeIf { it != BuildConfig.AI_BASE_URL } ?: "" else "") }
    var model by remember(ai) { mutableStateOf(if (ai.isCustom) ai.model.takeIf { it != BuildConfig.AI_MODEL } ?: "" else "") }
    var saved by remember { mutableStateOf(false) }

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
        OutlinedTextField(
            key, { key = it; saved = false }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.set_ai_key)) },
            placeholder = { Text(stringResource(if (ai.hasKey) R.string.set_ai_key_set else R.string.set_ai_key_missing)) },
            visualTransformation = PasswordVisualTransformation()
        )
        OutlinedTextField(
            base, { base = it; saved = false }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.set_ai_base)) },
            placeholder = { Text(BuildConfig.AI_BASE_URL) }
        )
        OutlinedTextField(
            model, { model = it; saved = false }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.set_ai_model)) },
            placeholder = { Text(BuildConfig.AI_MODEL) }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    // Keep the saved key when the field is empty; base/model only override when different from build.
                    vm.saveAiSettings(key, base.takeIf { it.trim() != BuildConfig.AI_BASE_URL } ?: "", model.takeIf { it.trim() != BuildConfig.AI_MODEL } ?: "")
                    key = ""; saved = true
                },
                Modifier.weight(1f)
            ) { Text(stringResource(R.string.set_ai_save), fontSize = 12.sp) }
            OutlinedButton(onClick = { vm.testAi() }, modifier = Modifier.weight(1f), enabled = !testing) {
                Text(stringResource(if (testing) R.string.set_ai_testing else R.string.set_ai_test), fontSize = 12.sp)
            }
        }
        if (saved) Text(stringResource(R.string.set_ai_saved), color = Green, fontSize = 12.sp)
        result?.let {
            Text(it, color = if (it.startsWith(ctx.getString(R.string.ai_test_ok).substringBefore("%"))) Green else Warn, fontSize = 12.sp)
        }
        TextButton(onClick = { vm.resetAiSettings(); key = ""; base = ""; model = ""; saved = false }, contentPadding = PaddingValues(0.dp)) {
            Text(stringResource(R.string.set_ai_reset), fontSize = 12.sp)
        }
    }
}

/** Help/FAQ, version, privacy note and "show introduction again". */
@Composable
fun HelpAboutCard(vm: MainViewModel) {
    var open by remember { mutableStateOf<String?>(null) }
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
        Text(stringResource(R.string.set_about_licenses), color = Muted, fontSize = 10.sp)
    }
}
