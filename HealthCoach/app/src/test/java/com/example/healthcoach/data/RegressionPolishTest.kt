package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.ai.CHAT_CONTEXT_BUDGET_CHARS
import com.example.healthcoach.ai.Coach
import com.example.healthcoach.ai.READ_RESULT_BUDGET_CHARS
import com.example.healthcoach.ai.applyActions
import com.example.healthcoach.ai.buildSystemPrompt
import com.example.healthcoach.ai.completeChatContext
import com.example.healthcoach.ai.readData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

/** Regression coverage for the polish pass: parsing, scaling, action safety, undo and read limits. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RegressionPolishTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private lateinit var tokens: Tokens
    private lateinit var coach: Coach
    private val today = LocalDate.now()

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
        tokens = Tokens(ctx)
        coach = Coach(ctx, AiSettings("test-key", "https://ai.test/v1", "test-model"))
        Coach.reviewCall = { _, items, _, _ -> items }
    }

    @After
    fun tearDown() {
        Coach.resetHooks()
        ActionLog.resetHooks()
    }

    @Test
    fun webNutritionParserReadsSodiumInMilligramsAndGrams() {
        val mg = FoodLookup.parseNutritionFromText(
            "Nährwerte pro 100 g\nEnergie 62 kcal\nFett 3 g\nKohlenhydrate 5 g\nEiweiß 3,5 g\nNatrium 470 mg"
        )
        assertNotNull(mg)
        assertEquals(470.0, mg!!.sodium100, 2.0)

        val g = FoodLookup.parseNutritionFromText(
            "Nutrition per 100 g\nEnergy 62 kcal\nFat 3 g\nCarbohydrates 5 g\nProtein 3.5 g\nSodium 0.4 g"
        )
        assertNotNull(g)
        assertEquals(400.0, g!!.sodium100, 2.0)

        val salt = FoodLookup.parseNutritionFromText(
            "Nährwerte pro 100 g\nEnergie 62 kcal\nFett 3 g\nKohlenhydrate 5 g\nEiweiß 3,5 g\nSalz 0,5 g"
        )
        assertNotNull(salt)
        assertEquals(200.0, salt!!.sodium100, 2.0)
    }

    @Test
    fun multiServingPlanScalesToOnePortionAndShoppingMergesUnits() {
        val entry = PlanEntry(
            id = 7L, date = "2026-12-24", meal = "dinner", name = "Chicken bowl", servingsX100 = 200,
            kcal = 1040.0, protein = 84.0, carbs = 110.0, fat = 28.0, fiber = 12.0, grams = 900, ingredients = "500 g Rice"
        )
        val one = onePortion(entry)
        assertEquals(100, one.servingsX100)
        assertEquals(520.0, one.kcal, 0.001)
        assertEquals(42.0, one.protein, 0.001)
        assertEquals(55.0, one.carbs, 0.001)
        assertEquals(14.0, one.fat, 0.001)
        assertEquals(6.0, one.fiber, 0.001)
        assertEquals(450, one.grams)

        val leftovers = leftoverEntries(entry, 3, "Leftovers")
        assertEquals(2, leftovers.size)
        leftovers.forEach {
            assertEquals(520.0, it.kcal, 0.001)
            assertEquals(100, it.servingsX100)
            assertEquals(450, it.grams)
        }

        assertEquals("1.5 kg", mergeShoppingAmount("1 kg", "500 g"))
        assertEquals("1500 g", mergeShoppingAmount("500 g", "1 kg"))
        assertEquals("1.25 l", mergeShoppingAmount("1 l", "250 ml"))
        assertEquals("5", mergeShoppingAmount("2", "3"))
        assertNull(mergeShoppingAmount("1 kg", "250 ml"))
        assertNull(mergeShoppingAmount("some", "250 g"))
    }

    @Test
    fun shoppingDeleteAndFastingEditEndingWaitForConfirmation() = runBlocking {
        val sid = dao.addShopping(ShoppingItem(name = "Oats", amount = "1 kg"))
        val fid = dao.addFast(Fast(startTs = System.currentTimeMillis() - 3_600_000L, goalMin = 960))
        val end = LocalDateTime.now().plusMinutes(1).withNano(0).toString()
        var held: List<PendingAiAction>? = null
        coach.applyActions("""<shopping>{"delete":true,"id":$sid}</shopping>""", "x", null, onSensitive = { held = it })
        assertTrue(held!!.isNotEmpty())
        assertTrue(dao.allShopping().any { it.id == sid })

        held = null
        coach.applyActions("""<fasting>{"action":"edit","id":$fid,"end":"$end"}</fasting>""", "x", null, onSensitive = { held = it })
        assertTrue(held!!.isNotEmpty())
        assertNull(dao.allFasts().single().endTs)

        // Confirmed tags execute.
        coach.applyActions("""<shopping>{"delete":true,"id":$sid}</shopping>""", "x", null, confirmSensitive = true)
        assertTrue(dao.allShopping().isEmpty())
        coach.applyActions("""<fasting>{"action":"edit","id":$fid,"end":"$end"}</fasting>""", "x", null, confirmSensitive = true)
        assertNotNull(dao.allFasts().single().endTs)
    }

    @Test
    fun negativeActionNutrientsAreClampedToZero() = runBlocking {
        val id = dao.addFood(Food(date = today.toString(), text = "Oats", kcal = 200.0, protein = 10.0, carbs = 30.0, fat = 5.0, meal = "breakfast"))
        coach.applyActions(
            """<edit_food>{"id":$id,"kcal":-500,"protein":-10,"carbs":-20,"fat":-5,"fiber":-3,"sugar":-4,"sodium":-100}</edit_food>""",
            "x", null
        )
        val edited = dao.foodById(id)!!
        assertEquals(0.0, edited.kcal, 0.001)
        assertEquals(0.0, edited.protein, 0.001)
        assertEquals(0.0, edited.carbs, 0.001)
        assertEquals(0.0, edited.fat, 0.001)
        assertEquals(0.0, edited.fiber, 0.001)
        assertEquals(0.0, edited.sugar, 0.001)
        assertEquals(0.0, edited.sodium, 0.001)

        // <log_dish> queues the resolved items for confirmation (same pipeline as <dish>).
        var negativeItems: List<FoodMatch>? = null
        coach.applyActions(
            """<log_dish>{"name":"Neg Bowl","meal":"lunch","ingredients":[{"desc":"Reis","grams":100,"kcal":-200,"protein":-5,"carbs":-10,"fat":-2,"sodium":-50}]}</log_dish>""",
            "x", null, onItems = { negativeItems = it }
        )
        val logged = negativeItems!!.single { it.displayName == "Reis" }
        assertEquals(0.0, logged.kcal, 0.001)
        assertEquals(0.0, logged.protein, 0.001)
        assertEquals(0.0, logged.carbs, 0.001)
        assertEquals(0.0, logged.fat, 0.001)
        assertEquals(0.0, logged.sodium, 0.001)
    }

    @Test
    fun queuedDishesFromDifferentRepliesGetDistinctKeys() = runBlocking {
        Coach.lookupCall = { _, _, q, date, meal, planned ->
            val c = LookupCandidate(
                name = q.desc, source = LOOKUP_SOURCE_ESTIMATE, sourceLabel = "Estimate",
                kcal100 = 400.0, protein100 = 10.0, carbs100 = 70.0, fat100 = 8.0
            )
            FoodMatch(
                query = q, date = date, meal = meal, planned = planned, chosen = c, alternatives = emptyList(),
                grams = q.grams, kcal = 200.0, protein = 5.0, carbs = 35.0, fat = 4.0
            )
        }
        var first: List<FoodMatch>? = null
        var second: List<FoodMatch>? = null
        val tag = """<dish>{"name":"Bowl","meal":"lunch","ingredients":[{"desc":"Oats","grams":50,"kcal100":400}]}</dish>"""
        coach.applyActions(tag, "x", null, onItems = { first = it })
        coach.applyActions(tag, "x", null, onItems = { second = it })
        val k1 = first!!.single().dishKey
        val k2 = second!!.single().dishKey
        assertTrue(k1.isNotBlank() && k2.isNotBlank())
        assertNotEquals(k1, k2)
    }

    @Test
    fun undoRestoresDishIngredientsAndHeader() = runBlocking {
        // <log_dish> queues the items; confirming them writes the dish and its ingredients (with undo).
        var bowlItems: List<FoodMatch>? = null
        coach.applyActions(
            """<log_dish>{"name":"Bowl","meal":"lunch","ingredients":[{"desc":"Reis","grams":150,"kcal":195,"protein":4,"carbs":42,"fat":0.5},{"desc":"Hähnchen","grams":120,"kcal":198,"protein":37,"carbs":0,"fat":5}]}</log_dish>""",
            "x", null, onItems = { bowlItems = it }
        )
        assertTrue(dao.allDishes().isEmpty())
        val bowlIds = Repo.addMatchesWithIds(ctx, bowlItems!!)
        ActionLog.add(tokens, "food_added", "Bowl", ActionUndo.idsJson(bowlIds))
        val dishId = dao.allDishes().single().id
        val foods = dao.allFood()
        assertEquals(2, foods.size)
        assertEquals(270, dao.dishById(dishId)!!.grams)

        val del = foods.joinToString("\n") { """<delete_food>{"id":${it.id}}</delete_food>""" }
        coach.applyActions(del, "x", null, confirmSensitive = true)
        assertTrue(dao.allFood().isEmpty())
        assertTrue(dao.allDishes().isEmpty())

        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(1, dao.allFood().size)
        assertEquals(dishId, dao.allFood().single().dishId)
        assertNotNull(dao.dishById(dishId))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(2, dao.allFood().size)
        assertEquals(dishId, dao.allFood().map { it.dishId }.distinct().single())
        assertEquals(270, dao.dishById(dishId)!!.grams)
    }

    @Test
    fun weightEntriesOnSamePastDayDoNotOverwriteEachOtherAndUndoKeepsTheFirst() = runBlocking {
        val yesterday = today.minusDays(1).toString()
        coach.applyActions("""<weight>{"kg":80.5,"date":"$yesterday"}</weight>""", "x", null)
        coach.applyActions("""<weight>{"kg":81.0,"date":"$yesterday"}</weight>""", "x", null)
        assertEquals(2, dao.allBody().size)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(1, dao.allBody().size)
        assertEquals(80.5, dao.allBody().single().weightKg!!, 0.01)
    }

    @Test
    fun shortcutUpdateByIdKeepsPhraseAndUsesIdBeforePhrase() = runBlocking {
        FoodShortcuts.upsert(tokens, FoodShortcut(phrase = "one", name = "First", kcal = 200.0, protein = 10.0, carbs = 20.0, fat = 5.0, grams = 300, meal = "snack"))
        val id = FoodShortcuts.load(tokens).single().id
        FoodShortcuts.upsert(tokens, FoodShortcut(phrase = "two", name = "Second", kcal = 150.0, protein = 5.0, carbs = 15.0, fat = 4.0, grams = 200, meal = "snack"))
        coach.applyActions("""<shortcut>{"id":$id,"kcal":300}</shortcut>""", "x", null)
        val updated = FoodShortcuts.load(tokens).first { it.id == id }
        assertEquals("one", updated.phrase)
        assertEquals("First", updated.name)
        assertEquals(300.0, updated.kcal, 0.001)
        assertEquals(2, FoodShortcuts.load(tokens).size)
    }

    @Test
    fun readDataReturnsLatestRowsAndKeepsEveryAllSectionUnderBudget() = runBlocking {
        val ids = (1..205).map { i ->
            dao.addFood(Food(date = today.toString(), text = "Food $i", kcal = 100.0, protein = 5.0, carbs = 10.0, fat = 2.0, meal = "lunch"))
        }
        val limited = coach.readData(Json.parseToJsonElement("""{"what":"food","limit":5}""").jsonObject, today)
        assertTrue(limited.contains("Food 205"))
        assertTrue(limited.contains("Food 201"))
        assertFalse(limited.contains("Food 1:"))
        assertFalse(limited.contains("Food 200:"))
        assertEquals(205, ids.size)

        // Long food rows must not cut off later sections in an "all" query.
        dao.restoreFood((1..60).map { i ->
            Food(date = today.toString(), text = "Sehr langer Eintrag $i mit vielen Wörtern für das Budget", kcal = 300.0, protein = 20.0, carbs = 30.0, fat = 10.0, meal = "lunch", grams = 150)
        })
        dao.addShopping(ShoppingItem(name = "Haferflocken", amount = "1 kg", createdTs = 1L))
        dao.addPlan(PlanEntry(date = today.toString(), meal = "dinner", name = "Suppe", kcal = 300.0, protein = 10.0, carbs = 30.0, fat = 8.0))
        val all = coach.readData(Json.parseToJsonElement("""{"what":"all","limit":500}""").jsonObject, today)
        assertTrue(all.length <= READ_RESULT_BUDGET_CHARS)
        listOf("FOOD", "SHOPPING", "MEAL_PLAN", "BODY", "COUNTS", "SETTINGS").forEach {
            assertTrue("all missing section $it", all.contains("== $it =="))
        }
        assertTrue(all.contains("Haferflocken"))
        assertTrue(all.contains("counts") || all.contains("food="))

        val plan = dao.allPlan().single()
        val byId = coach.readData(Json.parseToJsonElement("""{"what":"meal_plan","id":${plan.id}}""").jsonObject, today)
        assertTrue(byId.contains("Suppe"))
        val missing = coach.readData(Json.parseToJsonElement("""{"what":"meal_plan","id":${plan.id + 99}}""").jsonObject, today)
        assertTrue(missing.contains("no rows"))
    }

    @Test
    fun chatPromptCapsBaseFoodRowsAndKeepsContextBudget() = runBlocking {
        dao.restoreFood((1..300).map { i ->
            Food(date = today.toString(), text = "Nummer $i Testessen", kcal = 300.0, protein = 20.0, carbs = 30.0, fat = 10.0, meal = "lunch", grams = 150)
        })
        val prompt = coach.buildSystemPrompt("general", null, actions = true, dataDays = 30, bodyDays = 365)
        assertTrue(prompt.contains("showing latest 150 of 300 individual food rows"))
        assertTrue(prompt.contains("Nummer 300 Testessen"))
        assertFalse(prompt.contains("Nummer 1 Testessen"))
        assertTrue(prompt.contains("PROFILE, MEMORY, GOALS & REMINDER SETTINGS"))
        assertTrue(prompt.length < 80_000)
        assertTrue(coach.completeChatContext(today).length <= CHAT_CONTEXT_BUDGET_CHARS)
    }

    @Test
    fun wipeAllClearsLiveWorkoutSnapshot() = runBlocking {
        val prefs = ctx.getSharedPreferences("live_workout", Context.MODE_PRIVATE)
        prefs.edit().putString("live_workout", "{\"name\":\"Push\"}").commit()
        assertTrue(prefs.all.isNotEmpty())
        Backup.wipeAll(ctx)
        assertTrue(ctx.getSharedPreferences("live_workout", Context.MODE_PRIVATE).all.isEmpty())
    }
}
