package com.example.healthcoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.addLookCustomStep
import com.example.healthcoach.clearLookError
import com.example.healthcoach.data.LookCustomStep
import com.example.healthcoach.data.LookCustomStepStore
import com.example.healthcoach.data.SkinDiaryDraft
import com.example.healthcoach.data.body
import com.example.healthcoach.data.groomingChecks
import com.example.healthcoach.data.isGermanLanguage
import com.example.healthcoach.data.lookHabitsDoneOn
import com.example.healthcoach.data.skinAdherence
import com.example.healthcoach.data.skinRoutine
import com.example.healthcoach.data.skinRoutineHistory
import com.example.healthcoach.data.skinTipsFor
import com.example.healthcoach.data.title
import com.example.healthcoach.deleteSkinDiary
import com.example.healthcoach.removeLookCustomStep
import com.example.healthcoach.saveSkinDiary
import com.example.healthcoach.toggleLookHabit
import java.time.LocalDate

private fun skinConditionColor(condition: Int): Color = when (condition) {
    1 -> Warn
    2 -> Orange
    3 -> Gold
    4 -> Blue
    else -> Green
}

@Composable
private fun skinConditionLabel(condition: Int): String = stringResource(
    when (condition) {
        1 -> R.string.look_skin_cond_1
        2 -> R.string.look_skin_cond_2
        3 -> R.string.look_skin_cond_3
        4 -> R.string.look_skin_cond_4
        else -> R.string.look_skin_cond_5
    }
)

