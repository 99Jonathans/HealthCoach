package com.example.healthcoach

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.ui.AppLockSession
import com.example.healthcoach.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device app-lock scenario with a real device PIN (set on the emulator with
 * `adb shell locksettings set-pin 1234` before running): cold start is locked, the device credential
 * prompt unlocks the app, cancelling the prompt keeps the lock without reopening it in a loop, and a
 * trip to the background locks again immediately (delay 0).
 */
@RunWith(AndroidJUnit4::class)
class AppLockInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()
    private lateinit var ctx: Context
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        Tokens(ctx).clear()
        ctx.getSharedPreferences("live_workout", Context.MODE_PRIVATE).edit().clear().commit()
        runBlocking { AppDb.get(ctx).clearAllTables() }
        Tokens(ctx).put("onboarded", 1L)
        Tokens(ctx).put("last_sync_ms", System.currentTimeMillis())
        Tokens(ctx).put("app_lock", 1L)
        Tokens(ctx).put("app_lock_delay", 0L)
        AppLockSession.unlocked = false
        AppLockSession.externalUiDepth = 0
        AppLockSession.skipLockOnce = false
        AppLockSession.lastExternalAtMs = 0L
        AppLockSession.externalSinceMs = 0L
        AppLockSession.credentialPrompt = false
    }

    @After
    fun tearDown() {
        scenario?.close()
        AppLockSession.unlocked = false
        Tokens(ctx).clear()
        ctx.getSharedPreferences("live_workout", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun await(timeoutMs: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            compose.waitForIdle()
            if (runCatching(cond).getOrDefault(false)) return
            if (System.currentTimeMillis() > end) fail("Condition was not met in ${timeoutMs}ms")
            Thread.sleep(100)
        }
    }

    private fun shell(command: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }

    private fun focusedWindow(): String =
        shell("dumpsys window").lineSequence().firstOrNull { it.contains("mCurrentFocus") }.orEmpty()

    private fun launchLocked() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        await { compose.onAllNodesWithText(ctx.getString(R.string.app_lock_unlock_title)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun tapUnlockAndWaitForCredential() {
        compose.onNodeWithText(ctx.getString(R.string.app_lock_unlock_button)).performClick()
        // The system credential screen is a separate task in front of our activity. Wait for the
        // credential window itself (not just any window): after the previous test force-stopped the
        // settings process, the launcher can briefly take focus before the prompt appears.
        await(15_000) {
            val win = focusedWindow()
            win.contains("com.android.settings") || win.contains("ConfirmDeviceCredential") || win.contains("BiometricPrompt")
        }
    }

    @Test
    fun coldStartShowsLockScreenInsteadOfTabs() {
        launchLocked()
        assertEquals(0, compose.onAllNodesWithTag("tab_today").fetchSemanticsNodes().size)
    }

    @Test
    fun correctPinUnlocksAndBackgroundReturnLocksAgain() {
        launchLocked()
        tapUnlockAndWaitForCredential()
        // The system PIN pad accepts hardware key events; "input text" does not reach its custom field.
        Thread.sleep(800)
        shell("input keyevent KEYCODE_1 KEYCODE_2 KEYCODE_3 KEYCODE_4")
        Thread.sleep(200)
        shell("input keyevent KEYCODE_ENTER")
        await(10_000) { compose.onAllNodesWithTag("tab_today").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(AppLockSession.unlocked)

        // Background (stop) with delay 0 locks at once; returning shows the lock screen again.
        scenario?.moveToState(Lifecycle.State.CREATED)
        Thread.sleep(300)
        scenario?.moveToState(Lifecycle.State.RESUMED)
        await { compose.onAllNodesWithText(ctx.getString(R.string.app_lock_unlock_title)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, compose.onAllNodesWithTag("tab_today").fetchSemanticsNodes().size)
    }

    @Test
    fun closedCredentialPromptWithoutAuthKeepsLockWithoutLoop() {
        launchLocked()
        tapUnlockAndWaitForCredential()
        Thread.sleep(1_200)
        // Close the system credential prompt without authenticating (the prompt's process dies, so our
        // activity receives RESULT_CANCELED just like a cancelled prompt).
        shell("am force-stop com.android.settings")
        await(8_000) { scenario?.state == Lifecycle.State.RESUMED }
        await { compose.onAllNodesWithText(ctx.getString(R.string.app_lock_unlock_title)).fetchSemanticsNodes().isNotEmpty() }
        // No automatic re-open of the system prompt: the app stays resumed and locked.
        Thread.sleep(1_000)
        assertEquals(Lifecycle.State.RESUMED, scenario?.state)
        assertTrue(compose.onAllNodesWithText(ctx.getString(R.string.app_lock_unlock_button)).fetchSemanticsNodes().isNotEmpty())
        assertEquals(0, compose.onAllNodesWithTag("tab_today").fetchSemanticsNodes().size)
        assertTrue(!AppLockSession.unlocked)
    }
}
