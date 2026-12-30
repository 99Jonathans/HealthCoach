package com.example.healthcoach

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.ai.Attachments
import com.example.healthcoach.ai.applyActions
import com.example.healthcoach.ai.briefing
import com.example.healthcoach.ai.fixedReport
import com.example.healthcoach.ai.monthlyReport
import com.example.healthcoach.ai.stripTags
import com.example.healthcoach.ai.weeklyReport
import com.example.healthcoach.data.*
import com.example.healthcoach.notify.PendingFoodNotify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

// ---- coach: personas, threads, messages ----
private const val NUTRITION_DAY_KEY = "thread_nutrition_day"

/** In-memory chat drafts per persona, so a half-typed message survives tab switches and rotation. */
object ChatDrafts {
    private val drafts = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun get(context: String): String = drafts[context].orEmpty()
    fun set(context: String, text: String) {
        if (text.isBlank()) drafts.remove(context) else drafts[context] = text
    }
}

/** Localized title of the fresh daily nutrition chat, e.g. "Nutrition · 26.12.2026". */
internal fun MainViewModel.dailyNutritionTitle(day: LocalDate): String =
    ctx.getString(R.string.chat_daily_title, com.example.healthcoach.ui.formatLocalDate(day))

/**
 * Active thread of a persona. The nutrition chat starts fresh every day: a new thread is created for
 * today (once) and remembered in [NUTRITION_DAY_KEY]; older chats stay in the thread list.
 */
internal suspend fun MainViewModel.ensureThread(ctxId: String, now: LocalDate = LocalDate.now()): Long =
    ensureThreadLock.withLock { ensureThreadLocked(ctxId, now) }

private suspend fun MainViewModel.ensureThreadLocked(ctxId: String, now: LocalDate): Long {
    if (ctxId == "nutrition") {
        val today = now.toString()
        val saved = tokens.str(NUTRITION_DAY_KEY).orEmpty()
        val savedId = saved.substringAfter(':', "").toLongOrNull() ?: 0L
        if (saved.startsWith("$today:") && savedId > 0L) {
            dao.threadById(savedId)?.takeIf { it.context == ctxId }?.let { return it.id }
        }
        // Reuse today's daily thread if it already exists (e.g. after a restore before this key existed).
        val title = dailyNutritionTitle(now)
        val existingToday = runCatching { dao.threadsNow(ctxId).firstOrNull { it.title == title } }.getOrNull()
        val id = existingToday?.id ?: dao.addThread(
            ChatThread(title = title, createdTs = System.currentTimeMillis(), context = ctxId)
        )
        tokens.put(NUTRITION_DAY_KEY, "$today:$id")
        return id
    }
    val saved = tokens.long("thread_$ctxId")
    dao.threadById(saved)?.takeIf { it.context == ctxId }?.let { return it.id }
    dao.threadsNow(ctxId).firstOrNull()?.let { return it.id }
    // "New chat" is a DB sentinel that autoTitle compares against; the UI shows a localized title instead.
    return dao.addThread(ChatThread(title = "New chat", createdTs = System.currentTimeMillis(), context = ctxId))
}

internal fun MainViewModel.openContext(c: String) = viewModelScope.launch {
    val id = ensureThread(c)
    tokens.put("thread_$c", id)
    if (coachContext.value == c) activeThread.value = id
}

/** Stops a running reply right away; the old job saves its partial answer in its own thread. */
internal fun MainViewModel.cancelReply() {
    if (!thinking.value && sendJob?.isActive != true) return
    replyGen++
    sendJob?.cancel()
    thinking.value = false
    streaming.value = null
}

fun MainViewModel.setCoachContext(c: String) {
    if (coachContext.value == c && activeThread.value != 0L) return
    if (coachContext.value != c) { cancelReply(); activeThread.value = 0L }
    coachContext.value = c
    openContext(c)
}
fun MainViewModel.selectThread(id: Long) {
    if (id != activeThread.value) cancelReply()
    activeThread.value = id; tokens.put("thread_${coachContext.value}", id)
}

