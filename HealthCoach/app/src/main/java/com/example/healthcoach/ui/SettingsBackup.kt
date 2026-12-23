package com.example.healthcoach.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import com.example.healthcoach.cancelRestorePassword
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
    var confirm by remember { mutableStateOf<Uri?>(null) }
    val stamp = remember { LocalDate.now().toString() }
    val auto by vm.autoBackup.collectAsStateWithLifecycle()
    val folder by vm.backupFolder.collectAsStateWithLifecycle()
    val pwSet by vm.backupPasswordSet.collectAsStateWithLifecycle()
    val lastMs by vm.lastBackupMs.collectAsStateWithLifecycle()
    val keepCount by vm.autoBackupKeep.collectAsStateWithLifecycle()
    val needsPw by vm.restoreNeedsPassword.collectAsStateWithLifecycle()
    var pwInput by remember { mutableStateOf("") }
    var restorePw by remember { mutableStateOf("") }
    var showPwDialog by remember { mutableStateOf(false) }
    var pwSubmitted by remember { mutableStateOf(false) }
    var pwWrong by remember { mutableStateOf(false) }
    LaunchedEffect(needsPw) {
        if (needsPw) {
            if (pwSubmitted) pwWrong = true
            restorePw = ""
            showPwDialog = true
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
        if (uri != null) confirm = uri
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
            TextButton(onClick = { vm.saveBackupPassword(pwInput); pwInput = "" }, enabled = pwInput.isNotBlank()) {
                Text(stringResource(R.string.common_save))
            }
        }
        if (pwSet) TextButton(onClick = { vm.saveBackupPassword("") }) { Text(stringResource(R.string.set_backup_pw_remove)) }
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
                R.string.set_auto_backup_last,
                DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(lastMs))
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
        // Restore directly from one of the automatic backups stored on this phone.
        val localAuto = remember(lastMs, keepCount) { vm.localAutoBackups() }
        if (localAuto.isNotEmpty()) {
            Text(stringResource(R.string.set_auto_backup_list_title), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            localAuto.forEach { file ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(file.name, Modifier.weight(1f), color = Muted, fontSize = 11.sp, maxLines = 1)
                    TextButton(onClick = { confirm = Uri.fromFile(file) }) { Text(stringResource(R.string.set_auto_backup_restore)) }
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
    confirm?.let { uri ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.set_restore_title)) },
            text = { Text(stringResource(R.string.set_restore_choice_note)) },
            confirmButton = {
                TextButton(onClick = { vm.restoreBackup(uri, replace = true); confirm = null }) {
                    Text(stringResource(R.string.set_restore_replace), color = Warn)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.common_cancel)) }
                    TextButton(onClick = { vm.restoreBackup(uri, replace = false); confirm = null }) {
                        Text(stringResource(R.string.set_restore_merge))
                    }
                }
            }
        )
    }
    if (showPwDialog) {
        AlertDialog(
            onDismissRequest = {
                showPwDialog = false; restorePw = ""; pwSubmitted = false; pwWrong = false; vm.cancelRestorePassword()
            },
            title = { Text(stringResource(R.string.set_backup_pw_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.set_backup_pw_dialog_note), fontSize = 13.sp)
                    if (pwWrong) Text(stringResource(R.string.set_backup_pw_dialog_wrong), color = Warn, fontSize = 12.sp)
                    OutlinedTextField(
                        restorePw, { restorePw = it.take(80); pwWrong = false }, Modifier.fillMaxWidth(), singleLine = true,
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
                        // Keep the dialog state until the VM answers: a wrong password re-opens it with a hint.
                        showPwDialog = false; restorePw = ""; pwSubmitted = true
                        vm.submitRestorePassword(p)
                    },
                    enabled = restorePw.isNotBlank()
                ) { Text(stringResource(R.string.common_ok)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPwDialog = false; restorePw = ""; pwSubmitted = false; pwWrong = false; vm.cancelRestorePassword()
                }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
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
