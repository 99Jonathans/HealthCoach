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
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.ChatDrafts
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.aiLastTokens
import com.example.healthcoach.aiModelName
import com.example.healthcoach.aiMonthlyTokens
import com.example.healthcoach.clearGlobalMemory
import com.example.healthcoach.deleteMessage
import com.example.healthcoach.globalMemory
import com.example.healthcoach.deleteThread
import com.example.healthcoach.editMessage
import com.example.healthcoach.goToToday
import com.example.healthcoach.newChat
import com.example.healthcoach.regenerate
import com.example.healthcoach.renameThread
import com.example.healthcoach.retry
import com.example.healthcoach.runQuickCommand
import com.example.healthcoach.searchChatThreads
import com.example.healthcoach.selectThread
import com.example.healthcoach.send
import com.example.healthcoach.sendAttachments
import com.example.healthcoach.setCoachContext
import com.example.healthcoach.setStyle
import com.example.healthcoach.stopReply
import com.example.healthcoach.threadMemory
import com.example.healthcoach.undoAiMessage
import com.example.healthcoach.forgetThreadMemory
import com.example.healthcoach.ai.Attachments
import com.example.healthcoach.data.ATTACHMENT_TOTAL_CHARS
import com.example.healthcoach.data.ActionRecord
import com.example.healthcoach.data.Chat
import com.example.healthcoach.data.ChatThread
import com.example.healthcoach.data.FileUtil
import com.example.healthcoach.data.ImageUtil
import com.example.healthcoach.data.MAX_CHAT_ATTACHMENTS
import com.example.healthcoach.data.MEALS
import com.example.healthcoach.data.attachmentBudgetLabel
import com.example.healthcoach.data.fmt1
import com.example.healthcoach.data.forTrainingDay
import com.example.healthcoach.data.mealLabel
import com.example.healthcoach.data.splitImagePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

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

private fun chatDay(ts: Long): String =
    java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, java.util.Locale.getDefault()).format(java.util.Date(ts))

private fun chatTime(ts: Long): String =
    java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, java.util.Locale.getDefault()).format(java.util.Date(ts))

/** A file picked from the device but not sent yet. */
internal data class PickedFile(val uri: Uri, val name: String, val isImage: Boolean = false)

