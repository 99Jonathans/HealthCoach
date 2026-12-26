package com.example.healthcoach.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Restaurant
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.cancelHistoryImport
import com.example.healthcoach.askCoach
import com.example.healthcoach.closePlan
import com.example.healthcoach.openPlan
import com.example.healthcoach.setCoachContext
import com.example.healthcoach.notify.RestTimer
import kotlinx.coroutines.flow.collectLatest

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val dayHandler = Handler(Looper.getMainLooper())
    /** Foreground minute ticker: the Today/Nutrition data rolls over at midnight without leaving the app. */
    private val dayTick = object : Runnable {
        override fun run() {
            vm.refreshToday()
            dayHandler.postDelayed(this, 60_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Follow the system light/dark mode: dark background -> light icons, light background -> dark icons.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        handleIntent(intent)
        setContent {
            val mode by vm.themeMode.collectAsStateWithLifecycle()
            val dark = when (mode) {
                "light" -> false
                "dark" -> true
                else -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            // Status and navigation bar icons follow the in-app theme choice, not only the system theme.
            androidx.compose.runtime.SideEffect {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                )
            }
            AppTheme(darkTheme = dark) { Root(vm) }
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
                if (intent.hasExtra("tab")) {
                    val tab = runCatching { intent.getIntExtra("tab", 0) }.getOrDefault(0)
                        .coerceIn(0, TABS.lastIndex)
                    vm.requestTab(tab)
                }
                runCatching { intent.getStringExtra("persona") }.getOrNull()
                    ?.takeIf { it in TAB_PERSONAS }?.let { vm.setCoachContext(it) }
            }
        }
        // Only widget/notification extras are consumed here.
        intent.removeExtra("open_photo")
        intent.removeExtra("action")
        intent.removeExtra("tab")
        intent.removeExtra("persona")
    }

    override fun onResume() {
        super.onResume()
        vm.onResumed()
        vm.refreshConnections()
        vm.syncIfStale()
        dayHandler.removeCallbacks(dayTick)
        dayHandler.postDelayed(dayTick, 60_000L)
    }

    override fun onPause() {
        super.onPause()
        dayHandler.removeCallbacks(dayTick)
    }
}

private class TabDef(@StringRes val labelRes: Int, val icon: ImageVector)

private val TABS = listOf(
    TabDef(R.string.ui_tab_today, Icons.Filled.Home),
    TabDef(R.string.ui_tab_nutrition, Icons.Filled.Restaurant),
    TabDef(R.string.ui_tab_training, Icons.Filled.FitnessCenter),
    TabDef(R.string.ui_tab_health, Icons.Filled.Favorite),
    TabDef(R.string.ui_tab_coach, Icons.Filled.AutoAwesome)
)

