package com.example.healthcoach

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.ai.Attachments
import com.example.healthcoach.ai.Coach
import com.example.healthcoach.data.*
import com.example.healthcoach.notify.FastReminder
import com.example.healthcoach.notify.PendingFoodNotify
import com.example.healthcoach.notify.ProactiveNotify
import com.example.healthcoach.notify.Reminders
import com.example.healthcoach.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class Connections(
    val hcAvailable: Boolean = false, val hc: Boolean = false, val hcExercise: Boolean = false,
    val hcBody: Boolean = false, val hcBg: Boolean = false,
    val error: String? = null
)

data class Targets(
    val kcal: Int = 0, val protein: Int = 0, val carbs: Int = 0, val fat: Int = 0,
    val fiber: Int = 30, val sugar: Int = 50, val sodium: Int = 2300
)

/** Reads the daily nutrition targets from the token store (single place for the default ranges). */
fun Tokens.readTargets(): Targets = Targets(
    kcal = long("t_kcal").toInt(), protein = long("t_protein").toInt(),
    carbs = long("t_carbs").toInt(), fat = long("t_fat").toInt(),
    fiber = long("t_fiber").toInt().takeIf { it in 1..300 } ?: 30,
    sugar = long("t_sugar").toInt().takeIf { it in 1..500 } ?: 50,
    sodium = long("t_sodium").toInt().takeIf { it in 500..10000 } ?: 2300
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    companion object { private const val STALE_MS = 15 * 60_000L }

    private val ctx: Context = app.applicationContext
    private val dao = AppDb.get(ctx).dao()
    private val tokens = Tokens(ctx)
    private val hc = HealthConnectSource(ctx, dao)
    private val coach = Coach(ctx)

    private fun <T> Flow<T>.state(init: T) = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), init)

    // ---- data ----
    internal val todayKey = MutableStateFlow(LocalDate.now().toString())
    /** day selected in the Nutrition tab (food + water) */
    val selectedDate = MutableStateFlow(LocalDate.now())
    /** 90 days ending today; follows todayKey so the 90-day view stays complete after midnight. */
    val daily = todayKey.flatMapLatest { dao.dailyFlow(LocalDate.parse(it).minusDays(89).toString()) }.state(emptyList())
    val body = dao.bodyFlow().state(emptyList())
    val allWorkouts = dao.workoutsFlow("0000-01-01").state(emptyList())
    /** Structured exercise sets of all workouts (source of truth for PRs, volume and display). */
    val workoutSets = dao.allSetsFlow().state(emptyList())
    /** Body measurements (waist, hip, chest, neck, arm) newest first. */
    val measurements = dao.measurements().state(emptyList())
    /** food of the real "today" (Today tab, streak) */
    val food = todayKey.flatMapLatest { dao.foodOn(it) }.state(emptyList())
    /** food and water of the last 7 days (weekly recap on Today) */
    val weekFood = todayKey.flatMapLatest { dao.foodSinceFlow(LocalDate.parse(it).minusDays(6).toString()) }.state(emptyList())
    val weekWater = todayKey.flatMapLatest { dao.waterSinceFlow(LocalDate.parse(it).minusDays(6).toString()) }.state(emptyList())
    /** water of the real "today" (Today tab, coach balance) */
    val todayWater = todayKey.flatMapLatest { dao.waterTotal(it) }.state(0)
    /** food and water of the last 30 days ending today (Today tab, adaptive targets, evening snack) */
    val statsFood = todayKey.flatMapLatest { dao.foodSinceFlow(LocalDate.parse(it).minusDays(29).toString()) }.state(emptyList())
    val statsWater = todayKey.flatMapLatest { dao.waterSinceFlow(LocalDate.parse(it).minusDays(29).toString()) }.state(emptyList())
    /** 30-day window ending on the selected Nutrition day (week dots, statistics, previous-day copy). */
    val dayStatsFood = selectedDate.flatMapLatest { dao.foodSinceFlow(it.minusDays(29).toString()) }.state(emptyList())
    val dayStatsWater = selectedDate.flatMapLatest { dao.waterSinceFlow(it.minusDays(29).toString()) }.state(emptyList())
    val dayFood = selectedDate.flatMapLatest { dao.foodOn(it.toString()) }.state(emptyList())
    /** Dishes (ingredient groups) of the selected day. */
    val dayDishes = selectedDate.flatMapLatest { dao.dishesOn(it.toString()) }.state(emptyList())
    val water = selectedDate.flatMapLatest { dao.waterTotal(it.toString()) }.state(0)
    val recentFoods = dao.recentFoods().state(emptyList())
    val streak = todayKey.flatMapLatest { key ->
        val today = LocalDate.parse(key)
        dao.foodDays(today.minusDays(400).toString()).map { computeStreak(it, today) }
    }.state(0)
    val reports = dao.reports().state(emptyList())
    val customFoods = dao.customFoods().state(emptyList())
    val templates = dao.templates().state(emptyList())
    val portions = dao.portions().state(emptyList())
    val routines = dao.routines().state(emptyList())
    val waterGoal = MutableStateFlow(waterGoalMl(ctx))
    /** adjustable goals: steps per day, sleep per night, height (for BMI), workouts per week */
    val stepGoal = MutableStateFlow(stepGoalSteps(ctx))
    val sleepGoal = MutableStateFlow(sleepGoalMinutes(ctx))
    val heightCm = MutableStateFlow(heightCentimeters(ctx))
    val workoutGoal = MutableStateFlow(workoutGoalSessions(ctx))
    /** bumps after a backup restore so screens reading Tokens directly reload their state */
    val dataEpoch = MutableStateFlow(0)
    /** goal weight in kg (null = no goal set) */
    val weightGoal = MutableStateFlow(readWeightGoal())
    val activeFast = dao.activeFast().state(null)
    val fastHistory = dao.fastHistory().state(emptyList())
    val fastGoalMin = MutableStateFlow(readFastGoal())
    val onboarded = MutableStateFlow(tokens.long("onboarded") == 1L)
    /** Theme choice: "system" | "light" | "dark". */
    val themeMode = MutableStateFlow(tokens.str("theme_mode")?.takeIf { it in setOf("system", "light", "dark") } ?: "system")
    /** Last meal the user logged to (used as the default in portion and product dialogs). */
    val lastMeal = MutableStateFlow(tokens.str("last_meal")?.takeIf { normalizeMeal(it) != null } ?: suggestedMeal())
    /** one-off navigation requests from shortcuts / widget */
    val pendingTab = MutableStateFlow<Int?>(null)
    val openPhoto = MutableStateFlow(false)
    /** One-off action requests from shortcuts/notifications: "label" opens the label sheet, "water" logs 250 ml. */
    val pendingAction = MutableStateFlow<String?>(null)

    // ---- meal plan, shopping list, backup folder, AI item confirmation ----
    val planOpen = MutableStateFlow(false)
    val planWeekStart = MutableStateFlow(weekStart(LocalDate.now()))
    val planEntries = planWeekStart.flatMapLatest { ws -> dao.planBetween(ws.toString(), ws.plusDays(6).toString()) }.state(emptyList())
    val shopping = dao.shopping().state(emptyList())
    /** Food items the AI resolved; the user confirms them before anything is logged. */
    val pendingItems = MutableStateFlow<List<FoodMatch>?>(null)
    /** Destructive AI actions (deletes, end fast) waiting for the user's confirmation. */
    val pendingActions = MutableStateFlow<List<PendingAiAction>?>(null)
    val backupFolder = MutableStateFlow(tokens.str("backup_tree"))
    val backupPasswordSet = MutableStateFlow(!tokens.str("backup_pw").isNullOrBlank())
    val lastBackupMs = MutableStateFlow(AutoBackup.lastMs(ctx))
    /** True after a restore tried to open an encrypted backup without the right password. */
    val restoreNeedsPassword = MutableStateFlow(false)
    private var pendingRestore: Pair<Uri, Boolean>? = null

    // ---- coach ----
    /** "copilot" = may propose and execute actions; "chat" = answers only, never writes data. */
    val coachMode = MutableStateFlow(tokens.str("coach_mode")?.takeIf { it in setOf("copilot", "chat") } ?: "copilot")
    /** Local audit log of AI-executed mutations (newest last). */
    val aiActions = MutableStateFlow(ActionLog.list(tokens))
    /** Proactive suggestions: 0 = off, 1 = suggest (default), 2 = suggest + quick actions. */
    val autopilot = MutableStateFlow(tokens.autopilotMode())
    private fun refreshAiActions() { aiActions.value = ActionLog.list(tokens) }
    fun setCoachMode(m: String) { if (m !in setOf("copilot", "chat")) return; coachMode.value = m; tokens.put("coach_mode", m) }
    fun saveAutopilot(v: Int) {
        val c = v.coerceIn(0, 2)
        autopilot.value = c
        tokens.put("autopilot", c.toLong())
        ProactiveNotify.schedule(ctx)
    }
    fun saveCoachFacts(s: String) {
        tokens.put("coach_facts", s.trim().take(2000))
        messages.tryEmit(ctx.getString(R.string.data_memory_saved))
    }
    val coachContext = MutableStateFlow("general")
    val activeThread = MutableStateFlow(0L)
    val threads = coachContext.flatMapLatest { dao.threads(it) }.state(emptyList())
    val chat = activeThread.flatMapLatest { dao.chatFlow(it) }.state(emptyList())
    /** partial assistant text while a reply streams in (null when idle) */
    val streaming = MutableStateFlow<String?>(null)
    /** "short" | "normal" | "detailed" per persona */
    val chatStyles = MutableStateFlow(
        listOf("general", "nutrition", "training", "health").associateWith { tokens.str("style_$it") ?: "normal" }
    )
    val thinking = MutableStateFlow(false)
    val briefing = MutableStateFlow(
        if (tokens.str("briefing_date") == LocalDate.now().toString()) tokens.str("briefing_text") else null
    )
    val briefingLoading = MutableStateFlow(false)
    val reportLoading = MutableStateFlow(false)
    val briefingError = MutableStateFlow<String?>(null)
    val syncStep = MutableStateFlow("")
    private var sendJob: Job? = null
    private var replyGen = 0

    // ---- nutrition helpers ----
    val busy = MutableStateFlow<String?>(null)       // "Analysing your meal..." overlay
    val scanned = MutableStateFlow<Product?>(null)   // barcode or label result waiting for portion confirmation
    val recipeDraft = MutableStateFlow<RecipeDraft?>(null)
    val recipeLoading = MutableStateFlow(false)
    val recipeError = MutableStateFlow<String?>(null)
    /** Original text of the recipe currently being imported (kept when saving). */
    val recipeInput = MutableStateFlow<String?>(null)
    /** Saved recipes with servings, per-serving values and full text. */
    val recipes = MutableStateFlow(recipesGet(tokens.str("recipes_json")))

    // ---- sync / settings ----
    val syncing = MutableStateFlow(false)
    val status = MutableStateFlow(tokens.str("last_sync") ?: ctx.getString(R.string.data_not_synced_yet))
    val lastSyncMs = MutableStateFlow(tokens.long("last_sync_ms"))
    val connections = MutableStateFlow(Connections())
    val profile = MutableStateFlow(tokens.str("profile") ?: "")
    /** AI connection settings (in-app, stored encrypted; build values are the defaults). */
    val aiSettings = MutableStateFlow(AiConfig.read(ctx))
    val aiTesting = MutableStateFlow(false)
    val aiTestResult = MutableStateFlow<String?>(null)
    /** Daily automatic backup into the app-private backup folder. */
    val autoBackup = MutableStateFlow(AutoBackup.enabled(ctx))
    /** How many automatic backups are kept (default 7, 1..30). */
    val autoBackupKeep = MutableStateFlow(AutoBackup.keep(ctx))
    /** One-off messages for the app-wide Snackbar. */
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    private fun readTargets() = tokens.readTargets()
    val targets = MutableStateFlow(readTargets())
    /** Today's targets: the protein target is raised on days with a logged workout. */
    val targetsToday = combine(targets, allWorkouts, todayKey) { t, w, day -> t.forTrainingDay(w.any { it.date == day }) }
        .state(readTargets())
    private fun readWeightGoal(): Double? = tokens.long("weight_goal").takeIf { it in 300..4000 }?.let { it / 10.0 }
    private fun readFastGoal(): Int = fastGoalMinutes(ctx)

    init {
        refreshConnections(); syncIfStale(); openContext("general")
        loadPendingFromStore()
        viewModelScope.launch { ChatImageCleanup.cleanup(ctx) }
    }

    private fun computeStreak(days: List<String>, today: LocalDate): Int {
        val set = days.toSet()
        var d = today
        if (d.toString() !in set) d = d.minusDays(1)
        var n = 0
        while (d.toString() in set) { n++; d = d.minusDays(1) }
        return n
    }

    fun say(m: String) { messages.tryEmit(m) }

    fun saveThemeMode(mode: String) {
        val v = mode.takeIf { it in setOf("system", "light", "dark") } ?: "system"
        tokens.put("theme_mode", v)
        themeMode.value = v
    }
    fun rememberMeal(meal: String) {
        val m = normalizeMeal(meal) ?: return
        if (lastMeal.value != m) { tokens.put("last_meal", m); lastMeal.value = m }
    }

    fun completeOnboarding() { tokens.put("onboarded", 1L); onboarded.value = true }
    /** Shows the first-run onboarding again (Help card in Settings). */
    fun resetOnboarding() { tokens.put("onboarded", 0L); onboarded.value = false }
    fun requestTab(t: Int) { pendingTab.value = t }
    fun consumeTab() { pendingTab.value = null }
    fun requestPhoto() { openPhoto.value = true }
    fun consumePhoto() { openPhoto.value = false }
    fun requestAction(a: String) { pendingAction.value = a }
    fun consumeAction() { pendingAction.value = null }

    // ---- AI settings ----
    fun saveAiSettings(key: String, baseUrl: String, model: String) {
        // An empty key field keeps the previously stored own key ("Reset to build defaults" clears it).
        val effectiveKey = if (key.isBlank()) tokens.str("ai_key").orEmpty() else key
        AiConfig.save(ctx, effectiveKey, baseUrl, model)
        aiSettings.value = AiConfig.read(ctx)
        aiTestResult.value = null
    }
    fun resetAiSettings() {
        AiConfig.reset(ctx)
        aiSettings.value = AiConfig.read(ctx)
        aiTestResult.value = null
    }
    /** Tests the connection with the values currently typed in the AI settings (they do not need to be saved). */
    fun testAi(key: String = "", baseUrl: String = "", model: String = "") = viewModelScope.launch {
        if (aiTesting.value) return@launch
        aiTesting.value = true; aiTestResult.value = null
        try {
            val saved = AiConfig.read(ctx)
            val useBase = if (baseUrl.isBlank()) saved.baseUrl else AiConfig.normalizeBaseUrl(baseUrl)
            if (!AiConfig.isValidBaseUrl(useBase)) {
                aiTestResult.value = ctx.getString(R.string.ai_test_failed, ctx.getString(R.string.set_ai_bad_url))
                return@launch
            }
            val draft = AiSettings(
                apiKey = key.trim().ifBlank { saved.apiKey },
                baseUrl = useBase,
                model = model.trim().ifBlank { saved.model }
            )
            aiTestResult.value = ctx.getString(R.string.ai_test_ok, Coach(ctx, draft).testConnection())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            aiTestResult.value = ctx.getString(R.string.ai_test_failed, coach.friendly(e))
        } finally {
            aiTesting.value = false
        }
    }
    fun saveWaterGoal(ml: Int) {
        val v = ml.coerceIn(500, 10000)
        tokens.put("water_goal", v.toLong()); waterGoal.value = v
        viewModelScope.launch { Repo.refreshWidget(ctx) }
    }
    fun saveStepGoal(steps: Int) {
        val v = steps.coerceIn(1000, 50000)
        tokens.put("step_goal", v.toLong()); stepGoal.value = v
    }
    fun saveSleepGoal(min: Int) {
        val v = min.coerceIn(300, 720)
        tokens.put("sleep_goal", v.toLong()); sleepGoal.value = v
    }
    fun saveHeight(cm: Int?) {
        if (cm == null || cm !in 100..250) { tokens.put("height_cm", 0L); heightCm.value = null }
        else { tokens.put("height_cm", cm.toLong()); heightCm.value = cm }
    }
    fun saveWorkoutGoal(perWeek: Int) {
        val v = perWeek.coerceIn(1, 14)
        tokens.put("workout_goal", v.toLong()); workoutGoal.value = v
    }

    /** Called from MainActivity.onResume and its minute ticker (new day while the app stayed alive). */
    fun onResumed() {
        refreshToday()
        loadPendingFromStore()
        viewModelScope.launch { ChatImageCleanup.cleanup(ctx) }
    }

    /**
     * Moves the day-dependent flows to [now] when the date changed in the foreground. When the Nutrition
     * tab was showing the old "today", it follows the new day; a past day chosen by the user stays.
     */
    internal fun refreshToday(now: LocalDate = LocalDate.now()) {
        val oldKey = todayKey.value
        val newKey = now.toString()
        if (newKey != oldKey) {
            val followedToday = selectedDate.value.toString() == oldKey
            todayKey.value = newKey
            if (followedToday) selectedDate.value = now
            // A daily briefing belongs to one day; never show yesterday's text after midnight.
            if (tokens.str("briefing_date") != newKey) {
                briefing.value = null
                briefingError.value = null
            }
            // Roll the plan week only when the user was looking at the week that just ended.
            val oldWeek = runCatching { weekStart(LocalDate.parse(oldKey)) }.getOrNull()
            if (oldWeek != null && planWeekStart.value == oldWeek) planWeekStart.value = weekStart(now)
        }
        if (selectedDate.value.isAfter(now)) selectedDate.value = now
    }

    fun refreshConnections() = viewModelScope.launch {
        val g = runCatching { hc.granted() }.getOrDefault(emptySet())
        connections.value = Connections(
            hcAvailable = hc.available(), hc = g.containsAll(HealthConnectSource.REQUIRED),
            hcExercise = g.containsAll(HealthConnectSource.EXERCISE),
            hcBody = g.containsAll(HealthConnectSource.BODY),
            hcBg = g.containsAll(HealthConnectSource.BACKGROUND),
            error = tokens.str("err_hc")?.takeIf { it.isNotBlank() }
        )
    }

    fun syncIfStale() {
        if (System.currentTimeMillis() - tokens.long("last_sync_ms") > STALE_MS) sync()
    }

    fun sync() = viewModelScope.launch {
        if (syncing.value) return@launch
        syncing.value = true
        try {
            status.value = SyncManager.syncAll(ctx) { syncStep.value = it }
            lastSyncMs.value = tokens.long("last_sync_ms")
            val detail = status.value.substringAfter("\u2014").trim()
            messages.tryEmit(
                if (detail.contains("\u2717")) ctx.getString(R.string.data_sync_finished_errors, detail)
                else ctx.getString(R.string.data_sync_complete, detail)
            )
        } finally {
            syncing.value = false
            syncStep.value = ""
        }
        refreshConnections()
    }

    /** Imports a workout CSV; ids derive from date + name, so importing the same file twice only updates. */
    fun importWorkoutsCsv(uri: Uri) = viewModelScope.launch {
        val res = try {
            withContext(Dispatchers.IO) { CsvImporter.parse(ctx.contentResolver, uri, ctx) }
        } catch (e: Exception) {
            messages.tryEmit(ctx.getString(R.string.data_csv_import_failed, e.message?.take(100).orEmpty()))
            return@launch
        }
        if (res.workouts.isEmpty()) { messages.tryEmit(res.note); return@launch }
        val existing = dao.csvWorkoutIds().toSet()
        val added = res.workouts.count { it.id !in existing }
        Repo.saveWorkouts(ctx, res.workouts)
        messages.tryEmit(ctx.getString(R.string.data_csv_import_result, added, res.workouts.size - added, res.skipped))
    }

    /** Imports workouts shared from LiftOff (or any app) as text / JSON / CSV. */
    fun importSharedText(text: String) = viewModelScope.launch {
        val msg = try {
            withContext(Dispatchers.IO) { SharedImport.importInto(ctx, text) }
        } catch (e: Exception) {
            ctx.getString(R.string.data_share_import_failed, e.message?.take(100).orEmpty())
        }
        messages.tryEmit(msg)
    }

    /** Imports a shared file (EXTRA_STREAM content URI) as CSV / JSON / plain text. */
    fun importSharedUri(uri: Uri) = viewModelScope.launch {
        val msg = try {
            withContext(Dispatchers.IO) {
                val text = ctx.contentResolver.openInputStream(uri)?.use { ins ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        if (out.size() + n > 4 * 1024 * 1024) error(ctx.getString(R.string.data_file_unreadable))
                        out.write(buf, 0, n)
                    }
                    out.toString("UTF-8")
                } ?: error(ctx.getString(R.string.data_could_not_open_shared_file))
                SharedImport.importInto(ctx, text)
            }
        } catch (e: Exception) {
            ctx.getString(R.string.data_share_import_failed, e.message?.take(100).orEmpty())
        }
        messages.tryEmit(msg)
    }

    // ---- coach: personas, threads, messages ----
    private suspend fun ensureThread(ctxId: String): Long {
        val saved = tokens.long("thread_$ctxId")
        dao.threadById(saved)?.takeIf { it.context == ctxId }?.let { return it.id }
        dao.threadsNow(ctxId).firstOrNull()?.let { return it.id }
        // "New chat" is a DB sentinel that autoTitle compares against; the UI shows a localized title instead.
        return dao.addThread(ChatThread(title = "New chat", createdTs = System.currentTimeMillis(), context = ctxId))
    }

    private fun openContext(c: String) = viewModelScope.launch {
        val id = ensureThread(c)
        tokens.put("thread_$c", id)
        if (coachContext.value == c) activeThread.value = id
    }

    /** Stops a running reply right away; the old job saves its partial answer in its own thread. */
    private fun cancelReply() {
        if (!thinking.value && sendJob?.isActive != true) return
        replyGen++
        sendJob?.cancel()
        thinking.value = false
        streaming.value = null
    }

    fun setCoachContext(c: String) {
        if (coachContext.value == c && activeThread.value != 0L) return
        if (coachContext.value != c) { cancelReply(); activeThread.value = 0L }
        coachContext.value = c
        openContext(c)
    }
    fun selectThread(id: Long) {
        if (id != activeThread.value) cancelReply()
        activeThread.value = id; tokens.put("thread_${coachContext.value}", id)
    }

    fun newChat() = viewModelScope.launch {
        cancelReply()
        val id = dao.addThread(ChatThread(title = "New chat", createdTs = System.currentTimeMillis(), context = coachContext.value))
        activeThread.value = id; tokens.put("thread_${coachContext.value}", id)
    }
    fun renameThread(id: Long, title: String) = viewModelScope.launch { dao.renameThread(id, title.trim().take(40)) }
    fun deleteThread(id: Long) = viewModelScope.launch {
        if (activeThread.value == id) { cancelReply(); sendJob?.join() }
        tokens.put("thread_mem_$id", "")
        dao.deleteChatsOf(id)
        dao.deleteThread(id)
        ChatImageCleanup.cleanup(ctx)
        if (activeThread.value == id) selectThread(ensureThread(coachContext.value))
    }

    fun setStyle(ctxId: String, style: String) {
        chatStyles.value = chatStyles.value + (ctxId to style)
        tokens.put("style_$ctxId", style)
    }
    private fun styleOf(ctxId: String) = chatStyles.value[ctxId] ?: "normal"

    private suspend fun autoTitle(threadId: Long, text: String) {
        val t = dao.threadById(threadId) ?: return
        if (t.title == "New chat") dao.renameThread(threadId, text.replace("\n", " ").trim().take(32).ifBlank { ctx.getString(R.string.data_photo_title) })
    }

    /** Runs one (streamed) assistant turn for the last user message of the thread; [stopReply] cancels it. */
    private fun launchReply(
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

    fun stopReply() { cancelReply() }

    /** Sends a chat message with an optional photo ([image]) or any attached [file] (image, PDF, DOCX, text). */
    fun send(text: String, meal: String? = null, image: Uri? = null, file: Uri? = null, dateOverride: String? = null) {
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
    fun retry(meal: String? = null, dateOverride: String? = null) {
        val ctxId = coachContext.value
        launchReply(ctxId, meal, dateOverride = dateOverride, resolveThread = { activeThread.value }) { thread ->
            // Remove the newest error / stopped bubble, then answer the last user message again.
            dao.recentChat(thread, 8).firstOrNull { it.role == "assistant" }
                ?.takeIf { it.content.startsWith("\u26A0\uFE0F") }?.let { dao.deleteChat(it.id) }
            true
        }
    }

    /** Edit a user message: later messages (the old answer) are removed and a new answer is generated. */
    fun editMessage(m: Chat, newText: String) {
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
    fun regenerate(m: Chat) {
        if (m.role != "assistant") return
        launchReply(m.context, null, resolveThread = { m.threadId }) {
            dao.deleteChatsFrom(m.threadId, m.id)
            ChatImageCleanup.cleanup(ctx)
            tokens.put("thread_mem_${m.threadId}", "")
            true
        }
    }

    fun deleteMessage(m: Chat) = viewModelScope.launch {
        dao.deleteChat(m.id)
        ChatImageCleanup.cleanup(ctx)
        tokens.put("thread_mem_${m.threadId}", "")
    }

    fun loadBriefing() = viewModelScope.launch {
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

    fun generateReport(monthly: Boolean = false) = viewModelScope.launch {
        if (reportLoading.value) return@launch
        reportLoading.value = true
        try {
            val text = if (monthly) coach.monthlyReport() else coach.weeklyReport()
            val start = if (monthly) LocalDate.now().withDayOfMonth(1).toString() else weekStart(LocalDate.now()).toString()
            val kind = if (monthly) "monthly" else "weekly"
            dao.deleteReportByDay(kind, start) // one report per week / month: a new one replaces the old one
            dao.addReport(Report(weekStart = start, createdTs = System.currentTimeMillis(), text = text, kind = kind))
            messages.tryEmit(ctx.getString(if (monthly) R.string.data_monthly_report_ready else R.string.data_weekly_report_ready))
        } catch (e: Exception) {
            messages.tryEmit(coach.friendly(e))
        } finally {
            reportLoading.value = false
        }
    }
    fun deleteReport(id: Long) = viewModelScope.launch { dao.deleteReport(id) }

    // ---- nutrition ----
    fun shiftDay(delta: Int) {
        val d = selectedDate.value.plusDays(delta.toLong())
        selectedDate.value = if (d.isAfter(LocalDate.now())) LocalDate.now() else d
    }
    fun selectDate(d: LocalDate) { selectedDate.value = if (d.isAfter(LocalDate.now())) LocalDate.now() else d }
    fun goToToday() { selectedDate.value = LocalDate.now() }

    fun addFood(
        name: String, kcal: Int, protein: Int, carbs: Int, fat: Int,
        meal: String = suggestedMeal(), date: LocalDate = selectedDate.value, fiber: Int = 0,
        sugar: Int = 0, sodium: Int = 0, grams: Int = 0, planned: Boolean = false
    ) = viewModelScope.launch {
        rememberMeal(meal)
        Repo.addFood(
            ctx,
            Food(
                date = date.toString(), text = name, kcal = kcal, protein = protein, carbs = carbs, fat = fat,
                fiber = fiber, meal = meal, sugar = sugar, sodium = sodium, grams = grams.coerceIn(0, 10000),
                planned = planned
            )
        )
    }

    fun quickAdd(f: Food) = addFood(
        f.text, f.kcal, f.protein, f.carbs, f.fat, suggestedMeal(),
        fiber = f.fiber, sugar = f.sugar, sodium = f.sodium, grams = f.grams
    )
    fun updateFood(f: Food) = viewModelScope.launch { Repo.updateFood(ctx, f) }
    /** Marks a planned entry as eaten (planned=false) or back to planned. */
    fun setFoodPlanned(f: Food, planned: Boolean) = viewModelScope.launch {
        Repo.updateFood(ctx, f.copy(planned = planned))
        messages.tryEmit(ctx.getString(if (planned) R.string.data_food_marked_planned else R.string.data_food_marked_eaten, f.text))
    }
    fun deleteFood(f: Food) = viewModelScope.launch { Repo.deleteFood(ctx, f) }
    fun restoreFood(f: Food) = viewModelScope.launch {
        // An ingredient whose dish no longer exists becomes a normal standalone entry.
        val dishOk = f.dishId <= 0L || dao.dishById(f.dishId) != null
        Repo.addFood(ctx, f.copy(id = 0, hcId = null, dishId = if (dishOk) f.dishId else 0L))
    }

    /** Copies food rows (and their dishes) to [date], optionally into another meal; returns the number of copied rows. */
    private suspend fun copyEntries(entries: List<Food>, date: LocalDate, mealOverride: String? = null, planned: Boolean? = null): Int {
        if (entries.isEmpty()) return 0
        val dishes = runCatching { dao.allDishes() }.getOrDefault(emptyList()).associateBy { it.id }
        val newDishes = HashMap<Long, Long>()
        entries.forEach { f ->
            val targetMeal = mealOverride ?: f.meal
            var dishId = 0L
            if (f.dishId > 0) {
                dishId = newDishes.getOrPut(f.dishId) {
                    val d = dishes[f.dishId]
                    dao.addDish(
                        Dish(
                            date = date.toString(), meal = normalizeMeal(targetMeal) ?: targetMeal,
                            name = d?.name ?: f.text, grams = d?.grams ?: 0,
                            createdTs = System.currentTimeMillis(), recipe = d?.recipe.orEmpty()
                        )
                    )
                }
            }
            Repo.addFood(
                ctx,
                f.copy(id = 0, date = date.toString(), meal = targetMeal, planned = planned ?: f.planned, dishId = dishId, hcId = null)
            )
        }
        return entries.size
    }

    /** Copies one meal of the selected day into another meal (default: same entries, new meal), keeping dishes together. */
    fun copyMeal(entries: List<Food>, toMeal: String) = viewModelScope.launch {
        if (entries.isEmpty()) return@launch
        copyEntries(entries, selectedDate.value, mealOverride = toMeal)
        messages.tryEmit(ctx.getString(R.string.data_copied_items_to, entries.size, mealLabel(ctx, toMeal)))
    }

    fun copyYesterday() = viewModelScope.launch {
        val target = selectedDate.value
        // Only eaten entries are copied; planned entries of the previous day stay planned plans.
        val src = dao.foodOnList(target.minusDays(1).toString()).filter { !it.planned }
        if (src.isEmpty()) { messages.tryEmit(ctx.getString(R.string.data_nothing_previous_day)); return@launch }
        copyEntries(src, target, planned = false)
        messages.tryEmit(ctx.getString(R.string.data_copied_entries, src.size))
    }

    fun saveTargets(
        kcal: Int, protein: Int, carbs: Int, fat: Int,
        fiber: Int = targets.value.fiber, sugar: Int = targets.value.sugar, sodium: Int = targets.value.sodium
    ) {
        val fib = fiber.coerceIn(1, 300); val sug = sugar.coerceIn(1, 500); val sod = sodium.coerceIn(500, 10000)
        tokens.put("t_kcal", kcal.toLong()); tokens.put("t_protein", protein.toLong())
        tokens.put("t_carbs", carbs.toLong()); tokens.put("t_fat", fat.toLong())
        tokens.put("t_fiber", fib.toLong()); tokens.put("t_sugar", sug.toLong()); tokens.put("t_sodium", sod.toLong())
        targets.value = Targets(kcal, protein, carbs, fat, fib, sug, sod)
        viewModelScope.launch { Repo.refreshWidget(ctx) }
    }

    fun saveWeightGoal(kg: Double?) {
        if (kg == null || kg !in 20.0..400.0) { tokens.put("weight_goal", 0L); weightGoal.value = null }
        else { val v = (kg * 10).roundToLong(); tokens.put("weight_goal", v); weightGoal.value = v / 10.0 }
    }

    // intermittent fasting
    fun startFast() = viewModelScope.launch {
        if (dao.activeFastNow() != null) return@launch
        val f = Fast(startTs = System.currentTimeMillis(), goalMin = fastGoalMin.value)
        dao.addFast(f)
        FastReminder.schedule(ctx, f)
        messages.tryEmit(ctx.getString(R.string.data_fast_started))
    }
    fun endFast() = viewModelScope.launch {
        val active = dao.activeFastNow() ?: return@launch
        val now = System.currentTimeMillis()
        dao.endFast(active.id, now)
        FastReminder.cancel(ctx)
        val mins = ((now - active.startTs) / 60000).coerceAtLeast(0)
        val dur = if (mins >= 60) ctx.getString(R.string.data_fast_duration_h, (mins / 60).toInt(), (mins % 60).toInt())
        else ctx.getString(R.string.data_fast_duration_m, mins.toInt())
        messages.tryEmit(ctx.getString(R.string.data_fast_ended, dur))
    }
    fun setFastGoal(min: Int) {
        val v = min.coerceIn(600, 1380)
        tokens.put("fast_goal", v.toLong()); fastGoalMin.value = v
        viewModelScope.launch { dao.activeFastNow()?.let { FastReminder.schedule(ctx, it.copy(goalMin = v)) } }
    }
    fun deleteFast(f: Fast) = viewModelScope.launch { dao.deleteFast(f.id) }

    // quick commands + AI action undo
    /** Routes simple one-line commands ("250 ml water", "weight 82.5") locally without an AI call. */
    fun runQuickCommand(input: String): Boolean {
        val cmd = QuickCommand.parse(input)
        return when (cmd.route) {
            "water" -> {
                viewModelScope.launch {
                    Repo.addWater(ctx, cmd.amount, LocalDate.now().toString())
                    messages.tryEmit(ctx.getString(R.string.data_quick_water_logged, cmd.amount))
                }
                true
            }
            "weight" -> { addWeight(cmd.kgValue, null); true }
            "empty" -> true
            else -> false
        }
    }
    /** Reverses the newest undoable AI action and refreshes all goal/flow state. */
    fun undoLastAiAction() = viewModelScope.launch {
        val msg = ActionUndo.undoLast(ctx, tokens)
        refreshAiActions()
        messages.tryEmit(msg ?: ctx.getString(R.string.data_undo_nothing))
        targets.value = readTargets()
        waterGoal.value = waterGoalMl(ctx); stepGoal.value = stepGoalSteps(ctx)
        sleepGoal.value = sleepGoalMinutes(ctx); workoutGoal.value = workoutGoalSessions(ctx)
        weightGoal.value = readWeightGoal(); fastGoalMin.value = readFastGoal()
        dataEpoch.value++
    }
    fun clearAiActionLog() {
        ActionLog.clear(tokens)
        refreshAiActions()
        messages.tryEmit(ctx.getString(R.string.data_actions_cleared))
    }
    /** Sends a proactive suggestion prompt in the general coach thread. */
    fun askCoach(prompt: String) {
        if (coachContext.value != "general") setCoachContext("general")
        send(prompt)
    }

    // water
    fun addWater(ml: Int) = viewModelScope.launch { Repo.addWater(ctx, ml, selectedDate.value.toString()) }
    /** Quick +water from the Today tab always logs to the real today, whatever day the Nutrition tab shows. */
    fun addWaterToday(ml: Int) = viewModelScope.launch {
        Repo.addWater(ctx, ml, LocalDate.now().toString())
        messages.tryEmit(ctx.getString(R.string.data_water_added, ml))
    }
    fun undoWater() = viewModelScope.launch {
        if (!Repo.undoWater(ctx, selectedDate.value.toString())) messages.tryEmit(ctx.getString(R.string.data_nothing_to_undo))
    }

    /** When the Nutrition tab shows a past day, AI logging from there belongs to that day. */
    private fun viewedDateOverride(): String? =
        selectedDate.value.takeIf { it != LocalDate.now() }?.toString()

    private fun pendingReadyText(list: List<FoodMatch>): String {
        val dishes = list.map { it.dishKey }.filter { it.isNotBlank() }.distinct().size
        val ingredients = ctx.resources.getQuantityString(R.plurals.dish_ingredients_count, list.size, list.size)
        return if (dishes > 0) ctx.resources.getQuantityString(R.plurals.data_coach_dishes_ready, dishes, dishes, ingredients)
        else ctx.resources.getQuantityString(R.plurals.data_coach_items_ready, list.size, list.size)
    }

    // AI photo logging: the AI names <item> products, the app looks them up and shows the confirmation card.
    fun logPhoto(uri: Uri, meal: String? = null) = viewModelScope.launch {
        busy.value = ctx.getString(R.string.data_analysing_meal)
        clearPending(); clearPendingActions()
        try {
            val path = withContext(Dispatchers.IO) { ImageUtil.saveJpeg(ctx, uri) }
            if (path == null) { messages.tryEmit(ctx.getString(R.string.data_could_not_read_photo)); return@launch }
            val thread = ensureThread("nutrition")
            autoTitle(thread, ctx.getString(R.string.data_meal_photo_title))
            val reply = coach.ask(
                "\uD83D\uDCF7 " + ctx.getString(R.string.data_photo_of_meal), "nutrition", thread, meal, imagePath = path,
                style = styleOf("nutrition"), dateOverride = viewedDateOverride(),
                onItems = { items -> setPending(items) },
                onSensitive = { actions -> setPendingActions(actions) }
            )
            val logged = reply?.lines()?.filter { it.startsWith("\u2705") }.orEmpty()
            val pending = pendingItems.value
            messages.tryEmit(
                when {
                    pending != null && pending.isNotEmpty() -> pendingReadyText(pending)
                    logged.isNotEmpty() -> logged.joinToString(" \u00B7 ")
                    reply != null -> ctx.getString(R.string.data_photo_analysed_see_chat)
                    else -> ctx.getString(R.string.data_photo_analysis_failed)
                }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            messages.tryEmit(coach.friendly(e))
        } finally {
            busy.value = null
        }
    }

    // barcode -> Open Food Facts
    fun lookupBarcode(code: String) = viewModelScope.launch {
        busy.value = ctx.getString(R.string.data_looking_up, code)
        try {
            if (!Net.isOnline(ctx)) { messages.tryEmit(ctx.getString(R.string.data_offline_barcode)); return@launch }
            val p = OpenFoodFacts.fetch(code)
            if (p == null) messages.tryEmit(ctx.getString(R.string.data_product_not_found)) else scanned.value = p
        } catch (e: Exception) {
            messages.tryEmit(ctx.getString(R.string.data_lookup_failed, e.message?.take(80).orEmpty()))
        } finally {
            busy.value = null
        }
    }
    fun dismissScan() { scanned.value = null }
    fun isOnline() = Net.isOnline(ctx)
    /** Online name search; empty list when offline or on any error. */
    suspend fun searchFoods(q: String): List<Product> = try {
        if (Net.isOnline(ctx)) OpenFoodFacts.search(q) else emptyList()
    } catch (e: Exception) { emptyList() }

    /** Nutrition label photo -> AI -> result waits in [scanned] for portion confirmation. */
    fun readLabel(uri: Uri) = viewModelScope.launch {
        busy.value = ctx.getString(R.string.data_reading_label)
        var path: String? = null
        try {
            path = withContext(Dispatchers.IO) { ImageUtil.saveJpeg(ctx, uri) }
            if (path == null) { messages.tryEmit(ctx.getString(R.string.data_could_not_read_photo)); return@launch }
            scanned.value = coach.readLabel(path)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            messages.tryEmit(coach.friendly(e))
        } finally {
            // The label photo is only a temporary frame for the AI; do not keep it on disk.
            path?.let { p -> withContext(NonCancellable + Dispatchers.IO) { runCatching { java.io.File(p).delete() } } }
            busy.value = null
        }
    }

    // saved household portions and the last used grams per product
    fun lastGrams(key: String): Int? = lastGramsGet(tokens.str("last_grams"), key)
    fun rememberGrams(key: String, grams: Int) { tokens.put("last_grams", lastGramsPut(tokens.str("last_grams"), key, grams)) }
    fun savePortion(name: String, label: String, grams: Int) = viewModelScope.launch {
        val clean = label.trim().take(24)
        if (clean.isBlank() || grams <= 0) return@launch
        val key = foodKey(name)
        val g = grams.coerceIn(1, 5000)
        val existing = dao.allPortions().firstOrNull { it.foodKey == key && it.label.equals(clean, ignoreCase = true) }
        if (existing != null) dao.restorePortions(listOf(existing.copy(label = clean, grams = g)))
        else dao.addPortion(Portion(foodKey = key, label = clean, grams = g))
    }
    fun deletePortion(p: Portion) = viewModelScope.launch { dao.deletePortion(p.id) }

    // recipe from link or text -> AI
    fun importRecipe(input: String) = viewModelScope.launch {
        if (recipeLoading.value) return@launch
        recipeError.value = null; recipeDraft.value = null; recipeInput.value = null
        val src = input.trim()
        if (RecipeWeb.isUrl(src)) {
            if (!Net.isOnline(ctx)) { recipeError.value = ctx.getString(R.string.data_recipe_offline); return@launch }
        } else if (src.length < 20) {
            recipeError.value = ctx.getString(R.string.data_recipe_too_short); return@launch
        }
        recipeLoading.value = true
        try {
            val text = if (RecipeWeb.isUrl(src)) {
                try {
                    withContext(Dispatchers.IO) { RecipeWeb.fetchText(src) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Page fetch problems (blocked, 404, no recipe text) get a clear, localized message.
                    recipeError.value = ctx.getString(R.string.data_recipe_fetch_failed)
                    return@launch
                }
            } else src
            recipeDraft.value = coach.recipeFromText(text)
            recipeInput.value = text
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recipeError.value = coach.friendly(e)
        } finally {
            recipeLoading.value = false
        }
    }
    fun clearRecipeDraft() { recipeDraft.value = null; recipeError.value = null; recipeInput.value = null }
    fun saveRecipeDraft(d: RecipeDraft) = viewModelScope.launch {
        saveRecipeFull(d.name, d.servings, d.kcal, d.protein, d.carbs, d.fat, d.fiber, input = recipeInput.value)
        recipeDraft.value = null; recipeInput.value = null
    }

    /** Saves a recipe with servings and per-serving values; full recipe text is kept when [input] is given. */
    fun saveRecipeFull(
        name: String, servings: Int, kcal: Int, protein: Int, carbs: Int, fat: Int, fiber: Int, input: String?
    ) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        // Overwriting a recipe with the same name updates the entry instead of adding a duplicate to My foods.
        if (dao.customFoodsNow().none { it.name.equals(name, ignoreCase = true) }) {
            dao.addCustom(CustomFood(name = name, kcal = kcal, protein = protein, carbs = carbs, fat = fat, fiber = fiber))
        }
        val list = recipes.value.filterNot { it.name.equals(name, ignoreCase = true) } + SavedRecipe(
            name = name, servings = servings.coerceIn(1, 50), kcal = kcal, protein = protein, carbs = carbs,
            fat = fat, fiber = fiber, text = input?.trim().orEmpty().take(12_000), createdTs = System.currentTimeMillis()
        )
        tokens.put("recipes_json", recipesPut(list))
        recipes.value = list
        messages.tryEmit(ctx.getString(R.string.data_recipe_saved, name))
    }

    /** Logs [portions] servings of a saved recipe to the selected day. */
    fun logRecipe(r: SavedRecipe, portions: Double = 1.0, meal: String = suggestedMeal(), planned: Boolean = false) {
        val s = r.scaled(portions)
        val label = when {
            portions == 1.0 -> r.name
            portions == 0.5 -> ctx.getString(R.string.data_recipe_half, r.name)
            portions == 2.0 -> ctx.getString(R.string.data_recipe_two, r.name)
            else -> "${r.name} (${portions}x)"
        }
        addFood(label, s.kcal, s.protein, s.carbs, s.fat, meal, fiber = s.fiber, planned = planned)
    }
    fun deleteRecipe(r: SavedRecipe) = viewModelScope.launch {
        val list = recipes.value.filterNot { it.name.equals(r.name, ignoreCase = true) }
        tokens.put("recipes_json", recipesPut(list))
        recipes.value = list
        dao.customFoodsNow().firstOrNull { it.name.equals(r.name, ignoreCase = true) }?.let { dao.deleteCustom(it.id) }
    }

    /** Asks the dietitian for one quick idea that fits what is still open today. */
    fun askCoachIdea(date: LocalDate = selectedDate.value) {
        setCoachContext("nutrition")
        send(
            "Give me one quick, easy snack or meal idea that fits what is still open today (my remaining calories and protein). Give the portion in grams and keep it short.",
            dateOverride = date.takeIf { it != LocalDate.now() }?.toString()
        )
    }

    // ---- weekly meal plan + shopping list ----
    fun openPlan() { planOpen.value = true }
    fun closePlan() { planOpen.value = false }
    fun shiftPlanWeek(delta: Int) { planWeekStart.value = planWeekStart.value.plusWeeks(delta.toLong()) }
    fun planWeekToday() { planWeekStart.value = weekStart(LocalDate.now()) }

    private fun mergeAmount(a: String, b: String): String? {
        val re = Regex("""^(\d+(?:[.,]\d+)?)\s*([A-Za-zÄÖÜäöüß.]*)$""")
        val ma = re.matchEntire(a.trim()) ?: return null
        val mb = re.matchEntire(b.trim()) ?: return null
        if (ma.groupValues[2].lowercase() != mb.groupValues[2].lowercase()) return null
        val va = ma.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val vb = mb.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val sum = va + vb
        val num = if (sum % 1.0 == 0.0) sum.toLong().toString()
        else String.format(java.util.Locale.US, "%.1f", sum).trimEnd('0').trimEnd('.')
        return listOf(num, ma.groupValues[2]).filter { it.isNotBlank() }.joinToString(" ")
    }

    private suspend fun addShoppingFromRecipe(text: String) {
        val parsed = parseRecipeIngredients(text)
        if (parsed.isEmpty()) return
        val open = dao.allShopping().filter { !it.done }.toMutableList()
        val now = System.currentTimeMillis()
        parsed.forEach { ing ->
            val key = ing.name.lowercase()
            val existing = open.firstOrNull { it.name.lowercase() == key }
            if (existing == null) {
                dao.addShopping(ShoppingItem(name = ing.name, amount = ing.amount, createdTs = now, fromPlan = true))
                open += ShoppingItem(id = -1, name = ing.name, amount = ing.amount, createdTs = now, fromPlan = true)
            } else if (existing.id > 0 && ing.amount.isNotBlank()) {
                // Same ingredient and same unit twice (e.g. two recipes with tomatoes): add the amounts together.
                val merged = mergeAmount(existing.amount, ing.amount)
                if (merged != null && merged != existing.amount) {
                    dao.upsertShopping(existing.copy(amount = merged))
                    val idx = open.indexOf(existing)
                    if (idx >= 0) open[idx] = existing.copy(amount = merged)
                }
            }
        }
    }

    /** Adds [portions] servings of a saved recipe to the plan and its ingredients to the shopping list. */
    fun addPlanFromRecipe(r: SavedRecipe, date: LocalDate, meal: String, portions: Double = 1.0) = viewModelScope.launch {
        val s = r.scaled(portions)
        dao.addPlan(
            PlanEntry(
                date = date.toString(), meal = normalizeMeal(meal) ?: meal, name = r.name,
                servingsX100 = (portions * 100).roundToInt(), kcal = s.kcal, protein = s.protein, carbs = s.carbs,
                fat = s.fat, fiber = s.fiber, recipe = r.name, ingredients = r.text
            )
        )
        addShoppingFromRecipe(r.text)
        messages.tryEmit(ctx.getString(R.string.plan_added, r.name))
    }

    /** Adds a food (favorite, recipe or custom entry) to the plan on [date] for [meal]. */
    fun addPlanEntry(
        name: String, kcal: Int, protein: Int, carbs: Int, fat: Int, fiber: Int = 0, grams: Int = 0,
        date: LocalDate, meal: String
    ) = viewModelScope.launch {
        val n = name.trim().take(80)
        if (n.isBlank() || kcal <= 0 && protein <= 0) return@launch
        dao.addPlan(
            PlanEntry(
                date = date.toString(), meal = normalizeMeal(meal) ?: meal, name = n, kcal = kcal.coerceAtLeast(0),
                protein = protein.coerceAtLeast(0), carbs = carbs.coerceAtLeast(0), fat = fat.coerceAtLeast(0),
                fiber = fiber.coerceAtLeast(0), grams = grams.coerceIn(0, 5000)
            )
        )
    }

    fun deletePlanEntry(p: PlanEntry) = viewModelScope.launch { dao.deletePlan(p.id) }

    /** Deletes every plan entry of the shown week. */
    fun clearPlanWeek() = viewModelScope.launch {
        val ws = planWeekStart.value
        val count = dao.planBetween(ws.toString(), ws.plusDays(6).toString()).first().size
        if (count == 0) { messages.tryEmit(ctx.getString(R.string.plan_clear_none)); return@launch }
        dao.deletePlanBetween(ws.toString(), ws.plusDays(6).toString())
        messages.tryEmit(ctx.getString(R.string.plan_clear_done, count))
    }

    /** Copies all entries of the previous week into the shown week (skipping slots that already have an entry). */
    fun copyPreviousPlanWeek() = viewModelScope.launch {
        val ws = planWeekStart.value
        val prev = ws.minusWeeks(1)
        val source = dao.planBetween(prev.toString(), prev.plusDays(6).toString()).first()
        if (source.isEmpty()) { messages.tryEmit(ctx.getString(R.string.plan_copy_none)); return@launch }
        val current = dao.planBetween(ws.toString(), ws.plusDays(6).toString()).first()
        val taken = current.map { it.date to it.meal }.toSet()
        var added = 0
        for (p in source) {
            val d = ws.plusDays(java.time.temporal.ChronoUnit.DAYS.between(prev, LocalDate.parse(p.date)))
            if ((d.toString() to p.meal) in taken) continue
            dao.addPlan(p.copy(id = 0, date = d.toString()))
            added++
        }
        messages.tryEmit(if (added > 0) ctx.getString(R.string.plan_copy_done, added) else ctx.getString(R.string.plan_copy_none))
    }

    /** Moves a planned entry into the diary as eaten on the same date and meal. */
    fun planEntryEaten(p: PlanEntry) = viewModelScope.launch {
        Repo.addFood(
            ctx,
            Food(
                date = p.date, text = p.name, kcal = p.kcal, protein = p.protein, carbs = p.carbs, fat = p.fat,
                fiber = p.fiber, meal = p.meal, grams = p.grams, planned = false
            )
        )
        dao.deletePlan(p.id)
        messages.tryEmit(ctx.getString(R.string.plan_marked_eaten, p.name))
    }

    /** Changes the servings of a plan entry (0.5, 1, 2 ...) and rescales its values. */
    fun updatePlanServings(p: PlanEntry, servings: Double) = viewModelScope.launch {
        val base = p.servingsX100.coerceAtLeast(1)
        val factor = servings / (base / 100.0)
        fun s(v: Int) = (v * factor).roundToInt()
        dao.restorePlan(
            listOf(
                p.copy(
                    servingsX100 = (servings * 100).roundToInt(), kcal = s(p.kcal), protein = s(p.protein),
                    carbs = s(p.carbs), fat = s(p.fat), fiber = s(p.fiber), grams = s(p.grams)
                )
            )
        )
    }

    /** Fills empty lunch and dinner slots of the shown week with recipes (or stops when none exist). */
    fun autoFillPlanWeek() = viewModelScope.launch {
        val ws = planWeekStart.value
        val existing = dao.planBetween(ws.toString(), ws.plusDays(6).toString()).first()
        val today = LocalDate.now()
        val list = recipes.value
        if (list.isEmpty()) { messages.tryEmit(ctx.getString(R.string.plan_autofill_no_recipes)); return@launch }
        var added = 0
        for (i in 0..6) {
            val d = ws.plusDays(i.toLong())
            if (d.isBefore(today)) continue
            val dayEntries = existing.filter { it.date == d.toString() }
            for (meal in listOf("lunch", "dinner")) {
                if (dayEntries.any { it.meal == normalizeMeal(meal) }) continue
                val pick = list[Math.floorMod(d.dayOfYear * 2 + meal.hashCode(), list.size)]
                val s = pick.scaled(1.0)
                dao.addPlan(
                    PlanEntry(
                        date = d.toString(), meal = meal, name = pick.name, servingsX100 = 100, kcal = s.kcal,
                        protein = s.protein, carbs = s.carbs, fat = s.fat, fiber = s.fiber, recipe = pick.name, ingredients = pick.text
                    )
                )
                addShoppingFromRecipe(pick.text)
                added++
            }
        }
        messages.tryEmit(if (added > 0) ctx.getString(R.string.plan_autofill_done, added) else ctx.getString(R.string.plan_autofill_none))
    }

    fun toggleShopping(s: ShoppingItem) = viewModelScope.launch { dao.setShoppingDone(s.id, !s.done) }
    fun addShoppingItem(name: String, amount: String = "") = viewModelScope.launch {
        val n = name.trim().take(60)
        if (n.isBlank()) return@launch
        dao.addShopping(ShoppingItem(name = n, amount = amount.trim().take(20), createdTs = System.currentTimeMillis()))
    }
    fun deleteShoppingItem(s: ShoppingItem) = viewModelScope.launch { dao.deleteShopping(s.id) }
    fun clearDoneShopping() = viewModelScope.launch { dao.clearDoneShopping() }
    /** Removes only the shopping items that were added from the meal plan (keeps hand-added items). */
    fun clearPlanShopping() = viewModelScope.launch {
        dao.clearPlanShopping()
        messages.tryEmit(ctx.getString(R.string.shop_clear_planned_done))
    }
    /** Adds the ingredients of every planned recipe of the shown week to the shopping list. */
    fun fillShoppingFromPlan() = viewModelScope.launch {
        val ws = planWeekStart.value
        val entries = dao.planBetween(ws.toString(), ws.plusDays(6).toString()).first()
        entries.forEach { if (it.ingredients.isNotBlank()) addShoppingFromRecipe(it.ingredients) }
        messages.tryEmit(ctx.getString(R.string.shop_filled_from_plan))
    }

    // ---- AI item confirmation (looked-up products, not guessed calories) ----
    /** Stores the pending list in memory and in the durable queue (so an app restart keeps the card). */
    private fun setPending(list: List<FoodMatch>?) {
        val clean = list?.takeIf { it.isNotEmpty() }
        pendingItems.value = clean
        if (clean == null) {
            PendingFoodStore.clear(tokens)
            PendingFoodNotify.cancel(ctx)
        } else PendingFoodStore.save(tokens, clean)
    }
    /** Clears the card and the durable queue. */
    private fun clearPending() { setPending(null) }
    /** Restores an unconfirmed queue (e.g. from a background AI call) when no card is open yet. */
    private fun loadPendingFromStore() {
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
    fun pendingItemGrams(index: Int, grams: Int) {
        val list = pendingItems.value ?: return
        val m = list.getOrNull(index) ?: return
        setPending(list.toMutableList().also { it[index] = FoodLookup.recalc(m, grams.coerceIn(1, 5000), m.chosen) })
    }
    fun pendingItemChoose(index: Int, candidate: LookupCandidate) {
        val list = pendingItems.value ?: return
        val m = list.getOrNull(index) ?: return
        setPending(list.toMutableList().also { it[index] = FoodLookup.select(m, candidate) })
    }
    fun pendingItemRemove(index: Int) {
        val list = pendingItems.value ?: return
        if (index !in list.indices) return
        setPending(list.toMutableList().also { it.removeAt(index) })
    }
    fun confirmPendingItems() = viewModelScope.launch {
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
    fun dismissPendingItems() { clearPending() }

    // ---- confirmation for destructive AI actions (deletes, clearing done items, ending a fast) ----
    private fun setPendingActions(list: List<PendingAiAction>?) {
        val clean = list?.takeIf { it.isNotEmpty() }
        pendingActions.value = clean
        if (clean == null) PendingAiActionStore.clear(tokens) else PendingAiActionStore.save(tokens, clean)
    }
    private fun clearPendingActions() { setPendingActions(null) }
    fun dismissPendingActions() { clearPendingActions() }
    /** Applies the held-back destructive actions after the user confirmed them. */
    fun confirmPendingActions() = viewModelScope.launch {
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

    // ---- dishes (user-built or AI-logged groups of ingredients) ----
    /** Creates a dish on the selected day with its ingredient rows. */
    fun saveDish(name: String, meal: String, planned: Boolean, ingredients: List<Food>, recipe: String = "") = viewModelScope.launch {
        val items = ingredients.filter { it.text.isNotBlank() }
        if (items.isEmpty()) return@launch
        val date = selectedDate.value.toString()
        val m = normalizeMeal(meal) ?: meal
        rememberMeal(m)
        val dishName = name.trim().take(70).ifBlank { items.first().text.take(70) }
        val dishId = dao.addDish(
            Dish(
                date = date, meal = m, name = dishName, grams = items.sumOf { it.grams.coerceAtLeast(0) },
                createdTs = System.currentTimeMillis(), recipe = recipe
            )
        )
        items.forEach { g ->
            Repo.addFood(ctx, g.copy(id = 0, date = date, meal = m, planned = planned, dishId = dishId, hcId = null))
        }
        messages.tryEmit(ctx.resources.getQuantityString(R.plurals.dish_saved, items.size, dishName, items.size))
    }

    /** Updates a dish (name, meal, planned flag) and its ingredient rows (changed, added and removed ones). */
    fun updateDish(dish: Dish, name: String, meal: String, planned: Boolean, ingredients: List<Food>) = viewModelScope.launch {
        val items = ingredients.filter { it.text.isNotBlank() }
        if (items.isEmpty()) return@launch
        val m = normalizeMeal(meal) ?: meal
        val dishName = name.trim().take(70).ifBlank { dish.name }
        val old = dao.foodsOfDish(dish.id).associateBy { it.id }
        val updated = dish.copy(name = dishName, meal = m, grams = items.sumOf { it.grams.coerceAtLeast(0) })
        // A synthetic dish built from grouped rows may not exist in the dish table yet.
        if (dao.dishById(dish.id) == null) dao.restoreDishes(listOf(updated)) else dao.updateDish(updated)
        items.forEach { g ->
            if (g.id > 0 && old.containsKey(g.id)) {
                Repo.updateFood(ctx, g.copy(date = dish.date, meal = m, planned = planned, dishId = dish.id))
            } else {
                Repo.addFood(ctx, g.copy(id = 0, date = dish.date, meal = m, planned = planned, dishId = dish.id, hcId = null))
            }
        }
        val keep = items.map { it.id }.filter { it > 0 }.toSet()
        old.values.filter { it.id !in keep }.forEach { Repo.deleteFood(ctx, it) }
        messages.tryEmit(ctx.getString(R.string.dish_updated, dishName))
    }

    fun deleteDish(dish: Dish) = viewModelScope.launch {
        val items = dao.foodsOfDish(dish.id)
        items.forEach { Repo.deleteFood(ctx, it) }
        dao.deleteDish(dish.id)
        messages.tryEmit(ctx.getString(R.string.dish_deleted, dish.name))
    }

    fun setDishPlanned(dish: Dish, planned: Boolean) = viewModelScope.launch {
        dao.foodsOfDish(dish.id).forEach { Repo.updateFood(ctx, it.copy(planned = planned)) }
        messages.tryEmit(ctx.getString(if (planned) R.string.dish_marked_planned else R.string.dish_marked_eaten, dish.name))
    }

    /** Copies a dish with all ingredients to [date] (default today) as eaten, optionally in another meal and scaled. */
    fun logDishAgain(dish: Dish, date: LocalDate = LocalDate.now(), meal: String? = null, portions: Double = 1.0) = viewModelScope.launch {
        val items = dao.foodsOfDish(dish.id)
        if (items.isEmpty()) return@launch
        val targetMeal = normalizeMeal(meal) ?: meal ?: dish.meal
        rememberMeal(targetMeal)
        val scaled = items.map { scaleFood(it, portions) }
        copyEntries(scaled, date, mealOverride = targetMeal, planned = false)
        messages.tryEmit(ctx.getString(R.string.dish_logged_again, dish.name))
    }

    /** Saves a logged dish as a reusable recipe (dish totals and its ingredients). */
    fun saveDishAsRecipe(dish: Dish) = viewModelScope.launch {
        val items = dao.foodsOfDish(dish.id)
        if (items.isEmpty()) return@launch
        val t = dishTotals(items)
        val text = items.joinToString("\n") { f ->
            f.text + (if (f.grams > 0) " (${f.grams} g)" else "") + " \u2013 ${f.kcal} kcal"
        }
        saveRecipeFull(dish.name, 1, t.kcal, t.protein, t.carbs, t.fat, t.fiber, input = text)
    }

    /** Looks up a typed ingredient for the dish builder (online, history, remembered products) and returns the best match. */
    fun lookupIngredient(text: String, grams: Int, onResult: (FoodMatch?) -> Unit) {
        viewModelScope.launch {
            val cleaned = text.trim()
            if (cleaned.isBlank()) { onResult(null); return@launch }
            val split = splitAmount(cleaned)
            val g = (if (grams > 0) grams else split?.second ?: 100).coerceIn(1, 5000)
            val q = LookupQuery(desc = (split?.first ?: cleaned).take(80), grams = g)
            val m = runCatching { FoodLookup.resolve(ctx, dao, q, selectedDate.value.toString(), "lunch", false) }.getOrNull()
            onResult(m)
        }
    }

    // ---- training ----
    fun logWorkout(
        name: String, minutes: Int, kcal: Int, notes: String, daysAgo: Int, distanceKm: Double = 0.0,
        exercises: List<WorkoutExercise>? = null
    ) = viewModelScope.launch {
        val nowMs = System.currentTimeMillis()
        val day = LocalDate.now().minusDays(daysAgo.toLong())
        val start = if (daysAgo == 0) nowMs else day.atTime(LocalTime.now().withSecond(0).withNano(0))
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        Repo.addWorkout(
            ctx,
            Workout(
                id = (1L shl 42) + nowMs, date = day.toString(), startTs = start, name = name, type = "Workout",
                durationMin = minutes, distanceKm = distanceKm.coerceIn(0.0, 1000.0), kcal = kcal.toDouble(), avgHr = 0.0,
                description = notes.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("; "), source = "manual"
            ),
            exercises
        )
        messages.tryEmit(ctx.getString(R.string.data_workout_logged))
    }
    fun updateWorkout(w: Workout) = viewModelScope.launch {
        Repo.updateWorkout(ctx, w)
        messages.tryEmit(ctx.getString(R.string.data_workout_updated))
    }
    fun deleteWorkout(w: Workout) = viewModelScope.launch { Repo.deleteWorkout(ctx, w) }
    fun restoreWorkout(w: Workout) = viewModelScope.launch { Repo.restoreWorkout(ctx, w) }

    // ---- workout routines ----
    fun saveRoutine(name: String, items: String) = viewModelScope.launch {
        val clean = items.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        if (name.isBlank() || clean.isBlank()) return@launch
        dao.addRoutine(Routine(name = name.trim().take(60), createdTs = System.currentTimeMillis(), items = clean))
        messages.tryEmit(ctx.getString(R.string.data_routine_saved, name.trim().take(40)))
    }
    fun deleteRoutine(r: Routine) = viewModelScope.launch { dao.deleteRoutine(r.id) }
    fun restoreRoutine(r: Routine) = viewModelScope.launch { dao.restoreRoutines(listOf(r)) }
    /** Renames a routine and replaces its exercise lines. */
    fun updateRoutine(r: Routine, name: String, items: String) = viewModelScope.launch {
        val clean = items.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        if (name.isBlank() || clean.isBlank()) return@launch
        dao.updateRoutine(r.id, name.trim().take(60), clean)
        messages.tryEmit(ctx.getString(R.string.data_routine_saved, name.trim().take(40)))
    }
    /** Adds a copy of a routine under a new name. */
    fun duplicateRoutine(r: Routine) = viewModelScope.launch {
        dao.addRoutine(Routine(name = (r.name + " 2").take(60), createdTs = System.currentTimeMillis(), items = r.items))
        messages.tryEmit(ctx.getString(R.string.data_routine_saved, (r.name + " 2").take(40)))
    }

    // ---- favorites / templates / voice / backup ----
    fun saveFavorite(name: String, kcal: Int, protein: Int, carbs: Int, fat: Int, fiber: Int) = viewModelScope.launch {
        dao.addCustom(CustomFood(name = name, kcal = kcal, protein = protein, carbs = carbs, fat = fat, fiber = fiber))
    }
    fun deleteCustom(c: CustomFood) = viewModelScope.launch { dao.deleteCustom(c.id) }
    fun restoreCustom(c: CustomFood) = viewModelScope.launch { dao.restoreCustom(listOf(c)) }
    fun setCustomFavorite(c: CustomFood, fav: Boolean) = viewModelScope.launch { dao.setCustomFavorite(c.id, fav) }
    fun logCustom(c: CustomFood, meal: String = suggestedMeal()) = addFood(c.name, c.kcal, c.protein, c.carbs, c.fat, meal, fiber = c.fiber)

    fun saveTemplate(name: String, meal: String, entries: List<Food>) = viewModelScope.launch {
        val dishNames = runCatching { dao.allDishes().associate { it.id to it.name } }.getOrDefault(emptyMap())
        dao.addTemplate(MealTemplate(name = name, meal = meal, items = encodeItems(entries, dishNames)))
        messages.tryEmit(ctx.getString(R.string.data_template_saved, name))
    }
    fun applyTemplate(t: MealTemplate) = viewModelScope.launch {
        val date = selectedDate.value.toString()
        val items = decodeTemplate(t.items)
        val dishIds = HashMap<String, Long>()
        items.forEach { (f, dName) ->
            var dishId = 0L
            if (dName.isNotBlank()) {
                dishId = dishIds.getOrPut(dName) {
                    val group = items.filter { it.second == dName }.map { it.first }
                    dao.addDish(
                        Dish(
                            date = date, meal = t.meal, name = dName, grams = group.sumOf { it.grams },
                            createdTs = System.currentTimeMillis()
                        )
                    )
                }
            }
            Repo.addFood(ctx, f.copy(id = 0, date = date, meal = t.meal, dishId = dishId, hcId = null))
        }
        messages.tryEmit(ctx.getString(R.string.data_template_applied, items.size, t.name))
    }
    fun deleteTemplate(t: MealTemplate) = viewModelScope.launch { dao.deleteTemplate(t.id) }
    fun restoreTemplate(t: MealTemplate) = viewModelScope.launch { dao.restoreTemplates(listOf(t)) }

    fun voiceLog(text: String) = viewModelScope.launch {
        busy.value = ctx.getString(R.string.data_voice_logging, text.take(40))
        clearPending(); clearPendingActions()
        try {
            val thread = ensureThread("nutrition")
            autoTitle(thread, text)
            val reply = coach.ask(
                text, "nutrition", thread, null, style = styleOf("nutrition"), dateOverride = viewedDateOverride(),
                onItems = { items -> setPending(items) },
                onSensitive = { actions -> setPendingActions(actions) }
            )
            val logged = reply?.lines()?.filter { it.startsWith("\u2705") }.orEmpty()
            val pending = pendingItems.value
            messages.tryEmit(
                when {
                    pending != null && pending.isNotEmpty() -> pendingReadyText(pending)
                    logged.isNotEmpty() -> logged.joinToString(" \u00B7 ")
                    reply != null -> ctx.getString(R.string.data_voice_heard, text.take(40))
                    else -> ctx.getString(R.string.data_voice_ai_unreachable)
                }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            messages.tryEmit(coach.friendly(e))
        } finally {
            busy.value = null
        }
    }

    /** Writes a backup (ZIP with photos when the target ends in .hcb/.zip, encrypted when a backup password is set). */
    fun exportBackup(uri: Uri) = viewModelScope.launch {
        val msg = try {
            Backup.exportAny(ctx, uri).also {
                // A manual export counts as a backup: clears the "no backup yet" hint on Today and Settings.
                tokens.put("auto_backup_last", System.currentTimeMillis())
                lastBackupMs.value = AutoBackup.lastMs(ctx)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ctx.getString(R.string.data_backup_failed, e.message?.take(100).orEmpty())
        }
        messages.tryEmit(msg)
        lastBackupMs.value = AutoBackup.lastMs(ctx)
    }
    fun setBackupFolder(uri: Uri) {
        try { AutoBackup.setFolder(ctx, uri) } catch (e: Exception) { messages.tryEmit(ctx.getString(R.string.data_backup_failed, e.message?.take(100).orEmpty())) }
        backupFolder.value = tokens.str("backup_tree")
    }
    fun clearBackupFolder() {
        AutoBackup.clearFolder(ctx)
        backupFolder.value = tokens.str("backup_tree")
    }
    fun saveBackupPassword(pw: String) {
        val p = pw.trim()
        tokens.put("backup_pw", p)
        backupPasswordSet.value = p.isNotEmpty()
    }
    /** Called from the restore dialog when the picker selected an encrypted backup. */
    fun submitRestorePassword(pw: String) {
        val p = pendingRestore ?: return
        restoreNeedsPassword.value = false
        restoreBackup(p.first, p.second, pw)
    }
    fun cancelRestorePassword() { pendingRestore = null; restoreNeedsPassword.value = false }
    fun exportFoodCsv(uri: Uri) = viewModelScope.launch {
        messages.tryEmit(try { Backup.exportFoodCsv(ctx, uri) } catch (e: Exception) { ctx.getString(R.string.data_export_failed, e.message?.take(100).orEmpty()) })
    }
    fun exportWorkoutsCsv(uri: Uri) = viewModelScope.launch {
        messages.tryEmit(try { Backup.exportWorkoutsCsv(ctx, uri) } catch (e: Exception) { ctx.getString(R.string.data_export_failed, e.message?.take(100).orEmpty()) })
    }
    fun exportRecipes(uri: Uri) = viewModelScope.launch {
        messages.tryEmit(try { Backup.exportRecipesJson(ctx, uri) } catch (e: Exception) { ctx.getString(R.string.data_export_failed, e.message?.take(100).orEmpty()) })
    }
    fun importRecipes(uri: Uri) = viewModelScope.launch {
        messages.tryEmit(try { Backup.importRecipesJson(ctx, uri) } catch (e: Exception) { ctx.getString(R.string.data_recipe_import_failed, e.message?.take(100).orEmpty()) })
    }
    fun restoreBackup(uri: Uri, replace: Boolean = false, password: String? = null) = viewModelScope.launch {
        var askPassword = false
        val msg = try {
            val userPw = password?.takeIf { it.isNotBlank() } ?: tokens.str("backup_pw")?.takeIf { it.isNotBlank() }
            // Automatic backups on this phone are encrypted with the user password or a device-bound key.
            val localAuto = AutoBackup.isLocal(ctx, uri)
            val result = try {
                Backup.restoreAny(ctx, uri, replace, userPw ?: if (localAuto) AutoBackup.localKey(ctx) else null)
            } catch (e: BackupWrongPassword) {
                if (localAuto && userPw != null) Backup.restoreAny(ctx, uri, replace, AutoBackup.localKey(ctx)) else throw e
            }
            pendingRestore = null
            runCatching { WorkoutSetBackfill.ensure(ctx, force = true) }
            reloadFromTokens()
            if (replace) {
                activeThread.value = 0
                selectThread(ensureThread(coachContext.value))
            }
            // Keep background jobs, notifications and the widget in sync with the restored settings.
            clearPending(); clearPendingActions()
            Reminders.reschedule(ctx)
            ProactiveNotify.schedule(ctx)
            AutoBackup.schedule(ctx)
            if (!tokens.str("watch_folder").isNullOrBlank()) WatchFolder.schedule(ctx) else WatchFolder.cancel(ctx)
            Repo.refreshWidget(ctx)
            dao.activeFastNow()?.let { FastReminder.schedule(ctx, it) } ?: FastReminder.cancel(ctx)
            ChatImageCleanup.cleanup(ctx)
            dataEpoch.value += 1
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: BackupPasswordRequired) {
            pendingRestore = uri to replace
            restoreNeedsPassword.value = true
            askPassword = true
            ""
        } catch (e: BackupWrongPassword) {
            pendingRestore = uri to replace
            restoreNeedsPassword.value = true
            askPassword = true
            ""
        } catch (e: Exception) {
            ctx.getString(R.string.data_restore_failed, e.message?.take(100).orEmpty())
        }
        if (!askPassword) messages.tryEmit(msg)
    }

    /** Deletes every table, setting and local file and shows the onboarding again. */
    fun wipeAllData() = viewModelScope.launch {
        sendJob?.cancel(); sendJob?.join()
        try {
            Backup.wipeAll(ctx, includeBackups = true)
        } catch (e: Exception) {
            messages.tryEmit(ctx.getString(R.string.data_wipe_failed, e.message?.take(100).orEmpty()))
            return@launch
        }
        reloadFromTokens()
        activeThread.value = 0
        clearPending(); clearPendingActions()
        Reminders.reschedule(ctx)
        ProactiveNotify.schedule(ctx)
        AutoBackup.schedule(ctx)
        WatchFolder.cancel(ctx)
        FastReminder.cancel(ctx)
        Repo.refreshWidget(ctx)
        onboarded.value = false
        dataEpoch.value += 1
        messages.tryEmit(ctx.getString(R.string.data_wipe_done))
    }

    private fun reloadFromTokens() {
        onboarded.value = tokens.long("onboarded") == 1L
        themeMode.value = tokens.str("theme_mode")?.takeIf { it in setOf("system", "light", "dark") } ?: "system"
        lastMeal.value = tokens.str("last_meal")?.takeIf { normalizeMeal(it) != null } ?: suggestedMeal()
        briefing.value = if (tokens.str("briefing_date") == LocalDate.now().toString()) tokens.str("briefing_text") else null
        targets.value = readTargets()
        profile.value = tokens.str("profile") ?: ""
        waterGoal.value = waterGoalMl(ctx)
        stepGoal.value = stepGoalSteps(ctx)
        sleepGoal.value = sleepGoalMinutes(ctx)
        heightCm.value = heightCentimeters(ctx)
        workoutGoal.value = workoutGoalSessions(ctx)
        weightGoal.value = readWeightGoal()
        fastGoalMin.value = readFastGoal()
        aiSettings.value = AiConfig.read(ctx)
        autoBackup.value = AutoBackup.enabled(ctx)
        autoBackupKeep.value = AutoBackup.keep(ctx)
        recipes.value = recipesGet(tokens.str("recipes_json"))
        chatStyles.value = listOf("general", "nutrition", "training", "health").associateWith { tokens.str("style_$it") ?: "normal" }
        backupFolder.value = tokens.str("backup_tree")?.takeIf { it.isNotBlank() }
        backupPasswordSet.value = !tokens.str("backup_pw").isNullOrBlank()
        lastBackupMs.value = AutoBackup.lastMs(ctx)
        // Restore and wipe change the token store: refresh the AI action log and coach settings too.
        refreshAiActions()
        coachMode.value = tokens.str("coach_mode")?.takeIf { it in setOf("copilot", "chat") } ?: "copilot"
        autopilot.value = tokens.autopilotMode()
    }

    fun saveAutoBackup(on: Boolean) {
        tokens.put(AutoBackup.KEY, if (on) 1L else 0L)
        autoBackup.value = on
        AutoBackup.schedule(ctx)
    }
    fun saveAutoBackupKeep(n: Int) {
        val v = n.coerceIn(1, 30)
        tokens.put(AutoBackup.KEEP_KEY, v.toLong())
        autoBackupKeep.value = v
    }
    /** Local automatic backup files (newest first) for the "Restore from auto backup" list in Settings. */
    fun localAutoBackups(): List<File> = AutoBackup.listLocal(ctx)
    fun runAutoBackupNow() = viewModelScope.launch {
        messages.tryEmit(
            try {
                AutoBackup.run(ctx).also { lastBackupMs.value = AutoBackup.lastMs(ctx) }
            } catch (e: Exception) {
                ctx.getString(R.string.data_backup_failed, e.message?.take(100).orEmpty())
            }
        )
        lastBackupMs.value = AutoBackup.lastMs(ctx)
    }

    // ---- body ----
    fun addWeight(kg: Double, fatPct: Double?, muscleKg: Double? = null) = viewModelScope.launch {
        dao.upsertBody(listOf(Body(System.currentTimeMillis(), kg, fatPct, muscleKg)))
        messages.tryEmit(ctx.getString(R.string.data_weight_saved))
    }

    /** Saves body measurements in cm (null or <= 0 = not measured); ignores rows without any value. */
    fun addMeasurement(
        date: LocalDate = LocalDate.now(), waist: Double? = null, hip: Double? = null,
        chest: Double? = null, neck: Double? = null, arm: Double? = null
    ) = viewModelScope.launch {
        fun v(x: Double?): Double = x?.takeIf { it.isFinite() && it in 20.0..300.0 } ?: 0.0
        val m = Measurement(
            date = date.toString(),
            ts = if (date == LocalDate.now()) System.currentTimeMillis()
            else date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            waistCm = v(waist), hipCm = v(hip), chestCm = v(chest), neckCm = v(neck), armCm = v(arm)
        )
        if (m.waistCm == 0.0 && m.hipCm == 0.0 && m.chestCm == 0.0 && m.neckCm == 0.0 && m.armCm == 0.0) return@launch
        dao.addMeasurement(m)
        messages.tryEmit(ctx.getString(R.string.data_measurement_saved))
    }
    fun deleteMeasurement(m: Measurement) = viewModelScope.launch { dao.deleteMeasurement(m.id) }

    fun saveProfile(s: String) { profile.value = s; tokens.put("profile", s) }
    /** Clears every chat thread (used by Settings). */
    fun clearChat() = viewModelScope.launch {
        cancelReply(); sendJob?.join()
        dao.allThreads().forEach { runCatching { tokens.put("thread_mem_${it.id}", "") } }
        dao.clearChat()
        dao.clearThreads()
        File(ctx.filesDir, "chat_images").deleteRecursively()
        File(ctx.filesDir, "chat_files").deleteRecursively()
        selectThread(ensureThread(coachContext.value))
    }
}
