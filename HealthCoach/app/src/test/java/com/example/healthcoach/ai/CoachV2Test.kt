package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.R
import com.example.healthcoach.data.ActionLog
import com.example.healthcoach.data.ActionUndo
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.CustomFood
import com.example.healthcoach.data.Fast
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.MealTemplate
import com.example.healthcoach.data.PendingAiAction
import com.example.healthcoach.data.PendingAiActionStore
import com.example.healthcoach.data.PlanEntry
import com.example.healthcoach.data.Repo
import com.example.healthcoach.data.Routine
import com.example.healthcoach.data.ShoppingItem
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.Workout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CoachV2Test {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private lateinit var coach: Coach
    private lateinit var tokens: Tokens
    private val today = LocalDate.now()

    @After
    fun tearDown() {
        ActionLog.resetHooks()
    }

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
        tokens = Tokens(ctx)
        coach = Coach(ctx)
    }

    @Test
    fun chatModeNeverExecutesActions() = runBlocking {
        val raw = "Here is a tip.\n<water>{\"ml\":250}</water>\n<set_goals>{\"water\":4000}</set_goals>"
        val out = coach.applyActions(raw, "drank water", null, allowActions = false)
        assertEquals("Here is a tip.", out.trim())
        assertEquals(0, dao.allWater().size)
        assertEquals(0L, tokens.long("water_goal"))
        // Unfinished trailing tag in chat mode is stripped too.
        assertEquals("Hi", coach.applyActions("Hi <water>{\"ml\":1", "x", null, allowActions = false).trim())
    }

    @Test
    fun setGoalsValidatesAndUndoRestoresOldValues() = runBlocking {
        val out = coach.applyActions(
            "<set_goals>{\"water\":3500,\"steps\":12000,\"sleep\":450,\"workouts\":5,\"weight\":78.5,\"fast\":840}</set_goals>",
            "set my goals", null
        )
        assertFalse(out.contains("<set_goals>"))
        assertEquals(3500L, tokens.long("water_goal")); assertEquals(12000L, tokens.long("step_goal"))
        assertEquals(450L, tokens.long("sleep_goal")); assertEquals(5L, tokens.long("workout_goal"))
        assertEquals(785L, tokens.long("weight_goal")); assertEquals(840L, tokens.long("fast_goal"))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        listOf("water_goal", "step_goal", "sleep_goal", "workout_goal", "weight_goal", "fast_goal")
            .forEach { assertEquals(0L, tokens.long(it)) }
        // The undone record is removed from the undo stack.
        assertEquals(0, ActionLog.list(tokens).size)
    }

    @Test
    fun goalValuesAreClamped() = runBlocking {
        coach.applyActions("<set_goals>{\"water\":999999,\"sleep\":10}</set_goals>", "x", null)
        assertEquals(10000L, tokens.long("water_goal"))
        assertEquals(300L, tokens.long("sleep_goal"))
    }

    @Test
    fun favoriteAddDeleteAndUndo() = runBlocking {
        val out = coach.applyActions("<favorite>{\"name\":\"Protein shake\",\"kcal\":250,\"protein\":30,\"carbs\":20,\"fat\":5,\"fiber\":2}</favorite>", "save favorite", null)
        assertFalse(out.contains("<favorite>"))
        val fav = dao.allCustom().single()
        assertEquals("Protein shake", fav.name); assertEquals(250.0, fav.kcal, 0.001); assertEquals(30.0, fav.protein, 0.001)
        // Duplicate name is not saved twice.
        coach.applyActions("<favorite>{\"name\":\"protein shake\",\"kcal\":1}</favorite>", "x", null)
        assertEquals(1, dao.allCustom().size)
        ActionUndo.undoLast(ctx, tokens)
        assertTrue(dao.allCustom().isEmpty())
        // Delete by name -> undo restores it.
        coach.applyActions("<favorite>{\"name\":\"Toast\",\"kcal\":80,\"protein\":3,\"carbs\":14,\"fat\":1}</favorite>", "x", null)
        coach.applyActions("<favorite>{\"delete\":true,\"name\":\"Toast\"}</favorite>", "x", null, confirmSensitive = true)
        assertTrue(dao.allCustom().isEmpty())
        ActionUndo.undoLast(ctx, tokens)
        assertEquals("Toast", dao.allCustom().single().name)
    }

    @Test
    fun templateRoutinePlanShoppingMeasurementUndo() = runBlocking {
        coach.applyActions(
            "<template>{\"name\":\"Usual breakfast\",\"meal\":\"breakfast\",\"items\":[{\"desc\":\"Oats\",\"kcal\":300,\"protein\":10,\"carbs\":50,\"fat\":5},{\"desc\":\"Milk\",\"kcal\":120,\"protein\":6,\"carbs\":5,\"fat\":6}]}</template>",
            "x", null
        )
        val tpl = dao.allTemplates().single()
        assertEquals("Usual breakfast", tpl.name); assertEquals("breakfast", tpl.meal)
        assertTrue(tpl.items.contains("Oats|300|10|50|5"))
        assertTrue(tpl.items.contains("Milk|120|6|5|6"))
        ActionUndo.undoLast(ctx, tokens)
        assertTrue(dao.allTemplates().isEmpty())

        coach.applyActions("<routine>{\"name\":\"Push day\",\"items\":\"Bench Press: 80x8, 80x8\\nIncline DB Press: 30x10\"}</routine>", "x", null)
        assertEquals("Push day", dao.allRoutines().single().name)
        assertTrue(dao.allRoutines().single().items.contains("Incline DB Press"))
        ActionUndo.undoLast(ctx, tokens)
        assertTrue(dao.allRoutines().isEmpty())

        val tomorrow = today.plusDays(1).toString()
        coach.applyActions("<meal_plan>{\"date\":\"$tomorrow\",\"meal\":\"lunch\",\"name\":\"Chicken bowl\",\"servings\":1.5,\"kcal\":550,\"protein\":45,\"carbs\":50,\"fat\":18,\"fiber\":6}</meal_plan>", "x", null)
        val p = dao.allPlan().single()
        assertEquals(tomorrow, p.date); assertEquals("lunch", p.meal); assertEquals("Chicken bowl", p.name)
        assertEquals(150, p.servingsX100); assertEquals(550.0, p.kcal, 0.001)
        ActionUndo.undoLast(ctx, tokens)
        assertTrue(dao.allPlan().isEmpty())

        coach.applyActions("<shopping>{\"items\":[\"Oats\",\"Milk 2 l\"]}</shopping>", "x", null)
        assertEquals(setOf("Oats", "Milk 2 l"), dao.allShopping().map { it.name }.toSet())
        val first = dao.allShopping().first()
        coach.applyActions("<shopping>{\"done\":true,\"id\":${first.id}}</shopping>", "x", null)
        assertTrue(dao.allShopping().first { it.id == first.id }.done)
        ActionUndo.undoLast(ctx, tokens)
        assertFalse(dao.allShopping().first { it.id == first.id }.done)
        coach.applyActions("<shopping>{\"done\":true,\"id\":${first.id}}</shopping>", "x", null)
        coach.applyActions("<shopping>{\"clear_done\":true}</shopping>", "x", null, confirmSensitive = true)
        assertTrue(dao.allShopping().none { it.done })
        ActionUndo.undoLast(ctx, tokens)
        assertTrue(dao.allShopping().any { it.done })
        // Duplicate open items are not added twice.
        val before = dao.allShopping().size
        // "Milk 2 l" is already open (skipped); "Eggs" is new (added).
        coach.applyActions("<shopping>{\"items\":[\"Milk 2 l\",\"Eggs\"]}</shopping>", "x", null)
        assertEquals(before + 1, dao.allShopping().size)

        coach.applyActions("<measurement>{\"waist\":82.5,\"hip\":95,\"arm\":34}</measurement>", "x", null)
        val m = dao.allMeasurements().single()
        assertEquals(82.5, m.waistCm, 0.001); assertEquals(95.0, m.hipCm, 0.001); assertEquals(34.0, m.armCm, 0.001)
        ActionUndo.undoLast(ctx, tokens)
        assertTrue(dao.allMeasurements().isEmpty())
    }

    @Test
    fun fastingStartEndAndUndo() = runBlocking {
        tokens.put("fast_goal", 900L)
        coach.applyActions("<fasting>{\"action\":\"start\"}</fasting>", "start fast", null)
        val active = dao.activeFastNow()
        assertNotNull(active); assertEquals(900, active!!.goalMin)
        coach.applyActions("<fasting>{\"action\":\"start\"}</fasting>", "start fast", null)
        assertEquals(1, dao.allFasts().size)
        ActionUndo.undoLast(ctx, tokens) // undo second start was a no-op? last record is the first start, because duplicate start logs nothing
        assertTrue(dao.allFasts().isEmpty())

        coach.applyActions("<fasting>{\"action\":\"start\",\"goalMin\":960}</fasting>", "x", null)
        coach.applyActions("<fasting>{\"action\":\"end\"}</fasting>", "x", null, confirmSensitive = true)
        assertNull(dao.activeFastNow())
        assertNotNull(dao.allFasts().single().endTs)
        ActionUndo.undoLast(ctx, tokens)
        assertNotNull(dao.activeFastNow())
    }

    @Test
    fun remindersUpdateTokensAndUndo() = runBlocking {
        tokens.put("rem_meals", 0L)
        coach.applyActions("<reminder>{\"meals\":true,\"water\":true,\"evening\":\"18:30\"}</reminder>", "x", null)
        assertEquals(1L, tokens.long("rem_meals")); assertEquals(1L, tokens.long("rem_water")); assertEquals(1110L, tokens.long("rem_et"))
        ActionUndo.undoLast(ctx, tokens)
        assertEquals(0L, tokens.long("rem_meals")); assertEquals(0L, tokens.long("rem_et"))
    }

    @Test
    fun multiStepPlanRunsAllTagsInOneReply() = runBlocking {
        val tomorrow = today.plusDays(1).toString()
        val raw = "Plan ready.\n" +
            "<meal_plan>{\"date\":\"$tomorrow\",\"meal\":\"breakfast\",\"name\":\"Oats\",\"kcal\":300,\"protein\":10,\"carbs\":50,\"fat\":5}</meal_plan>\n" +
            "<water>{\"ml\":500}</water>\n" +
            "<workout>{\"name\":\"Upper Body\",\"durationMin\":40}</workout>\n" +
            "<set_targets>{\"protein\":160}</set_targets>"
        val out = coach.applyActions(raw, "plan my day", null)
        assertFalse(out.contains("<"))
        assertEquals(1, dao.allPlan().size)
        assertEquals(500, dao.waterTotalNow(today.toString()))
        assertEquals("Upper Body", dao.allWorkoutsList().single().name)
        assertEquals(160L, tokens.long("t_protein"))
        assertEquals(3, ActionLog.list(tokens).count { it.kind in setOf("plan_added", "water_added", "workout_added") })
    }

    @Test
    fun promptIncludesMemoryGoalsPlanShoppingAndFasting() = runBlocking {
        tokens.put("coach_facts", "Vegetarian, no nuts, Push/Pull/Legs")
        tokens.put("water_goal", 3200L)
        tokens.put("weight_goal", 760L)
        dao.addPlan(PlanEntry(date = today.toString(), meal = "lunch", name = "Tofu bowl", kcal = 550.0, protein = 40.0, carbs = 50.0, fat = 18.0))
        dao.addShopping(ShoppingItem(name = "Lentils", amount = "500 g", createdTs = 1))
        dao.addFast(Fast(startTs = System.currentTimeMillis() - 3 * 3600_000L, goalMin = 960))
        val p = coach.buildSystemPrompt("nutrition", null, actions = true)
        assertTrue(p.contains("KNOWN ABOUT THE USER"))
        assertTrue(p.contains("Vegetarian, no nuts, Push/Pull/Legs"))
        assertTrue(p.contains("GOALS: water 3200 ml"))
        assertTrue(p.contains("weight goal 76.0 kg"))
        assertTrue(p.contains("MEAL PLAN"))
        assertTrue(p.contains("Tofu bowl"))
        assertTrue(p.contains("SHOPPING LIST"))
        assertTrue(p.contains("Lentils (500 g)"))
        assertTrue(p.contains("FASTING: running since"))
        assertTrue(p.contains("<set_goals>") && p.contains("<shopping>") && p.contains("<fasting>") && p.contains("<meal_plan>"))
        assertTrue(p.contains("MULTI-STEP PLANS"))
    }

    @Test
    fun actionLogKeepsOnlyLastThirtyAndClearWorks() = runBlocking {
        for (i in 0 until 35) coach.applyActions("<water>{\"ml\":${100 + i}}</water>", "x", null)
        assertEquals(ActionLog.MAX, ActionLog.list(tokens).size)
        ActionLog.clear(tokens)
        assertTrue(ActionLog.list(tokens).isEmpty())
        assertNull(ActionUndo.undoLast(ctx, tokens))
    }

    @Test
    fun futureDatesAreRejectedForMeasurementsAndMealPlan() = runBlocking {
        val tomorrow = today.plusDays(1).toString()
        val yesterday = today.minusDays(1).toString()
        val tooFar = today.plusDays(31).toString()
        val limit = today.plusDays(30).toString()
        // Measurement in the future: rejected with a note instead of silently moving to today.
        val mOut = coach.applyActions("<measurement>{\"date\":\"$tomorrow\",\"waist\":82}</measurement>", "x", null)
        assertTrue(dao.allMeasurements().isEmpty())
        assertTrue(mOut.contains(ctx.getString(R.string.data_coach_future_date_not_saved)))
        // A past measurement still works.
        coach.applyActions("<measurement>{\"date\":\"$yesterday\",\"waist\":81}</measurement>", "x", null)
        assertEquals(yesterday, dao.allMeasurements().single().date)
        // Meal plan 31 days ahead: rejected instead of silently landing on today.
        val pOut = coach.applyActions("<meal_plan>{\"date\":\"$tooFar\",\"meal\":\"lunch\",\"name\":\"Pizza\",\"kcal\":600}</meal_plan>", "x", null)
        assertTrue(dao.allPlan().isEmpty())
        assertTrue(pOut.contains(ctx.getString(R.string.data_coach_date_too_far, tooFar)))
        // Exactly 30 days ahead is allowed.
        coach.applyActions("<meal_plan>{\"date\":\"$limit\",\"meal\":\"lunch\",\"name\":\"Pasta\",\"kcal\":600}</meal_plan>", "x", null)
        assertEquals(limit, dao.allPlan().single().date)
        // Without a date the plan goes to today.
        coach.applyActions("<meal_plan>{\"meal\":\"dinner\",\"name\":\"Soup\",\"kcal\":300}</meal_plan>", "x", null)
        assertTrue(dao.allPlan().any { it.date == today.toString() && it.name == "Soup" })
        // Rejected entries do not create undo records (measurement past + two plans).
        assertEquals(3, ActionLog.list(tokens).size)
    }

    @Test
    fun actionLogWriteErrorsAreReportedAndNotSwallowed() = runBlocking {
        // ActionLog.add throws write errors to its caller.
        ActionLog.write = { _, _ -> throw IOException("disk full") }
        var thrown = false
        try {
            ActionLog.add(tokens, "water_added", "250 ml", ActionUndo.idsJson(listOf(1L)))
        } catch (e: IOException) {
            thrown = true
        } finally {
            ActionLog.resetHooks()
        }
        assertTrue(thrown)
        // In the coach, a failed audit write keeps the action but shows one warning to the user.
        ActionLog.write = { _, _ -> throw IOException("disk full") }
        try {
            val out = coach.applyActions(
                "<water>{\"ml\":250}</water>\n<set_goals>{\"water\":3200}</set_goals>", "x", null
            )
            assertEquals(250, dao.waterTotalNow(today.toString()))
            assertEquals(3200L, tokens.long("water_goal"))
            assertTrue(ActionLog.list(tokens).isEmpty())
            val warning = ctx.getString(R.string.data_undo_log_failed)
            assertEquals(1, out.split(warning).size - 1)
        } finally {
            ActionLog.resetHooks()
        }
    }

    @Test
    fun undoSkipsNonUndoableEntriesAndKeepsThem() = runBlocking {
        coach.applyActions("<water>{\"ml\":300}</water>", "x", null)
        ActionLog.add(tokens, "info", "note", undoable = false)
        assertEquals(listOf("water_added", "info"), ActionLog.list(tokens).map { it.kind })
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertTrue(dao.allWater().isEmpty())
        assertEquals(listOf("info"), ActionLog.list(tokens).map { it.kind })
        // Nothing undoable is left; the info entry stays.
        assertNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(listOf("info"), ActionLog.list(tokens).map { it.kind })
    }

    @Test
    fun undoRejectsBadPayloadsAndMissingRowsWithoutChanges() = runBlocking {
        val failed = ctx.getString(R.string.data_undo_failed)
        // Wrong key in a goals snapshot: rejected, record kept, no token written.
        ActionLog.add(tokens, "goals", "bad goals", buildJsonObject { put("old", buildJsonObject { put("bogus_key", 1L) }) })
        assertEquals(failed, ActionUndo.undoLast(ctx, tokens))
        assertEquals(0L, tokens.long("bogus_key"))
        assertEquals(1, ActionLog.list(tokens).size)
        // Empty payload for favorite_added: rejected, record kept.
        ActionLog.add(tokens, "favorite_added", "bad fav", buildJsonObject {})
        assertEquals(failed, ActionUndo.undoLast(ctx, tokens))
        assertEquals(2, ActionLog.list(tokens).size)
        assertTrue(dao.allCustom().isEmpty())
        // Target row is gone (stale log): rejected, record kept.
        val stale = Repo.addWater(ctx, 400, today.toString())
        ActionLog.add(tokens, "water_added", "400 ml", ActionUndo.idsJson(listOf(stale)))
        dao.deleteWater(stale)
        assertEquals(failed, ActionUndo.undoLast(ctx, tokens))
        assertEquals(3, ActionLog.list(tokens).size)
        // Batch with one missing id: all ids are checked first, so nothing is deleted.
        val w1 = Repo.addWater(ctx, 100, today.toString())
        val w2 = Repo.addWater(ctx, 200, today.toString())
        ActionLog.add(tokens, "water_added", "batch", ActionUndo.idsJson(listOf(w1, w2, 999999L)))
        assertEquals(failed, ActionUndo.undoLast(ctx, tokens))
        assertEquals(setOf(w1, w2), dao.allWater().map { it.id }.toSet())
        assertEquals(4, ActionLog.list(tokens).size)
        // A later valid record still undoes normally and removes only itself.
        ActionLog.clear(tokens)
        coach.applyActions("<set_goals>{\"steps\":9000}</set_goals>", "x", null)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(0L, tokens.long("step_goal"))
        assertTrue(ActionLog.list(tokens).isEmpty())
    }

    @Test
    fun destructiveActionsWaitForConfirmationAndQueueWithoutUi() = runBlocking {
        val day = today.toString()
        val foodId = dao.addFood(Food(date = day, text = "Banana", kcal = 100.0, protein = 1.0, carbs = 23.0, fat = 0.0, meal = "snack"))
        dao.upsertWorkouts(listOf(Workout(77L, day, 1L, "Push", "Workout", 45, 0.0, 0.0, 0.0, "", "manual")))
        dao.addCustom(CustomFood(name = "Toast", kcal = 80.0, protein = 3.0, carbs = 14.0, fat = 1.0))
        dao.addTemplate(MealTemplate(name = "Breakfast", meal = "breakfast", items = "Oats|300|10|54|6|8"))
        dao.addRoutine(Routine(name = "Push day", createdTs = 1L, items = "Bench Press: 80x8"))
        val planId = dao.addPlan(PlanEntry(date = day, meal = "lunch", name = "Soup", kcal = 300.0, protein = 10.0, carbs = 30.0, fat = 8.0))
        dao.addShopping(ShoppingItem(name = "Lentils", done = true, createdTs = 1L))
        dao.addFast(Fast(startTs = System.currentTimeMillis() - 3600_000L, goalMin = 960))
        val templateId = dao.allTemplates().single().id
        val routineId = dao.allRoutines().single().id

        val raw = listOf(
            "Removing things.",
            "<delete_food>{\"id\":$foodId}</delete_food>",
            "<delete_workout>{\"id\":77}</delete_workout>",
            "<favorite>{\"delete\":true,\"name\":\"Toast\"}</favorite>",
            "<template>{\"delete\":true,\"id\":$templateId}</template>",
            "<routine>{\"delete\":true,\"id\":$routineId}</routine>",
            "<meal_plan>{\"delete\":true,\"id\":$planId}</meal_plan>",
            "<shopping>{\"clear_done\":true}</shopping>",
            "<fasting>{\"action\":\"end\"}</fasting>"
        ).joinToString("\n")
        var held: List<PendingAiAction>? = null
        val out = coach.applyActions(raw, "clean up", null, onSensitive = { held = it })
        assertFalse(out.contains("<"))
        assertEquals(8, held!!.size)
        assertTrue(held!!.all { it.summary.isNotBlank() })
        assertTrue(out.contains(ctx.resources.getQuantityString(R.plurals.data_coach_actions_waiting, 8, 8)))
        // Nothing is deleted or stopped before the user confirms.
        assertNotNull(dao.foodById(foodId)); assertNotNull(dao.workoutById(77L))
        assertEquals(1, dao.allCustom().size); assertEquals(1, dao.allTemplates().size)
        assertEquals(1, dao.allRoutines().size); assertEquals(1, dao.allPlan().size)
        assertTrue(dao.allShopping().any { it.done }); assertNotNull(dao.activeFastNow())

        // Without a UI callback the actions are queued in the encrypted store (and survive a restart).
        val queuedOut = coach.applyActions(raw, "clean up", null)
        assertTrue(queuedOut.contains(ctx.resources.getQuantityString(R.plurals.data_coach_actions_waiting, 8, 8)))
        val queued = PendingAiActionStore.load(tokens)
        assertEquals(8, queued.size)
        PendingAiActionStore.clear(tokens)

        // Confirmed tags execute, are logged for undo, and leave no pending items.
        val applied = coach.applyActions(queued.joinToString("\n") { it.tag }, "", null, confirmSensitive = true)
        assertFalse(applied.contains("<"))
        assertNull(dao.foodById(foodId)); assertNull(dao.workoutById(77L))
        assertTrue(dao.allCustom().isEmpty()); assertTrue(dao.allTemplates().isEmpty())
        assertTrue(dao.allRoutines().isEmpty()); assertTrue(dao.allPlan().isEmpty())
        assertTrue(dao.allShopping().none { it.done }); assertNull(dao.activeFastNow())
        assertEquals(8, ActionLog.list(tokens).size)
    }
}
