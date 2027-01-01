package com.example.healthcoach.ui

import android.app.KeyguardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Restaurant
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.AppLanguage
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.autoCheckUpdate
import com.example.healthcoach.checkUpdateOnResume
import com.example.healthcoach.cancelHistoryImport
import com.example.healthcoach.closePlan
import com.example.healthcoach.openPlan
import com.example.healthcoach.setCoachContext
import com.example.healthcoach.notify.RestTimer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import java.time.LocalTime

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val dayHandler = Handler(Looper.getMainLooper())
    /** Intent that arrived while the app lock was closed; handled right after a successful unlock. */
    private var pendingLockedIntent: android.content.Intent? = null
    /** Foreground day rollover: refreshes Today/Nutrition exactly at midnight without leaving the app. */
    private val dayTick = object : Runnable {
        override fun run() {
            vm.refreshToday()
            scheduleDayTick()
        }
    }

    private fun scheduleDayTick() {
        dayHandler.removeCallbacks(dayTick)
        val now = java.time.ZonedDateTime.now()
        val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        val waitMs = java.time.Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1_000L) + 500L
        dayHandler.postDelayed(dayTick, waitMs)
    }

    // System UI we start ourselves (pickers, Health Connect, share sheet, settings) must not trigger the lock.
    private fun markExternalUiStarted() {
        AppLockSession.externalUiDepth++
        AppLockSession.skipLockOnce = true
        AppLockSession.lastExternalAtMs = System.currentTimeMillis()
    }

    // The flag is only set after a successful launch, so a failed launch can never leave the lock skipped.
    override fun startActivity(intent: android.content.Intent, options: Bundle?) {
        val launched = runCatching { super.startActivity(intent, options) }.isSuccess
        if (launched) markExternalUiStarted()
    }

    override fun startActivityForResult(intent: android.content.Intent, requestCode: Int, options: Bundle?) {
        val launched = runCatching { super.startActivityForResult(intent, requestCode, options) }.isSuccess
        if (launched) markExternalUiStarted()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        if (AppLockSession.externalUiDepth > 0) AppLockSession.externalUiDepth--
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun attachBaseContext(newBase: Context) {
        // Applies the in-app language choice (Tokens 'app_lang') on every Android version.
        super.attachBaseContext(runCatching { AppLanguage.wrap(newBase) }.getOrDefault(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Follow the system light/dark mode: dark background -> light icons, light background -> dark icons.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        handleIntent(intent)
        vm.autoCheckUpdate()
        setContent {
            val mode by vm.themeMode.collectAsStateWithLifecycle()
            val accent by vm.themeColor.collectAsStateWithLifecycle()
            val design by vm.themeDesign.collectAsStateWithLifecycle()
            val textScale by vm.textScale.collectAsStateWithLifecycle()
            val contrast by vm.textContrast.collectAsStateWithLifecycle()
            // "Auto" (dark 20:00-07:00) ticks only at the next switch (07:00 or 20:00) while in the foreground.
            val autoMode = mode == "auto"
            var clock by remember(autoMode) { mutableStateOf(LocalTime.now()) }
            LaunchedEffect(autoMode) {
                clock = LocalTime.now()
                if (!autoMode) return@LaunchedEffect
                while (true) {
                    delay(msUntilNextAutoThemeSwitch(LocalTime.now()) + 250L)
                    clock = LocalTime.now()
                }
            }
            val dark = themeIsDark(mode, androidx.compose.foundation.isSystemInDarkTheme(), clock.hour * 60 + clock.minute)
            // Status and navigation bar icons follow the in-app theme choice, not only the system theme.
            androidx.compose.runtime.SideEffect {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                )
            }
            AppTheme(
                darkTheme = dark, accentId = accent, designId = design, mode = mode,
                textScale = textScale, highContrast = contrast == "high"
            ) { Root(vm) }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** Reads shared URIs defensively: senders use Uri, ArrayList<Uri>, arrays or ClipData. */
    private fun sharedUris(intent: android.content.Intent): List<android.net.Uri> {
        val out = LinkedHashSet<android.net.Uri>()
        fun collect(value: Any?) {
            when (value) {
                is android.net.Uri -> out += value
                is Iterable<*> -> value.forEach { collect(it) }
                is Array<*> -> value.forEach { collect(it) }
            }
        }
        runCatching { collect(intent.extras?.get(android.content.Intent.EXTRA_STREAM)) }
        runCatching {
            val clip = intent.clipData
            if (clip != null) for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { out += it }
        }
        return out.toList()
    }

    /** Handles share targets (LiftOff text/JSON/CSV), app shortcuts and widget actions. */
    private fun handleIntent(intent: android.content.Intent?) {
        intent ?: return
        // While the app lock is on, keep shortcuts/share intents until the user unlocked the app.
        val lockActive = runCatching { vm.appLock.value }.getOrDefault(false) && runCatching {
            (getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isDeviceSecure == true
        }.getOrDefault(false)
        if (lockActive && !AppLockSession.unlocked) {
            pendingLockedIntent = android.content.Intent(intent)
            return
        }
        when (intent.action) {
            android.content.Intent.ACTION_SEND, android.content.Intent.ACTION_SEND_MULTIPLE -> {
                val text = runCatching { intent.getStringExtra(android.content.Intent.EXTRA_TEXT) }.getOrNull()
                val streams = sharedUris(intent)
                if (streams.isNotEmpty()) {
                    streams.forEach { vm.importSharedUri(it) }
                } else if (!text.isNullOrBlank()) {
                    vm.importSharedText(text)
                }
                // Consume the intent so a rotation/recreation does not import the same share again.
                intent.action = null
                intent.removeExtra(android.content.Intent.EXTRA_TEXT)
                intent.removeExtra(android.content.Intent.EXTRA_STREAM)
                intent.removeExtra(android.content.Intent.EXTRA_TITLE)
                return
            }
            else -> {
                if (runCatching { intent.getBooleanExtra("open_photo", false) }.getOrDefault(false)) {
                    vm.requestPhoto()
                    vm.requestTab(1)
                }
                runCatching { intent.getStringExtra("action") }.getOrNull()?.takeIf { it.isNotBlank() }?.let {
                    if (it == "plan") vm.openPlan() else vm.requestAction(it)
                }
                val persona = runCatching { intent.getStringExtra("persona") }.getOrNull()?.takeIf { it in TAB_PERSONAS }
                if (persona != null) {
                    // Open the tab of that persona and its chat (general chat lives in the Coach tab).
                    vm.requestChat(persona)
                } else if (intent.hasExtra("tab")) {
                    val tab = runCatching { intent.getIntExtra("tab", 0) }.getOrDefault(0)
                        .coerceIn(0, TABS.lastIndex)
                    vm.requestTab(tab)
                }
            }
        }
        // Only widget/notification extras are consumed here.
        intent.removeExtra("open_photo")
        intent.removeExtra("action")
        intent.removeExtra("tab")
        intent.removeExtra("persona")
    }

    /** Called from the lock screen after a successful unlock: runs an intent that waited while locked. */
    fun onAppUnlocked() {
        val pending = pendingLockedIntent ?: return
        pendingLockedIntent = null
        handleIntent(pending)
    }

    override fun onResume() {
        super.onResume()
        vm.onResumed()
        vm.checkUpdateOnResume()
        vm.refreshConnections()
        vm.syncIfStale()
        scheduleDayTick()
    }

    override fun onPause() {
        super.onPause()
        dayHandler.removeCallbacks(dayTick)
    }
}

/** Milliseconds until the next automatic theme switch: 07:00 (light) or 20:00 (dark). */
internal fun msUntilNextAutoThemeSwitch(now: LocalTime): Long {
    val minute = now.hour * 60 + now.minute
    val nextMinute = when {
        minute >= AUTO_DARK_END_MINUTE && minute < AUTO_DARK_START_MINUTE -> AUTO_DARK_START_MINUTE
        minute < AUTO_DARK_END_MINUTE -> AUTO_DARK_END_MINUTE
        else -> AUTO_DARK_START_MINUTE + 24 * 60
    }
    val nowMs = minute * 60_000L + now.second * 1000L + now.nano / 1_000_000L
    return (nextMinute * 60_000L - nowMs).coerceAtLeast(1_000L)
}

private class TabDef(val key: String, @StringRes val labelRes: Int, val icon: ImageVector)

private val TABS = listOf(
    TabDef("today", R.string.ui_tab_today, Icons.Filled.Home),
    TabDef("nutrition", R.string.ui_tab_nutrition, Icons.Filled.Restaurant),
    TabDef("training", R.string.ui_tab_training, Icons.Filled.FitnessCenter),
    TabDef("health", R.string.ui_tab_health, Icons.Filled.Favorite),
    TabDef("look", R.string.ui_tab_look, Icons.Filled.Face),
    TabDef("coach", R.string.ui_tab_coach, Icons.Filled.AutoAwesome)
)

private const val TAB_COACH = 5
private val TAB_PERSONAS = listOf("general", "nutrition", "training", "health")

/** The hosting Activity behind a (possibly wrapped) Compose context. */
private tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Tab of a persona chat: dietitian = Nutrition, trainer = Training, sleep coach = Health, general = Coach. */
private fun tabForPersona(context: String): Int = when (context) {
    "nutrition" -> 1
    "training" -> 2
    "health" -> 3
    else -> TAB_COACH
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Root(vm: MainViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    /** True while the persona chat of Nutrition/Training/Health is open as an overlay inside its tab. */
    var tabChat by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    /** True when the user reopens the Look intro after it was already completed. */
    var showLookIntro by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val haptic = LocalHapticFeedback.current
    val ctx = LocalContext.current
    // While the keyboard is open the bottom bar hides and its space goes to the chat history and input.
    val imeVisible = WindowInsets.isImeVisible
    val onboarded by vm.onboarded.collectAsStateWithLifecycle()
    val lookIntroDone by vm.lookIntroDone.collectAsStateWithLifecycle()
    val pendingTab by vm.pendingTab.collectAsStateWithLifecycle()
    val pendingChat by vm.pendingChat.collectAsStateWithLifecycle()
    val planOpen by vm.planOpen.collectAsStateWithLifecycle()
    val pendingItems by vm.pendingItems.collectAsStateWithLifecycle()
    val pendingActions by vm.pendingActions.collectAsStateWithLifecycle()
    val importBusy by vm.importBusy.collectAsStateWithLifecycle()
    val importReview by vm.importReview.collectAsStateWithLifecycle()
    val lockOn by vm.appLock.collectAsStateWithLifecycle()
    val lockDelay by vm.appLockDelay.collectAsStateWithLifecycle()
    val lockReq by vm.lockRequests.collectAsStateWithLifecycle()

    LaunchedEffect(pendingTab) {
        pendingTab?.let { tab = it.coerceIn(0, TABS.lastIndex); tabChat = false; showSettings = false; showLookIntro = false; vm.consumeTab() }
    }
    LaunchedEffect(pendingChat) {
        pendingChat?.let { c ->
            tab = tabForPersona(c)
            tabChat = c != "general"
            showSettings = false
            vm.setCoachContext(c)
            vm.consumeChat()
        }
    }
    // After a wipe or a replayed intro, finish on the Today tab, not on the old Settings screen.
    LaunchedEffect(onboarded) { if (!onboarded) { showSettings = false; tabChat = false; showLookIntro = false; tab = 0 } }
    // Every tab has exactly one AI persona: Today = general coach inline, Nutrition = dietitian,
    // Training = trainer, Health = sleep coach, Coach = general chat only.
    LaunchedEffect(tab, showSettings) {
        if (!showSettings) {
            val c = when (tab) { 1 -> "nutrition"; 2 -> "training"; 3 -> "health"; else -> "general" }
            if (vm.coachContext.value != c || vm.activeThread.value == 0L) vm.setCoachContext(c)
        }
    }

    // App-wide snackbar: sync results, import results, errors ... (works on every tab)
    LaunchedEffect(Unit) { vm.messages.collectLatest { snackbar.showSnackbar(it) } }
    // Immediate undo at the point of change: snackbars from AI actions, confirmed food and imports offer Undo.
    LaunchedEffect(Unit) {
        vm.undoBars.collectLatest { bar ->
            val res = snackbar.showSnackbar(bar.message, actionLabel = bar.actionLabel, duration = SnackbarDuration.Long)
            if (res == SnackbarResult.ActionPerformed) bar.onAction()
        }
    }
    // Rest-done feedback also works when the user switched to another tab while the timer was running.
    LaunchedEffect(Unit) {
        RestTimer.done.collect {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            vm.say(ctx.getString(R.string.train_rest_done))
        }
    }

    // ---- optional app lock: device PIN, pattern, password or fingerprint (off by default) ----
    val keyguard = remember { ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager }
    var canLock by remember { mutableStateOf(runCatching { keyguard?.isDeviceSecure == true }.getOrDefault(false)) }
    // A device lock set while the app is open must arm the app lock without an activity restart.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canLock = runCatching { keyguard?.isDeviceSecure == true }.getOrDefault(false)
    }
    // Unlock state lives in the process (survives rotation, never a cold start after process death).
    var unlocked by remember(lockOn, canLock) { mutableStateOf(!lockOn || !canLock || AppLockSession.unlocked) }
    fun setUnlocked(v: Boolean) { unlocked = v; AppLockSession.unlocked = v }
    var unlocking by remember { mutableStateOf(false) }
    // Time the app went to the background (0 = in foreground), used for the lock delay.
    var leftAtMs by remember { mutableLongStateOf(0L) }
    val unlockLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        unlocking = false
        // Returning from the credential prompt is never a background absence that locks again.
        AppLockSession.credentialPrompt = false
        AppLockSession.externalUiDepth = 0
        AppLockSession.skipLockOnce = false
        AppLockSession.externalSinceMs = 0L
        if (r.resultCode == android.app.Activity.RESULT_OK) { setUnlocked(true); leftAtMs = 0L }
    }
    fun askUnlock() {
        if (unlocked || unlocking) return
        val intent = runCatching {
            keyguard?.createConfirmDeviceCredentialIntent(
                ctx.getString(R.string.app_lock_unlock_title), ctx.getString(R.string.app_lock_unlock_text)
            )
        }.getOrNull()
        if (intent == null) {
            vm.say(ctx.getString(R.string.app_lock_failed))
            // Without a usable device credential the user must not be locked out of their own data.
            setUnlocked(true)
            return
        }
        unlocking = true
        AppLockSession.credentialPrompt = true
        runCatching { unlockLauncher.launch(intent) }.onFailure {
            unlocking = false
            AppLockSession.credentialPrompt = false
            vm.say(ctx.getString(R.string.app_lock_failed))
        }
    }
    // Only the "Unlock" button on the lock screen starts the device credential prompt. Never start it
    // automatically on resume, so cancelling the prompt does not open it again in a loop.
    LaunchedEffect(lockReq) {
        if (lockReq > 0 && lockOn && canLock) { setUnlocked(false); unlocking = false }
    }
    // Turning the app lock off (or having no device lock) never keeps the UI locked.
    LaunchedEffect(lockOn, canLock) {
        if (!lockOn || !canLock) { setUnlocked(true); unlocking = false }
    }
    val hostActivity = remember(ctx) { ctx.findActivity() }
    // Process shortcuts/share intents that arrived while the lock screen was showing.
    LaunchedEffect(unlocked) {
        if (unlocked) (hostActivity as? MainActivity)?.onAppUnlocked()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        // The system credential prompt is part of unlocking, not a trip to the background.
        if (AppLockSession.credentialPrompt) return@LifecycleEventEffect
        // A rotation recreates the activity; only a real trip to the background counts.
        if (lockOn && hostActivity?.isChangingConfigurations != true) {
            val now = System.currentTimeMillis()
            // Returning from a system picker, the share sheet, Health Connect or settings must not lock.
            // Only a recent, successful external launch counts (a stale flag never skips the lock).
            val recentExternal = AppLockSession.externalUiDepth > 0 &&
                now - AppLockSession.lastExternalAtMs < 15_000L
            if (recentExternal) {
                if (AppLockSession.externalSinceMs == 0L) AppLockSession.externalSinceMs = now
            } else {
                AppLockSession.externalUiDepth = 0; AppLockSession.skipLockOnce = false
                leftAtMs = now
                if (lockDelay <= 0) setUnlocked(false)
            }
            // `unlocking` stays while the system credential screen is open: it also stops this activity.
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        // Coming back from the unlock prompt is handled by its launcher callback; never lock here.
        if (AppLockSession.credentialPrompt) {
            AppLockSession.credentialPrompt = false
            AppLockSession.externalUiDepth = 0; AppLockSession.skipLockOnce = false; AppLockSession.externalSinceMs = 0L
            return@LifecycleEventEffect
        }
        val now = System.currentTimeMillis()
        val wasExternal = AppLockSession.externalUiDepth > 0 || AppLockSession.skipLockOnce ||
            AppLockSession.externalSinceMs > 0L
        if (wasExternal) {
            val since = AppLockSession.externalSinceMs
            AppLockSession.externalUiDepth = 0; AppLockSession.skipLockOnce = false; AppLockSession.externalSinceMs = 0L
            // A long trip to system UI (share sheet, settings, installer) still locks the app on return.
            if (lockOn && canLock && unlocked && !unlocking && since > 0L) {
                val limit = maxOf(10_000L, lockDelay * 1000L)
                if (now - since >= limit) setUnlocked(false)
            }
            return@LifecycleEventEffect
        }
        if (!lockOn || !canLock || !unlocked || unlocking) return@LifecycleEventEffect
        val left = leftAtMs
        if (left > 0L) {
            if (lockDelay <= 0 || now - left >= lockDelay * 1000L) setUnlocked(false)
            leftAtMs = 0L
        }
    }

    if (!onboarded) {
        Box(Modifier.fillMaxSize().background(AppGradient)) {
            OnboardingScreen(vm)
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
        return
    }
    if (lockOn && canLock && !unlocked) {
        Box(Modifier.fillMaxSize().background(AppGradient)) {
            AppLockScreen(onUnlock = { askUnlock() })
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
        return
    }

    // Full-screen Look intro: automatically on the first visit to the Look tab, again on demand.
    val introOpen = tab == 4 && (!lookIntroDone || showLookIntro)

    BackHandler(enabled = !introOpen && (showSettings || tabChat || tab != 0)) {
        when {
            showSettings -> showSettings = false
            tabChat -> tabChat = false
            else -> tab = 0
        }
    }

    if (introOpen) {
        Box(Modifier.fillMaxSize().background(AppGradient)) {
            LookIntro(vm, onDone = { showLookIntro = false })
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
        return
    }

    // Full-screen weekly meal plan & shopping list (opened from Today, Nutrition or the app shortcut).
    if (planOpen) {
        Box(Modifier.fillMaxSize().background(AppGradient)) {
            MealPlanScreen(vm, onBack = { vm.closePlan() })
            // Own snackbar host while the plan covers the Scaffold, so messages and Undo bars show at once.
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
            pendingItems?.let { PendingItemsDialog(vm) }
            pendingActions?.let { PendingAiActionsDialog(vm) }
            importBusy?.let { ImportBusyDialog(it) }
            importReview?.let { HistoryImportSheet(vm, it) { vm.cancelHistoryImport() } }
        }
        return
    }

    // Wide screens (tablet, foldable, landscape): navigation rail on the side and a readable content width.
    BoxWithConstraints(Modifier.fillMaxSize().background(AppGradient)) {
        val wide = maxWidth >= 840.dp
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                NavigationRail(containerColor = Surf, modifier = Modifier.fillMaxHeight()) {
                    Spacer(Modifier.height(8.dp))
                    TABS.forEachIndexed { i, t ->
                        NavigationRailItem(
                            modifier = Modifier.testTag("tab_${t.key}"),
                            selected = !showSettings && tab == i,
                            onClick = {
                                if (showSettings || tab != i || tabChat) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                tab = i; tabChat = false; showSettings = false
                            },
                            icon = { Icon(t.icon, stringResource(t.labelRes)) },
                            label = {
                                Text(
                                    stringResource(t.labelRes), fontSize = 11.sp, maxLines = 2,
                                    textAlign = TextAlign.Center,
                                    fontWeight = if (!showSettings && tab == i) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = Green, selectedTextColor = Green, indicatorColor = Green.copy(alpha = 0.14f),
                                unselectedIconColor = Muted, unselectedTextColor = Muted
                            )
                        )
                    }
                }
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onBackground,
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = {
                    if (!imeVisible && !wide) {
                        Column {
                            HorizontalDivider(color = Line)
                            NavigationBar(containerColor = Surf, tonalElevation = 0.dp) {
                                TABS.forEachIndexed { i, t ->
                                    NavigationBarItem(
                                        modifier = Modifier.testTag("tab_${t.key}"),
                                        selected = !showSettings && tab == i,
                                        onClick = {
                                            if (showSettings || tab != i || tabChat) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            tab = i; tabChat = false; showSettings = false
                                        },
                                        icon = { Icon(t.icon, stringResource(t.labelRes)) },
                                        label = {
                                            // Compact labels keep all six tab names readable on narrow screens and with large text.
                                            Text(
                                                stringResource(t.labelRes), fontSize = 9.5.sp, maxLines = 1,
                                                letterSpacing = 0.sp, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis,
                                                fontWeight = if (!showSettings && tab == i) FontWeight.SemiBold else FontWeight.Normal
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = Green, selectedTextColor = Green, indicatorColor = Green.copy(alpha = 0.14f),
                                            unselectedIconColor = Muted, unselectedTextColor = Muted
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            ) { pad ->
                Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.fillMaxHeight().widthIn(max = 720.dp).fillMaxWidth()) {
            val pageState = when {
                showSettings -> -1
                tabChat && tab in 1..3 -> 10 + tab
                else -> tab
            }
            AnimatedContent(
                targetState = pageState,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (fadeIn(tween(220)) + slideInHorizontally(tween(260)) { dir * it / 8 }) togetherWith
                        (fadeOut(tween(140)) + slideOutHorizontally(tween(260)) { -dir * it / 8 })
                },
                label = "page"
            ) { page ->
                when (page) {
                    -1 -> Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { showSettings = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.ui_back)) }
                            Text(stringResource(R.string.settings_page_title), style = MaterialTheme.typography.titleMedium)
                        }
                        Box(Modifier.weight(1f)) { SettingsScreen(vm) }
                    }
                    0 -> DashboardScreen(vm, onNavigate = { tab = it; tabChat = false }, onOpenSettings = { showSettings = true })
                    1 -> NutritionScreen(vm, snackbar, onAskCoach = { tabChat = true })
                    2 -> TrainingScreen(vm, snackbar, onAskCoach = { tabChat = true })
                    3 -> HealthScreen(vm, onAskCoach = { tabChat = true }, onOpenSettings = { showSettings = true })
                    4 -> LookScreen(vm, onOpenIntro = { showLookIntro = true })
                    11 -> ChatScreen(vm, fixedContext = "nutrition", onClose = { tabChat = false })
                    12 -> ChatScreen(vm, fixedContext = "training", onClose = { tabChat = false })
                    13 -> ChatScreen(vm, fixedContext = "health", onClose = { tabChat = false })
                    else -> ChatScreen(vm, fixedContext = "general")
                }
            }
                    }
                }
            }
        }
    }
    pendingItems?.let { PendingItemsDialog(vm) }
    pendingActions?.let { PendingAiActionsDialog(vm) }
    importBusy?.let { ImportBusyDialog(it) }
    importReview?.let { HistoryImportSheet(vm, it) { vm.cancelHistoryImport() } }
}
