package com.example.healthcoach.data

import android.content.Context
import com.example.healthcoach.R
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.Locale

/**
 * Small, dependency-free PDF writer for the doctor / dietitian summary.
 *
 * It writes a valid PDF 1.4 document with the standard Helvetica fonts (WinAnsi encoding, so German
 * umlauts work), wraps text by measured line width, moves long text to more pages and adds a
 * localized "page x of y" footer. The pure helpers ([wrapText], [paginate]) are unit-tested on the JVM;
 * no Android graphics/native calls are needed, so the output is deterministic on every device.
 */
object ClinicianPdf {
    const val PAGE_WIDTH = 595.0f
    const val PAGE_HEIGHT = 842.0f
    private const val MARGIN = 40.0f
    private const val CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN // 515 pt
    private const val TITLE_SIZE = 15.0f
    private const val BODY_SIZE = 11.0f
    private const val BODY_LEADING = 15.5f
    private const val TITLE_BASELINE = 790.0f
    private const val TITLE_LEADING = 18.0f
    private const val CONT_TITLE_BASELINE = 806.0f
    private const val BODY_BOTTOM = 52.0f

    private const val COLOR_TEXT = "0.10 0.13 0.16"
    private const val COLOR_MUTED = "0.42 0.46 0.50"
    private const val COLOR_ACCENT = "0.11 0.48 0.38"

    // WinAnsi (CP1252) code points for common typographic characters outside Latin-1.
    private fun specialCode(ch: Char): Int? = when (ch) {
        '\u20AC' -> 0x80 // €
        '\u201A' -> 0x82
        '\u0192' -> 0x83
        '\u201E' -> 0x84
        '\u2026' -> 0x85 // …
        '\u2020' -> 0x86
        '\u2021' -> 0x87
        '\u02C6' -> 0x88
        '\u2030' -> 0x89
        '\u0160' -> 0x8A
        '\u2039' -> 0x8B
        '\u0152' -> 0x8C
        '\u017D' -> 0x8E
        '\u2018' -> 0x91 // ‘
        '\u2019' -> 0x92 // ’
        '\u201C' -> 0x93 // “
        '\u201D' -> 0x94 // ”
        '\u2022' -> 0x95 // •
        '\u2013' -> 0x96 // –
        '\u2014' -> 0x97 // —
        '\u02DC' -> 0x98
        '\u2122' -> 0x99 // ™
        '\u0161' -> 0x9A
        '\u203A' -> 0x9B
        '\u0153' -> 0x9C
        '\u017E' -> 0x9E
        '\u0178' -> 0x9F
        else -> null
    }

    /** Estimated Helvetica advance width in points (close enough for clean wrapping without native text metrics). */
    internal fun estimateWidth(text: String, fontSize: Float, bold: Boolean = false): Float {
        var em = 0.0f
        for (ch in text) em += when (ch) {
            ' ' -> 0.28f
            'i', 'l', 'I', 'j', 't', 'f', 'r', '.', ',', ':', ';', '\'', '!', '|' -> 0.30f
            'm', 'w', 'M', 'W', '@' -> 0.86f
            in 'A'..'Z' -> 0.68f
            in '0'..'9' -> 0.56f
            else -> 0.53f
        }
        return em * fontSize * if (bold) 1.06f else 1.0f
    }

