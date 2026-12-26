package com.example.healthcoach.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.RecognizerIntent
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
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
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.deleteMessage
import com.example.healthcoach.deleteThread
import com.example.healthcoach.editMessage
import com.example.healthcoach.goToToday
import com.example.healthcoach.newChat
import com.example.healthcoach.regenerate
import com.example.healthcoach.renameThread
import com.example.healthcoach.retry
import com.example.healthcoach.runQuickCommand
import com.example.healthcoach.selectThread
import com.example.healthcoach.send
import com.example.healthcoach.setCoachContext
import com.example.healthcoach.setStyle
import com.example.healthcoach.stopReply
import com.example.healthcoach.ai.Attachments
import com.example.healthcoach.data.Chat
import com.example.healthcoach.data.FileUtil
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

/** A file picked from the device but not sent yet. */
internal data class PickedFile(val uri: Uri, val name: String)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(vm: MainViewModel) {
    val msgs by vm.chat.collectAsStateWithLifecycle()
    val thinking by vm.thinking.collectAsStateWithLifecycle()
    val streaming by vm.streaming.collectAsStateWithLifecycle()
    val ctxId by vm.coachContext.collectAsStateWithLifecycle()
    val threads by vm.threads.collectAsStateWithLifecycle()
    val active by vm.activeThread.collectAsStateWithLifecycle()
    val styles by vm.chatStyles.collectAsStateWithLifecycle()
    val coachMode by vm.coachMode.collectAsStateWithLifecycle()
    val todayFood by vm.food.collectAsStateWithLifecycle()
    val targets by vm.targetsToday.collectAsStateWithLifecycle()
    val todayWater by vm.todayWater.collectAsStateWithLifecycle()
    val waterGoal by vm.waterGoal.collectAsStateWithLifecycle()
    val allPersonas = personas()
    val persona = allPersonas.firstOrNull { it.id == ctxId } ?: allPersonas.first()
    val style = styles[ctxId] ?: "normal"
    val selectedDay by vm.selectedDate.collectAsStateWithLifecycle()
    // When the Nutrition tab shows a past day, messages sent from here belong to that day.
    val dateOverride = selectedDay.takeIf { it != java.time.LocalDate.now() }?.toString()
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current

