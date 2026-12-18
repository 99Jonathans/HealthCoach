package com.example.healthcoach.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.healthcoach.R

/** Bottom-sheet form used instead of AlertDialog for entry forms (portion, food, targets, weight). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(
    title: String, onDismiss: () -> Unit, confirmLabel: String = "", confirmEnabled: Boolean = true,
    onConfirm: () -> Unit, content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = Surf,
        shape = RoundedCornerShape(topStart = Radius.xl, topEnd = Radius.xl)
    ) {
        Column(
            Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2)
            content()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                OutlinedButton(onClick = onDismiss, Modifier.weight(1f)) { Text(stringResource(R.string.common_cancel)) }
                Button(onClick = { onConfirm(); onDismiss() }, Modifier.weight(1f), enabled = confirmEnabled) {
                    Text(confirmLabel.ifBlank { stringResource(R.string.common_save) })
                }
            }
        }
    }
}
