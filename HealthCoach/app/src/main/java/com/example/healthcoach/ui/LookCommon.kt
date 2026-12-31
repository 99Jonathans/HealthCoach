package com.example.healthcoach.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.removeLookAdvice
import com.example.healthcoach.requestLookAdvice
import com.example.healthcoach.saveLookProfile
import com.example.healthcoach.data.ImageUtil
import com.example.healthcoach.data.LOOK_BEARDS
import com.example.healthcoach.data.LOOK_FACE_SHAPES
import com.example.healthcoach.data.LOOK_HAIR_EFFORTS
import com.example.healthcoach.data.LOOK_HAIR_LENGTHS
import com.example.healthcoach.data.LOOK_HAIR_TEXTURES
import com.example.healthcoach.data.LOOK_SKIN_CONCERNS
import com.example.healthcoach.data.LOOK_SKIN_TYPES
import com.example.healthcoach.data.LOOK_STYLE_GOALS
import com.example.healthcoach.data.LOOK_UNDERTONES
import com.example.healthcoach.data.LookProfile
import com.example.healthcoach.data.cleanLookProfile
import com.example.healthcoach.data.LookAdviceStore
import com.example.healthcoach.data.lookAdviceSourceKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Sub-tabs of the Look tab. */
enum class LookSection(@StringRes val labelRes: Int, val icon: ImageVector) {
    OVERVIEW(R.string.look_tab_overview, Icons.Filled.AutoAwesome),
    FACE(R.string.look_tab_face, Icons.Filled.Face),
    FORM(R.string.look_tab_form, Icons.Filled.FitnessCenter),
    HAIR(R.string.look_tab_hair, Icons.Filled.ContentCut),
    SKIN(R.string.look_tab_skin, Icons.Filled.WaterDrop),
    STYLE(R.string.look_tab_style, Icons.Filled.Palette)
}

@Composable
fun LookTabBar(selected: LookSection, onSelect: (LookSection) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val state = rememberLazyListState()
    // Keep the active sub-tab visible when the section is opened from a tile, link or next step.
    LaunchedEffect(selected) {
        val index = LookSection.entries.indexOf(selected)
        if (index >= 0) runCatching { state.animateScrollToItem(index) }
    }
    LazyRow(
        Modifier.fillMaxWidth(), state = state,
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        items(LookSection.entries, key = { it.name }) { s ->
            val sel = s == selected
            Surface(
                onClick = {
                    if (!sel) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelect(s)
                },
                shape = RoundedCornerShape(14.dp),
                color = if (sel) Green.copy(alpha = 0.15f) else Surf,
                border = BorderStroke(1.dp, if (sel) Green.copy(alpha = 0.45f) else Line),
                modifier = Modifier.testTag("look_tab_${s.name.lowercase()}")
            ) {
                Row(
                    Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(s.icon, null, tint = if (sel) Green else Muted, modifier = Modifier.size(16.dp))
                    Text(
                        stringResource(s.labelRes), fontSize = 12.5.sp, maxLines = 1,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (sel) Green else Muted
                    )
                }
            }
        }
    }
}

// Plain labels with no friendly wording: 50 is average, below 35 is clearly weak.
fun lookScoreLabelRes(score: Int): Int = when {
    score >= 80 -> R.string.look_score_excellent
    score >= 65 -> R.string.look_score_good
    score >= 50 -> R.string.look_score_average
    score >= 35 -> R.string.look_score_weak
    else -> R.string.look_score_poor
}

fun lookScoreColor(score: Int): Color = when {
    score >= 80 -> Green
    score >= 65 -> Blue
    score >= 50 -> Gold
    score >= 35 -> Orange
    else -> Warn
}