    var input by remember { mutableStateOf("") }
    var image by remember { mutableStateOf<Uri?>(null) }
    var file by remember { mutableStateOf<PickedFile?>(null) }
    var meal by remember(ctxId) { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Chat?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var attachMenu by remember { mutableStateOf(false) }
    var threadMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var threadQuery by remember { mutableStateOf("") }
    val state = rememberLazyListState()
    val imeVisible = WindowInsets.isImeVisible
    val lastId = msgs.lastOrNull()?.id
    val lastAssistantId = msgs.lastOrNull { it.role == "assistant" }?.id
    val rawTitle = threads.firstOrNull { it.id == active }?.title ?: NEW_CHAT_SENTINEL
    val activeTitle = when (rawTitle) {
        NEW_CHAT_SENTINEL -> stringResource(R.string.chat_new_title)
        "Earlier chat" -> stringResource(R.string.chat_earlier_title)
        else -> rawTitle
    }
    val dateNote = dateOverride?.let { iso ->
        runCatching { java.time.LocalDate.parse(iso).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")) }.getOrDefault(iso)
    }

    // ---- voice input: Android speech recognition fills the text field ----
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == Activity.RESULT_OK && !text.isNullOrBlank()) {
            input = if (input.isBlank()) text else input.trimEnd() + " " + text
        }
    }
    fun shareThread() {
        if (msgs.isEmpty()) return
        val you = ctx.getString(R.string.share_role_you)
        val coach = ctx.getString(R.string.share_role_coach)
        val sb = StringBuilder()
        for (m in msgs) {
            val text = if (m.role == "assistant") Attachments.caption(m.content)
            else Attachments.caption(m.content).ifBlank { Attachments.name(m.content) ?: m.content }
            if (text.isNotBlank()) sb.append(if (m.role == "user") "$you: " else "$coach: ").append(text.trim()).append("\n\n")
        }
        val full = sb.toString().trim()
        if (full.isBlank()) return
        val body = if (full.length > 20000) full.take(20000) + "\u2026" else full
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, activeTitle)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        runCatching { ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.share_chooser_title))) }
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

    // ---- photo: gallery or camera; file: PDF, DOCX, text or image ----
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) { image = it; file = null } }
    var camUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) { image = camUri; file = null } }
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
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = FileUtil.displayName(ctx, uri)
            val mime = ctx.contentResolver.getType(uri)
            val isImage = FileUtil.isImageMime(mime) || name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
            if (isImage) { image = uri; file = null } else { file = PickedFile(uri, name); image = null }
        }
    }
    fun pickFile() = filePicker.launch(arrayOf("*/*"))

    fun atBottom(): Boolean {
        val info = state.layoutInfo
        val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return true
        return lastVisible >= info.totalItemsCount - 2
    }
    // Switching chats always jumps to the newest message; new content only follows when already at the end.
    LaunchedEffect(ctxId, active) {
        val n = state.layoutInfo.totalItemsCount
        if (n > 0) state.scrollToItem(n - 1)
    }
    LaunchedEffect(msgs.size, thinking) {
        val n = state.layoutInfo.totalItemsCount
        if (n > 0 && atBottom()) state.animateScrollToItem(n - 1)
    }
    LaunchedEffect(streaming) {
        val n = state.layoutInfo.totalItemsCount
        if (streaming != null && n > 0 && atBottom()) state.scrollToItem(n - 1)
    }
    // Opening the keyboard jumps to the newest message so the user sees what they are answering.
    LaunchedEffect(imeVisible) {
        if (imeVisible) {
            val n = state.layoutInfo.totalItemsCount
            if (n > 0) state.scrollToItem(n - 1)
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        if (imeVisible) {
            // Slim bar while typing: the chat history and input keep almost the whole screen.
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PersonaAvatar()
                Text(
                    activeTitle, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { vm.newChat() }, enabled = !thinking) {
                    Icon(Icons.Filled.Add, stringResource(R.string.chat_new_chat))
                }
            }
        } else Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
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
                    TextButton(onClick = { threadQuery = ""; threadMenu = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text(activeTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Icon(Icons.Filled.ArrowDropDown, null)
                    }
                    DropdownMenu(threadMenu, { threadMenu = false; threadQuery = "" }) {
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
                                        when (t.title) {
                                            NEW_CHAT_SENTINEL -> stringResource(R.string.chat_new_title)
                                            "Earlier chat" -> stringResource(R.string.chat_earlier_title)
                                            else -> t.title
                                        },
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                },
                                onClick = { threadMenu = false; threadQuery = ""; vm.selectThread(t.id) },
                                leadingIcon = if (t.id == active) ({ Icon(Icons.Filled.Check, null) }) else null
                            )
                        }
                    }
                }
                IconButton(onClick = { vm.newChat() }, enabled = !thinking) { Icon(Icons.Filled.Add, stringResource(R.string.chat_new_chat)) }
                Box {
                    IconButton(onClick = { moreMenu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.chat_options)) }
                    DropdownMenu(moreMenu, { moreMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_share_thread)) },
                            enabled = msgs.isNotEmpty(),
                            onClick = { moreMenu = false; shareThread() }
                        )
                        DropdownMenuItem(text = { Text(stringResource(R.string.chat_rename)) }, onClick = { moreMenu = false; renaming = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.chat_delete)) }, onClick = { moreMenu = false; deleting = true })
                    }
                }
            }
            // answer style per persona
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.chat_answers), color = Muted, fontSize = 12.sp)
                listOf("short" to R.string.chat_short, "normal" to R.string.chat_normal, "detailed" to R.string.chat_detailed).forEach { (id, label) ->
                    FilterChip(selected = style == id, onClick = { vm.setStyle(ctxId, id) }, label = { Text(stringResource(label)) })
                }
            }
            // Chat (answers only) vs Co-pilot (proposes and executes actions)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.chat_mode_label), color = Muted, fontSize = 12.sp)
                FilterChip(selected = coachMode == "chat", onClick = { vm.setCoachMode("chat") }, label = { Text(stringResource(R.string.chat_mode_chat)) })
                FilterChip(selected = coachMode == "copilot", onClick = { vm.setCoachMode("copilot") }, label = { Text(stringResource(R.string.chat_mode_copilot)) })
            }
        }

        // The dietitian shows a visual nutrient balance (calories left, macros, fiber, water) instead of only text.
        if (ctxId == "nutrition" && !imeVisible) {
            val eatenFood = todayFood.filter { !it.planned }
            NutritionGapCard(
                kcal = eatenFood.sumOf { it.kcal }, protein = eatenFood.sumOf { it.protein },
                carbs = eatenFood.sumOf { it.carbs }, fat = eatenFood.sumOf { it.fat },
                fiber = eatenFood.sumOf { it.fiber }, sodium = eatenFood.sumOf { it.sodium },
                targets = targets, water = todayWater, waterGoal = waterGoal,
                dateLabel = stringResource(R.string.nut_today),
                modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 6.dp)
            )
        }

        LazyColumn(
            Modifier.weight(1f), state = state, contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (msgs.isEmpty() && !thinking) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PersonaAvatar(error = false)
                        Text(persona.intro, color = Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    }
                    persona.suggestions.forEach { s ->
                        Surface(
                            onClick = { vm.send(s, meal, dateOverride = dateOverride) }, shape = RoundedCornerShape(16.dp),
                            color = Surf, border = BorderStroke(1.dp, Line)
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(s, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Muted, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                    Text(
                        stringResource(R.string.chat_attach_hint),
                        color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            items(msgs, key = { it.id }) { m ->
                val canRetry = m.id == lastId && m.role == "assistant" && m.content.startsWith(WARN_PREFIX) && !thinking
                val canEdit = m.role == "user" && !(m.imagePath != null && m.content.startsWith("\uD83D\uDCF7"))
                Bubble(
                    m, busy = thinking,
                    onRetry = if (canRetry) ({ vm.retry(meal, dateOverride) }) else null,
                    onEdit = if (canEdit) ({ editing = m }) else null,
                    onDelete = { vm.deleteMessage(m) },
                    onCopy = {
                        val copy = if (m.role == "assistant") m.content.removePrefix(WARN_PREFIX).trimStart() else m.content
                        clipboard.setText(AnnotatedString(copy)); vm.say(ctx.getString(R.string.chat_copied))
                    },
                    onRegenerate = if (m.role == "assistant" && m.id == lastAssistantId && !thinking) ({ vm.regenerate(m) }) else null
                )
            }
            if (thinking) item {
                val s = streaming
                if (s.isNullOrBlank()) Thinking() else StreamBubble(s)
            }
        }

        if (ctxId == "nutrition" && !imeVisible) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.chat_log_to), color = Muted, fontSize = 12.sp)
                FilterChip(selected = meal == null, onClick = { meal = null }, label = { Text(stringResource(R.string.chat_auto)) })
                MEALS.forEach { m -> FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(mealLabel(ctx, m)) }) }
            }
        }
        if (image != null || file != null) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (image != null) {
                    UriThumb(image!!)
                    TextButton(onClick = { image = null }) {
                        Icon(Icons.Filled.Close, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.chat_remove_photo))
                    }
                } else file?.let { f ->
                    Surface(
                        shape = RoundedCornerShape(12.dp), color = Surf2, border = BorderStroke(1.dp, Line)
                    ) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Description, null, tint = Blue, modifier = Modifier.size(20.dp))
                            Text(f.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 170.dp))
                        }
                    }
                    TextButton(onClick = { file = null }) {
                        Icon(Icons.Filled.Close, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.chat_remove_file))
                    }
                }
            }
            if (file != null) Text(
                stringResource(R.string.chat_file_hint), color = Muted, fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        // When the Nutrition tab shows a past day, make clear where new chat entries will be saved.
        // While typing, the space goes to the chat history instead.
        if (dateNote != null && !imeVisible) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(shape = RoundedCornerShape(10.dp), color = Blue.copy(alpha = 0.12f)) {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Filled.CalendarMonth, null, tint = Blue, modifier = Modifier.size(14.dp))
                        Text(stringResource(R.string.chat_date_note, dateNote), color = Blue, fontSize = 11.5.sp)
                    }
                }
                TextButton(
                    onClick = { vm.goToToday() },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) { Text(stringResource(R.string.nut_today), fontSize = 11.5.sp) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
            Box {
                IconButton(onClick = { attachMenu = true }, enabled = !thinking) { Icon(Icons.Filled.AttachFile, stringResource(R.string.chat_attach), tint = Muted) }
                DropdownMenu(attachMenu, { attachMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_take_photo)) },
                        leadingIcon = { Icon(Icons.Filled.AttachFile, null) },
                        onClick = { attachMenu = false; camera() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_choose_gallery)) },
                        onClick = {
                            attachMenu = false
                            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_choose_file)) },
                        leadingIcon = { Icon(Icons.Filled.Description, null) },
                        onClick = { attachMenu = false; pickFile() }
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
                        },
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                },
                maxLines = 6, shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Green.copy(alpha = 0.7f), unfocusedBorderColor = Line,
                    focusedContainerColor = Surf, unfocusedContainerColor = Surf
                ),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences) // Enter = new line
            )
            if (thinking) {
                TextButton(
                    onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.stopReply() },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Filled.Stop, null, Modifier.size(18.dp), tint = Warn)
                    Spacer(Modifier.width(2.dp))
                    Text(stringResource(R.string.chat_stop), color = Warn, fontSize = 12.sp)
                }
            } else {
                FilledIconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        // Simple one-line commands (water/weight) are handled locally without an AI call.
                        if (image == null && file == null && vm.runQuickCommand(input)) Unit
                        else vm.send(input, meal, image, file?.uri, dateOverride)
                        input = ""; image = null; file = null
                    },
                    enabled = input.isNotBlank() || image != null || file != null,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.chat_send)) }
            }
        }
    }

    editing?.let { m ->
        var text by remember(m.id) { mutableStateOf(Attachments.caption(m.content).ifBlank { m.content }) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.chat_edit_message)) },
            text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), maxLines = 6) },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    val prefix = Attachments.name(m.content)?.let { Attachments.prefix(it) + "\n" }.orEmpty()
                    vm.editMessage(m, prefix + text.trim()); editing = null
                }) { Text(stringResource(R.string.chat_save_regenerate)) }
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

