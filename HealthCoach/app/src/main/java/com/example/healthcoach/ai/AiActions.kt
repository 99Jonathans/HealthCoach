package com.example.healthcoach.ai

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Pure helpers for the data actions the AI can trigger with tags. */
object AiActions {
    private val iso = DateTimeFormatter.ISO_LOCAL_DATE
    private val german = DateTimeFormatter.ofPattern("d.M.uuuu")

    /**
     * Resolves the optional "date" field of an AI action.
     * Accepts ISO (2026-12-19), German (19.12.2026), "today"/"heute" and "yesterday"/"gestern".
     * Blank or unreadable values fall back to [default]; dates in the future fall back to [today].
     */
    fun resolveDate(raw: String?, today: LocalDate, default: LocalDate = today): LocalDate {
        val s = raw?.trim()?.lowercase().orEmpty()
        if (s.isEmpty()) return default
        val parsed = when (s) {
            "today", "heute" -> today
            "yesterday", "gestern" -> today.minusDays(1)
            "day before yesterday", "vorgestern" -> today.minusDays(2)
            else -> runCatching { LocalDate.parse(s, iso) }.getOrNull()
                ?: runCatching { LocalDate.parse(s, german) }.getOrNull()
                ?: runCatching { LocalDate.parse(s.trimEnd('.') + "." + today.year, german) }.getOrNull()
        } ?: return default
        return if (parsed.isAfter(today)) today else parsed
    }
}

/** Attachment prefix stored in the first line of a chat message: "📎 file.pdf" (+ optional caption on line 2). */
object Attachments {
    const val PREFIX = "\uD83D\uDCCE "

    fun prefix(name: String): String = PREFIX + name

    /** File name from the first line of a message, or null when the message has no file prefix. */
    fun name(content: String): String? =
        content.lineSequence().firstOrNull()?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.trim()?.takeIf { it.isNotEmpty() }

    /** Message text without the leading "📎 file" line. */
    fun caption(content: String): String {
        if (name(content) == null) return content
        return content.lineSequence().drop(1).joinToString("\n").trim()
    }

    fun build(name: String, caption: String): String =
        if (caption.isBlank()) prefix(name) else prefix(name) + "\n" + caption.trim()
}
