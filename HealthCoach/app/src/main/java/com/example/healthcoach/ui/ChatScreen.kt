package com.example.healthcoach.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.data.Chat
import com.example.healthcoach.data.ImageUtil
import com.example.healthcoach.data.MEALS
import com.example.healthcoach.data.mealLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private class Persona(val id: String, val chip: String, val title: String, val intro: String, val suggestions: List<String>)

@Composable
private fun personas(): List<Persona> = listOf(
    Persona(
        "general",
        stringResource(R.string.chat_persona_general_chip),
        stringResource(R.string.chat_persona_general_title),
        stringResource(R.string.chat_persona_general_intro),
        listOf(
            stringResource(R.string.chat_suggest_general_1),
            stringResource(R.string.chat_suggest_general_2),
            stringResource(R.string.chat_suggest_general_3)
        )
    ),
    Persona(
        "nutrition",
        stringResource(R.string.chat_persona_nutrition_chip),
        stringResource(R.string.chat_persona_nutrition_title),
        stringResource(R.string.chat_persona_nutrition_intro),
        listOf(
            stringResource(R.string.chat_suggest_nutrition_1),
            stringResource(R.string.chat_suggest_nutrition_2),
            stringResource(R.string.chat_suggest_nutrition_3)
        )
    ),
    Persona(
        "training",
        stringResource(R.string.chat_persona_training_chip),
        stringResource(R.string.chat_persona_training_title),
        stringResource(R.string.chat_persona_training_intro),
        listOf(
            stringResource(R.string.chat_suggest_training_1),
            stringResource(R.string.chat_suggest_training_2),
            stringResource(R.string.chat_suggest_training_3)
        )
    ),
    Persona(
        "health",
        stringResource(R.string.chat_persona_health_chip),
        stringResource(R.string.chat_persona_health_title),
        stringResource(R.string.chat_persona_health_intro),
        listOf(
            stringResource(R.string.chat_suggest_health_1),
            stringResource(R.string.chat_suggest_health_2),
            stringResource(R.string.chat_suggest_health_3)
        )
    )
)

private const val WARN_PREFIX = "\u26A0\uFE0F"
private const val NEW_CHAT_SENTINEL = "New chat"