fun MainViewModel.newChat() = viewModelScope.launch {
    cancelReply()
    val ctxId = coachContext.value
    val now = LocalDate.now()
    val id = dao.addThread(
        ChatThread(
            title = if (ctxId == "nutrition") dailyNutritionTitle(now) else "New chat",
            createdTs = System.currentTimeMillis(), context = ctxId
        )
    )
    activeThread.value = id; tokens.put("thread_$ctxId", id)
    // A manual new chat of the day becomes today's nutrition chat; older threads stay in the history.
    if (ctxId == "nutrition") tokens.put(NUTRITION_DAY_KEY, "$now:$id")
}
fun MainViewModel.renameThread(id: Long, title: String) = viewModelScope.launch { dao.renameThread(id, title.trim().take(40)) }
fun MainViewModel.deleteThread(id: Long) = viewModelScope.launch {
    if (activeThread.value == id) { cancelReply(); sendJob?.join() }
    tokens.put("thread_mem_$id", "")
    tokens.put("thread_mem_reset_$id", 0L)
    dao.deleteChatsOf(id)
    dao.deleteThread(id)
    ChatImageCleanup.cleanup(ctx)
    if (activeThread.value == id) selectThread(ensureThread(coachContext.value))
}

/** One message snippet around the first match of [query] (case-insensitive), or the start of the text. */
internal fun chatSearchSnippet(content: String, query: String, radius: Int = 42): String {
    val text = com.example.healthcoach.ai.Attachments.caption(content).replace(Regex("\\s+"), " ").trim()
        .ifBlank { content.replace(Regex("\\s+"), " ").trim() }
    val idx = text.indexOf(query, ignoreCase = true)
    if (idx < 0) return if (text.length <= radius * 2) text else text.take(radius * 2) + "…"
    val start = (idx - radius).coerceAtLeast(0)
    val end = (idx + query.length + radius).coerceAtMost(text.length)
    return (if (start > 0) "…" else "") + text.substring(start, end) + (if (end < text.length) "…" else "")
}

/** Searches the messages of the current persona for [query]; returns thread id to snippet (newest hit first). */
suspend fun MainViewModel.searchChatThreads(query: String): Map<Long, String> {
    val q = query.trim()
    if (q.length < 2) return emptyMap()
    val escaped = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    val hits = runCatching { dao.searchChats(coachContext.value, escaped) }.getOrDefault(emptyList())
    val out = LinkedHashMap<Long, String>()
    for (c in hits) {
        if (c.threadId != 0L && c.threadId !in out) out[c.threadId] = chatSearchSnippet(c.content, q)
    }
    return out
}

fun MainViewModel.setStyle(ctxId: String, style: String) {
    chatStyles.value = chatStyles.value + (ctxId to style)
    tokens.put("style_$ctxId", style)
}
internal fun MainViewModel.styleOf(ctxId: String) = chatStyles.value[ctxId] ?: "normal"

internal suspend fun MainViewModel.autoTitle(threadId: Long, text: String) {
    val t = dao.threadById(threadId) ?: return
    if (t.title == "New chat") dao.renameThread(threadId, text.replace("\n", " ").trim().take(32).ifBlank { ctx.getString(R.string.data_photo_title) })
}

