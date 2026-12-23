package com.example.healthcoach.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.confirmPendingActions
import com.example.healthcoach.dismissPendingActions

/** Confirmation dialog for AI actions that delete or stop existing data (nothing is applied before this). */
@Composable
fun PendingAiActionsDialog(vm: MainViewModel) {
    val items by vm.pendingActions.collectAsStateWithLifecycle()
    val list = items ?: return
    if (list.isEmpty()) return
    AlertDialog(
        onDismissRequest = { vm.dismissPendingActions() },
        title = { Text(stringResource(R.string.actions_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.actions_dialog_note), color = Muted, fontSize = 12.sp)
                list.forEach { action ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Warning, null, tint = Warn, modifier = Modifier.size(18.dp))
                        Text(action.summary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.confirmPendingActions() }) { Text(stringResource(R.string.actions_confirm), color = Warn) }
        },
        dismissButton = {
            TextButton(onClick = { vm.dismissPendingActions() }) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}
