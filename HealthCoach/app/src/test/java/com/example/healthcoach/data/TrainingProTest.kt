package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** Training 2.0 logic: goals, warm-up sets, muscle recovery, habits, AI plan parser and analysis facts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class TrainingProTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun workout(id: Long, date: String, name: String = "Push", ts: Long = 0L) = Workout(
        id = id, date = date, startTs = ts, name = name, type = "Workout", durationMin = 45,
        distanceKm = 0.0, kcal = 300.0, avgHr = 0.0, description = "", source = "manual"
    )

    private fun setsFor(workoutId: Long, index: Int, exercise: String, vararg pairs: Pair<Double, Int>) =
        pairs.mapIndexed { i, (w, r) ->
            WorkoutSet(workoutId = workoutId, exercise = exercise, exerciseIndex = index, setIndex = i, weightKg = w, reps = r)
        }

    private fun sets(workoutId: Long, exercise: String, vararg pairs: Pair<Double, Int>) =
        setsFor(workoutId, 0, exercise, *pairs)

    @Test
    fun exerciseGoalsRoundTripAndReplaceCaseInsensitive() {
        val t = Tokens(ctx)
        assertTrue(ExerciseGoals.load(t).isEmpty())
        var goals = ExerciseGoals.load(t)
        goals = ExerciseGoals.withGoal(goals, ExerciseGoal("Bench Press", 80.0, 8, 4))
        goals = ExerciseGoals.withGoal(goals, ExerciseGoal("bench press", 82.5, 6, 4))
        goals = ExerciseGoals.withGoal(goals, ExerciseGoal("Pull-up", 0.0, 12, 3))
        goals = ExerciseGoals.withGoal(goals, ExerciseGoal("  ", 50.0, 5, 5))
        goals = ExerciseGoals.withGoal(goals, ExerciseGoal("Squat", 9999.0, 500, 0))
        assertEquals(3, goals.size)
        assertEquals(82.5, goals.getValue("bench press").weightKg, 0.001)
        assertEquals(100, goals.getValue("squat").reps) // clamped
        assertEquals(1, goals.getValue("squat").sets)
        assertEquals(500.0, goals.getValue("squat").weightKg, 0.001)
        ExerciseGoals.save(t, goals)
        val loaded = ExerciseGoals.load(Tokens(ctx))
        assertEquals(3, loaded.size)
        assertEquals(82.5, loaded.getValue("bench press").weightKg, 0.001)
        assertEquals(12, loaded.getValue("pull-up").reps)
        val removes = ExerciseGoals.without(loaded, "BENCH PRESS")
        assertFalse(removes.containsKey("bench press"))
        assertEquals(2, removes.size)
        // Broken JSON falls back to an empty map instead of crashing.
        t.put(ExerciseGoals.KEY, "{not json")
        assertTrue(ExerciseGoals.load(t).isEmpty())
    }

    @Test
    fun exerciseGoalProgressChecksSetsRepsAndWeight() {
        val w = workout(1, "2026-12-20")
        val rows = setsFor(1, 0, "Bench Press", 80.0 to 8, 80.0 to 8) + setsFor(1, 1, "Pull-up", 0.0 to 10)
        val progress = ExerciseStats.build(listOf(w), mapOf(1L to rows))
        val bench = progress.exercises.first { it.name == "Bench Press" }
        val pull = progress.exercises.first { it.name == "Pull-up" }
        val goal = ExerciseGoal("Bench Press", 100.0, 8, 4)
        // 2 sets at 80 x 8 vs 4 x 8 @ 100 kg: each set gives 80/100 x 8/8 = 0.8, sum 1.6 / 4 sets = 40 %.
        assertEquals(0.40f, ExerciseGoals.progress(goal, bench), 0.01f)
        assertEquals(0.0f, ExerciseGoals.progress(goal, null), 0.0001f)
        // 2 x 8 @ 80 kg is complete for a 2 x 8 @ 80 kg goal, but not for 4 sets.
        assertEquals(1.0f, ExerciseGoals.progress(ExerciseGoal("Bench Press", 80.0, 8, 2), bench), 0.0001f)
        assertEquals(0.5f, ExerciseGoals.progress(ExerciseGoal("Bench Press", 80.0, 8, 4), bench), 0.0001f)
        // Bodyweight goal: one set of 10 reps gives 10/12 of one set out of 3 required sets.
        assertEquals((10f / 12f) / 3f, ExerciseGoals.progress(ExerciseGoal("Pull-up", 0.0, 12, 3), pull), 0.01f)
        assertEquals("4 × 8 @ 100 kg", ExerciseGoals.summary(goal))
        assertEquals("3 × 12", ExerciseGoals.summary(ExerciseGoal("Pull-up", 0.0, 12, 3)))
        // lb display converts the stored kg weight.
        assertEquals("4 × 8 @ 220.5 lb", ExerciseGoals.summary(ExerciseGoal("Bench Press", 100.0, 8, 4), "lb"))
    }

    @Test
    fun warmupSetsRampRoundsDownAndHandlesLightLoads() {
        val heavy = warmupSets(100.0)
        assertEquals(listOf(40.0 to 8, 60.0 to 5, 80.0 to 3), heavy.map { it.weightKg to it.reps })
        val medium = warmupSets(50.0)
        assertEquals(listOf(25.0 to 8, 37.5 to 5), medium.map { it.weightKg to it.reps })
        assertTrue(warmupSets(20.0).isEmpty())
        assertTrue(warmupSets(0.0).isEmpty())
        val light = warmupSets(22.5)
        assertTrue(light.isNotEmpty())
        assertTrue(light.all { it.weightKg > 0 && it.weightKg < 22.5 })
        val lb = warmupSets(100.0, "lb")
        assertTrue(lb.isNotEmpty() && lb.all { it.weightKg < 100.0 && it.weightKg > 0 })
        // Rounding: every warm-up weight is a 2.5 kg step in kg mode.
        assertTrue(warmupSets(87.5).all { kotlin.math.abs(it.weightKg / 2.5 - Math.round(it.weightKg / 2.5)) < 0.001 })
    }

    @Test
    fun muscleRecoveryClassifiesByHoursAndCountsRecentSets() {
        val zone = ZoneId.of("Europe/Berlin")
        val now = LocalDate.of(2026, 12, 28).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        val hour = 3_600_000L
        val wChest = workout(1, "2026-12-28", "Push", now - 10 * hour)
        val wLegs = workout(2, "2026-12-27", "Legs", now - 30 * hour)
        val wBack = workout(3, "2026-12-26", "Pull", now - 60 * hour)
        val rows = sets(1, "Bench Press", 80.0 to 8, 80.0 to 8, 80.0 to 8)
            .map { it.copy(warmup = it.setIndex == 0) } // one warm-up set does not count
            .plus(sets(2, "Squat", 120.0 to 5, 120.0 to 5))
            .plus(sets(3, "Barbell Row", 70.0 to 8, 70.0 to 8))
        val rec = muscleRecovery(listOf(wChest, wLegs, wBack), mapOf(1L to rows.filter { it.workoutId == 1L }, 2L to rows.filter { it.workoutId == 2L }, 3L to rows.filter { it.workoutId == 3L }), now, zone = zone)
            .associateBy { it.group }
        val chest = rec.getValue(MuscleGroup.CHEST)
        assertEquals(RecoveryStatus.SORE, chest.status)
        assertEquals(2, chest.setsLast24h) // warm-up excluded
        assertEquals(38.0, chest.hoursUntilReady, 0.01)
        val legs = rec.getValue(MuscleGroup.LEGS)
        assertEquals(RecoveryStatus.RECOVERING, legs.status)
        assertEquals(18.0, legs.hoursUntilReady, 0.01)
        assertEquals(RecoveryStatus.READY, rec.getValue(MuscleGroup.BACK).status)
        val arms = rec.getValue(MuscleGroup.ARMS)
        assertEquals(RecoveryStatus.READY, arms.status)
        assertNull(arms.lastTrainedMs)
        assertEquals(0.0, arms.hoursUntilReady, 0.0)
    }

    @Test
    fun trainingHabitsCountsGridStreakAndGoalWeeks() {
        val today = LocalDate.of(2026, 12, 28) // Monday
        val workouts = listOf(
            workout(1, "2026-12-15"),
            workout(2, "2026-12-22"),
            workout(3, "2026-12-23"),
            workout(4, "2026-12-24"),
            workout(5, "2026-12-28")
        )
        val thisWeekRows = sets(5, "Bench Press", 80.0 to 8, 80.0 to 8).map { it.copy(warmup = it.setIndex == 1) }
        val habits = trainingHabits(workouts, mapOf(5L to thisWeekRows), today, weekGoal = 2)
        assertEquals(1, habits.weekSessions)
        assertEquals(2, habits.weekGoal)
        assertEquals(1, habits.weekSets)
        assertEquals(640, habits.weekVolumeKg)
        assertEquals(3, habits.streakWeeks)
        assertEquals(3, habits.longestStreakWeeks)
        assertEquals(1.25, habits.avgPerWeek4, 0.001)
        assertEquals(1, habits.weeksGoalMet)
        assertEquals(8, habits.weeksInGrid)
        assertEquals(8, habits.grid.size)
        assertTrue(habits.grid.all { it.size == 7 })
        assertTrue(habits.grid.last()[0]) // Monday this week
        assertEquals(3, habits.grid[habits.grid.lastIndex - 1].count { it })
        assertFalse(habits.goalMetThisWeek)
        assertEquals(DayOfWeek.TUESDAY, habits.bestWeekday)
        assertEquals(0, habits.lastTrainedDaysAgo)
        assertEquals(5, habits.totalSessions)
        assertEquals(5, habits.activeDays)
        // Future days are never marked.
        assertFalse(habits.grid.last().drop(1).any { it })
    }

    @Test
    fun parsePlanDaysUnderstandsShortNamesNumbersAndDaily() {
        assertEquals(setOf(1, 4), parsePlanDays("Mo, Do"))
        assertEquals(setOf(1, 4), parsePlanDays("1,4"))
        assertEquals(setOf(2, 6), parsePlanDays("Tuesday / Saturday"))
        assertEquals(setOf(1, 3, 5), parsePlanDays("Montag, Mittwoch und Freitag"))
        assertEquals((1..7).toSet(), parsePlanDays("täglich"))
        assertEquals(emptySet<Int>(), parsePlanDays(""))
    }

    @Test
    fun parseAiPlanHandlesRequestedFormatMarkdownAndDayLines() {
        val text = """
            Here is your plan:
            ROUTINE: Push | Mo, Do
            Bench Press: 4x8 @ 60kg
            Incline Dumbbell Press: 3x10 @ 22,5 kg
            Pull-up: x8
            This line is not an exercise.

            ## Legs (Tue, Sat)
            - Squat: 5x5 @ 100 kg
            - Romanian Deadlift: 3x10 @ 80kg
            - Calf Raise: 60x12
            Viel Erfolg!
            ROUTINE: Oberkörper
            Tage: Montag und Freitag
            Lat Pulldown: 3x12 @ 45kg
            ROUTINE: Empty
        """.trimIndent()
        val plan = parseAiPlan(text)
        assertEquals(3, plan.size)

        val push = plan[0]
        assertEquals("Push", push.name)
        assertEquals(setOf(1, 4), push.days)
        val pushLines = push.items.lines()
        assertEquals(3, pushLines.size)
        assertEquals("Bench Press: 60x8, 60x8, 60x8, 60x8", pushLines[0])
        assertEquals("Incline Dumbbell Press: 22.5x10, 22.5x10, 22.5x10", pushLines[1])
        assertEquals("Pull-up: x8", pushLines[2])
        assertEquals(3, push.exerciseCount)

        val legs = plan[1]
        assertEquals("Legs", legs.name)
        assertEquals(setOf(2, 6), legs.days)
        assertEquals("Squat: 100x5, 100x5, 100x5, 100x5, 100x5", legs.items.lines()[0])
        assertEquals("Calf Raise: 60x12", legs.items.lines()[2])

        val upper = plan[2]
        assertEquals("Oberkörper", upper.name)
        assertEquals(setOf(1, 5), upper.days)
        assertEquals("Lat Pulldown: 45x12, 45x12, 45x12", upper.items.lines().single())
    }

    @Test
    fun parsePlanExerciseLineSkipsNotesAndClampsSets() {
        assertNull(parsePlanExerciseLine("Tage: Mo, Do"))
        assertNull(parsePlanExerciseLine("Bench Press: heavy"))
        assertNull(parsePlanExerciseLine("no colon here"))
        assertEquals("Bench Press: 60x8, 60x8", parsePlanExerciseLine("Bench Press: 2x8 @ 60 kg"))
        // More than 10 sets are capped at 10.
        val many = parsePlanExerciseLine("Squat: " + List(12) { "60x5" }.joinToString(", "))
        assertNotNull(many)
        assertEquals(10, many!!.substringAfter(": ").split(", ").size)
        // A count above 10 with @ is treated as a normal weight x reps set, not as 20 sets.
        assertEquals("Squat: 20x5", parsePlanExerciseLine("Squat: 20x5 @ 100kg"))
        // Plain weight x reps with spaces is a single set.
        assertEquals("Bench Press: 60x5", parsePlanExerciseLine("Bench Press: 60 x 5"))
        // Rep ranges use the midpoint; bodyweight ranges become bodyweight sets.
        assertEquals("Bench Press: 60x10, 60x10, 60x10", parsePlanExerciseLine("Bench Press: 3x8-12 @ 60kg"))
        assertEquals("Pull-up: x10, x10, x10", parsePlanExerciseLine("Pull-up: 3x8–12"))
    }

    @Test
    fun parseAiPlanKeepsAllNormalExercisesAndSetWordings() {
        val text = """
            ROUTINE: Push | Mo, Do
            Bankdrücken: 4 Sätze x 8-12 @ 60 kg
            Schulterdrücken: 3 x 8-12 @ 30 kg
            Latzug: 3x10
            Seitheben
            Trizepsdrücken: 3 Sätze × 12 Wdh.
            Bankdrücken 3x8
            - Fühl dich gut.
        """.trimIndent()
        val plan = parseAiPlan(text)
        assertEquals(1, plan.size)
        val lines = plan.single().items.lines()
        assertEquals(6, lines.size)
        assertEquals("Bankdrücken: 60x10, 60x10, 60x10, 60x10", lines[0])
        assertEquals("Schulterdrücken: 30x10, 30x10, 30x10", lines[1])
        assertEquals("Latzug: x10, x10, x10", lines[2])
        assertEquals("Seitheben", lines[3])
        assertEquals("Trizepsdrücken: x12, x12, x12", lines[4])
        assertEquals("Bankdrücken: x8, x8, x8", lines[5])
        assertEquals(
            listOf("Bankdrücken", "Schulterdrücken", "Latzug", "Seitheben", "Trizepsdrücken", "Bankdrücken"),
            routineExerciseNames(plan.single().items)
        )
    }

    @Test
    fun aiPlanPromptsContainRequestFormatAndLanguage() {
        val req = AiPlanRequest("Build muscle", 4, "Push / Pull / Legs", "Gym", "shoulder pain on incline")
        val prompt = aiPlanPrompt(req, "German")
        assertTrue(prompt.contains("exactly 4 training day"))
        assertTrue(prompt.contains("Build muscle"))
        assertTrue(prompt.contains("Push / Pull / Legs"))
        assertTrue(prompt.contains("shoulder pain on incline"))
        assertTrue(prompt.contains("German"))
        assertTrue(prompt.contains("include ALL of them"))
        assertTrue(aiPlanSystemPrompt("German").contains("never omit, rename or replace"))
        val sys = aiPlanSystemPrompt("German")
        assertTrue(sys.contains("ROUTINE:"))
        assertTrue(sys.contains("Mo, Di, Mi, Do, Fr, Sa, So"))
        assertTrue(sys.contains("English exercise names"))
    }

    @Test
    fun trainingAnalysisFactsIncludeWorkoutsBalanceRecoveryAndGoals() {
        val today = LocalDate.of(2026, 12, 28)
        val w1 = workout(1, "2026-12-27", "Push")
        val w2 = workout(2, "2026-12-24", "Legs")
        val rows = mapOf(
            1L to sets(1, "Bench Press", 80.0 to 8, 80.0 to 8),
            2L to sets(2, "Squat", 100.0 to 5, 100.0 to 5)
        )
        val goals = ExerciseGoals.withGoal(emptyMap(), ExerciseGoal("Bench Press", 100.0, 8, 4))
        val facts = trainingAnalysisFacts(listOf(w1, w2), rows, today = today, goals = goals)
        assertTrue(facts.contains("Date: 2026-12-28"))
        assertTrue(facts.contains("Last 28 days: 2 sessions"))
        assertTrue(facts.contains("Muscle balance this week"))
        assertTrue(facts.contains("Recovery (48 h rule)"))
        assertTrue(facts.contains("Best lifts (estimated 1RM)"))
        assertTrue(facts.contains("Bench Press"))
        assertTrue(facts.contains("Exercise goals"))
        assertTrue(facts.contains("progress 40%"))
        val prompt = trainingAnalysisPrompt(facts, "German")
        assertTrue(prompt.contains("TRAINING FACTS"))
        assertTrue(prompt.contains("German"))
        assertTrue(trainingAnalysisSystemPrompt("German").contains("German"))
    }
}
