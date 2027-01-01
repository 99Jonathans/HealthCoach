package com.example.healthcoach.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.coroutineContext

/** Newer app build published in the rolling GitHub release at [AppUpdate.DEFAULT_BASE_URL]. */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val apkSize: Long,
    /** Optional SHA-256 (hex) of the published APK; empty when version.json has none. */
    val sha256: String = "",
    /** Optional "what's new" text from version.json; empty when none. */
    val releaseNotes: String = ""
)

/** The downloaded file is not the announced update APK (wrong hash, package or version). */
class UpdateValidationException(message: String) : IOException(message)

/**
 * Checks the rolling GitHub release (`version.json` + `HealthCoach.apk`) for a newer build and
 * downloads the APK into `filesDir/updates`. The release assets must be readable without login
 * (public repository). Test seams: [baseUrl], [fetchText], [downloadApk] (call [resetHooks] after tests).
 */
object AppUpdate {
    const val DEFAULT_BASE_URL = "https://github.com/99Jonathans/HealthCoach/releases/download/apk-latest"
    const val MAX_VERSION_JSON = 64 * 1024
    const val MAX_APK_BYTES = 400L * 1024 * 1024
    private const val APK_NAME = "HealthCoach-update.apk"
    /** Sidecar file with the version code the stored APK belongs to (never part of the APK itself). */
    private const val VERSION_MARKER_SUFFIX = ".version"

    @Volatile var baseUrl: String = DEFAULT_BASE_URL
    @Volatile var fetchText: suspend (String) -> String = ::httpGetText
    @Volatile var downloadApk: suspend (String, File, (Long, Long) -> Unit) -> Unit = ::httpDownload

    fun versionUrl(base: String = baseUrl): String = "${base.trimEnd('/')}/version.json"
    fun apkUrl(base: String = baseUrl): String = "${base.trimEnd('/')}/HealthCoach.apk"

    fun resetHooks() {
        baseUrl = DEFAULT_BASE_URL
        fetchText = ::httpGetText
        downloadApk = ::httpDownload
    }

