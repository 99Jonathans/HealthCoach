package com.example.healthcoach

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.ActionLog
import com.example.healthcoach.data.ActionUndo
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Backup
import com.example.healthcoach.data.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Verifies that the in-memory AI action log and coach settings refresh after backup restore and wipe. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MainViewModelActionLogTest {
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
        // Prevent the constructor from starting a full sync in the background.
        Tokens(ctx).put("last_sync_ms", System.currentTimeMillis())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Advances the main test dispatcher and waits until [cond] is true or the timeout is reached. */
    private fun waitFor(timeoutMs: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            dispatcher.scheduler.advanceUntilIdle()
            if (cond()) return
            if (System.currentTimeMillis() > end) fail("Condition was not met in ${timeoutMs}ms")
            Thread.sleep(10)
        }
    }

    @Test
    fun restoreAndWipeRefreshAiActionLogAndCoachSettings() = runBlocking {
        val t = Tokens(ctx)
        // Backup made in chat mode. Backups never include the AI action log.
        val file = File(ctx.cacheDir, "vm-backup.json")
        file.delete()
        t.put("coach_mode", "chat")
        Backup.exportJson(ctx, Uri.fromFile(file))
        // Local state before the restore: copilot mode and one audit entry.
        t.put("coach_mode", "copilot")
        ActionLog.add(t, "water_added", "250 ml", ActionUndo.idsJson(listOf(1L)))

        val vm = MainViewModel(app)
        waitFor { vm.aiActions.value.size == 1 && vm.activeThread.value > 0L }
        vm.restoreBackup(Uri.fromFile(file), replace = false)
        waitFor { vm.aiActions.value.isEmpty() && vm.coachMode.value == "chat" }
        assertTrue(ActionLog.list(Tokens(ctx)).isEmpty())

        // Wipe: a fresh VM loads a log entry, wipe clears tokens and the in-memory list.
        ActionLog.add(t, "water_added", "200 ml", ActionUndo.idsJson(listOf(2L)))
        val vm2 = MainViewModel(app)
        waitFor { vm2.aiActions.value.size == 1 }
        vm2.wipeAllData()
        waitFor { vm2.aiActions.value.isEmpty() && !vm2.onboarded.value }
        assertTrue(ActionLog.list(Tokens(ctx)).isEmpty())
        assertNull(Tokens(ctx).str(ActionLog.KEY))
    }
}