/** Circular 0..100 score with the number in the middle. */
@Composable
fun LookScoreRing(
    score: Int?, color: Color, size: Dp = 112.dp, caption: String? = null, modifier: Modifier = Modifier
) {
    val a11y = if (score != null) stringResource(R.string.look_score_a11y, score, stringResource(lookScoreLabelRes(score))) else null
    Ring(progress = (score ?: 0) / 100f, color = color, modifier = modifier.size(size), stroke = 10.dp, contentDescription = a11y) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                score?.toString() ?: "–", fontSize = if (size >= 110.dp) 30.sp else 24.sp,
                fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Serif, color = TextPrimary
            )
            Text(caption ?: stringResource(R.string.look_of_100), color = Muted, fontSize = 9.5.sp)
        }
    }
}

@Composable
fun LookScoreBar(label: String, value: Int, color: Color = lookScoreColor(value)) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(value.toString(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = color)
        }
        LinearProgressIndicator(
            progress = { (value.coerceIn(0, 100)) / 100f },
            modifier = Modifier.fillMaxWidth().height(5.dp), color = color,
            trackColor = color.copy(alpha = 0.16f), strokeCap = StrokeCap.Round, drawStopIndicator = {}
        )
    }
}

@Composable
fun LookTag(text: String, color: Color = Muted) {
    Surface(shape = RoundedCornerShape(9.dp), color = color.copy(alpha = 0.12f), border = BorderStroke(1.dp, color.copy(alpha = 0.26f))) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), color = color, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun LookErrorBanner(error: String, onDismiss: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp), color = Warn.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, Warn.copy(alpha = 0.35f)), modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null, tint = Warn, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(error, Modifier.weight(1f), fontSize = 12.sp, color = TextPrimary)
            IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Close, stringResource(R.string.look_dismiss), tint = Muted, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** Photo frame with a placeholder when the file is missing; decoding happens off the main thread. */
@Composable
fun LookPhotoFrame(
    path: String, modifier: Modifier = Modifier, maxPx: Int = 480,
    scale: ContentScale = ContentScale.Crop, placeholder: ImageVector = Icons.Filled.Face,
    contentDescription: String? = null
) {
    var bmp by remember(path, maxPx) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(path, maxPx) {
        bmp = withContext(Dispatchers.IO) { if (path.isBlank()) null else ImageUtil.thumbnail(path, maxPx) }
    }
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(Surf2),
        contentAlignment = Alignment.Center
    ) {
        val b = bmp
        if (b != null) {
            Image(b.asImageBitmap(), contentDescription, Modifier.fillMaxSize(), contentScale = scale)
        } else {
            Icon(placeholder, contentDescription, tint = Muted.copy(alpha = 0.55f), modifier = Modifier.size(30.dp))
        }
    }
}

/** Checkable row for skin routine steps and grooming habits. */
@Composable
fun LookCheckRow(
    id: String, checked: Boolean, title: String, body: String, accent: Color, onToggle: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    val haptic = LocalHapticFeedback.current
    Surface(
        onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onToggle() },
        shape = RoundedCornerShape(14.dp),
        color = if (checked) accent.copy(alpha = 0.10f) else Surf2.copy(alpha = 0.50f),
        border = BorderStroke(1.dp, if (checked) accent.copy(alpha = 0.30f) else Line.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth().testTag("look_check_$id")
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Box(
                Modifier.padding(top = 1.dp).size(22.dp).clip(CircleShape)
                    .background(if (checked) accent else Color.Transparent)
                    .border(1.5.dp, if (checked) accent else Line, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (checked) Icon(Icons.Filled.Check, null, tint = currentColors.onAccent, modifier = Modifier.size(14.dp))
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (checked) accent else TextPrimary)
                if (body.isNotBlank()) {
                    Spacer(Modifier.height(1.dp))
                    Text(body, fontSize = 11.5.sp, lineHeight = 16.sp, color = Muted)
                }
            }
            if (trailing != null) trailing()
        }
    }
}