    /**
     * Wraps [text] to [maxWidth] points at [fontSize]. Explicit line breaks and blank lines are kept,
     * words stay together when possible, and over-long words are split by characters. No text is lost.
     */
    fun wrapText(text: String, maxWidth: Float, fontSize: Float, bold: Boolean = false): List<String> {
        val width = maxWidth.coerceAtLeast(fontSize)
        val clean = text.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ")
        val out = ArrayList<String>()
        for (rawLine in clean.split('\n')) {
            val line = rawLine.trimEnd()
            if (line.isBlank()) {
                out += ""
                continue
            }
            var current = ""
            for (word in line.trim().split(' ').filter { it.isNotEmpty() }) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (estimateWidth(candidate, fontSize, bold) <= width) {
                    current = candidate
                    continue
                }
                if (current.isNotEmpty()) {
                    out += current
                    current = ""
                }
                var rest = word
                while (rest.isNotEmpty()) {
                    if (estimateWidth(rest, fontSize, bold) <= width) {
                        current = rest
                        break
                    }
                    var take = rest.length - 1
                    while (take > 1 && estimateWidth(rest.substring(0, take), fontSize, bold) > width) take--
                    out += rest.substring(0, take)
                    rest = rest.substring(take)
                }
            }
            if (current.isNotEmpty()) out += current
        }
        return if (out.isEmpty()) listOf("") else out
    }

    /** Splits already wrapped [lines] into pages: [firstPage] lines on page 1, [nextPages] on later pages. */
    fun paginate(lines: List<String>, firstPage: Int, nextPages: Int): List<List<String>> {
        val first = firstPage.coerceAtLeast(1)
        val next = nextPages.coerceAtLeast(1)
        if (lines.isEmpty()) return listOf(emptyList())
        val pages = ArrayList<List<String>>()
        var index = 0
        var capacity = first
        while (index < lines.size) {
            val end = minOf(index + capacity, lines.size)
            pages += lines.subList(index, end)
            index = end
            capacity = next
        }
        return pages
    }

    // ---- WinAnsi encoding and PDF literal strings ----

    internal fun encodeWinAnsi(s: String): ByteArray {
        val out = ByteArrayOutputStream()
        for (ch in s) {
            val code = when {
                ch.code in 0x20..0x7E -> ch.code
                ch.code in 0xA0..0xFF -> ch.code
                ch == '\n' || ch == '\r' -> ' '.code
                else -> specialCode(ch) ?: '?'.code
            }
            out.write(code and 0xFF)
        }
        return out.toByteArray()
    }

    /** A PDF literal string `( ... )` in WinAnsi encoding with `(`, `)` and `\` escaped. */
    internal fun pdfString(s: String): ByteArray {
        val raw = encodeWinAnsi(s)
        val out = ByteArrayOutputStream()
        out.write('('.code)
        for (b in raw) {
            val v = b.toInt() and 0xFF
            if (v == '('.code || v == ')'.code || v == '\\'.code) out.write('\\'.code)
            if (v in 0..31) out.write(' '.code) else out.write(v)
        }
        out.write(')'.code)
        return out.toByteArray()
    }

    private fun num(value: Float): String = String.format(Locale.US, "%.1f", value)

    private fun appendLineText(sb: ByteArrayOutputStream, text: String) {
        sb.write(pdfString(text))
    }

    private fun writeAscii(out: ByteArrayOutputStream, s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))

    private fun contentPage(
        titleLines: List<String>, continuationTitle: String, lines: List<String>,
        firstPage: Boolean, footer: String
    ): ByteArray {
        val sb = ByteArrayOutputStream()
        val title = if (firstPage) titleLines else listOf(continuationTitle)
        val baseY = if (firstPage) TITLE_BASELINE else CONT_TITLE_BASELINE
        val lineGap = if (firstPage) TITLE_LEADING else 12.0f
        val accentY = baseY - (if (firstPage) 15.0f else 10.0f) - (title.size - 1) * lineGap
        val bodyTop = accentY - (if (firstPage) 18.0f else 16.0f)

        // Accent rule under the heading.
        writeAscii(sb, "q\n$COLOR_ACCENT rg\n${num(MARGIN)} ${num(accentY)} ${num(CONTENT_WIDTH)} 1.5 re f\nQ\n")
        title.forEachIndexed { i, line ->
            val size = if (firstPage) TITLE_SIZE else 9.5f
            val font = if (firstPage) "/F2" else "/F1"
            val color = if (firstPage) COLOR_TEXT else COLOR_MUTED
            writeAscii(sb, "BT\n$font ${num(size)} Tf\n$color rg\n1 0 0 1 ${num(MARGIN)} ${num(baseY - i * lineGap)} Tm\n")
            appendLineText(sb, line)
            writeAscii(sb, " Tj\nET\n")
        }
        var y = bodyTop
        for (line in lines) {
            if (line.isNotEmpty()) {
                writeAscii(sb, "BT\n/F1 ${num(BODY_SIZE)} Tf\n$COLOR_TEXT rg\n1 0 0 1 ${num(MARGIN)} ${num(y)} Tm\n")
                appendLineText(sb, line)
                writeAscii(sb, " Tj\nET\n")
            }
            y -= BODY_LEADING
        }
        // Footer: page x of y, left and a subtle app name on the right.
        writeAscii(sb, "BT\n/F1 9 Tf\n$COLOR_MUTED rg\n1 0 0 1 ${num(MARGIN)} 26 Tm\n")
        appendLineText(sb, footer)
        writeAscii(sb, " Tj\nET\n")
        val right = "Health Coach"
        val rightX = PAGE_WIDTH - MARGIN - estimateWidth(right, 9f)
        writeAscii(sb, "BT\n/F1 9 Tf\n$COLOR_MUTED rg\n1 0 0 1 ${num(rightX)} 26 Tm\n")
        appendLineText(sb, right)
        writeAscii(sb, " Tj\nET\n")
        return sb.toByteArray()
    }

    /**
     * Single-line continuation header for pages 2+. The full title is wrapped to the first line at the
     * small header size so a long title never runs past the right margin.
     */
    internal fun pdfContinuationTitle(title: String): String {
        val safe = title.replace(Regex("\\s+"), " ").trim().ifEmpty { "Health Coach" }
        return wrapText(safe, CONTENT_WIDTH - 4f, 9.5f).firstOrNull { it.isNotEmpty() }.orEmpty()
    }

    /**
     * Builds a complete PDF file. [pageLabel] formats the footer for (current page, total pages).
     * Blank [title] is allowed; empty [body] still produces a valid single page.
     */
    fun buildPdf(title: String, body: String, pageLabel: (Int, Int) -> String): ByteArray {
        val safeTitle = title.replace(Regex("\\s+"), " ").trim().ifEmpty { "Health Coach" }
        val titleLines = wrapText(safeTitle, CONTENT_WIDTH - 4f, TITLE_SIZE, bold = true).take(3)
        val accentY = TITLE_BASELINE - 15.0f - (titleLines.size - 1) * TITLE_LEADING
        val firstBodyTop = accentY - 18.0f
        val bodyLines = wrapText(body.replace("\r\n", "\n").replace('\r', '\n'), CONTENT_WIDTH - 4f, BODY_SIZE)
        val firstCapacity = ((firstBodyTop - BODY_BOTTOM) / BODY_LEADING).toInt().coerceAtLeast(1)
        val continuationTop = CONT_TITLE_BASELINE - 10.0f - 16.0f
        val nextCapacity = ((continuationTop - BODY_BOTTOM) / BODY_LEADING).toInt().coerceAtLeast(1)
        val pages = paginate(bodyLines, firstCapacity, nextCapacity)
        val total = pages.size
        val contents = pages.mapIndexed { i, lines ->
            contentPage(
                titleLines = titleLines,
                continuationTitle = pdfContinuationTitle(title),
                lines = lines,
                firstPage = i == 0,
                footer = pageLabel(i + 1, total)
            )
        }

        // Objects: 1 Catalog, 2 Pages, 3 Helvetica, 4 Helvetica-Bold, then page/content pairs.
        val objectCount = 4 + total * 2
        val kids = (0 until total).joinToString(" ") { "${5 + it * 2} 0 R" }
        val objects = ArrayList<ByteArray>(objectCount)
        objects += "<< /Type /Catalog /Pages 2 0 R >>".toByteArray(Charsets.ISO_8859_1)
        objects += "<< /Type /Pages /Kids [$kids] /Count $total >>".toByteArray(Charsets.ISO_8859_1)
        objects += "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>".toByteArray(Charsets.ISO_8859_1)
        objects += "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>".toByteArray(Charsets.ISO_8859_1)
        for (i in 0 until total) {
            val contentRef = 6 + i * 2
            objects += ("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${PAGE_WIDTH.toInt()} ${PAGE_HEIGHT.toInt()}] " +
                "/Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents $contentRef 0 R >>").toByteArray(Charsets.ISO_8859_1)
            objects += contents[i]
        }

        val file = ByteArrayOutputStream()
        writeAscii(file, "%PDF-1.4\n")
        // Binary marker so transfer tools treat the file as binary.
        file.write(byteArrayOf(0x25, 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), 0x0A))
        val offsets = IntArray(objectCount + 1)
        for (i in objects.indices) {
            val n = i + 1
            offsets[n] = file.size()
            writeAscii(file, "$n 0 obj\n")
            val bodyBytes = objects[i]
            val isStream = n >= 5 && n % 2 == 0
            if (isStream) {
                writeAscii(file, "<< /Length ${bodyBytes.size} >>\nstream\n")
                file.write(bodyBytes)
                writeAscii(file, "\nendstream\nendobj\n")
            } else {
                file.write(bodyBytes)
                writeAscii(file, "\nendobj\n")
            }
        }
        val xrefPos = file.size()
        writeAscii(file, "xref\n0 ${objectCount + 1}\n")
        writeAscii(file, "0000000000 65535 f \n")
        for (n in 1..objectCount) {
            writeAscii(file, String.format(Locale.US, "%010d 00000 n \n", offsets[n]))
        }
        writeAscii(file, "trailer\n<< /Size ${objectCount + 1} /Root 1 0 R >>\n")
        writeAscii(file, "startxref\n$xrefPos\n%%EOF\n")
        return file.toByteArray()
    }

    /** Builds the PDF with the localized footer from string resources. */
    fun buildClinicianPdf(ctx: Context, title: String, body: String): ByteArray =
        buildPdf(title, body) { page, total -> ctx.getString(R.string.clinician_pdf_page, page, total) }

    /** Writes the PDF to [out]; returns false instead of throwing when anything fails. */
    fun writeClinicianPdf(ctx: Context, out: OutputStream, title: String, body: String): Boolean = try {
        out.write(buildClinicianPdf(ctx, title, body))
        out.flush()
        true
    } catch (_: Exception) {
        false
    }
}

/** Top-level shorthand used by the report dialog. */
fun writeClinicianPdf(ctx: Context, out: OutputStream, title: String, body: String): Boolean =
    ClinicianPdf.writeClinicianPdf(ctx, out, title, body)