/**
 * AI chat of the active persona. [fixedContext] binds the chat to its tab (the Coach tab shows only
 * the general chat, Nutrition/Training/Health open their own persona chat). [onClose] adds a back
 * button when the chat is shown as an overlay inside a tab.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(vm: MainViewModel, fixedContext: String? = null, onClose: (() -> Unit)? = null) {
    // In-tab chats are bound to their tab persona.
    LaunchedEffect(fixedContext) { if (fixedContext != null) vm.setCoachContext(fixedContext) }
    BackHandler(enabled = onClose != null) { onClose?.invoke() }

    val msgs by vm.chat.collectAsStateWithLifecycle()
    val thinking by vm.thinking.collectAsStateWithLifecycle()
    val streaming by vm.streaming.collectAsStateWithLifecycle()
    val ctxId by vm.coachContext.collectAsStateWithLifecycle()
    val threads by vm.threads.collectAsStateWithLifecycle()
    val active by vm.activeThread.collectAsStateWithLifecycle()
    val styles by vm.chatStyles.collectAsStateWithLifecycle()
    val coachMode by vm.coachMode.collectAsStateWithLifecycle()
    val todayFood by vm.food.collectAsStateWithLifecycle()
    val dayFood by vm.dayFood.collectAsStateWithLifecycle()
    val baseTargets by vm.targets.collectAsStateWithLifecycle()
    val allWorkouts by vm.allWorkouts.collectAsStateWithLifecycle()
    val aiActions by vm.aiActions.collectAsStateWithLifecycle()
    val todayWater by vm.todayWater.collectAsStateWithLifecycle()
    val dayWater by vm.water.collectAsStateWithLifecycle()
    val waterGoal by vm.waterGoal.collectAsStateWithLifecycle()
    val allPersonas = personas()
    val shownCtx = fixedContext ?: ctxId
    val persona = allPersonas.firstOrNull { it.id == shownCtx } ?: allPersonas.first()
    val style = styles[shownCtx] ?: "normal"
    val selectedDay by vm.selectedDate.collectAsStateWithLifecycle()
    // Only the nutrition chat logs into the day selected in the Nutrition tab; other chats use today.
    val dateOverride = if (shownCtx == "nutrition") selectedDay.takeIf { it != LocalDate.now() }?.toString() else null
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current

    var input by remember(shownCtx) { mutableStateOf(ChatDrafts.get(shownCtx)) }
    var attachments by remember { mutableStateOf<List<PickedFile>>(emptyList()) }
    var meal by remember(ctxId) { mutableStateOf<String?>(null) }
    var infoOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Chat?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var attachMenu by remember { mutableStateOf(false) }
    var threadMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var memoryOpen by remember { mutableStateOf(false) }
    var optionsOpen by rememberSaveable { mutableStateOf(false) }
    var gapOpen by rememberSaveable { mutableStateOf(false) }
    var threadQuery by rememberSaveable { mutableStateOf("") }
    var searchHits by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    val state = rememberLazyListState()
    val imeVisible = WindowInsets.isImeVisible
    val lastId = msgs.lastOrNull()?.id
    val lastUndoable = aiActions.lastOrNull { it.undoable }
    val rawTitle = threads.firstOrNull { it.id == active }?.title ?: NEW_CHAT_SENTINEL
    @Composable
    fun displayTitle(title: String): String = when (title) {
        NEW_CHAT_SENTINEL -> stringResource(R.string.chat_new_title)
        "Earlier chat" -> stringResource(R.string.chat_earlier_title)
        else -> title
    }
    val activeTitle = displayTitle(rawTitle)
    val dateNote = dateOverride?.let { iso ->
        runCatching { LocalDate.parse(iso).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")) }.getOrDefault(iso)
    }

    // ---- search across chat titles AND message content (old chats stay reachable) ----
    LaunchedEffect(threadMenu, threadQuery, ctxId) {
        searchHits = if (threadMenu && threadQuery.trim().length >= 2) vm.searchChatThreads(threadQuery) else emptyMap()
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
            if (text.isNotBlank()) sb.append("[").append(chatDay(m.ts)).append(' ').append(chatTime(m.ts)).append("] ")
                .append(if (m.role == "user") "$you: " else "$coach: ").append(text.trim()).append("\n\n")
        }
        val full = sb.toString().trim()
        if (full.isBlank()) return
        val body = if (full.length > 400000) full.take(400000) + "\u2026" else full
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

    // ---- several photos/files at once: gallery (multiple), camera, files (multiple) ----
    // Photos and files share one limit; adding more shows a clear hint instead of silently dropping items.
    fun addPicked(picked: List<PickedFile>) {
        if (picked.isEmpty()) return
        val combined = attachments + picked
        if (combined.size > MAX_CHAT_ATTACHMENTS) {
            vm.say(ctx.getString(R.string.coach2_attach_limit, MAX_CHAT_ATTACHMENTS))
        }
        attachments = combined.distinctBy { it.uri }.take(MAX_CHAT_ATTACHMENTS)
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_CHAT_ATTACHMENTS)) { uris ->
        addPicked(uris.map { PickedFile(it, "image", isImage = true) })
    }
    var camUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) camUri?.let { uri ->
            addPicked(listOf(PickedFile(uri, "photo", isImage = true)))
        }
    }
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
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val picked = uris.map { uri ->
                val name = FileUtil.displayName(ctx, uri)
                val mime = ctx.contentResolver.getType(uri)
                val isImage = FileUtil.isImageMime(mime) || FileUtil.isImagePath(name)
                PickedFile(uri, name, isImage)
            }
            addPicked(picked)
        }
    }
    fun pickFiles() = filePicker.launch(arrayOf("*/*"))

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
                Modifier.fillMaxWidth().padding(start = if (onClose != null) 0.dp else 12.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (onClose != null) IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.ui_back))
                }
                PersonaAvatar()
                Text(
                    activeTitle, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { vm.newChat() }, enabled = !thinking) {
                    Icon(Icons.Filled.Add, stringResource(R.string.chat_new_chat))
                }
            }
        } else Column(Modifier.padding(start = if (onClose != null) 0.dp else 12.dp, end = 4.dp, top = 4.dp, bottom = 2.dp)) {
            // Slim bar: back (in-tab chats), chat picker (old chats + search), new chat, options, menu.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (onClose != null) IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.ui_back)) }
                PersonaAvatar()
                Box(Modifier.weight(1f)) {
                    TextButton(onClick = { threadQuery = ""; threadMenu = true }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(activeTitle, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                Icon(Icons.Filled.ArrowDropDown, null, tint = Muted, modifier = Modifier.size(18.dp))
                            }
                            Text(persona.title, color = Muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    DropdownMenu(threadMenu, { threadMenu = false; threadQuery = "" }) {
                        OutlinedTextField(
                            threadQuery, { threadQuery = it.take(40) }, Modifier.padding(horizontal = 12.dp).width(240.dp),
                            singleLine = true, label = { Text(stringResource(R.string.chat_search_chats)) }
                        )
                        val q = threadQuery.trim().lowercase(Locale.ROOT)
                        val shown = threads.filter { t ->
                            q.isEmpty() || t.title.lowercase(Locale.ROOT).contains(q) || t.id in searchHits
                        }
                        if (q.isNotEmpty() && q.length >= 2 && shown.isEmpty()) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_search_no_results), fontSize = 13.sp, color = Muted) },
                                onClick = {}, enabled = false
                            )
                        }
                        shown.forEach { t ->
                            val hit = searchHits[t.id]
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(displayTitle(t.title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (hit != null && q.isNotEmpty()) Text(
                                            stringResource(R.string.chat_message_hit) + ": " + hit,
                                            fontSize = 11.sp, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                onClick = { threadMenu = false; threadQuery = ""; vm.selectThread(t.id) },
                                leadingIcon = if (t.id == active) ({ Icon(Icons.Filled.Check, null) }) else null
                            )
                        }
                    }
                }
                IconButton(onClick = { vm.newChat() }, enabled = !thinking) { Icon(Icons.Filled.Add, stringResource(R.string.chat_new_chat)) }
                IconButton(onClick = { optionsOpen = !optionsOpen }) {
                    Icon(
                        if (optionsOpen) Icons.Filled.ExpandLess else Icons.Filled.Tune,
                        stringResource(R.string.chat_options), tint = if (optionsOpen) Green else Muted
                    )
                }
                Box {
                    IconButton(onClick = { moreMenu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.chat_options)) }
                    DropdownMenu(moreMenu, { moreMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_share_thread)) },
                            enabled = msgs.isNotEmpty(),
                            onClick = { moreMenu = false; shareThread() }
                        )
                        DropdownMenuItem(text = { Text(stringResource(R.string.coach2_memory_menu)) }, onClick = { moreMenu = false; memoryOpen = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.coach2_info_menu)) }, onClick = { moreMenu = false; infoOpen = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.chat_rename)) }, onClick = { moreMenu = false; renaming = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.chat_delete)) }, onClick = { moreMenu = false; deleting = true })
                    }
                }
            }
            // Answer style and mode stay behind the options button; a tap opens both rows.
            if (optionsOpen) Column(
                Modifier.padding(start = 4.dp, end = 8.dp, top = 2.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.chat_answers), color = Muted, fontSize = 12.sp)
                    listOf("short" to R.string.chat_short, "normal" to R.string.chat_normal, "detailed" to R.string.chat_detailed).forEach { (id, label) ->
                        FilterChip(selected = style == id, onClick = { vm.setStyle(shownCtx, id) }, label = { Text(stringResource(label)) })
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.chat_mode_label), color = Muted, fontSize = 12.sp)
                    FilterChip(selected = coachMode == "chat", onClick = { vm.setCoachMode("chat") }, label = { Text(stringResource(R.string.chat_mode_chat)) })
                    FilterChip(selected = coachMode == "copilot", onClick = { vm.setCoachMode("copilot") }, label = { Text(stringResource(R.string.chat_mode_copilot)) })
                }
            }
        }

        // Nutrient balance of the viewed day (today or the selected past day), collapsed to one slim line.
        if (shownCtx == "nutrition" && !imeVisible) {
            val isToday = selectedDay == LocalDate.now()
            val gapFood = (if (isToday) todayFood else dayFood).filter { !it.planned }
            val gapWater = if (isToday) todayWater else dayWater
            val gapTargets = remember(baseTargets, allWorkouts, selectedDay) {
                baseTargets.forTrainingDay(allWorkouts.any { it.date == selectedDay.toString() })
            }
            val eatenKcal = gapFood.sumOf { it.kcal }
            val diff = gapTargets.kcal - eatenKcal
            val gapDayLabel = dateNote ?: stringResource(R.string.nut_today)
            val gapSummary = listOfNotNull(
                gapDayLabel,
                if (gapTargets.kcal > 0) stringResource(R.string.chat_gap_total, eatenKcal.fmt1(), gapTargets.kcal.toString()) + " \u00B7 " +
                    if (diff >= 0) "${diff.fmt1()} ${stringResource(R.string.chat_gap_left)}" else "+${(-diff).fmt1()} ${stringResource(R.string.chat_gap_over)}"
                else "${eatenKcal.fmt1()} ${stringResource(R.string.chat_gap_kcal)}"
            ).joinToString(" \u00B7 ")
            Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    onClick = { gapOpen = !gapOpen }, shape = RoundedCornerShape(14.dp),
                    color = Surf2.copy(alpha = 0.55f), border = BorderStroke(1.dp, Line), modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(stringResource(R.string.chat_gap_title), color = Pink, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        Text(gapSummary, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Icon(if (gapOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = Muted, modifier = Modifier.size(16.dp))
                    }
                }
                // NutritionGapCard (NutritionGap.kt) takes whole numbers until it is migrated to Double.
                if (gapOpen) NutritionGapCard(
                    kcal = eatenKcal.roundToInt(), protein = gapFood.sumOf { it.protein }.roundToInt(),
                    carbs = gapFood.sumOf { it.carbs }.roundToInt(), fat = gapFood.sumOf { it.fat }.roundToInt(),
                    fiber = gapFood.sumOf { it.fiber }.roundToInt(), sodium = gapFood.sumOf { it.sodium }.roundToInt(),
                    targets = gapTargets, water = gapWater, waterGoal = waterGoal, dateLabel = gapDayLabel
                )
            }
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
                    val quickActions = ArrayList<Triple<String, String, Boolean>>()
                    if (shownCtx == "nutrition") {
                        quickActions += Triple(stringResource(R.string.coach2_quick_menu_photo), stringResource(R.string.coach2_quick_menu_prompt), true)
                        quickActions += Triple(stringResource(R.string.coach2_quick_cook), stringResource(R.string.coach2_quick_cook_prompt), false)
                    }
                    if (shownCtx == "general" || shownCtx == "nutrition") {
                        quickActions += Triple(stringResource(R.string.coach2_quick_review), stringResource(R.string.coach2_quick_review_prompt), false)
                    }
                    if (quickActions.isNotEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            quickActions.forEach { (label, prompt, needsPhoto) ->
                                AssistChip(
                                    onClick = {
                                        // The menu photo action fills the prompt and opens the attachment menu so the user can pick the photo.
                                        if (needsPhoto) { input = prompt; attachMenu = true }
                                        else vm.send(prompt, meal, dateOverride = dateOverride)
                                    },
                                    label = { Text(label, fontSize = 12.sp, maxLines = 1) }
                                )
                            }
                        }
                    }
                    Text(
                        stringResource(R.string.chat_attach_hint),
                        color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            itemsIndexed(msgs, key = { _, m -> m.id }) { idx, m ->
                val error = m.role == "assistant" && m.content.startsWith(WARN_PREFIX)
                // Retry: failed answer OR the last user message that never got an answer.
                val canRetry = m.id == lastId && !thinking &&
                    ((m.role == "assistant" && error) || m.role == "user")
                val canEdit = m.role == "user" && !(splitImagePaths(m.imagePath).isNotEmpty() && m.content.startsWith("\uD83D\uDCF7"))
                // Regenerate only the newest message, so newer messages can never be deleted by an old answer.
                val canRegenerate = m.role == "assistant" && m.id == lastId && !error && !thinking
                val receipts = if (m.role == "assistant") aiActions.filter { it.messageId == m.id && it.undoable } else emptyList()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val day = chatDay(m.ts)
                    if (idx == 0 || day != chatDay(msgs[idx - 1].ts)) {
                        Text(
                            day, color = Muted, fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 2.dp)
                        )
                    }
                    Bubble(
                        m, busy = thinking,
                        onRetry = if (canRetry) ({ vm.retry(meal, dateOverride) }) else null,
                        onEdit = if (canEdit) ({ editing = m }) else null,
                        onDelete = { vm.deleteMessage(m) },
                        onCopy = {
                            val copy = if (m.role == "assistant") m.content.removePrefix(WARN_PREFIX).trimStart() else m.content
                            clipboard.setText(AnnotatedString(copy)); vm.say(ctx.getString(R.string.chat_copied))
                        },
                        onRegenerate = if (canRegenerate) ({ vm.regenerate(m, meal, dateOverride) }) else null,
                        receipts = receipts,
                        onUndoReceipts = if (receipts.isNotEmpty() && receipts.lastOrNull() == lastUndoable) ({ vm.undoAiMessage(m.id) }) else null
                    )
                }
            }
            if (thinking) item {
                val s = streaming
                if (s.isNullOrBlank()) Thinking() else StreamBubble(s)
            }
        }

        if (shownCtx == "nutrition" && !imeVisible) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.chat_log_to), color = Muted, fontSize = 12.sp)
                FilterChip(selected = meal == null, onClick = { meal = null }, label = { Text(stringResource(R.string.chat_auto)) })
                MEALS.forEach { m -> FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(mealLabel(ctx, m)) }) }
            }
        }
        if (attachments.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                attachments.forEachIndexed { idx, a ->
                    if (a.isImage) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            UriThumb(a.uri)
                            IconButton(
                                onClick = { attachments = attachments.filterIndexed { i, _ -> i != idx } },
                                modifier = Modifier.size(48.dp)
                            ) { Icon(Icons.Filled.Close, stringResource(R.string.chat_remove_attachment), Modifier.size(15.dp)) }
                        }
                    } else {
                        Surface(shape = RoundedCornerShape(12.dp), color = Surf2, border = BorderStroke(1.dp, Line)) {
                            Row(
                                Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Filled.Description, null, tint = Blue, modifier = Modifier.size(18.dp))
                                Text(a.name, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 130.dp))
                                IconButton(
                                    onClick = { attachments = attachments.filterIndexed { i, _ -> i != idx } },
                                    modifier = Modifier.size(48.dp)
                                ) { Icon(Icons.Filled.Close, stringResource(R.string.chat_remove_attachment), Modifier.size(15.dp)) }
                            }
                        }
                    }
                }
            }
            if (attachments.any { !it.isImage }) Text(
                stringResource(R.string.chat_file_hint), color = Muted, fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            // Attachment counter and the shared document-text budget, so large sets are never a surprise.
            Text(
                stringResource(R.string.coach2_attach_count, attachments.size, MAX_CHAT_ATTACHMENTS) + " \u00B7 " +
                    stringResource(R.string.coach2_attach_budget, attachmentBudgetLabel(ATTACHMENT_TOTAL_CHARS)),
                color = Muted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 16.dp)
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
                        text = { Text(stringResource(R.string.chat_multi_gallery)) },
                        onClick = {
                            attachMenu = false
                            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_multi_file)) },
                        leadingIcon = { Icon(Icons.Filled.Description, null) },
                        onClick = { attachMenu = false; pickFiles() }
                    )
                }
            }
            IconButton(onClick = { startVoice() }, enabled = !thinking) { Icon(Icons.Filled.Mic, stringResource(R.string.chat_voice_input), tint = Muted) }
            OutlinedTextField(
                value = input, onValueChange = { input = it; ChatDrafts.set(shownCtx, it) }, modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        when (shownCtx) {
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
                        val text = input
                        val attached = attachments
                        // The draft is only cleared once the message was really stored; an unreadable
                        // attachment keeps the typed text and the picked files so nothing is lost.
                        fun clearDraft() {
                            if (input == text) { input = ""; ChatDrafts.set(shownCtx, "") }
                            // Only drop the attachments that were sent, not ones picked while sending.
                            if (attachments == attached) attachments = emptyList()
                        }
                        // Simple one-line commands (water/weight) are handled locally without an AI call.
                        val quickDay = if (shownCtx == "nutrition") selectedDay else LocalDate.now()
                        if (attached.isEmpty() && vm.runQuickCommand(text, quickDay, meal)) {
                            clearDraft()
                        } else vm.sendAttachments(
                            text, meal,
                            images = attached.filter { it.isImage }.map { it.uri },
                            files = attached.filter { !it.isImage }.map { it.uri },
                            dateOverride = dateOverride,
                            onAccepted = { clearDraft() }
                        )
                    },
                    enabled = input.isNotBlank() || attachments.isNotEmpty(),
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
                    val prefix = Attachments.names(m.content).joinToString("") { Attachments.prefix(it) + "\n" }
                    vm.editMessage(m, prefix + text.trim(), meal, dateOverride); editing = null
                }) { Text(stringResource(R.string.chat_save_regenerate)) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
    if (memoryOpen) {
        val mem = remember(memoryOpen, active) { vm.threadMemory(active) }
        val globalMem = remember(memoryOpen) { vm.globalMemory() }
        AlertDialog(
            onDismissRequest = { memoryOpen = false },
            title = { Text(stringResource(R.string.coach2_memory_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.coach2_memory_hint), color = Muted, fontSize = 12.sp)
                    Text(
                        if (mem.isBlank()) stringResource(R.string.coach2_memory_empty) else mem,
                        fontSize = 13.sp, modifier = Modifier.verticalScroll(rememberScrollState())
                    )
                    Text(stringResource(R.string.coach2_memory_reset_hint), color = Muted, fontSize = 11.sp)
                    HorizontalDivider(color = Line)
                    Text(stringResource(R.string.coach2_global_memory_title), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(
                        if (globalMem.isBlank()) stringResource(R.string.coach2_global_memory_empty) else globalMem,
                        fontSize = 13.sp
                    )
                }
            },
            confirmButton = { TextButton(onClick = { memoryOpen = false }) { Text(stringResource(R.string.common_close)) } },
            dismissButton = {
                Column {
                    if (mem.isNotBlank()) TextButton(onClick = { vm.forgetThreadMemory(active); memoryOpen = false }) {
                        Text(stringResource(R.string.coach2_memory_forget), color = Warn)
                    }
                    if (globalMem.isNotBlank()) TextButton(onClick = { vm.clearGlobalMemory(); memoryOpen = false }) {
                        Text(stringResource(R.string.coach2_global_memory_clear), color = Warn)
                    }
                }
            }
        )
    }
    if (infoOpen) {
        AlertDialog(
            onDismissRequest = { infoOpen = false },
            title = { Text(stringResource(R.string.coach2_info_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(stringResource(R.string.coach2_info_model, vm.aiModelName()), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    val tok = vm.aiLastTokens()
                    Text(
                        if (tok != null) stringResource(R.string.coach2_info_tokens, tok)
                        else stringResource(R.string.coach2_info_tokens_none),
                        fontSize = 12.5.sp
                    )
                    vm.aiMonthlyTokens()?.let { month ->
                        Text(stringResource(R.string.fc_ai_info_month_tokens, month), fontSize = 12.sp, color = Muted)
                    }
                    Text(stringResource(R.string.coach2_info_data), color = Muted, fontSize = 12.sp)
                }
            },
            confirmButton = { TextButton(onClick = { infoOpen = false }) { Text(stringResource(R.string.common_close)) } }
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
    var bmp by remember(path) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(path) { bmp = withContext(Dispatchers.IO) { ImageUtil.thumbnail(path, 360) } }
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
    var bmp by remember(uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(uri) {
        bmp = withContext(Dispatchers.IO) {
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
    onCopy: () -> Unit, onRegenerate: (() -> Unit)?,
    receipts: List<ActionRecord> = emptyList(), onUndoReceipts: (() -> Unit)? = null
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
    // A message can carry several attachments (newline-separated paths): photos and documents.
    val paths = remember(m.imagePath) { splitImagePaths(m.imagePath) }
    val attName = Attachments.name(m.content)
    val docNames = Attachments.names(m.content)
    val display = if (mine && paths.isNotEmpty() && m.content.startsWith("\uD83D\uDCF7")) "" else Attachments.caption(m.content)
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
                    var docIndex = 0
                    paths.forEach { p ->
                        if (FileUtil.isImagePath(p)) {
                            var bmp by remember(p) { mutableStateOf<Bitmap?>(null) }
                            LaunchedEffect(p) { bmp = withContext(Dispatchers.IO) { ImageUtil.thumbnail(p) } }
                            bmp?.let {
                                Image(
                                    it.asImageBitmap(), attName ?: stringResource(R.string.chat_photo),
                                    Modifier.widthIn(max = 220.dp).heightIn(max = 220.dp).clip(RoundedCornerShape(12.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        } else {
                            FileChip(docNames.getOrNull(docIndex) ?: attName ?: stringResource(R.string.chat_document))
                            docIndex++
                        }
                    }
                    if (display.isNotBlank()) {
                        if (mine) Text(display, fontSize = 15.sp, color = mineFg)
                        else Text(formatMarkdown(display), fontSize = 15.sp)
                    }
                    Text(chatTime(m.ts), color = Muted, fontSize = 10.sp)
                    if (onRetry != null) {
                        FilledTonalButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                            Icon(Icons.Filled.Refresh, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.common_retry), fontSize = 13.sp)
                        }
                    }
                    // Per-message action receipt: what this answer changed, with its own Undo when it is still the newest change.
                    if (receipts.isNotEmpty()) {
                        Surface(color = Surf2.copy(alpha = 0.7f), shape = RoundedCornerShape(10.dp)) {
                            Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    stringResource(R.string.coach2_receipt_title), color = Muted,
                                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                                )
                                receipts.forEach { r ->
                                    Text(
                                        "\u2022 " + r.summary, color = Muted, fontSize = 11.5.sp,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (onUndoReceipts != null) {
                                    TextButton(
                                        onClick = onUndoReceipts,
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                        modifier = Modifier.heightIn(min = 28.dp)
                                    ) { Text(stringResource(R.string.coach2_receipt_undo_all), fontSize = 12.sp) }
                                }
                            }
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
