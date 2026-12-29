package com.example.healthcoach.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A photo that goes into a backup archive: zip entry name + source file. */
data class PhotoRef(val entry: String, val file: File)

/**
 * Backup archive (.hcb = ZIP): "backup.json" plus the chat photos under "photos/".
 * Pure java.util.zip so it runs on the JVM and under Robolectric without Android classes.
 */
object BackupArchive {
    const val JSON_ENTRY = "backup.json"
    private const val MAX_ENTRY_BYTES = 25 * 1024 * 1024
    /**
     * Uncompressed archive limit. Kept below [Backup.MAX_BACKUP_BYTES] so an encrypted archive
     * (Base64 grows by about a third) still fits into the read limit on restore.
     */
    const val MAX_TOTAL_BYTES = 96 * 1024 * 1024

    fun isZip(b: ByteArray): Boolean =
        b.size >= 4 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte() && b[2] == 0x03.toByte() && b[3] == 0x04.toByte()

    /** Strips directories and unsafe characters from a file name. */
    fun safeName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = base.map { c -> if (c.isLetterOrDigit() || c == '.' || c == '_' || c == '-') c else '_' }.joinToString("")
        return cleaned.trim('.', ' ').take(80).ifBlank { "file" }
    }

    /** Normalized entry name, or null when it is absolute, empty or contains ".." segments. */
    fun safeEntry(name: String): String? {
        val n = name.replace('\\', '/')
        if (n.isBlank() || n.startsWith("/")) return null
        val parts = n.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        return n
    }

    fun buildZip(json: String, photos: List<Pair<String, ByteArray>>): ByteArray = buildZipWith(json) { z, used ->
        for ((rawName, data) in photos) {
            val name = safeEntry(rawName) ?: continue
            if (name == JSON_ENTRY || !used.add(name)) continue
            z.putNextEntry(ZipEntry(name))
            z.write(data)
            z.closeEntry()
        }
    }

    /** Same as [buildZip], but streams the photo files straight from disk instead of holding all bytes in memory. */
    fun buildZipFromFiles(json: String, photos: List<PhotoRef>): ByteArray = buildZipWith(json) { z, used ->
        for (ref in photos) {
            val name = safeEntry(ref.entry) ?: continue
            if (name == JSON_ENTRY || !used.add(name)) continue
            if (!ref.file.isFile) continue
            z.putNextEntry(ZipEntry(name))
            ref.file.inputStream().use { it.copyTo(z, 16 * 1024) }
            z.closeEntry()
        }
    }

    private inline fun buildZipWith(json: String, entries: (ZipOutputStream, MutableSet<String>) -> Unit): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            z.putNextEntry(ZipEntry(JSON_ENTRY))
            z.write(json.toByteArray(Charsets.UTF_8))
            z.closeEntry()
            entries(z, HashSet())
        }
        return bos.toByteArray()
    }

    /** Returns (backup.json text, other entries) or null when the archive has no backup.json. */
    fun readZip(bytes: ByteArray): Pair<String, Map<String, ByteArray>>? {
        var json: String? = null
        val photos = LinkedHashMap<String, ByteArray>()
        var total = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory) continue
                val name = safeEntry(e.name) ?: continue
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = z.read(buf)
                    if (n <= 0) break
                    total += n
                    if (out.size() + n > MAX_ENTRY_BYTES || total > MAX_TOTAL_BYTES) throw IllegalArgumentException("Archive too large")
                    out.write(buf, 0, n)
                }
                if (name == JSON_ENTRY) json = out.toString("UTF-8") else photos[name] = out.toByteArray()
            }
        }
        return json?.let { it to photos }
    }
}
