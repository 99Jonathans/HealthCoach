package com.example.healthcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.analyzeLookPhysique
import com.example.healthcoach.clearLookError
import com.example.healthcoach.data.PhysiqueAnalysis
import com.example.healthcoach.removeLookPhysique
import java.util.Locale
import kotlin.math.abs

/**
 * Honest AI physique check for the Form tab: 0-100 parts, honest 1-10 rating, strengths, concrete
 * tips and the detailed visual description that also feeds the Look AI chat.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LookPhysiqueSection(vm: MainViewModel, hasPhoto: Boolean, sourceLabel: String?) {
    val checks by vm.lookPhysique.collectAsStateWithLifecycle()
    val busy by vm.lookBusy.collectAsStateWithLifecycle()
    val error by vm.lookError.collectAsStateWithLifecycle()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var askDelete by remember { mutableStateOf<PhysiqueAnalysis?>(null) }
    val latestId = checks.firstOrNull()?.id
    // Only a NEW latest check resets an older selection; rotation keeps the restored selection.
    var lastLatestId by rememberSaveable { mutableStateOf(latestId) }
    LaunchedEffect(latestId) {
        if (latestId != lastLatestId) {
            selectedId = null
            lastLatestId = latestId
        }
    }
    val selected = checks.firstOrNull { it.id == selectedId } ?: checks.firstOrNull()
    val selectedIndex = if (selected != null) checks.indexOfFirst { it.id == selected.id } else -1
    val previous = checks.getOrNull(selectedIndex + 1)
    val running = busy == "physique"

    fun ratingLabelRes(score: Double): Int = when {
        score >= 8.0 -> R.string.look_face_mog_very_strong
        score >= 6.5 -> R.string.look_face_mog_above
        score >= 4.5 -> R.string.look_face_mog_average
        score >= 3.0 -> R.string.look_face_mog_below
        else -> R.string.look_face_mog_weak
    }
    fun ratingColor(score: Double): Color = when {
        score >= 7.0 -> Green
        score >= 5.0 -> Gold
        score >= 3.5 -> Orange
        else -> Warn
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppCard(
            stringResource(R.string.look_physique_title), Green, style = CardStyle.Elevated,
            modifier = Modifier.testTag("look_physique_card")
        ) {
            Text(stringResource(R.string.look_physique_sub), color = Muted, fontSize = 12.5.sp, lineHeight = 18.sp)
            if (hasPhoto && !sourceLabel.isNullOrBlank()) {
                Text(
                    stringResource(R.string.look_physique_source, sourceLabel),
                    color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp
                )
            }
            Button(
                onClick = { vm.analyzeLookPhysique() },
                enabled = hasPhoto && busy == null,
                modifier = Modifier.fillMaxWidth().testTag("look_physique_analyze")
            ) {
                if (running) {
                    CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = currentColors.onAccent)
                    Spacer(Modifier.width(7.dp))
                    Text(stringResource(R.string.look_physique_analyzing), fontSize = 12.5.sp)
                } else {
                    Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.look_physique_analyze), fontSize = 13.sp)
                }
            }
            if (!hasPhoto) {
                Text(stringResource(R.string.look_physique_need_photo), color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp)
            }
            if (error != null) LookErrorBanner(error!!) { vm.clearLookError() }
            Text(stringResource(R.string.look_physique_ai_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
            Text(stringResource(R.string.look_physique_disclaimer), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
            if (checks.isEmpty()) {
                Text(stringResource(R.string.look_physique_empty), color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp)
            }
        }

        if (selected != null) {
            AppCard(
                stringResource(R.string.look_physique_result_title), accent = Green,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (selected.id != checks.firstOrNull()?.id) {
                            LookTag(stringResource(R.string.look_face_older), Muted)
                            Spacer(Modifier.width(4.dp))
                        }
                        IconButton(onClick = { askDelete = selected }, modifier = Modifier.size(48.dp)) {
                            Icon(
                                Icons.Filled.Delete, stringResource(R.string.look_physique_delete_title),
                                tint = Muted, modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LookPhotoFrame(
                        selected.photoPath, Modifier.width(64.dp).height(80.dp), maxPx = 320,
                        placeholder = Icons.Filled.FitnessCenter,
                        contentDescription = stringResource(R.string.look_form_photo_a11y, formatIsoDate(selected.date, "MMMd"))
                    )
                    Spacer(Modifier.width(10.dp))
                    LookScoreRing(selected.overall, lookScoreColor(selected.overall), size = 84.dp, caption = null)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            stringResource(lookScoreLabelRes(selected.overall)), style = MaterialTheme.typography.titleMedium,
                            color = lookScoreColor(selected.overall)
                        )
                        Text(formatIsoDate(selected.date, "yMMMd"), color = Muted, fontSize = 11.5.sp)
                    }
                }
                if (previous != null) {
                    val d = selected.overall - previous.overall
                    LookTag(
                        when {
                            d > 0 -> stringResource(R.string.look_face_delta_up, abs(d))
                            d < 0 -> stringResource(R.string.look_face_delta_down, abs(d))
                            else -> stringResource(R.string.look_face_delta_same)
                        },
                        when { d > 0 -> Green; d < 0 -> Orange; else -> Muted }
                    )
                }
                if (selected.summary.isNotBlank()) {
                    Text(selected.summary, fontSize = 13.sp, lineHeight = 19.sp)
                }
                Text(stringResource(R.string.look_physique_result_disclaimer), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
            }

            selected.rating?.let { rating ->
                AppCard(
                    stringResource(R.string.look_physique_rating_title), accent = ratingColor(rating),
                    modifier = Modifier.testTag("look_physique_rating")
                ) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            String.format(Locale.ROOT, "%.1f", rating), fontSize = 38.sp, fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Serif, color = ratingColor(rating)
                        )
                        Text("/ 10", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
                        Spacer(Modifier.weight(1f))
                        LookTag(stringResource(ratingLabelRes(rating)), ratingColor(rating))
                    }
                    LinearProgressIndicator(
                        progress = { (rating / 10.0).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp), color = ratingColor(rating),
                        trackColor = ratingColor(rating).copy(alpha = 0.16f), strokeCap = StrokeCap.Round, drawStopIndicator = {}
                    )
                    if (selected.ratingText.isNotBlank()) {
                        Text(selected.ratingText, fontSize = 13.sp, lineHeight = 19.sp)
                    }
                    Text(stringResource(R.string.look_physique_rating_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                }
            }

            AppCard(stringResource(R.string.look_face_scores_title), Blue) {
                selected.scores.parts().forEach { part ->
                    LookScoreBar(lookOptionLabel("physique", part.id), part.value)
                }
                if (selected.strengths.isNotEmpty()) {
                    HorizontalDivider(color = Line.copy(alpha = 0.6f))
                    SectionTitle(stringResource(R.string.look_face_strengths))
                    selected.strengths.forEach { s ->
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Icon(Icons.Filled.Check, null, tint = Green, modifier = Modifier.size(15.dp))
                            Text(s, fontSize = 12.5.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            if (selected.tips.isNotEmpty()) {
                AppCard(stringResource(R.string.look_face_tips_title), Orange) {
                    selected.tips.sortedWith(compareBy<com.example.healthcoach.data.LookTip> { it.priority }.thenBy { it.category })
                        .forEachIndexed { idx, tip ->
                            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                Surface(shape = CircleShape, color = Orange.copy(alpha = 0.16f), modifier = Modifier.size(24.dp)) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text((idx + 1).toString(), color = Orange, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        LookTag(lookOptionLabel("physique_tip", tip.category), Orange)
                                        if (tip.priority == 1) LookTag(stringResource(R.string.look_face_priority), Green)
                                    }
                                    Text(tip.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(tip.text, color = Muted, fontSize = 12.5.sp, lineHeight = 18.sp)
                                }
                            }
                            if (idx != selected.tips.lastIndex) HorizontalDivider(color = Line.copy(alpha = 0.45f))
                        }
                }
            }

            if (selected.visualDescription.isNotBlank()) {
                AppCard(stringResource(R.string.look_visual_desc_title), Purple) {
                    Text(selected.visualDescription, fontSize = 13.sp, lineHeight = 19.sp)
                    Text(stringResource(R.string.look_visual_desc_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                }
            }

            if (checks.size >= 2) {
                AppCard(
                    stringResource(R.string.look_face_history_title), Blue,
                    trailing = { Text(pluralStringResource(R.plurals.look_physique_history_count, checks.size, checks.size), color = Muted, fontSize = 11.sp) }
                ) {
                    val chrono = checks.sortedBy { it.createdTs }
                    Sparkline(chrono.map { it.overall.toFloat() }, Blue, height = 42.dp)
                    Text(stringResource(R.string.look_face_history_hint), color = Muted, fontSize = 10.5.sp)
                    checks.forEachIndexed { idx, c ->
                        val older = checks.getOrNull(idx + 1)
                        val delta = older?.let { c.overall - it.overall }
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { selectedId = c.id }
                                .padding(horizontal = 4.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(formatIsoDate(c.date, "MMMd"), color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(58.dp))
                            Text(c.overall.toString(), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = lookScoreColor(c.overall))
                            Spacer(Modifier.width(6.dp))
                            if (delta != null) {
                                Text(
                                    when { delta > 0 -> "+$delta"; delta < 0 -> "$delta"; else -> "±0" },
                                    color = if (delta > 0) Green else if (delta < 0) Orange else Muted, fontSize = 11.sp
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            if (c.id == selected.id) LookTag(stringResource(R.string.look_face_selected), Green)
                            else Icon(Icons.Filled.ChevronRight, null, tint = Muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    askDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { askDelete = null },
            title = { Text(stringResource(R.string.look_physique_delete_title)) },
            text = { Text(stringResource(R.string.look_physique_delete_text, formatIsoDate(c.date, "yMMMd"))) },
            confirmButton = {
                TextButton(onClick = {
                    if (selectedId == c.id) selectedId = null
                    vm.removeLookPhysique(c.id)
                    askDelete = null
                }) { Text(stringResource(R.string.common_delete), color = Warn) }
            },
            dismissButton = { TextButton(onClick = { askDelete = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}
