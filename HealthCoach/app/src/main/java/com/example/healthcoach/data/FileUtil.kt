package com.example.healthcoach.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.healthcoach.R
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Reads files the user attaches to a chat: images stay images, documents (PDF, DOCX, TXT, CSV, MD, JSON, XML)
 * are converted to plain text that is sent to the AI together with the message.
 */
object FileUtil {
    const val MAX_BYTES = 15 * 1024 * 1024
    const val MAX_TEXT_CHARS = 12_000
    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")

    fun isImagePath(path: String): Boolean = path.substringAfterLast('.', "").lowercase(Locale.ROOT) in IMAGE_EXT

    /** Display name of a content URI ("file.pdf"), or "file" when the provider gives none. */
    fun displayName(ctx: Context, uri: Uri): String {
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0) c.getString(i)?.takeIf { it.isNotBlank() }?.let { return it.take(80) }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }?.take(80) ?: "file"
    }

    fun isImageMime(mime: String?): Boolean = mime?.startsWith("image/") == true

    /**
     * Extracts plain text from a document URI. Returns null when the file is too large or the format is unsupported.
     * PDF and DOCX extraction happens on a best-effort basis; text files are read as UTF-8.
     */
    fun extractText(ctx: Context, uri: Uri, name: String, mime: String? = ctx.contentResolver.getType(uri)): String? {
        val lower = name.lowercase(Locale.ROOT)
        val size = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else -1L
            }
        }.getOrNull() ?: -1L
        if (size > MAX_BYTES) return null
        return when {
            lower.endsWith(".pdf") || mime == "application/pdf" -> extractPdf(ctx, uri)
            lower.endsWith(".docx") || mime == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" ->
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    val bytes = input.readAtMost(MAX_BYTES + 1) ?: return null
                    if (bytes.size > MAX_BYTES) return null
                    docxText(bytes)
                }
            isTextLike(lower, mime) -> ctx.contentResolver.openInputStream(uri)?.use { input ->
                val bytes = input.readAtMost(MAX_BYTES + 1) ?: return null
                if (bytes.size > MAX_BYTES) return null
                String(bytes, Charsets.UTF_8).trim().ifEmpty { null }
            }
            else -> null
        }?.let { limit(it, "\n… " + ctx.getString(R.string.data_file_shortened)) }
    }

    private fun isTextLike(lower: String, mime: String?): Boolean {
        val ext = lower.substringAfterLast('.', "")
        if (ext in setOf("txt", "csv", "tsv", "md", "markdown", "json", "xml", "log", "yaml", "yml", "html", "htm")) return true
        return mime?.startsWith("text/") == true || mime == "application/json" || mime == "application/csv"
    }

    /** Trims extracted text to a size that fits comfortably into the chat prompt. */
    fun limit(text: String, suffix: String = "\n… (file shortened)"): String {
        val t = text.trim()
        if (t.length <= MAX_TEXT_CHARS) return t
        val cut = t.take(MAX_TEXT_CHARS)
        val lastBreak = maxOf(cut.lastIndexOf('\n'), cut.lastIndexOf(". "))
        return (if (lastBreak > MAX_TEXT_CHARS * 2 / 3) cut.take(lastBreak + 1) else cut).trimEnd() + suffix
    }

    private fun extractPdf(ctx: Context, uri: Uri): String? = runCatching {
        PDFBoxResourceLoader.init(ctx.applicationContext)
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readAtMost(MAX_BYTES + 1) ?: return@use null
            if (bytes.size > MAX_BYTES) return@use null
            PDDocument.load(bytes).use { doc ->
                PDFTextStripper().apply { sortByPosition = true }.getText(doc).trim().ifEmpty { null }
            }
        }
    }.getOrNull()

    /** Plain text from the XML part of a DOCX file (paragraphs, tabs and line breaks). */
    fun docxText(bytes: ByteArray): String? = runCatching {
        var xml: String? = null
        ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    // Bound the unpacked XML: a small DOCX can otherwise expand to hundreds of MB (zip bomb).
                    val raw = zip.readAtMost(MAX_DOCX_XML + 1) ?: return@use
                    if (raw.size <= MAX_DOCX_XML) xml = raw.toString(Charsets.UTF_8)
                    break
                }
                entry = zip.nextEntry
            }
        }
        xml?.let { docxXmlToText(it) }?.ifBlank { null }
    }.getOrNull()

    private const val MAX_DOCX_XML = 8 * 1024 * 1024

    private val textRun = Regex("<w:t[^>]*>(.*?)</w:t>", RegexOption.DOT_MATCHES_ALL)
    private val anyTag = Regex("<[^>]+>")

    /** Converts WordprocessingML paragraph XML into plain text (pure, unit-testable). */
    fun docxXmlToText(xml: String): String {
        return xml.split("</w:p>").mapNotNull { p ->
            var s = textRun.replace(p) { it.groupValues[1] }
            s = s.replace(Regex("<w:tab[^>]*/>"), "\t").replace(Regex("<w:br[^>]*/>"), "\n")
            s = decodeEntities(anyTag.replace(s, "")).trim()
            s.ifEmpty { null }
        }.joinToString("\n")
    }

    private fun decodeEntities(s: String): String = s
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
        .replace("&amp;", "&")

    /** Saves extracted document text under filesDir/chat_files and returns the absolute path. */
    fun saveText(ctx: Context, text: String): String {
        val dir = File(ctx.filesDir, "chat_files").apply { mkdirs() }
        val f = File(dir, "doc_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(8)}.txt")
        f.writeText(text, Charsets.UTF_8)
        return f.absolutePath
    }

    fun readText(path: String): String? = runCatching { File(path).readText(Charsets.UTF_8) }.getOrNull()

    private fun InputStream.readAtMost(max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = read(buf)
            if (n <= 0) break
            total += n
            if (total > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
