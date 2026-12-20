package com.example.healthcoach.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.data.AutoBackup
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.LocalDate

/** Settings card: JSON backup, daily auto backup, restore (merge or replace) and CSV export. */
@Composable
fun BackupCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    var confirm by remember { mutableStateOf<Uri?>(null) }
    val stamp = remember { LocalDate.now().toString() }
    val auto by vm.autoBackup.collectAsStateWithLifecycle()
    var last by remember { mutableStateOf(AutoBackup.latest(ctx)?.lastModified()) }
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(refresh) {
        if (refresh > 0) { delay(1500); last = AutoBackup.latest(ctx)?.lastModified() }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportBackup(uri)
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
        Text(
            stringResource(R.string.set_backup_note),
            color = Muted, fontSize = 12.sp
        )
        Button(onClick = { export.launch("healthcoach-backup-$stamp.json") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.set_backup_now)) }
        OutlinedButton(
            onClick = { restore.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.set_restore_from)) }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.set_auto_backup), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(stringResource(R.string.set_auto_backup_note), color = Muted, fontSize = 11.sp)
            }
            Switch(auto, { vm.saveAutoBackup(it) })
        }
        Text(
            last?.let {
                stringResource(
                    R.string.set_auto_backup_last,
                    DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(it))
                )
            } ?: stringResource(R.string.set_auto_backup_never),
            color = Muted, fontSize = 11.sp
        )
        OutlinedButton(
            onClick = { vm.runAutoBackupNow(); refresh++ },
            Modifier.fillMaxWidth(), enabled = auto
        ) { Text(stringResource(R.string.set_auto_backup_now)) }
        HorizontalDivider()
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
}

/** Destructive action: delete all local data and settings after a confirmation dialog. */
@Composable
fun WipeCard(vm: MainViewModel) {
    var confirm by remember { mutableStateOf(false) }
    AppCard(stringResource(R.string.set_wipe_title), Warn) {
        Text(stringResource(R.string.set_wipe_note), color = Muted, fontSize = 12.sp)
        OutlinedButton(onClick = { confirm = true }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.set_wipe_button), color = Warn)
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.set_wipe_confirm)) },
            text = { Text(stringResource(R.string.set_wipe_confirm_note)) },
            confirmButton = {
                TextButton(onClick = { vm.wipeAllData(); confirm = false }) {
                    Text(stringResource(R.string.set_wipe_yes), color = Warn)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}
