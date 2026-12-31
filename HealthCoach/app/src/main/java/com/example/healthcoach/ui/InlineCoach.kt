package com.example.healthcoach.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.ChatDrafts
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.deleteMessage
import com.example.healthcoach.regenerate
import com.example.healthcoach.retry
import com.example.healthcoach.runQuickCommand
import com.example.healthcoach.send
import com.example.healthcoach.setCoachContext
import com.example.healthcoach.stopReply
import com.example.healthcoach.undoAiMessage
import com.example.healthcoach.ai.Attachments
import com.example.healthcoach.data.ActionRecord
import com.example.healthcoach.data.Chat
import com.example.healthcoach.data.FileUtil
import com.example.healthcoach.data.splitImagePaths
import com.example.healthcoach.data.forTrainingDay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private const val INLINE_WARN = "\u26A0\uFE0F"

private fun iconFor(context: String): ImageVector = when (context) {
    "nutrition" -> Icons.Filled.Restaurant
    "training" -> Icons.Filled.FitnessCenter
    "health" -> Icons.Filled.Bedtime
    else -> Icons.Filled.AutoAwesome
}

private fun titleFor(context: String): Int = when (context) {
    "nutrition" -> R.string.chat_persona_nutrition_title
    "training" -> R.string.chat_persona_training_title
    "health" -> R.string.chat_persona_health_title
    else -> R.string.chat_persona_general_title
}

private fun hintFor(context: String): Int = when (context) {
    "nutrition" -> R.string.inline_coach_hint_nutrition
    "training" -> R.string.inline_coach_hint_training
    "health" -> R.string.inline_coach_hint_health
    else -> R.string.inline_coach_hint_general
}

private fun placeholderFor(context: String): Int = when (context) {
    "nutrition" -> R.string.chat_placeholder_food
    "training" -> R.string.chat_placeholder_training
    "health" -> R.string.chat_placeholder_health
    else -> R.string.chat_placeholder_general
}

private fun suggestionsFor(context: String): List<Int> = when (context) {
    "nutrition" -> listOf(R.string.chat_suggest_nutrition_1, R.string.chat_suggest_nutrition_2)
    "training" -> listOf(R.string.chat_suggest_training_1, R.string.chat_suggest_training_2)
    "health" -> listOf(R.string.chat_suggest_health_1, R.string.chat_suggest_health_2)
    else -> listOf(R.string.chat_suggest_general_1, R.string.chat_suggest_general_2)
}

/**
 * The AI assistant right inside its tab (Today = general coach, Nutrition = dietitian, Training = trainer,
 * Health = sleep coach). Shows the latest answer, expands into the conversation, and sends text, photos or files.
 * [dateOverride] lets the Nutrition tab log to the day it is currently showing.
 */
