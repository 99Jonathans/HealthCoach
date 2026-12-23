package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/** CSV exports from Windows/Excel are often UTF-16 or Windows-1252; umlauts must survive. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CsvTextTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun utf8WithAndWithoutBomIsDecoded() {
        val text = "Datum;Lebensmittel;Eiweiß\n15.12.2026;Käse;25\n"
        assertEquals(text, CsvText.decode(text.toByteArray(StandardCharsets.UTF_8)))
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(StandardCharsets.UTF_8)
        assertEquals(text, CsvText.decode(bom))
    }

    @Test
    fun utf16WithBomIsDecoded() {
        val text = "Datum;Mahlzeit;Lebensmittel\n15.12.2026;Frühstück;Käse\n"
        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(StandardCharsets.UTF_16LE)
        val be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.toByteArray(StandardCharsets.UTF_16BE)
        assertEquals(text, CsvText.decode(le))
        assertEquals(text, CsvText.decode(be))
    }

    @Test
    fun bomlessUtf16IsDetectedByNullBytes() {
        val text = "Date,Food,Calories\n2026-12-15,Cheese,100\n"
        assertEquals(text, CsvText.decode(text.toByteArray(StandardCharsets.UTF_16LE)))
        assertEquals(text, CsvText.decode(text.toByteArray(StandardCharsets.UTF_16BE)))
    }

    @Test
    fun windows1252FallbackKeepsUmlauts() {
        val text = "Datum;Mahlzeit;Lebensmittel;Kalorien\n15.12.2026;Frühstück;Käse;120\n"
        val bytes = text.toByteArray(Charset.forName("windows-1252"))
        assertEquals(text, CsvText.decode(bytes))
    }

    @Test
    fun readFileUriDecodesAndEnforcesSizeLimit() {
        val file = File(ctx.cacheDir, "csvtext_test.csv")
        val text = "Datum;Lebensmittel;Fett\n15.12.2026;Müsli;8\n"
        file.writeBytes(text.toByteArray(Charset.forName("windows-1252")))
        assertEquals(text, CsvText.read(ctx.contentResolver, Uri.fromFile(file)))
        assertNull(CsvText.read(ctx.contentResolver, Uri.fromFile(file), maxBytes = 10))
        file.delete()
    }
}
