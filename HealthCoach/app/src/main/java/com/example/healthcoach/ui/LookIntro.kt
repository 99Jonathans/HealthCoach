package com.example.healthcoach.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.analyzeLook
import com.example.healthcoach.clearLookDraft
import com.example.healthcoach.clearLookError
import com.example.healthcoach.completeLookIntro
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
import com.example.healthcoach.saveLookProfile
import com.example.healthcoach.setLookDraftPhoto

private const val INTRO_STEPS = 4

private val LookProfileSaver = listSaver<LookProfile, Any>(
    save = { p ->
        listOf(
            p.faceShape, p.skinType, ArrayList(p.concerns), p.hairTexture, p.hairLength, p.hairEffort,
            p.styleGoal, p.undertone, p.beard, p.glasses, p.notes
        )
    },
    restore = { l ->
        LookProfile(
            faceShape = l.getOrNull(0) as? String ?: "",
            skinType = l.getOrNull(1) as? String ?: "",
            concerns = (l.getOrNull(2) as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
            hairTexture = l.getOrNull(3) as? String ?: "",
            hairLength = l.getOrNull(4) as? String ?: "",
            hairEffort = l.getOrNull(5) as? String ?: "",
            styleGoal = l.getOrNull(6) as? String ?: "",
            undertone = l.getOrNull(7) as? String ?: "",
            beard = l.getOrNull(8) as? String ?: "",
            glasses = l.getOrNull(9) as? Boolean ?: false,
            notes = l.getOrNull(10) as? String ?: ""
        )
    }
)

/**
 * Look intro: short feature overview, optional AI photo estimate, then guided face/skin and
 * hair/style questions that fill the appearance profile. Runs on the first visit to the Look tab
 * and can be reopened any time from the Look tab header. [onDone] closes the full-screen intro.
 */
@Composable
fun LookIntro(vm: MainViewModel, onDone: () -> Unit = {}) {
    val ctx = LocalContext.current
    val profile by vm.lookProfile.collectAsStateWithLifecycle()
    val draftPhotos by vm.lookDraft.collectAsStateWithLifecycle()
    val busy by vm.lookBusy.collectAsStateWithLifecycle()
    val error by vm.lookError.collectAsStateWithLifecycle()
    val analyses by vm.lookAnalyses.collectAsStateWithLifecycle()

    var step by rememberSaveable { mutableIntStateOf(0) }
    var draft by rememberSaveable(stateSaver = LookProfileSaver) { mutableStateOf(profile) }
    var awaitingAi by rememberSaveable { mutableStateOf(false) }
    var aiStartId by rememberSaveable { mutableStateOf(analyses.firstOrNull()?.id) }

    fun single(current: String, wanted: String, apply: (String) -> Unit) {
        apply(if (current == wanted) "" else wanted)
    }

    val latest = analyses.firstOrNull()
    val latestId = latest?.id
    // When the photo estimate finishes, prefill empty answers from it and continue to the questions.
    LaunchedEffect(awaitingAi, busy, latestId) {
        if (awaitingAi && busy == null) {
            awaitingAi = false
            if (latest != null && latest.id != aiStartId) {
                draft = draft.copy(
                    faceShape = draft.faceShape.ifBlank { latest.cleanFaceShape },
                    skinType = draft.skinType.ifBlank { latest.cleanSkinType },
                    undertone = draft.undertone.ifBlank { latest.cleanUndertone }
                )
                step = 2
            }
        }
    }

    val denied = { vm.say(ctx.getString(R.string.look_camera_permission)) }
    val frontSource = rememberLookPhotoSource(onPicked = { vm.setLookDraftPhoto(it, side = false) }, onDenied = denied)
    val sideSource = rememberLookPhotoSource(onPicked = { vm.setLookDraftPhoto(it, side = true) }, onDenied = denied)

    fun close() {
        vm.completeLookIntro()
        onDone()
    }

    // Back steps through the intro; on the first step it closes, while the AI runs it does nothing.
    BackHandler {
        if (busy == null) {
            if (step > 0) step-- else close()
        }
    }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) {
                IconButton(onClick = { step-- }, enabled = busy == null) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.ui_back))
                }
            }
            Text(
                stringResource(R.string.look_intro_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            TextButton(onClick = { close() }, enabled = busy == null) {
                Text(stringResource(R.string.look_intro_skip), fontSize = 12.sp)
            }
        }
        Text(
            stringResource(R.string.look_intro_step, step + 1, INTRO_STEPS),
            color = Muted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold
        )
        LinearProgressIndicator(
            progress = { (step + 1f) / INTRO_STEPS.toFloat() }, modifier = Modifier.fillMaxWidth().height(5.dp),
            color = Green, trackColor = Green.copy(alpha = 0.16f), drawStopIndicator = {}
        )

        when (step) {
            0 -> {
                Text(stringResource(R.string.look_intro_welcome_title), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.look_intro_welcome_text), color = Muted, fontSize = 13.5.sp, lineHeight = 19.sp)
                AppCard(stringResource(R.string.look_intro_features_title), Green) {
                    IntroFeature(
                        Icons.Filled.Face, Pink, stringResource(R.string.look_intro_feat_face_title),
                        stringResource(R.string.look_intro_feat_face_text)
                    )
                    IntroFeature(
                        Icons.Filled.FitnessCenter, Green, stringResource(R.string.look_intro_feat_form_title),
                        stringResource(R.string.look_intro_feat_form_text)
                    )
                    IntroFeature(
                        Icons.Filled.ContentCut, Purple, stringResource(R.string.look_intro_feat_hair_title),
                        stringResource(R.string.look_intro_feat_hair_text)
                    )
                    IntroFeature(
                        Icons.Filled.WaterDrop, Blue, stringResource(R.string.look_intro_feat_skin_title),
                        stringResource(R.string.look_intro_feat_skin_text)
                    )
                    IntroFeature(
                        Icons.Filled.Palette, Gold, stringResource(R.string.look_intro_feat_style_title),
                        stringResource(R.string.look_intro_feat_style_text)
                    )
                    IntroFeature(
                        Icons.Filled.AutoAwesome, Purple, stringResource(R.string.look_intro_feat_ai_title),
                        stringResource(R.string.look_intro_feat_ai_text)
                    )
                }
                Text(stringResource(R.string.look_intro_privacy), color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
                Button(onClick = { step = 1 }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.look_intro_start))
                }
            }
            1 -> {
                Text(stringResource(R.string.look_intro_photo_title), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.look_intro_photo_text), color = Muted, fontSize = 13.5.sp, lineHeight = 19.sp)
                if (error != null) LookErrorBanner(error!!) { vm.clearLookError() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LookPhotoSlot(
                        title = stringResource(R.string.look_face_front), optional = false,
                        path = draftPhotos.frontPath, source = frontSource, busy = busy != null,
                        onRemove = { vm.clearLookDraft(side = false) }, modifier = Modifier.weight(1f)
                    )
                    LookPhotoSlot(
                        title = stringResource(R.string.look_face_side), optional = true,
                        path = draftPhotos.sidePath, source = sideSource, busy = busy != null,
                        onRemove = { vm.clearLookDraft(side = true) }, modifier = Modifier.weight(1f)
                    )
                }
                Text(stringResource(R.string.look_intro_photo_note), color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp)
                val analyzing = busy == "analyze"
                Button(
                    onClick = {
                        vm.clearLookError()
                        aiStartId = analyses.firstOrNull()?.id
                        awaitingAi = true
                        vm.analyzeLook()
                    },
                    enabled = draftPhotos.frontPath.isNotBlank() && busy == null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (analyzing) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = currentColors.onAccent)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.look_face_analyzing))
                    } else {
                        Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(stringResource(R.string.look_intro_photo_ai))
                    }
                }
                OutlinedButton(
                    onClick = { vm.clearLookError(); step = 2 }, enabled = busy == null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.look_intro_photo_without))
                }
            }
            2 -> {
                Text(stringResource(R.string.look_intro_face_title), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.look_intro_answers_hint), color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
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
                ProfileChipGroup(stringResource(R.string.look_profile_undertone), "undertone", LOOK_UNDERTONES, setOf(draft.undertone)) {
                    single(draft.undertone, it) { v -> draft = draft.copy(undertone = v) }
                }
                Text(stringResource(R.string.look_profile_undertone_hint), color = Muted, fontSize = 11.sp)
                Button(onClick = { step = 3 }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.look_intro_next))
                }
            }
            else -> {
                Text(stringResource(R.string.look_intro_style_title), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.look_intro_answers_hint), color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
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
                Button(
                    onClick = {
                        if (draft != profile) vm.saveLookProfile(draft)
                        close()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.look_intro_finish))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun IntroFeature(icon: ImageVector, color: Color, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Surface(shape = CircleShape, color = color.copy(alpha = 0.14f), modifier = Modifier.size(34.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(text, color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}
