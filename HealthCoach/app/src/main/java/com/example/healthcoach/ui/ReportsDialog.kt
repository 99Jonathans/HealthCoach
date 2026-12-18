package com.example.healthcoach.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.data.Report
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun ReportsDialog(reports: List<Report>, onDelete: (Long) -> Unit, onDismiss: () -> Unit) {
    var open by remember { mutableStateOf(reports.firstOrNull()?.id) }
    val fmt = DateTimeFormatter.ofPattern("d MMM yyyy")
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Reports & briefings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (reports.isEmpty()) Text("No reports yet", color = Muted)
                reports.forEach { r ->
                    val created = Instant.ofEpochMilli(r.createdTs).atZone(ZoneId.systemDefault()).toLocalDate()
                    Column {
                        Row(Modifier.fillMaxWidth().clickable { open = if (open == r.id) null else r.id }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                                                    val title = when (r.kind) {
                                        "daily" -> "Daily briefing \u00B7 ${runCatching { LocalDate.parse(r.weekStart).format(fmt) }.getOrDefault(r.weekStart)}"
                                        "monthly" -> "Monthly report \u00B7 ${runCatching { LocalDate.parse(r.weekStart).format(DateTimeFormatter.ofPattern("MMMM yyyy")) }.getOrDefault(r.weekStart)}"
                                        else -> "Weekly report \u00B7 week of ${runCatching { LocalDate.parse(r.weekStart).format(fmt) }.getOrDefault(r.weekStart)}"
                                    }
                                    Text(title, fontWeight = FontWeight.SemiBold)
                                    Text("Created ${created.format(fmt)}", color = Muted, fontSize = 11.sp)
                            }
                            IconButton(onClick = { onDelete(r.id) }) { Icon(Icons.Filled.Delete, "Delete report", tint = Muted) }
                        }
                        AnimatedVisibility(open == r.id) { Text(r.text, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp)) }
                    }
                }
            }
        }
    )
}
