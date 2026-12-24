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
import kotlinx.coroutines.withContext
import java.time.LocalDate

// ---- coach: personas, threads, messages ----
internal suspend fun MainViewModel.ensureThread(ctxId: String): Long {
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
    val id = dao.addThread(ChatThread(title = "New chat", createdTs = System.currentTimeMillis(), context = coachContext.value))
    activeThread.value = id; tokens.put("thread_${coachContext.value}", id)
}
fun MainViewModel.renameThread(id: Long, title: String) = viewModelScope.launch { dao.renameThread(id, title.trim().take(40)) }
fun MainViewModel.deleteThread(id: Long) = viewModelScope.launch {
    if (activeThread.value == id) { cancelReply(); sendJob?.join() }
    tokens.put("thread_mem_$id", "")
    dao.deleteChatsOf(id)
    dao.deleteThread(id)
    ChatImageCleanup.cleanup(ctx)
    if (activeThread.value == id) selectThread(ensureThread(coachContext.value))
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
    clearPending: Boolean = false, prepare: suspend (Long) -> Boolean = { true }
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
            if (clearPending) { clearPending(); clearPendingActions() }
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
                targets.value = readTargets() // the coach may have changed targets or goals
                waterGoal.value = waterGoalMl(ctx); stepGoal.value = stepGoalSteps(ctx)
                sleepGoal.value = sleepGoalMinutes(ctx); workoutGoal.value = workoutGoalSessions(ctx)
                weightGoal.value = readWeightGoal(); fastGoalMin.value = readFastGoal()
                refreshAiActions()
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

/** Sends a chat message with an optional photo ([image]) or any attached [file] (image, PDF, DOCX, text). */
fun MainViewModel.send(text: String, meal: String? = null, image: Uri? = null, file: Uri? = null, dateOverride: String? = null) {
    if (text.isBlank() && image == null && file == null) return
    val ctxId = coachContext.value
    launchReply(ctxId, meal, dateOverride = dateOverride, clearPending = true, resolveThread = {
        val current = activeThread.value
        val id = current.takeIf { it != 0L && dao.threadById(it)?.context == ctxId } ?: ensureThread(ctxId)
        if (activeThread.value != id) { activeThread.value = id; tokens.put("thread_$ctxId", id) }
        id
    }) { thread ->
        var path: String? = null
        var body: String
        var title = text.trim()
        if (file != null) {
            val name = withContext(Dispatchers.IO) { FileUtil.displayName(ctx, file) }
            val mime = ctx.contentResolver.getType(file)
            val isImage = FileUtil.isImageMime(mime) || name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
            if (isImage) {
                val saved = withContext(Dispatchers.IO) { ImageUtil.saveJpeg(ctx, file) }
                if (saved == null) {
                    messages.tryEmit(ctx.getString(R.string.data_could_not_read_photo)); return@launchReply false
                }
                path = saved
                body = Attachments.build(name, text)
                if (title.isBlank()) title = name
            } else {
                val extracted = withContext(Dispatchers.IO) { FileUtil.extractText(ctx, file, name, mime) }
                if (extracted.isNullOrBlank()) {
                    messages.tryEmit(ctx.getString(R.string.data_file_unreadable))
                    return@launchReply false
                }
                path = withContext(Dispatchers.IO) { FileUtil.saveText(ctx, extracted) }
                body = Attachments.build(name, text)
                if (title.isBlank()) title = name
            }
        } else if (image != null) {
            val saved = withContext(Dispatchers.IO) { ImageUtil.saveJpeg(ctx, image) }
            if (saved == null) {
                messages.tryEmit(ctx.getString(R.string.data_could_not_read_photo)); return@launchReply false
            }
            path = saved
            body = text.trim().ifBlank { "\uD83D\uDCF7 " + ctx.getString(R.string.data_photo_body) }
        } else {
            body = text.trim()
        }
        autoTitle(thread, title.ifBlank { Attachments.caption(body).ifBlank { ctx.getString(R.string.data_photo_title) } })
        dao.addChat(Chat(role = "user", content = body, ts = System.currentTimeMillis(), context = ctxId, threadId = thread, imagePath = path))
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

/** Edit a user message: later messages (the old answer) are removed and a new answer is generated. */
fun MainViewModel.editMessage(m: Chat, newText: String) {
    if (m.role != "user" || newText.isBlank()) return
    launchReply(m.context, null, resolveThread = { m.threadId }) {
        dao.setChatText(m.id, newText.trim())
        dao.deleteChatsAfter(m.threadId, m.id)
        ChatImageCleanup.cleanup(ctx)
        tokens.put("thread_mem_${m.threadId}", "")
        true
    }
}

/** Regenerate an assistant message: it and everything after it is removed, then the question is answered again. */
fun MainViewModel.regenerate(m: Chat) {
    if (m.role != "assistant") return
    launchReply(m.context, null, resolveThread = { m.threadId }) {
        dao.deleteChatsFrom(m.threadId, m.id)
        ChatImageCleanup.cleanup(ctx)
        tokens.put("thread_mem_${m.threadId}", "")
        true
    }
}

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
fun MainViewModel.pendingItemRemove(index: Int) {
    val list = pendingItems.value ?: return
    if (index !in list.indices) return
    setPending(list.toMutableList().also { it.removeAt(index) })
}
fun MainViewModel.confirmPendingItems() = viewModelScope.launch {
    val list = pendingItems.value ?: return@launch
    clearPending()
    if (list.isEmpty()) return@launch
    val planned = list.count { it.planned }
    val dishes = list.map { it.dishKey }.filter { it.isNotBlank() }.distinct().size
    Repo.addMatches(ctx, list)
    messages.tryEmit(
        when {
            planned == list.size && dishes == 1 -> ctx.resources.getQuantityString(R.plurals.ai_items_planned_one_dish, list.size, list.size)
            planned == list.size && dishes > 0 -> ctx.getString(R.string.ai_items_planned_dishes, list.size, dishes)
            planned == list.size -> ctx.resources.getQuantityString(R.plurals.ai_items_planned, list.size, list.size)
            dishes == 1 -> ctx.resources.getQuantityString(R.plurals.ai_items_logged_one_dish, list.size, list.size)
            dishes > 0 -> ctx.getString(R.string.ai_items_logged_dishes, list.size, dishes)
            else -> ctx.resources.getQuantityString(R.plurals.ai_items_logged, list.size, list.size)
        }
    )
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
    val result = try {
        coach.applyActions(list.joinToString("\n") { it.tag }, "", null, confirmSensitive = true)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        coach.friendly(e)
    }
    refreshAiActions()
    targets.value = readTargets()
    waterGoal.value = waterGoalMl(ctx); stepGoal.value = stepGoalSteps(ctx)
    sleepGoal.value = sleepGoalMinutes(ctx); workoutGoal.value = workoutGoalSessions(ctx)
    weightGoal.value = readWeightGoal(); fastGoalMin.value = readFastGoal()
    dataEpoch.value++
    messages.tryEmit(
        result.lines().map { it.trim() }.filter { it.isNotEmpty() }.lastOrNull()
            ?: ctx.getString(R.string.data_ai_actions_done)
    )
}