/** Small round assistant avatar (sparkle icon) shown next to coach answers. */
@Composable
internal fun PersonaAvatar(error: Boolean = false) {
    Box(
        Modifier.size(26.dp).background(if (error) Warn.copy(alpha = 0.18f) else Green.copy(alpha = 0.14f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Filled.AutoAwesome, null, tint = if (error) Warn else Green, modifier = Modifier.size(15.dp))
    }
}

/** Document attachment chip shown inside a chat bubble. */
@Composable
internal fun FileChip(name: String) {
    Surface(shape = RoundedCornerShape(12.dp), color = Surf2, border = BorderStroke(1.dp, Line)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Description, null, tint = Blue, modifier = Modifier.size(22.dp))
            Column(Modifier.widthIn(max = 220.dp)) {
                Text(name, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.chat_document), color = Muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
internal fun ImageThumb(path: String, maxHeight: Int = 150) {
    val bmp by produceState<Bitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { ImageUtil.thumbnail(path, 360) }
    }
    bmp?.let {
        Image(
            it.asImageBitmap(), null,
            Modifier.widthIn(max = 220.dp).heightIn(max = maxHeight.dp).clip(RoundedCornerShape(12.dp)),
            contentScale = ContentScale.Crop
        )
    }
}

@Composable
internal fun UriThumb(uri: Uri) {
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
internal fun Thinking() {
    val t = rememberInfiniteTransition(label = "think")
    val a by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "thinkAlpha")
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PersonaAvatar()
        TypingDots()
        Text(stringResource(R.string.chat_thinking), color = Muted, fontSize = 13.sp, modifier = Modifier.alpha(a))
    }
}

/** The assistant bubble that grows while the answer streams in. */
@Composable
internal fun StreamBubble(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start, verticalAlignment = Alignment.Top) {
        PersonaAvatar()
        Spacer(Modifier.width(8.dp))
        Surface(
            color = Surf, border = BorderStroke(1.dp, Line),
            shape = RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
            modifier = Modifier.widthIn(max = 320.dp)
        ) { Text(formatMarkdown(text + " \u258C"), Modifier.padding(12.dp), fontSize = 15.sp) }
    }
}

