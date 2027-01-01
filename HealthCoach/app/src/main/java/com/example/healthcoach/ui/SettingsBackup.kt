package com.example.healthcoach.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.RestorePreviewState
import com.example.healthcoach.clearRestorePreview
import com.example.healthcoach.previewRestore
import com.example.healthcoach.safetySnapshots
import com.example.healthcoach.clearBackupFolder
import com.example.healthcoach.exportBackup
import com.example.healthcoach.exportFoodCsv
import com.example.healthcoach.exportRecipes
import com.example.healthcoach.exportWorkoutsCsv
import com.example.healthcoach.importRecipes
import com.example.healthcoach.localAutoBackups
import com.example.healthcoach.restoreBackup
import com.example.healthcoach.runAutoBackupNow
import com.example.healthcoach.saveAutoBackup
import com.example.healthcoach.saveAutoBackupKeep
import com.example.healthcoach.saveBackupPassword
import com.example.healthcoach.setBackupFolder
import com.example.healthcoach.submitRestorePassword
import com.example.healthcoach.wipeAllData
import com.example.healthcoach.data.AutoBackup
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Settings card: backup folder (e.g. Google Drive / folder on the phone), optional backup password,
 * manual backup (.hcb archive with photos), daily auto backup, restore (merge or replace, encrypted files
 * ask for the password), stale-backup hint and CSV/recipe export.
 */
