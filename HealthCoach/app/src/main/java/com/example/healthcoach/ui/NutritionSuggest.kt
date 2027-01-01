package com.example.healthcoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.Targets
import com.example.healthcoach.data.CustomFood
import com.example.healthcoach.data.DietProfile
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.Suggestion
import com.example.healthcoach.data.buildFoodOptions
import com.example.healthcoach.data.fmt1
import com.example.healthcoach.data.suggestFoods

/** Rows of suggestions with portion, macros and a one-tap add button. */
@Composable
fun SuggestionList(suggestions: List<Suggestion>, accent: Color, onLog: (Suggestion) -> Unit, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        suggestions.forEach { s ->
            val portion = when {
                s.grams > 0 -> stringResource(R.string.nut_grams, s.grams.toString())
                s.portions <= 0.5 -> stringResource(R.string.sug_half)
                s.portions >= 1.5 -> stringResource(R.string.sug_two)
                else -> stringResource(R.string.sug_one)
            }
            Surface(shape = RoundedCornerShape(14.dp), color = Surf2.copy(alpha = 0.55f), border = BorderStroke(1.dp, Line)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(s.name, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.sug_sub, portion, s.kcal.fmt1(), s.protein.fmt1(), s.carbs.fmt1(), s.fat.fmt1()),
                            color = Muted, fontSize = 11.sp, maxLines = 2
                        )
                    }
                    IconButton(
                        onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLog(s) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(
                            Modifier.size(30.dp).background(accent.copy(alpha = 0.16f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Filled.Add, stringResource(R.string.sug_add), tint = accent, modifier = Modifier.size(18.dp)) }
                    }
                }
            }
        }
    }
}

/** "What fits still?": one-tap foods from favorites, recent and history that close open calories, protein and fiber. */
@Composable
fun NutritionFitCard(
    recent: List<Food>, favorites: List<CustomFood>, history: List<Food>,
    eatenKcal: Double, eatenProtein: Double, eatenFiber: Double,
    plannedKcal: Double, plannedProtein: Double, plannedFiber: Double,
    targets: Targets, accent: Color = Green, onLog: (Suggestion) -> Unit, onAsk: () -> Unit,
    diet: DietProfile = DietProfile()
) {
    if (targets.kcal <= 0) return
    val remKcal = targets.kcal - eatenKcal - plannedKcal
    val remProtein = (targets.protein - eatenProtein - plannedProtein).coerceAtLeast(0.0)
    val remFiber = (targets.fiber - eatenFiber - plannedFiber).coerceAtLeast(0.0)
    val suggestions = remember(recent, favorites, history, remKcal, remProtein, remFiber, diet) {
        suggestFoods(buildFoodOptions(favorites, recent, history, diet), remKcal, remProtein, remFiber, snackMode = false, max = 5)
    }
    var index by remember(suggestions) { mutableIntStateOf(0) }
    if (suggestions.isEmpty()) return
    val current = suggestions[index % suggestions.size]
    AppCard(title = stringResource(R.string.sug_fit_title), accent = accent) {
        Text(stringResource(R.string.sug_fit_sub, remKcal.fmt1(), remProtein.fmt1(), remFiber.fmt1()), color = Muted, fontSize = 12.sp)
        SuggestionList(listOf(current), accent, onLog)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (suggestions.size > 1) TextButton(
                onClick = { index = (index + 1) % suggestions.size }, contentPadding = PaddingValues(horizontal = 0.dp)
            ) { Text(stringResource(R.string.plan_next_suggestion), fontSize = 12.sp) }
            TextButton(onClick = onAsk, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Icon(Icons.Filled.AutoAwesome, null, Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.sug_ask_ai), fontSize = 12.sp)
            }
        }
    }
}

/** Evening snack suggestion from history and what is still open (Today tab in the evening). */
@Composable
fun EveningSnackCard(
    recent: List<Food>, favorites: List<CustomFood>, history: List<Food>,
    remKcal: Double, remProtein: Double, remFiber: Double,
    accent: Color = Purple, onLog: (Suggestion) -> Unit, onAsk: () -> Unit,
    diet: DietProfile = DietProfile()
) {
    val suggestions = remember(recent, favorites, history, remKcal, remProtein, remFiber, diet) {
        suggestFoods(buildFoodOptions(favorites, recent, history, diet), remKcal, remProtein, remFiber, snackMode = true, max = 5)
    }
    var index by remember(suggestions) { mutableIntStateOf(0) }
    if (suggestions.isEmpty()) return
    val current = suggestions[index % suggestions.size]
    AppCard(title = stringResource(R.string.sug_snack_title), accent = accent) {
        Text(stringResource(R.string.sug_snack_sub, remKcal.fmt1(), remProtein.fmt1()), color = Muted, fontSize = 12.sp)
        SuggestionList(listOf(current), accent, onLog)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (suggestions.size > 1) TextButton(
                onClick = { index = (index + 1) % suggestions.size }, contentPadding = PaddingValues(horizontal = 0.dp)
            ) { Text(stringResource(R.string.plan_next_suggestion), fontSize = 12.sp) }
            TextButton(onClick = onAsk, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Icon(Icons.Filled.AutoAwesome, null, Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.sug_ask_ai), fontSize = 12.sp)
            }
        }
    }
}
