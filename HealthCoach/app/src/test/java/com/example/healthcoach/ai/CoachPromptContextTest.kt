package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.ActionUndo
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.WaterEntry
import com.example.healthcoach.data.Workout
import com.example.healthcoach.data.WorkoutSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * The chat prompt must give the model exact day context: separate numbers for the real today and
 * the day viewed in the app, the training-day protein bonus like the UI, no invented targets and
 * planned food excluded from totals and remaining values.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CoachPromptContextTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private lateinit var tokens: Tokens
    private lateinit var coach: Coach
    private val today = LocalDate.now()
    private val yesterday = today.minusDays(1)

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

    private fun food(date: LocalDate, text: String, kcal: Int, protein: Int, carbs: Int, fat: Int, fiber: Int = 0, planned: Boolean = false) =
        Food(date = date.toString(), text = text, kcal = kcal.toDouble(), protein = protein.toDouble(), carbs = carbs.toDouble(), fat = fat.toDouble(), fiber = fiber.toDouble(), meal = "lunch", planned = planned)

    @Test
    fun viewedPastDayHasItsOwnNumbersAndTrainingBonusMatchesTheUi() = runBlocking {
        tokens.put("t_kcal", 2000L); tokens.put("t_protein", 150L); tokens.put("t_carbs", 200L); tokens.put("t_fat", 70L)
        dao.addFood(food(today, "Oats", 400, 20, 50, 10, fiber = 8))
        dao.addFood(food(today, "Planned dinner", 700, 40, 60, 20, planned = true))
        dao.addFood(food(yesterday, "Pasta", 900, 30, 120, 25, fiber = 10))
        dao.addWater(WaterEntry(date = today.toString(), amountMl = 500, ts = System.currentTimeMillis()))
        dao.addWater(WaterEntry(date = yesterday.toString(), amountMl = 1500, ts = System.currentTimeMillis() - 86_400_000L))
        dao.upsertWorkouts(listOf(Workout(id = 51L, date = today.toString(), startTs = System.currentTimeMillis(), name = "Push", type = "WeightTraining", durationMin = 45, distanceKm = 0.0, kcal = 200.0, avgHr = 0.0, description = "", source = "manual")))

        val p = coach.buildSystemPrompt("nutrition", null, actions = true, dateOverride = yesterday.toString())
        val todayLine = p.lines().first { it.startsWith("TODAY SO FAR") }
        // Today has a workout: the protein target gets the same +20 g bonus as the dashboard.
        assertTrue(todayLine, todayLine.contains("400 kcal"))
        assertTrue(todayLine, todayLine.contains("REMAINING: 1600 kcal, P 150 C 150 F 60, fiber 22 g"))
        assertTrue(todayLine, todayLine.contains("protein +20 g training-day bonus"))
        assertFalse(todayLine, todayLine.contains("700"))
        // The viewed day (yesterday) has no workout: base targets and its own food and water.
        val viewedLine = p.lines().first { it.startsWith("VIEWED DAY") }
        assertTrue(viewedLine, viewedLine.contains(yesterday.toString()))
        assertTrue(viewedLine, viewedLine.contains("900 kcal"))
        assertTrue(viewedLine, viewedLine.contains("REMAINING: 1100 kcal, P 120 C 80 F 45, fiber 20 g"))
        assertTrue(viewedLine, viewedLine.contains("water 1500/"))
        assertFalse(viewedLine, viewedLine.contains("training-day bonus"))
        assertTrue(p.contains("DATE OVERRIDE: the user is currently viewing $yesterday"))
        assertTrue(p.contains("FOCUS DAY: the user currently views $yesterday"))
        assertTrue(p.contains("Numbers rule:"))
        assertTrue(p.contains("Planned entries do not count as eaten"))
    }

    @Test
    fun noTargetsAreStatedPlainlyInsteadOfInventingRemainingValues() = runBlocking {
        dao.addFood(food(today, "Apfel", 80, 1, 20, 0))
        val p = coach.buildSystemPrompt("nutrition", null, actions = true)
        val todayLine = p.lines().first { it.startsWith("TODAY SO FAR") }
        assertTrue(p.contains("DAILY TARGETS: not set (never invent or guess targets or remaining amounts)"))
        assertTrue(todayLine, todayLine.contains("no daily targets set (never invent a target or a remaining amount"))
        assertFalse(todayLine, todayLine.contains("REMAINING:"))
    }

    @Test
    fun viewedDayOlderThanLoadedRangeStillShowsItsFood() = runBlocking {
        val old = today.minusDays(45)
        tokens.put("t_kcal", 2000L)
        dao.addFood(food(old, "Alte Suppe", 420, 20, 40, 12))
        val p = coach.buildSystemPrompt("nutrition", null, actions = true, dateOverride = old.toString())
        val viewedLine = p.lines().first { it.startsWith("VIEWED DAY") }
        assertTrue(viewedLine, viewedLine.contains("420 kcal"))
        assertTrue(viewedLine, viewedLine.contains("REMAINING: 1580 kcal"))
    }

    @Test
    fun readResultMarksPlannedRowsAsNotEaten() = runBlocking {
        val out = coach.readData(Json.parseToJsonElement("""{"what":"food"}""").jsonObject, today)
        assertTrue(out.contains("Planned rows are NOT eaten and do not count toward intake or remaining."))
    }

    @Test
    fun undoOfDeletedWorkoutRestoresStructuredSets() = runBlocking {
        val id = 501L
        dao.upsertWorkouts(listOf(Workout(id = id, date = today.toString(), startTs = 1000L, name = "Push", type = "WeightTraining", durationMin = 45, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "Bench Press: 60x10", source = "manual")))
        dao.upsertSets(listOf(
            WorkoutSet(workoutId = id, exercise = "Bench Press", exerciseIndex = 0, setIndex = 0, weightKg = 80.0, reps = 8),
            WorkoutSet(workoutId = id, exercise = "Bench Press", exerciseIndex = 0, setIndex = 1, weightKg = 85.0, reps = 5)
        ))
        coach.applyActions("""<delete_workout>{"id":$id}</delete_workout>""", "delete", null, confirmSensitive = true)
        assertTrue(dao.allWorkoutsList().isEmpty())
        ActionUndo.undoLast(ctx, tokens)
        val restored = dao.setsFor(id)
        assertEquals(listOf(80.0 to 8, 85.0 to 5), restored.map { it.weightKg to it.reps })
    }
}
