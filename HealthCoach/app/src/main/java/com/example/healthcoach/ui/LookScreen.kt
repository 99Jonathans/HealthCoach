package com.example.healthcoach.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.clearLookError
import com.example.healthcoach.data.LookAnalysis
import com.example.healthcoach.data.LookCustomStep
import com.example.healthcoach.data.LookOverview
import com.example.healthcoach.data.body
import com.example.healthcoach.data.dailyLookTip
import com.example.healthcoach.data.displayName
import com.example.healthcoach.data.groomingChecks
import com.example.healthcoach.data.isGermanLanguage
import com.example.healthcoach.data.lookFormCheck
import com.example.healthcoach.data.lookHabitsDoneOn
import com.example.healthcoach.data.lookNextStepIds
import com.example.healthcoach.data.lookOverview
import com.example.healthcoach.data.lookProfileCompleteness
import com.example.healthcoach.data.lookRoutineStreak
import com.example.healthcoach.data.matchHairStyles
import com.example.healthcoach.data.skinRoutine
import com.example.healthcoach.data.title
import com.example.healthcoach.toggleLookHabit
import java.time.LocalDate
import kotlin.math.abs

/**
 * Host of the Look tab: overview hub, five area pages and the full AI chat. Area pages open from the
 * overview cards or next steps and have a back row with a direct "Ask AI" shortcut.
 */
