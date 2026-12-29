package com.example.healthcoach

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.ActionLog
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.AutoBackup
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.PendingAiAction
import com.example.healthcoach.data.PendingAiActionStore
import com.example.healthcoach.data.Repo
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.weekStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import java.time.DayOfWeek
import java.time.LocalDate

/** ViewModel wiring: day rollover, water undo on a past day, pending AI action gate and local auto-backup restore. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MainViewModelWiringTest {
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
        AutoBackup.folder(ctx).listFiles()?.forEach { it.delete() }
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
    fun refreshTodayRollsTodayKeyAndMakesOnlyTheOldTodayFollow() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        assertEquals(today.toString(), vm.todayKey.value)
        assertEquals(today, vm.selectedDate.value)

        // The Nutrition tab showed today: it follows the new day.
        val next = today.plusDays(1)
        vm.refreshToday(next)
        assertEquals(next.toString(), vm.todayKey.value)
        assertEquals(next, vm.selectedDate.value)

        // A past day chosen by the user stays selected when midnight passes.
        val past = today.minusDays(2)
        vm.selectDate(past)
        vm.refreshToday(today.plusDays(2))
        assertEquals(today.plusDays(2).toString(), vm.todayKey.value)
        assertEquals(past, vm.selectedDate.value)
    }

    @Test
    fun midnightRolloverClearsYesterdaysBriefing() {
        Tokens(ctx).put("briefing_date", today.toString())
        Tokens(ctx).put("briefing_text", "Briefing from today")
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        assertEquals("Briefing from today", vm.briefing.value)
        vm.refreshToday(today.plusDays(1))
        assertNull(vm.briefing.value)
    }

    @Test
    fun midnightRolloverRollsPlanWeekButKeepsOtherSelectedWeeks() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        var monday = today.plusDays(1)
        while (monday.dayOfWeek != DayOfWeek.MONDAY) monday = monday.plusDays(1)
        val sunday = monday.minusDays(1)
        vm.refreshToday(sunday)
        assertEquals(weekStart(sunday), vm.planWeekStart.value)
        vm.refreshToday(monday)
        assertEquals(weekStart(monday), vm.planWeekStart.value)
        // A week the user picked elsewhere stays selected across midnight.
        vm.shiftPlanWeek(1)
        val picked = vm.planWeekStart.value
        vm.refreshToday(monday.plusDays(1))
        assertEquals(picked, vm.planWeekStart.value)
    }

    @Test
    fun waterUndoOnAPastDayRemovesTheNewestEntry() = runBlocking {
        val yesterday = today.minusDays(1).toString()
        Repo.addWater(ctx, 250, yesterday)
        Repo.addWater(ctx, 500, yesterday)
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.selectDate(today.minusDays(1))
        vm.undoWater()
        waitFor { runBlocking { dao.waterTotalNow(yesterday) == 250 } }
        assertEquals(listOf(250), dao.waterSince(yesterday).map { it.amountMl })
    }

    @Test
    fun pendingAiActionsLoadOnStartAndOnlyApplyAfterConfirm() {
        val foodId = runBlocking {
            dao.addFood(Food(date = today.toString(), text = "Banana", kcal = 100.0, protein = 1.0, carbs = 23.0, fat = 0.0, meal = "snack"))
        }
        val tag = "<delete_food>{\"id\":$foodId}</delete_food>"
        PendingAiActionStore.save(Tokens(ctx), listOf(PendingAiAction(tag, "Delete food: Banana")))
        val vm = MainViewModel(app)
        waitFor { vm.pendingActions.value?.size == 1 }
        assertNotNull(runBlocking { dao.foodById(foodId) })

        // Dismiss keeps the data and clears the durable queue.
        vm.dismissPendingActions()
        assertNull(vm.pendingActions.value)
        assertTrue(PendingAiActionStore.load(Tokens(ctx)).isEmpty())
        assertNotNull(runBlocking { dao.foodById(foodId) })

        // A queue is loaded again on resume; confirm deletes the row only now.
        PendingAiActionStore.save(Tokens(ctx), listOf(PendingAiAction(tag, "Delete food: Banana")))
        vm.onResumed()
        waitFor { vm.pendingActions.value?.size == 1 }
        vm.confirmPendingActions()
        waitFor {
            runBlocking { dao.foodById(foodId) } == null &&
                ActionLog.list(Tokens(ctx)).any { it.kind == "food_deleted" }
        }
        assertNull(vm.pendingActions.value)
        assertTrue(PendingAiActionStore.load(Tokens(ctx)).isEmpty())
    }

    @Test
    fun localAutoBackupRestoresThroughViewModelWithoutPassword() {
        runBlocking {
            dao.addFood(Food(date = "2026-12-20", text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast"))
            AutoBackup.run(ctx)
            withContext(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        }
        val file = AutoBackup.latest(ctx)
        assertNotNull(file)
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.restoreBackup(Uri.fromFile(file), replace = false)
        waitFor { runBlocking { dao.allFood().size } == 1 }
        assertEquals("Oats", runBlocking { dao.allFood().single().text })
    }
}
