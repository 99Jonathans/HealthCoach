package com.example.healthcoach.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.MainViewModel
import java.time.LocalDate

/** Settings card: JSON backup, restore (merge) and CSV export of the food log. */
@Composable
fun BackupCard(vm: MainViewModel) {
    var confirm by remember { mutableStateOf<Uri?>(null) }
    val stamp = remember { LocalDate.now().toString() }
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
    AppCard("BACKUP & RESTORE", Green) {
        Text(
            "Save all your data (food, water, workouts, body, health history, reports, chats, routines, favorites, targets and settings) " +
                "to a file you control, or move it to a new phone.",
            color = Muted, fontSize = 12.sp
        )
        Button(onClick = { export.launch("healthcoach-backup-$stamp.json") }, Modifier.fillMaxWidth()) { Text("Backup now (JSON)") }
        OutlinedButton(onClick = { csv.launch("healthcoach-food-$stamp.csv") }, Modifier.fillMaxWidth()) { Text("Export food log (CSV)") }
        OutlinedButton(onClick = { wcsv.launch("healthcoach-workouts-$stamp.csv") }, Modifier.fillMaxWidth()) { Text("Export workouts (CSV)") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { recipeOut.launch("healthcoach-recipes-$stamp.json") }, Modifier.weight(1f)) { Text("Export recipes", fontSize = 12.sp) }
            OutlinedButton(
                onClick = { recipeIn.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                Modifier.weight(1f)
            ) { Text("Import recipes", fontSize = 12.sp) }
        }
        OutlinedButton(
            onClick = { restore.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            Modifier.fillMaxWidth()
        ) { Text("Restore from backup\u2026") }
    }
    confirm?.let { uri ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Restore backup?") },
            text = { Text("Entries from the file are merged into your data; entries with the same id are overwritten, nothing else is deleted.") },
            confirmButton = { TextButton(onClick = { vm.restoreBackup(uri); confirm = null }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } }
        )
    }
}