/** Runs one (streamed) assistant turn for the last user message of the thread; [stopReply] cancels it. */
private fun MainViewModel.launchReply(
    ctxId: String, meal: String?, resolveThread: suspend () -> Long, dateOverride: String? = null,
    clearPending: Boolean = false, onAccepted: (() -> Unit)? = null,
    prepare: suspend (Long) -> Boolean = { true }
) {
    if (thinking.value) return
    val gen = ++replyGen
    sendJob = viewModelScope.launch {
        thinking.value = true
        streaming.value = null
        var threadId = 0L
        var prepared = false
        var lastPartial: String? = null
        try {
            threadId = resolveThread()
            if (threadId == 0L) return@launch
            if (!prepare(threadId)) return@launch
            prepared = true
            // Only now (message stored, attachments readable) may the composer clear the draft.
            runCatching { onAccepted?.invoke() }
            if (clearPending) { clearPending(); clearPendingActions() }
            val logBefore = ActionLog.list(tokens)
            coach.reply(
                threadId, ctxId, meal, styleOf(ctxId),
                { partial ->
                    val clean = coach.stripTags(partial)
                    lastPartial = clean
                    if (gen == replyGen) streaming.value = clean
                },
                dateOverride,
                onItems = { items -> if (gen == replyGen) setPending(items) },
                actionsAllowed = coachMode.value != "chat",
                onSensitive = { actions -> if (gen == replyGen) setPendingActions(actions) }
            )
            if (gen == replyGen) {
                // Attach the new audit records to the stored assistant message, so every answer shows its
                // own action receipt with an Undo button (besides the immediate snackbar undo).
                runCatching {
                    val newest = dao.recentChat(threadId, 1).firstOrNull()?.takeIf { it.role == "assistant" }
                    if (newest != null) ActionLog.tagNewRecords(tokens, logBefore, newest.id)
                }
                refreshAiState()
                // Immediate undo right where the change happened: one tap on the snackbar reverses it.
                val logAfterList = ActionLog.list(tokens)
                val logAfter = logAfterList.lastOrNull { it.undoable }
                if (logAfter != null && logAfterList != logBefore) {
                    promptUndo(ctx.getString(R.string.data_ai_undo_ready)) { undoLastAiAction() }
                }
            }
        } catch (e: CancellationException) {
            // Keep the partial text in the thread it belongs to and make it retryable.
            if (threadId != 0L && prepared) withContext(NonCancellable) {
                val partial = lastPartial?.trim().orEmpty()
                val stopped = if (partial.isBlank()) ctx.getString(R.string.data_stopped_suffix)
                else partial + " " + ctx.getString(R.string.data_stopped_suffix)
                dao.addChat(
                    Chat(
                        role = "assistant", content = "\u26A0\uFE0F " + stopped, ts = System.currentTimeMillis(),
                        context = ctxId, threadId = threadId
                    )
                )
            }
            throw e
        } catch (e: Exception) {
            messages.tryEmit(coach.friendly(e))
        } finally {
            if (gen == replyGen) {
                streaming.value = null
                thinking.value = false
            }
        }
    }
}

fun MainViewModel.stopReply() { cancelReply() }

/** Shows a snackbar with an immediate Undo action for the newest AI change. */
internal fun MainViewModel.promptUndo(message: String, action: () -> Unit) {
    undoBars.tryEmit(UndoBar(message, ctx.getString(R.string.common_undo), action))
}

/** Sends a chat message with one optional photo ([image]) or file ([file]); kept for existing callers. */
fun MainViewModel.send(
    text: String, meal: String? = null, image: Uri? = null, file: Uri? = null, dateOverride: String? = null,
    onAccepted: (() -> Unit)? = null
) = sendAttachments(text, meal, listOfNotNull(image), listOfNotNull(file), dateOverride, onAccepted)

/**
 * Sends a chat message with any number of photos and files (images, PDF, DOCX, text) in one turn.
 * Photos are downscaled into the chat folder, documents are extracted to text; if one attachment
 * cannot be read, nothing is stored and the user sees why.
 */
