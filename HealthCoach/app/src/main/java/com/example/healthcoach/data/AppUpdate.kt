package com.example.healthcoach.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Newer app build published in the rolling GitHub release at [AppUpdate.DEFAULT_BASE_URL]. */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val apkSize: Long
)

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
        return UpdateInfo(code, name, apkUrl(base), size)
    }

    /** Folder for the downloaded update APK (app-private, removed after a successful update check). */
    fun updateDir(ctx: Context): File = File(ctx.filesDir, "updates")

    fun clearDownloaded(ctx: Context) {
        runCatching { updateDir(ctx).deleteRecursively() }
    }

    /**
     * Downloads the APK into [dir] (or reuses a complete existing file of the expected size).
     * Writes to a `.part` file first and deletes it on any error, so a broken download is never installed.
     */
    suspend fun download(dir: File, info: UpdateInfo, onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        val dest = File(dir, APK_NAME)
        if (dest.isFile && dest.length() > 0 && (info.apkSize <= 0 || dest.length() == info.apkSize)) {
            onProgress(dest.length(), dest.length())
            return dest
        }
        return withContext(Dispatchers.IO) {
            dir.mkdirs()
            val part = File(dir, "$APK_NAME.part")
            if (part.exists()) part.delete()
            try {
                downloadApk(info.apkUrl, part, onProgress)
                if (part.length() <= 0) throw IOException("Empty APK")
                if (info.apkSize > 0 && part.length() != info.apkSize) throw IOException("APK size mismatch")
                if (dest.exists()) dest.delete()
                if (!part.renameTo(dest)) throw IOException("Could not store APK")
                dest
            } catch (e: Exception) {
                part.delete()
                throw e
            }
        }
    }

    /** True when the system may show the package installer for this app (Android 8+ per-app switch). */
    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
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

    private suspend fun httpGetText(url: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
        Http.streamClient.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code, r.body?.string().orEmpty().take(200))
            val bytes = r.body?.bytes() ?: throw IOException("Empty response")
            if (bytes.size > MAX_VERSION_JSON) throw IOException("version.json too large")
            String(bytes, Charsets.UTF_8)
        }
    }

    private suspend fun httpDownload(url: String, dest: File, onProgress: (Long, Long) -> Unit) =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
            // streamClient: no overall call timeout, so a slow mobile download is not cut off.
            Http.streamClient.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw HttpError(r.code, r.body?.string().orEmpty().take(200))
                val body = r.body ?: throw IOException("Empty response")
                val total = body.contentLength().takeIf { it > 0 } ?: 0L
                if (total > MAX_APK_BYTES) throw IOException("APK too large")
                var read = 0L
                dest.outputStream().use { out ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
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
        }
}