@Composable
fun ChatScreen(vm: MainViewModel) {
    val msgs by vm.chat.collectAsStateWithLifecycle()
    val thinking by vm.thinking.collectAsStateWithLifecycle()
    val streaming by vm.streaming.collectAsStateWithLifecycle()
    val ctxId by vm.coachContext.collectAsStateWithLifecycle()
    val threads by vm.threads.collectAsStateWithLifecycle()
    val active by vm.activeThread.collectAsStateWithLifecycle()
    val styles by vm.chatStyles.collectAsStateWithLifecycle()
    val allPersonas = personas()
    val persona = allPersonas.first { it.id == ctxId }
    val style = styles[ctxId] ?: "short"
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current

    var input by remember { mutableStateOf("") }
    var image by remember { mutableStateOf<Uri?>(null) }
    var meal by remember(ctxId) { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Chat?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var attachMenu by remember { mutableStateOf(false) }
    var threadMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var threadQuery by remember { mutableStateOf("") }
    val state = rememberLazyListState()
    val lastId = msgs.lastOrNull()?.id
    val rawTitle = threads.firstOrNull { it.id == active }?.title ?: NEW_CHAT_SENTINEL
    val activeTitle = if (rawTitle == NEW_CHAT_SENTINEL) stringResource(R.string.chat_new_title) else rawTitle

    // ---- voice input: Android speech recognition fills the text field ----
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
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, ctx.getString(R.string.chat_voice_prompt))
            )
        } catch (e: ActivityNotFoundException) {
            vm.say(ctx.getString(R.string.chat_voice_unavailable))
        }
    }

    // ---- photo: gallery or camera ----
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) image = it }
    var camUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) image = camUri }
    fun startCamera() {
        val dir = File(ctx.cacheDir, "photos").apply { mkdirs() }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", File.createTempFile("chat_", ".jpg", dir))
        camUri = uri
        takePicture.launch(uri)
    }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else vm.say(ctx.getString(R.string.chat_camera_permission))
    }
    fun camera() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else camPerm.launch(Manifest.permission.CAMERA)
    }

    LaunchedEffect(msgs.size, thinking, ctxId, active) {
        val n = state.layoutInfo.totalItemsCount
        if (n > 0) state.animateScrollToItem(n - 1)
    }
    LaunchedEffect(streaming) {
        val n = state.layoutInfo.totalItemsCount
        if (streaming != null && n > 0) state.scrollToItem(n - 1)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            ScreenHeader(persona.title, stringResource(R.string.chat_subtitle))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                allPersonas.forEach { p ->
                    FilterChip(
                        selected = ctxId == p.id,
                        onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); vm.setCoachContext(p.id) },
                        label = { Text(p.chip) }
                    )
                }
            }
            // thread picker + new chat + rename/delete
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    TextButton(onClick = { threadMenu = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text(activeTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Icon(Icons.Filled.ArrowDropDown, null)
                    }
                    DropdownMenu(threadMenu, { threadMenu = false }) {
                        if (threads.size > 4) {
                            OutlinedTextField(
                                threadQuery, { threadQuery = it.take(40) }, Modifier.padding(horizontal = 12.dp).width(220.dp),
                                singleLine = true, label = { Text(stringResource(R.string.chat_search_chats)) }
                            )
                        }
                        val q = threadQuery.trim().lowercase()
                        threads.filter { q.isEmpty() || it.title.lowercase().contains(q) }.forEach { t ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (t.title == NEW_CHAT_SENTINEL) stringResource(R.string.chat_new_title) else t.title,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                },
                                onClick = { threadMenu = false; vm.selectThread(t.id) },
                                leadingIcon = if (t.id == active) ({ Icon(Icons.Filled.Check, null) }) else null
                            )
                        }
                    }
                }
                IconButton(onClick = { vm.newChat() }, enabled = !thinking) { Icon(Icons.Filled.Add, stringResource(R.string.chat_new_chat)) }
                Box {
                    IconButton(onClick = { moreMenu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.chat_options)) }
                    DropdownMenu(moreMenu, { moreMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.chat_rename)) }, onClick = { moreMenu = false; renaming = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.chat_delete)) }, onClick = { moreMenu = false; deleting = true })
                    }
                }
            }
            // answer style per persona
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.chat_answers), color = Muted, fontSize = 12.sp)
                FilterChip(selected = style == "short", onClick = { vm.setStyle(ctxId, "short") }, label = { Text(stringResource(R.string.chat_short)) })
                FilterChip(selected = style == "detailed", onClick = { vm.setStyle(ctxId, "detailed") }, label = { Text(stringResource(R.string.chat_detailed)) })
            }
        }

        LazyColumn(
            Modifier.weight(1f), state = state, contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (msgs.isEmpty() && !thinking) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(persona.intro, color = Muted, fontSize = 14.sp)
                    persona.suggestions.forEach { s ->
                        SuggestionChip(onClick = { vm.send(s, meal) }, label = { Text(s, fontSize = 13.sp) })
                    }
                }
            }
            items(msgs, key = { it.id }) { m ->
                val canRetry = m.id == lastId && m.role == "assistant" && m.content.startsWith(WARN_PREFIX) && !thinking
                Bubble(
                    m, busy = thinking,
                    onRetry = if (canRetry) ({ vm.retry(meal) }) else null,
                    onEdit = { editing = m },
                    onDelete = { vm.deleteMessage(m) },
                    onCopy = { clipboard.setText(AnnotatedString(m.content)); vm.say(ctx.getString(R.string.chat_copied)) },
                    onRegenerate = { vm.regenerate(m) }
                )
            }
            if (thinking) item {
                val s = streaming
                if (s.isNullOrBlank()) Thinking() else StreamBubble(s)
            }
        }

        if (ctxId == "nutrition") {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.chat_log_to), color = Muted, fontSize = 12.sp)
                FilterChip(selected = meal == null, onClick = { meal = null }, label = { Text(stringResource(R.string.chat_auto)) })
                MEALS.forEach { m -> FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(mealLabel(ctx, m)) }) }
            }
        }
        image?.let { uri ->
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UriThumb(uri)
                TextButton(onClick = { image = null }) {
                    Icon(Icons.Filled.Close, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.chat_remove_photo))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
            Box {
                IconButton(onClick = { attachMenu = true }, enabled = !thinking) { Icon(Icons.Filled.AttachFile, stringResource(R.string.chat_attach_photo), tint = Muted) }
                DropdownMenu(attachMenu, { attachMenu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.chat_take_photo)) }, onClick = { attachMenu = false; camera() })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_choose_gallery)) },
                        onClick = {
                            attachMenu = false
                            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    )
                }
            }
            IconButton(onClick = { startVoice() }, enabled = !thinking) { Icon(Icons.Filled.Mic, stringResource(R.string.chat_voice_input), tint = Muted) }
            OutlinedTextField(
                value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        when (ctxId) {
                            "nutrition" -> stringResource(R.string.chat_placeholder_food)
                            "training" -> stringResource(R.string.chat_placeholder_training)
                            "health" -> stringResource(R.string.chat_placeholder_health)
                            else -> stringResource(R.string.chat_placeholder_general)
                        }
                    )
                },
                maxLines = 6, shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences) // Enter = new line
            )
            if (thinking) {
                TextButton(
                    onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.stopReply() },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Filled.Stop, null, Modifier.size(18.dp), tint = Warn)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.chat_stop), color = Warn, fontSize = 13.sp)
                }
            } else {
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.send(input, meal, image)
                        input = ""; image = null
                    },
                    enabled = input.isNotBlank() || image != null
                ) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.chat_send), tint = Green) }
            }
        }
    }

    editing?.let { m ->
        var text by remember(m.id) { mutableStateOf(m.content) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.chat_edit_message)) },
            text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), maxLines = 6) },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = { vm.editMessage(m, text); editing = null }) { Text(stringResource(R.string.chat_save_regenerate)) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
    if (renaming) NameDialog(stringResource(R.string.chat_rename), activeTitle, onDismiss = { renaming = false }) { vm.renameThread(active, it) }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.chat_delete_title)) },
        text = { Text(stringResource(R.string.chat_delete_text, activeTitle)) },
        confirmButton = { TextButton(onClick = { vm.deleteThread(active); deleting = false }) { Text(stringResource(R.string.common_delete), color = Warn) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.common_cancel)) } }
    )
}

