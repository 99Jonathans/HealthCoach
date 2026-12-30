package com.example.healthcoach

import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** On-device smoke tests of app startup: first run shows onboarding, an onboarded user lands on Today. */
@RunWith(AndroidJUnit4::class)
class MainActivitySmokeTest {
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
        Tokens(ctx).put("last_sync_ms", System.currentTimeMillis())
    }

    @After
    fun tearDown() {
        scenario?.close()
        ctx.getSharedPreferences("live_workout", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun launch(onboarded: Boolean) {
        Tokens(ctx).put("onboarded", if (onboarded) 1L else 0L)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
    }

    private fun awaitText(text: String, timeoutMs: Long = 10_000) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            compose.waitForIdle()
            if (runCatching { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)) return
            if (System.currentTimeMillis() > end) fail("Text '$text' was not shown in ${timeoutMs}ms")
            Thread.sleep(100)
        }
    }

    @Test
    fun firstRunShowsOnboardingWelcome() {
        launch(onboarded = false)
        awaitText(ctx.getString(R.string.onb_welcome))
    }

    @Test
    fun onboardedUserSeesAllTabsOnToday() {
        launch(onboarded = true)
        awaitText(ctx.getString(R.string.ui_tab_today))
        awaitText(ctx.getString(R.string.ui_tab_nutrition))
        awaitText(ctx.getString(R.string.ui_tab_training))
        awaitText(ctx.getString(R.string.ui_tab_health))
        awaitText(ctx.getString(R.string.ui_tab_look))
        awaitText(ctx.getString(R.string.ui_tab_coach))
    }
}