/** Localized labels for profile/catalog ids. */
@Composable
fun lookOptionLabel(group: String, id: String): String {
    val res = when (group) {
        "face" -> when (id) {
            "oval" -> R.string.look_opt_face_oval; "round" -> R.string.look_opt_face_round
            "square" -> R.string.look_opt_face_square; "heart" -> R.string.look_opt_face_heart
            "oblong" -> R.string.look_opt_face_oblong; "diamond" -> R.string.look_opt_face_diamond
            else -> R.string.look_unknown
        }
        "skin" -> when (id) {
            "normal" -> R.string.look_opt_skin_normal; "dry" -> R.string.look_opt_skin_dry
            "oily" -> R.string.look_opt_skin_oily; "combination" -> R.string.look_opt_skin_combination
            "sensitive" -> R.string.look_opt_skin_sensitive; else -> R.string.look_unknown
        }
        "concern" -> when (id) {
            "blemishes" -> R.string.look_opt_concern_blemishes; "redness" -> R.string.look_opt_concern_redness
            "pores" -> R.string.look_opt_concern_pores; "dryness" -> R.string.look_opt_concern_dryness
            "pigmentation" -> R.string.look_opt_concern_pigmentation; "under_eyes" -> R.string.look_opt_concern_under_eyes
            "fine_lines" -> R.string.look_opt_concern_fine_lines; "dullness" -> R.string.look_opt_concern_dullness
            else -> R.string.look_unknown
        }
        "texture" -> when (id) {
            "straight" -> R.string.look_opt_texture_straight; "wavy" -> R.string.look_opt_texture_wavy
            "curly" -> R.string.look_opt_texture_curly; "coily" -> R.string.look_opt_texture_coily
            else -> R.string.look_unknown
        }
        "length" -> when (id) {
            "short" -> R.string.look_opt_length_short; "medium" -> R.string.look_opt_length_medium
            "long" -> R.string.look_opt_length_long; else -> R.string.look_unknown
        }
        "effort" -> when (id) {
            "low" -> R.string.look_opt_effort_low; "medium" -> R.string.look_opt_effort_medium
            "high" -> R.string.look_opt_effort_high; else -> R.string.look_unknown
        }
        "goal" -> when (id) {
            "clean" -> R.string.look_opt_goal_clean; "classic" -> R.string.look_opt_goal_classic
            "modern" -> R.string.look_opt_goal_modern; "soft" -> R.string.look_opt_goal_soft
            "edgy" -> R.string.look_opt_goal_edgy; else -> R.string.look_unknown
        }
        "undertone" -> when (id) {
            "warm" -> R.string.look_opt_undertone_warm; "cool" -> R.string.look_opt_undertone_cool
            "neutral" -> R.string.look_opt_undertone_neutral; "olive" -> R.string.look_opt_undertone_olive
            else -> R.string.look_opt_undertone_unknown
        }
        "beard" -> when (id) {
            "none" -> R.string.look_opt_beard_none; "stubble" -> R.string.look_opt_beard_stubble
            "short" -> R.string.look_opt_beard_short; "full" -> R.string.look_opt_beard_full
            "unsure" -> R.string.look_opt_beard_unsure; else -> R.string.look_unknown
        }
        "part" -> when (id) {
            "skin" -> R.string.look_part_skin; "symmetry" -> R.string.look_part_symmetry
            "proportions" -> R.string.look_part_proportions; "jawline" -> R.string.look_part_jawline
            "eyes" -> R.string.look_part_eyes; "smile" -> R.string.look_part_smile
            "grooming" -> R.string.look_part_grooming; "hair" -> R.string.look_part_hair
            else -> R.string.look_unknown
        }
        "tip" -> when (id) {
            "skin" -> R.string.look_cat_skin; "hair" -> R.string.look_cat_hair; "grooming" -> R.string.look_cat_grooming
            "style" -> R.string.look_cat_style; "face" -> R.string.look_cat_face; else -> R.string.look_unknown
        }
        "physique" -> when (id) {
            "muscle" -> R.string.look_physique_part_muscle; "definition" -> R.string.look_physique_part_definition
            "shoulders" -> R.string.look_physique_part_shoulders; "chest" -> R.string.look_physique_part_chest
            "arms" -> R.string.look_physique_part_arms; "core" -> R.string.look_physique_part_core
            "legs" -> R.string.look_physique_part_legs; "posture" -> R.string.look_physique_part_posture
            else -> R.string.look_unknown
        }
        "physique_tip" -> when (id) {
            "muscle" -> R.string.look_physique_cat_muscle; "training" -> R.string.look_physique_cat_training
            "leaning" -> R.string.look_physique_cat_leaning; "nutrition" -> R.string.look_physique_cat_nutrition
            "posture" -> R.string.look_physique_cat_posture; "recovery" -> R.string.look_physique_cat_recovery
            else -> R.string.look_unknown
        }
        "skincat" -> when (id) {
            "protect" -> R.string.look_skincat_protect; "cleanse" -> R.string.look_skincat_cleanse
            "treat" -> R.string.look_skincat_treat; "habit" -> R.string.look_skincat_habit; else -> R.string.look_unknown
        }
        "period" -> when (id) {
            "am" -> R.string.look_period_am; "pm" -> R.string.look_period_pm; else -> R.string.look_unknown
        }
        else -> R.string.look_unknown
    }
    return stringResource(res)
}

