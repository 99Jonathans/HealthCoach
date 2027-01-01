package com.example.healthcoach.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** In-app update check: version.json parsing and APK download into filesDir/updates. */
class AppUpdateTest {
    @get:Rule val tmp = TemporaryFolder()

    private val info = UpdateInfo(
        versionCode = 1005, versionName = "1.5",
        apkUrl = "https://example.test/HealthCoach.apk", apkSize = 8
    )

    @After
    fun tearDown() = AppUpdate.resetHooks()

    @Test
    fun signerKeysCompareFullCertificateBytesNotHashCodes() {
        // These two arrays collide in Arrays.hashCode() (31*0+31 == 31*1+0), which used to accept a foreign signer.
        val a = byteArrayOf(0, 31)
        val b = byteArrayOf(1, 0)
        assertEquals(a.contentHashCode(), b.contentHashCode())
        assertFalse(AppUpdate.signerKeys(listOf(a)) == AppUpdate.signerKeys(listOf(b)))
        assertTrue(AppUpdate.signerKeys(listOf(a, b)) == AppUpdate.signerKeys(listOf(b, a)))
    }

    @Test
    fun defaultUrlsPointToTheRollingRelease() {
        assertEquals(
            "https://github.com/99Jonathans/HealthCoach/releases/download/apk-latest/version.json",
            AppUpdate.versionUrl()
        )
        assertEquals(
            "https://github.com/99Jonathans/HealthCoach/releases/download/apk-latest/HealthCoach.apk",
            AppUpdate.apkUrl()
        )
    }

    @Test
    fun newerReleaseIsReportedWithUrlsAndSize() = runBlocking {
        var requested = ""
        AppUpdate.baseUrl = "https://example.test/apk-latest/"
        AppUpdate.fetchText = { url ->
            requested = url
            """{"versionCode":1005,"versionName":"1.5","apkSize":123456}"""
        }
        val got = AppUpdate.check(6)
        assertEquals("https://example.test/apk-latest/version.json", requested)
        assertEquals(1005, got!!.versionCode)
        assertEquals("1.5", got.versionName)
        assertEquals("https://example.test/apk-latest/HealthCoach.apk", got.apkUrl)
        assertEquals(123456L, got.apkSize)
    }

    @Test
    fun sameOrOlderReleaseIsUpToDate() = runBlocking {
        AppUpdate.fetchText = { """{"versionCode":6,"versionName":"1.5","apkSize":10}""" }
        assertNull(AppUpdate.check(6))
        assertNull(AppUpdate.check(7))
    }

    @Test
    fun missingOptionalFieldsAreTolerated() = runBlocking {
        AppUpdate.fetchText = { """{"versionCode":10}""" }
        val got = AppUpdate.check(6)
        assertEquals(10, got!!.versionCode)
        assertEquals("", got.versionName)
        assertEquals(0L, got.apkSize)
    }

    @Test
    fun invalidVersionJsonThrows() = runBlocking {
        AppUpdate.fetchText = { "<html>404</html>" }
        assertTrue(runCatching { AppUpdate.check(1) }.exceptionOrNull() is IOException)
        AppUpdate.fetchText = { """{"versionName":"1.5"}""" }
        assertTrue(runCatching { AppUpdate.check(1) }.exceptionOrNull() is IOException)
    }

    @Test
    fun downloadWritesApkAndReportsProgress() = runBlocking {
        val dir = tmp.newFolder("updates")
        val progress = mutableListOf<Pair<Long, Long>>()
        AppUpdate.downloadApk = { url, dest, onProgress ->
            assertEquals(info.apkUrl, url)
            dest.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
            onProgress(8, 8)
        }
        val file = AppUpdate.download(dir, info) { read, total -> progress += read to total }
        assertEquals("HealthCoach-update.apk", file.name)
        assertEquals(8L, file.length())
        assertEquals(listOf(8L to 8L), progress)
        assertFalse(File(dir, "HealthCoach-update.apk.part").exists())
    }

    @Test
    fun completeExistingDownloadIsReusedWithoutNetwork() = runBlocking {
        val dir = tmp.newFolder("reuse")
        File(dir, "HealthCoach-update.apk").writeBytes(ByteArray(8))
        var called = false
        AppUpdate.downloadApk = { _, _, _ -> called = true }
        val file = AppUpdate.download(dir, info)
        assertFalse(called)
        assertEquals(8L, file.length())
    }

    @Test
    fun wrongSizeIsRejectedAndPartialFileDeleted() = runBlocking {
        val dir = tmp.newFolder("size")
        AppUpdate.downloadApk = { _, dest, onProgress ->
            dest.writeBytes(ByteArray(5))
            onProgress(5, 5)
        }
        assertTrue(runCatching { AppUpdate.download(dir, info) }.exceptionOrNull() is IOException)
        assertFalse(File(dir, "HealthCoach-update.apk").exists())
        assertFalse(File(dir, "HealthCoach-update.apk.part").exists())
    }

    @Test
    fun failedDownloadDeletesPartialFile() = runBlocking {
        val dir = tmp.newFolder("fail")
        AppUpdate.downloadApk = { _, dest, _ ->
            dest.writeBytes(ByteArray(3))
            throw IOException("connection lost")
        }
        assertTrue(runCatching { AppUpdate.download(dir, info) }.exceptionOrNull() is IOException)
        assertFalse(File(dir, "HealthCoach-update.apk").exists())
        assertFalse(File(dir, "HealthCoach-update.apk.part").exists())
    }
}