@Composable
private fun UriThumb(uri: Uri) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 8 })
                }
            }.getOrNull()
        }
    }
    bmp?.let { Image(it.asImageBitmap(), stringResource(R.string.chat_attached_photo), Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop) }
}

@Composable
private fun TypingDots() {
    val t = rememberInfiniteTransition(label = "dots")
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(600, delayMillis = i * 150), RepeatMode.Reverse), label = "dot$i")
            Box(Modifier.size(8.dp).alpha(a).background(Muted, CircleShape))
        }
    }
}

@Composable
private fun Thinking() {
    val t = rememberInfiniteTransition(label = "think")
    val a by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "thinkAlpha")
    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TypingDots()
        Text(stringResource(R.string.chat_thinking), color = Muted, fontSize = 13.sp, modifier = Modifier.alpha(a))
    }
}

/** The assistant bubble that grows while the answer streams in. */
@Composable
private fun StreamBubble(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Surface(
            color = Surf, border = BorderStroke(1.dp, Surf2),
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 4.dp, bottomEnd = 18.dp),
            modifier = Modifier.widthIn(max = 320.dp)
        ) { Text(text + " \u258C", Modifier.padding(12.dp), fontSize = 15.sp) }
    }
}

/** Tap or long-press a bubble for Edit (yours) / Regenerate (answers) / Copy / Delete. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Bubble(
    m: Chat, busy: Boolean, onRetry: (() -> Unit)?, onEdit: () -> Unit, onDelete: () -> Unit,
    onCopy: () -> Unit, onRegenerate: () -> Unit
) {
    val mine = m.role == "user"
    val error = !mine && m.content.startsWith(WARN_PREFIX)
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(
        topStart = 18.dp, topEnd = 18.dp, bottomStart = if (mine) 18.dp else 4.dp, bottomEnd = if (mine) 4.dp else 18.dp
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Box {
            Surface(
                color = when { mine -> Green.copy(alpha = 0.22f); error -> Warn.copy(alpha = 0.14f); else -> Surf },
                border = if (mine) null else BorderStroke(1.dp, if (error) Warn.copy(alpha = 0.4f) else Surf2),
                shape = shape,
                modifier = Modifier.widthIn(max = 320.dp).combinedClickable(onClick = { menu = true }, onLongClick = { menu = true })
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    m.imagePath?.let { p ->
                        val bmp by produceState<Bitmap?>(null, p) {
                            value = withContext(Dispatchers.IO) { ImageUtil.thumbnail(p) }
                        }
                        bmp?.let { Image(it.asImageBitmap(), stringResource(R.string.chat_photo), Modifier.size(160.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop) }
                    }
                    if (!(mine && m.imagePath != null && m.content.startsWith("\uD83D\uDCF7"))) Text(m.content, fontSize = 15.sp)
                    if (onRetry != null) {
                        FilledTonalButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                            Icon(Icons.Filled.Refresh, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.common_retry), fontSize = 13.sp)
                        }
                    }
                }
            }
            DropdownMenu(menu, { menu = false }) {
                if (mine) DropdownMenuItem(text = { Text(stringResource(R.string.common_edit)) }, enabled = !busy, onClick = { menu = false; onEdit() })
                if (!mine) DropdownMenuItem(text = { Text(stringResource(R.string.chat_regenerate)) }, enabled = !busy, onClick = { menu = false; onRegenerate() })
                DropdownMenuItem(text = { Text(stringResource(R.string.chat_copy)) }, onClick = { menu = false; onCopy() })
                DropdownMenuItem(text = { Text(stringResource(R.string.common_delete), color = Warn) }, enabled = !busy, onClick = { menu = false; onDelete() })
            }
        }
    }
}
