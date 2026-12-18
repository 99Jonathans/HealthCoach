package com.example.healthcoach.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.data.Report
import com.example.healthcoach.data.ReportSort
import com.example.healthcoach.data.filterReports
import com.example.healthcoach.data.sortReports
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun ReportsDialog(reports: List<Report>, onDelete: (Long) -> Unit, onDismiss: () -> Unit) {
    var kind by remember { mutableStateOf<String?>(null) }
    var sort by remember { mutableStateOf(ReportSort.NEWEST) }
    val shown = remember(reports, kind, sort) { sortReports(filterReports(reports, kind), sort) }
    var open by remember { mutableStateOf(reports.firstOrNull()?.id) }
    val fmt = DateTimeFormatter.ofPattern("d MMM yyyy")
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } },
        title = { Text(stringResource(R.string.report_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        null to R.string.report_filter_all,
                        "daily" to R.string.report_filter_daily,
                        "weekly" to R.string.report_filter_weekly,
                        "monthly" to R.string.report_filter_monthly
                    ).forEach { (k, label) ->
                        FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(stringResource(label)) })
                    }
                }
                TextButton(
                    onClick = { sort = if (sort == ReportSort.NEWEST) ReportSort.OLDEST else ReportSort.NEWEST },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text(stringResource(if (sort == ReportSort.NEWEST) R.string.report_sort_newest else R.string.report_sort_oldest), fontSize = 12.sp)
                }
                if (reports.isEmpty()) Text(stringResource(R.string.report_empty), color = Muted)
                else if (shown.isEmpty()) Text(stringResource(R.string.report_no_filter_match), color = Muted)
                shown.forEach { r ->
                    val created = Instant.ofEpochMilli(r.createdTs).atZone(ZoneId.systemDefault()).toLocalDate()
                    Column {
                        Row(Modifier.fillMaxWidth().clickable { open = if (open == r.id) null else r.id }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                val title = when (r.kind) {
                                    "daily" -> stringResource(R.string.report_daily_title, runCatching { LocalDate.parse(r.weekStart).format(fmt) }.getOrDefault(r.weekStart))
                                    "monthly" -> stringResource(R.string.report_monthly_title, runCatching { LocalDate.parse(r.weekStart).format(DateTimeFormatter.ofPattern("MMMM yyyy")) }.getOrDefault(r.weekStart))
                                    else -> stringResource(R.string.report_weekly_title, runCatching { LocalDate.parse(r.weekStart).format(fmt) }.getOrDefault(r.weekStart))
                                }
                                Text(title, fontWeight = FontWeight.SemiBold)
                                Text(stringResource(R.string.report_created, created.format(fmt)), color = Muted, fontSize = 11.sp)
                            }
                            IconButton(onClick = { onDelete(r.id) }) { Icon(Icons.Filled.Delete, stringResource(R.string.report_delete), tint = Muted) }
                        }
                        AnimatedVisibility(open == r.id) { Text(r.text, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp)) }
                    }
                }
            }
        }
    )
}