private const val TAB_COACH = 4
private val TAB_PERSONAS = listOf("general", "nutrition", "training", "health")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Root(vm: MainViewModel) {
    var tab by rememberSaveable { mutableStateOf(0) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val haptic = LocalHapticFeedback.current
    val ctx = LocalContext.current
    // While the keyboard is open the bottom bar hides and its space goes to the chat history and input.
    val imeVisible = WindowInsets.isImeVisible
    val persona by vm.coachContext.collectAsStateWithLifecycle()
    val onboarded by vm.onboarded.collectAsStateWithLifecycle()
    val pendingTab by vm.pendingTab.collectAsStateWithLifecycle()
    val planOpen by vm.planOpen.collectAsStateWithLifecycle()
    val pendingItems by vm.pendingItems.collectAsStateWithLifecycle()
    val pendingActions by vm.pendingActions.collectAsStateWithLifecycle()
    val importBusy by vm.importBusy.collectAsStateWithLifecycle()
    val importReview by vm.importReview.collectAsStateWithLifecycle()
    LaunchedEffect(pendingTab) { pendingTab?.let { tab = it.coerceIn(0, TABS.lastIndex); showSettings = false; vm.consumeTab() } }
    // After a wipe or a replayed intro, finish on the Today tab, not on the old Settings screen.
    LaunchedEffect(onboarded) { if (!onboarded) { showSettings = false; tab = 0 } }
    // Every tab has its own AI persona: Today = general coach, Nutrition = dietitian, Training = trainer, Health = sleep coach.
    LaunchedEffect(tab, showSettings) { if (!showSettings && tab != TAB_COACH) TAB_PERSONAS.getOrNull(tab)?.let { vm.setCoachContext(it) } }
    val personaIcon = when (persona) {
        "nutrition" -> Icons.Filled.Restaurant
        "training" -> Icons.Filled.FitnessCenter
        "health" -> Icons.Filled.Bedtime
        else -> Icons.Filled.AutoAwesome
    }

    // App-wide snackbar: sync results, import results, errors ... (works on every tab)
    LaunchedEffect(Unit) { vm.messages.collectLatest { snackbar.showSnackbar(it) } }
    // Rest-done feedback also works when the user switched to another tab while the timer was running.
    LaunchedEffect(Unit) {
        RestTimer.done.collect {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            vm.say(ctx.getString(R.string.train_rest_done))
        }
    }
    BackHandler(enabled = showSettings || tab != 0) { if (showSettings) showSettings = false else tab = 0 }

    if (!onboarded) {
        Box(Modifier.fillMaxSize().background(AppGradient)) { OnboardingScreen(vm) }
        return
    }

    // Full-screen weekly meal plan & shopping list (opened from Today, Nutrition or the app shortcut).
    if (planOpen) {
        Box(Modifier.fillMaxSize().background(AppGradient)) {
            MealPlanScreen(vm, onBack = { vm.closePlan() })
            pendingItems?.let { PendingItemsDialog(vm) }
            pendingActions?.let { PendingAiActionsDialog(vm) }
            importBusy?.let { ImportBusyDialog(it) }
            importReview?.let { HistoryImportSheet(vm, it) { vm.cancelHistoryImport() } }
        }
        return
    }

    /** "Ask Coach" buttons: open the Coach tab with the matching persona. */
    fun askCoach(context: String) { vm.setCoachContext(context); showSettings = false; tab = TAB_COACH }

    Box(Modifier.fillMaxSize().background(AppGradient)) {
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (!imeVisible) {
                Column {
                    HorizontalDivider(color = Line)
                    NavigationBar(containerColor = Surf, tonalElevation = 0.dp) {
                        TABS.forEachIndexed { i, t ->
                            NavigationBarItem(
                                modifier = Modifier.testTag("tab_$i"),
                                selected = !showSettings && tab == i,
                                onClick = {
                                    if (showSettings || tab != i) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    tab = i; showSettings = false
                                },
                                icon = { Icon(if (i == TAB_COACH && tab == TAB_COACH && !showSettings) personaIcon else t.icon, stringResource(t.labelRes)) },
                                label = { Text(stringResource(t.labelRes), fontSize = 11.sp, maxLines = 1, fontWeight = if (!showSettings && tab == i) FontWeight.SemiBold else FontWeight.Normal) },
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
        Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)) {
            AnimatedContent(
                targetState = if (showSettings) -1 else tab,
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
                    0 -> DashboardScreen(vm, onNavigate = { tab = it }, onOpenSettings = { showSettings = true })
                    1 -> NutritionScreen(vm, snackbar, onAskCoach = { askCoach("nutrition") })
                    2 -> TrainingScreen(vm, snackbar, onAskCoach = { askCoach("training") })
                    3 -> HealthScreen(vm, onAskCoach = { askCoach("health") }, onOpenSettings = { showSettings = true })
                    else -> ChatScreen(vm)
                }
            }
        }
    }
    pendingItems?.let { PendingItemsDialog(vm) }
    pendingActions?.let { PendingAiActionsDialog(vm) }
    importBusy?.let { ImportBusyDialog(it) }
    importReview?.let { HistoryImportSheet(vm, it) { vm.cancelHistoryImport() } }
    }
}