@Composable
fun InlineCoach(
    vm: MainViewModel, context: String, accent: Color, onOpenFull: () -> Unit, dateOverride: String? = null,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val ctxId by vm.coachContext.collectAsStateWithLifecycle()
    val allMsgs by vm.chat.collectAsStateWithLifecycle()
    val thinking by vm.thinking.collectAsStateWithLifecycle()
    val streaming by vm.streaming.collectAsStateWithLifecycle()
    val aiActions by vm.aiActions.collectAsStateWithLifecycle()
    val msgs = if (ctxId == context) allMsgs else emptyList()
    val busy = thinking && ctxId == context
    val baseTargets by vm.targets.collectAsStateWithLifecycle()
    val allWorkouts by vm.allWorkouts.collectAsStateWithLifecycle()
    val nutritionFood by vm.dayFood.collectAsStateWithLifecycle()
    val nutritionWater by vm.water.collectAsStateWithLifecycle()
    val waterGoal by vm.waterGoal.collectAsStateWithLifecycle()

    var input by remember(context) { mutableStateOf(ChatDrafts.get(context)) }
    var image by remember { mutableStateOf<Uri?>(null) }
    var file by remember { mutableStateOf<PickedFile?>(null) }
    var expanded by rememberSaveable(context) { mutableStateOf(false) }
    var attachMenu by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val last = msgs.lastOrNull()
    val lastId = last?.id
    val lastUndoable = aiActions.lastOrNull { it.undoable }
    // Retry works for a failed answer and for the last user message that never got an answer.
    val canRetry = last != null && !busy &&
        ((last.role == "assistant" && last.content.startsWith(INLINE_WARN)) || last.role == "user")

    fun activate() { if (vm.coachContext.value != context) vm.setCoachContext(context) }
    fun send(text: String) {
        if (text.isBlank() && image == null && file == null) return
        activate()
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val sentImage = image
        val sentFile = file
        // Clear the draft only after the message was stored; an unreadable attachment keeps it.
        fun clearDraft() {
            if (input == text) { input = ""; ChatDrafts.set(context, "") }
            if (image == sentImage) image = null
            if (file == sentFile) file = null
            expanded = true
        }
        val quickDay = dateOverride?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        if (sentImage == null && sentFile == null && vm.runQuickCommand(text, quickDay, null)) {
            clearDraft()
        } else {
            vm.send(text, null, sentImage, sentFile?.uri, dateOverride, onAccepted = { clearDraft() })
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { image = uri; file = null }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = FileUtil.displayName(ctx, uri)
            val mime = ctx.contentResolver.getType(uri)
            val isImage = FileUtil.isImageMime(mime) || name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
            if (isImage) { image = uri; file = null } else { file = PickedFile(uri, name); image = null }
        }
    }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == Activity.RESULT_OK && !text.isNullOrBlank()) {
            input = if (input.isBlank()) text else input.trimEnd() + " " + text
        }
    }
    fun startVoice() {
        try {
            voice.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toLanguageTag())
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, ctx.getString(R.string.chat_voice_prompt))
            )
        } catch (e: ActivityNotFoundException) {
            vm.say(ctx.getString(R.string.chat_voice_unavailable))
        }
    }

    LaunchedEffect(busy) { if (busy) expanded = true }
    LaunchedEffect(msgs.size, busy, expanded) {
        // Follow new text only when the user is already near the end of the inline conversation.
        val nearEnd = scroll.value >= scroll.maxValue - 160
        if (expanded && (nearEnd || busy)) runCatching { scroll.animateScrollTo(scroll.maxValue) }
    }

    AppCard(
        title = stringResource(titleFor(context)), accent = accent, enterIndex = 0, modifier = modifier,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (msgs.isNotEmpty() && !busy) {
                    TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(stringResource(if (expanded) R.string.inline_hide_chat else R.string.inline_show_chat, msgs.size), fontSize = 11.sp)
                    }
                }
                IconButton(onClick = { activate(); onOpenFull() }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.inline_open_full), tint = accent, modifier = Modifier.size(18.dp))
                }
            }
        }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(30.dp).then(Modifier),
                contentAlignment = Alignment.Center
            ) {
                Surface(shape = RoundedCornerShape(10.dp), color = accent.copy(alpha = 0.14f)) {
                    Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                        Icon(iconFor(context), null, tint = accent, modifier = Modifier.size(17.dp))
                    }
                }
            }
            Text(
                if (last == null) stringResource(hintFor(context))
                else if (last.role == "assistant" && !last.content.startsWith(INLINE_WARN)) stringResource(R.string.inline_latest_answer)
                else stringResource(R.string.inline_your_message),
                color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f)
            )
        }

        if (context == "nutrition") {
            val dateLabel = dateOverride?.let { iso ->
                runCatching {
                    val d = LocalDate.parse(iso)
                    if (d == LocalDate.now().minusDays(1)) ctx.getString(R.string.nut_yesterday) else d.format(DateTimeFormatter.ofPattern("dd.MM."))
                }.getOrNull()
            }
            val eatenFood = nutritionFood.filter { !it.planned }
            // Same targets as the Nutrition tab and the AI prompt: training days add a protein bonus for the viewed day.
            val gapDay = dateOverride?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
            val gapTargets = baseTargets.forTrainingDay(allWorkouts.any { it.date == gapDay.toString() })
            // NutritionGapCard (NutritionGap.kt) takes whole numbers until it is migrated to Double.
            NutritionGapCard(
                kcal = eatenFood.sumOf { it.kcal }.roundToInt(), protein = eatenFood.sumOf { it.protein }.roundToInt(),
                carbs = eatenFood.sumOf { it.carbs }.roundToInt(), fat = eatenFood.sumOf { it.fat }.roundToInt(),
                fiber = eatenFood.sumOf { it.fiber }.roundToInt(), sodium = eatenFood.sumOf { it.sodium }.roundToInt(),
                targets = gapTargets,
                water = nutritionWater, waterGoal = waterGoal, dateLabel = dateLabel
            )
        }

        if (last == null && !busy) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                suggestionsFor(context).forEach { s ->
                    AssistChip(onClick = { send(ctx.getString(s)) }, label = { Text(ctx.getString(s), fontSize = 12.sp, maxLines = 1) })
                }
            }
        }

        if (expanded && msgs.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                msgs.takeLast(10).forEach { m ->
                    val error = m.role == "assistant" && m.content.startsWith(INLINE_WARN)
                    val retry = if (m.id == lastId && !busy && ((m.role == "assistant" && error) || m.role == "user")) ({ vm.retry(null, dateOverride) }) else null
                    val receipts = if (m.role == "assistant") aiActions.filter { it.messageId == m.id && it.undoable } else emptyList()
                    Bubble(
                        m, busy = busy, onRetry = retry, onEdit = null,
                        onDelete = { vm.deleteMessage(m) },
                        onCopy = {
                            val copy = if (m.role == "assistant") m.content.removePrefix(INLINE_WARN).trimStart() else m.content
                            clipboard.setText(AnnotatedString(copy)); vm.say(ctx.getString(R.string.chat_copied))
                        },
                        onRegenerate = if (m.role == "assistant" && m.id == lastId && !error && !busy) ({ vm.regenerate(m, null, dateOverride) }) else null,
                        receipts = receipts,
                        onUndoReceipts = if (receipts.isNotEmpty() && receipts.lastOrNull() == lastUndoable) ({ vm.undoAiMessage(m.id) }) else null
                    )
                }
                if (busy) {
                    val s = streaming
                    if (s.isNullOrBlank()) Thinking() else StreamBubble(s)
                }
            }
        } else if (last != null) {
            Column(
                Modifier.fillMaxWidth().clickable { expanded = true },
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val isAnswer = last.role == "assistant" && !last.content.startsWith(INLINE_WARN)
                if (!isAnswer || last.imagePath != null) {
                    // The newest message is the user's: preview the last answer instead when there is one.
                    val answer = msgs.lastOrNull { it.role == "assistant" } ?: last
                    InlinePreview(answer, vm)
                } else InlinePreview(last, vm)
                if (busy) {
                    val s = streaming
                    if (s.isNullOrBlank()) Thinking() else StreamBubble(s)
                }
                if (canRetry) {
                    FilledTonalButton(onClick = { vm.retry(null, dateOverride) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                        Text(stringResource(R.string.common_retry), fontSize = 13.sp)
                    }
                }
            }
        } else if (busy) {
            val s = streaming
            if (s.isNullOrBlank()) Thinking() else StreamBubble(s)
        }

        if (image != null || file != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (image != null) {
                    UriThumb(image!!)
                    TextButton(onClick = { image = null }) {
                        Icon(Icons.Filled.Close, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(stringResource(R.string.chat_remove_photo), fontSize = 12.sp)
                    }
                } else file?.let { f ->
                    Surface(shape = RoundedCornerShape(12.dp), color = Surf2, border = BorderStroke(1.dp, Line)) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Description, null, tint = Blue, modifier = Modifier.size(18.dp))
                            Text(f.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                        }
                    }
                    TextButton(onClick = { file = null }) {
                        Icon(Icons.Filled.Close, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(stringResource(R.string.chat_remove_file), fontSize = 12.sp)
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Box {
                IconButton(onClick = { attachMenu = true }, enabled = !busy, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.AttachFile, stringResource(R.string.chat_attach), tint = Muted, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(attachMenu, { attachMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_choose_gallery)) },
                        leadingIcon = { Icon(Icons.Filled.AttachFile, null) },
                        onClick = { attachMenu = false; gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_choose_file)) },
                        leadingIcon = { Icon(Icons.Filled.Description, null) },
                        onClick = { attachMenu = false; filePicker.launch(arrayOf("*/*")) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_voice_input)) },
                        leadingIcon = { Icon(Icons.Filled.Mic, null) },
                        onClick = { attachMenu = false; startVoice() }
                    )
                }
            }
            OutlinedTextField(
                value = input, onValueChange = { input = it; ChatDrafts.set(context, it) }, modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(placeholderFor(context)), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                maxLines = 4, shape = RoundedCornerShape(22.dp),
                textStyle = MaterialTheme.typography.bodyMedium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent.copy(alpha = 0.7f), unfocusedBorderColor = Line,
                    focusedContainerColor = Surf, unfocusedContainerColor = Surf
                ),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
            )
            if (busy) {
                IconButton(
                    onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.stopReply() },
                    modifier = Modifier.size(48.dp)
                ) { Icon(Icons.Filled.Stop, stringResource(R.string.chat_stop), tint = Warn, modifier = Modifier.size(20.dp)) }
            } else {
                IconButton(
                    onClick = { send(input) },
                    enabled = input.isNotBlank() || image != null || file != null,
                    modifier = Modifier.size(48.dp)
                ) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.chat_send), tint = if (input.isNotBlank() || image != null || file != null) accent else Muted, modifier = Modifier.size(21.dp)) }
            }
        }
    }
}

@Composable
private fun InlinePreview(m: Chat, vm: MainViewModel) {
    val error = m.role == "assistant" && m.content.startsWith(INLINE_WARN)
    val name = Attachments.name(m.content)
    val text = when {
        m.role == "assistant" -> if (error) m.content.removePrefix(INLINE_WARN).trim() else Attachments.caption(m.content)
        else -> Attachments.caption(m.content).ifBlank { name ?: m.content }
    }
    // A message can carry several attachments: show every photo and document (not only a single joined path).
    val paths = remember(m.imagePath) { splitImagePaths(m.imagePath) }
    val docNames = Attachments.names(m.content)
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            var docIndex = 0
            paths.forEach { p ->
                if (FileUtil.isImagePath(p)) ImageThumb(p)
                else {
                    FileChip(docNames.getOrNull(docIndex) ?: p.substringAfterLast('/').ifBlank { stringResource(R.string.chat_document) })
                    docIndex++
                }
            }
            if (error) Text(text, color = Warn, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            else if (text.isNotBlank()) Text(formatMarkdown(text), fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}
