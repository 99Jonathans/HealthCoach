package com.example.healthcoach.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.data.LOOK_FORECAST_GOALS
import com.example.healthcoach.data.LOOK_FORECAST_MAX_NOTE
import com.example.healthcoach.data.LOOK_FORECAST_MONTH_OPTIONS
import com.example.healthcoach.removeLookForecast
import com.example.healthcoach.startLookForecast

@Composable
private fun forecastGoalRes(goal: String): Int = when (goal) {
    "routine" -> R.string.look_forecast_goal_routine
    "overall" -> R.string.look_forecast_goal_overall
    "muscle" -> R.string.look_forecast_goal_muscle
    "fat" -> R.string.look_forecast_goal_fat
    else -> R.string.look_forecast_goal_recomp
}

@Composable
private fun forecastMonthsText(months: Int): String =
    if (months == 1) stringResource(R.string.look_forecast_month_one)
    else stringResource(R.string.look_forecast_months_n, months)

/**
 * Card for realistic AI progress previews: choose time frame, goal and an optional plan, let the AI
 * think first and render a realistic image, and keep the local previews (newest first, max 6).
 * Used in the Face tab (face/skin routine) and the Form tab (physique/training).
 * [sourceLabel] names the photo that will be sent, so the user knows what goes to the AI provider.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LookForecastCard(vm: MainViewModel, kind: String, hasPhoto: Boolean, sourceLabel: String? = null) {
    val forecasts by vm.lookForecasts.collectAsStateWithLifecycle()
    val busy by vm.lookBusy.collectAsStateWithLifecycle()
    val mine = remember(forecasts, kind) { forecasts.filter { it.kind == kind } }
    val goals = remember(kind) { LOOK_FORECAST_GOALS[kind].orEmpty() }
    var months by rememberSaveable(kind) { mutableIntStateOf(3) }
    var goal by rememberSaveable(kind) { mutableStateOf(goals.firstOrNull() ?: "routine") }
    var note by rememberSaveable(kind) { mutableStateOf("") }
    var openId by remember { mutableStateOf<String?>(null) }
    val running = busy == "forecast"
    // Settings stay locked while a job runs so the result clearly matches the shown choices.
    val inputsEnabled = busy == null

    AppCard(
        title = stringResource(R.string.look_forecast_title), accent = Pink,
        modifier = Modifier.testTag("look_forecast_card")
    ) {
        Text(
            stringResource(if (kind == "body") R.string.look_forecast_sub_body else R.string.look_forecast_sub_face),
            color = Muted, fontSize = 12.5.sp, lineHeight = 18.sp
        )
        if (hasPhoto && !sourceLabel.isNullOrBlank()) {
            Text(
                stringResource(R.string.look_forecast_source, sourceLabel),
                color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp
            )
        }
        SectionTitle(stringResource(R.string.look_forecast_months))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LOOK_FORECAST_MONTH_OPTIONS.forEach { m ->
                FilterChip(
                    selected = months == m, onClick = { months = m }, enabled = inputsEnabled,
                    label = { Text(forecastMonthsText(m), fontSize = 12.sp, maxLines = 1) },
                    modifier = Modifier.testTag("look_forecast_month_$m")
                )
            }
        }
        SectionTitle(stringResource(R.string.look_forecast_goal))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            goals.forEach { id ->
                FilterChip(
                    selected = goal == id, onClick = { goal = id }, enabled = inputsEnabled,
                    label = { Text(stringResource(forecastGoalRes(id)), fontSize = 12.sp, maxLines = 1) },
                    modifier = Modifier.testTag("look_forecast_goal_$id")
                )
            }
        }
        OutlinedTextField(
            value = note, onValueChange = { note = it.take(LOOK_FORECAST_MAX_NOTE) }, modifier = Modifier.fillMaxWidth(),
            enabled = inputsEnabled,
            label = { Text(stringResource(R.string.look_forecast_note_label), fontSize = 12.sp) },
            placeholder = { Text(stringResource(R.string.look_forecast_note_hint), fontSize = 12.sp) },
            minLines = 1, maxLines = 3
        )
        Button(
            onClick = { vm.startLookForecast(kind, months, goal, note) }, enabled = hasPhoto && busy == null,
            modifier = Modifier.fillMaxWidth().testTag("look_forecast_run")
        ) {
            if (running) {
                CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = currentColors.onAccent)
                Spacer(Modifier.width(7.dp))
                Text(stringResource(R.string.look_forecast_running), fontSize = 12.5.sp)
            } else {
                Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.look_forecast_button), fontSize = 13.sp)
            }
        }
        if (!hasPhoto) {
            Text(
                stringResource(if (kind == "body") R.string.look_forecast_need_photo_body else R.string.look_forecast_need_photo_face),
                color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp
            )
        }
        Text(
            stringResource(if (kind == "body") R.string.look_forecast_ai_note_body else R.string.look_forecast_ai_note_face),
            color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp
        )
        Text(stringResource(R.string.look_forecast_honest_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)

        if (mine.isNotEmpty()) {
            SectionTitle(stringResource(R.string.look_forecast_saved_title))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                mine.forEach { f ->
                    val monthsText = forecastMonthsText(f.months)
                    val goalText = stringResource(forecastGoalRes(f.goal))
                    Column(
                        Modifier.width(112.dp).clip(RoundedCornerShape(12.dp)).clickable { openId = f.id },
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        LookPhotoFrame(
                            f.path, Modifier.fillMaxWidth().height(140.dp), maxPx = 420,
                            contentDescription = stringResource(R.string.look_forecast_a11y_item, monthsText, goalText)
                        )
                        Text(
                            monthsText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            goalText, color = Muted, fontSize = 10.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    val open = openId?.let { id -> mine.firstOrNull { it.id == id } }
    if (open != null) {
        var confirmDelete by remember(open.id) { mutableStateOf(false) }
        val openMonths = forecastMonthsText(open.months)
        val openGoal = stringResource(forecastGoalRes(open.goal))
        AlertDialog(
            onDismissRequest = { openId = null },
            title = { Text(stringResource(R.string.look_forecast_title), style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(
                    Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    var showBefore by remember(open.sourcePath) { mutableStateOf(false) }
                    LaunchedEffect(open.sourcePath) {
                        showBefore = withContext(Dispatchers.IO) { open.sourcePath.isNotBlank() && java.io.File(open.sourcePath).isFile }
                    }
                    val previewDesc = stringResource(R.string.look_forecast_a11y_item, openMonths, openGoal)
                    if (showBefore) {
                        val beforeLabel = stringResource(R.string.look_form_before)
                        val afterLabel = stringResource(R.string.look_form_after)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                Triple(open.sourcePath, beforeLabel, stringResource(R.string.look_forecast_a11y_before)),
                                Triple(open.path, afterLabel, previewDesc)
                            ).forEach { (p, label, desc) ->
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    LookPhotoFrame(
                                        p, Modifier.fillMaxWidth().height(190.dp), maxPx = 520, scale = ContentScale.Crop,
                                        contentDescription = desc
                                    )
                                    Text(
                                        label, color = Muted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    } else {
                        LookPhotoFrame(
                            open.path, Modifier.fillMaxWidth().height(300.dp), maxPx = 960, scale = ContentScale.Fit,
                            contentDescription = previewDesc
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LookTag(openMonths, Pink)
                        LookTag(openGoal, Purple)
                    }
                    if (open.note.isNotBlank()) {
                        Text(
                            stringResource(R.string.look_forecast_plan_label, open.note),
                            color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp
                        )
                    }
                    if (open.summary.isNotBlank()) {
                        SectionTitle(stringResource(R.string.look_forecast_realistic_title))
                        Text(open.summary, fontSize = 13.sp, lineHeight = 19.sp)
                    }
                    Text(stringResource(R.string.look_forecast_honest_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                    TextButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Filled.Delete, null, tint = Warn, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.look_forecast_delete), color = Warn, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { openId = null }) { Text(stringResource(R.string.common_close)) } },
            dismissButton = {
                TextButton(onClick = {
                    months = open.months
                    goal = open.goal
                    note = open.note.take(LOOK_FORECAST_MAX_NOTE)
                    openId = null
                }) { Text(stringResource(R.string.look_forecast_reuse)) }
            }
        )
        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text(stringResource(R.string.look_forecast_delete_title)) },
                text = { Text(stringResource(R.string.look_forecast_delete_text)) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDelete = false
                        openId = null
                        vm.removeLookForecast(open.id)
                    }) { Text(stringResource(R.string.common_delete), color = Warn) }
                },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.common_cancel)) } }
            )
        }
    }
}
