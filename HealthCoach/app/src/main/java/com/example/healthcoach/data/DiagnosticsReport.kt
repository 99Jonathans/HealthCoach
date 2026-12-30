package com.example.healthcoach.data

/**
 * Plain-text diagnostics for support requests: app version plus technical status lines.
 * Callers pass only technical lines (no profile, food, chat or health values).
 */
object DiagnosticsReport {
    fun build(versionName: String, versionCode: Int, lines: List<String>): String = buildString {
        append("Health Coach ").append(versionName).append(" (").append(versionCode).append(")\n")
        lines.filter { it.isNotBlank() }.forEach { append(it.trim()).append('\n') }
    }.trimEnd()
}