@Composable
fun BackupCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val stamp = remember { LocalDate.now().toString() }
    val auto by vm.autoBackup.collectAsStateWithLifecycle()
    val folder by vm.backupFolder.collectAsStateWithLifecycle()
    val pwSet by vm.backupPasswordSet.collectAsStateWithLifecycle()
    val lastMs by vm.lastBackupMs.collectAsStateWithLifecycle()
    val keepCount by vm.autoBackupKeep.collectAsStateWithLifecycle()
    val epoch by vm.dataEpoch.collectAsStateWithLifecycle()
    val previewState by vm.restorePreview.collectAsStateWithLifecycle()
    var pwInput by rememberSaveable { mutableStateOf("") }
    var restorePw by rememberSaveable { mutableStateOf("") }
    var showPwDialog by remember { mutableStateOf(false) }
    var pwWrong by remember { mutableStateOf(false) }
    // New password waiting for the "old backups keep the old password" confirmation; "" = remove password.
    var pendingPw by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(previewState) {
        val p = previewState
        if (p is RestorePreviewState.NeedsPassword) {
            pwWrong = p.wrong
            restorePw = ""
            showPwDialog = true
        } else if (p !is RestorePreviewState.NeedsPassword) {
            showPwDialog = false
        }
    }
    val folderLabel = folder?.takeIf { it.isNotBlank() }?.let { AutoBackup.folderName(ctx) ?: it }
    val stale = lastMs == 0L || System.currentTimeMillis() - lastMs > 7L * 86_400_000L

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.exportBackup(uri)
    }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setBackupFolder(uri)
    }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.exportFoodCsv(uri)
    }
    val wcsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.exportWorkoutsCsv(uri)
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { vm.clearRestorePreview(); vm.previewRestore(uri) }
    }
    val recipeOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportRecipes(uri)
    }
    val recipeIn = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importRecipes(uri)
    }
    AppCard(stringResource(R.string.set_backup_title), Green) {
        Text(stringResource(R.string.set_backup_note), color = Muted, fontSize = 12.sp)

        // ---- folder that survives a phone change (SAF folder / cloud drive) ----
        Text(stringResource(R.string.set_backup_folder_title), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Text(
            folderLabel?.let { stringResource(R.string.set_backup_folder_current, it) }
                ?: stringResource(R.string.set_backup_folder_none),
            color = if (folderLabel != null) Green else Muted, fontSize = 12.sp
        )
        OutlinedButton(onClick = { tree.launch(null) }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.set_backup_folder_choose))
        }
        if (folderLabel != null) {
            TextButton(onClick = { vm.clearBackupFolder() }) { Text(stringResource(R.string.set_backup_folder_remove)) }
        }
        Text(stringResource(R.string.set_backup_folder_note), color = Muted, fontSize = 11.sp)
        if (folderLabel != null && !pwSet) {
            Text(stringResource(R.string.backup2_cloud_no_pw_warning), color = Orange, fontSize = 11.sp)
        }

        HorizontalDivider()

        // ---- optional backup password ----
        Text(stringResource(R.string.set_backup_pw_title), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Text(
            stringResource(if (pwSet) R.string.set_backup_pw_set else R.string.set_backup_pw_none),
            color = if (pwSet) Green else Muted, fontSize = 12.sp
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                pwInput, { pwInput = it.take(80) }, Modifier.weight(1f), singleLine = true,
                label = { Text(stringResource(R.string.set_backup_pw_label), maxLines = 1) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
            )
            TextButton(
                onClick = {
                    if (pwSet) { pendingPw = pwInput; pwInput = "" } else { vm.saveBackupPassword(pwInput); pwInput = "" }
                },
                enabled = pwInput.isNotBlank()
            ) {
                Text(stringResource(R.string.common_save))
            }
        }
        if (pwSet) TextButton(onClick = { pendingPw = "" }) { Text(stringResource(R.string.set_backup_pw_remove)) }
        if (pwSet) Text(stringResource(R.string.backup2_pw_existing_note), color = Orange, fontSize = 11.sp)
        Text(stringResource(R.string.set_backup_pw_note), color = Muted, fontSize = 11.sp)

        HorizontalDivider()

        // ---- manual backup / restore ----
        Button(onClick = { export.launch("healthcoach-backup-$stamp.hcb") }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.set_backup_now_zip))
        }
        OutlinedButton(
            onClick = {
                restore.launch(
                    arrayOf(
                        "application/zip", "application/x-zip-compressed", "application/x-zip",
                        "application/json", "application/octet-stream", "text/plain"
                    )
                )
            },
            Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.set_restore_from)) }

        HorizontalDivider()

        // ---- daily automatic backup ----
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.set_auto_backup), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(stringResource(R.string.set_auto_backup_note_folder), color = Muted, fontSize = 11.sp)
            }
            Switch(auto, { vm.saveAutoBackup(it) })
        }
        Text(
            if (lastMs > 0L) stringResource(
                R.string.set_auto_backup_last, formatLocalDateTime(lastMs)
            ) else stringResource(R.string.set_auto_backup_never),
            color = Muted, fontSize = 11.sp
        )
        if (stale) Text(stringResource(R.string.set_backup_stale), color = Orange, fontSize = 11.sp)
        OutlinedButton(onClick = { vm.runAutoBackupNow() }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.set_auto_backup_now))
        }
        Text(stringResource(R.string.set_auto_backup_keep_title, keepCount), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(3, 7, 14, 30).forEach { n ->
                FilterChip(selected = keepCount == n, onClick = { vm.saveAutoBackupKeep(n) }, label = { Text(n.toString()) })
            }
        }
        Text(stringResource(R.string.set_auto_backup_keep_note), color = Muted, fontSize = 11.sp)
        // Restore directly from one of the automatic backups stored on this phone (listing runs off the main thread).
        var localAuto by remember(lastMs, keepCount, epoch) { mutableStateOf(emptyList<File>()) }
        LaunchedEffect(lastMs, keepCount, epoch) {
            localAuto = withContext(Dispatchers.IO) { vm.localAutoBackups() }
        }
        if (localAuto.isNotEmpty()) {
            Text(stringResource(R.string.set_auto_backup_list_title), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            localAuto.forEach { file ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(file.name, Modifier.weight(1f), color = Muted, fontSize = 11.sp, maxLines = 1)
                    TextButton(onClick = {
                        vm.clearRestorePreview(); vm.previewRestore(Uri.fromFile(file))
                    }) { Text(stringResource(R.string.set_auto_backup_restore)) }
                }
            }
        }
        // Protected copies written before earlier restores (listing runs off the main thread).
        var safety by remember(lastMs, epoch, previewState) { mutableStateOf(emptyList<File>()) }
        LaunchedEffect(lastMs, epoch, previewState) {
            safety = withContext(Dispatchers.IO) { vm.safetySnapshots() }
        }
        if (safety.isNotEmpty()) {
            Text(stringResource(R.string.x_restore_safety_title), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(stringResource(R.string.x_restore_safety_note), color = Muted, fontSize = 11.sp)
            safety.forEach { file ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(file.name, Modifier.weight(1f), color = Muted, fontSize = 11.sp, maxLines = 1)
                    TextButton(onClick = {
                        vm.clearRestorePreview(); vm.previewRestore(Uri.fromFile(file))
                    }) { Text(stringResource(R.string.x_restore_safety_restore)) }
                }
            }
        }

        HorizontalDivider()

        // ---- CSV / recipe export ----
        OutlinedButton(onClick = { csv.launch("healthcoach-food-$stamp.csv") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.set_export_food)) }
        OutlinedButton(onClick = { wcsv.launch("healthcoach-workouts-$stamp.csv") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.set_export_workouts)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { recipeOut.launch("healthcoach-recipes-$stamp.json") }, Modifier.weight(1f)) { Text(stringResource(R.string.set_export_recipes), fontSize = 12.sp) }
            OutlinedButton(
                onClick = { recipeIn.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                Modifier.weight(1f)
            ) { Text(stringResource(R.string.set_import_recipes), fontSize = 12.sp) }
        }
    }
    when (val p = previewState) {
        is RestorePreviewState.Ready -> {
            val pv = p.preview
            val whenText = if (pv.exportedAt > 0L) formatLocalDateTime(pv.exportedAt) else "?"
            // Merge keeps the current settings unless the user opts in explicitly.
            var mergeSettings by remember(p.uri) { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = { vm.clearRestorePreview() },
                title = { Text(stringResource(R.string.x_restore_preview_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.x_restore_preview_note), fontWeight = FontWeight.SemiBold)
                        Text(
                            if (pv.schema != null) stringResource(R.string.x_restore_preview_meta, pv.schema, whenText)
                            else stringResource(R.string.x_restore_preview_meta_unknown, whenText),
                            color = Muted, fontSize = 12.sp
                        )
                        if (pv.isEncrypted) Text(stringResource(R.string.x_restore_preview_encrypted), color = Green, fontSize = 12.sp)
                        if (pv.isArchive) Text(stringResource(R.string.x_restore_preview_archive), color = Green, fontSize = 12.sp)
                        Text(stringResource(R.string.x_restore_preview_food, pv.food))
                        Text(stringResource(R.string.x_restore_preview_workouts, pv.workouts))
                        Text(stringResource(R.string.x_restore_preview_water, pv.water))
                        Text(stringResource(R.string.x_restore_preview_body, pv.body))
                        Text(stringResource(R.string.x_restore_preview_plan, pv.mealPlan))
                        Text(stringResource(R.string.x_restore_preview_shopping, pv.shopping))
                        Text(stringResource(R.string.x_restore_preview_chats, pv.chats))
                        if (pv.photos > 0) Text(stringResource(R.string.x_restore_preview_photos, pv.photos))
                        Spacer(Modifier.height(4.dp))
                        if (pv.changedSettings.isNotEmpty()) {
                            Text(stringResource(R.string.imp2_changed_title), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            pv.changedSettings.take(4).forEach { ch ->
                                Text(
                                    stringResource(
                                        R.string.imp2_change_line, settingLabel(ch.key),
                                        ch.current.ifBlank { "\u2014" }, ch.backup.ifBlank { "\u2014" }
                                    ),
                                    fontSize = 11.5.sp
                                )
                            }
                            if (pv.changedSettings.size > 4) {
                                Text(stringResource(R.string.imp2_changed_more, pv.changedSettings.size - 4), color = Muted, fontSize = 11.5.sp)
                            }
                        } else {
                            Text(stringResource(R.string.imp2_changed_none), color = Muted, fontSize = 11.5.sp)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.x_restore_preview_safety_note), color = Muted, fontSize = 12.sp)
                        Text(stringResource(R.string.x_restore_preview_replace_warn), color = Warn, fontSize = 12.sp)
                        Text(stringResource(R.string.backup2_merge_note), color = Muted, fontSize = 12.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = mergeSettings, onCheckedChange = { mergeSettings = it })
                            Text(stringResource(R.string.backup2_merge_settings), fontSize = 12.sp)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { vm.restoreBackup(p.uri, replace = true) }) {
                        Text(stringResource(R.string.x_restore_preview_replace), color = Warn)
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { vm.clearRestorePreview() }) { Text(stringResource(R.string.common_cancel)) }
                        TextButton(onClick = { vm.restoreBackup(p.uri, replace = false, includeSettings = mergeSettings) }) {
                            Text(stringResource(R.string.x_restore_preview_merge))
                        }
                    }
                }
            )
        }
        is RestorePreviewState.Loading -> AlertDialog(
            onDismissRequest = { vm.clearRestorePreview() },
            title = { Text(stringResource(R.string.x_restore_preview_title)) },
            text = { Text(stringResource(R.string.x_restore_loading)) },
            confirmButton = { TextButton(onClick = { vm.clearRestorePreview() }) { Text(stringResource(R.string.x_restore_cancel)) } }
        )
        is RestorePreviewState.Error -> {
            // A failed restore leaves the data untouched and the pre-restore safety copy on the phone.
            var snapName by remember(p.message, p.uri) { mutableStateOf<String?>(null) }
            LaunchedEffect(p.message, p.uri) {
                snapName = withContext(Dispatchers.IO) {
                    runCatching { vm.safetySnapshots().firstOrNull()?.name }.getOrNull()
                }
            }
            AlertDialog(
                onDismissRequest = { vm.clearRestorePreview() },
                title = { Text(stringResource(R.string.x_restore_preview_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.x_restore_failed, p.message))
                        val snap = snapName
                        if (snap != null) {
                            Text(stringResource(R.string.backup2_restore_error_snapshot, snap), color = Muted, fontSize = 12.sp)
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { vm.clearRestorePreview() }) { Text(stringResource(R.string.x_restore_cancel)) } }
            )
        }
        else -> Unit
    }
    pendingPw?.let { newPw ->
        AlertDialog(
            onDismissRequest = { pendingPw = null },
            title = { Text(stringResource(R.string.backup2_pw_change_title)) },
            text = { Text(stringResource(R.string.backup2_pw_change_warning)) },
            confirmButton = {
                TextButton(onClick = { vm.saveBackupPassword(newPw); pendingPw = null }) {
                    Text(stringResource(R.string.common_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPw = null }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }
    if (showPwDialog) {
        AlertDialog(
            onDismissRequest = {
                showPwDialog = false; restorePw = ""; pwWrong = false; vm.clearRestorePreview()
            },
            title = { Text(stringResource(R.string.set_backup_pw_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.x_restore_pw_prompt), fontSize = 13.sp)
                    if (pwWrong) Text(stringResource(R.string.x_restore_pw_wrong), color = Warn, fontSize = 12.sp)
                    OutlinedTextField(
                        restorePw, { restorePw = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.set_backup_pw_label), maxLines = 1) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val p = restorePw
                        showPwDialog = false; restorePw = ""
                        vm.submitRestorePassword(p)
                    },
                    enabled = restorePw.isNotBlank()
                ) { Text(stringResource(R.string.common_ok)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPwDialog = false; restorePw = ""; pwWrong = false; vm.clearRestorePreview()
                }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

/** Human readable label for a settings key shown in the restore preview. */
@Composable
private fun settingLabel(key: String): String = when {
    key == "profile" -> stringResource(R.string.imp2_set_profile)
    key == "t_kcal" -> stringResource(R.string.imp2_set_kcal)
    key == "t_protein" -> stringResource(R.string.imp2_set_protein)
    key == "t_carbs" -> stringResource(R.string.imp2_set_carbs)
    key == "t_fat" -> stringResource(R.string.imp2_set_fat)
    key == "t_fiber" -> stringResource(R.string.imp2_set_fiber)
    key == "t_sugar" -> stringResource(R.string.imp2_set_sugar)
    key == "t_sodium" -> stringResource(R.string.imp2_set_sodium)
    key == "water_goal" -> stringResource(R.string.imp2_set_water)
    key == "step_goal" -> stringResource(R.string.imp2_set_steps)
    key == "sleep_goal" -> stringResource(R.string.imp2_set_sleep)
    key == "workout_goal" -> stringResource(R.string.imp2_set_workouts)
    key == "fast_goal" -> stringResource(R.string.imp2_set_fast)
    key == "weight_goal" -> stringResource(R.string.imp2_set_weight)
    key == "height_cm" -> stringResource(R.string.imp2_set_height)
    key == "birth_year" -> stringResource(R.string.imp2_set_birth)
    key == "activity_level" -> stringResource(R.string.imp2_set_activity)
    key == "energy_goal" -> stringResource(R.string.imp2_set_energy)
    key == "autopilot" -> stringResource(R.string.fs_setting_autopilot)
    key == "web_lookup" -> stringResource(R.string.fs_setting_web_lookup)
    key == "liftoff_auto" -> stringResource(R.string.fs_setting_liftoff_auto)
    key == "sleep_times" -> stringResource(R.string.fs_setting_sleep_times)
    key == "food_shortcuts" -> stringResource(R.string.fs_setting_shortcuts)
    key == "recipes_json" -> stringResource(R.string.fs_setting_recipes)
    key == "training_flags" -> stringResource(R.string.fs_setting_flags)
    key == "min_day_actions" -> stringResource(R.string.fs_setting_min_day)
    key == "wellbeing_log" -> stringResource(R.string.fs_setting_wellbeing)
    key == "exercise_goals" -> stringResource(R.string.fs_setting_goals)
    key == "routine_order" || key == "routine_schedule" -> stringResource(R.string.fs_setting_routines)
    key == "adapt_until" -> stringResource(R.string.fs_setting_adapt)
    key == "data_check_hidden" -> stringResource(R.string.fs_setting_data_check)
    key.startsWith("plate_") -> stringResource(R.string.fs_setting_plates)
    key.startsWith("weekly_focus") -> stringResource(R.string.fs_setting_focus)
    key.contains("quiet") -> stringResource(R.string.imp2_set_quiet)
    key.startsWith("rem_") -> stringResource(R.string.imp2_set_reminders)
    key.startsWith("auto_backup") -> stringResource(R.string.imp2_set_backup)
    key.startsWith("style_") || key.startsWith("coach_") -> stringResource(R.string.imp2_set_coach)
    key.startsWith("diet_") -> stringResource(R.string.imp2_set_diet)
    else -> key.replace('_', ' ')
}

/** Destructive action: delete all local data and settings after a confirmation dialog. */
@Composable
fun WipeCard(vm: MainViewModel) {
    var confirm by remember { mutableStateOf(false) }
    AppCard(stringResource(R.string.set_wipe_title), Warn) {
        Text(stringResource(R.string.set_wipe_note_full), color = Muted, fontSize = 12.sp)
        OutlinedButton(onClick = { confirm = true }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.set_wipe_button), color = Warn)
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.set_wipe_confirm)) },
            text = { Text(stringResource(R.string.set_wipe_confirm_note_full)) },
            confirmButton = {
                TextButton(onClick = { vm.wipeAllData(); confirm = false }) {
                    Text(stringResource(R.string.set_wipe_yes), color = Warn)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}
