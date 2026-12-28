package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ClinicianPdfTest {

    @Test fun wrapTextKeepsAllWordsAndRespectsWidth() {
        val text = "Calories: 2100 kcal (28 of 30 days logged) and a longer sentence about training and sleep."
        val max = 160f
        val lines = ClinicianPdf.wrapText(text, max, 11f)
        assertTrue(lines.size > 1)
        lines.forEach { line ->
            assertTrue("line too wide: $line", ClinicianPdf.estimateWidth(line, 11f) <= max)
        }
        // No word is lost or reordered (spaces are the only separator that wrapping may replace).
        assertEquals(
            text.split(' ').filter { it.isNotEmpty() },
            lines.joinToString(" ").split(' ').filter { it.isNotEmpty() }
        )
    }

    @Test fun wrapTextKeepsBlankLinesAndSplitsLongWords() {
        val longWord = "A".repeat(120)
        val text = "First line\n\n$longWord\nLast line"
        val lines = ClinicianPdf.wrapText(text, 100f, 11f)
        assertTrue(lines.contains(""))
        assertEquals("First line", lines.first())
        assertEquals("Last line", lines.last())
        val wordParts = lines.drop(2).dropLast(1).filter { it.isNotEmpty() }
        assertTrue("long word should split", wordParts.size > 1)
        assertEquals(longWord, wordParts.joinToString(""))
        wordParts.forEach { assertTrue(ClinicianPdf.estimateWidth(it, 11f) <= 100f) }
    }

    @Test fun wrapTextEmptyAndTabs() {
        assertEquals(listOf(""), ClinicianPdf.wrapText("", 200f, 11f))
        val lines = ClinicianPdf.wrapText("Col1\tCol2", 400f, 11f)
        assertEquals(listOf("Col1 Col2"), lines)
        assertTrue(lines.all { !it.contains('\t') })
    }

    @Test fun paginateUsesFirstAndFollowingCapacities() {
        val lines = (1..10).map { "Line $it" }
        val pages = ClinicianPdf.paginate(lines, 4, 3)
        assertEquals(listOf(4, 3, 3), pages.map { it.size })
        assertEquals(lines, pages.flatten())
        assertEquals(listOf(emptyList<String>()), ClinicianPdf.paginate(emptyList(), 4, 3))
        // Degenerate capacities never loop forever (both caps fall back to one line per page).
        assertEquals(10, ClinicianPdf.paginate(lines, 0, -1).size)
    }

    @Test fun winAnsiMapsUmlautsAndTypography() {
        val bytes = ClinicianPdf.encodeWinAnsi("Übung – Straße • 5 € …")
        val decoded = String(bytes, Charsets.ISO_8859_1)
        assertEquals("\u00DCbung \u0096 Stra\u00DFe \u0095 5 \u0080 \u0085", decoded)
        val escaped = String(ClinicianPdf.pdfString("a (b) \\ c"), Charsets.ISO_8859_1)
        assertEquals("(a \\(b\\) \\\\ c)", escaped)
    }

    @Test fun pdfIsValidAndContainsTitleBodyAndFooter() {
        val title = "Health Coach — Übersicht für Arzt oder Ernährungsberatung"
        val body = "Profil: Test\nKalorien: 2.100 kcal • 28 von 30 Tagen\nBesondere Zeichen: (())\\ äöüß"
        val bytes = ClinicianPdf.buildPdf(title, body) { page, total -> "Page $page of $total" }
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        assertTrue(text.contains("/Type /Page"))
        assertTrue(text.contains("/Count 1"))
        assertTrue(text.contains("Page 1 of 1"))
        assertTrue(text.contains("Health Coach"))
        // WinAnsi bytes: umlauts survive in the content stream.
        assertTrue(text.contains("Übersicht"))
        assertTrue(text.contains("äöüß"))
        assertTrue(text.contains("Kalorien: 2.100 kcal"))
        assertTrue(text.contains("/Encoding /WinAnsiEncoding"))
        assertTrue(text.contains("/BaseFont /Helvetica-Bold"))
        assertFalse(text.contains("null"))
        // The xref offset in startxref must point at the "xref" table.
        val startXref = Regex("startxref\\s+(\\d+)").find(text)?.groupValues?.get(1)?.toInt()
        assertTrue(startXref != null && text.startsWith("xref", startXref!!))
        // Every object offset in the xref table points at "n 0 obj".
        val entries = Regex("(\\d{10}) 00000 n ").findAll(text).map { it.groupValues[1].toInt() }.toList()
        assertEquals(6, entries.size) // catalog, pages, 2 fonts, page, content = 6 objects
        for ((i, off) in entries.withIndex()) assertTrue(text.startsWith("${i + 1} 0 obj", off))
    }

    @Test fun longBodyCreatesMultiplePagesAndKeepsStartAndEnd() {
        val body = buildString {
            appendLine("BEGIN OF SUMMARY")
            repeat(160) { appendLine("Row ${it + 1}: " + "data ".repeat(8)) }
            appendLine("END OF SUMMARY")
        }
        val bytes = ClinicianPdf.buildPdf("Long report", body) { page, total -> "Page $page of $total" }
        val text = String(bytes, Charsets.ISO_8859_1)
        val count = Regex("/Count (\\d+)").find(text)?.groupValues?.get(1)?.toInt() ?: 0
        assertTrue("expected several pages, got $count", count >= 3)
        assertTrue(text.contains("Page 1 of $count"))
        assertTrue(text.contains("Page $count of $count"))
        assertTrue(text.contains("BEGIN OF SUMMARY"))
        assertTrue(text.contains("END OF SUMMARY"))
        assertTrue(text.contains("/Type /Pages /Kids"))
    }

    @Test fun emptyBodyStillCreatesValidSinglePage() {
        val bytes = ClinicianPdf.buildPdf("", "") { p, t -> "$p/$t" }
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.contains("/Count 1"))
        assertTrue(text.contains("Health Coach"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
    }

    @Test fun localizedContextOverloadWritesPageLabel() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val bytes = ClinicianPdf.buildClinicianPdf(ctx, "Summary", "Line one\nLine two")
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.contains("Page 1 of 1"))
        assertTrue(text.contains("Line one"))
        val out = ByteArrayOutputStream()
        assertTrue(ClinicianPdf.writeClinicianPdf(ctx, out, "Summary", "Body"))
        assertTrue(String(out.toByteArray(), Charsets.ISO_8859_1).startsWith("%PDF-1.4"))
        assertTrue(out.size() > 500)
    }
}
