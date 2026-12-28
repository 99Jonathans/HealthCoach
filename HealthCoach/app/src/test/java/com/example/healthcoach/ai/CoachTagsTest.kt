package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.R
import com.example.healthcoach.data.ActionLog
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.FoodMatch
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.PendingFoodStore
import com.example.healthcoach.data.Repo
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.Workout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CoachTagsTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private lateinit var coach: Coach
    private val today = LocalDate.now().toString()

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        clearPrefs()
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
        coach = Coach(ctx)
    }

    private fun clearPrefs() {
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun itemTagWithoutCallbackIsQueuedAndNeverSavedDirectly() = runBlocking {
        // Without a confirmation UI the resolved items wait in the durable queue; the diary is only
        // written after the user confirms.
        val raw = "Nice breakfast.\n<item>{\"desc\":\"Oats\",\"meal\":\"breakfast\",\"kcal\":300,\"protein\":10,\"carbs\":54,\"fat\":6,\"fiber\":8}</item>"
        val out = coach.applyActions(raw, "I ate oats", null)
        assertFalse(out.contains("<item>"))
        assertTrue(out.contains("Nice breakfast."))
        assertTrue(out.contains(ctx.getString(R.string.data_coach_items_waiting)))
        assertTrue(dao.allFood().isEmpty())
        val item = PendingFoodStore.load(Tokens(ctx)).single()
        assertEquals("Oats", item.query.desc)
        assertEquals("Oats", item.displayName)
        assertEquals("breakfast", item.meal)
        assertEquals(300.0, item.kcal, 0.001)
        assertEquals(10.0, item.protein, 0.001)
        assertEquals(100, item.grams)
        assertEquals(today, item.date)
    }

    @Test
    fun itemTagWaitsForConfirmationWhenCallbackIsGiven() = runBlocking {
        var got: List<FoodMatch>? = null
        val raw = "<item>{\"desc\":\"Oats\",\"meal\":\"breakfast\",\"grams\":80,\"kcal\":300,\"protein\":10,\"carbs\":54,\"fat\":6}</item>"
        val out = coach.applyActions(raw, "I ate oats", null, onItems = { got = it })
        assertFalse(out.contains("<item>"))
        val item = got!!.single()
        assertEquals("Oats", item.query.desc)
        assertEquals(80, item.grams)
        assertEquals("breakfast", item.meal)
        assertTrue(dao.allFood().isEmpty())
    }

    @Test
    fun itemTagAcceptsMacroAliasesAndWeight() = runBlocking {
        var got: List<FoodMatch>? = null
        val raw = "<item>{\"desc\":\"Magerquark\",\"weight\":250,\"calories\":160,\"protein\":30,\"carbohydrates\":11,\"fats\":1}</item>"
        val out = coach.applyActions(raw, "250 g Magerquark", null, onItems = { got = it })
        assertFalse(out.contains("<item>"))
        val m = got!!.single()
        assertEquals("Magerquark", m.displayName)
        assertEquals(250, m.grams)
        assertEquals(160.0, m.kcal, 0.001)
        assertEquals(30.0, m.protein, 0.001)
        assertEquals(11.0, m.carbs, 0.001)
        assertEquals(1.0, m.fat, 0.001)
        assertTrue(dao.allFood().isEmpty())
    }

    @Test
    fun itemTagParsesWeightAtEndOfName() = runBlocking {
        var got: List<FoodMatch>? = null
        val raw = "<item>{\"desc\":\"H\u00E4hnchenbrust (200 g)\",\"meal\":\"dinner\",\"kcal\":220,\"protein\":46,\"carbs\":0,\"fat\":2}</item>"
        coach.applyActions(raw, "H\u00E4hnchen 200 g", null, onItems = { got = it })
        val m = got!!.single()
        assertEquals("H\u00E4hnchenbrust", m.query.desc)
        assertEquals(200, m.grams)
        assertEquals(46.0, m.protein, 0.001)
        assertEquals(2.0, m.fat, 0.001)
        assertEquals(0.0, m.carbs, 0.001)
        assertTrue(dao.allFood().isEmpty())
    }

    @Test
    fun editFoodTagUpdatesGramsWithAliases() = runBlocking {
        val id = dao.addFood(Food(date = today, text = "Reis", kcal = 260.0, protein = 5.0, carbs = 56.0, fat = 1.0, meal = "lunch", grams = 200))
        val raw = "<edit_food>{\"id\":$id,\"weight\":150,\"carbohydrates\":42,\"fats\":1}</edit_food>"
        coach.applyActions(raw, "weniger Reis", null)
        val f = dao.foodById(id)!!
        assertEquals(150, f.grams)
        assertEquals(42.0, f.carbs, 0.001)
        assertEquals(1.0, f.fat, 0.001)
    }

    @Test
    fun promptRequiresGramsAndPer100ValuesForFood() = runBlocking {
        val p = coach.buildSystemPrompt("nutrition", null, actions = true)
        assertTrue(p.contains("\"grams\""))
        assertTrue(p.contains("<item>"))
        assertTrue(p.contains("\"kcal100\"") && p.contains("\"protein100\"") && p.contains("\"carbs100\"") && p.contains("\"fat100\""))
        assertTrue(p.contains("ACCURATE ESTIMATION"))
        assertTrue(p.contains("REFERENCE VALUES per 100 g"))
        assertTrue(p.contains("4 x protein100 + 4 x carbs100 + 9 x fat100"))
        assertTrue(p.contains("DRY weight") && p.contains("COOKED weight"))
        assertTrue(p.contains("Never emit <food> tags"))
        assertTrue(p.contains("Do NOT log guessed calories directly"))
    }

    @Test
    fun mealOverrideWinsOverTagMeal() = runBlocking {
        var got: List<FoodMatch>? = null
        val raw = "<item>{\"desc\":\"Toast\",\"meal\":\"breakfast\",\"kcal\":150,\"protein\":5,\"carbs\":20,\"fat\":2}</item>"
        coach.applyActions(raw, "toast", "lunch", onItems = { got = it })
        assertEquals("lunch", got!!.single().meal)
        assertTrue(dao.allFood().isEmpty())
    }

    @Test
    fun editFoodTagUpdatesExistingEntry() = runBlocking {
        val id = dao.addFood(Food(date = today, text = "Old oats", kcal = 250.0, protein = 8.0, carbs = 40.0, fat = 4.0, meal = "breakfast"))
        val raw = "Updated.\n<edit_food>{\"id\":$id,\"desc\":\"New oats\",\"kcal\":310,\"protein\":12}</edit_food>"
        val out = coach.applyActions(raw, "fix it", null)
        assertFalse(out.contains("<edit_food>"))
        val f = dao.foodById(id)!!
        assertEquals("New oats", f.text)
        assertEquals(310.0, f.kcal, 0.001)
        assertEquals(12.0, f.protein, 0.001)
        assertEquals(40.0, f.carbs, 0.001)
        assertEquals("breakfast", f.meal)
        assertTrue(out.contains("New oats"))
    }

    @Test
    fun editUnknownFoodKeepsDataAndReportsWarning() = runBlocking {
        val raw = "<edit_food>{\"id\":999,\"kcal\":100}</edit_food>"
        val out = coach.applyActions(raw, "fix it", null)
        assertFalse(out.contains("<edit_food>"))
        assertTrue(out.contains("\u26A0"))
        assertTrue(dao.allFood().isEmpty())
    }

    @Test
    fun deleteFoodTagRemovesEntry() = runBlocking {
        val id = dao.addFood(Food(date = today, text = "Banana", kcal = 100.0, protein = 1.0, carbs = 23.0, fat = 0.0, meal = "snack"))
        val raw = "Done.\n<delete_food>{\"id\":$id}</delete_food>"
        val out = coach.applyActions(raw, "remove banana", null, confirmSensitive = true)
        assertFalse(out.contains("<delete_food>"))
        assertTrue(dao.allFood().isEmpty())
        assertTrue(out.contains("Banana"))
    }

    @Test
    fun targetsTagUpdatesTargets() = runBlocking {
        val raw = "Set.\n<set_targets>{\"kcal\":2600,\"protein\":160,\"carbs\":280,\"fat\":80}</set_targets>"
        val out = coach.applyActions(raw, "set targets", null)
        assertFalse(out.contains("<set_targets>"))
        val t = Tokens(ctx)
        assertEquals(2600L, t.long("t_kcal"))
        assertEquals(160L, t.long("t_protein"))
        assertEquals(280L, t.long("t_carbs"))
        assertEquals(80L, t.long("t_fat"))
        assertTrue(out.contains("2600"))
    }

    @Test
    fun waterTagLogsWaterWithinBounds() = runBlocking {
        val raw = "Good.\n<water>{\"ml\":250}</water>"
        val out = coach.applyActions(raw, "drank water", null)
        assertFalse(out.contains("<water>"))
        assertEquals(250, dao.waterTotalNow(today))
        assertTrue(out.contains("+250 ml"))
    }

    @Test
    fun workoutTagLogsWorkout() = runBlocking {
        val raw = "Nice session.\n<workout>{\"name\":\"Push day\",\"durationMin\":45,\"kcal\":200,\"description\":\"Bench Press: 80x8, 80x8\"}</workout>"
        val out = coach.applyActions(raw, "did push day", null)
        assertFalse(out.contains("<workout>"))
        val w = dao.allWorkoutsList().single()
        assertEquals("Push day", w.name)
        assertEquals(45, w.durationMin)
        assertEquals(200.0, w.kcal, 0.01)
        assertEquals("Bench Press: 80x8, 80x8", w.description)
        assertEquals("manual", w.source)
        assertEquals(today, w.date)
        assertTrue(out.contains("Push day"))
    }

    @Test
    fun stripTagsRemovesClosedAndUnfinishedTags() {
        assertEquals("Hello", coach.stripTags("Hello <water>{\"ml\":250}</water>").trim())
        assertEquals("Hello", coach.stripTags("Hello <food>{\"desc\":\"Oats\"").trim())
        assertEquals("Hello", coach.stripTags("Hello <workout>{\"name\":\"x\"}</workout>").trim())
    }

    @Test
    fun reportAndBriefingPromptsDisableActions() = runBlocking {
        val noActions = coach.buildSystemPrompt("general", null, actions = false)
        assertTrue(noActions.contains("No data-changing actions exist"))
        assertFalse(noActions.contains("ACTIONS - you can change"))
        assertFalse(noActions.contains("1) Add food"))

        val withActions = coach.buildSystemPrompt("general", null, actions = true)
        assertTrue(withActions.contains("ACTIONS - you can change"))
        assertTrue(withActions.contains("<water>"))
        assertTrue(withActions.contains("<workout>"))
    }

    @Test
    fun sanitizeReportStripsTagsWithoutExecutingThem() = runBlocking {
        assertEquals(0, dao.waterTotalNow(today))
        val raw = "Weekly summary\n<water>{\"ml\":999}</water>\n<food>{\"desc\":\"Ghost\",\"kcal\":500}</food>\n<t>{\"x\":1}</t>"
        val cleaned = coach.sanitizeReport(raw)
        assertEquals("Weekly summary", cleaned)
        assertEquals(0, dao.waterTotalNow(today))
        assertTrue(dao.allFood().isEmpty())
        assertTrue(dao.allWorkoutsList().isEmpty())
        assertEquals(0L, Tokens(ctx).long("t_kcal"))
    }

    @Test
    fun foodTagWithPastDateTargetsThatDay() = runBlocking {
        var got: List<FoodMatch>? = null
        val yesterday = LocalDate.now().minusDays(1).toString()
        val raw = "Nachtrag.\n<item>{\"desc\":\"Haferflocken\",\"date\":\"$yesterday\",\"meal\":\"breakfast\",\"kcal\":350,\"protein\":12,\"carbs\":60,\"fat\":6,\"fiber\":8,\"sugar\":5,\"sodium\":40}</item>"
        coach.applyActions(raw, "gestern Haferflocken", null, onItems = { got = it })
        val m = got!!.single()
        assertEquals(yesterday, m.date)
        assertEquals("Haferflocken", m.displayName)
        assertEquals(350.0, m.kcal, 0.001)
        assertEquals(12.0, m.protein, 0.001)
        assertTrue(dao.allFood().isEmpty())
    }

    @Test
    fun foodTagUsesDefaultDateWhenTagHasNoDate() = runBlocking {
        var got: List<FoodMatch>? = null
        val twoDaysAgo = LocalDate.now().minusDays(2)
        val raw = "<item>{\"desc\":\"Apfel\",\"kcal\":80,\"meal\":\"snack\"}</item>"
        coach.applyActions(raw, "Apfel", null, defaultDate = twoDaysAgo, onItems = { got = it })
        assertEquals(twoDaysAgo.toString(), got!!.single().date)
    }

    @Test
    fun futureFoodDateIsClampedToToday() = runBlocking {
        var got: List<FoodMatch>? = null
        val tomorrow = LocalDate.now().plusDays(1).toString()
        val raw = "<item>{\"desc\":\"Kuchen\",\"date\":\"$tomorrow\",\"kcal\":300}</item>"
        coach.applyActions(raw, "Kuchen", null, onItems = { got = it })
        assertEquals(today, got!!.single().date)
    }

    @Test
    fun editFoodTagCanChangeDateAndMeal() = runBlocking {
        val yesterday = LocalDate.now().minusDays(1).toString()
        val id = dao.addFood(Food(date = today, text = "Toast", kcal = 150.0, protein = 5.0, carbs = 20.0, fat = 2.0, meal = "breakfast"))
        val raw = "<edit_food>{\"id\":$id,\"date\":\"$yesterday\",\"meal\":\"snack\",\"kcal\":180}</edit_food>"
        val out = coach.applyActions(raw, "der Toast war gestern", null)
        val f = dao.foodById(id)!!
        assertEquals(yesterday, f.date)
        assertEquals("snack", f.meal)
        assertEquals(180.0, f.kcal, 0.001)
        assertEquals(20.0, f.carbs, 0.001)
        assertTrue(out.contains(yesterday))
    }

    @Test
    fun waterTagWithDateLogsPastDay() = runBlocking {
        val yesterday = LocalDate.now().minusDays(1).toString()
        val raw = "<water>{\"ml\":500,\"date\":\"$yesterday\"}</water>"
        val out = coach.applyActions(raw, "gestern 500 ml", null)
        assertEquals(500, dao.waterTotalNow(yesterday))
        assertEquals(0, dao.waterTotalNow(today))
        assertTrue(out.contains(yesterday))
    }

    @Test
    fun editAndDeleteWorkoutTags() = runBlocking {
        val yesterday = LocalDate.now().minusDays(1).toString()
        val w = Workout(
            id = 77L, date = today, startTs = System.currentTimeMillis(), name = "Push", type = "Workout",
            durationMin = 45, distanceKm = 0.0, kcal = 200.0, avgHr = 0.0, description = "Bench Press: 80x8", source = "manual"
        )
        dao.upsertWorkouts(listOf(w))
        val edit = "<edit_workout>{\"id\":77,\"name\":\"Pull\",\"date\":\"$yesterday\",\"durationMin\":60,\"description\":\"Rows: 60x10\"}</edit_workout>"
        val outEdit = coach.applyActions(edit, "war gestern Pull", null)
        assertFalse(outEdit.contains("<edit_workout>"))
        val edited = dao.allWorkoutsList().single()
        assertEquals("Pull", edited.name)
        assertEquals(yesterday, edited.date)
        assertEquals(60, edited.durationMin)
        assertEquals("Rows: 60x10", edited.description)
        assertEquals(200.0, edited.kcal, 0.01)
        assertEquals(77L, edited.id)
        val del = "<delete_workout>{\"id\":77}</delete_workout>"
        val outDel = coach.applyActions(del, "Pull löschen", null, confirmSensitive = true)
        assertFalse(outDel.contains("<delete_workout>"))
        assertTrue(dao.allWorkoutsList().isEmpty())
        val missing = coach.applyActions("<delete_workout>{\"id\":999}</delete_workout>", "x", null)
        assertTrue(missing.contains("\u26A0"))
    }

    @Test
    fun weightTagAddsBodyForPastDate() = runBlocking {
        val yesterday = LocalDate.now().minusDays(1)
        val raw = "<weight>{\"kg\":82.4,\"fat\":17.5,\"date\":\"$yesterday\"}</weight>"
        val out = coach.applyActions(raw, "gestern 82,4 kg", null)
        assertFalse(out.contains("<weight>"))
        val b = dao.allBody().single()
        assertEquals(82.4, b.weightKg!!, 0.001)
        assertEquals(17.5, b.fatPct!!, 0.001)
        val day = java.time.Instant.ofEpochMilli(b.ts).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        assertEquals(yesterday, day)
        assertTrue(out.contains("82.4"))
    }

    @Test
    fun promptExplainsLanguageDatesAndPastActions() = runBlocking {
        val yesterday = LocalDate.now().minusDays(1).toString()
        val p = coach.buildSystemPrompt("nutrition", null, actions = true, dateOverride = yesterday)
        assertTrue(p.contains("LANGUAGE: The app language is English"))
        assertTrue(p.contains("Never mix languages"))
        assertTrue(p.contains("DATE CONTEXT"))
        assertTrue(p.contains("DATE OVERRIDE: the user is currently viewing $yesterday"))
        assertTrue(p.contains("<edit_workout>"))
        assertTrue(p.contains("<delete_workout>"))
        assertTrue(p.contains("<weight>"))
        assertTrue(p.contains("<edit_food>"))
        assertTrue(p.contains("HOW TO UNDERSTAND THE USER"))
        assertTrue(p.contains("Never use a future date"))
    }

    @Test
    fun foodTagPlannedFlagIsKeptAndDefaultsFalse() = runBlocking {
        var got: List<FoodMatch>? = null
        val raw = "<item>{\"desc\":\"Lunch tomorrow\",\"planned\":true,\"kcal\":500,\"protein\":30,\"carbs\":50,\"fat\":15}</item>\n" +
            "<item>{\"desc\":\"Apple\",\"kcal\":80,\"protein\":0,\"carbs\":20,\"fat\":0,\"meal\":\"snack\"}</item>"
        coach.applyActions(raw, "plan lunch and ate an apple", null, onItems = { got = it })
        val items = got!!
        assertTrue(items.first { it.displayName == "Lunch tomorrow" }.planned)
        assertFalse(items.first { it.displayName == "Apple" }.planned)
        assertTrue(dao.allFood().isEmpty())
    }

    @Test
    fun editFoodTagPlannedFalseMarksEntryAsEaten() = runBlocking {
        val id = dao.addFood(Food(date = today, text = "Quark", kcal = 140.0, protein = 24.0, carbs = 8.0, fat = 1.0, meal = "snack", planned = true))
        val raw = "<edit_food>{\"id\":$id,\"planned\":false}</edit_food>"
        val out = coach.applyActions(raw, "habe den Quark gegessen", null)
        assertFalse(out.contains("<edit_food>"))
        assertFalse(dao.foodById(id)!!.planned)
        assertEquals(140.0, dao.foodById(id)!!.kcal, 0.001)
    }

    @Test
    fun promptMentionsPlannedFlag() = runBlocking {
        val p = coach.buildSystemPrompt("nutrition", null, actions = true)
        assertTrue(p.contains("\"planned\":true"))
        assertTrue(p.contains("\"planned\":false"))
    }

    @Test
    fun dishTagResolvesGroupedIngredientsForConfirmation() = runBlocking {
        var got: List<FoodMatch>? = null
        val raw = "Looks good.\n<dish>{\"name\":\"Porridge Bowl\",\"meal\":\"breakfast\",\"ingredients\":[" +
            "{\"desc\":\"Oats\",\"grams\":60,\"estKcal\":220,\"estProtein\":8,\"estCarbs\":40,\"estFat\":4}," +
            "{\"desc\":\"Banana\",\"grams\":100,\"estKcal\":90,\"estProtein\":1,\"estCarbs\":20,\"estFat\":0}]}</dish>"
        val out = coach.applyActions(raw, "Porridge mit Banane", null, onItems = { got = it })
        assertFalse(out.contains("<dish>"))
        val items = got!!
        assertEquals(2, items.size)
        assertTrue(items.all { it.dishName == "Porridge Bowl" })
        assertEquals(1, items.map { it.dishKey }.distinct().size)
        assertTrue(items.all { it.dishKey.isNotBlank() })
        assertEquals("breakfast", items[0].meal)
        assertEquals("breakfast", items[1].meal)
        // Nothing is saved before the user confirms.
        assertTrue(dao.allFood().isEmpty())
        assertTrue(dao.allDishes().isEmpty())
        // A dish without ingredients falls back to its own name and keeps top-level macro aliases.
        var fallback: List<FoodMatch>? = null
        val bare = "<dish>{\"name\":\"Suppe\",\"meal\":\"lunch\",\"grams\":300,\"kcal\":180,\"proteins\":12,\"carbohydrates\":20,\"fats\":5}</dish>"
        coach.applyActions(bare, "Suppe", null, onItems = { fallback = it })
        val dish = fallback!!.single()
        assertEquals("Suppe", dish.dishName)
        assertEquals(300, dish.grams)
        assertEquals(180.0, dish.kcal, 0.001)
        assertEquals(12.0, dish.protein, 0.001)
        assertEquals(20.1, dish.carbs, 0.001)
        assertEquals(5.1, dish.fat, 0.001)
    }

    @Test
    fun dishTagWithoutCallbackIsQueuedAndConfirmSavesDish() = runBlocking {
        val raw = "<dish>{\"name\":\"Haferflocken Bowl\",\"meal\":\"breakfast\",\"ingredients\":[" +
            "{\"desc\":\"Oats\",\"grams\":60,\"estKcal\":220,\"estProtein\":8,\"estCarbs\":40,\"estFat\":4}," +
            "{\"desc\":\"Banana\",\"grams\":100,\"estKcal\":90,\"estProtein\":1,\"estCarbs\":20,\"estFat\":0}]}</dish>"
        val out = coach.applyActions(raw, "Bowl", null)
        assertFalse(out.contains("<dish>"))
        assertTrue(out.contains(ctx.getString(R.string.data_coach_items_waiting)))
        // Nothing is saved before the user confirms; the resolved items wait in the durable queue.
        assertTrue(dao.allFood().isEmpty())
        assertTrue(dao.allDishes().isEmpty())
        val pending = PendingFoodStore.load(Tokens(ctx))
        assertEquals(2, pending.size)
        assertTrue(pending.all { it.dishName == "Haferflocken Bowl" && it.dishKey.isNotBlank() })
        // Confirming the queue writes the dish and its two ingredient rows.
        assertEquals(2, Repo.addMatches(ctx, pending))
        val dish = dao.allDishes().single()
        assertEquals("Haferflocken Bowl", dish.name)
        assertEquals("breakfast", dish.meal)
        assertEquals(today, dish.date)
        val items = dao.allFood()
        assertEquals(2, items.size)
        assertTrue(items.all { it.dishId == dish.id })
        assertEquals(items.sumOf { it.grams }, dish.grams)
        assertTrue(items.sumOf { it.kcal } > 0)
    }

    @Test
    fun workoutTagWithoutDateUsesViewedDayAndIsIdempotent() = runBlocking {
        val viewed = LocalDate.now().minusDays(2)
        val raw = "<workout>{\"name\":\"Leg day\",\"durationMin\":50,\"description\":\"Squat: 100x5\"}</workout>"
        coach.applyActions(raw, "leg day", null, defaultDate = viewed)
        val first = dao.allWorkoutsList().single()
        assertEquals(viewed.toString(), first.date)
        assertEquals(50, first.durationMin)
        // The same tag again (same day, name, duration and description) must not add a second row.
        val out = coach.applyActions(raw, "leg day", null, defaultDate = viewed)
        assertEquals(1, dao.allWorkoutsList().size)
        assertTrue(out.contains(ctx.getString(R.string.data_coach_workout_duplicate, first.name, first.date)))
    }

    @Test
    fun workoutWithSameNameAndDurationLaterInDayIsDuplicate() = runBlocking {
        val sixHoursAgo = System.currentTimeMillis() - 6 * 3600_000L
        dao.upsertWorkouts(
            listOf(
                Workout(11L, today, sixHoursAgo, "Pull day", "WeightTraining", 45, 0.0, 0.0, 0.0, "Rows: 60x10", "manual")
            )
        )
        val raw = "<workout>{\"name\":\"Pull day\",\"durationMin\":45}</workout>"
        val out = coach.applyActions(raw, "pull day", null)
        assertEquals(1, dao.allWorkoutsList().size)
        assertTrue(out.contains(ctx.getString(R.string.data_coach_workout_duplicate, "Pull day", today)))
    }

    @Test
    fun workoutWithSameContentHoursLaterIsDuplicateViaStableId() = runBlocking {
        val id = AiActions.workoutId(today, "Walk", 0, "")
        val oldStart = System.currentTimeMillis() - 6 * 3600_000L
        dao.upsertWorkouts(
            listOf(Workout(id, today, oldStart, "Walk", "Workout", 0, 0.0, 0.0, 0.0, "", "manual"))
        )
        val out = coach.applyActions("<workout>{\"name\":\"Walk\"}</workout>", "walked", null)
        assertEquals(1, dao.allWorkoutsList().size)
        assertTrue(out.contains(ctx.getString(R.string.data_coach_workout_duplicate, "Walk", today)))
    }

    @Test
    fun stripTagsRemovesDishTag() {
        assertEquals("Ok", coach.stripTags("Ok <dish>{\"name\":\"Bowl\"}</dish>").trim())
    }

    @Test
    fun promptMentionsDishTagWithIngredients() = runBlocking {
        val p = coach.buildSystemPrompt("nutrition", null, actions = true)
        assertTrue(p.contains("<dish>"))
        assertTrue(p.contains("DISH RULE"))
        assertTrue(p.contains("\"ingredients\""))
    }

    @Test
    fun stripTagsRemovesNewActionTags() {
        assertEquals("Ok", coach.stripTags("Ok <edit_workout>{\"id\":1}</edit_workout>").trim())
        assertEquals("Ok", coach.stripTags("Ok <weight>{\"kg\":80}</weight>").trim())
        assertEquals("Ok", coach.stripTags("Ok <delete_workout>{\"id\":1}").trim())
    }

    @Test
    fun legacyFoodTagIsLockedDownAndNothingIsSaved() = runBlocking {
        var got: List<FoodMatch>? = null
        val raw = "Breakfast.\n<food>{\"desc\":\"Oats\",\"kcal\":300,\"protein\":10,\"carbs\":54,\"fat\":6}</food>"
        val out = coach.applyActions(raw, "I ate oats", null, onItems = { got = it })
        assertNull(got)
        assertFalse(out.contains("<food>"))
        assertTrue(out.contains("Breakfast."))
        assertTrue(out.contains(ctx.getString(R.string.data_coach_legacy_food_ignored)))
        assertTrue(dao.allFood().isEmpty())
        assertTrue(PendingFoodStore.load(Tokens(ctx)).isEmpty())
    }

    @Test
    fun duplicateWaterTagsAreExecutedOnce() = runBlocking {
        val same = "<water>{\"ml\":250}</water>"
        val out = coach.applyActions("Water.\n$same\n$same", "drank 250 ml", null)
        assertEquals(250, dao.waterTotalNow(today))
        assertFalse(out.contains("<water>"))
        assertEquals(1, ActionLog.list(Tokens(ctx)).count { it.kind == "water_added" })
    }

    @Test
    fun duplicateTagsWithOtherContentAllRun() = runBlocking {
        val raw = "<water>{\"ml\":250}</water><water>{\"ml\":250}</water><water>{\"ml\":500}</water>"
        coach.applyActions(raw, "water", null)
        // The identical 250 ml tag runs once; the different 500 ml tag still runs.
        assertEquals(750, dao.waterTotalNow(today))
    }

    @Test
    fun duplicateItemTagsProduceOnePendingItem() = runBlocking {
        var got: List<FoodMatch>? = null
        val tag = "<item>{\"desc\":\"Banana\",\"grams\":100,\"kcal\":90,\"protein\":1,\"carbs\":20,\"fat\":0}</item>"
        val out = coach.applyActions("Snack.\n$tag\n$tag", "a banana", null, onItems = { got = it })
        assertFalse(out.contains("<item>"))
        assertEquals(1, got!!.size)
        assertEquals("Banana", got!!.single().displayName)
    }

    @Test
    fun duplicateTagsIgnoreKeyOrderAndWhitespace() = runBlocking {
        val a = "<water>{\"ml\":250}</water>"
        val b = "<water>{\n  \"ml\" : 250\n}</water>"
        coach.applyActions("$a $b", "water", null)
        assertEquals(250, dao.waterTotalNow(today))
        // Reordered keys (also inside nested objects) are the same tag.
        val one = "<item>{\"desc\":\"Toast\",\"grams\":60,\"kcal\":150,\"macros\":{\"protein\":5,\"fat\":2}}</item>"
        val two = "<item>{\"macros\":{\"fat\":2,\"protein\":5},\"kcal\":150,\"grams\":60,\"desc\":\"Toast\"}</item>"
        var got: List<FoodMatch>? = null
        coach.applyActions("$one\n$two", "toast", null, onItems = { got = it })
        assertEquals(1, got!!.size)
        assertEquals("Toast", got!!.single().displayName)
    }

    @Test
    fun dedupeActionTagsKeepsTextAndDistinctTags() {
        val raw = "Hello <water>{\"ml\":250}</water> world <weight>{\"kg\":82.5}</weight>"
        assertEquals(raw, dedupeActionTags(raw))
    }

    @Test
    fun dishWithObjectOrStringIngredientsStillShowsCard() = runBlocking {
        var got: List<FoodMatch>? = null
        val one = "<dish>{\"name\":\"Bowl\",\"meal\":\"lunch\",\"ingredients\":{\"desc\":\"Reis\",\"grams\":150,\"kcal100\":130,\"protein100\":3,\"carbs100\":28,\"fat100\":0.3}}</dish>"
        coach.applyActions(one, "Bowl", null, onItems = { got = it })
        assertEquals("Reis", got!!.single().displayName)
        assertEquals("Bowl", got!!.single().dishName)
        var second: List<FoodMatch>? = null
        val str = "<dish>{\"name\":\"Teller\",\"meal\":\"dinner\",\"ingredients\":\"[{\\\"desc\\\":\\\"Reis\\\",\\\"grams\\\":120,\\\"kcal100\\\":130,\\\"protein100\\\":3,\\\"carbs100\\\":28,\\\"fat100\\\":0.3},{\\\"desc\\\":\\\"H\u00E4hnchen\\\",\\\"grams\\\":100,\\\"kcal100\\\":165,\\\"protein100\\\":31,\\\"carbs100\\\":0,\\\"fat100\\\":3.6}]\"}</dish>"
        coach.applyActions(str, "Teller", null, onItems = { second = it })
        assertEquals(listOf("Reis", "H\u00E4hnchen"), second!!.map { it.displayName })
        assertEquals(1, second!!.map { it.dishKey }.distinct().size)
    }

    @Test
    fun dishItemAndLogDishInOneReplyArriveTogetherInOneCard() = runBlocking {
        var calls = 0
        var got: List<FoodMatch>? = null
        val raw = "<dish>{\"name\":\"Bowl\",\"meal\":\"lunch\",\"ingredients\":[{\"desc\":\"Reis\",\"grams\":150,\"kcal100\":130,\"protein100\":3,\"carbs100\":28,\"fat100\":0.3}]}</dish>\n" +
            "<item>{\"desc\":\"Apfel\",\"meal\":\"snack\",\"grams\":150,\"kcal100\":52,\"protein100\":0.3,\"carbs100\":14,\"fat100\":0.2}</item>\n" +
            "<log_dish>{\"name\":\"Salat\",\"meal\":\"dinner\",\"ingredients\":[{\"desc\":\"Gurke\",\"grams\":100,\"kcal\":15,\"protein\":0.7,\"carbs\":3.6,\"fat\":0.1}]}</log_dish>"
        val out = coach.applyActions(raw, "Bowl, Apfel und Salat", null, onItems = { calls++; got = it })
        assertEquals(1, calls)
        assertEquals(listOf("Reis", "Apfel", "Gurke"), got!!.map { it.displayName })
        assertFalse(out.contains("<dish>") || out.contains("<item>") || out.contains("<log_dish>"))
    }

    @Test
    fun unreadableFoodTagJsonAddsWarningInsteadOfSilence() = runBlocking {
        var got: List<FoodMatch>? = null
        val out = coach.applyActions("Versucht.\n<item>{kaputt}</item>", "Apfel", null, onItems = { got = it })
        assertNull(got)
        assertTrue(out.contains(ctx.getString(R.string.data_coach_food_tag_unreadable)))
        assertFalse(out.contains("<item>"))
    }
}