@Composable
fun LookSkinSection(vm: MainViewModel, onEditProfile: () -> Unit, onOpenSection: (LookSection) -> Unit) {
    val ctx = LocalContext.current
    val german = remember(ctx) { isGermanLanguage(ctx) }
    val profile by vm.lookProfile.collectAsStateWithLifecycle()
    val habits by vm.lookHabits.collectAsStateWithLifecycle()
    val customSteps by vm.lookCustomSteps.collectAsStateWithLifecycle()
    val diary by vm.lookDiary.collectAsStateWithLifecycle()
    val analyses by vm.lookAnalyses.collectAsStateWithLifecycle()
    val error by vm.lookError.collectAsStateWithLifecycle()
    val todayKey by vm.todayKey.collectAsStateWithLifecycle()
    val today = remember(todayKey) { runCatching { LocalDate.parse(todayKey) }.getOrDefault(LocalDate.now()) }
    val routine = remember(profile, customSteps) { skinRoutine(profile, customSteps) }
    val grooming = remember(profile) { groomingChecks(profile) }
    val doneToday = lookHabitsDoneOn(habits, today)
    val adherence = remember(habits, profile, today, customSteps) {
        skinAdherence(habits, profile, today, customSteps = customSteps)
    }
    val week = remember(habits, profile, today, customSteps) {
        skinRoutineHistory(habits, profile, today, 7, customSteps)
    }
    val tips = remember(profile) { skinTipsFor(profile) }
    val latest = analyses.firstOrNull()
    val doneCount = routine.count { it.id in doneToday }
    val progress = if (routine.isEmpty()) 0f else doneCount.toFloat() / routine.size

    // Diary editor: today by default, a tapped history row can be edited or deleted as well.
    // Unsaved text is mirrored into the ViewModel draft so switching tabs or sections keeps it.
    val initialDraft = remember { vm.lookDiaryDraft }
    var editDate by rememberSaveable(todayKey) {
        mutableStateOf(initialDraft?.date?.takeIf { it.isNotBlank() } ?: todayKey)
    }
    val isToday = editDate == todayKey
    val editEntry = diary.firstOrNull { it.date == editDate }
    var condition by rememberSaveable(todayKey) {
        mutableIntStateOf((initialDraft?.condition ?: editEntry?.condition ?: 0).coerceIn(0, 5))
    }
    var note by rememberSaveable(todayKey) { mutableStateOf(initialDraft?.note ?: editEntry?.note.orEmpty()) }
    fun keepDraft(date: String = editDate, cond: Int = condition, text: String = note) {
        vm.lookDiaryDraft = SkinDiaryDraft(date, cond, text)
    }
    fun loadEntry(date: String) {
        editDate = date
        val entry = diary.firstOrNull { it.date == date }
        condition = entry?.condition ?: 0
        note = entry?.note.orEmpty()
        vm.lookDiaryDraft = if (date == todayKey) null else SkinDiaryDraft(date, condition, note)
    }
    var showAllDiary by rememberSaveable { mutableStateOf(false) }
    var deleteDiaryDate by remember { mutableStateOf<String?>(null) }
    var showCustomSheet by rememberSaveable { mutableStateOf(false) }
    var removeCustom by remember { mutableStateOf<LookCustomStep?>(null) }
    var showAllTips by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (error != null) item("error") { LookErrorBanner(error!!) { vm.clearLookError() } }
        item("routine") {
            AppCard(
                stringResource(R.string.look_skin_routine_title), Pink,
                trailing = { LookLinkButton(stringResource(R.string.look_profile_edit)) { onEditProfile() } }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.look_skin_today_progress, doneCount, routine.size),
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                    )
                    LookTag(stringResource(R.string.look_skin_adherence_tag, adherence), if (adherence >= 70) Green else Blue)
                }
                LinearProgressIndicator(
                    progress = { progress }, modifier = Modifier.fillMaxWidth().height(6.dp), color = Pink,
                    trackColor = Pink.copy(alpha = 0.16f), strokeCap = StrokeCap.Round, drawStopIndicator = {}
                )
                SectionTitle(stringResource(R.string.look_skin_week_title))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    week.forEach { day ->
                        val dayLabel = formatIsoDate(day.date.toString(), "EEEEE")
                        val a11y = stringResource(
                            R.string.look_skin_week_a11y, formatIsoDate(day.date.toString(), "MMMd"), day.done, day.total
                        )
                        val col = when {
                            day.complete -> Green
                            day.done > 0 -> Gold
                            else -> Muted
                        }
                        Column(
                            Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(dayLabel, color = Muted, fontSize = 9.5.sp, maxLines = 1)
                            Box(
                                Modifier.size(26.dp).clip(CircleShape)
                                    .background(col.copy(alpha = if (day.done > 0) 0.16f else 0.08f))
                                    .border(1.dp, col.copy(alpha = if (day.done > 0) 0.45f else 0.22f), CircleShape)
                                    .clearAndSetSemantics { contentDescription = a11y },
                                contentAlignment = Alignment.Center
                            ) {
                                if (day.complete) {
                                    Icon(Icons.Filled.Check, null, tint = Green, modifier = Modifier.size(14.dp))
                                } else {
                                    Text(
                                        if (day.done > 0) day.done.toString() else "·",
                                        color = col, fontSize = 10.sp, fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
                listOf("am" to Gold, "pm" to Pink).forEach { (period, accent) ->
                    val steps = routine.filter { it.period == period }
                    if (steps.isNotEmpty()) {
                        SectionTitle(lookOptionLabel("period", period))
                        steps.forEach { step ->
                            val removeSlot: (@Composable () -> Unit)? = if (step.custom) {
                                {
                                    IconButton(onClick = {
                                        removeCustom = customSteps.firstOrNull { it.id == step.id }
                                    }, modifier = Modifier.size(48.dp)) {
                                        Icon(
                                            Icons.Filled.Delete, stringResource(R.string.common_delete),
                                            tint = Muted, modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            } else null
                            LookCheckRow(
                                id = step.id, checked = step.id in doneToday, title = step.title(german),
                                body = step.body(german), accent = accent,
                                onToggle = { vm.toggleLookHabit(step.id, today) }, trailing = removeSlot
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = { showCustomSheet = true }, enabled = customSteps.size < LookCustomStepStore.MAX,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(stringResource(R.string.look_skin_custom_add), fontSize = 12.sp)
                    }
                    if (customSteps.size >= LookCustomStepStore.MAX) {
                        Text(
                            stringResource(R.string.look_skin_custom_max, LookCustomStepStore.MAX),
                            color = Muted, fontSize = 10.5.sp, lineHeight = 14.sp, modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(stringResource(R.string.look_skin_routine_note, adherence), color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp)
            }
        }
        item("diary") {
            AppCard(stringResource(R.string.look_skin_diary_title), Purple) {
                Text(stringResource(R.string.look_skin_diary_note), color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
                if (diary.size >= 2) {
                    Sparkline(diary.takeLast(30).map { it.condition.toFloat() }, Purple, height = 46.dp)
                    Text(stringResource(R.string.look_skin_diary_trend), color = Muted, fontSize = 10.5.sp)
                }
                SectionTitle(
                    if (isToday) stringResource(R.string.look_skin_diary_today, formatIsoDate(todayKey, "MMMd"))
                    else stringResource(R.string.look_skin_diary_edit_date, formatIsoDate(editDate, "yMMMd"))
                )
                if (!isToday) {
                    TextButton(
                        onClick = { loadEntry(todayKey) },
                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp)
                    ) {
                        Text(stringResource(R.string.look_skin_diary_back_today), fontSize = 12.sp)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..5).forEach { i ->
                        val sel = condition == i
                        val accent = skinConditionColor(i)
                        Surface(
                            onClick = { condition = i; keepDraft(cond = i) }, shape = CircleShape,
                            color = if (sel) accent.copy(alpha = 0.18f) else Surf2.copy(alpha = 0.6f),
                            border = BorderStroke(1.5.dp, if (sel) accent else Line),
                            modifier = Modifier.weight(1f).height(42.dp).testTag("look_diary_cond_$i")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(i.toString(), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (sel) accent else Muted)
                            }
                        }
                    }
                }
                Text(
                    when {
                        condition in 1..5 -> skinConditionLabel(condition)
                        isToday -> stringResource(R.string.look_skin_diary_pick)
                        else -> stringResource(R.string.look_skin_diary_pick_date)
                    },
                    color = if (condition in 1..5) skinConditionColor(condition) else Muted,
                    fontSize = 12.sp, fontWeight = if (condition in 1..5) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    note, { val v = it.take(160); note = v; keepDraft(text = v) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.look_skin_diary_note_label)) },
                    placeholder = { Text(stringResource(R.string.look_skin_diary_note_hint), fontSize = 12.sp) },
                    minLines = 2, maxLines = 4
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Button(
                        onClick = {
                            val day = runCatching { LocalDate.parse(editDate) }.getOrDefault(today)
                            vm.saveSkinDiary(condition, note, day)
                            if (!isToday) loadEntry(todayKey) else vm.lookDiaryDraft = null
                        },
                        enabled = condition in 1..5, modifier = Modifier.fillMaxWidth().testTag("look_diary_save")
                    ) {
                        Text(
                            stringResource(if (editEntry != null) R.string.look_skin_diary_update else R.string.look_skin_diary_save),
                            fontSize = 13.sp
                        )
                    }
                    if (editEntry != null) {
                        TextButton(
                            onClick = { deleteDiaryDate = editDate },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Icon(Icons.Filled.Delete, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(
                                stringResource(
                                    if (isToday) R.string.look_skin_diary_delete_today else R.string.look_skin_diary_delete_entry
                                ),
                                fontSize = 12.sp, color = Muted
                            )
                        }
                    }
                }
                if (diary.isNotEmpty()) {
                    HorizontalDivider(color = Line.copy(alpha = 0.5f))
                    SectionTitle(stringResource(R.string.look_skin_diary_history))
                    Text(stringResource(R.string.look_skin_diary_tap_hint), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                    val history = diary.reversed()
                    val shown = if (showAllDiary) history else history.take(8)
                    shown.forEachIndexed { idx, e ->
                        val col = skinConditionColor(e.condition)
                        val selected = e.date == editDate
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Purple.copy(alpha = 0.10f) else Color.Transparent)
                                .clickable { loadEntry(e.date) }
                                .padding(vertical = 4.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Surface(shape = CircleShape, color = col.copy(alpha = 0.16f), modifier = Modifier.padding(top = 1.dp).size(24.dp)) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(e.condition.toString(), color = col, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${formatIsoDate(e.date, "MMMd")} · ${skinConditionLabel(e.condition)}",
                                    fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold
                                )
                                if (e.note.isNotBlank()) Text(e.note, color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
                            }
                            IconButton(
                                onClick = { deleteDiaryDate = e.date },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Delete, stringResource(R.string.look_skin_diary_delete_entry),
                                    tint = Muted, modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                        if (idx != shown.lastIndex) HorizontalDivider(color = Line.copy(alpha = 0.35f))
                    }
                    if (diary.size > 8) {
                        LookLinkButton(
                            stringResource(
                                if (showAllDiary) R.string.look_form_show_less else R.string.look_form_show_all, diary.size
                            )
                        ) { showAllDiary = !showAllDiary }
                    }
                }
            }
        }
        if (latest != null && (latest.skinTips.isNotEmpty() || latest.scores.skin > 0)) {
            item("analysis") {
                AppCard(
                    stringResource(R.string.look_skin_analysis_title), Green,
                    trailing = { LookLinkButton(stringResource(R.string.look_face_to_face)) { onOpenSection(LookSection.FACE) } }
                ) {
                    if (latest.scores.skin > 0) LookScoreBar(lookOptionLabel("part", "skin"), latest.scores.skin, Pink)
                    latest.skinTips.forEach { s ->
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box(Modifier.padding(top = 7.dp).size(4.dp).background(Green, CircleShape))
                            Text(s, fontSize = 12.5.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
                        }
                    }
                    Text(stringResource(R.string.look_face_result_disclaimer), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                }
            }
        }
        item("ai") {
            AppCard(stringResource(R.string.look_skin_ai_title), Purple) {
                LookAiAdviceBlock("skin", Purple, vm)
            }
        }
        item("grooming") {
            AppCard(stringResource(R.string.look_skin_grooming_title), Blue) {
                Text(stringResource(R.string.look_skin_grooming_note), color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
                grooming.forEach { item ->
                    LookCheckRow(
                        id = item.id, checked = item.id in doneToday, title = item.title(german),
                        body = item.body(german), accent = Blue, onToggle = { vm.toggleLookHabit(item.id, today) }
                    )
                }
            }
        }
        item("knowledge") {
            AppCard(stringResource(R.string.look_skin_knowledge_title), Gold) {
                Text(stringResource(R.string.look_skin_knowledge_note), color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
                val shownTips = if (showAllTips) tips else tips.take(4)
                shownTips.forEachIndexed { idx, tip ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        LookTag(lookOptionLabel("skincat", tip.category), Gold)
                        Text(tip.title(german), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(tip.body(german), fontSize = 12.5.sp, lineHeight = 18.sp, color = Muted)
                    }
                    if (idx != shownTips.lastIndex) HorizontalDivider(color = Line.copy(alpha = 0.45f))
                }
                if (tips.size > 4) {
                    LookLinkButton(stringResource(if (showAllTips) R.string.look_form_show_less else R.string.look_skin_show_all, tips.size)) {
                        showAllTips = !showAllTips
                    }
                }
            }
        }
        item("disclaimer") {
            Text(
                stringResource(R.string.look_skin_disclaimer), color = Muted, fontSize = 11.sp, lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    if (showCustomSheet) {
        LookCustomStepSheet(
            onAdd = { period, title, note ->
                vm.addLookCustomStep(period, title, note)
                showCustomSheet = false
            },
            onDismiss = { showCustomSheet = false }
        )
    }

    removeCustom?.let { step ->
        AlertDialog(
            onDismissRequest = { removeCustom = null },
            title = { Text(stringResource(R.string.look_skin_custom_remove_title)) },
            text = { Text(stringResource(R.string.look_skin_custom_remove_text, step.title)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.removeLookCustomStep(step.id)
                    removeCustom = null
                }) { Text(stringResource(R.string.common_delete), color = Warn) }
            },
            dismissButton = { TextButton(onClick = { removeCustom = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }

    deleteDiaryDate?.let { date ->
        val label = formatIsoDate(date, "yMMMd")
        AlertDialog(
            onDismissRequest = { deleteDiaryDate = null },
            title = {
                Text(stringResource(
                    if (date == todayKey) R.string.look_skin_diary_delete_title else R.string.look_skin_diary_delete_entry_title
                ))
            },
            text = {
                Text(
                    if (date == todayKey) stringResource(R.string.look_skin_diary_delete_text)
                    else stringResource(R.string.look_skin_diary_delete_entry_text, label)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteSkinDiary(date)
                    deleteDiaryDate = null
                    if (editDate == date) {
                        // Reset to today without resurrecting the deleted values.
                        val todayEntry = if (date != todayKey) diary.firstOrNull { it.date == todayKey } else null
                        editDate = todayKey
                        condition = todayEntry?.condition ?: 0
                        note = todayEntry?.note.orEmpty()
                        vm.lookDiaryDraft = null
                    }
                }) { Text(stringResource(R.string.common_delete), color = Warn) }
            },
            dismissButton = { TextButton(onClick = { deleteDiaryDate = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}

@Composable
private fun LookCustomStepSheet(onAdd: (String, String, String) -> Unit, onDismiss: () -> Unit) {
    var period by rememberSaveable { mutableStateOf("am") }
    var title by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    AppSheet(
        title = stringResource(R.string.look_skin_custom_title), onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.common_save), confirmEnabled = title.trim().isNotEmpty(),
        onConfirm = { onAdd(period, title, note) }
    ) {
        SectionTitle(stringResource(R.string.look_skin_custom_period))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("am", "pm").forEach { id ->
                FilterChip(
                    selected = period == id, onClick = { period = id },
                    label = { Text(lookOptionLabel("period", id), fontSize = 12.sp) }
                )
            }
        }
        OutlinedTextField(
            title, { title = it.take(LookCustomStepStore.MAX_TITLE) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.look_skin_custom_name)) }
        )
        OutlinedTextField(
            note, { note = it.take(LookCustomStepStore.MAX_NOTE) }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.look_skin_custom_note)) },
            placeholder = { Text(stringResource(R.string.look_skin_custom_note_hint), fontSize = 12.sp) },
            minLines = 2, maxLines = 4
        )
    }
}
