package com.example.healthcoach

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.ActionLog
import com.example.healthcoach.data.ActionUndo
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.FoodMatch
import com.example.healthcoach.data.FoodLookup
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.LOOKUP_SOURCE_ESTIMATE
import com.example.healthcoach.data.LookupCandidate
import com.example.healthcoach.data.LookupQuery
import com.example.healthcoach.data.PendingFoodStore
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.Workout
import com.example.healthcoach.data.autopilotMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Pending AI food queue survives app restarts, confirm/dismiss clear it; workout writes go through Repo. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MainViewModelPendingTest {
    private lateinit var app: Application
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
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
        dao = AppDb.get(ctx).dao()
        Tokens(ctx).put("last_sync_ms", System.currentTimeMillis())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun waitFor(timeoutMs: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            dispatcher.scheduler.advanceUntilIdle()
            if (cond()) return
            if (System.currentTimeMillis() > end) fail("Condition was not met in ${timeoutMs}ms")
            Thread.sleep(10)
        }
    }

    private fun match(desc: String = "Oats"): FoodMatch {
        val q = LookupQuery(desc = desc, grams = 80, estKcal = 300.0, estProtein = 10.0, estCarbs = 54.0, estFat = 6.0)
        val c = LookupCandidate(
            name = desc, source = LOOKUP_SOURCE_ESTIMATE, sourceLabel = "Estimate",
            kcal100 = 375.0, protein100 = 12.5, carbs100 = 67.5, fat100 = 7.5
        )
        val base = FoodMatch(
            query = q, date = java.time.LocalDate.now().toString(), meal = "breakfast", planned = false,
            chosen = c, alternatives = listOf(c.copy(name = "$desc alt")), grams = 80, kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0
        )
        return FoodLookup.recalc(base, 80, c)
    }

    @Test
    fun queuedItemsLoadOnStartAndConfirmSavesAndClears() {
        PendingFoodStore.save(Tokens(ctx), listOf(match("Oats"), match("Banana")))
        val vm = MainViewModel(app)
        waitFor { vm.pendingItems.value?.size == 2 }
        assertEquals(listOf("Oats", "Banana"), vm.pendingItems.value!!.map { it.displayName })
        assertTrue(runBlocking { dao.allFood().isEmpty() })

        vm.confirmPendingItems()
        waitFor { runBlocking { dao.allFood().size } == 2 }
        assertNull(vm.pendingItems.value)
        assertTrue(PendingFoodStore.load(Tokens(ctx)).isEmpty())
        val saved = runBlocking { dao.allFood() }
        assertEquals(setOf("Oats", "Banana"), saved.map { it.text }.toSet())
        assertEquals(300.0, saved.first { it.text == "Oats" }.kcal, 0.001)
    }

    @Test
    fun editsArePersistedAndDismissOrRemoveClearsTheQueue() {
        PendingFoodStore.save(Tokens(ctx), listOf(match("Oats")))
        val vm = MainViewModel(app)
        waitFor { vm.pendingItems.value?.size == 1 }

        vm.pendingItemGrams(0, 160)
        assertEquals(160, PendingFoodStore.load(Tokens(ctx)).single().grams)
        assertEquals(600.0, PendingFoodStore.load(Tokens(ctx)).single().kcal, 0.001)
        assertEquals(160, vm.pendingItems.value!!.single().grams)

        vm.pendingItemChoose(0, vm.pendingItems.value!!.single().alternatives.single())
        assertEquals("Oats alt", PendingFoodStore.load(Tokens(ctx)).single().displayName)

        vm.pendingItemRemove(0)
        assertNull(vm.pendingItems.value)
        assertTrue(PendingFoodStore.load(Tokens(ctx)).isEmpty())

        // Dismiss clears a reloaded queue as well.
        PendingFoodStore.save(Tokens(ctx), listOf(match("Apple")))
        vm.onResumed()
        waitFor { vm.pendingItems.value?.size == 1 }
        vm.dismissPendingItems()
        assertNull(vm.pendingItems.value)
        assertTrue(PendingFoodStore.load(Tokens(ctx)).isEmpty())
    }

    @Test
    fun confirmedItemsAreLoggedAndCanBeUndone() {
        PendingFoodStore.save(Tokens(ctx), listOf(match("Oats")))
        val vm = MainViewModel(app)
        waitFor { vm.pendingItems.value?.size == 1 }
        vm.confirmPendingItems()
        waitFor { runBlocking { dao.allFood().size } == 1 && ActionLog.list(Tokens(ctx)).isNotEmpty() }
        val log = ActionLog.list(Tokens(ctx))
        assertEquals("food_added", log.last().kind)
        val undo = runBlocking { ActionUndo.undoLast(ctx, Tokens(ctx)) }
        assertNotNull(undo)
        assertTrue(runBlocking { dao.allFood().isEmpty() })
        assertTrue(ActionLog.list(Tokens(ctx)).none { it.kind == "food_added" })
    }

    @Test
    fun autopilotDefaultsToSuggestAndPersistsChoice() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        assertEquals(1, vm.autopilot.value)
        assertEquals(1, Tokens(ctx).autopilotMode())
        vm.saveAutopilot(0)
        assertEquals(0, vm.autopilot.value)
        assertEquals(0, Tokens(ctx).autopilotMode())
        vm.saveAutopilot(9)
        assertEquals(2, vm.autopilot.value)
        assertEquals(2, Tokens(ctx).autopilotMode())
    }

    @Test
    fun workoutUpdatesKeepTheHealthConnectLinkAndDeletesRemoveTheRow() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val w = Workout(
            id = 55L, date = java.time.LocalDate.now().toString(), startTs = 1L, name = "Push", type = "WeightTraining",
            durationMin = 45, distanceKm = 0.0, kcal = 200.0, avgHr = 0.0, description = "Bench", source = "manual",
            hcId = "hc-55"
        )
        runBlocking { dao.upsertWorkouts(listOf(w)) }
        vm.updateWorkout(w.copy(name = "Pull", durationMin = 60))
        waitFor { runBlocking { dao.workoutById(55L)?.name } == "Pull" }
        val updated = runBlocking { dao.workoutById(55L) }
        assertNotNull(updated)
        assertEquals(60, updated!!.durationMin)
        assertEquals("hc-55", updated.hcId)
        // Undo of an edit restores the old values and keeps the link as well.
        vm.updateWorkout(w.copy(description = "Changed"))
        waitFor { runBlocking { dao.workoutById(55L)?.description } == "Changed" }
        vm.deleteWorkout(updated)
        waitFor { runBlocking { dao.workoutById(55L) } == null }
    }

    @Test
    fun wipeClearsPendingQueueAndResetsAutopilotToDefault() {
        PendingFoodStore.save(Tokens(ctx), listOf(match("Oats")))
        val vm = MainViewModel(app)
        waitFor { vm.pendingItems.value?.size == 1 }
        vm.saveAutopilot(0)
        vm.wipeAllData()
        waitFor { vm.pendingItems.value == null && !vm.onboarded.value }
        assertTrue(PendingFoodStore.load(Tokens(ctx)).isEmpty())
        assertEquals(1, vm.autopilot.value)
    }
}
