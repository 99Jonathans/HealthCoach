package com.example.healthcoach.data

enum class ReportSort { NEWEST, OLDEST }

/** null [kind] returns all reports. */
fun filterReports(reports: List<Report>, kind: String?): List<Report> =
    if (kind == null) reports else reports.filter { it.kind == kind }

fun sortReports(reports: List<Report>, sort: ReportSort): List<Report> = when (sort) {
    ReportSort.NEWEST -> reports.sortedWith(compareByDescending<Report> { it.createdTs }.thenByDescending { it.id })
    ReportSort.OLDEST -> reports.sortedWith(compareBy<Report> { it.createdTs }.thenBy { it.id })
}

fun reportKindLabelKey(kind: String): String? = when (kind) {
    "daily", "weekly", "monthly" -> kind
    else -> null
}
