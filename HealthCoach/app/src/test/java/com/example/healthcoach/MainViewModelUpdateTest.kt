package com.example.healthcoach

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.AppUpdate
import com.example.healthcoach.data.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/** ViewModel wiring for the in-app update: silent/manual check, cleanup and download state. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MainViewModelUpdateTest {
    private lateinit var app: Application
    private lateinit var ctx: Context
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        app = ApplicationProvider.getApplicationContext()
        ctx = app
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        Tokens(ctx).put("last_sync_ms", System.currentTimeMillis())
        AppUpdate.resetHooks()
        AppUpdate.updateDir(ctx).deleteRecursively()
    }

    @After
    fun tearDown() {
        AppUpdate.resetHooks()
        Dispatchers.resetMain()
    }

    private fun waitFor(timeoutMs: Long = 60_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            dispatcher.scheduler.advanceUntilIdle()
            if (cond()) return
            if (System.currentTimeMillis() > end) fail("Condition was not met in ${timeoutMs}ms")
            Thread.sleep(10)
        }
    }

    @Test
    fun manualCheckFindsNewerBuild() {
        val newer = BuildConfig.VERSION_CODE + 7
        AppUpdate.fetchText = { """{"versionCode":$newer,"versionName":"1.6","apkSize":42}""" }
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.checkForUpdate(manual = true)
        waitFor { vm.update.value.checked }
        val u = vm.update.value
        assertEquals(newer, u.info?.versionCode)
        assertEquals("1.6", u.info?.versionName)
        assertNull(u.error)
    }

    @Test
    fun currentBuildIsUpToDateAndOldDownloadIsRemoved() {
        AppUpdate.fetchText = { """{"versionCode":${BuildConfig.VERSION_CODE},"versionName":"1.5"}""" }
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val stale = AppUpdate.updateDir(ctx).apply { mkdirs() }
        File(stale, "HealthCoach-update.apk").writeBytes(ByteArray(3))
        vm.checkForUpdate(manual = true)
        waitFor { vm.update.value.checked }
        assertNull(vm.update.value.info)
        assertFalse(stale.exists())
    }

    @Test
    fun silentStartFailureStaysQuietAndManualFailureShowsError() {
        AppUpdate.fetchText = { throw IOException("offline") }
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.autoCheckUpdate()
        dispatcher.scheduler.advanceUntilIdle()
        waitFor { !vm.update.value.checking }
        assertFalse(vm.update.value.checked)
        assertNull(vm.update.value.error)
        vm.checkForUpdate(manual = true)
        dispatcher.scheduler.advanceUntilIdle()
        waitFor { vm.update.value.error != null }
        assertFalse(vm.update.value.checking)
        assertNotNull(vm.update.value.error)
    }

    @Test
    fun downloadStoresReadyFileAndReportsFullProgress() {
        val newer = BuildConfig.VERSION_CODE + 1
        AppUpdate.fetchText = { """{"versionCode":$newer,"versionName":"1.6","apkSize":4}""" }
        AppUpdate.downloadApk = { _, dest, onProgress ->
            dest.writeBytes(byteArrayOf(1, 2, 3, 4))
            onProgress(4, 4)
        }
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.checkForUpdate(manual = true)
        waitFor { vm.update.value.checked && vm.update.value.info != null }
        vm.downloadUpdate()
        waitFor { vm.update.value.readyFile != null && !vm.update.value.downloading }
        val file = vm.update.value.readyFile!!
        assertTrue(file.isFile)
        assertEquals(4L, file.length())
        assertEquals(100, vm.update.value.progressPct)
        assertNull(vm.update.value.error)
    }

    @Test
    fun failedDownloadShowsLocalizedError() {
        val newer = BuildConfig.VERSION_CODE + 1
        AppUpdate.fetchText = { """{"versionCode":$newer,"versionName":"1.6","apkSize":4}""" }
        AppUpdate.downloadApk = { _, _, _ -> throw IOException("offline") }
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.checkForUpdate(manual = true)
        waitFor { vm.update.value.checked && vm.update.value.info != null }
        vm.downloadUpdate()
        waitFor { !vm.update.value.downloading && vm.update.value.error != null }
        assertNull(vm.update.value.readyFile)
        assertEquals(ctx.getString(R.string.set_update_download_failed), vm.update.value.error)
    }
}