/** Tap or long-press a bubble for Edit (yours) / Regenerate (answers) / Copy / Delete. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Bubble(
    m: Chat, busy: Boolean, onRetry: (() -> Unit)?, onEdit: (() -> Unit)?, onDelete: () -> Unit,
    onCopy: () -> Unit, onRegenerate: (() -> Unit)?
) {
    val mine = m.role == "user"
    val error = !mine && m.content.startsWith(WARN_PREFIX)
    val mineBg = MaterialTheme.colorScheme.primaryContainer
    val mineFg = MaterialTheme.colorScheme.onPrimaryContainer
    val mineBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(
        topStart = if (mine) 20.dp else 6.dp, topEnd = 20.dp,
        bottomStart = 20.dp, bottomEnd = if (mine) 6.dp else 20.dp
    )
    val attName = Attachments.name(m.content)
    val display = if (mine && m.imagePath != null && m.content.startsWith("\uD83D\uDCF7")) "" else Attachments.caption(m.content)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Top) {
        if (!mine) { PersonaAvatar(error); Spacer(Modifier.width(8.dp)) }
        Box {
            Surface(
                color = when { mine -> mineBg; error -> Warn.copy(alpha = 0.12f); else -> Surf },
                border = if (mine) BorderStroke(1.dp, mineBorder) else BorderStroke(1.dp, if (error) Warn.copy(alpha = 0.35f) else Line),
                shape = shape,
                modifier = Modifier.widthIn(max = 312.dp).combinedClickable(onClick = { menu = true }, onLongClick = { menu = true })
            ) {
                Column(Modifier.padding(horizontal = 13.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    m.imagePath?.let { p ->
                        if (FileUtil.isImagePath(p)) {
                            val bmp by produceState<Bitmap?>(null, p) {
                                value = withContext(Dispatchers.IO) { ImageUtil.thumbnail(p) }
                            }
                            bmp?.let {
                                Image(
                                    it.asImageBitmap(), attName ?: stringResource(R.string.chat_photo),
                                    Modifier.widthIn(max = 220.dp).heightIn(max = 220.dp).clip(RoundedCornerShape(12.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        } else {
                            FileChip(attName ?: stringResource(R.string.chat_document))
                        }
                    }
                    if (display.isNotBlank()) {
                        if (mine) Text(display, fontSize = 15.sp, color = mineFg)
                        else Text(formatMarkdown(display), fontSize = 15.sp)
                    }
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
                if (mine && onEdit != null) DropdownMenuItem(text = { Text(stringResource(R.string.common_edit)) }, enabled = !busy, onClick = { menu = false; onEdit() })
                if (!mine && onRegenerate != null) DropdownMenuItem(text = { Text(stringResource(R.string.chat_regenerate)) }, enabled = !busy, onClick = { menu = false; onRegenerate() })
                DropdownMenuItem(text = { Text(stringResource(R.string.chat_copy)) }, onClick = { menu = false; onCopy() })
                DropdownMenuItem(text = { Text(stringResource(R.string.common_delete), color = Warn) }, enabled = !busy, onClick = { menu = false; onDelete() })
            }
        }
    }
}
