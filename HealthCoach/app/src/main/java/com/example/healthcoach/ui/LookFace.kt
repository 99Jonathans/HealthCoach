package com.example.healthcoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.analyzeLook
import com.example.healthcoach.clearLookDraft
import com.example.healthcoach.clearLookError
import com.example.healthcoach.data.LookAnalysis
import com.example.healthcoach.data.isGermanLanguage
import com.example.healthcoach.data.lookFaceSourcePath
import com.example.healthcoach.removeLookAnalysis
import com.example.healthcoach.setLookDraftPhoto
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LookFaceSection(vm: MainViewModel, onEditProfile: () -> Unit, onOpenSection: (LookSection) -> Unit) {
    val ctx = LocalContext.current
    val german = remember(ctx) { isGermanLanguage(ctx) }
    val analyses by vm.lookAnalyses.collectAsStateWithLifecycle()
    val draft by vm.lookDraft.collectAsStateWithLifecycle()
    val busy by vm.lookBusy.collectAsStateWithLifecycle()
    val error by vm.lookError.collectAsStateWithLifecycle()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var askDelete by remember { mutableStateOf<LookAnalysis?>(null) }
    val latestId = analyses.firstOrNull()?.id
    // Only a NEW latest analysis resets an older selection; rotation keeps the restored selection.
    var lastLatestId by rememberSaveable { mutableStateOf(latestId) }
    LaunchedEffect(latestId) {
        if (latestId != lastLatestId) {
            selectedId = null
            lastLatestId = latestId
        }
    }
    val selected = analyses.firstOrNull { it.id == selectedId } ?: analyses.firstOrNull()
    val selectedIndex = if (selected != null) analyses.indexOfFirst { it.id == selected.id } else -1
    val previous = analyses.getOrNull(selectedIndex + 1)
    // Newest saved analysis photo that still exists, else the pending draft photo (never a missing file).
    val faceSourcePath = remember(analyses, draft) { lookFaceSourcePath(analyses, draft) }
    val faceSourceAnalysis = analyses.firstOrNull { it.frontPath == faceSourcePath }
    val forecastSourceLabel = when {
        faceSourcePath.isBlank() -> null
        faceSourceAnalysis != null -> stringResource(R.string.look_forecast_source_analysis, formatIsoDate(faceSourceAnalysis.date, "MMMd"))
        else -> stringResource(R.string.look_forecast_source_draft)
    }

    fun mogLabelRes(score: Double): Int = when {
        score >= 8.0 -> R.string.look_face_mog_very_strong
        score >= 6.5 -> R.string.look_face_mog_above
        score >= 4.5 -> R.string.look_face_mog_average
        score >= 3.0 -> R.string.look_face_mog_below
        else -> R.string.look_face_mog_weak
    }
    fun mogColor(score: Double): Color = when {
        score >= 7.0 -> Green
        score >= 5.0 -> Gold
        score >= 3.5 -> Orange
        else -> Warn
    }

    val denied = { vm.say(ctx.getString(R.string.look_camera_permission)) }
    val frontSource = rememberLookPhotoSource(onPicked = { vm.setLookDraftPhoto(it, side = false) }, onDenied = denied)
    val sideSource = rememberLookPhotoSource(onPicked = { vm.setLookDraftPhoto(it, side = true) }, onDenied = denied)

    LazyColumn(
        Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (error != null) item("error") { LookErrorBanner(error!!) { vm.clearLookError() } }
        item("intro") {
            AppCard(stringResource(R.string.look_face_intro_title), Pink) {
                Text(stringResource(R.string.look_face_intro_text), color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
                listOf(
                    R.string.look_face_tip_1, R.string.look_face_tip_2, R.string.look_face_tip_3, R.string.look_face_tip_4
                ).forEach { res ->
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Box(Modifier.padding(top = 7.dp).size(4.dp).background(Pink, CircleShape))
                        Text(stringResource(res), fontSize = 12.5.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
                    }
                }
                Surface(shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.6f)) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Lock, null, tint = Green, modifier = Modifier.size(16.dp))
                        Text(stringResource(R.string.look_face_privacy), color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp, modifier = Modifier.weight(1f))
                    }
                }
                TextButton(onClick = onEditProfile, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text(stringResource(R.string.look_profile_edit), fontSize = 12.sp)
                }
            }
        }
        item("photos") {
            AppCard(stringResource(R.string.look_face_photos_title), Blue) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LookPhotoSlot(
                        title = stringResource(R.string.look_face_front), optional = false,
                        path = draft.frontPath, source = frontSource, busy = busy != null,
                        onRemove = { vm.clearLookDraft(side = false) }, modifier = Modifier.weight(1f)
                    )
                    LookPhotoSlot(
                        title = stringResource(R.string.look_face_side), optional = true,
                        path = draft.sidePath, source = sideSource, busy = busy != null,
                        onRemove = { vm.clearLookDraft(side = true) }, modifier = Modifier.weight(1f)
                    )
                }
                Text(stringResource(R.string.look_face_ai_note), color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp)
                val analyzing = busy == "analyze"
                Button(
                    onClick = { vm.analyzeLook() },
                    enabled = draft.frontPath.isNotBlank() && busy == null,
                    modifier = Modifier.fillMaxWidth().testTag("look_face_analyze")
                ) {
                    if (analyzing) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = currentColors.onAccent)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.look_face_analyzing))
                    } else {
                        Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(stringResource(R.string.look_face_analyze))
                    }
                }
                if (draft.frontPath.isNotBlank() || draft.sidePath.isNotBlank()) {
                    TextButton(onClick = { vm.clearLookDraft() }, enabled = busy == null) {
                        Text(stringResource(R.string.look_face_clear_draft), fontSize = 12.sp)
                    }
                }
            }
        }

        if (selected == null) {
            item("empty") {
                AppCard(stringResource(R.string.look_face_empty_title), Muted) {
                    Text(stringResource(R.string.look_face_empty_text), color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
                }
            }
        } else {
            item("result") {
                AppCard(
                    title = stringResource(R.string.look_face_result_title), accent = Green,
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (selected.id != analyses.firstOrNull()?.id) {
                                LookTag(stringResource(R.string.look_face_older), Muted)
                                Spacer(Modifier.width(4.dp))
                            }
                            IconButton(onClick = { askDelete = selected }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Filled.Delete, stringResource(R.string.look_face_delete_title), tint = Muted, modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LookPhotoFrame(selected.frontPath, Modifier.width(64.dp).height(80.dp), maxPx = 320)
                        Spacer(Modifier.width(10.dp))
                        LookScoreRing(selected.overall, lookScoreColor(selected.overall), size = 84.dp, caption = null)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                stringResource(lookScoreLabelRes(selected.overall)), style = MaterialTheme.typography.titleMedium,
                                color = lookScoreColor(selected.overall)
                            )
                            Text(formatIsoDate(selected.date, "yMMMd"), color = Muted, fontSize = 11.5.sp)
                            if (selected.sidePath.isNotBlank()) {
                                Text(
                                    stringResource(R.string.look_face_side_included), color = Muted, fontSize = 10.5.sp,
                                    maxLines = 1
                                )
                            }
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
                    val tags = buildList {
                        if (selected.cleanFaceShape.isNotBlank()) add(stringResource(R.string.look_face_shape_tag, lookOptionLabel("face", selected.cleanFaceShape)) to Blue)
                        if (selected.cleanSkinType.isNotBlank()) add(stringResource(R.string.look_face_skin_tag, lookOptionLabel("skin", selected.cleanSkinType)) to Pink)
                        if (selected.cleanUndertone.isNotBlank()) add(stringResource(R.string.look_face_undertone_tag, lookOptionLabel("undertone", selected.cleanUndertone)) to Gold)
                    }
                    if (tags.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            tags.forEach { (text, color) -> LookTag(text, color) }
                        }
                    }
                    Text(stringResource(R.string.look_face_result_disclaimer), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                }
            }
            selected.mogScore?.let { mog ->
                item("mog") {
                    AppCard(
                        stringResource(R.string.look_face_mog_title), accent = mogColor(mog),
                        modifier = Modifier.testTag("look_mog")
                    ) {
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                String.format(Locale.ROOT, "%.1f", mog), fontSize = 38.sp, fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Serif, color = mogColor(mog)
                            )
                            Text("/ 10", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
                            Spacer(Modifier.weight(1f))
                            LookTag(stringResource(mogLabelRes(mog)), mogColor(mog))
                        }
                        LinearProgressIndicator(
                            progress = { (mog / 10.0).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp), color = mogColor(mog),
                            trackColor = mogColor(mog).copy(alpha = 0.16f), strokeCap = StrokeCap.Round, drawStopIndicator = {}
                        )
                        if (selected.mogText.isNotBlank()) {
                            Text(selected.mogText, fontSize = 13.sp, lineHeight = 19.sp)
                        }
                        Text(stringResource(R.string.look_face_mog_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                    }
                }
            }
            item("scores") {
                AppCard(stringResource(R.string.look_face_scores_title), Blue) {
                    selected.scores.parts().forEach { part ->
                        LookScoreBar(lookOptionLabel("part", part.id), part.value)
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
            }
            if (selected.visualDescription.isNotBlank()) {
                item("visual") {
                    AppCard(stringResource(R.string.look_visual_desc_title), Purple) {
                        Text(selected.visualDescription, fontSize = 13.sp, lineHeight = 19.sp)
                        Text(stringResource(R.string.look_visual_desc_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                    }
                }
            }
            if (selected.tips.isNotEmpty()) {
                item("tips") {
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
                                            LookTag(lookOptionLabel("tip", tip.category), Orange)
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
            }
            if (selected.skinTips.isNotEmpty() || selected.scores.skin > 0) {
                item("skin") {
                    AppCard(
                        stringResource(R.string.look_face_skin_title), Pink,
                        trailing = { LookLinkButton(stringResource(R.string.look_face_to_skin)) { onOpenSection(LookSection.SKIN) } }
                    ) {
                        LookScoreBar(lookOptionLabel("part", "skin"), selected.scores.skin, Pink)
                        selected.skinTips.forEach { s ->
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Box(Modifier.padding(top = 7.dp).size(4.dp).background(Pink, CircleShape))
                                Text(s, fontSize = 12.5.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            if (selected.hairRecommended.isNotEmpty() || selected.hairAvoid.isNotEmpty() || selected.barberTip.isNotBlank()) {
                item("hair") {
                    AppCard(
                        stringResource(R.string.look_face_hair_title), Purple,
                        trailing = { LookLinkButton(stringResource(R.string.look_face_to_hair)) { onOpenSection(LookSection.HAIR) } }
                    ) {
                        if (selected.hairRecommended.isNotEmpty()) {
                            SectionTitle(stringResource(R.string.look_face_hair_rec))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                selected.hairRecommended.forEach { LookTag(it, Green) }
                            }
                        }
                        if (selected.hairAvoid.isNotEmpty()) {
                            SectionTitle(stringResource(R.string.look_face_hair_avoid))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                selected.hairAvoid.forEach { LookTag(it, Orange) }
                            }
                        }
                        if (selected.barberTip.isNotBlank()) {
                            LookBarberTip(selected.barberTip) { copyLookText(ctx, vm, selected.barberTip) }
                        }
                    }
                }
            }
            if (selected.styleTips.isNotEmpty()) {
                item("style") {
                    AppCard(
                        stringResource(R.string.look_face_style_title), Gold,
                        trailing = { LookLinkButton(stringResource(R.string.look_face_to_style)) { onOpenSection(LookSection.STYLE) } }
                    ) {
                        selected.styleTips.forEach { s ->
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Box(Modifier.padding(top = 7.dp).size(4.dp).background(Gold, CircleShape))
                                Text(s, fontSize = 12.5.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            if (analyses.size >= 2) {
                item("history") {
                    AppCard(
                        stringResource(R.string.look_face_history_title), Blue,
                        trailing = { Text(stringResource(R.string.look_face_history_count, analyses.size), color = Muted, fontSize = 11.sp) }
                    ) {
                        val chrono = analyses.sortedBy { it.createdTs }
                        Sparkline(chrono.map { it.overall.toFloat() }, Blue, height = 42.dp)
                        Text(stringResource(R.string.look_face_history_hint), color = Muted, fontSize = 10.5.sp)
                        analyses.forEachIndexed { idx, a ->
                            val older = analyses.getOrNull(idx + 1)
                            val delta = older?.let { a.overall - it.overall }
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { selectedId = a.id }
                                    .padding(horizontal = 4.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(formatIsoDate(a.date, "MMMd"), color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(58.dp))
                                Text(a.overall.toString(), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = lookScoreColor(a.overall))
                                Spacer(Modifier.width(6.dp))
                                if (delta != null) {
                                    Text(
                                        when { delta > 0 -> "+$delta"; delta < 0 -> "$delta"; else -> "±0" },
                                        color = if (delta > 0) Green else if (delta < 0) Orange else Muted, fontSize = 11.sp
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                if (a.id == selected.id) LookTag(stringResource(R.string.look_face_selected), Green)
                                else Icon(Icons.Filled.ChevronRight, null, tint = Muted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        item("forecast") {
            LookForecastCard(vm, "face", hasPhoto = faceSourcePath.isNotBlank(), sourceLabel = forecastSourceLabel)
        }
    }

    askDelete?.let { a ->
        AlertDialog(
            onDismissRequest = { askDelete = null },
            title = { Text(stringResource(R.string.look_face_delete_title)) },
            text = { Text(stringResource(R.string.look_face_delete_text, formatIsoDate(a.date, "yMMMd"))) },
            confirmButton = {
                TextButton(onClick = {
                    if (selectedId == a.id) selectedId = null
                    vm.removeLookAnalysis(a.id)
                    askDelete = null
                }) { Text(stringResource(R.string.common_delete), color = Warn) }
            },
            dismissButton = { TextButton(onClick = { askDelete = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}
