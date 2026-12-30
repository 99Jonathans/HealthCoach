package com.example.healthcoach

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Fast
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.Repo
import com.example.healthcoach.data.SavedRecipe
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.weekStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
import java.time.LocalDate

/** ViewModel wiring of the final nutrition round: fast alarm, chat-mode quick commands, move, recipe plan. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class NutritionFinalVmTest {
    private lateinit var app: Application
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private val dispatcher = StandardTestDispatcher()
    private val today = LocalDate.now()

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
    fun editingOrDeletingACompletedFastKeepsTheActiveFastAlarm() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val now = System.currentTimeMillis()
        val activeId = runBlocking { dao.addFast(Fast(startTs = now, endTs = null, goalMin = 960)) }
        val active = runBlocking { dao.activeFastNow() }!!
        assertEquals(activeId, active.id)
        val oldId = runBlocking {
            dao.addFast(Fast(startTs = now - 2 * 86_400_000L, endTs = now - 86_400_000L, goalMin = 960))
        }
        // Marker of an already announced goal: FastReminder.cancel() would remove it.
        val marker = "${active.startTs}:${active.goalMin}"
        Tokens(ctx).put("fast_goal_shown", marker)

        val oldFast = runBlocking { dao.fastHistory().first() }.single { it.id == oldId }
        val newEnd = oldFast.endTs!! + 60_000L
        vm.updateFast(oldFast, oldFast.startTs, newEnd)
        waitFor { runBlocking(Dispatchers.IO) { dao.fastHistory().first() }.any { it.id == oldId && it.endTs == newEnd } }
        assertEquals("editing an old fast must not cancel the active fast goal", marker, Tokens(ctx).str("fast_goal_shown"))
        assertNotNull(runBlocking { dao.activeFastNow() })

        val updatedOld = runBlocking { dao.fastHistory().first() }.single { it.id == oldId }
        vm.deleteFast(updatedOld)
        waitFor { runBlocking(Dispatchers.IO) { dao.fastHistory().first() }.none { it.id == oldId } }
        assertEquals("deleting an old fast must not cancel the active fast goal", marker, Tokens(ctx).str("fast_goal_shown"))

        // Deleting the running fast itself clears the alarm and the marker.
        vm.deleteFast(active)
        waitFor {
            runBlocking(Dispatchers.IO) { dao.activeFastNow() } == null && Tokens(ctx).str("fast_goal_shown") == null
        }
        assertNull(Tokens(ctx).str("fast_goal_shown"))
    }

    @Test
    fun chatModeBlocksLocalWriteCommandsAndCopilotAllowsThem() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.setCoachMode("chat")
        assertTrue(vm.runQuickCommand("250 ml water"))
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, runBlocking(Dispatchers.IO) { dao.waterTotalNow(today.toString()) })

        vm.setCoachMode("copilot")
        assertTrue(vm.runQuickCommand("250 ml water"))
        waitFor { runBlocking(Dispatchers.IO) { dao.waterTotalNow(today.toString()) } == 250 }
        assertEquals(250, runBlocking(Dispatchers.IO) { dao.waterTotalNow(today.toString()) })

        vm.setCoachMode("chat")
        assertTrue(vm.runQuickCommand("weight 82.5"))
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(runBlocking(Dispatchers.IO) { dao.allBody() }.isEmpty())
    }

    @Test
    fun movingAFoodToAnotherDayKeepsItsValuesAndMeal() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val f = Food(
            date = today.toString(), text = "Oats", kcal = 300.0, protein = 10.0, carbs = 50.0, fat = 6.0,
            meal = "breakfast", grams = 80
        )
        val id = runBlocking(Dispatchers.IO) { Repo.addFood(ctx, f) }
        val saved = runBlocking(Dispatchers.IO) { dao.foodById(id) }!!
        val yesterday = today.minusDays(1).toString()
        vm.updateFood(saved.copy(date = yesterday))
        waitFor { runBlocking(Dispatchers.IO) { dao.foodById(id)?.date } == yesterday }
        val moved = runBlocking(Dispatchers.IO) { dao.foodById(id) }!!
        assertEquals("Oats", moved.text)
        assertEquals(300.0, moved.kcal, 0.001)
        assertEquals("breakfast", moved.meal)
        assertEquals(80, moved.grams)
        assertTrue(runBlocking(Dispatchers.IO) { dao.foodOnList(today.toString()) }.isEmpty())
        assertEquals(1, runBlocking(Dispatchers.IO) { dao.foodOnList(yesterday) }.size)
    }

    @Test
    fun addingARecipeToThePlanScalesShoppingPerServing() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val recipe = SavedRecipe(
            name = "Pasta", servings = 4, kcal = 550.0, protein = 25.0, carbs = 80.0, fat = 12.0,
            fiber = 6.0, sugar = 8.0, sodium = 400.0,
            text = "Zutaten:\n400 g Pasta\n8 Eier\n4 Zwiebeln\n\nZubereitung:\nKochen und servieren."
        )
        vm.addPlanFromRecipe(recipe, today, "lunch", 1.0)
        waitFor {
            runBlocking(Dispatchers.IO) {
                dao.allPlan().size == 1 && dao.allShopping().size == 3 &&
                    dao.allShopping().any { it.name == "Pasta" && it.amount == "100 g" }
            }
        }
        val firstShop = runBlocking(Dispatchers.IO) { dao.allShopping() }.associate { it.name.lowercase() to it.amount }
        assertEquals("100 g", firstShop["pasta"])
        assertEquals("2", firstShop["eier"])
        assertEquals("1", firstShop["zwiebeln"])
        val plan = runBlocking(Dispatchers.IO) { dao.allPlan() }.single()
        assertEquals(100, plan.servingsX100)
        assertEquals("100 g Pasta\n2 Eier\n1 Zwiebeln", plan.ingredients)

        // A second portion on another meal doubles the shopping amounts; the stored text stays per serving.
        vm.addPlanFromRecipe(recipe, today, "dinner", 1.0)
        waitFor {
            runBlocking(Dispatchers.IO) {
                dao.allShopping().size == 3 &&
                    dao.allShopping().firstOrNull { it.name.equals("Pasta", ignoreCase = true) }?.amount == "200 g" &&
                    dao.allShopping().firstOrNull { it.name.equals("Eier", ignoreCase = true) }?.amount == "4"
            }
        }
        val secondShop = runBlocking(Dispatchers.IO) { dao.allShopping() }.associate { it.name.lowercase() to it.amount }
        assertEquals("200 g", secondShop["pasta"])
        assertEquals("4", secondShop["eier"])
        val plans = runBlocking(Dispatchers.IO) { dao.allPlan() }
        assertEquals(2, plans.size)
        assertTrue(plans.all { it.ingredients == "100 g Pasta\n2 Eier\n1 Zwiebeln" })
    }

    @Test
    fun planWeekNavigationStopsAtTheShoppingWindowEnd() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val max = weekStart(today).plusWeeks(2)
        repeat(5) { vm.shiftPlanWeek(1) }
        assertEquals(max, vm.planWeekStart.value)
        vm.shiftPlanWeek(-1)
        assertEquals(max.minusWeeks(1), vm.planWeekStart.value)
        repeat(5) { vm.shiftPlanWeek(1) }
        assertEquals(max, vm.planWeekStart.value)
    }
}