fun MainViewModel.sendAttachments(
    text: String, meal: String? = null, images: List<Uri> = emptyList(), files: List<Uri> = emptyList(),
    dateOverride: String? = null, onAccepted: (() -> Unit)? = null
) {
    if (text.isBlank() && images.isEmpty() && files.isEmpty()) return
    val ctxId = coachContext.value
    launchReply(ctxId, meal, dateOverride = dateOverride, clearPending = true, onAccepted = onAccepted, resolveThread = {
        val current = activeThread.value
        val id = current.takeIf { it != 0L && dao.threadById(it)?.context == ctxId } ?: ensureThread(ctxId)
        if (activeThread.value != id) { activeThread.value = id; tokens.put("thread_$ctxId", id) }
        id
    }) { thread ->
        val photoPaths = ArrayList<String>()
        val docPaths = ArrayList<String>()
        val names = ArrayList<String>()
        for (uri in images.take(MAX_CHAT_ATTACHMENTS)) {
            val saved = withContext(Dispatchers.IO) { ImageUtil.saveJpeg(ctx, uri) }
            if (saved == null) {
                messages.tryEmit(ctx.getString(R.string.data_could_not_read_photo)); return@launchReply false
            }
            photoPaths += saved
        }
        // Photos and files share the total limit of [MAX_CHAT_ATTACHMENTS] per message.
        for (uri in files) {
            if (photoPaths.size + docPaths.size >= MAX_CHAT_ATTACHMENTS) break
            val name = withContext(Dispatchers.IO) { FileUtil.displayName(ctx, uri) }
            val mime = ctx.contentResolver.getType(uri)
            val ext = name.substringAfterLast('.', "").lowercase()
            val isImage = FileUtil.isImageMime(mime) || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
            if (isImage) {
                val saved = withContext(Dispatchers.IO) { ImageUtil.saveJpeg(ctx, uri) }
                if (saved == null) {
                    messages.tryEmit(ctx.getString(R.string.data_could_not_read_photo)); return@launchReply false
                }
                photoPaths += saved
            } else {
                val extracted = withContext(Dispatchers.IO) { FileUtil.extractText(ctx, uri, name, mime) }
                if (extracted.isNullOrBlank()) {
                    messages.tryEmit(ctx.getString(R.string.data_file_unreadable))
                    return@launchReply false
                }
                val saved = withContext(Dispatchers.IO) { FileUtil.saveText(ctx, extracted) }
                if (saved.isNotBlank()) docPaths += saved
                names += name
            }
        }
        val total = photoPaths.size + docPaths.size
        val body = when {
            names.isNotEmpty() -> Attachments.buildAll(names, text)
            photoPaths.isNotEmpty() -> text.trim().ifBlank {
                if (photoPaths.size == 1) "\uD83D\uDCF7 " + ctx.getString(R.string.data_photo_body)
                else "\uD83D\uDCF7 " + ctx.getString(R.string.data_photos_body, photoPaths.size)
            }
            else -> text.trim()
        }
        val title = text.trim().ifBlank { names.firstOrNull().orEmpty() }
            .ifBlank { if (body.startsWith("\uD83D\uDCF7")) "" else Attachments.caption(body) }
            .ifBlank { ctx.getString(R.string.data_photo_title) }
        autoTitle(thread, title)
        dao.addChat(
            Chat(
                role = "user", content = body, ts = System.currentTimeMillis(), context = ctxId, threadId = thread,
                imagePath = if (total > 0) joinImagePaths(photoPaths + docPaths) else null
            )
        )
        true
    }
}

/** "Retry" under a failed answer: removes the error bubble and asks again (photo included). */
fun MainViewModel.retry(meal: String? = null, dateOverride: String? = null) {
    val ctxId = coachContext.value
    launchReply(ctxId, meal, dateOverride = dateOverride, resolveThread = { activeThread.value }) { thread ->
        // Remove the newest error / stopped bubble, then answer the last user message again.
        dao.recentChat(thread, 8).firstOrNull { it.role == "assistant" }
            ?.takeIf { it.content.startsWith("\u26A0\uFE0F") }?.let { dao.deleteChat(it.id) }
        true
    }
}

/**
 * Edit a user message: later messages (the old answer) are removed and a new answer is generated for the
 * same day and meal the user was viewing ([meal], [dateOverride]) so logging stays on that day.
 */
fun MainViewModel.editMessage(m: Chat, newText: String, meal: String? = null, dateOverride: String? = null) {
    if (m.role != "user" || newText.isBlank()) return
    launchReply(m.context, meal, dateOverride = dateOverride, resolveThread = { m.threadId }) {
        dao.setChatText(m.id, newText.trim())
        dao.deleteChatsAfter(m.threadId, m.id)
        ChatImageCleanup.cleanup(ctx)
        tokens.put("thread_mem_${m.threadId}", "")
        true
    }
}

/**
 * Regenerate the newest assistant message (same day and meal as the current view). Older answers cannot be
 * regenerated because that would silently delete newer messages; anything newer than the last message is
 * refused in the thread resolver.
 */
