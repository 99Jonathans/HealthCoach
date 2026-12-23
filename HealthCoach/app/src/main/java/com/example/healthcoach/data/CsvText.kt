package com.example.healthcoach.data

import android.content.ContentResolver
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Reads CSV text from exports of other apps. Many Windows/Excel exports are not UTF-8: UTF-16 LE/BE
 * ("Unicode text", with BOM or NUL-byte pattern) and Windows-1252 are decoded here, so umlauts in
 * German headers and food names ("Frühstück", "Käse") survive the import.
 */
object CsvText {
    /** Safety limit for one imported text file (CSV exports are normally well below 1 MB). */
    const val MAX_BYTES = 8 * 1024 * 1024
    private val CP1252: Charset = runCatching { Charset.forName("windows-1252") }.getOrDefault(StandardCharsets.ISO_8859_1)

    fun decode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte())
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte())
            return utf16(bytes, 2, StandardCharsets.UTF_16LE)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte())
            return utf16(bytes, 2, StandardCharsets.UTF_16BE)
        // BOM-less UTF-16: ASCII-heavy CSV has NUL in every second byte.
        if (bytes.size >= 8) {
            val pairs = minOf(bytes.size, 64) / 2
            var evenZero = 0
            var oddZero = 0
            for (i in 0 until pairs) {
                if (bytes[i * 2] == 0.toByte()) evenZero++
                if (bytes[i * 2 + 1] == 0.toByte()) oddZero++
            }
            if (oddZero * 2 > pairs) return utf16(bytes, 0, StandardCharsets.UTF_16LE)
            if (evenZero * 2 > pairs) return utf16(bytes, 0, StandardCharsets.UTF_16BE)
        }
        return strictUtf8(bytes) ?: String(bytes, CP1252)
    }

    /** Reads a picked or shared file as text; null when it cannot be opened or is larger than [maxBytes]. */
    fun read(cr: ContentResolver, uri: Uri, maxBytes: Int = MAX_BYTES): String? = runCatching {
        cr.openInputStream(uri)?.use { ins ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                if (out.size() + n > maxBytes) return@use null
                out.write(buf, 0, n)
            }
            decode(out.toByteArray())
        }
    }.getOrNull()

    private fun utf16(bytes: ByteArray, offset: Int, cs: Charset): String =
        String(bytes, offset, (bytes.size - offset) and 1.inv(), cs)

    private fun strictUtf8(bytes: ByteArray): String? = runCatching {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    }.getOrNull()
}
