package com.example.healthcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.data.WellbeingEntry
import com.example.healthcoach.data.WellbeingInsight
import com.example.healthcoach.data.fmt1
import kotlin.math.abs

/** Daily check-in card: three quick 1-5 scales, a saved summary and a small local correlation. */
@Composable
fun WellbeingCard(entry: WellbeingEntry?, insight: WellbeingInsight?, onSave: (Int, Int, Int) -> Unit) {
    var editing by remember(entry?.date, entry?.ts) { mutableStateOf(entry == null) }
    var energy by remember(entry?.date, entry?.ts) { mutableIntStateOf(entry?.energy ?: 3) }
    var mood by remember(entry?.date, entry?.ts) { mutableIntStateOf(entry?.mood ?: 3) }
    var stress by remember(entry?.date, entry?.ts) { mutableIntStateOf(entry?.stress ?: 3) }
    AppCard(stringResource(R.string.wb_title), Blue) {
        if (entry != null && !editing) {
            Text(
                stringResource(R.string.wb_summary, entry.energy, entry.mood, entry.stress),
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold
            )
            insight?.let { WellbeingInsightText(it) }
            TextButton(onClick = { editing = true }, contentPadding = PaddingValues(0.dp)) {
                Text(stringResource(R.string.wb_edit), fontSize = 12.sp)
            }
        } else {
            Text(stringResource(R.string.wb_note), color = Muted, fontSize = 12.sp)
            ScaleRow(stringResource(R.string.wb_energy), energy) { energy = it }
            ScaleRow(stringResource(R.string.wb_mood), mood) { mood = it }
            ScaleRow(stringResource(R.string.wb_stress), stress) { stress = it }
            Text(stringResource(R.string.wb_scale_hint), color = Muted, fontSize = 11.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    onSave(energy, mood, stress)
                    editing = false
                }) { Text(stringResource(R.string.wb_save)) }
                if (entry != null) {
                    TextButton(onClick = { editing = false }) { Text(stringResource(R.string.common_cancel)) }
                }
            }
            if (entry != null) insight?.let { WellbeingInsightText(it) }
        }
    }
}

@Composable
private fun ScaleRow(label: String, value: Int, onChange: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (n in 1..5) {
                val selected = value == n
                val bg = if (selected) Green else Surf2
                val fg = if (selected) currentColors.onAccent else TextPrimary
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(bg)
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { onChange(n) })
                        .semantics {
                            contentDescription = "$label: $n"
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(n.toString(), color = fg, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
private fun WellbeingInsightText(insight: WellbeingInsight) {
    val text = when (insight) {
        is WellbeingInsight.SleepEnergy -> if (insight.diffMin > 0) {
            stringResource(R.string.wb_insight_sleep_more, insight.diffMin)
        } else {
            stringResource(R.string.wb_insight_sleep_less, abs(insight.diffMin))
        }
        is WellbeingInsight.TrainingMood -> {
            val v = (abs(insight.diffTenths) / 10.0).fmt1()
            if (insight.diffTenths > 0) stringResource(R.string.wb_insight_training_better, v)
            else stringResource(R.string.wb_insight_training_lower, v)
        }
    }
    Text(text, color = Blue, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
}
