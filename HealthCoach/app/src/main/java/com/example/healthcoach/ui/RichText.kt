package com.example.healthcoach.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Lightweight chat markdown: **bold**, `code`, "# " headings become bold titles and "- " / "* " lines
 * become "• " bullets. Everything else is kept as written, so AI answers read like a normal chat.
 */
fun formatMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    val heading = Regex("^#{1,4}\\s+")
    val bullet = Regex("^(\\s*)[-*]\\s+")
    text.lines().forEachIndexed { index, raw ->
        if (index > 0) append('\n')
        var line = raw.trimEnd()
        val h = heading.find(line)
        if (h != null) {
            pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp))
            appendInline(line.substring(h.range.last + 1))
            pop()
            return@forEachIndexed
        }
        line = line.replace(bullet, "$1• ")
        appendInline(line)
    }
}

private fun AnnotatedString.Builder.appendInline(s: String) {
    var i = 0
    while (i < s.length) {
        if (s.startsWith("**", i)) {
            val end = s.indexOf("**", i + 2)
            if (end > i + 2) {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                append(s.substring(i + 2, end))
                pop()
                i = end + 2
                continue
            }
        }
        if (s[i] == '`') {
            val end = s.indexOf('`', i + 1)
            if (end > i + 1) {
                pushStyle(SpanStyle(fontFamily = FontFamily.Monospace))
                append(s.substring(i + 1, end))
                pop()
                i = end + 1
                continue
            }
        }
        append(s[i])
        i++
    }
}
