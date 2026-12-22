package com.example.healthcoach.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.sp

/**
 * Lightweight chat markdown: **bold**, *italic*, `code`, clickable http(s) links, "# " headings become bold
 * titles and "- " / "* " lines become "• " bullets. Everything else is kept as written, so AI answers read
 * like a normal chat.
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
        // Clickable web links (the link style is underlined and uses the accent colour).
        if (s.startsWith("https://", i) || s.startsWith("http://", i)) {
            var end = i
            while (end < s.length && !s[end].isWhitespace() && s[end] !in ")\u003e\"") end++
            var url = s.substring(i, end)
            var trailing = ""
            while (url.isNotEmpty() && url.last() in ".,;:!?") {
                trailing = url.last() + trailing
                url = url.dropLast(1)
            }
            if (url.length > 8) {
                val style = TextLinkStyles(style = SpanStyle(color = Blue, textDecoration = TextDecoration.Underline))
                withLink(LinkAnnotation.Url(url = url, styles = style)) { append(url) }
                if (trailing.isNotEmpty()) append(trailing)
                i = end
                continue
            }
        }
        // *italic* (a single asterisk, not part of **bold**).
        if (s[i] == '*' && s.getOrNull(i + 1) != '*') {
            val end = s.indexOf('*', i + 1)
            if (end > i + 1) {
                pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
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
