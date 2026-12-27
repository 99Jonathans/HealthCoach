package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.FoodMatch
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
class CoachFixesTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private lateinit var coach: Coach
    private val today = LocalDate.now().toString()
    private val tomorrow = LocalDate.now().plusDays(1).toString()

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
        coach = Coach(ctx)
    }

    @Test
    fun plannedItemCanBeLoggedForTomorrow() = runBlocking {
        var got: List<FoodMatch>? = null
        val raw = "Geplant.\n<item>{\"desc\":\"Hähnchen Bowl\",\"grams\":250,\"planned\":true,\"date\":\"$tomorrow\",\"meal\":\"lunch\",\"estKcal\":400," +
            "\"estProtein\":35,\"estCarbs\":40,\"estFat\":10}</item>"
        val out = coach.applyActions(raw, "plane Hähnchen Bowl für morgen", null, onItems = { got = it })
        assertFalse(out.contains("<item>"))
        val item = got!!.single()
        assertEquals(tomorrow, item.date)
        assertTrue(item.planned)
        assertEquals("lunch", item.meal)
        assertTrue(dao.allFood().isEmpty())
    }

    @Test
    fun plannedDishCanBePlannedForTomorrow() = runBlocking {
        var got: List<FoodMatch>? = null
        val raw = "<dish>{\"name\":\"Linsensuppe\",\"meal\":\"dinner\",\"planned\":true,\"date\":\"$tomorrow\",\"ingredients\":[" +
            "{\"desc\":\"Linsen\",\"grams\":80,\"estKcal\":280,\"estProtein\":20,\"estCarbs\":48,\"estFat\":1}," +
            "{\"desc\":\"Karotte\",\"grams\":100,\"estKcal\":40,\"estProtein\":1,\"estCarbs\":9,\"estFat\":0}]}</dish>"
        coach.applyActions(raw, "Linsensuppe für morgen planen", null, onItems = { got = it })
        val items = got!!.filter { it.dishName == "Linsensuppe" }
        assertEquals(2, items.size)
        assertTrue(items.all { it.date == tomorrow && it.planned })
    }

    @Test
    fun eatenItemForTomorrowIsClampedToToday() = runBlocking {
        var got: List<FoodMatch>? = null
        val raw = "<item>{\"desc\":\"Apfel\",\"grams\":150,\"planned\":false,\"date\":\"$tomorrow\",\"meal\":\"snack\",\"estKcal\":80," +
            "\"estProtein\":0,\"estCarbs\":20,\"estFat\":0}</item>"
        coach.applyActions(raw, "Apfel", null, onItems = { got = it })
        assertEquals(today, got!!.single().date)
        assertFalse(got!!.single().planned)
    }

    @Test
    fun editFoodGramsRescalesAllMacrosProportionally() = runBlocking {
        val id = dao.addFood(
            Food(date = today, text = "Reis", kcal = 400.0, protein = 20.0, carbs = 40.0, fat = 10.0, fiber = 4.0, sugar = 8.0, sodium = 400.0, meal = "lunch", grams = 200)
        )
        val out = coach.applyActions("<edit_food>{\"id\":$id,\"grams\":100}</edit_food>", "halbe Portion", null)
        assertFalse(out.contains("<edit_food>"))
        val f = dao.foodById(id)!!
        assertEquals(100, f.grams)
        assertEquals(200.0, f.kcal, 0.001)
        assertEquals(10.0, f.protein, 0.001)
        assertEquals(20.0, f.carbs, 0.001)
        assertEquals(5.0, f.fat, 0.001)
        assertEquals(2.0, f.fiber, 0.001)
        assertEquals(4.0, f.sugar, 0.001)
        assertEquals(200.0, f.sodium, 0.001)
    }

    @Test
    fun editFoodExplicitMacrosWinOverScaling() = runBlocking {
        val id = dao.addFood(Food(date = today, text = "Reis", kcal = 400.0, protein = 20.0, carbs = 40.0, fat = 10.0, meal = "lunch", grams = 200))
        coach.applyActions("<edit_food>{\"id\":$id,\"grams\":100,\"kcal\":250}</edit_food>", "weniger", null)
        val f = dao.foodById(id)!!
        assertEquals(100, f.grams)
        assertEquals(250.0, f.kcal, 0.001)
        assertEquals(10.0, f.protein, 0.001)
    }

    @Test
    fun setTargetsAreClampedToSensibleRanges() = runBlocking {
        val raw = "<set_targets>{\"kcal\":100,\"protein\":999,\"carbs\":-5,\"fat\":500,\"sodium\":10}</set_targets>"
        val out = coach.applyActions(raw, "set targets", null)
        assertFalse(out.contains("<set_targets>"))
        val t = Tokens(ctx)
        assertEquals(800L, t.long("t_kcal"))
        assertEquals(400L, t.long("t_protein"))
        assertEquals(0L, t.long("t_carbs"))
        assertEquals(300L, t.long("t_fat"))
        assertEquals(500L, t.long("t_sodium"))
    }

    @Test
    fun incompleteTagAtTheEndIsRemovedFromTheAnswer() = runBlocking {
        val out = coach.applyActions("Alles klar.\n<water>{\"ml\":250", "Wasser", null)
        assertFalse(out.contains("<water>"))
        assertEquals("Alles klar.", out.trim())
        assertEquals(0, dao.waterTotalNow(today))
    }

    @Test
    fun aiSettingsOverrideIsNotUsedForStorage() = runBlocking {
        val override = com.example.healthcoach.data.AiSettings("test-key", "https://example.invalid/v1", "test-model")
        val c = Coach(ctx, override)
        assertTrue(c.buildSystemPrompt("general", null, actions = false).contains("LANGUAGE"))
    }

    @Test
    @Config(qualifiers = "de")
    fun promptUsesGermanAppLanguage() = runBlocking {
        val p = coach.buildSystemPrompt("general", null, actions = false)
        assertTrue(p.contains("LANGUAGE: The app language is German"))
        assertTrue(p.contains("Never mix languages"))
    }
}