@Composable
fun LookScreen(vm: MainViewModel, onOpenIntro: () -> Unit) {
    var sectionName by rememberSaveable { mutableStateOf(LookSection.OVERVIEW.name) }
    val section = LookSection.entries.firstOrNull { it.name == sectionName } ?: LookSection.OVERVIEW
    var showProfile by rememberSaveable { mutableStateOf(false) }
    var chatSeed by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
            ScreenHeader(stringResource(R.string.look_title), stringResource(R.string.look_subtitle)) {
                IconButton(onClick = onOpenIntro, modifier = Modifier.testTag("look_intro_open")) {
                    Icon(Icons.Filled.Info, stringResource(R.string.look_intro_reopen))
                }
                IconButton(
                    onClick = { chatSeed = ""; sectionName = LookSection.CHAT.name },
                    modifier = Modifier.testTag("look_ai_open")
                ) { Icon(Icons.Filled.AutoAwesome, stringResource(R.string.look_assistant_title)) }
                IconButton(onClick = { showProfile = true }, modifier = Modifier.testTag("look_profile_open")) {
                    Icon(Icons.Filled.Person, stringResource(R.string.look_profile_edit))
                }
            }
            if (section != LookSection.OVERVIEW && section != LookSection.CHAT) {
                Spacer(Modifier.height(4.dp))
                val askPrompt = stringResource(sectionPromptRes(section))
                LookSectionTopBar(
                    section,
                    onBack = { sectionName = LookSection.OVERVIEW.name },
                    onAsk = { chatSeed = askPrompt; sectionName = LookSection.CHAT.name }
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        when (section) {
            LookSection.OVERVIEW -> LookOverviewSection(
                vm,
                onOpenSection = { sectionName = it.name },
                onEditProfile = { showProfile = true },
                onOpenChat = { seed -> chatSeed = seed; sectionName = LookSection.CHAT.name }
            )
            LookSection.FACE -> LookFaceSection(
                vm, onEditProfile = { showProfile = true }, onOpenSection = { sectionName = it.name }
            )
            LookSection.FORM -> LookFormSection(vm)
            LookSection.HAIR -> LookHairSection(
                vm, onEditProfile = { showProfile = true }, onOpenFace = { sectionName = LookSection.FACE.name }
            )
            LookSection.SKIN -> LookSkinSection(
                vm, onEditProfile = { showProfile = true }, onOpenSection = { sectionName = it.name }
            )
            LookSection.STYLE -> LookStyleSection(vm, onEditProfile = { showProfile = true })
            LookSection.CHAT -> LookChatSection(vm, seed = chatSeed, onSeedConsumed = { chatSeed = "" })
        }
    }
    if (showProfile) LookProfileSheet(vm, onDismiss = { showProfile = false })
    // Back from a sub-section or the chat returns to the overview instead of leaving the app.
    BackHandler(enabled = section != LookSection.OVERVIEW && !showProfile) { sectionName = LookSection.OVERVIEW.name }
}

private fun sectionPromptRes(section: LookSection): Int = when (section) {
    LookSection.FORM -> R.string.look_chat_starter_form
    LookSection.HAIR -> R.string.look_chat_starter_hair
    LookSection.SKIN -> R.string.look_chat_starter_skin
    LookSection.STYLE -> R.string.look_chat_starter_style
    else -> R.string.look_chat_starter_next
}

@Composable
private fun LookSectionTopBar(section: LookSection, onBack: () -> Unit, onAsk: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = onBack, contentPadding = PaddingValues(horizontal = 4.dp),
            modifier = Modifier.testTag("look_section_back")
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.look_section_back), fontSize = 12.5.sp)
        }
        Text(
            stringResource(section.labelRes), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        TextButton(
            onClick = onAsk, contentPadding = PaddingValues(horizontal = 6.dp),
            modifier = Modifier.testTag("look_section_ask")
        ) {
            Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.look_section_ask), fontSize = 12.5.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookOverviewSection(
    vm: MainViewModel, onOpenSection: (LookSection) -> Unit, onEditProfile: () -> Unit, onOpenChat: (String) -> Unit
) {
    val ctx = LocalContext.current
    val german = remember(ctx) { isGermanLanguage(ctx) }
    val profile by vm.lookProfile.collectAsStateWithLifecycle()
    val analyses by vm.lookAnalyses.collectAsStateWithLifecycle()
    val habits by vm.lookHabits.collectAsStateWithLifecycle()
    val customSteps by vm.lookCustomSteps.collectAsStateWithLifecycle()
    val measurements by vm.measurements.collectAsStateWithLifecycle()
    val body by vm.body.collectAsStateWithLifecycle()
    val workouts by vm.allWorkouts.collectAsStateWithLifecycle()
    val photos by vm.progressPhotos.collectAsStateWithLifecycle()
    val todayKey by vm.todayKey.collectAsStateWithLifecycle()
    val workoutGoal by vm.workoutGoal.collectAsStateWithLifecycle()
    val error by vm.lookError.collectAsStateWithLifecycle()
    val today = remember(todayKey) { runCatching { LocalDate.parse(todayKey) }.getOrDefault(LocalDate.now()) }
    val form = remember(measurements, body, workouts, photos, today, workoutGoal) {
        lookFormCheck(measurements, body, workouts, photos, today, workoutGoal)
    }
    val overview = remember(analyses, form, habits, profile, today, customSteps) {
        lookOverview(analyses, form, habits, profile, today, customSteps)
    }
    val stepIds = remember(profile, analyses, habits, today, photos.size, measurements.size, customSteps) {
        lookNextStepIds(profile, analyses, habits, today, photos.size, measurements.size, customSteps)
    }
    val streak = remember(habits, profile, today, customSteps) {
        lookRoutineStreak(habits, profile, today, customSteps)
    }
    val topHair = remember(profile) { matchHairStyles(profile, 1).firstOrNull() }
    val profilePct = remember(profile) { lookProfileCompleteness(profile) }
    val profileStarted = remember(profile) {
        profile.faceShape.isNotBlank() || profile.hairTexture.isNotBlank() || profile.hairLength.isNotBlank() ||
            profile.hairEffort.isNotBlank() || profile.styleGoal.isNotBlank()
    }
    val latest = analyses.firstOrNull()

    LazyColumn(
        Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (error != null) item("error") { LookErrorBanner(error!!) { vm.clearLookError() } }
        item("hero") {
            LookOverviewHero(overview, latest, onOpenSection = { onOpenSection(LookSection.FACE) }, onEditProfile = onEditProfile)
        }
        item("today") {
            LookTodayCard(
                vm, german, today, profile, habits, customSteps, streak = streak,
                onOpenSkin = { onOpenSection(LookSection.SKIN) }
            )
        }
        item("areas") {
            AppCard(stringResource(R.string.look_overview_areas), Green) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LookAreaTile(
                        icon = Icons.Filled.Face, label = stringResource(R.string.look_comp_face),
                        value = overview.faceScore?.toString() ?: "–",
                        caption = latest?.date?.let { formatIsoDate(it, "MMMd") } ?: stringResource(R.string.look_metric_no_scan),
                        color = overview.faceScore?.let { lookScoreColor(it) } ?: Muted,
                        onClick = { onOpenSection(LookSection.FACE) }, testTag = "look_metric_face",
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    LookAreaTile(
                        icon = Icons.Filled.FitnessCenter, label = stringResource(R.string.look_comp_form),
                        value = overview.formScore?.toString() ?: "–",
                        caption = form.score?.let { stringResource(R.string.look_metric_sessions, form.sessionsLast28) }
                            ?: stringResource(R.string.look_metric_no_data),
                        color = overview.formScore?.let { lookScoreColor(it) } ?: Muted,
                        onClick = { onOpenSection(LookSection.FORM) }, testTag = "look_metric_form",
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LookAreaTile(
                        icon = Icons.Filled.ContentCut, label = stringResource(R.string.look_metric_hair),
                        value = if (profileStarted && topHair != null) topHair.score.toString() else "–",
                        caption = if (profileStarted && topHair != null) {
                            stringResource(R.string.look_metric_hair_best, topHair.style.displayName(german))
                        } else stringResource(R.string.look_metric_hair_none),
                        color = Purple,
                        onClick = { onOpenSection(LookSection.HAIR) }, testTag = "look_metric_hair",
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    LookAreaTile(
                        icon = Icons.Filled.WaterDrop, label = stringResource(R.string.look_comp_skin),
                        value = overview.skinScore?.toString() ?: "–",
                        caption = if (overview.skinAdherence > 0) stringResource(R.string.look_metric_routine, overview.skinAdherence)
                            else stringResource(R.string.look_metric_no_data),
                        color = overview.skinScore?.let { lookScoreColor(it) } ?: Muted,
                        onClick = { onOpenSection(LookSection.SKIN) }, testTag = "look_metric_skin",
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LookAreaTile(
                        icon = Icons.Filled.Palette, label = stringResource(R.string.look_metric_style),
                        value = profile.styleGoal.takeIf { it.isNotBlank() }?.let { lookOptionLabel("goal", it) } ?: "–",
                        caption = if (profile.undertone.isNotBlank()) {
                            stringResource(R.string.look_profile_undertone) + ": " + lookOptionLabel("undertone", profile.undertone)
                        } else stringResource(R.string.look_metric_style_none),
                        color = Gold,
                        onClick = { onOpenSection(LookSection.STYLE) }, testTag = "look_metric_style",
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    LookAreaTile(
                        icon = Icons.Filled.Person, label = stringResource(R.string.look_metric_profile),
                        value = "$profilePct %",
                        caption = stringResource(if (profilePct >= 100) R.string.look_profile_saved else R.string.look_profile_fill),
                        color = Blue,
                        onClick = onEditProfile, testTag = "look_metric_profile",
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }
        }
        item("ai") {
            AppCard(stringResource(R.string.look_assistant_title), Purple) {
                Text(stringResource(R.string.look_assistant_card_note), color = Muted, fontSize = 12.5.sp, lineHeight = 18.sp)
                Text(
                    stringResource(R.string.look_chat_prompts_title), color = Muted, fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    AssistChip(
                        onClick = { onOpenChat(ctx.getString(R.string.look_chat_starter_next)) },
                        label = { Text(stringResource(R.string.look_chat_starter_next), fontSize = 11.5.sp, maxLines = 1) }
                    )
                    AssistChip(
                        onClick = { onOpenChat(ctx.getString(R.string.look_chat_starter_hair)) },
                        label = { Text(stringResource(R.string.look_chat_starter_hair), fontSize = 11.5.sp, maxLines = 1) }
                    )
                    AssistChip(
                        onClick = { onOpenChat(ctx.getString(R.string.look_chat_starter_skin)) },
                        label = { Text(stringResource(R.string.look_chat_starter_skin), fontSize = 11.5.sp, maxLines = 1) }
                    )
                }
                OutlinedButton(onClick = { onOpenChat("") }, modifier = Modifier.testTag("look_ai_card_open")) {
                    Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.look_assistant_open), fontSize = 13.sp)
                }
            }
        }
        item("next") {
            LookNextStepsCard(
                stepIds, onAction = { id ->
                    when (id) {
                        "profile", "hair_profile" -> onEditProfile()
                        "face_scan", "face_progress", "face_recheck" -> onOpenSection(LookSection.FACE)
                        "skin_today" -> onOpenSection(LookSection.SKIN)
                        "form_photo", "form_measure" -> onOpenSection(LookSection.FORM)
                    }
                }
            )
        }
        item("daily_tip") {
            val tip = remember(today) { dailyLookTip(today) }
            AppCard(stringResource(R.string.look_tip_title), Gold) {
                LookTag(lookOptionLabel("tip", tip.category), Gold)
                Text(tip.title(german), style = MaterialTheme.typography.titleMedium)
                Text(tip.body(german), color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
            }
        }
        item("disclaimer") {
            Text(
                stringResource(R.string.look_overview_disclaimer),
                color = Muted, fontSize = 11.sp, lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun LookAreaTile(
    icon: ImageVector, label: String, value: String, caption: String, color: Color, onClick: () -> Unit,
    testTag: String, modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, Line), modifier = modifier.testTag(testTag)
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(icon, null, tint = color, modifier = Modifier.size(14.dp))
                Text(
                    label.uppercase(), color = Muted, fontSize = 9.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, letterSpacing = 0.7.sp, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                Icon(Icons.Filled.ChevronRight, null, tint = Muted, modifier = Modifier.size(14.dp))
            }
            Spacer(Modifier.height(2.dp))
            Text(
                value, fontFamily = FontFamily.Serif, fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
                color = color, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(caption, color = Muted, fontSize = 9.5.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TextButtonSmall(text: String, onClick: () -> Unit) {
    androidx.compose.material3.TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 6.dp)) {
        Text(text, fontSize = 12.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookOverviewHero(
    overview: LookOverview, latest: LookAnalysis?, onOpenSection: () -> Unit, onEditProfile: () -> Unit
) {
    AppCard(
        title = stringResource(R.string.look_overview_hero_title), accent = Gold, style = CardStyle.Elevated,
        modifier = Modifier.testTag("look_hero")
    ) {
        val overall = overview.overall
        if (overall == null) {
            Text(stringResource(R.string.look_overview_empty_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.look_overview_empty_text), color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(onClick = onOpenSection) {
                    Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.look_start_face), fontSize = 13.sp)
                }
                OutlinedButton(onClick = onEditProfile) {
                    Text(stringResource(R.string.look_profile_fill), fontSize = 13.sp)
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LookScoreRing(overall, lookScoreColor(overall), size = 120.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(lookScoreLabelRes(overall)), style = MaterialTheme.typography.titleLarge,
                        color = lookScoreColor(overall)
                    )
                    Text(stringResource(R.string.look_overview_mix), color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp)
                    val delta = overview.faceDelta
                    if (delta != null) {
                        when {
                            delta > 0 -> LookTag(stringResource(R.string.look_overview_delta_up, abs(delta)), Green)
                            delta < 0 -> LookTag(stringResource(R.string.look_overview_delta_down, abs(delta)), Orange)
                            else -> LookTag(stringResource(R.string.look_overview_delta_same), Muted)
                        }
                    } else if (latest == null) {
                        LookTag(stringResource(R.string.look_metric_no_scan), Orange)
                    }
                }
            }
            if (overview.strongest != null || overview.focus != null) {
                HorizontalDivider(color = Line.copy(alpha = 0.6f))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (overview.strongest != null) {
                        Column(Modifier.weight(1f)) {
                            SectionTitle(stringResource(R.string.look_overview_strongest))
                            Text(
                                stringResource(
                                    when (overview.strongest) {
                                        "form" -> R.string.look_comp_form; "skin" -> R.string.look_comp_skin; else -> R.string.look_comp_face
                                    }
                                ),
                                color = Green, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (overview.focus != null) {
                        Column(Modifier.weight(1f)) {
                            SectionTitle(stringResource(R.string.look_overview_focus))
                            Text(
                                stringResource(
                                    when (overview.focus) {
                                        "form" -> R.string.look_comp_form; "skin" -> R.string.look_comp_skin; else -> R.string.look_comp_face
                                    }
                                ),
                                color = Orange, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookTodayCard(
    vm: MainViewModel, german: Boolean, today: LocalDate, profile: com.example.healthcoach.data.LookProfile,
    habits: Map<String, Set<String>>, customSteps: List<LookCustomStep>, streak: Int = 0,
    onOpenSkin: () -> Unit
) {
    val steps = remember(profile, customSteps) { skinRoutine(profile, customSteps) }
    val grooming = remember(profile) { groomingChecks(profile) }
    val done = lookHabitsDoneOn(habits, today)
    val doneCount = steps.count { it.id in done }
    val next = steps.firstOrNull { it.id !in done }
    val progress = if (steps.isEmpty()) 0f else doneCount.toFloat() / steps.size
    AppCard(
        stringResource(R.string.look_today_title), Green,
        trailing = {
            TextButtonSmall(text = stringResource(R.string.look_open_skin), onClick = onOpenSkin)
        }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.look_today_skin_progress, doneCount, steps.size),
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
            )
            if (streak >= 2) {
                LookTag(stringResource(R.string.look_today_streak, streak), Gold)
                Spacer(Modifier.width(4.dp))
            }
            if (doneCount == steps.size && steps.isNotEmpty()) {
                LookTag(stringResource(R.string.look_today_skin_done), Green)
            }
        }
        LinearProgressIndicator(
            progress = { progress }, modifier = Modifier.fillMaxWidth().height(6.dp), color = Green,
            trackColor = Green.copy(alpha = 0.16f), strokeCap = StrokeCap.Round, drawStopIndicator = {}
        )
        if (next != null) {
            Surface(shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.6f)) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.look_today_next), color = Muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        Text(next.title(german), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            next.body(german), color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp, maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = { vm.toggleLookHabit(next.id, today) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) { Text(stringResource(R.string.look_today_do_it), fontSize = 12.sp) }
                }
            }
        }
        HorizontalDivider(color = Line.copy(alpha = 0.6f))
        Text(stringResource(R.string.look_today_grooming), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            grooming.forEach { item ->
                val checked = item.id in done
                FilterChip(
                    selected = checked, onClick = { vm.toggleLookHabit(item.id, today) },
                    label = { Text(item.title(german), fontSize = 11.5.sp, maxLines = 1) },
                    leadingIcon = if (checked) {
                        { Icon(Icons.Filled.Check, null, Modifier.size(15.dp)) }
                    } else null
                )
            }
        }
    }
}

@Composable
private fun LookNextStepsCard(stepIds: List<String>, onAction: (String) -> Unit) {
    AppCard(stringResource(R.string.look_next_title), Purple) {
        if (stepIds.isEmpty()) {
            Text(stringResource(R.string.look_next_done), color = Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            return@AppCard
        }
        Text(stringResource(R.string.look_next_note), color = Muted, fontSize = 12.sp)
        stepIds.forEachIndexed { index, id ->
            val (titleRes, descRes) = when (id) {
                "face_scan" -> R.string.look_next_face_scan_title to R.string.look_next_face_scan_desc
                "profile" -> R.string.look_next_profile_title to R.string.look_next_profile_desc
                "skin_today" -> R.string.look_next_skin_today_title to R.string.look_next_skin_today_desc
                "form_photo" -> R.string.look_next_form_photo_title to R.string.look_next_form_photo_desc
                "form_measure" -> R.string.look_next_form_measure_title to R.string.look_next_form_measure_desc
                "face_progress" -> R.string.look_next_face_progress_title to R.string.look_next_face_progress_desc
                "face_recheck" -> R.string.look_next_face_recheck_title to R.string.look_next_face_recheck_desc
                else -> R.string.look_next_hair_profile_title to R.string.look_next_hair_profile_desc
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onAction(id) }
                    .padding(vertical = 7.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(shape = RoundedCornerShape(8.dp), color = Purple.copy(alpha = 0.16f), modifier = Modifier.size(24.dp)) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text((index + 1).toString(), color = Purple, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(titleRes), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(descRes), color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp)
                }
                Icon(Icons.Filled.ChevronRight, null, tint = Muted, modifier = Modifier.size(18.dp))
            }
        }
    }
}
