package com.example.healthcoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.clearLookError
import com.example.healthcoach.data.ColorSwatch
import com.example.healthcoach.data.body
import com.example.healthcoach.data.isGermanLanguage
import com.example.healthcoach.data.lookOutfits
import com.example.healthcoach.data.lookPalette
import com.example.healthcoach.data.lookStyleRules
import com.example.healthcoach.data.name
import com.example.healthcoach.data.rule
import com.example.healthcoach.data.title
import java.util.Locale

@Composable
fun LookStyleSection(vm: MainViewModel, onEditProfile: () -> Unit) {
    val ctx = LocalContext.current
    val german = remember(ctx) { isGermanLanguage(ctx) }
    val profile by vm.lookProfile.collectAsStateWithLifecycle()
    val analyses by vm.lookAnalyses.collectAsStateWithLifecycle()
    val error by vm.lookError.collectAsStateWithLifecycle()
    val palette = remember(profile.undertone) { lookPalette(profile.undertone) }
    val rules = remember(profile) { lookStyleRules(profile) }
    val outfits = remember(profile.undertone) { lookOutfits(profile.undertone) }
    val latest = analyses.firstOrNull()

    LazyColumn(
        Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (error != null) item("error") { LookErrorBanner(error!!) { vm.clearLookError() } }
        item("intro") {
            AppCard(stringResource(R.string.look_style_intro_title), Gold) {
                Text(stringResource(R.string.look_style_intro_text), color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
                LookProfileChips(profile, onEdit = onEditProfile)
            }
        }
        item("palette") {
            AppCard(stringResource(R.string.look_style_palette_title), Gold) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LookTag(
                        stringResource(R.string.look_style_undertone_tag, lookOptionLabel("undertone", profile.undertone)),
                        Gold
                    )
                    if (profile.undertone.isBlank()) {
                        LookTag(stringResource(R.string.look_style_palette_fallback), Muted)
                    }
                }
                if (profile.undertone.isBlank()) {
                    Text(stringResource(R.string.look_style_palette_hint), color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp)
                }
                SwatchGroup(stringResource(R.string.look_style_base), palette.base, german)
                SwatchGroup(stringResource(R.string.look_style_accent), palette.accent, german)
                SwatchGroup(stringResource(R.string.look_style_avoid), palette.avoid, german)
                Surface(shape = RoundedCornerShape(12.dp), color = Gold.copy(alpha = 0.10f)) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.padding(top = 5.dp).size(6.dp).background(Gold, RoundedCornerShape(3.dp)))
                        Text(palette.rule(german), fontSize = 12.5.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
                    }
                }
                Text(stringResource(R.string.look_style_palette_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
            }
        }
        item("outfits") {
            AppCard(stringResource(R.string.look_style_outfits_title), Blue) {
                Text(stringResource(R.string.look_style_outfits_note), color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
                outfits.forEachIndexed { idx, outfit ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            LookTag(if (german) outfit.occasionDe else outfit.occasionEn, Blue)
                            Text(
                                if (german) outfit.titleDe else outfit.titleEn,
                                fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                            )
                        }
                        OutfitColors(outfit.colors, german)
                        (if (german) outfit.piecesDe else outfit.piecesEn).forEach { piece ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("•", color = Blue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(piece, fontSize = 12.5.sp, lineHeight = 17.sp, color = Muted, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    if (idx != outfits.lastIndex) HorizontalDivider(color = Line.copy(alpha = 0.45f))
                }
            }
        }
        if (latest != null && latest.styleTips.isNotEmpty()) {
            item("analysis") {
                AppCard(stringResource(R.string.look_style_analysis_title), Green) {
                    latest.styleTips.forEach { s ->
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box(Modifier.padding(top = 7.dp).size(4.dp).background(Green, RoundedCornerShape(2.dp)))
                            Text(s, fontSize = 12.5.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
                        }
                    }
                    Text(stringResource(R.string.look_face_result_disclaimer), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                }
            }
        }
        item("ai") {
            AppCard(stringResource(R.string.look_style_ai_title), Purple) {
                LookAiAdviceBlock("style", Purple, vm)
            }
        }
        item("rules") {
            AppCard(stringResource(R.string.look_style_rules_title), Blue) {
                rules.forEachIndexed { idx, rule ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(rule.title(german), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(rule.body(german), color = Muted, fontSize = 12.5.sp, lineHeight = 18.sp)
                    }
                    if (idx != rules.lastIndex) HorizontalDivider(color = Line.copy(alpha = 0.45f))
                }
                Text(stringResource(R.string.look_style_rules_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
            }
        }
        item("disclaimer") {
            Text(
                stringResource(R.string.look_style_disclaimer), color = Muted, fontSize = 11.sp, lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwatchGroup(title: String, swatches: List<ColorSwatch>, german: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        SectionTitle(title)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            swatches.forEach { sw ->
                val color = Color(sw.hex)
                Surface(
                    shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, Line.copy(alpha = 0.6f))
                ) {
                    Row(
                        Modifier.padding(5.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(color)
                                .border(1.dp, Line.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        )
                        Column {
                            Text(sw.name(german), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(
                                String.format(Locale.ROOT, "#%06X", 0xFFFFFF and sw.hex.toInt()),
                                color = Muted, fontSize = 9.5.sp, maxLines = 1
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
private fun OutfitColors(colors: List<ColorSwatch>, german: Boolean) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        colors.forEach { sw ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(Color(sw.hex))
                        .border(1.dp, Line.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                )
                Text(sw.name(german), fontSize = 10.5.sp, color = Muted, maxLines = 1)
            }
        }
    }
}
