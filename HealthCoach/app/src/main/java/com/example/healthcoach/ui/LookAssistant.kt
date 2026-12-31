package com.example.healthcoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.clearLookAiChat
import com.example.healthcoach.data.LookAiMessage
import com.example.healthcoach.sendLookAiMessage

/** In-tab Look assistant: answers questions and applies explicit profile/data changes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LookAssistantSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val messages by vm.lookAiChat.collectAsStateWithLifecycle()
    val busy by vm.lookBusy.collectAsStateWithLifecycle()
    val sendPhotos by vm.lookAiSendPhotos.collectAsStateWithLifecycle()
    val analyses by vm.lookAnalyses.collectAsStateWithLifecycle()
    val progressPhotos by vm.progressPhotos.collectAsStateWithLifecycle()
    val hasChatPhotos = remember(analyses, progressPhotos) {
        analyses.any { it.frontPath.isNotBlank() && java.io.File(it.frontPath).isFile } ||
            progressPhotos.any { java.io.File(it.path).isFile }
    }
    var input by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val working = busy == "assistant"
    val scroll = rememberScrollState()

    fun sendInput() {
        val text = input.trim()
        if (text.isEmpty() || busy != null) return
        vm.sendLookAiMessage(text)
        input = ""
    }

    LaunchedEffect(messages.size, working) {
        if (messages.isNotEmpty()) {
            withFrameNanos { }
            runCatching { scroll.animateScrollTo(Int.MAX_VALUE) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = Surf,
        shape = RoundedCornerShape(topStart = Radius.xl, topEnd = Radius.xl)
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 16.dp)
                .navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AutoAwesome, null, tint = Purple, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.look_assistant_title), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { confirmClear = true }, enabled = messages.isNotEmpty() && busy == null,
                    modifier = Modifier.testTag("look_ai_clear")
                ) { Icon(Icons.Filled.Delete, stringResource(R.string.look_assistant_clear)) }
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.look_dismiss)) }
            }
            Text(stringResource(R.string.look_assistant_hint), color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
            Surface(shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.6f)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.look_assistant_send_photos), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            stringResource(
                                if (hasChatPhotos) R.string.look_assistant_send_photos_note
                                else R.string.look_assistant_send_photos_none
                            ),
                            color = Muted, fontSize = 11.sp, lineHeight = 15.sp
                        )
                    }
                    Switch(
                        checked = sendPhotos, onCheckedChange = { vm.lookAiSendPhotos.value = it },
                        enabled = busy == null, modifier = Modifier.testTag("look_ai_send_photos")
                    )
                }
            }
            if (messages.isEmpty()) {
                Surface(shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.6f)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.look_assistant_empty_title), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            stringResource(R.string.look_assistant_examples), color = Muted, fontSize = 12.sp, lineHeight = 17.sp
                        )
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    messages.forEach { msg -> AssistantBubble(msg) }
                }
            }
            if (working) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = Purple)
                    Text(stringResource(R.string.look_assistant_thinking), color = Muted, fontSize = 12.sp)
                }
            }
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it.take(600) },
                    modifier = Modifier.weight(1f).testTag("look_ai_input"),
                    placeholder = { Text(stringResource(R.string.look_assistant_placeholder), fontSize = 12.5.sp) },
                    maxLines = 4
                )
                IconButton(
                    onClick = { sendInput() }, enabled = input.isNotBlank() && busy == null,
                    modifier = Modifier.testTag("look_ai_send")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.look_assistant_send))
                }
            }
            Text(
                stringResource(
                    if (sendPhotos) R.string.look_assistant_privacy_photos else R.string.look_assistant_privacy
                ),
                color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp
            )
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.look_assistant_clear_title)) },
            text = { Text(stringResource(R.string.look_assistant_clear_text)) },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; vm.clearLookAiChat() }) {
                    Text(stringResource(R.string.common_delete), color = Warn)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}

@Composable
private fun AssistantBubble(msg: LookAiMessage) {
    val isUser = msg.role == "user"
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = when {
                msg.error -> Warn.copy(alpha = 0.14f)
                isUser -> Green.copy(alpha = 0.16f)
                else -> Surf2.copy(alpha = 0.75f)
            },
            border = BorderStroke(
                1.dp,
                when {
                    msg.error -> Warn.copy(alpha = 0.35f)
                    isUser -> Green.copy(alpha = 0.30f)
                    else -> Line.copy(alpha = 0.6f)
                }
            ),
            modifier = Modifier.widthIn(max = 330.dp)
        ) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (msg.text.isNotBlank()) {
                    Text(
                        msg.text, fontSize = 13.sp, lineHeight = 18.sp,
                        color = if (msg.error) Warn else TextPrimary
                    )
                }
                msg.changes.forEach { change ->
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Top) {
                        Icon(
                            Icons.Filled.Check, null, tint = Green,
                            modifier = Modifier.padding(top = 1.dp).size(14.dp)
                        )
                        Text(
                            change, fontSize = 11.5.sp, lineHeight = 16.sp, color = Green,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}