fun MainViewModel.regenerate(m: Chat, meal: String? = null, dateOverride: String? = null) {
    if (m.role != "assistant") return
    launchReply(m.context, meal, dateOverride = dateOverride, resolveThread = {
        val newest = runCatching { dao.recentChat(m.threadId, 1).firstOrNull() }.getOrNull()
        if (newest?.id == m.id && newest.role == "assistant") m.threadId else 0L
    }) {
        dao.deleteChatsFrom(m.threadId, m.id)
        ChatImageCleanup.cleanup(ctx)
        tokens.put("thread_mem_${m.threadId}", "")
        true
    }
}

/** Undoes all actions of one assistant message (its receipt), as long as nothing newer changed data. */
fun MainViewModel.undoAiMessage(messageId: Long) = viewModelScope.launch {
    val msg = ActionUndo.undoMessage(ctx, tokens, messageId)
    refreshAiState()
    messages.tryEmit(msg ?: ctx.getString(R.string.data_undo_nothing))
}

/** Structured memory of older messages in this thread (bullet lines), shown in the chat menu. */
fun MainViewModel.threadMemory(threadId: Long): String = tokens.str("thread_mem_$threadId").orEmpty().trim()

/** Forgets this thread for the coach: everything up to the newest message stays out of the model context. */
fun MainViewModel.forgetThreadMemory(threadId: Long) = viewModelScope.launch {
    val lastId = runCatching { dao.recentChat(threadId, 1).firstOrNull()?.id }.getOrNull() ?: 0L
    tokens.put("thread_mem_$threadId", "")
    tokens.put("thread_mem_reset_$threadId", lastId)
    messages.tryEmit(ctx.getString(R.string.coach2_memory_forgotten))
}

/** Shared long-term facts (coach_facts) shown in the memory dialog. */
fun MainViewModel.globalMemory(): String = tokens.str("coach_facts").orEmpty().trim()

fun MainViewModel.clearGlobalMemory() {
    tokens.remove("coach_facts")
    messages.tryEmit(ctx.getString(R.string.coach2_global_memory_forgotten))
}

/** Model name and token usage of the last reply for the AI info dialog. */
fun MainViewModel.aiModelName(): String = AiConfig.read(ctx).model
fun MainViewModel.aiLastTokens(): Int? = tokens.long("ai_last_tokens").takeIf { it > 0 }?.toInt()
/** Tokens used in the current calendar month (all AI calls; null when nothing was recorded yet). */
fun MainViewModel.aiMonthlyTokens(): Int? =
    tokens.long("ai_usage_${java.time.YearMonth.now()}").takeIf { it > 0 }?.toInt()

fun MainViewModel.deleteMessage(m: Chat) = viewModelScope.launch {
    dao.deleteChat(m.id)
    ChatImageCleanup.cleanup(ctx)
    tokens.put("thread_mem_${m.threadId}", "")
}

fun MainViewModel.loadBriefing() = viewModelScope.launch {
    if (briefingLoading.value) return@launch
    briefingLoading.value = true
    briefingError.value = null
    try {
        val text = coach.briefing()
        tokens.put("briefing_date", LocalDate.now().toString())
        tokens.put("briefing_text", text)
        briefing.value = text
        // Daily briefings are kept in the reports table (history + delete).
        val today = LocalDate.now().toString()
        dao.deleteReportByDay("daily", today)
        dao.addReport(Report(weekStart = today, createdTs = System.currentTimeMillis(), text = text, kind = "daily"))
    } catch (e: Exception) {
        briefingError.value = coach.friendly(e)
    } finally {
        briefingLoading.value = false
    }
}

