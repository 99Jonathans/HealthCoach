package com.example.healthcoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.clearLookError
import com.example.healthcoach.data.HairMatch
import com.example.healthcoach.data.HairStyle
import com.example.healthcoach.data.LookProfile
import com.example.healthcoach.data.LookTip
import com.example.healthcoach.data.LookTryOn
import com.example.healthcoach.data.barberText
import com.example.healthcoach.data.careText
import com.example.healthcoach.data.description
import com.example.healthcoach.data.displayName
import com.example.healthcoach.data.hairStyleById
import com.example.healthcoach.data.isGermanLanguage
import com.example.healthcoach.data.matchHairNames
import com.example.healthcoach.data.matchHairStyles
import com.example.healthcoach.removeLookTryOn
import com.example.healthcoach.startLookTryOn
import com.example.healthcoach.toggleLookFavorite

private val HAIR_FILTERS = listOf("all", "fav", "short", "medium", "long")

@Composable
private fun hairFilterLabel(id: String): String = stringResource(
    when (id) {
        "fav" -> R.string.look_hair_filter_fav
        "short" -> R.string.look_opt_length_short
        "medium" -> R.string.look_opt_length_medium
        "long" -> R.string.look_opt_length_long
        else -> R.string.look_hair_filter_all
    }
)

@Composable
private fun hairReasonLabel(reason: String): String = stringResource(
    when (reason) {
        "face" -> R.string.look_hair_reason_face
        "texture" -> R.string.look_hair_reason_texture
        "length" -> R.string.look_hair_reason_length
        "effort" -> R.string.look_hair_reason_effort
        else -> R.string.look_hair_reason_goal
    }
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LookHairSection(vm: MainViewModel, onEditProfile: () -> Unit, onOpenFace: () -> Unit) {
    val ctx = LocalContext.current
    val german = remember(ctx) { isGermanLanguage(ctx) }
    val profile by vm.lookProfile.collectAsStateWithLifecycle()
    val analyses by vm.lookAnalyses.collectAsStateWithLifecycle()
    val favorites by vm.lookFavorites.collectAsStateWithLifecycle()
    val error by vm.lookError.collectAsStateWithLifecycle()
    val draft by vm.lookDraft.collectAsStateWithLifecycle()
    val tryOns by vm.lookTryOns.collectAsStateWithLifecycle()
    val busy by vm.lookBusy.collectAsStateWithLifecycle()
    // Newest saved analysis photo that still exists, else the pending draft photo (never a missing file).
    val hasPhoto = remember(analyses, draft) {
        com.example.healthcoach.data.lookFaceSourcePath(analyses, draft).isNotBlank()
    }
    val matches = remember(profile) { matchHairStyles(profile) }
    var filter by rememberSaveable { mutableStateOf("all") }
    var openStyleId by remember { mutableStateOf<String?>(null) }
    val shown = remember(matches, favorites, filter) {
        matches.filter { m ->
            when (filter) {
                "fav" -> m.style.id in favorites
                "short", "medium", "long" -> m.style.length == filter
                else -> true
            }
        }
    }
    val profileStarted = profile.faceShape.isNotBlank() || profile.hairTexture.isNotBlank() ||
        profile.hairLength.isNotBlank() || profile.hairEffort.isNotBlank() || profile.styleGoal.isNotBlank()
    val latest = analyses.firstOrNull()
    val recStyles = remember(latest?.id, latest?.hairRecommended) { matchHairNames(latest?.hairRecommended.orEmpty()) }

    LazyColumn(
        Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (error != null) item("error") { LookErrorBanner(error!!) { vm.clearLookError() } }
        item("profile") {
            AppCard(
                stringResource(R.string.look_hair_profile_title), Blue,
                trailing = {
                    LookLinkButton(stringResource(if (profileStarted) R.string.look_profile_edit else R.string.look_profile_fill)) { onEditProfile() }
                }
            ) {
                Text(stringResource(R.string.look_hair_profile_note), color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
                LookProfileChips(profile)
            }
        }
        if (profileStarted) {
            item("top") {
                AppCard(stringResource(R.string.look_hair_top_title), Purple) {
                    matches.take(3).forEachIndexed { idx, m ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .clickable { openStyleId = m.style.id }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(shape = CircleShape, color = Purple.copy(alpha = 0.16f), modifier = Modifier.size(26.dp)) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text((idx + 1).toString(), color = Purple, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(m.style.displayName(german), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                if (m.reasons.isNotEmpty()) {
                                    val reasonParts = ArrayList<String>()
                                    for (reason in m.reasons) reasonParts.add(hairReasonLabel(reason))
                                    Text(
                                        reasonParts.joinToString(" · "),
                                        color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            LookTag(stringResource(R.string.look_hair_match_score, m.score), Purple)
                            Icon(Icons.Filled.ChevronRight, null, tint = Muted, modifier = Modifier.size(18.dp))
                        }
                        if (idx < 2) androidx.compose.material3.HorizontalDivider(color = Line.copy(alpha = 0.4f))
                    }
                    Text(stringResource(R.string.look_hair_top_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                }
            }
        }
        if (latest != null && (recStyles.isNotEmpty() || latest.hairAvoid.isNotEmpty() || latest.barberTip.isNotBlank())) {
            item("analysis") {
                AppCard(stringResource(R.string.look_hair_analysis_title), Green) {
                    if (latest.hairRecommended.isNotEmpty()) {
                        SectionTitle(stringResource(R.string.look_face_hair_rec))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            latest.hairRecommended.forEach { name ->
                                val style = recStyles.firstOrNull { it.nameEn.equals(name, true) || it.nameDe.equals(name, true) }
                                    ?: recStyles.firstOrNull { s ->
                                        name.contains(s.nameEn, true) || s.nameEn.contains(name, true) || name.contains(s.nameDe, true)
                                    }
                                if (style != null) {
                                    Surface(
                                        onClick = { openStyleId = style.id }, shape = RoundedCornerShape(10.dp),
                                        color = Green.copy(alpha = 0.12f), border = BorderStroke(1.dp, Green.copy(alpha = 0.28f))
                                    ) {
                                        Text(
                                            style.displayName(german), Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            color = Green, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                } else {
                                    LookTag(name, Green)
                                }
                            }
                        }
                    }
                    if (latest.hairAvoid.isNotEmpty()) {
                        SectionTitle(stringResource(R.string.look_face_hair_avoid))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            latest.hairAvoid.forEach { LookTag(it, Orange) }
                        }
                    }
                    if (latest.barberTip.isNotBlank()) {
                        LookBarberTip(latest.barberTip) { copyLookText(ctx, vm, latest.barberTip) }
                    }
                    Text(stringResource(R.string.look_face_result_disclaimer), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                }
            }
        }
        item("ai") {
            AppCard(stringResource(R.string.look_hair_ai_title), Purple) {
                LookAiAdviceBlock("hair", Purple, vm)
            }
        }
        if (tryOns.isNotEmpty()) {
            item("tryons") {
                AppCard(stringResource(R.string.look_tryon_title), Pink) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        tryOns.forEach { t ->
                            val style = hairStyleById(t.styleId) ?: return@forEach
                            Column(
                                Modifier.width(92.dp).clip(RoundedCornerShape(12.dp)).clickable { openStyleId = t.styleId },
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                LookPhotoFrame(
                                    t.path, Modifier.fillMaxWidth().height(118.dp), maxPx = 320,
                                    contentDescription = stringResource(R.string.look_tryon_a11y, style.displayName(german))
                                )
                                Text(
                                    style.displayName(german), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Text(stringResource(R.string.look_tryon_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                }
            }
        }
        item("filters") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SectionTitle(stringResource(R.string.look_hair_all_title, shown.size))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HAIR_FILTERS.forEach { id ->
                        FilterChip(
                            selected = filter == id, onClick = { filter = id },
                            label = { Text(hairFilterLabel(id), fontSize = 12.sp, maxLines = 1) },
                            modifier = Modifier.testTag("look_hair_filter_$id")
                        )
                    }
                }
            }
        }
        if (shown.isEmpty()) {
            item("empty") {
                AppCard(stringResource(R.string.look_hair_empty_title), Muted) {
                    Text(
                        stringResource(if (filter == "fav") R.string.look_hair_empty_fav else R.string.look_hair_empty_filter),
                        color = Muted, fontSize = 13.sp, lineHeight = 19.sp
                    )
                    if (filter == "fav") LookLinkButton(stringResource(R.string.look_hair_filter_all)) { filter = "all" }
                }
            }
        } else {
            items(shown, key = { it.style.id }) { m ->
                LookHairCard(
                    m, german, fav = m.style.id in favorites, accent = if (m.style.id == matches.first().style.id && profileStarted) Purple else Blue,
                    onToggleFav = { vm.toggleLookFavorite(m.style.id) }, onClick = { openStyleId = m.style.id }
                )
            }
        }
        item("disclaimer") {
            Text(
                stringResource(R.string.look_hair_disclaimer), color = Muted, fontSize = 11.sp, lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    val openStyle = openStyleId?.let { id -> matches.firstOrNull { it.style.id == id } }
    if (openStyle != null) {
        val styleTryOn = tryOns.firstOrNull { it.styleId == openStyle.style.id }
        LookHairDetailDialog(
            match = openStyle, german = german, favorite = openStyle.style.id in favorites,
            tryOn = styleTryOn, hasPhoto = hasPhoto, actionBusy = busy != null, running = busy == "tryon",
            error = error,
            onTryOn = { vm.startLookTryOn(openStyle.style.id) },
            onRemoveTryOn = { styleTryOn?.let { vm.removeLookTryOn(it.id) } },
            onDismissError = { vm.clearLookError() },
            onOpenFace = { openStyleId = null; onOpenFace() },
            onToggleFav = { vm.toggleLookFavorite(openStyle.style.id) },
            onCopy = { copyLookText(ctx, vm, it) }, onDismiss = { openStyleId = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookHairCard(
    m: HairMatch, german: Boolean, fav: Boolean, accent: Color, onToggleFav: () -> Unit, onClick: () -> Unit
) {
    AppCard(onClick = onClick, accent = accent, modifier = Modifier.testTag("look_hair_${m.style.id}")) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(16.dp), color = Surf2,
                border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)), modifier = Modifier.size(76.dp)
            ) {
                HairGlyph(m.style.glyph, accent, Modifier.fillMaxSize().padding(6.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        m.style.displayName(german), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    LookTag(stringResource(R.string.look_hair_match_score, m.score), accent)
                }
                Text(
                    m.style.description(german), color = Muted, fontSize = 12.sp, lineHeight = 16.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LookTag(lookOptionLabel("length", m.style.length), Muted)
                    LookTag(lookOptionLabel("effort", m.style.effort), Muted)
                    m.reasons.take(2).forEach { LookTag(hairReasonLabel(it), accent) }
                }
            }
            IconButton(onClick = onToggleFav, modifier = Modifier.size(34.dp)) {
                Icon(
                    if (fav) Icons.Filled.Star else Icons.Filled.StarBorder,
                    stringResource(if (fav) R.string.look_hair_fav_remove else R.string.look_hair_fav_add),
                    tint = if (fav) Gold else Muted, modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookHairDetailDialog(
    match: HairMatch, german: Boolean, favorite: Boolean,
    tryOn: LookTryOn?, hasPhoto: Boolean, actionBusy: Boolean, running: Boolean, error: String?,
    onTryOn: () -> Unit, onRemoveTryOn: () -> Unit, onDismissError: () -> Unit, onOpenFace: () -> Unit,
    onToggleFav: () -> Unit, onCopy: (String) -> Unit, onDismiss: () -> Unit
) {
    val s = match.style
    var confirmRemove by remember(s.id, tryOn?.id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.displayName(german), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (tryOn != null) {
                    LookPhotoFrame(
                        tryOn.path, Modifier.fillMaxWidth().height(230.dp), maxPx = 720,
                        contentDescription = stringResource(R.string.look_tryon_a11y, s.displayName(german))
                    )
                    TextButton(onClick = { confirmRemove = true }) {
                        Text(stringResource(R.string.look_tryon_delete), color = Warn, fontSize = 12.sp)
                    }
                }
                if (error != null) LookErrorBanner(error, onDismissError)
                Button(
                    onClick = onTryOn, enabled = hasPhoto && !actionBusy,
                    modifier = Modifier.fillMaxWidth().testTag("look_tryon_run")
                ) {
                    if (running) {
                        CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = currentColors.onAccent)
                        Spacer(Modifier.width(7.dp))
                        Text(stringResource(R.string.look_tryon_running), fontSize = 13.sp)
                    } else {
                        Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.look_tryon_open), fontSize = 13.sp)
                    }
                }
                if (hasPhoto) {
                    Text(stringResource(R.string.look_tryon_ai_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                } else {
                    Text(stringResource(R.string.look_tryon_need_photo), color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
                    TextButton(onClick = onOpenFace) { Text(stringResource(R.string.look_tryon_to_face), fontSize = 12.sp) }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        shape = RoundedCornerShape(16.dp), color = Surf2,
                        border = BorderStroke(1.dp, Purple.copy(alpha = 0.25f)), modifier = Modifier.size(86.dp)
                    ) {
                        HairGlyph(s.glyph, Purple, Modifier.fillMaxSize().padding(6.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(R.string.look_hair_match_score, match.score), color = Purple,
                            fontSize = 16.sp, fontWeight = FontWeight.SemiBold
                        )
                        Text(stringResource(R.string.look_hair_match_explain), color = Muted, fontSize = 11.sp, lineHeight = 15.sp)
                        if (match.reasons.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                match.reasons.forEach { LookTag(hairReasonLabel(it), Purple) }
                            }
                        }
                    }
                }
                Text(s.description(german), fontSize = 13.sp, lineHeight = 19.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    LookTag(lookOptionLabel("length", s.length), Blue)
                    LookTag(lookOptionLabel("effort", s.effort), Blue)
                    s.textures.forEach { LookTag(lookOptionLabel("texture", it), Muted) }
                    s.vibes.forEach { LookTag(lookOptionLabel("goal", it), Gold) }
                }
                if (s.avoidFaces.isNotEmpty()) {
                    SectionTitle(stringResource(R.string.look_hair_less_suited))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        s.avoidFaces.forEach { LookTag(lookOptionLabel("face", it), Orange) }
                    }
                }
                LookBarberTip(s.barberText(german)) { onCopy(s.barberText(german)) }
                SectionTitle(stringResource(R.string.look_hair_care_title))
                Text(s.careText(german), fontSize = 12.5.sp, lineHeight = 18.sp)
                Text(stringResource(R.string.look_hair_detail_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = onToggleFav) {
                Icon(if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder, null, tint = if (favorite) Gold else Muted, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(if (favorite) R.string.look_hair_fav_remove else R.string.look_hair_fav_add))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } }
    )
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.look_tryon_delete_title)) },
            text = { Text(stringResource(R.string.look_tryon_delete_text)) },
            confirmButton = {
                TextButton(onClick = { confirmRemove = false; onRemoveTryOn() }) {
                    Text(stringResource(R.string.common_delete), color = Warn)
                }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}

/** Stylized vector sketch of a hairstyle on a simple head; purely decorative next to the style name. */
@Composable
fun HairGlyph(glyph: String, accent: Color, modifier: Modifier = Modifier) {
    val hair = TextPrimary
    val skin = Color(0xFFDDB38E)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val corner = CornerRadius(w * 0.3f, w * 0.3f)
        fun cap(top: Float, height: Float, width: Float) {
            drawArc(
                hair, startAngle = 180f, sweepAngle = 180f, useCenter = true,
                topLeft = Offset(cx - width / 2f, h * top), size = Size(width, height * 2f)
            )
        }
        fun oval(x: Float, y: Float, ow: Float, oh: Float, color: Color = hair) {
            drawOval(color, Offset(w * x, h * y), Size(w * ow, h * oh))
        }
        // Shoulders, neck and face.
        drawRoundRect(skin.copy(alpha = 0.75f), Offset(w * 0.18f, h * 0.86f), Size(w * 0.64f, h * 0.22f), corner)
        drawRect(skin, Offset(w * 0.42f, h * 0.74f), Size(w * 0.16f, h * 0.14f))
        drawOval(skin, Offset(cx - w * 0.22f, h * 0.28f), Size(w * 0.44f, h * 0.52f))
        // Small ears.
        drawCircle(skin, w * 0.045f, Offset(cx - w * 0.22f, h * 0.55f))
        drawCircle(skin, w * 0.045f, Offset(cx + w * 0.22f, h * 0.55f))
        when (glyph) {
            "buzz" -> cap(0.28f, 0.13f, 0.45f)
            "crew" -> {
                cap(0.23f, 0.18f, 0.48f)
                oval(0.30f, 0.17f, 0.40f, 0.14f)
            }
            "fade" -> {
                cap(0.20f, 0.21f, 0.50f)
                oval(0.23f, 0.34f, 0.07f, 0.20f)
                oval(0.70f, 0.34f, 0.07f, 0.20f)
            }
            "crop" -> {
                cap(0.19f, 0.21f, 0.52f)
                oval(0.27f, 0.17f, 0.46f, 0.16f)
                drawLine(hair, Offset(w * 0.36f, h * 0.20f), Offset(w * 0.32f, h * 0.11f), w * 0.05f, StrokeCap.Round)
                drawLine(hair, Offset(w * 0.52f, h * 0.18f), Offset(w * 0.56f, h * 0.09f), w * 0.05f, StrokeCap.Round)
            }
            "french" -> {
                cap(0.19f, 0.20f, 0.52f)
                drawRoundRect(hair, Offset(w * 0.28f, h * 0.29f), Size(w * 0.44f, h * 0.09f), CornerRadius(w * 0.03f, w * 0.03f))
            }
            "side" -> {
                cap(0.19f, 0.20f, 0.52f)
                oval(0.22f, 0.14f, 0.40f, 0.16f)
                drawLine(hair.copy(alpha = 0.5f), Offset(w * 0.44f, h * 0.31f), Offset(w * 0.44f, h * 0.42f), w * 0.025f, StrokeCap.Round)
            }
            "quiff" -> {
                cap(0.21f, 0.19f, 0.50f)
                oval(0.30f, 0.07f, 0.38f, 0.22f)
                oval(0.39f, 0.04f, 0.26f, 0.18f)
            }
            "pomp" -> {
                cap(0.21f, 0.19f, 0.50f)
                oval(0.23f, 0.03f, 0.54f, 0.25f)
                oval(0.34f, 0.00f, 0.36f, 0.18f)
            }
            "slick" -> {
                cap(0.20f, 0.20f, 0.50f)
                drawRoundRect(hair, Offset(w * 0.25f, h * 0.14f), Size(w * 0.50f, h * 0.16f), CornerRadius(w * 0.1f, h * 0.08f))
                drawLine(hair.copy(alpha = 0.5f), Offset(w * 0.34f, h * 0.20f), Offset(w * 0.62f, h * 0.16f), w * 0.025f, StrokeCap.Round)
            }
            "curtain" -> {
                cap(0.18f, 0.19f, 0.50f)
                oval(0.17f, 0.17f, 0.26f, 0.40f)
                oval(0.57f, 0.17f, 0.26f, 0.40f)
                drawLine(skin, Offset(cx, h * 0.20f), Offset(cx, h * 0.34f), w * 0.04f, StrokeCap.Round)
            }
            "middle" -> {
                cap(0.20f, 0.18f, 0.48f)
                oval(0.19f, 0.20f, 0.22f, 0.28f)
                oval(0.59f, 0.20f, 0.22f, 0.28f)
                drawLine(skin, Offset(cx, h * 0.22f), Offset(cx, h * 0.32f), w * 0.035f, StrokeCap.Round)
            }
            "messy" -> {
                cap(0.19f, 0.20f, 0.52f)
                oval(0.24f, 0.12f, 0.20f, 0.17f)
                oval(0.42f, 0.08f, 0.22f, 0.18f)
                oval(0.56f, 0.15f, 0.19f, 0.16f)
                drawRoundRect(hair, Offset(w * 0.30f, h * 0.28f), Size(w * 0.40f, h * 0.08f), CornerRadius(w * 0.03f, w * 0.03f))
            }
            "wolf" -> {
                cap(0.19f, 0.20f, 0.52f)
                oval(0.14f, 0.20f, 0.24f, 0.44f)
                oval(0.62f, 0.20f, 0.24f, 0.44f)
                oval(0.30f, 0.11f, 0.40f, 0.20f)
                oval(0.24f, 0.30f, 0.14f, 0.26f)
                oval(0.62f, 0.30f, 0.14f, 0.26f)
            }
            "layer" -> {
                cap(0.20f, 0.19f, 0.50f)
                oval(0.16f, 0.22f, 0.22f, 0.44f)
                oval(0.62f, 0.22f, 0.22f, 0.44f)
            }
            "long" -> {
                cap(0.20f, 0.18f, 0.48f)
                oval(0.13f, 0.24f, 0.24f, 0.58f)
                oval(0.63f, 0.24f, 0.24f, 0.58f)
            }
            "bun" -> {
                cap(0.22f, 0.18f, 0.48f)
                drawCircle(hair, w * 0.11f, Offset(cx, h * 0.13f))
            }
            "afro" -> {
                drawCircle(hair, w * 0.32f, Offset(cx, h * 0.34f))
                drawOval(skin, Offset(cx - w * 0.18f, h * 0.44f), Size(w * 0.36f, h * 0.34f))
            }
            "curly" -> {
                drawCircle(hair, w * 0.13f, Offset(cx - w * 0.17f, h * 0.27f))
                drawCircle(hair, w * 0.15f, Offset(cx, h * 0.18f))
                drawCircle(hair, w * 0.13f, Offset(cx + w * 0.17f, h * 0.27f))
                drawCircle(hair, w * 0.10f, Offset(cx - w * 0.08f, h * 0.14f))
                drawCircle(hair, w * 0.10f, Offset(cx + w * 0.09f, h * 0.14f))
            }
            "bob" -> {
                cap(0.20f, 0.18f, 0.50f)
                drawRoundRect(hair, Offset(w * 0.16f, h * 0.24f), Size(w * 0.17f, h * 0.36f), CornerRadius(w * 0.06f, w * 0.06f))
                drawRoundRect(hair, Offset(w * 0.67f, h * 0.24f), Size(w * 0.17f, h * 0.36f), CornerRadius(w * 0.06f, w * 0.06f))
                oval(0.27f, 0.26f, 0.46f, 0.09f)
            }
            "pixie" -> {
                cap(0.21f, 0.17f, 0.48f)
                oval(0.24f, 0.18f, 0.34f, 0.14f)
                oval(0.64f, 0.30f, 0.12f, 0.22f)
                drawLine(hair, Offset(w * 0.34f, h * 0.25f), Offset(w * 0.30f, h * 0.33f), w * 0.04f, StrokeCap.Round)
            }
            else -> cap(0.20f, 0.20f, 0.50f)
        }
    }
}
