package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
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
class LocalQueryTest {
    private lateinit var ctx: Context
    private val today = LocalDate.of(2026, 12, 24)

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
    }

    private fun food(id: Long, date: String, text: String, kcal: Int, protein: Int, planned: Boolean = false) =
        Food(id = id, date = date, text = text, kcal = kcal.toDouble(), protein = protein.toDouble(), carbs = 20.0, fat = 10.0, meal = "lunch", planned = planned)

    private fun workout(id: Long, date: String, desc: String) = Workout(
        id = id, date = date, startTs = LocalDate.parse(date).toEpochDay(), name = "Gym", type = "Strength",
        durationMin = 45, distanceKm = 0.0, kcal = 220.0, avgHr = 0.0, description = desc, source = "manual"
    )

    private fun ask(
        input: String,
        foods: List<Food> = emptyList(), workouts: List<Workout> = emptyList(),
        sets: Map<Long, List<WorkoutSet>> = emptyMap(), waterToday: Int = 0, waterGoal: Int = 0,
        water: List<WaterEntry> = emptyList()
    ): String? = runBlocking {
        answer(ctx, input, foods, workouts, sets, waterToday, waterGoal, today, water)
    }

    @Test
    fun lastEatenIgnoresPlannedEntriesAndUsesNewestEatenDate() {
        val foods = listOf(
            food(1, "2026-12-10", "Pizza Margherita", 800, 30),
            food(2, "2026-12-23", "Pizza Margherita", 850, 32, planned = true),
            food(3, "2026-12-23", "Apple", 80, 0)
        )
        val answer = ask("When did I last eat pizza?", foods = foods)!!
        assertTrue(answer.contains("Pizza Margherita"))
        assertTrue(answer.contains("2026-12-10"))
        assertTrue(answer.contains("800 kcal"))
        assertTrue(answer.contains("30 g protein"))
        // German pattern is routed too (answer text follows the app language).
        val de = ask("Wann habe ich zuletzt Pizza gegessen?", foods = foods)!!
        assertTrue(de.contains("Pizza Margherita"))
        assertTrue(de.contains("2026-12-10"))
    }

    @Test
    fun lastEatenHandlesMissingFoodAndEmptyTarget() {
        // No matching food: the question may be about a workout or something else, so the coach answers.
        assertNull(ask("When did I last eat sushi?", foods = listOf(food(1, "2026-12-10", "Pizza", 800, 30))))
        val ask = ask("When did I last eat?")!!
        assertTrue(ask.contains("Which food", ignoreCase = true) || ask.contains("Welches", ignoreCase = true))
    }

    @Test
    fun exerciseTrendUsesStructuredSetsAndDescriptionFallback() {
        val w1 = workout(1, "2026-12-01", "Bench Press: 80x8")
        val w2 = workout(2, "2026-12-08", "Bench Press: 85x6, 80x6")
        val sets = mapOf(
            1L to listOf(WorkoutSet(1, 1, "Bench Press", 0, 0, 80.0, 8)),
            2L to listOf(
                WorkoutSet(2, 2, "Bench Press", 0, 0, 85.0, 6),
                WorkoutSet(3, 2, "Bench Press", 0, 1, 80.0, 6)
            )
        )
        val en = ask("How is my bench press trending?", workouts = listOf(w1, w2), sets = sets)!!
        assertTrue(en.contains("Bench Press"))
        assertTrue(en.contains("2 sessions"))
        assertTrue(en.contains("2026-12-08"))
        assertTrue(en.contains("102 kg")) // best e1RM: 85x6 = 102
        val deSets = mapOf(
            1L to listOf(WorkoutSet(1, 1, "Bankdrücken", 0, 0, 80.0, 8)),
            2L to listOf(WorkoutSet(2, 2, "Bankdrücken", 0, 0, 85.0, 6))
        )
        val de = ask("Wie entwickelt sich mein Bankdrücken?", workouts = listOf(w1, w2), sets = deSets)!!
        assertTrue(de.contains("Bankdrücken"))
        assertTrue(de.contains("102 kg"))
        val fallback = ask("How is my bench press trending?", workouts = listOf(w1, w2))!!
        assertTrue(fallback.contains("102 kg"))
        // Unknown exercise target (e.g. "Schlaf"): not an exercise question, let the coach answer.
        assertNull(ask("How is my deadlift trending?", workouts = listOf(w1)))
        assertNull(ask("Wann habe ich zuletzt trainiert?"))
        assertNull(ask("Wie entwickelt sich mein Schlaf?"))
    }

    @Test
    fun bodyweightTrendUsesReps() {
        val w1 = workout(1, "2026-12-01", "Pull-up: x10, x8")
        val w2 = workout(2, "2026-12-08", "Pull-up: x12, x9")
        val answer = ask("How is my pull-up trending?", workouts = listOf(w1, w2), sets = emptyMap())!!
        assertTrue(answer.contains("Pull-up"))
        assertTrue(answer.contains("12 reps"))
        assertTrue(answer.contains("Best set"))
    }

    @Test
    fun waterWorkoutsAndYesterdayAnswers() {
        val water = ask("Water today", waterToday = 1500, waterGoal = 3000)!!
        assertTrue(water.contains("1500 of 3000 ml"))
        assertTrue(water.contains("50%"))
        val waterNoGoal = ask("Wasser heute", waterToday = 700, waterGoal = 0)!!
        assertTrue(waterNoGoal.contains("700 ml"))
        val waterNoGoalEn = ask("How much water today?", waterToday = 700, waterGoal = 0)!!
        assertTrue(waterNoGoalEn.contains("700 ml"))

        val workouts = listOf(
            workout(1, "2026-12-20", "Run"), // previous week
            workout(2, "2026-12-21", "Push"), // Monday of this week
            workout(3, "2026-12-24", "Pull")
        )
        val week = ask("workouts this week", workouts = workouts)!!
        assertTrue(week.contains("2 workouts"))
        assertTrue(week.contains("90 minutes"))
        val weekDe = ask("Training diese Woche", workouts = workouts)!!
        assertTrue(weekDe.contains("2 workouts"))

        val foods = listOf(
            food(1, "2026-12-23", "Oats", 350, 12),
            food(2, "2026-12-23", "Chicken", 500, 45),
            food(3, "2026-12-23", "Planned Cake", 400, 5, planned = true),
            food(4, "2026-12-24", "Today Food", 600, 30)
        )
        val yesterday = ask("What did I eat yesterday?", foods = foods)!!
        assertTrue(yesterday.contains("850 kcal"))
        assertTrue(yesterday.contains("57 g protein"))
        assertTrue(yesterday.contains("2 entries"))
        assertTrue(yesterday.contains("Oats"))
        assertTrue(!yesterday.contains("Planned Cake"))
        val yesterdayDe = ask("Was habe ich gestern gegessen?", foods = foods)!!
        assertTrue(yesterdayDe.contains("850 kcal"))
        val empty = ask("What did I eat yesterday?", foods = emptyList())!!
        assertTrue(empty.contains("no eaten entries") || empty.contains("keine gegessenen"))
    }

    @Test
    fun lastDrinkQuestionAnswersWaterInsteadOfFood() {
        val water = listOf(
            WaterEntry(id = 1, date = "2026-12-23", amountMl = 500, ts = 1L),
            WaterEntry(id = 2, date = "2026-12-24", amountMl = 250, ts = 2L)
        )
        val en = ask("When did I last drink water?", water = water)!!
        assertTrue(en.contains("250 ml"))
        assertTrue(en.contains("2026-12-24"))
        val none = ask("When did I last drink water?")!!
        assertTrue(none.contains("No water logged") || none.contains("kein Wasser"))
        val de = ask("Wann habe ich zuletzt Wasser getrunken?", water = water)!!
        assertTrue(de.contains("250 ml"))
        assertTrue(de.contains("2026-12-24"))
    }

    @Test
    fun unrelatedQuestionsReturnNull() {
        assertNull(ask("How are you today?"))
        assertNull(ask("Plan my day"))
        assertNull(ask(""))
    }
}
