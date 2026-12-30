package com.example.healthcoach

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.RestorePreviewState
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.AutoBackup
import com.example.healthcoach.data.Backup
import com.example.healthcoach.data.Body
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.MinAction
import com.example.healthcoach.data.PlanEntry
import com.example.healthcoach.data.Routine
import com.example.healthcoach.data.RoutinePlanner
import com.example.healthcoach.data.RoutineSupersets
import com.example.healthcoach.data.ShoppingItem
import com.example.healthcoach.data.FocusItem
import com.example.healthcoach.data.FocusKind
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.TrainingFlag
import com.example.healthcoach.data.TrainingFlags
import com.example.healthcoach.data.WeeklyFocus
import com.example.healthcoach.data.WeeklyFocusStore
import com.example.healthcoach.data.exercisesFromDescription
import com.example.healthcoach.data.weekStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** ViewModel wiring for shortcuts, offline questions, data checks, focus, minimum day, leftovers, safety and summary. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MainViewModelExtrasTest {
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

    private fun food(name: String, kcal: Int, date: String = today.toString(), meal: String = "lunch") =
        Food(date = date, text = name, kcal = kcal.toDouble(), protein = 10.0, carbs = 20.0, fat = 5.0, meal = meal)

    @Test
    fun savedShortcutLogsExactPortionFromQuickCommand() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.saveFoodShortcut("  My   Shake! ", Food(date = today.toString(), text = "Oats + Milk", kcal = 420.0, protein = 24.0, carbs = 50.0, fat = 12.0, meal = "breakfast", fiber = 7.0, grams = 350))
        waitFor { vm.foodShortcuts.value.size == 1 }
        assertEquals("my shake", vm.foodShortcuts.value.single().phrase)

        assertTrue(vm.runQuickCommand("My shake"))
        waitFor { runBlocking { dao.allFood().isNotEmpty() } }
        val logged = runBlocking { dao.allFood().single() }
        assertEquals("Oats + Milk", logged.text)
        assertEquals(420.0, logged.kcal, 0.001)
        assertEquals("breakfast", logged.meal)
        assertEquals(350, logged.grams)
        assertEquals(today.toString(), logged.date)
        assertFalse(logged.planned)
    }

    @Test
    fun offlineDataQuestionAnswersInChatWithoutAiKey() {
        runBlocking { dao.addFood(food("Pizza", 700, date = today.minusDays(2).toString(), meal = "dinner")) }
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        assertTrue(vm.runQuickCommand("When did I last eat pizza?"))
        waitFor { runBlocking { dao.allChats().size >= 2 } }
        val chat = runBlocking { dao.allChats() }
        assertTrue(chat.any { it.role == "user" && it.content.contains("pizza", ignoreCase = true) })
        val reply = chat.first { it.role == "assistant" }.content
        assertTrue(reply.contains("Pizza"))
        assertTrue(reply.contains(today.minusDays(2).toString()))
    }

    @Test
    fun dataCheckFindsWeightJumpAndDeletingRowClearsIt() {
        val now = System.currentTimeMillis()
        runBlocking {
            dao.upsertBody(
                listOf(
                    Body(now - 86_400_000L, 80.0, null, null),
                    Body(now, 84.2, null, null)
                )
            )
        }
        val vm = MainViewModel(app)
        waitFor { vm.dataIssues.value.any { it.kind == "weight_jump" } }
        val issue = vm.dataIssues.value.first { it.kind == "weight_jump" }
        assertEquals(now, issue.rowId)
        vm.resolveDataIssue(issue)
        waitFor { runBlocking { dao.allBody().size == 1 } && vm.dataIssues.value.none { it.kind == "weight_jump" } }
        assertEquals(80.0, runBlocking { dao.allBody().single().weightKg }!!, 0.001)
    }

    @Test
    fun minimumDaySelectionIsStored() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.saveMinimumDay(setOf(MinAction.MEAL, MinAction.SLEEP_6))
        waitFor { vm.minimumDay.value == setOf(MinAction.MEAL, MinAction.SLEEP_6) }
        assertEquals(setOf(MinAction.MEAL, MinAction.SLEEP_6), vm.minimumDay.value)
        vm.saveMinimumDay(emptySet())
        waitFor { vm.minimumDay.value.isEmpty() }
        assertTrue(com.example.healthcoach.data.MinimumDayStore.load(Tokens(ctx)).isEmpty())
    }

    @Test
    fun weeklyReportFallsBackToFixedFactsAndCreatesFocus() {
        // No API key: the AI call fails, fixed local numbers and the weekly focus are still stored.
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.generateReport(monthly = false)
        waitFor { runBlocking { dao.allReports().any { it.kind == "weekly" } } }
        val report = runBlocking { dao.allReports().single { it.kind == "weekly" } }
        assertTrue(report.text.isNotBlank())
        assertTrue(report.text.contains("\u2022") || report.text.contains("kcal"))
        assertNotNull(vm.weeklyFocus.value)
        assertEquals(com.example.healthcoach.data.weekStart(today).toString(), vm.weeklyFocus.value?.weekStart)
        assertTrue(vm.weeklyFocus.value!!.items.isNotEmpty())
    }

    @Test
    fun batchCookLogsOnePortionPlansLeftoversAndSubtractsShopping() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val p = PlanEntry(
            date = today.toString(), meal = "lunch", name = "Chili", kcal = 500.0, protein = 30.0, carbs = 50.0,
            fat = 15.0, fiber = 8.0, grams = 400, ingredients = "200 g Rice\n1 can Beans"
        )
        val planId = runBlocking { dao.addPlan(p) }
        runBlocking {
            dao.addShopping(ShoppingItem(name = "Rice", amount = "500 g", fromPlan = true))
            dao.addShopping(ShoppingItem(name = "Beans", amount = "1 can", fromPlan = true))
        }
        vm.batchCook(p.copy(id = planId), 3)
        waitFor {
            runBlocking {
                dao.allFood().size == 1 && dao.allPlan().size == 2 && dao.allShopping().any { it.done }
            }
        }
        val logged = runBlocking { dao.allFood().single() }
        assertEquals("Chili", logged.text)
        assertEquals(today.toString(), logged.date)
        assertFalse(logged.planned)
        val leftovers = runBlocking { dao.allPlan() }
        assertEquals(2, leftovers.size)
        assertEquals(setOf(today.plusDays(1).toString(), today.plusDays(2).toString()), leftovers.map { it.date }.toSet())
        assertTrue(leftovers.all { it.name.contains("Leftovers") })
        assertTrue(leftovers.all { it.ingredients.isEmpty() })
        val rice = runBlocking { dao.allShopping().first { it.name == "Rice" } }
        assertEquals("300 g", rice.amount)
        assertFalse(rice.done)
        val beans = runBlocking { dao.allShopping().first { it.name == "Beans" } }
        assertTrue(beans.done)
    }

    @Test
    fun trainingFlagAddRemoveAndLighterRoutineCopy() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.addTrainingFlag("Bench Press", "pain", "left shoulder")
        waitFor { vm.trainingFlags.value.size == 1 }
        val flag = vm.trainingFlags.value.single()
        assertEquals("Bench Press", flag.exercise)
        assertEquals(today.toString(), flag.date)
        assertEquals("left shoulder", flag.note)
        vm.removeTrainingFlag(flag.id)
        waitFor { vm.trainingFlags.value.isEmpty() }

        val items = "Bench Press: 80x8, 80x8\nSquat: 100x5"
        val routine = Routine(name = "Push", createdTs = 1L, items = items)
        val routineId = runBlocking { dao.addRoutine(routine) }
        vm.makeLighterRoutine(routine)
        waitFor { runBlocking { dao.allRoutines().size == 2 } }
        val lighter = runBlocking { dao.allRoutines().first { it.id != routineId } }
        assertTrue(lighter.name.contains("light"))
        val parsed = exercisesFromDescription(lighter.items)
        assertEquals(2, parsed.size)
        assertEquals(56.0, parsed[0].sets.first().weight, 0.001)
        assertEquals(70.0, parsed[1].sets.first().weight, 0.001)
    }

    @Test
    fun restorePreviewShowsCountsAndRestoreWritesSafetySnapshot() {
        runBlocking { dao.addFood(food("Oats", 300, meal = "breakfast")) }
        val file = File(ctx.cacheDir, "extras-preview.json").apply { delete() }
        runBlocking { Backup.exportJson(ctx, Uri.fromFile(file)) }
        runBlocking { dao.addFood(food("Banana", 100, meal = "snack")) }
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }

        vm.previewRestore(Uri.fromFile(file))
        waitFor { vm.restorePreview.value is RestorePreviewState.Ready }
        val preview = (vm.restorePreview.value as RestorePreviewState.Ready).preview
        assertEquals(1, preview.food)
        assertFalse(preview.isEncrypted)

        vm.restoreBackup(Uri.fromFile(file), replace = false)
        waitFor { vm.dataEpoch.value >= 1 && runBlocking { dao.allFood().size == 2 } }
        val safety = vm.safetySnapshots()
        assertEquals(1, safety.size)
        val snapPreview = runBlocking { Backup.preview(ctx, Uri.fromFile(safety.first())) }
        assertTrue(snapPreview.isArchive)
        assertEquals(2, snapPreview.food)
        assertTrue(runBlocking { dao.allFood().any { it.text == "Oats" } })
        assertTrue(runBlocking { dao.allFood().any { it.text == "Banana" } })
    }

    @Test
    fun clinicianSummaryUsesLocalDataAndPainFlags() = runBlocking {
        Tokens(ctx).put("profile", "Max Mustermann")
        dao.addFood(food("Oats", 300, meal = "breakfast"))
        dao.upsertBody(listOf(Body(System.currentTimeMillis(), 80.0, null, null)))
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.addTrainingFlag("Bench Press", "pain", "left shoulder")
        waitFor { vm.trainingFlags.value.size == 1 }
        // Pain notes outside the selected period must not appear in the summary.
        runBlocking {
            TrainingFlags.save(
                Tokens(ctx),
                TrainingFlags.load(Tokens(ctx)) + TrainingFlag("old", today.minusDays(60).toString(), "Old Shoulder", "pain")
            )
        }
        val text = vm.buildClinicianSummary(30)
        assertTrue(text.contains("Max Mustermann"))
        assertTrue(text.contains("Bench Press"))
        assertTrue(text.contains("Oats") || text.contains("kcal"))
        assertFalse(text.contains("Old Shoulder"))
        assertTrue(text.isNotBlank())
    }

    @Test
    fun encryptedPreviewRestoreKeepsTypedPasswordThroughConfirm() {
        runBlocking { dao.addFood(food("Oats", 300, meal = "breakfast")) }
        val file = File(ctx.cacheDir, "extras-encrypted.json").apply { delete() }
        Tokens(ctx).put("backup_pw", "old-pw")
        runBlocking { Backup.exportAny(ctx, Uri.fromFile(file)) }
        Tokens(ctx).put("backup_pw", "new-pw")
        runBlocking { dao.allFood().forEach { dao.deleteFood(it.id) } }
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }

        vm.previewRestore(Uri.fromFile(file))
        waitFor { vm.restorePreview.value is RestorePreviewState.NeedsPassword }
        // A wrong stored password must not look like a wrong typed password before the first try.
        assertFalse((vm.restorePreview.value as RestorePreviewState.NeedsPassword).wrong)
        vm.submitRestorePassword("old-pw")
        waitFor { vm.restorePreview.value is RestorePreviewState.Ready }
        assertTrue((vm.restorePreview.value as RestorePreviewState.Ready).preview.isEncrypted)

        vm.restoreBackup(Uri.fromFile(file), replace = true)
        waitFor { vm.dataEpoch.value >= 1 && runBlocking { dao.allFood().any { it.text == "Oats" } } }
        assertEquals("new-pw", Tokens(ctx).str("backup_pw"))
    }

    @Test
    fun weeklyFocusRollsOverOnStartup() {
        val lastWeek = weekStart(today).minusWeeks(1).toString()
        WeeklyFocusStore.saveCurrent(Tokens(ctx), WeeklyFocus(lastWeek, listOf(FocusItem(FocusKind.WORKOUTS, 2))))
        val vm = MainViewModel(app)
        waitFor { vm.weeklyFocus.value == null && vm.previousFocus.value?.weekStart == lastWeek }
        assertEquals(2, vm.previousFocus.value!!.items.single().target)
    }

    @Test
    fun routineSupersetsFollowSaveUpdateDuplicateDeleteRestore() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val t = Tokens(ctx)
        val items = "Bench Press: 80x8\nDumbbell Row: 30x10\nCurl: 12x10"
        val epoch0 = vm.dataEpoch.value
        vm.saveRoutine("Push", items, listOf(listOf("Bench Press", "Dumbbell Row")))
        waitFor { runBlocking { dao.allRoutines().isNotEmpty() } && vm.dataEpoch.value > epoch0 }
        val r = runBlocking { dao.allRoutines().first() }
        assertEquals(listOf(listOf("Bench Press", "Dumbbell Row")), RoutineSupersets.forRoutine(t, r.id))

        // Update replaces the links.
        vm.updateRoutine(r, "Push", items, listOf(listOf("Dumbbell Row", "Curl")))
        waitFor { RoutineSupersets.forRoutine(t, r.id) == listOf(listOf("Dumbbell Row", "Curl")) }
        // Removing an exercise from the routine drops its superset link.
        vm.updateRoutine(r, "Push 2", "Bench Press: 80x8\nCurl: 12x10", listOf(listOf("Dumbbell Row", "Curl")))
        waitFor {
            runBlocking { dao.allRoutines().first().name == "Push 2" } && RoutineSupersets.forRoutine(t, r.id).isEmpty()
        }

        vm.updateRoutine(r, "Push", items, listOf(listOf("Bench Press", "Dumbbell Row")))
        waitFor { RoutineSupersets.forRoutine(t, r.id).size == 1 }
        val epochBeforeDup = vm.dataEpoch.value
        vm.duplicateRoutine(r)
        waitFor { runBlocking { dao.allRoutines().size == 2 } && vm.dataEpoch.value > epochBeforeDup }
        val copy = runBlocking { dao.allRoutines().first { it.id != r.id } }
        assertEquals(listOf(listOf("Bench Press", "Dumbbell Row")), RoutineSupersets.forRoutine(t, copy.id))

        // Delete clears the stored links; restore with undo data brings them back.
        val epochBeforeDelete = vm.dataEpoch.value
        vm.deleteRoutine(copy)
        waitFor { runBlocking { dao.allRoutines().size == 1 } && vm.dataEpoch.value > epochBeforeDelete }
        assertTrue(RoutineSupersets.forRoutine(t, copy.id).isEmpty())
        val epochBeforeRestore = vm.dataEpoch.value
        vm.restoreRoutine(copy, listOf(r.id, copy.id), mapOf(copy.id to setOf(1)), listOf(listOf("Dumbbell Row", "Curl")))
        waitFor { runBlocking { dao.allRoutines().size == 2 } && vm.dataEpoch.value > epochBeforeRestore }
        assertEquals(listOf(r.id, copy.id), RoutinePlanner.order(t))
        assertEquals(setOf(1), RoutinePlanner.schedule(t)[copy.id])
        assertEquals(listOf(listOf("Dumbbell Row", "Curl")), RoutineSupersets.forRoutine(t, copy.id))
    }

    @Test
    fun weeklyReportDoesNotOverwriteExistingFocus() {
        val thisWeek = weekStart(today).toString()
        val userFocus = WeeklyFocus(thisWeek, listOf(FocusItem(FocusKind.STEPS_DAYS, 6)))
        WeeklyFocusStore.saveCurrent(Tokens(ctx), userFocus)
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.generateReport(monthly = false)
        waitFor { runBlocking { dao.allReports().any { it.kind == "weekly" } } }
        val report = runBlocking { dao.allReports().first { it.kind == "weekly" } }
        assertTrue(report.text.contains("Step goal on 6 days"))
        assertEquals(userFocus, vm.weeklyFocus.value)
    }
}