    /** Returns the newer build, or null when [currentVersionCode] is already current (or newer). */
    suspend fun check(currentVersionCode: Int): UpdateInfo? {
        val base = baseUrl
        val text = fetchText(versionUrl(base))
        val obj = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw IOException("Invalid version.json")
        val code = obj["versionCode"].str()?.toIntOrNull() ?: throw IOException("Missing versionCode")
        if (code <= currentVersionCode) return null
        val name = obj["versionName"].str()?.takeIf { it.isNotBlank() }.orEmpty()
        val size = obj["apkSize"].str()?.toLongOrNull()?.takeIf { it > 0 } ?: 0L
        val sha = obj["sha256"].str()?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }.orEmpty()
        val notes = listOf("releaseNotes", "notes", "changelog", "whatsNew", "whats_new")
            .firstNotNullOfOrNull { k -> obj[k].str()?.trim()?.takeIf { it.isNotEmpty() } }
            ?.take(2000).orEmpty()
        return UpdateInfo(code, name, apkUrl(base), size, sha, notes)
    }

    /** Folder for the downloaded update APK (app-private, removed after a successful update check). */
    fun updateDir(ctx: Context): File = File(ctx.filesDir, "updates")

    fun clearDownloaded(ctx: Context) {
        runCatching { updateDir(ctx).deleteRecursively() }
    }

    /** Hex SHA-256 of a file. */
    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { String.format(Locale.ROOT, "%02x", it) }
    }

    private fun versionMarker(file: File): File = File(file.parentFile, file.name + VERSION_MARKER_SUFFIX)

    private fun cachedVersionCode(file: File): Int? =
        runCatching { versionMarker(file).takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull() }.getOrNull()

    /** True when [file] is the APK of exactly [info] (same build, size and hash when announced). */
    fun matchesInfo(file: File, info: UpdateInfo): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        if (info.apkSize > 0 && file.length() != info.apkSize) return false
        val cached = cachedVersionCode(file)
        // Files without a marker (older app versions) are accepted when the announced size matches.
        if (cached != null && cached != info.versionCode) return false
        if (cached == null && info.apkSize <= 0) return false
        if (info.sha256.isNotBlank() && !sha256(file).equals(info.sha256, ignoreCase = true)) return false
        return true
    }

    /**
     * Downloads the APK into [dir]. A stored file is only reused when it belongs to the same build
     * ([info] version code/size/hash); an APK from another version is deleted and downloaded again.
     * Writes to a `.part` file first and deletes it on any error, so a broken download is never installed.
     */
    suspend fun download(dir: File, info: UpdateInfo, onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        val dest = File(dir, APK_NAME)
        if (dest.exists()) {
            if (matchesInfo(dest, info)) {
                onProgress(dest.length(), if (info.apkSize > 0) info.apkSize else dest.length())
                return dest
            }
            runCatching { dest.delete() }
            runCatching { versionMarker(dest).delete() }
        }
        runCatching { versionMarker(dest).delete() }
        return withContext(Dispatchers.IO) {
            dir.mkdirs()
            val part = File(dir, "$APK_NAME.part")
            if (part.exists()) part.delete()
            try {
                downloadApk(info.apkUrl, part, onProgress)
                if (part.length() <= 0) throw IOException("Empty APK")
                if (info.apkSize > 0 && part.length() != info.apkSize) throw IOException("APK size mismatch")
                if (info.sha256.isNotBlank() && !sha256(part).equals(info.sha256, ignoreCase = true)) {
                    throw UpdateValidationException("APK hash mismatch")
                }
                if (dest.exists()) dest.delete()
                if (!part.renameTo(dest)) throw IOException("Could not store APK")
                runCatching { versionMarker(dest).writeText(info.versionCode.toString()) }
                dest
            } catch (e: Exception) {
                part.delete()
                throw e
            }
        }
    }

    /**
     * Checks the downloaded file before it is handed to the installer: SHA-256 (when announced) and,
     * when the file parses as an APK, package name and version code must match this app and [info].
     */
    @Suppress("DEPRECATION")
    fun validateDownloaded(ctx: Context, file: File, info: UpdateInfo) {
        if (!file.isFile || file.length() <= 0L) throw UpdateValidationException("Missing APK")
        if (info.sha256.isNotBlank() && !sha256(file).equals(info.sha256, ignoreCase = true)) {
            throw UpdateValidationException("APK hash mismatch")
        }
        val flag = android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        val archive = runCatching { ctx.packageManager.getPackageArchiveInfo(file.absolutePath, flag) }.getOrNull()
        // Unparseable files cannot be checked here; the hash check above and the installer reject them.
        if (archive != null) {
            if (archive.packageName != ctx.packageName) throw UpdateValidationException("APK package mismatch")
            val code = runCatching { archive.longVersionCode.toInt() }.getOrDefault(-1)
            if (info.versionCode > 0 && code > 0 && code != info.versionCode) {
                throw UpdateValidationException("APK version mismatch")
            }
            // The update must be signed with the same key as the installed app, otherwise the installer fails late.
            val newSigners = archive.signingInfo?.let { si ->
                if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
            }?.let { signerKeys(it.map { sig -> sig.toByteArray() }) }.orEmpty()
            val own = runCatching {
                val pi = ctx.packageManager.getPackageInfo(ctx.packageName, flag)
                pi.signingInfo?.let { si ->
                    if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
                }?.let { signerKeys(it.map { sig -> sig.toByteArray() }) }.orEmpty()
            }.getOrDefault(emptySet())
            if (newSigners.isNotEmpty() && own.isNotEmpty() && newSigners != own) {
                throw UpdateValidationException("APK signature mismatch")
            }
        }
    }

    /** Full certificate bytes as Base64 keys; a 32-bit hashCode could collide and accept a foreign signer. */
    internal fun signerKeys(certs: List<ByteArray>): Set<String> =
        certs.map { java.util.Base64.getEncoder().encodeToString(it) }.toSet()

    /** Human-readable file size, e.g. "112 MB" or "4.2 MB". */
    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "?"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 100.0) String.format(Locale.getDefault(), "%.0f MB", mb)
        else String.format(Locale.getDefault(), "%.1f MB", mb)
    }

    /** True when the system may show the package installer for this app (per-app switch, minSdk 28+). */
    fun canInstall(ctx: Context): Boolean =
        runCatching { ctx.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    fun unknownSourcesSettingsIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** System installer for the downloaded APK; the existing app signature allows an in-place update. */
    fun installIntent(ctx: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private suspend fun httpGetText(url: String): String = coroutineScope {
        val req = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
        val call = Http.streamClient.newCall(req)
        // Cancelling the coroutine (Stop button, leaving the app) really aborts the running HTTP call.
        val handle = coroutineContext[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            withContext(Dispatchers.IO) {
                try {
                    call.execute().use { r ->
                        if (!r.isSuccessful) throw HttpError(r.code, r.body?.string().orEmpty().take(200))
                        val bytes = r.body?.bytes() ?: throw IOException("Empty response")
                        if (bytes.size > MAX_VERSION_JSON) throw IOException("version.json too large")
                        String(bytes, Charsets.UTF_8)
                    }
                } catch (e: IOException) {
                    coroutineContext.ensureActive()
                    throw e
                }
            }
        } finally {
            handle?.dispose()
        }
    }

    private suspend fun httpDownload(url: String, dest: File, onProgress: (Long, Long) -> Unit) = coroutineScope {
        val req = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
        // streamClient: no overall call timeout, so a slow mobile download is not cut off.
        val call = Http.streamClient.newCall(req)
        val handle = coroutineContext[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            withContext(Dispatchers.IO) {
                try {
                    call.execute().use { r ->
                        if (!r.isSuccessful) throw HttpError(r.code, r.body?.string().orEmpty().take(200))
                        val body = r.body ?: throw IOException("Empty response")
                        val total = body.contentLength().takeIf { it > 0 } ?: 0L
                        if (total > MAX_APK_BYTES) throw IOException("APK too large")
                        var read = 0L
                        dest.outputStream().use { out ->
                            body.byteStream().use { input ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    read += n
                                    if (read > MAX_APK_BYTES) throw IOException("APK too large")
                                    out.write(buf, 0, n)
                                    onProgress(read, total)
                                }
                            }
                        }
                    }
                } catch (e: IOException) {
                    coroutineContext.ensureActive()
                    throw e
                }
            }
        } finally {
            handle?.dispose()
        }
    }
}