/** Profile summary chips (only filled fields) with an optional edit button. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LookProfileChips(profile: LookProfile, modifier: Modifier = Modifier, onEdit: (() -> Unit)? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val chips = buildList {
            if (profile.faceShape.isNotBlank()) add("face" to profile.faceShape)
            if (profile.skinType.isNotBlank()) add("skin" to profile.skinType)
            profile.concerns.take(2).forEach { add("concern" to it) }
            if (profile.hairTexture.isNotBlank()) add("texture" to profile.hairTexture)
            if (profile.hairLength.isNotBlank()) add("length" to profile.hairLength)
            if (profile.hairEffort.isNotBlank()) add("effort" to profile.hairEffort)
            if (profile.styleGoal.isNotBlank()) add("goal" to profile.styleGoal)
            if (profile.undertone.isNotBlank()) add("undertone" to profile.undertone)
            if (profile.beard.isNotBlank() && profile.beard != "none") add("beard" to profile.beard)
        }
        if (chips.isEmpty()) {
            Text(stringResource(R.string.look_profile_empty), color = Muted, fontSize = 12.sp)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                chips.forEach { (g, id) -> LookTag(lookOptionLabel(g, id), Blue) }
            }
        }
        if (onEdit != null) {
            TextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp)) {
                Text(stringResource(if (chips.isEmpty()) R.string.look_profile_fill else R.string.look_profile_edit), fontSize = 12.sp)
            }
        }
    }
}

/** Single/multi-select chip group for profile fields (shared by profile sheet and intro). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileChipGroup(title: String, group: String, ids: List<String>, selected: Set<String>, onToggle: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle(title)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            ids.forEach { id ->
                FilterChip(
                    selected = id in selected, onClick = { onToggle(id) },
                    label = { Text(lookOptionLabel(group, id), fontSize = 12.sp, maxLines = 1) }
                )
            }
        }
    }
}

/** Saves the unsaved profile form across rotation as one compact string (validated again on restore). */
private val LookProfileSaver: Saver<LookProfile, String> = Saver(
    save = { p ->
        listOf(
            p.faceShape, p.skinType, p.concerns.joinToString(","), p.hairTexture, p.hairLength, p.hairEffort,
            p.styleGoal, p.undertone, p.beard, p.glasses.toString(), p.notes.replace('\u001F', ' ')
        ).joinToString("\u001F")
    },
    restore = { raw ->
        val parts = raw.split('\u001F')
        if (parts.size < 11) null else cleanLookProfile(
            LookProfile(
                faceShape = parts[0], skinType = parts[1], concerns = parts[2].split(",").filter { it.isNotBlank() },
                hairTexture = parts[3], hairLength = parts[4], hairEffort = parts[5], styleGoal = parts[6],
                undertone = parts[7], beard = parts[8], glasses = parts[9] == "true", notes = parts[10]
            )
        )
    }
)

