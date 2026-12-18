package com.example.healthcoach.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.data.ExerciseHistory
import com.example.healthcoach.data.ExerciseStats
import com.example.healthcoach.data.Progress
import com.example.healthcoach.data.fmtW
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val SHORT = DateTimeFormatter.ofPattern("d MMM")
private val LONG = DateTimeFormatter.ofPattern("EEE d MMM")

/** "Last time" per exercise, PR badge and a progressive-overload suggestion. */
@Composable
fun ExerciseCard(progress: Progress, unit: String, onOpen: (ExerciseHistory) -> Unit) {
    var all by remember { mutableStateOf(false) }
    val list = if (all) progress.exercises else progress.exercises.take(5)
    AppCard("EXERCISES \u00B7 LAST TIME", Green) {
        if (progress.exercises.isEmpty()) {
            Text(
                "Import a LiftOff CSV with exercise details, or log workouts with lines like \"Bench Press: 80x8, 80x8\", " +
                    "to see your last time, PRs and what to lift next.",
                color = Muted, fontSize = 13.sp
            )
        }
        list.forEach { h ->
            Column(Modifier.fillMaxWidth().clickable { onOpen(h) }.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(h.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (h.last.date in h.prDates) Text("\uD83C\uDFC6 PR", color = Orange, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Text("Last: ${h.last.text} \u00B7 ${LocalDate.parse(h.last.date).format(SHORT)}", color = Muted, fontSize = 12.sp, maxLines = 1)
                Text(ExerciseStats.suggest(h, unit), color = Green, fontSize = 12.sp)
            }
        }
        if (progress.exercises.size > 5) {
            TextButton(onClick = { all = !all }, contentPadding = PaddingValues(0.dp)) {
                Text(if (all) "Show less" else "Show all ${progress.exercises.size}", fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun ExerciseDialog(h: ExerciseHistory, unit: String, onDismiss: () -> Unit) {
    val recent = h.sessions.takeLast(12)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text(h.name, maxLines = 2) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Stat("Best est. 1RM", if (h.bestE1rm > 0) "${fmtW(h.bestE1rm)} $unit" else "\u2014")
                    Stat("Heaviest", if (h.bestWeight > 0) "${fmtW(h.bestWeight)} $unit" else "\u2014")
                    Stat("Sessions", "${h.sessions.size}")
                }
                if (h.bestVolume > 0) Text("Best session volume: %,d %s".format(h.bestVolume, unit), color = Muted, fontSize = 12.sp)
                Text(ExerciseStats.suggest(h, unit), color = Green, fontSize = 13.sp)
                if (recent.size >= 2 && recent.any { it.e1rm > 0 }) {
                    SectionTitle("Estimated 1RM trend")
                    LineChart(
                        recent.map { it.e1rm.toFloat().takeIf { v -> v > 0f } },
                        recent.map { LocalDate.parse(it.date).format(LONG) },
                        recent.map { LocalDate.parse(it.date).format(DateTimeFormatter.ofPattern("d/M")) },
                        Green, format = { "${fmtW(it.toDouble())} $unit" }, zeroBased = false, height = 110.dp
                    )
                }
                HorizontalDivider()
                SectionTitle("Recent sessions")
                recent.asReversed().forEach { s ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            LocalDate.parse(s.date).format(SHORT) + if (s.date in h.prDates) "  \uD83C\uDFC6" else "",
                            color = Muted, fontSize = 13.sp
                        )
                        Text(s.text, Modifier.weight(1f).padding(start = 12.dp), fontSize = 13.sp, maxLines = 2)
                    }
                }
            }
        }
    )
}