/** One earlier release kept for the release-notes history in the update card. */
data class UpdateHistoryEntry(val versionCode: Int, val versionName: String, val notes: String)

/** Parses the stored update history (JSON); broken entries are skipped. */
fun parseUpdateHistory(raw: String?): List<UpdateHistoryEntry> {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return emptyList()
    val arr = runCatching { Json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return emptyList()
    return arr.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val code = (o["versionCode"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
        if (code <= 0) return@mapNotNull null
        UpdateHistoryEntry(
            versionCode = code,
            versionName = (o["versionName"] as? JsonPrimitive)?.contentOrNull.orEmpty().take(40),
            notes = (o["notes"] as? JsonPrimitive)?.contentOrNull.orEmpty().take(600)
        )
    }
}

/** Puts [info] at the top of the history (replacing an older entry with the same versionCode), max [max] entries. */
fun addUpdateHistory(raw: String?, info: UpdateInfo, max: Int = 5): String {
    val entry = UpdateHistoryEntry(info.versionCode, info.versionName.take(40), info.releaseNotes.take(600))
    val list = (listOf(entry) + parseUpdateHistory(raw).filter { it.versionCode != info.versionCode }).take(max.coerceAtLeast(1))
    val arr = buildJsonArray {
        list.forEach { e ->
            add(buildJsonObject {
                put("versionCode", e.versionCode); put("versionName", e.versionName); put("notes", e.notes)
            })
        }
    }
    return arr.toString()
}