fun MainViewModel.generateReport(monthly: Boolean = false) = viewModelScope.launch {
    if (reportLoading.value) return@launch
    reportLoading.value = true
    try {
        val today = LocalDate.now()
        var aiUnavailable = false
        // Facts are calculated locally. If the AI call fails, the fixed numbers are still saved.
        val base = try {
            if (monthly) coach.monthlyReport() else coach.weeklyReport()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val fixed = runCatching { coach.fixedReport(monthly) }.getOrNull()
            if (fixed == null) {
                messages.tryEmit(coach.friendly(e))
                return@launch
            }
            aiUnavailable = true
            fixed
        }
        var text = base
        if (!monthly) {
            // Roll over first so last week's review uses the archived focus. Keep a focus the user already set.
            syncWeeklyFocus(today)
            focusReviewBlock(today)?.let { text += "\n\n" + it }
            val existing = currentFocus(today)?.takeIf { it.items.isNotEmpty() }
            val weekFocus = existing ?: proposeFocusFor(today).also {
                if (it.items.isNotEmpty()) WeeklyFocusStore.saveCurrent(tokens, it)
            }
            if (weekFocus.items.isNotEmpty()) text += "\n\n" + focusBlock(weekFocus)
            weeklyFocus.value = WeeklyFocusStore.loadCurrent(tokens)
        }
        val start = if (monthly) today.withDayOfMonth(1).toString() else weekStart(today).toString()
        val kind = if (monthly) "monthly" else "weekly"
        dao.deleteReportByDay(kind, start) // one report per week / month: a new one replaces the old one
        dao.addReport(Report(weekStart = start, createdTs = System.currentTimeMillis(), text = text, kind = kind))
        val msg = if (aiUnavailable) ctx.getString(R.string.x_report_fixed_only)
        else ctx.getString(if (monthly) R.string.data_monthly_report_ready else R.string.data_weekly_report_ready)
        messages.tryEmit(msg)
        refreshDataIssues()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(coach.friendly(e))
    } finally {
        reportLoading.value = false
    }
}
fun MainViewModel.deleteReport(id: Long) = viewModelScope.launch { dao.deleteReport(id) }

