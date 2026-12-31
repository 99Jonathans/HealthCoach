package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class FileUtilTest {
    @Test
    fun uppercaseImageExtensionAndMealParsingSurviveTurkishLocale() {
        val old = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"))
            assertTrue(FileUtil.isImagePath("PHOTO.HEIC"))
            assertTrue(FileUtil.isImagePath("scan.JPG"))
            assertEquals("dinner", normalizeMeal("DINNER"))
            assertEquals("lunch", normalizeMeal("LUNCH"))
            assertEquals("whey isolate", foodKey("Whey ISOLATE"))
            assertEquals(listOf(SetEntry(80.0, 8)), ExerciseStats.parseSets("80 KG x 8"))
            assertEquals(listOf(SetEntry(0.0, 10)), ExerciseStats.parseSets("10 REPS"))
        } finally {
            java.util.Locale.setDefault(old)
        }
    }

    @Test
    fun docxXmlBecomesPlainText() {
        val xml = "<w:document><w:body>" +
            "<w:p><w:r><w:t>Hallo</w:t></w:r><w:r><w:t xml:space=\"preserve\"> Welt &amp; mehr</w:t></w:r></w:p>" +
            "<w:p><w:r><w:t>Zeile 2</w:t><w:br/><w:t>Zeile 3</w:t></w:r></w:p>" +
            "</w:body></w:document>"
        assertEquals("Hallo Welt & mehr\nZeile 2\nZeile 3", FileUtil.docxXmlToText(xml))
    }

    @Test
    fun docxZipExtractsWordDocument() {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write("<w:document><w:body><w:p><w:r><w:t>Eiweiß 160 g</w:t></w:r></w:p></w:body></w:document>".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("docProps/core.xml"))
            zip.write("<core/>".toByteArray())
            zip.closeEntry()
        }
        assertEquals("Eiweiß 160 g", FileUtil.docxText(bos.toByteArray()))
        assertNull(FileUtil.docxText("not a zip".toByteArray()))
    }

    @Test
    fun hugeDocxXmlIsRejectedInsteadOfInflatingMemory() {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            val chunk = "<w:p><w:r><w:t>" + "x".repeat(64 * 1024) + "</w:t></w:r></w:p>"
            repeat(140) { zip.write(chunk.toByteArray()) } // ~9 MB unpacked XML, tiny compressed
            zip.closeEntry()
        }
        assertNull(FileUtil.docxText(bos.toByteArray()))
    }

    @Test
    fun savesAndReadsExtractedText() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val path = FileUtil.saveText(ctx, "Kurzprotokoll 20.12.")
        assertEquals("Kurzprotokoll 20.12.", FileUtil.readText(path))
        assertFalse(FileUtil.isImagePath(path))
        assertTrue(FileUtil.isImagePath("/data/img_1.JPG"))
        assertFalse(FileUtil.isImagePath("/data/doc_1.txt"))
    }

    @Test
    fun longTextIsShortened() {
        val long = (1..2000).joinToString("\n") { "Zeile $it mit etwas Inhalt für den Test" }
        val out = FileUtil.limit(long)
        assertTrue(out.length <= FileUtil.MAX_TEXT_CHARS + 40)
        assertTrue(out.contains("(file shortened)"))
        assertEquals("kurz", FileUtil.limit("  kurz  "))
    }
}
