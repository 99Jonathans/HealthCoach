package com.example.healthcoach.notify

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.ai.Coach
import com.example.healthcoach.ai.applyActions
import com.example.healthcoach.data.AiSettings
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.FoodLookup
import com.example.healthcoach.data.FoodMatch
import com.example.healthcoach.data.LOOKUP_SOURCE_ESTIMATE
import com.example.healthcoach.data.LookupCandidate
import com.example.healthcoach.data.PendingFoodStore
import com.example.healthcoach.data.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** Background AI food queues post a confirmation notification; counts, permission and queue are respected. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class PendingFoodNotifyTest {
    private lateinit var ctx: Context
    private val delivered = mutableListOf<Int>()

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        delivered.clear()
        PendingFoodNotify.deliver = { _, n -> delivered += n }
        PendingFoodNotify.permissionCheck = { true }
        Coach.resetHooks()
        Coach.reviewCall = { _, items, _, _ -> items }
    }

    @After
    fun tearDown() {
        PendingFoodNotify.resetHooks()
        Coach.resetHooks()
    }

    @Test
    fun notifyHonoursCountAndPermission() {
        PendingFoodNotify.notify(ctx, 0)
        PendingFoodNotify.notify(ctx, -2)
        assertTrue(delivered.isEmpty())
        PendingFoodNotify.notify(ctx, 3)
        assertEquals(listOf(3), delivered)
        PendingFoodNotify.permissionCheck = { false }
        PendingFoodNotify.notify(ctx, 2)
        assertEquals(listOf(3), delivered)
    }

    @Test
    fun backgroundQueuePostsNotificationAndPersistsItems() = runBlocking {
        Coach.onlineCheck = { true }
        Coach.httpCall = { throw IOException("offline in test") }
        Coach.lookupCall = { _, _, q, date, meal, planned ->
            val chosen = LookupCandidate(
                name = q.desc, source = LOOKUP_SOURCE_ESTIMATE, sourceLabel = "Estimate",
                kcal100 = 100.0, protein100 = 10.0, carbs100 = 10.0, fat100 = 1.0
            )
            val base = FoodMatch(
                query = q, date = date, meal = meal, planned = planned, chosen = chosen, alternatives = emptyList(),
                grams = q.grams.coerceAtLeast(1), kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0
            )
            FoodLookup.recalc(base, base.grams, chosen)
        }
        val coach = Coach(ctx, AiSettings("test-key", "https://ai.test/v1", "test-model"))
        val out = coach.applyActions(
            "<item>{\"desc\":\"Oats\",\"grams\":80,\"estKcal\":300,\"estProtein\":10,\"estCarbs\":54,\"estFat\":6}</item>",
            "oats", null, onItems = null
        )
        assertFalse(out.contains("<item>"))
        assertEquals(listOf(1), delivered)
        assertEquals(1, PendingFoodStore.load(Tokens(ctx)).size)
    }
}
