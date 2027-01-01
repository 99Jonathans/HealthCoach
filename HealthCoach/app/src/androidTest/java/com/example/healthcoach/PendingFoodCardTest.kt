package com.example.healthcoach

import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.FoodLookup
import com.example.healthcoach.data.FoodMatch
import com.example.healthcoach.data.LOOKUP_SOURCE_ESTIMATE
import com.example.healthcoach.data.LookupCandidate
import com.example.healthcoach.data.LookupQuery
import com.example.healthcoach.data.PendingFoodStore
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
import java.time.LocalDate

/** On-device smoke test: queued AI food items show the confirmation card and are saved only after confirming. */
@RunWith(AndroidJUnit4::class)
class PendingFoodCardTest {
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
    }

    private fun queuedMatch(name: String): FoodMatch {
        val q = LookupQuery(desc = name, grams = 80, estKcal = 300.0, estProtein = 10.0, estCarbs = 54.0, estFat = 6.0)
        val c = LookupCandidate(
            name = name, source = LOOKUP_SOURCE_ESTIMATE, sourceLabel = "Estimate",
            kcal100 = 375.0, protein100 = 12.5, carbs100 = 67.5, fat100 = 7.5
        )
        val base = FoodMatch(
            query = q, date = LocalDate.now().toString(), meal = "breakfast", planned = false,
            chosen = c, alternatives = listOf(c), grams = 80, kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0
        )
        return FoodLookup.recalc(base, 80, c)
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
    fun pendingFoodCardConfirmsAndSavesItem() {
        PendingFoodStore.save(Tokens(ctx), listOf(queuedMatch("Oats")))
        scenario = ActivityScenario.launch(MainActivity::class.java)
        await { compose.onAllNodesWithText(ctx.getString(R.string.items_dialog_title)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Oats").assertExists()
        // Nothing is written before the confirmation tap.
        assertEquals(0, runBlocking { AppDb.get(ctx).dao().allFood().size })

        compose.onNodeWithText(ctx.getString(R.string.items_confirm, 1)).performClick()
        val end = System.currentTimeMillis() + 10_000
        while (runBlocking { AppDb.get(ctx).dao().allFood().isEmpty() }) {
            if (System.currentTimeMillis() > end) fail("Confirmed food was not saved")
            Thread.sleep(100)
        }
        val saved = runBlocking { AppDb.get(ctx).dao().allFood().single() }
        assertEquals("Oats", saved.text)
        assertEquals(300.0, saved.kcal, 0.001)
        // The confirmation card is gone and the queue is empty.
        await { compose.onAllNodesWithText(ctx.getString(R.string.items_dialog_title)).fetchSemanticsNodes().isEmpty() }
        assertEquals(0, PendingFoodStore.load(Tokens(ctx)).size)
    }
}