/** Profile editor for face shape, skin, hair and style preferences. */
@Composable
fun LookProfileSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val saved by vm.lookProfile.collectAsStateWithLifecycle()
    // Initial value only: a profile update in the background (e.g. a running analysis) must not wipe unsaved edits.
    // rememberSaveable keeps those unsaved edits across rotation.
    var draft by rememberSaveable(stateSaver = LookProfileSaver) { mutableStateOf(saved) }
    fun single(value: String, wanted: String, set: (String) -> Unit) { set(if (value == wanted) "" else wanted) }
    AppSheet(
        title = stringResource(R.string.look_profile_title), onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.look_profile_save),
        onConfirm = { vm.saveLookProfile(draft) }
    ) {
        Text(stringResource(R.string.look_profile_note), color = Muted, fontSize = 12.sp)
        ProfileChipGroup(stringResource(R.string.look_profile_face), "face", LOOK_FACE_SHAPES, setOf(draft.faceShape)) {
            single(draft.faceShape, it) { v -> draft = draft.copy(faceShape = v) }
        }
        ProfileChipGroup(stringResource(R.string.look_profile_skin), "skin", LOOK_SKIN_TYPES, setOf(draft.skinType)) {
            single(draft.skinType, it) { v -> draft = draft.copy(skinType = v) }
        }
        ProfileChipGroup(
            stringResource(R.string.look_profile_concerns), "concern", LOOK_SKIN_CONCERNS, draft.concerns.toSet()
        ) { id ->
            draft = draft.copy(concerns = if (id in draft.concerns) draft.concerns - id else draft.concerns + id)
        }
        ProfileChipGroup(stringResource(R.string.look_profile_texture), "texture", LOOK_HAIR_TEXTURES, setOf(draft.hairTexture)) {
            single(draft.hairTexture, it) { v -> draft = draft.copy(hairTexture = v) }
        }
        ProfileChipGroup(stringResource(R.string.look_profile_length), "length", LOOK_HAIR_LENGTHS, setOf(draft.hairLength)) {
            single(draft.hairLength, it) { v -> draft = draft.copy(hairLength = v) }
        }
        ProfileChipGroup(stringResource(R.string.look_profile_effort), "effort", LOOK_HAIR_EFFORTS, setOf(draft.hairEffort)) {
            single(draft.hairEffort, it) { v -> draft = draft.copy(hairEffort = v) }
        }
        ProfileChipGroup(stringResource(R.string.look_profile_goal), "goal", LOOK_STYLE_GOALS, setOf(draft.styleGoal)) {
            single(draft.styleGoal, it) { v -> draft = draft.copy(styleGoal = v) }
        }
        ProfileChipGroup(stringResource(R.string.look_profile_undertone), "undertone", LOOK_UNDERTONES, setOf(draft.undertone)) {
            single(draft.undertone, it) { v -> draft = draft.copy(undertone = v) }
        }
        Text(stringResource(R.string.look_profile_undertone_hint), color = Muted, fontSize = 11.sp)
        ProfileChipGroup(stringResource(R.string.look_profile_beard), "beard", LOOK_BEARDS, setOf(draft.beard)) {
            single(draft.beard, it) { v -> draft = draft.copy(beard = v) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.look_profile_glasses), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.look_profile_glasses_note), color = Muted, fontSize = 11.sp)
            }
            Switch(checked = draft.glasses, onCheckedChange = { draft = draft.copy(glasses = it) })
        }
        OutlinedTextField(
            value = draft.notes, onValueChange = { draft = draft.copy(notes = it.take(300)) },
            modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.look_profile_notes)) },
            minLines = 2, maxLines = 4,
            supportingText = { Text(stringResource(R.string.look_profile_notes_hint), fontSize = 11.sp) }
        )
    }
}

