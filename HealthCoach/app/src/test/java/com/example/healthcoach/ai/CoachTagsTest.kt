package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun foodTagAddsFoodAndIsStripped() = runBlocking {
        val raw = "Nice breakfast.\n<food>{\"desc\":\"Oats\",\"meal\":\"breakfast\",\"kcal\":300,\"protein\":10,\"carbs\":54,\"fat\":6,\"fiber\":8}</food>"
        val out = coach.applyActions(raw, "I ate oats", null)
        assertFalse(out.contains("<food>"))
        assertTrue(out.contains("Nice breakfast."))
        assertTrue(out.contains("Oats"))
        val food = dao.allFood()
        assertEquals(1, food.size)
        assertEquals("Oats", food[0].text)
        assertEquals("breakfast", food[0].meal)
        assertEquals(300, food[0].kcal)
        assertEquals(10, food[0].protein)
        assertEquals(8, food[0].fiber)
        assertEquals(today, food[0].date)
    }

    @Test
    fun mealOverrideWinsOverTagMeal() = runBlocking {
        val raw = "<food>{\"desc\":\"Toast\",\"meal\":\"breakfast\",\"kcal\":150,\"protein\":5,\"carbs\":20,\"fat\":2}</food>"
        coach.applyActions(raw, "toast", "lunch")
        assertEquals("lunch", dao.allFood().single().meal)
    }

    @Test
    fun editFoodTagUpdatesExistingEntry() = runBlocking {
        val id = dao.addFood(Food(date = today, text = "Old oats", kcal = 250, protein = 8, carbs = 40, fat = 4, meal = "breakfast"))
        val raw = "Updated.\n<edit_food>{\"id\":$id,\"desc\":\"New oats\",\"kcal\":310,\"protein\":12}</edit_food>"
        val out = coach.applyActions(raw, "fix it", null)
        assertFalse(out.contains("<edit_food>"))
        val f = dao.foodById(id)!!
        assertEquals("New oats", f.text)
        assertEquals(310, f.kcal)
        assertEquals(12, f.protein)
        assertEquals(40, f.carbs)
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
        val id = dao.addFood(Food(date = today, text = "Banana", kcal = 100, protein = 1, carbs = 23, fat = 0, meal = "snack"))
        val raw = "Done.\n<delete_food>{\"id\":$id}</delete_food>"
        val out = coach.applyActions(raw, "remove banana", null)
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
}