// ---- AI item confirmation (looked-up products, not guessed calories) ----
/** Stores the pending list in memory and in the durable queue (so an app restart keeps the card). */
internal fun MainViewModel.setPending(list: List<FoodMatch>?) {
    val clean = list?.takeIf { it.isNotEmpty() }
    pendingItems.value = clean
    if (clean == null) {
        PendingFoodStore.clear(tokens)
        PendingFoodNotify.cancel(ctx)
    } else PendingFoodStore.save(tokens, clean)
}
/** Clears the card and the durable queue. */
internal fun MainViewModel.clearPending() { setPending(null) }
/** Restores an unconfirmed queue (e.g. from a background AI call) when no card is open yet. */
internal fun MainViewModel.loadPendingFromStore() {
    if (pendingItems.value == null) {
        val stored = PendingFoodStore.load(tokens)
        if (stored.isNotEmpty()) {
            pendingItems.value = stored
            // The confirmation card is on screen now, so the reminder notification is no longer needed.
            PendingFoodNotify.cancel(ctx)
        }
    }
    if (pendingActions.value == null) {
        val stored = PendingAiActionStore.load(tokens)
        if (stored.isNotEmpty()) pendingActions.value = stored
    }
}
fun MainViewModel.pendingItemGrams(index: Int, grams: Int) {
    val list = pendingItems.value ?: return
    val m = list.getOrNull(index) ?: return
    setPending(list.toMutableList().also { it[index] = FoodLookup.recalc(m, grams.coerceIn(1, 5000), m.chosen) })
}
fun MainViewModel.pendingItemChoose(index: Int, candidate: LookupCandidate) {
    val list = pendingItems.value ?: return
    val m = list.getOrNull(index) ?: return
    setPending(list.toMutableList().also { it[index] = FoodLookup.select(m, candidate) })
}
fun MainViewModel.pendingItemMeal(index: Int, meal: String) {
    val list = pendingItems.value ?: return
    val m = list.getOrNull(index) ?: return
    val clean = normalizeMeal(meal) ?: m.meal
    if (clean == m.meal) return
    setPending(list.toMutableList().also { it[index] = m.copy(meal = clean) })
}
fun MainViewModel.pendingItemDate(index: Int, date: String) {
    val list = pendingItems.value ?: return
    val m = list.getOrNull(index) ?: return
    val parsed = runCatching { LocalDate.parse(date.trim()) }.getOrNull() ?: return
    val today = LocalDate.now()
    val maxFuture = if (m.planned) 30L else 0L
    if (parsed.isAfter(today.plusDays(maxFuture))) return
    if (parsed.toString() == m.date) return
    setPending(list.toMutableList().also { it[index] = m.copy(date = parsed.toString()) })
}
fun MainViewModel.pendingItemRemove(index: Int) {
    val list = pendingItems.value ?: return
    if (index !in list.indices) return
    setPending(list.toMutableList().also { it.removeAt(index) })
}
fun MainViewModel.confirmPendingItems(only: List<FoodMatch>? = null) = viewModelScope.launch {
    val pending = pendingItems.value ?: return@launch
    val list = only?.filter { it in pending } ?: pending
    clearPending()
    if (list.isEmpty()) return@launch
    val planned = list.count { it.planned }
    val dishes = list.map { it.dishKey }.filter { it.isNotBlank() }.distinct().size
    val ids = Repo.addMatchesWithIds(ctx, list)
    if (ids.isNotEmpty()) {
        runCatching {
            ActionLog.add(tokens, "food_added", list.joinToString(", ") { it.displayName }.take(80), ActionUndo.idsJson(ids))
        }
    }
    refreshDataIssues()
    refreshAiState()
    val msg = when {
        planned == list.size && dishes == 1 -> ctx.resources.getQuantityString(R.plurals.ai_items_planned_one_dish, list.size, list.size)
        planned == list.size && dishes > 0 -> ctx.getString(R.string.ai_items_planned_dishes, list.size, dishes)
        planned == list.size -> ctx.resources.getQuantityString(R.plurals.ai_items_planned, list.size, list.size)
        dishes == 1 -> ctx.resources.getQuantityString(R.plurals.ai_items_logged_one_dish, list.size, list.size)
        dishes > 0 -> ctx.getString(R.string.ai_items_logged_dishes, list.size, dishes)
        else -> ctx.resources.getQuantityString(R.plurals.ai_items_logged, list.size, list.size)
    }
    // Immediate undo right at the confirmation: the snackbar offers it for the newly logged rows.
    if (ids.isNotEmpty()) promptUndo(msg) { undoLastAiAction() } else messages.tryEmit(msg)
}
fun MainViewModel.dismissPendingItems() { clearPending() }

// ---- confirmation for destructive AI actions (deletes, clearing done items, ending a fast) ----
internal fun MainViewModel.setPendingActions(list: List<PendingAiAction>?) {
    val clean = list?.takeIf { it.isNotEmpty() }
    pendingActions.value = clean
    if (clean == null) PendingAiActionStore.clear(tokens) else PendingAiActionStore.save(tokens, clean)
}
internal fun MainViewModel.clearPendingActions() { setPendingActions(null) }
fun MainViewModel.dismissPendingActions() { clearPendingActions() }
/** Applies the held-back destructive actions after the user confirmed them. */
fun MainViewModel.confirmPendingActions() = viewModelScope.launch {
    val list = pendingActions.value ?: return@launch
    clearPendingActions()
    if (list.isEmpty()) return@launch
    if (coachMode.value == "chat") {
        messages.tryEmit(ctx.getString(R.string.coach2_chat_mode_blocked))
        return@launch
    }
    val before = ActionLog.list(tokens).lastOrNull { it.undoable }
    val result = try {
        // A confirmed food tag (dish/item) must show its food confirmation card right away.
        coach.applyActions(
            list.joinToString("\n") { it.tag }, "", null, onItems = { items -> setPending(items) }, confirmSensitive = true
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        coach.friendly(e)
    }
    refreshAiState()
    val msg = result.lines().map { it.trim() }.filter { it.isNotEmpty() }.lastOrNull()
        ?: ctx.getString(R.string.data_ai_actions_done)
    val after = ActionLog.list(tokens).lastOrNull { it.undoable }
    if (after != null && after != before) promptUndo(msg) { undoLastAiAction() } else messages.tryEmit(msg)
}