/** Camera/gallery launcher pair for appearance photos. The camera temp file lives in cacheDir/photos. */
class LookPhotoSource(val openGallery: () -> Unit, val openCamera: () -> Unit)

@Composable
fun rememberLookPhotoSource(onPicked: (Uri) -> Unit, onDenied: () -> Unit): LookPhotoSource {
    val ctx = LocalContext.current
    val authority = "${ctx.packageName}.fileprovider"
    // The temp file path survives rotation and process death while the camera app is in front.
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    fun uriFor(path: String): Uri? = runCatching {
        FileProvider.getUriForFile(ctx, authority, File(path))
    }.getOrNull()
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val path = cameraPath
        cameraPath = null
        if (ok && path != null) {
            val uri = uriFor(path)
            if (uri != null) onPicked(uri) else onDenied()
        } else if (!ok && path != null) {
            // Cancelled capture: remove the empty temp file right away.
            runCatching { File(path).delete() }
        }
    }
    fun startCamera() {
        runCatching {
            cameraPath?.let { old -> runCatching { File(old).delete() } }
            val dir = File(ctx.cacheDir, "photos").apply { mkdirs() }
            val file = File.createTempFile("look_", ".jpg", dir)
            val uri = FileProvider.getUriForFile(ctx, authority, file)
            cameraPath = file.absolutePath
            cameraLauncher.launch(uri)
        }.onFailure {
            cameraPath = null
            onDenied()
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPicked(uri)
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else onDenied()
    }
    val galleryAction: () -> Unit = {
        runCatching { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.onFailure { onDenied() }
    }
    val cameraAction: () -> Unit = {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else runCatching { perm.launch(Manifest.permission.CAMERA) }.onFailure { onDenied() }
    }
    return LookPhotoSource(galleryAction, cameraAction)
}

/** Shared one-shot AI advice block (hair, skin or style). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LookAiAdviceBlock(kind: String, accent: Color, vm: MainViewModel) {
    val adviceMap by vm.lookAdvice.collectAsStateWithLifecycle()
    val busy by vm.lookBusy.collectAsStateWithLifecycle()
    val profile by vm.lookProfile.collectAsStateWithLifecycle()
    val analyses by vm.lookAnalyses.collectAsStateWithLifecycle()
    val advice = adviceMap[kind]
    val working = busy == kind
    val stale = advice != null && advice.sourceKey.isNotBlank() &&
        advice.sourceKey != lookAdviceSourceKey(kind, profile, analyses.firstOrNull())
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (advice != null) {
            if (advice.headline.isNotBlank()) Text(advice.headline, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            if (advice.createdTs > 0L) {
                Text(
                    stringResource(R.string.look_ai_created, formatLocalDateMillis(advice.createdTs)),
                    color = Muted, fontSize = 10.5.sp
                )
            }
            if (stale) {
                Surface(
                    shape = RoundedCornerShape(12.dp), color = Warn.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, Warn.copy(alpha = 0.35f))
                ) {
                    Row(Modifier.fillMaxWidth().padding(9.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Icon(Icons.Filled.Warning, null, tint = Warn, modifier = Modifier.size(15.dp))
                        Text(stringResource(R.string.look_ai_outdated), color = TextPrimary, fontSize = 11.5.sp, lineHeight = 16.sp)
                    }
                }
            }
            advice.points.forEach { point ->
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.padding(top = 7.dp).size(4.dp).background(accent, CircleShape))
                    Text(point, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
                }
            }
            if (advice.avoid.isNotEmpty()) {
                SectionTitle(stringResource(R.string.look_advice_avoid))
                advice.avoid.forEach { item ->
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("–", color = Orange, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(item, fontSize = 12.5.sp, lineHeight = 17.sp, color = Muted, modifier = Modifier.weight(1f))
                    }
                }
            }
            FlowRow(verticalArrangement = Arrangement.spacedBy(2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { vm.requestLookAdvice(kind) }, enabled = !working && busy == null) {
                    if (working) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = accent)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.look_ai_loading), fontSize = 12.sp)
                    } else Text(stringResource(R.string.look_ai_recreate), fontSize = 12.sp)
                }
                TextButton(onClick = { vm.removeLookAdvice(kind) }, contentPadding = PaddingValues(horizontal = 6.dp), enabled = busy == null) {
                    Text(stringResource(R.string.look_advice_remove), color = Muted, fontSize = 12.sp)
                }
            }
        } else {
            Button(onClick = { vm.requestLookAdvice(kind) }, enabled = busy == null) {
                if (working) {
                    CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = currentColors.onAccent)
                    Spacer(Modifier.width(7.dp))
                    Text(stringResource(R.string.look_ai_loading), fontSize = 13.sp)
                } else {
                    Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.look_ai_create), fontSize = 13.sp)
                }
            }
        }
        Text(stringResource(R.string.look_ai_privacy_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
    }
}

/** Small label/value row for stats inside cards. */
@Composable
fun LookMiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, color = Muted, fontSize = 10.5.sp, maxLines = 1)
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun LookLinkButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
        Text(text, fontSize = 12.sp)
    }
}

