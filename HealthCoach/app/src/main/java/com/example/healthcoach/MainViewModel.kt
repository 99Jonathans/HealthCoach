package com.example.healthcoach

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.ai.Coach
import com.example.healthcoach.data.*
import com.example.healthcoach.notify.ProactiveNotify
import com.example.healthcoach.sync.*
import com.example.healthcoach.ui.normalizeAccentId
import com.example.healthcoach.ui.normalizeDesignId
import com.example.healthcoach.ui.normalizeTextContrastId
import com.example.healthcoach.ui.normalizeTextScaleId
import com.example.healthcoach.ui.normalizeThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

data class Connections(
    val hcAvailable: Boolean = false, val hc: Boolean = false, val hcExercise: Boolean = false,
    val hcBody: Boolean = false, val hcBg: Boolean = false,
    val error: String? = null
)

data class Targets(
    val kcal: Int = 0, val protein: Int = 0, val carbs: Int = 0, val fat: Int = 0,
    val fiber: Int = 30, val sugar: Int = 50, val sodium: Int = 2300
)

/** Snackbar message with a one-tap action (e.g. immediate Undo right after a change). */
data class UndoBar(val message: String, val actionLabel: String, val onAction: () -> Unit)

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
    companion object {
        private const val STALE_MS = 15 * 60_000L
        private const val DATA_ISSUES_MIN_GAP_MS = 2_000L
        private const val CHAT_CLEANUP_GAP_MS = 6 * 60 * 60_000L
    }
    /** Last time the data check ran; avoids repeating it on every resume right after a change. */
    internal var lastDataIssuesRefreshMs = 0L
    private var lastChatCleanupMs = 0L
    /** Last time the stale-sync permission check ran, so an unconnected app is not checked on every resume. */
    private var lastSyncCheckMs = 0L

    // applicationContext lives for the whole process; a ViewModel may hold it without leaking an Activity.
    @SuppressLint("StaticFieldLeak")
    internal val ctx: Context = app.applicationContext
    internal val dao = AppDb.get(ctx).dao()
    internal val tokens = Tokens(ctx)
    private val hc = HealthConnectSource(ctx, dao)
    internal val coach = Coach(ctx)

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
    /** Theme choice: "system" | "light" | "dark" | "auto" | "black". */
    val themeMode = MutableStateFlow(normalizeThemeMode(tokens.str("theme_mode")))
    /** Accent color: "jade" | "ocean" | "violet" | "rose" | "sunset" | "graphite" | "system". */
    val themeColor = MutableStateFlow(normalizeAccentId(tokens.str("theme_color")))
    /** Design style: "editorial" | "modern" | "soft". */
    val themeDesign = MutableStateFlow(normalizeDesignId(tokens.str("theme_design")))
    /** Text size: "normal" | "large" | "xlarge". */
    val textScale = MutableStateFlow(normalizeTextScaleId(tokens.str("text_scale")))
    /** Text contrast: "normal" | "high". */
    val textContrast = MutableStateFlow(normalizeTextContrastId(tokens.str("text_contrast")))
    /** Last meal the user logged to (used as the default in portion and product dialogs). */
    val lastMeal = MutableStateFlow(tokens.str("last_meal")?.takeIf { normalizeMeal(it) != null } ?: suggestedMeal())
    /** one-off navigation requests from shortcuts / widget */
    val pendingTab = MutableStateFlow<Int?>(null)
    /** one-off request to open the in-tab AI chat of a persona ("nutrition" | "training" | "health" | "general") */
    val pendingChat = MutableStateFlow<String?>(null)
    val openPhoto = MutableStateFlow(false)
    /** One-off action requests from shortcuts/notifications: "label" opens the label sheet, "water" logs 250 ml. */
    val pendingAction = MutableStateFlow<String?>(null)
    /** In-app update state: newer APK in the rolling GitHub release (silent start check + Settings card). */
    val update = MutableStateFlow(UpdateUi())
    internal var updateLastCheckMs = 0L

    // ---- meal plan, shopping list, backup folder, AI item confirmation ----
    val planOpen = MutableStateFlow(false)
    val planWeekStart = MutableStateFlow(weekStart(LocalDate.now()))
    val planEntries = planWeekStart.flatMapLatest { ws -> dao.planBetween(ws.toString(), ws.plusDays(6).toString()) }.state(emptyList())
    val shopping = dao.shopping().state(emptyList())
    /** Food items the AI resolved; the user confirms them before anything is logged. */
    val pendingItems = MutableStateFlow<List<FoodMatch>?>(null)
    /** Destructive AI actions (deletes, end fast) waiting for the user's confirmation. */
    val pendingActions = MutableStateFlow<List<PendingAiAction>?>(null)
    /** History file import: busy text while reading/AI runs, and the review waiting for overlap choices. */
    val importBusy = MutableStateFlow<String?>(null)
    val importReview = MutableStateFlow<HistoryImport.Review?>(null)
    val backupFolder = MutableStateFlow(tokens.str("backup_tree"))
    val backupPasswordSet = MutableStateFlow(!tokens.str("backup_pw").isNullOrBlank())
    // Read the saved timestamp from Tokens right away; the backup folder listing is refreshed off the main thread.
    val lastBackupMs = MutableStateFlow(tokens.long("auto_backup_last"))
    /** Preview of the backup picked for restore; never changes the database. */
    val restorePreview = MutableStateFlow<RestorePreviewState?>(null)
    internal var restorePreviewJob: Job? = null
    internal var previewRestorePassword: String? = null

    // ---- companion features (focus, data check, minimum day, shortcuts, safety, flags) ----
    val foodShortcuts = MutableStateFlow(FoodShortcuts.load(tokens))
    /** Daily wellbeing check-ins (energy, mood, stress), oldest first. */
    val wellbeing = MutableStateFlow(WellbeingStore.load(tokens))
    val minimumDay = MutableStateFlow(MinimumDayStore.load(tokens))
    val weeklyFocus = MutableStateFlow(WeeklyFocusStore.loadCurrent(tokens))
    val previousFocus = MutableStateFlow(WeeklyFocusStore.loadPrevious(tokens))
    val trainingFlags = MutableStateFlow(TrainingFlags.load(tokens))
    val dataIssues = MutableStateFlow<List<DataIssue>>(emptyList())
    /** Optional local progress photos (filesDir/progress_photos; only inside .hcb backups, encrypted with a backup password). */
    val progressPhotos = dao.progressPhotos().state(emptyList())
    /** Look tab (appearance): profile, face analyses, skin routine habits/diary, hair favorites and AI advice. */
    val lookProfile = MutableStateFlow(LookProfileStore.load(tokens))
    val lookAnalyses = MutableStateFlow(LookAnalysisStore.load(tokens))
    /** Honest AI physique checks from progress photos (newest first, max 8; source photos stay progress photos). */
    val lookPhysique = MutableStateFlow(LookPhysiqueStore.load(tokens))
    val lookHabits = MutableStateFlow(LookHabitStore.load(tokens))
    val lookDiary = MutableStateFlow(SkinDiaryStore.load(tokens))
    val lookFavorites = MutableStateFlow(LookFavoriteStore.load(tokens))
    val lookAdvice = MutableStateFlow(LookAdviceStore.load(tokens))
    val lookCustomSteps = MutableStateFlow(LookCustomStepStore.load(tokens))
    val lookDraft = MutableStateFlow(LookDraftStore.load(tokens))
    /** Saved AI hair try-ons (newest first, max 6; local images under appearance_photos). */
    val lookTryOns = MutableStateFlow(LookTryOnStore.load(tokens))
    /** Saved AI progress previews for face/physique (newest first, max 6; local images under appearance_photos). */
    val lookForecasts = MutableStateFlow(LookForecastStore.load(tokens))
    /** One-time Look intro shown on first open (persisted locally, not in backups). */
    val lookIntroDone = MutableStateFlow(tokens.long("look_intro_done") == 1L)
    /** In-memory Look assistant chat; older messages are dropped, reload/wipe clears it. */
    val lookAiChat = MutableStateFlow<List<LookAiMessage>>(LookAiChatStore.load(tokens))
    /** When on, Look AI messages attach the latest face-check and progress photos (in-memory, off by default). */
    val lookAiSendPhotos = MutableStateFlow(false)
    /** Unsaved skin diary editor text; lives in memory only so leaving the tab does not lose it (cleared on data reload). */
    var lookDiaryDraft: SkinDiaryDraft? = null
    /** "photo" while a draft is saved, "analyze" during face analysis, the advice kind ("hair"/"skin"/"style"), "tryon" or "forecast". */
    val lookBusy = MutableStateFlow<String?>(null)
    /** Last look-tab error (shown inline on the face card and as snackbar). */
    val lookError = MutableStateFlow<String?>(null)
    /** Set when a photo was removed during a Look job; that job removes the file when it finishes. */
    val lookCleanupPending = java.util.concurrent.atomic.AtomicBoolean(false)
    /** Optional structured diet preferences (diet type, allergies, dislikes) for suggestions and the AI prompt. */
    val dietProfile = MutableStateFlow(DietProfileStore.load(tokens))
    /** Optional app lock (device PIN/pattern/password/fingerprint); off by default, never part of backups. */
    val appLock = MutableStateFlow(tokens.long("app_lock") == 1L)
    /** Lock delay after leaving the app in seconds: 0 = immediately, 60 or 300 (only this phone, never in backups). */
    val appLockDelay = MutableStateFlow(tokens.long("app_lock_delay").toInt().takeIf { it in setOf(0, 60, 300) } ?: 0)
    /** Increments on "Lock now" in Settings; the root UI locks when it changes. */
    val lockRequests = MutableStateFlow(0)
    /** Focus items proposed from the last 7 days (empty when this week's focus is already set). */
    val focusSuggestion = MutableStateFlow<List<FocusItem>>(emptyList())

    // ---- coach ----
    /** "copilot" = may propose and execute actions; "chat" = answers only, never writes data. */
    val coachMode = MutableStateFlow(tokens.str("coach_mode")?.takeIf { it in setOf("copilot", "chat") } ?: "copilot")
    /** Local audit log of AI-executed mutations (newest last). */
    val aiActions = MutableStateFlow(ActionLog.list(tokens))
    /** Proactive suggestions: 0 = off, 1 = suggest (default), 2 = suggest + quick actions. */
    val autopilot = MutableStateFlow(tokens.autopilotMode())
    internal fun refreshAiActions() { aiActions.value = ActionLog.list(tokens) }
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
    internal var sendJob: Job? = null
    /** Serializes thread creation: openContext (persona switch) and sending can otherwise create two threads at once. */
    internal val ensureThreadLock = Mutex()
    internal var replyGen = 0

    // ---- nutrition helpers ----
    val busy = MutableStateFlow<String?>(null)       // "Analysing your meal..." overlay
    val scanned = MutableStateFlow<Product?>(null)   // barcode or label result waiting for portion confirmation
    val recipeDraft = MutableStateFlow<RecipeDraft?>(null)
    val recipeLoading = MutableStateFlow(false)
    val recipeError = MutableStateFlow<String?>(null)
    internal var recipeImportJob: Job? = null
    internal var recipeImportGen = 0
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
    /** One-off Snackbars with an immediate action button (Undo right after a change). */
    val undoBars = MutableSharedFlow<UndoBar>(extraBufferCapacity = 8)

    internal fun readTargets() = tokens.readTargets()
    val targets = MutableStateFlow(readTargets())
    /** Today's targets: the protein target is raised on days with a logged workout. */
    val targetsToday = combine(targets, allWorkouts, todayKey) { t, w, day -> t.forTrainingDay(w.any { it.date == day }) }
        .state(readTargets())
    internal fun readWeightGoal(): Double? = tokens.long("weight_goal").takeIf { it in 200..4000 }?.let { it / 10.0 }
    internal fun readFastGoal(): Int = fastGoalMinutes(ctx)

    init {
        syncWeeklyFocus()
        refreshFocusSuggestion()
        // Connections and a stale sync are checked on resume; doing both here too doubled the startup work.
        openContext("general")
        loadPendingFromStore()
        refreshDataIssues()
        // The backup check lists local/SAF folders, so it runs off the main thread.
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { lastBackupMs.value = AutoBackup.lastMs(ctx) }
        }
        // Remove unreferenced face photos left behind by an interrupted save or export.
        viewModelScope.launch(Dispatchers.IO) {
            val draft = lookDraft.value
            runCatching { LookPhotos.cleanup(ctx, tokens, keepExtra = setOf(draft.frontPath, draft.sidePath)) }
        }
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
        val v = normalizeThemeMode(mode)
        tokens.put("theme_mode", v)
        themeMode.value = v
        viewModelScope.launch { Repo.refreshWidget(ctx) }
    }
    fun saveThemeColor(id: String) {
        val v = normalizeAccentId(id)
        tokens.put("theme_color", v)
        themeColor.value = v
        viewModelScope.launch { Repo.refreshWidget(ctx) }
    }
    fun saveThemeDesign(id: String) {
        val v = normalizeDesignId(id)
        tokens.put("theme_design", v)
        themeDesign.value = v
        viewModelScope.launch { Repo.refreshWidget(ctx) }
    }
    fun saveTextScale(id: String) {
        val v = normalizeTextScaleId(id)
        tokens.put("text_scale", v)
        textScale.value = v
        viewModelScope.launch { Repo.refreshWidget(ctx) }
    }
    fun saveTextContrast(id: String) {
        val v = normalizeTextContrastId(id)
        tokens.put("text_contrast", v)
        textContrast.value = v
        viewModelScope.launch { Repo.refreshWidget(ctx) }
    }
    fun saveDietProfile(p: DietProfile) {
        val clean = DietProfileStore.clean(p)
        DietProfileStore.save(tokens, clean)
        dietProfile.value = clean
    }
    fun saveAppLock(on: Boolean) {
        tokens.put("app_lock", if (on) 1L else 0L)
        appLock.value = on
    }
    fun saveAppLockDelay(seconds: Int) {
        val v = seconds.takeIf { it in setOf(0, 60, 300) } ?: 0
        tokens.put("app_lock_delay", v.toLong())
        appLockDelay.value = v
    }
    /** Locks the app immediately on the next frame ("Lock now" in Settings). */
    fun lockNow() { lockRequests.value++ }

    /** Suggests up to two weekly focus items from the last seven days unless this week's focus is set. */
    fun refreshFocusSuggestion(today: LocalDate = LocalDate.now()) = viewModelScope.launch {
        val week = weekStart(today).toString()
        val cur = weeklyFocus.value
        if (cur != null && cur.weekStart == week && cur.items.isNotEmpty()) {
            focusSuggestion.value = emptyList()
            return@launch
        }
        val from = today.minusDays(6).toString()
        val items = runCatching {
            proposeWeeklyFocus(
                today, dao.dailySince(from), dao.allWorkoutsList(), dao.foodSince(from), dao.waterSince(from),
                readTargets(), waterGoal.value, sleepGoal.value.toLong(), workoutGoal.value, stepGoal.value
            )
        }.getOrDefault(emptyList())
        focusSuggestion.value = if (cur != null && cur.weekStart == week) emptyList() else items.take(2)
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
    fun requestChat(context: String) { pendingChat.value = context }
    fun consumeChat() { pendingChat.value = null }
    fun requestPhoto() { openPhoto.value = true }
    fun consumePhoto() { openPhoto.value = false }
    fun requestAction(a: String) { pendingAction.value = a }
    fun consumeAction() { pendingAction.value = null }

    // ---- AI settings ----
    fun saveAiSettings(key: String, baseUrl: String, model: String, imageModel: String? = null) {
        // An empty key field keeps the previously stored own key ("Reset to build defaults" clears it).
        val effectiveKey = if (key.isBlank()) tokens.str("ai_key").orEmpty() else key
        AiConfig.save(ctx, effectiveKey, baseUrl, model, imageModel)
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
        refreshFocusSuggestion()
    }
    fun saveStepGoal(steps: Int) {
        val v = steps.coerceIn(1000, 50000)
        tokens.put("step_goal", v.toLong()); stepGoal.value = v
        viewModelScope.launch { Repo.refreshWidget(ctx) }
        refreshFocusSuggestion()
    }
    fun saveSleepGoal(min: Int) {
        val v = min.coerceIn(300, 720)
        tokens.put("sleep_goal", v.toLong()); sleepGoal.value = v
        // The home widget shows readiness against the sleep goal.
        viewModelScope.launch { Repo.refreshWidget(ctx) }
        refreshFocusSuggestion()
    }
    fun saveHeight(cm: Int?) {
        if (cm == null || cm !in 100..250) { tokens.put("height_cm", 0L); heightCm.value = null }
        else { tokens.put("height_cm", cm.toLong()); heightCm.value = cm }
        viewModelScope.launch { Repo.refreshWidget(ctx) }
    }
    fun saveWorkoutGoal(perWeek: Int) {
        val v = perWeek.coerceIn(1, 14)
        tokens.put("workout_goal", v.toLong()); workoutGoal.value = v
        refreshFocusSuggestion()
    }

    /** Adds water to [date] and shows one snackbar with an immediate Undo. */
    fun addWaterUndoable(ml: Int, date: String = LocalDate.now().toString()) = viewModelScope.launch {
        // Undo targets the exact row that was added, not just the newest water row of the day.
        val id = Repo.addWater(ctx, ml, date)
        undoBars.tryEmit(UndoBar(ctx.getString(R.string.data_water_added, ml), ctx.getString(R.string.common_undo)) {
            viewModelScope.launch { Repo.undoWaterById(ctx, id) }
        })
    }

    /** Saves a locally built doctor/dietitian summary as a report in the reports list. */
    fun saveClinicianReport(text: String, days: Int) = viewModelScope.launch {
        if (text.isBlank()) return@launch
        val today = LocalDate.now()
        val from = today.minusDays((days.coerceIn(1, 365) - 1).toLong()).toString()
        // Saving again replaces today's summary (same or another range) and yesterday's duplicate instead of
        // stacking overlapping doctor reports; older reports stay in the history.
        val yesterdayStartTs = today.minusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        dao.deleteReportsSince("clinician", yesterdayStartTs)
        dao.deleteReportByDay("clinician", from)
        dao.addReport(Report(weekStart = from, createdTs = System.currentTimeMillis(), text = text, kind = "clinician"))
        messages.tryEmit(ctx.getString(R.string.t2_doctor_report_saved))
    }

    /** Called from MainActivity.onResume and its minute ticker (new day while the app stayed alive). */
    fun onResumed() {
        refreshToday()
        loadPendingFromStore()
        val now = System.currentTimeMillis()
        if (now - lastDataIssuesRefreshMs > DATA_ISSUES_MIN_GAP_MS) refreshDataIssues()
        // Orphaned chat images are only cleaned every few hours, not on every resume.
        if (now - lastChatCleanupMs > CHAT_CLEANUP_GAP_MS) {
            lastChatCleanupMs = now
            viewModelScope.launch(Dispatchers.IO) { ChatImageCleanup.cleanup(ctx) }
        }
    }

    /**
     * Moves the day-dependent flows to [now] when the date changed in the foreground. When the Nutrition
     * tab was showing the old "today", it follows the new day; a past day chosen by the user stays.
     */
    internal fun refreshToday(now: LocalDate = LocalDate.now()) {
        // Roll over before the first read and on every resume, including a cold start on Monday.
        syncWeeklyFocus(now)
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
            // The nutrition chat starts fresh every day; a chat left open follows the new day.
            if (coachContext.value == "nutrition") openContext("nutrition")
            refreshDataIssues()
            refreshFocusSuggestion(now)
        }
        if (selectedDate.value.isAfter(now)) selectedDate.value = now
    }

    fun refreshConnections() = viewModelScope.launch {
        val g = runCatching { hc.granted() }.getOrDefault(emptySet())
        connections.value = Connections(
            // Connected as soon as any usable data type is allowed (partial permissions are supported).
            hcAvailable = hc.available(), hc = g.any { it in HealthConnectSource.CORE && it !in HealthConnectSource.HISTORY },
            hcExercise = g.containsAll(HealthConnectSource.EXERCISE),
            hcBody = g.containsAll(HealthConnectSource.BODY),
            hcBg = g.containsAll(HealthConnectSource.BACKGROUND),
            error = tokens.str("err_hc")?.takeIf { it.isNotBlank() }
        )
        // Background syncs (SyncWorker) write these tokens; refresh the UI state on every resume too.
        status.value = tokens.str("last_sync") ?: ctx.getString(R.string.data_not_synced_yet)
        lastSyncMs.value = tokens.long("last_sync_ms")
    }

    fun syncIfStale() {
        val now = System.currentTimeMillis()
        if (now - tokens.long("last_sync_ms") <= STALE_MS) return
        // Skip the Health Connect permission check for a while after it found no connection, so
        // resuming the app without Health Connect does no repeated provider calls.
        if (now - lastSyncCheckMs < STALE_MS) return
        lastSyncCheckMs = now
        viewModelScope.launch {
            val g = runCatching { hc.granted() }.getOrDefault(emptySet())
            val connected = g.any { it in HealthConnectSource.CORE && it !in HealthConnectSource.HISTORY }
            if (connected && System.currentTimeMillis() - tokens.long("last_sync_ms") > STALE_MS) sync()
        }
    }

    /** Set when another sync is requested while one runs; one re-run follows. */
    internal var pendingSync = false

    fun sync() {
        if (syncing.value) { pendingSync = true; return }
        viewModelScope.launch {
            syncing.value = true
            try {
                val syncResult = try {
                    SyncManager.syncAll(ctx) { syncStep.value = it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val reason = e.message?.take(160) ?: "sync failed"
                    tokens.put("err_hc", reason)
                    ctx.getString(R.string.data_sync_finished_errors, reason)
                }
                status.value = syncResult
                lastSyncMs.value = tokens.long("last_sync_ms")
                val detail = status.value.substringAfter("\u2014").trim()
                val err = tokens.str("err_hc")?.takeIf { it.isNotBlank() }
                messages.tryEmit(
                    if (err != null || detail.contains("\u2717")) ctx.getString(R.string.data_sync_finished_errors, err ?: detail)
                    else ctx.getString(R.string.data_sync_complete, detail)
                )
            } finally {
                syncing.value = false
                syncStep.value = ""
            }
            refreshConnections()
            // A source change requested during the run is applied right after it, not dropped.
            if (pendingSync) { pendingSync = false; sync() }
        }
    }

    /** Keeps one local import-history entry for a shared file/text import (counts really written). */
    private fun recordSharedImport(name: String, s: SharedImport.ImportSummary) {
        if (s.kind.isBlank() || (s.added <= 0 && s.updated <= 0)) return
        ImportHistoryStore.record(ctx, name, s.kind, s.added, s.updated, 0)
    }

    /** Imports workouts shared from LiftOff (or any app) as text / JSON / CSV. */
    fun importSharedText(text: String) = viewModelScope.launch {
        val msg = try {
            val summary = withContext(Dispatchers.IO) { SharedImport.importSummary(ctx, text) }
            recordSharedImport(ctx.getString(R.string.fc_core_shared_text), summary)
            summary.message
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ctx.getString(R.string.data_share_import_failed, e.message?.take(100).orEmpty())
        }
        refreshDataIssues()
        messages.tryEmit(msg)
    }

    /** Imports a shared file (EXTRA_STREAM content URI) as CSV / JSON / plain text. */
    fun importSharedUri(uri: Uri) = viewModelScope.launch {
        val msg = try {
            val (name, summary) = withContext(Dispatchers.IO) {
                val displayName = FileUtil.displayName(ctx, uri)
                // Encoding-aware read (UTF-8/UTF-16/Windows-1252), so shared CSV files from Excel keep their umlauts.
                val text = CsvText.read(ctx.contentResolver, uri, 4 * 1024 * 1024)
                    ?: error(ctx.getString(R.string.data_could_not_open_shared_file))
                displayName to SharedImport.importSummary(ctx, text)
            }
            recordSharedImport(name, summary)
            summary.message
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ctx.getString(R.string.data_share_import_failed, e.message?.take(100).orEmpty())
        }
        refreshDataIssues()
        messages.tryEmit(msg)
    }

    /** Saves today's wellbeing check-in (energy, mood, stress 1..5) and refreshes the Today card. */
    fun saveWellbeing(energy: Int, mood: Int, stress: Int) {
        wellbeing.value = WellbeingStore.save(tokens, energy, mood, stress)
        messages.tryEmit(ctx.getString(R.string.wb_saved))
    }

    // ---- body ----
    fun addWeight(kg: Double, fatPct: Double?, muscleKg: Double? = null) = viewModelScope.launch {
        dao.upsertBody(listOf(Body(System.currentTimeMillis(), kg, fatPct, muscleKg)))
        refreshDataIssues()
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
        // Cards waiting for confirmation belong to the deleted chats and must not be confirmable later.
        clearPending(); clearPendingActions()
        dao.allThreads().forEach {
            runCatching {
                tokens.put("thread_mem_${it.id}", "")
                tokens.put("thread_mem_reset_${it.id}", 0L)
            }
        }
        dao.clearChat()
        dao.clearThreads()
        // Deleting attachment folders can take a while with many files: never on the main thread.
        withContext(Dispatchers.IO) {
            File(ctx.filesDir, "chat_images").deleteRecursively()
            File(ctx.filesDir, "chat_files").deleteRecursively()
        }
        selectThread(ensureThread(coachContext.value))
    }
}
