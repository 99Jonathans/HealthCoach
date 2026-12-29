package com.example.healthcoach

import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** On-device smoke test: a live workout opened from the Training tab saves the workout and its structured sets. */
@RunWith(AndroidJUnit4::class)
class LiveWorkoutSaveTest {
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
    }

    @After
    fun tearDown() {
        scenario?.close()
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

    @Test
    fun liveWorkoutSavesWorkoutAndStructuredSets() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        await { compose.onAllNodesWithText(ctx.getString(R.string.ui_tab_today)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("tab_training").performClick()
        await { compose.onAllNodesWithContentDescription(ctx.getString(R.string.live_title)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(ctx.getString(R.string.live_title)).performClick()
        await { compose.onAllNodesWithTag("live_finish_button").fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithTag("live_new_exercise").performScrollTo().performTextInput("Bench Press")
        compose.onNodeWithTag("live_add_exercise_button").performScrollTo().performClick()
        await { compose.onAllNodesWithTag("live_set_weight_0_0").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("live_set_weight_0_0").performScrollTo().performTextInput("80")
        compose.onNodeWithTag("live_set_reps_0_0").performScrollTo().performTextInput("8")
        compose.waitForIdle()
        // The finish button lives in the fixed bottom bar and does not need a scroll.
        compose.onNodeWithTag("live_finish_button").performClick()

        val end = System.currentTimeMillis() + 10_000
        while (runBlocking { AppDb.get(ctx).dao().allWorkoutsList().isEmpty() }) {
            if (System.currentTimeMillis() > end) fail("Live workout was not saved")
            Thread.sleep(100)
        }
        val dao = AppDb.get(ctx).dao()
        val workout = runBlocking { dao.allWorkoutsList().single() }
        assertEquals(ctx.getString(R.string.live_default_name), workout.name)
        val sets = runBlocking { dao.setsFor(workout.id) }
        assertEquals(1, sets.size)
        assertEquals("Bench Press", sets.single().exercise)
        assertEquals(80.0, sets.single().weightKg, 0.001)
        assertEquals(8, sets.single().reps)
        // After saving, the completion summary is shown and the live screen is closed.
        await { compose.onAllNodesWithText(ctx.getString(R.string.t5_complete_done)).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        val liveClosed = compose.onAllNodesWithTag("live_finish_button").fetchSemanticsNodes().isEmpty()
        assertEquals("Live screen must close after saving", true, liveClosed)
        compose.onNodeWithText(ctx.getString(R.string.t5_complete_done)).performClick()
    }
}