/** Copies a Look text (e.g. barber instructions) to the clipboard and shows the confirmation snackbar. */
fun copyLookText(ctx: android.content.Context, vm: MainViewModel, text: String) {
    runCatching {
        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("barber", text))
    }
    vm.say(ctx.getString(R.string.look_copied))
}

/** Barber/stylist instruction box with a copy button (shared by face and hair results). */
@Composable
fun LookBarberTip(text: String, onCopy: () -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.6f)) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(stringResource(R.string.look_face_barber), modifier = Modifier.weight(1f))
                TextButton(
                    onClick = onCopy, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                ) {
                    Icon(Icons.Filled.ContentCopy, null, Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.look_copy), fontSize = 11.sp)
                }
            }
            Text(text, fontSize = 12.5.sp, lineHeight = 18.sp)
        }
    }
}

/** Front/side photo slot with camera + gallery buttons (shared by Face tab and intro). */
@Composable
fun LookPhotoSlot(
    title: String, optional: Boolean, path: String, source: LookPhotoSource, busy: Boolean,
    onRemove: () -> Unit, modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title.uppercase(), color = Muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (optional) Text(stringResource(R.string.look_face_optional), color = Muted, fontSize = 9.5.sp)
        }
        Box(Modifier.fillMaxWidth().aspectRatio(0.82f)) {
            Surface(
                shape = RoundedCornerShape(14.dp), color = Surf2,
                border = BorderStroke(1.dp, if (path.isBlank()) Line else Green.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxSize()
            ) {
                LookPhotoFrame(path, Modifier.fillMaxSize(), maxPx = 520)
            }
            if (path.isNotBlank()) {
                IconButton(
                    onClick = onRemove, enabled = !busy,
                    modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(48.dp)
                        .background(Color.Black.copy(alpha = 0.48f), CircleShape)
                ) {
                    Icon(Icons.Filled.Close, stringResource(R.string.look_face_remove_photo), tint = Color.White, modifier = Modifier.size(15.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = source.openCamera, enabled = !busy,
                contentPadding = PaddingValues(horizontal = 3.dp, vertical = 0.dp), modifier = Modifier.weight(1f).height(36.dp)
            ) {
                Icon(Icons.Filled.PhotoCamera, null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(2.dp))
                Text(stringResource(R.string.look_photo_camera), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = source.openGallery, enabled = !busy,
                contentPadding = PaddingValues(horizontal = 3.dp, vertical = 0.dp), modifier = Modifier.weight(1f).height(36.dp)
            ) {
                Icon(Icons.Filled.PhotoLibrary, null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(2.dp))
                Text(stringResource(R.string.look_photo_gallery), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
