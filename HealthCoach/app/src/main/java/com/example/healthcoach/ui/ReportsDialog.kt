package com.example.healthcoach.ui

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.buildClinicianSummary
import com.example.healthcoach.data.Report
import com.example.healthcoach.data.ReportSort
import com.example.healthcoach.data.filterReports
import com.example.healthcoach.data.sortReports
import com.example.healthcoach.data.writeClinicianPdf
import com.example.healthcoach.saveTextDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun ReportsDialog(vm: MainViewModel, reports: List<Report>, onDelete: (Long) -> Unit, onDismiss: () -> Unit) {
    var kind by remember { mutableStateOf<String?>(null) }
    var sort by remember { mutableStateOf(ReportSort.NEWEST) }
    val shown = remember(reports, kind, sort) { sortReports(filterReports(reports, kind), sort) }
    var open by remember { mutableStateOf(reports.firstOrNull()?.id) }
    var copied by remember { mutableStateOf<Long?>(null) }
    var askDelete by remember { mutableStateOf<Report?>(null) }
    var doctorOpen by remember { mutableStateOf(false) }
    var doctorDays by remember { mutableIntStateOf(30) }
    var summary by remember { mutableStateOf<String?>(null) }
    var summaryLoading by remember { mutableStateOf(false) }
    var summaryError by remember { mutableStateOf<String?>(null) }
    var summaryRequest by remember { mutableIntStateOf(0) }
    var pdfBusy by remember { mutableStateOf(false) }
    var pdfError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val saveSummary = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null && summary != null) vm.saveTextDocument(uri, summary.orEmpty())
    }
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val fmt = DateTimeFormatter.ofPattern("d MMM yyyy")
    // Shared PDF copies live in cacheDir/exports; clear leftovers so health data is not kept in the cache.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { File(ctx.cacheDir, "exports").listFiles()?.forEach { it.delete() } } }
    }
    fun cleanExports(keep: File? = null) {
        runCatching { File(ctx.cacheDir, "exports").listFiles()?.forEach { if (it != keep) it.delete() } }
    }
    val doctorTitle = stringResource(R.string.x_doctor_title)
    // The summary's first line is the document heading; the rest is the PDF body.
    fun pdfParts(text: String): Pair<String, String> {
        val lines = text.trim().lines()
        val heading = lines.firstOrNull().orEmpty().trim().ifBlank { doctorTitle }
        return heading to lines.drop(1).joinToString("\n").trimStart('\n')
    }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val text = summary
        if (uri != null && text != null) {
            pdfBusy = true; pdfError = null
            scope.launch {
                val (heading, body) = pdfParts(text)
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openOutputStream(uri)?.use { out ->
                            writeClinicianPdf(ctx, out, heading, body)
                        } ?: false
                    }.getOrDefault(false)
                }
                pdfBusy = false
                if (!ok) pdfError = ctx.getString(R.string.x_doctor_pdf_failed)
            }
        }
    }
    fun shareSummaryPdf() {
        val text = summary ?: return
        pdfBusy = true; pdfError = null
        scope.launch {
            val (heading, body) = pdfParts(text)
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
                    val file = File(dir, "healthcoach-summary-${LocalDate.now()}.pdf")
                    cleanExports(keep = file)
                    file.outputStream().use { out ->
                        if (!writeClinicianPdf(ctx, out, heading, body)) error("pdf")
                    }
                    FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                }.getOrNull()
            }
            pdfBusy = false
            if (uri == null) {
                pdfError = ctx.getString(R.string.x_doctor_pdf_failed)
                return@launch
            }
            runCatching {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_SUBJECT, doctorTitle)
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newUri(ctx.contentResolver, "summary", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(send, ctx.getString(R.string.report_share)).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                ctx.startActivity(chooser)
            }.onFailure { pdfError = ctx.getString(R.string.x_doctor_pdf_failed) }
        }
    }
    fun shareReport(title: String, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.report_share))) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } },
        title = { Text(stringResource(R.string.report_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // ---- local one-page summary for a doctor or dietitian (no AI, no network) ----
                TextButton(onClick = { doctorOpen = !doctorOpen }, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.x_doctor_title), fontWeight = FontWeight.SemiBold)
                }
                if (doctorOpen) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.x_doctor_note), color = Muted, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(30 to R.string.x_doctor_30, 90 to R.string.x_doctor_90).forEach { (days, label) ->
                                FilterChip(
                                    selected = doctorDays == days,
                                    onClick = {
                                        if (doctorDays != days) {
                                            doctorDays = days
                                            summaryRequest++
                                            summaryLoading = false
                                            summary = null
                                            summaryError = null
                                            pdfError = null
                                        }
                                    },
                                    label = { Text(stringResource(label), fontSize = 12.sp) }
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Button(
                                onClick = {
                                    val request = ++summaryRequest
                                    val days = doctorDays
                                    summaryLoading = true; summaryError = null; summary = null; pdfError = null
                                    scope.launch {
                                        val res = runCatching {
                                            withContext(Dispatchers.Default) { vm.buildClinicianSummary(days) }
                                        }
                                        if (request == summaryRequest) {
                                            summary = res.getOrNull()
                                            summaryError = res.exceptionOrNull()?.message?.take(120) ?: res.exceptionOrNull()?.javaClass?.simpleName
                                            summaryLoading = false
                                        }
                                    }
                                },
                                enabled = !summaryLoading
                            ) { Text(stringResource(R.string.x_doctor_create), fontSize = 12.sp) }
                            TextButton(
                                onClick = { saveSummary.launch("healthcoach-summary-${LocalDate.now()}.txt") },
                                enabled = summary != null && !summaryLoading
                            ) { Text(stringResource(R.string.x_doctor_save), fontSize = 12.sp) }
                            TextButton(
                                onClick = { summary?.let { shareReport(doctorTitle, it) } },
                                enabled = summary != null && !summaryLoading
                            ) { Text(stringResource(R.string.x_doctor_share), fontSize = 12.sp) }
                        }
                        // PDF export for printing or sending to a practice; generated locally without network.
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = { savePdf.launch("healthcoach-summary-${LocalDate.now()}.pdf") },
                                enabled = summary != null && !summaryLoading && !pdfBusy
                            ) { Text(stringResource(R.string.x_doctor_save_pdf), fontSize = 12.sp) }
                            TextButton(
                                onClick = { shareSummaryPdf() },
                                enabled = summary != null && !summaryLoading && !pdfBusy
                            ) { Text(stringResource(R.string.x_doctor_share_pdf), fontSize = 12.sp) }
                        }
                        pdfError?.let { Text(it, color = Warn, fontSize = 12.sp) }
                        // The local summary can also be stored in the reports list (works without AI).
                        TextButton(
                            onClick = { summary?.let { vm.saveClinicianReport(it, doctorDays) } },
                            enabled = summary != null && !summaryLoading,
                            contentPadding = PaddingValues(0.dp)
                        ) { Text(stringResource(R.string.t2_doctor_save_report), fontSize = 12.sp) }
                        if (summaryLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        summaryError?.let { Text(stringResource(R.string.x_doctor_failed, it), color = Warn, fontSize = 12.sp) }
                        summary?.let { Text(it, fontSize = 11.sp) }
                    }
                    HorizontalDivider()
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        null to R.string.report_filter_all,
                        "daily" to R.string.report_filter_daily,
                        "weekly" to R.string.report_filter_weekly,
                        "monthly" to R.string.report_filter_monthly,
                        "clinician" to R.string.t2_report_doctor_title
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
                    val reportTitle = when (r.kind) {
                        "daily" -> stringResource(R.string.report_daily_title, runCatching { LocalDate.parse(r.weekStart).format(fmt) }.getOrDefault(r.weekStart))
                        "monthly" -> stringResource(R.string.report_monthly_title, runCatching { LocalDate.parse(r.weekStart).format(DateTimeFormatter.ofPattern("MMMM yyyy")) }.getOrDefault(r.weekStart))
                        "clinician" -> stringResource(R.string.t2_report_doctor_title)
                        else -> stringResource(R.string.report_weekly_title, runCatching { LocalDate.parse(r.weekStart).format(fmt) }.getOrDefault(r.weekStart))
                    }
                    Column {
                        Row(Modifier.fillMaxWidth().clickable { open = if (open == r.id) null else r.id }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(reportTitle, fontWeight = FontWeight.SemiBold)
                                Text(stringResource(R.string.report_created, created.format(fmt)), color = Muted, fontSize = 11.sp)
                            }
                            IconButton(onClick = { askDelete = r }) { Icon(Icons.Filled.Delete, stringResource(R.string.report_delete), tint = Muted) }
                        }
                        AnimatedVisibility(open == r.id) {
                            Column {
                                Text(formatMarkdown(r.text), fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(
                                        onClick = { clipboard.setText(AnnotatedString(r.text)); copied = r.id },
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(if (copied == r.id) R.string.report_copied else R.string.report_copy), fontSize = 12.sp)
                                    }
                                    TextButton(
                                        onClick = { shareReport(reportTitle, r.text) },
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) {
                                        Icon(Icons.Filled.Share, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.report_share), fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    )
    askDelete?.let { r ->
        AlertDialog(
            onDismissRequest = { askDelete = null },
            title = { Text(stringResource(R.string.report_delete_title)) },
            text = { Text(stringResource(R.string.report_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = { onDelete(r.id); if (open == r.id) open = null; askDelete = null }) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = { TextButton(onClick = { askDelete = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}
