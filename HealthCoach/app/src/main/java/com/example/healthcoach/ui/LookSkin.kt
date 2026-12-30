package com.example.healthcoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.clearLookError
import com.example.healthcoach.data.body
import com.example.healthcoach.data.groomingChecks
import com.example.healthcoach.data.isGermanLanguage
import com.example.healthcoach.data.lookHabitsDoneOn
import com.example.healthcoach.data.skinAdherence
import com.example.healthcoach.data.skinRoutine
import com.example.healthcoach.data.skinTipsFor
import com.example.healthcoach.data.title
import com.example.healthcoach.deleteSkinDiary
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
    val diary by vm.lookDiary.collectAsStateWithLifecycle()
    val analyses by vm.lookAnalyses.collectAsStateWithLifecycle()
    val error by vm.lookError.collectAsStateWithLifecycle()
    val todayKey by vm.todayKey.collectAsStateWithLifecycle()
    val today = remember(todayKey) { runCatching { LocalDate.parse(todayKey) }.getOrDefault(LocalDate.now()) }
    val routine = remember(profile) { skinRoutine(profile) }
    val grooming = remember(profile) { groomingChecks(profile) }
    val doneToday = lookHabitsDoneOn(habits, today)
    val adherence = remember(habits, profile, today) { skinAdherence(habits, profile, today) }
    val tips = remember(profile) { skinTipsFor(profile) }
    val latest = analyses.firstOrNull()
    val todayEntry = diary.firstOrNull { it.date == todayKey }
    val doneCount = routine.count { it.id in doneToday }
    val progress = if (routine.isEmpty()) 0f else doneCount.toFloat() / routine.size

    var condition by remember { mutableStateOf(todayEntry?.condition ?: 0) }
    var note by remember { mutableStateOf(todayEntry?.note.orEmpty()) }
    LaunchedEffect(todayKey, todayEntry?.ts, todayEntry?.condition, todayEntry?.note) {
        condition = todayEntry?.condition ?: 0
        note = todayEntry?.note.orEmpty()
    }
    var showAllTips by remember { mutableStateOf(false) }
    var askDeleteDiary by remember { mutableStateOf(false) }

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
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                listOf("am" to Gold, "pm" to Pink).forEach { (period, accent) ->
                    val steps = routine.filter { it.period == period }
                    if (steps.isNotEmpty()) {
                        SectionTitle(lookOptionLabel("period", period))
                        steps.forEach { step ->
                            LookCheckRow(
                                id = step.id, checked = step.id in doneToday, title = step.title(german),
                                body = step.body(german), accent = accent
                            ) { vm.toggleLookHabit(step.id, today) }
                        }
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
                SectionTitle(stringResource(R.string.look_skin_diary_today, formatIsoDate(todayKey, "MMMd")))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..5).forEach { i ->
                        val sel = condition == i
                        val accent = skinConditionColor(i)
                        Surface(
                            onClick = { condition = i }, shape = CircleShape,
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
                    if (condition in 1..5) skinConditionLabel(condition) else stringResource(R.string.look_skin_diary_pick),
                    color = if (condition in 1..5) skinConditionColor(condition) else Muted,
                    fontSize = 12.sp, fontWeight = if (condition in 1..5) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    note, { note = it.take(160) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.look_skin_diary_note_label)) },
                    placeholder = { Text(stringResource(R.string.look_skin_diary_note_hint), fontSize = 12.sp) },
                    minLines = 2, maxLines = 4
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.saveSkinDiary(condition, note, today) },
                        enabled = condition in 1..5, modifier = Modifier.weight(1f).testTag("look_diary_save")
                    ) {
                        Text(stringResource(if (todayEntry != null) R.string.look_skin_diary_update else R.string.look_skin_diary_save), fontSize = 13.sp)
                    }
                    if (todayEntry != null) {
                        TextButton(onClick = { askDeleteDiary = true }) {
                            Icon(Icons.Filled.Delete, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(stringResource(R.string.look_skin_diary_delete_today), fontSize = 12.sp, color = Muted)
                        }
                    }
                }
                if (diary.isNotEmpty()) {
                    HorizontalDivider(color = Line.copy(alpha = 0.5f))
                    SectionTitle(stringResource(R.string.look_skin_diary_history))
                    diary.reversed().take(8).forEachIndexed { idx, e ->
                        val col = skinConditionColor(e.condition)
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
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
                        }
                        if (idx != minOf(diary.size, 8) - 1) HorizontalDivider(color = Line.copy(alpha = 0.35f))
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
                        body = item.body(german), accent = Blue
                    ) { vm.toggleLookHabit(item.id, today) }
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

    if (askDeleteDiary) {
        AlertDialog(
            onDismissRequest = { askDeleteDiary = false },
            title = { Text(stringResource(R.string.look_skin_diary_delete_title)) },
            text = { Text(stringResource(R.string.look_skin_diary_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteSkinDiary(todayKey)
                    askDeleteDiary = false
                }) { Text(stringResource(R.string.common_delete), color = Warn) }
            },
            dismissButton = { TextButton(onClick = { askDeleteDiary = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}
