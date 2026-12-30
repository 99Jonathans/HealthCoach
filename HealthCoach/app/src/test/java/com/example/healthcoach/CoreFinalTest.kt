package com.example.healthcoach

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.PlanEntry
import com.example.healthcoach.data.Repo
import com.example.healthcoach.data.Report
import com.example.healthcoach.data.ShoppingItem
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.Workout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Final core round: id-based water undo, 20 kg weight goal range, batch-cook macros and scaled ingredients. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CoreFinalTest {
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
    fun undoWaterByIdRemovesOnlyThatRow() = runBlocking {
        val id1 = Repo.addWater(ctx, 250)
        val id2 = Repo.addWater(ctx, 500)
        assertEquals(750, dao.allWater().sumOf { it.amountMl })
        assertTrue(Repo.undoWaterById(ctx, id1))
        val left = dao.allWater()
        assertEquals(1, left.size)
        assertEquals(id2, left.single().id)
        assertEquals(500, left.single().amountMl)
        // Undoing an already removed row is a harmless no-op.
        assertFalse(Repo.undoWaterById(ctx, id1))
    }

    @Test
    fun weightGoalAllowsTwentyToFourHundredKg() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.saveWeightGoal(25.0)
        assertEquals(250L, Tokens(ctx).long("weight_goal"))
        assertEquals(25.0, vm.weightGoal.value!!, 0.001)
        assertEquals(25.0, vm.readWeightGoal()!!, 0.001)

        vm.saveWeightGoal(19.9)
        assertNull(vm.weightGoal.value)
        assertEquals(0L, Tokens(ctx).long("weight_goal"))
        assertNull(vm.readWeightGoal())

        vm.saveWeightGoal(400.0)
        assertEquals(400.0, vm.readWeightGoal()!!, 0.001)
    }

    @Test
    fun batchCookKeepsSugarAndSodiumAndScalesUsedIngredients() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val p = PlanEntry(
            date = today.toString(), meal = "lunch", name = "Pasta", servingsX100 = 200,
            kcal = 1000.0, protein = 60.0, carbs = 100.0, fat = 30.0, fiber = 8.0, grams = 800,
            ingredients = "100 g Pasta\n1 Eier", sugar = 20.0, sodium = 600.0
        )
        val planId = runBlocking { dao.addPlan(p) }
        runBlocking {
            dao.addShopping(ShoppingItem(name = "Pasta", amount = "200 g", fromPlan = true))
            dao.addShopping(ShoppingItem(name = "Eier", amount = "2", fromPlan = true))
        }
        vm.batchCook(p.copy(id = planId), 2)
        waitFor {
            runBlocking {
                dao.allFood().size == 1 && dao.allPlan().none { it.id == planId } &&
                    dao.allShopping().all { it.done }
            }
        }
        val eaten = runBlocking { dao.allFood().single() }
        // One of two portions eaten: half of the entry, including sugar and sodium.
        assertEquals(10.0, eaten.sugar, 0.001)
        assertEquals(300.0, eaten.sodium, 0.001)
        assertEquals(500.0, eaten.kcal, 0.001)
        val shop = runBlocking { dao.allShopping() }
        assertTrue(shop.first { it.name == "Pasta" }.done)
        assertTrue(shop.first { it.name == "Eier" }.done)
        // One leftover portion stays planned.
        val leftovers = runBlocking { dao.allPlan() }
        assertEquals(1, leftovers.size)
        assertEquals(today.plusDays(1).toString(), leftovers.single().date)
    }

    @Test
    fun clinicianReportReplacesYesterdaysDuplicateAndKeepsOlderOnes() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val zone = java.time.ZoneId.systemDefault()
        fun noon(daysAgo: Long) = today.minusDays(daysAgo).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        runBlocking {
            dao.addReport(Report(weekStart = today.minusDays(6).toString(), createdTs = noon(1), text = "yesterday", kind = "clinician"))
            dao.addReport(Report(weekStart = today.minusDays(9).toString(), createdTs = noon(2), text = "older", kind = "clinician"))
            dao.addReport(Report(weekStart = today.toString(), createdTs = noon(0), text = "weekly", kind = "weekly"))
        }
        vm.saveClinicianReport("fresh", 30)
        waitFor { runBlocking(Dispatchers.IO) { dao.allReports().any { it.text == "fresh" } } }
        val reports = runBlocking(Dispatchers.IO) { dao.allReports() }
        assertTrue(reports.none { it.text == "yesterday" })
        assertTrue(reports.any { it.text == "older" })
        assertTrue(reports.any { it.text == "weekly" })
        assertTrue(reports.any { it.text == "fresh" && it.kind == "clinician" })
    }

    @Test
    fun localQuestionAboutLastWorkoutIsAnsweredInTheChat() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        runBlocking {
            dao.upsertWorkouts(listOf(Workout(
                id = 501, date = today.toString(), startTs = System.currentTimeMillis(), name = "Push day",
                type = "Strength", durationMin = 45, distanceKm = 0.0, kcal = 300.0, avgHr = 0.0,
                description = "", source = "manual"
            )))
        }
        assertTrue(vm.runQuickCommand("What was my last workout?"))
        waitFor {
            runBlocking(Dispatchers.IO) {
                dao.recentChat(vm.activeThread.value, 6).any { it.role == "assistant" && it.content.contains("Push day") }
            }
        }
        val chat = runBlocking(Dispatchers.IO) { dao.recentChat(vm.activeThread.value, 6) }
        assertTrue(chat.any { it.role == "user" && it.content.contains("last workout") })
    }
}
