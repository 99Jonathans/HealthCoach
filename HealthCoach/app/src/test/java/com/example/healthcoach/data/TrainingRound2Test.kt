package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.R
import com.example.healthcoach.ui.SetEditorExercise
import com.example.healthcoach.ui.SetEditorSet
import com.example.healthcoach.ui.setEditorRpeInvalid
import com.example.healthcoach.ui.setEditorFromExercises
import com.example.healthcoach.ui.setEditorFromText
import com.example.healthcoach.ui.setEditorRepsInvalid
import com.example.healthcoach.ui.setEditorToText
import com.example.healthcoach.ui.setEditorWeightInvalid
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Round 2 training fixes: RPE/warm-up metadata, goals, muscle balance, imports, timers and hints. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class TrainingRound2Test {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
    }

    private fun workout(id: Long, date: String, name: String = "Gym", ts: Long = id * 1000L) = Workout(
        id = id, date = date, startTs = ts, name = name, type = "WeightTraining", durationMin = 45,
        distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual"
    )

    private fun sets(workoutId: Long, exercise: String, vararg pairs: Pair<Double, Int>, rpe: Double? = null, warmup: Boolean = false) =
        pairs.mapIndexed { i, (w, r) ->
            WorkoutSet(
                workoutId = workoutId, exercise = exercise, exerciseIndex = 0, setIndex = i,
                weightKg = w, reps = r, rpe = rpe, warmup = warmup
            )
        }

    @Test
    fun setMetaTextParsesBackRpeAndWarmup() {
        val parsed = ExerciseStats.parseSets("60x8 @8 W, 80x8 @8.5, x10 @7 W, 70x6")
        assertEquals(4, parsed.size)
        assertEquals(SetEntry(60.0, 8, 8.0, true), parsed[0])
        assertEquals(SetEntry(80.0, 8, 8.5, false), parsed[1])
        assertEquals(SetEntry(0.0, 10, 7.0, true), parsed[2])
        assertEquals(SetEntry(70.0, 6, null, false), parsed[3])
        // Invalid RPE values are not stored but never break the set itself.
        assertEquals(SetEntry(80.0, 8, null, false), ExerciseStats.parseSets("80x8 @7.3").single())
        assertEquals("60x8 @8 W", formatSet(SetEntry(60.0, 8, 8.0, true)))
        assertEquals("x10", formatSet(SetEntry(0.0, 10)))
        // Round trip through the description helpers keeps RPE and warm-up flags.
        val ex = listOf(WorkoutExercise("Bench Press", listOf(SetEntry(80.0, 8, 8.5, false), SetEntry(60.0, 8, 7.0, true))))
        val text = exercisesToDescription(ex)
        assertEquals("Bench Press: 80x8 @8.5, 60x8 @7 W", text)
        assertEquals(ex, exercisesFromDescription(text))
    }

    @Test
    fun setEditorKeepsMetaFlagsAndFlagsInvalidInput() {
        val exercises = listOf(
            WorkoutExercise("Squat", listOf(SetEntry(100.0, 5, 8.5, false), SetEntry(60.0, 8, null, true)))
        )
        val editor = setEditorFromExercises(exercises)
        assertEquals("8.5", editor.single().sets[0].rpe)
        assertFalse(editor.single().sets[0].warmup)
        assertTrue(editor.single().sets[1].warmup)
        assertEquals(exercises, exercisesFromDescription(setEditorToText(editor)))
        assertEquals(exercises, exercisesFromDescription(setEditorToText(setEditorFromText(setEditorToText(editor)))))

        val bad = SetEditorSet("600", "8", "7.3", false)
        assertTrue(setEditorRpeInvalid(bad))
        assertTrue(setEditorWeightInvalid(bad))
        assertFalse(setEditorRepsInvalid(bad))
        assertTrue(setEditorRepsInvalid(SetEditorSet("80", "1001", "", false)))
        assertFalse(setEditorRpeInvalid(SetEditorSet("80", "8", "8.5", false)))
        assertFalse(setEditorRpeInvalid(SetEditorSet("80", "8", "", false)))
        assertFalse(setEditorWeightInvalid(SetEditorSet("82,5", "8", "", false)))
        assertEquals(emptyList<SetEditorExercise>(), setEditorFromText("Push day"))
    }

    @Test
    fun goalsRequireSetsRepsAndWeight() {
        val w1 = workout(1, "2026-12-01")
        val w2 = workout(2, "2026-12-08")
        val rows = mapOf(
            1L to sets(1, "Bench Press", 80.0 to 1), // one heavy single must never be 100 %
            2L to sets(2, "Bench Press", 80.0 to 8, 80.0 to 8, 80.0 to 8, 80.0 to 8)
        )
        val history = ExerciseStats.build(listOf(w1, w2), rows).exercises.first { it.name == "Bench Press" }
        val goal = ExerciseGoal("Bench Press", 80.0, 8, 4)
        assertEquals(1.0f, ExerciseGoals.progress(goal, history), 0.0001f)
        val single = ExerciseStats.build(listOf(w1), mapOf(1L to rows.getValue(1L))).exercises.single()
        // One single at the goal weight: one rep out of 8 = 1/8 set credit, divided by 4 goal sets.
        assertEquals(0.03125f, ExerciseGoals.progress(ExerciseGoal("Bench Press", 80.0, 8, 4), single), 0.0005f)
        // Partial: only 2 of 4 sets at the goal weight and reps -> 50 %.
        val half = ExerciseStats.build(
            listOf(w2), mapOf(2L to sets(2, "Bench Press", 80.0 to 8, 80.0 to 8))
        ).exercises.single()
        assertEquals(0.5f, ExerciseGoals.progress(goal, half), 0.0001f)
        // Bodyweight goals use sets x reps as well.
        val pull = ExerciseStats.build(
            listOf(w2), mapOf(2L to sets(2, "Pull-up", 0.0 to 12, 0.0 to 12, 0.0 to 12))
        ).exercises.single()
        assertEquals(1.0f, ExerciseGoals.progress(ExerciseGoal("Pull-up", 0.0, 12, 3), pull), 0.0001f)
        assertEquals(0.5f, ExerciseGoals.progress(ExerciseGoal("Pull-up", 0.0, 12, 6), pull), 0.0001f)
    }

    @Test
    fun oneRepMaxSupportsEpleyAndBrzycki() {
        assertEquals(100.0, oneRepMax(100.0, 1, OneRmFormula.EPLEY), 0.001)
        assertEquals(100.0 * (1 + 8 / 30.0), oneRepMax(100.0, 8, OneRmFormula.EPLEY), 0.001)
        assertEquals(100.0 * 36.0 / 29.0, oneRepMax(100.0, 8, OneRmFormula.BRZYCKI), 0.001)
        assertEquals(0.0, oneRepMax(100.0, 37, OneRmFormula.BRZYCKI), 0.001)
        assertEquals(0.0, oneRepMax(0.0, 8), 0.001)
        assertEquals(0.0, oneRepMax(100.0, 0), 0.001)
    }

    @Test
    fun muscleBalanceMapsTrickyNamesAndCountsEverySetOnce() {
        assertEquals(listOf(MuscleGroup.ARMS), muscleGroupsFor("Incline Dumbbell Curl"))
        assertEquals(listOf(MuscleGroup.ARMS), muscleGroupsFor("Incline DB Curl"))
        assertEquals(listOf(MuscleGroup.BACK), muscleGroupsFor("Incline Dumbbell Row"))
        assertEquals(listOf(MuscleGroup.CHEST), muscleGroupsFor("Incline Dumbbell Press"))
        assertEquals(listOf(MuscleGroup.LEGS), muscleGroupsFor("Nordic Curl"))
        assertEquals(listOf(MuscleGroup.LEGS), muscleGroupsFor("Hamstring Curl"))
        assertEquals(listOf(MuscleGroup.LEGS), muscleGroupsFor("Beinbeuger"))
        assertEquals(listOf(MuscleGroup.BACK, MuscleGroup.LEGS), muscleGroupsFor("RDL"))
        assertEquals(listOf(MuscleGroup.BACK, MuscleGroup.LEGS), muscleGroupsFor("Good Morning"))
        assertEquals(listOf(MuscleGroup.LEGS), muscleGroupsFor("Kettlebell Swing"))
        assertEquals(listOf(MuscleGroup.BACK, MuscleGroup.ARMS), muscleGroupsFor("Farmer's Walk"))
        assertEquals(listOf(MuscleGroup.SHOULDERS), muscleGroupsFor("Landmine Press"))
        assertEquals(listOf(MuscleGroup.SHOULDERS), muscleGroupsFor("Nackendrücken"))
        assertEquals(listOf(MuscleGroup.SHOULDERS), muscleGroupsFor("Seitenheben"))
        assertTrue(muscleGroupsFor("Rowing").isEmpty())
        assertTrue(muscleGroupsFor("Rowing Machine").isEmpty())
        assertTrue(muscleGroupsFor("Indoor Rowing").isEmpty())

        val today = LocalDate.of(2026, 12, 23) // Wednesday
        val rows = mapOf(
            1L to (
                sets(1, "Dips", 0.0 to 8, 0.0 to 8, 0.0 to 8) +
                    sets(1, "Bench Press", 80.0 to 8, 80.0 to 8).map { it.copy(exerciseIndex = 1) } +
                    sets(1, "Sled Push", 50.0 to 5, 50.0 to 5).map { it.copy(exerciseIndex = 2) }
                )
        )
        val balance = weeklyMuscleBalance(listOf(workout(1, "2026-12-22")), rows, today)
        // 3 dips + 2 bench + 2 sled sets = 7 unique sets (dips count for chest and arms, but once in total).
        assertEquals(7, balance.totalSets)
        assertEquals(3 + 2, balance.groups.first { it.group == MuscleGroup.CHEST }.sets)
        assertEquals(3, balance.groups.first { it.group == MuscleGroup.ARMS }.sets)
        assertEquals(7.0 / 6.0, balance.averageSets, 0.001)
        assertEquals(listOf("Sled Push"), balance.unmapped)
    }

    @Test
    fun stalledLiftsIgnoreWarmupSets() {
        val workouts = (1..3).map { i -> workout(i.toLong(), "2026-12-0$i") }
        val rows = workouts.associate { w ->
            w.id to (
                sets(w.id, "Bench Press", 80.0 to 8) +
                    sets(w.id, "Bench Press", 95.0 to 5, warmup = true).map { it.copy(setIndex = 1) }
                )
        }
        val stalls = stalledLifts(workouts, rows)
        assertEquals(listOf("Bench Press"), stalls.map { it.exercise })
        assertEquals(80.0 * (1 + 8 / 30.0), stalls.single().latestE1Rm, 0.001)
    }

    @Test
    fun routineNotesDoNotBecomeEmptyExercises() {
        val items = "Push\nBeine\nOberkörper\nRPE 8\nPlank\nPull-ups\nBankdrücken: 60x8"
        val names = routineToLiveExercises(items).map { it.name }
        assertEquals(listOf("Plank", "Pull-ups", "Bankdrücken"), names)
        assertTrue(routineToLiveExercises("Push\nBeine").isEmpty())
        assertFalse(looksLikeExerciseName("Push"))
        assertTrue(looksLikeExerciseName("Klimmzüge"))
    }

    @Test
    fun liveDurationIsAlwaysPlausible() {
        assertEquals(1, liveWorkoutMinutes(0L, 0L))
        assertEquals(1, liveWorkoutMinutes(1000L, 60_000L))
        assertEquals(2, liveWorkoutMinutes(0L, 90_000L))
        assertEquals(45, liveWorkoutMinutes(0L, 45 * 60_000L))
        // A session left open for days is capped at 24 hours instead of thousands of minutes.
        assertEquals(1440, liveWorkoutMinutes(0L, 5 * 24 * 60 * 60_000L))
        assertEquals(20, liveWorkoutMinutes(0L, 30 * 60_000L, maxMinutes = 20))
    }

    @Test
    fun plateCalculatorSupportsCustomBarAndPlates() {
        assertEquals(listOf(25.0, 15.0), platesPerSide(100.0, 20.0, DEFAULT_PLATES_KG).first)
        assertEquals(0.0, platesPerSide(100.0, 20.0, DEFAULT_PLATES_KG).second, 0.001)
        val (plates, left) = platesPerSide(55.0, 20.0, listOf(20.0, 10.0))
        assertEquals(listOf(10.0), plates)
        assertEquals(7.5, left, 0.001)
        assertEquals(emptyList<Double>(), platesPerSide(15.0, 20.0).first)
        // 100 lb with a 20 kg bar: (45.359 - 20) / 2 = 12.68 kg per side -> 10 + 2.5, rest 0.18 kg.
        val lb = platesPerSide(100.0 * 0.45359237, 20.0, DEFAULT_PLATES_KG)
        assertEquals(listOf(10.0, 2.5), lb.first)
    }

    @Test
    fun progressionHintUsesRpeAndUnit() {
        fun history(vararg rpe: Double?): ExerciseHistory {
            val rows = sets(1, "Bench Press", 80.0 to 10, 80.0 to 10).mapIndexed { i, s -> s.copy(rpe = rpe.getOrNull(i)) }
            return ExerciseStats.build(listOf(workout(1, "2026-12-20")), mapOf(1L to rows)).exercises.single()
        }
        val today = "2026-12-21"
        // No RPE, 10 reps -> increase weight as before.
        assertEquals(
            ctx.getString(R.string.ex_suggest_increase, 10, "82.5", "kg"),
            ExerciseStats.suggest(ctx, history(null, null), "kg", today)
        )
        // Easy sets (RPE 7) allow an early increase even with fewer reps.
        val easyRows = sets(1, "Bench Press", 80.0 to 6, 80.0 to 6).map { it.copy(rpe = 7.0) }
        val easy = ExerciseStats.build(listOf(workout(1, "2026-12-20")), mapOf(1L to easyRows)).exercises.single()
        assertEquals(
            ctx.getString(R.string.ex_suggest_increase, 6, "82.5", "kg"),
            ExerciseStats.suggest(ctx, easy, "kg", today)
        )
        // A grinder at RPE 10 keeps the weight instead of pushing for a new PR.
        assertEquals(
            ctx.getString(R.string.ex_suggest_keep, "80", "kg", 10),
            ExerciseStats.suggest(ctx, history(10.0, 10.0), "kg", today)
        )
        // lb output converts the suggested weight.
        assertTrue(ExerciseStats.suggest(ctx, history(null, null), "lb", today).contains("lb"))
        assertTrue(ExerciseStats.suggest(ctx, history(null, null), "lb", today).contains("181.9"))
    }

    @Test
    fun workoutSummaryTopNameIsCaseInsensitive() {
        val today = LocalDate.of(2026, 12, 18)
        val list = listOf(
            workout(1, "2026-12-10", "Push"),
            workout(2, "2026-12-11", "PUSH"),
            workout(3, "2026-12-12", "Pull")
        )
        assertEquals("Push", workoutSummary(list, today).topName)
    }

    @Test
    fun hevyCsvImportsWarmupRpeCardioAndTimeZones() {
        val instant = Instant.parse("2025-12-22T23:30:00Z")
        val local = instant.atZone(ZoneId.systemDefault()).toLocalDateTime()
        val cardio = "title,start_time,end_time,description,exercise_title,superset_id,exercise_notes,set_index,set_type,weight_kg,reps,distance_km,duration_seconds,rpe\n" +
            "\"Morning Run\",\"2025-12-22T23:30:00Z\",\"2025-12-23T00:00:00Z\",\"Easy\",\"Running\",,,0,normal,0,0,5.0,1800,\n"
        val r = CsvImporter.parseText(cardio, ctx)
        val run = r.workouts.single()
        assertEquals("Run", run.type)
        assertEquals(local.toLocalDate().toString(), run.date)
        assertEquals(instant.toEpochMilli(), run.startTs)
        assertEquals(5.0, run.distanceKm, 0.001)
        assertEquals(30, run.durationMin)
        assertTrue(run.description.contains("Running: 5 km"))

        val strength = "title,start_time,end_time,description,exercise_title,superset_id,exercise_notes,set_index,set_type,weight_kg,reps,distance_km,duration_seconds,rpe\n" +
            "\"Push\",2026-12-15T18:00:00,2026-12-15T19:00:00,,\"Bench Press\",,,0,warmup,60,8,,,7\n" +
            "\"Push\",2026-12-15T18:00:00,2026-12-15T19:00:00,,\"Bench Press\",,,1,normal,80,8,,,8.5\n"
        val w = CsvImporter.parseText(strength, ctx).workouts.single()
        assertEquals("WeightTraining", w.type)
        assertEquals(60, w.durationMin)
        assertTrue(w.description.contains("Bench Press: 60x8 @7 W, 80x8 @8.5"))
        assertTrue(w.description.contains("total volume 640 kg"))
        val ex = exercisesFromDescription(w.description).single()
        assertEquals(listOf("Bench Press"), listOf(ex.name))
        assertTrue(ex.sets[0].warmup)
        assertEquals(7.0, ex.sets[0].rpe!!, 0.001)
        assertEquals(8.5, ex.sets[1].rpe!!, 0.001)
        assertFalse(ex.sets[1].warmup)
    }

    @Test
    fun csvOffsetTimestampConvertsToLocalTime() {
        val raw = "Date,Name,Duration,Description\n2026-12-15T23:30:00+02:00,Late,45,Bench Press: 80x8\n"
        val expected = Instant.parse("2026-12-15T21:30:00Z").atZone(ZoneId.systemDefault()).toLocalDate()
        val w = CsvImporter.parseText(raw, ctx).workouts.single()
        assertEquals(expected.toString(), w.date)
        assertEquals(Instant.parse("2026-12-15T21:30:00Z").toEpochMilli(), w.startTs)
    }

    @Test
    fun jsonImportKeepsStartTimeSplitsSameNameAndDetectsSeconds() {
        val json = """[
            {"name":"Push","startTime":"2026-12-15T18:30:00Z","duration":3600,"description":"","exercises":[{"name":"Bench Press","sets":[{"weight":80,"reps":8,"rpe":8.5,"set_type":"warmup"}]}]},
            {"name":"Push","startTime":"2026-12-15T20:00:00Z","durationMin":45}
        ]""".trimIndent()
        val ws = SharedImport.parseJsonWorkouts(json)
        assertEquals(2, ws.size)
        assertTrue(ws[0].id != ws[1].id)
        assertEquals(Instant.parse("2026-12-15T18:30:00Z").toEpochMilli(), ws[0].startTs)
        assertEquals(Instant.parse("2026-12-15T20:00:00Z").toEpochMilli(), ws[1].startTs)
        assertEquals(60, ws[0].durationMin) // 3600 seconds -> 60 minutes
        assertEquals(45, ws[1].durationMin)
        assertTrue(ws[0].description.contains("Bench Press: 80x8 @8.5 W"))
        val ex = exercisesFromDescription(ws[0].description).single()
        assertTrue(ex.sets.single().warmup)
        assertEquals(8.5, ex.sets.single().rpe!!, 0.001)
        // Re-importing the same JSON gives the same ids.
        assertEquals(ws.map { it.id }, SharedImport.parseJsonWorkouts(json).map { it.id })
    }

    @Test
    fun liftOffExportKeepsCardioDistanceAndSeconds() {
        val start = Instant.parse("2026-12-15T08:00:00Z").toEpochMilli()
        val run = Workout(
            id = 9L, date = "2026-12-15", startTs = start, name = "Morning Run", type = "Run", durationMin = 30,
            distanceKm = 5.0, kcal = 0.0, avgHr = 0.0, description = "Easy", source = "manual"
        )
        val strong = CsvImporter.parseCsv(LiftOffExport.strongCsv(listOf(run), emptyMap()), ',')
        assertEquals(2, strong.size)
        assertEquals("5", strong[1][7])
        assertEquals("1800", strong[1][8])
        assertEquals("0", strong[1][5])
        assertEquals("0", strong[1][6])
        val hevy = CsvImporter.parseCsv(LiftOffExport.hevyCsv(listOf(run), emptyMap()), ',')
        assertEquals(2, hevy.size)
        assertEquals("5", hevy[1][11])
        assertEquals("1800", hevy[1][12])
        // Re-importing the cardio export keeps type, distance and length.
        val back = CsvImporter.parseText(LiftOffExport.hevyCsv(listOf(run), emptyMap()), ctx).workouts.single()
        assertEquals("Run", back.type)
        assertEquals(5.0, back.distanceKm, 0.001)
        assertEquals(30, back.durationMin)
    }

    @Test
    fun deleteRoutinePlanHelpersRestoreOrderAndWeekdays() {
        val t = Tokens(ctx)
        val r1 = Routine(1L, "Push", 0L, "Bench Press: 80x8")
        val r2 = Routine(2L, "Pull", 0L, "Row: 60x10")
        RoutinePlanner.saveOrder(t, listOf(2L, 1L))
        RoutinePlanner.saveSchedule(t, mapOf(2L to setOf(1, 4), 1L to setOf(2, 5)))
        val oldOrder = RoutinePlanner.order(t)
        val oldSchedule = RoutinePlanner.schedule(t)
        RoutinePlanner.removeRoutine(t, 2L)
        assertTrue(RoutinePlanner.order(t) == listOf(1L))
        assertFalse(RoutinePlanner.schedule(t).containsKey(2L))
        // Undo writes the captured plan back.
        RoutinePlanner.saveOrder(t, oldOrder)
        RoutinePlanner.saveSchedule(t, oldSchedule)
        assertEquals(listOf(2L, 1L), RoutinePlanner.order(t))
        assertEquals(setOf(1, 4), RoutinePlanner.schedule(t)[2L])
        val next = RoutinePlanner.nextPlanned(t, listOf(r2, r1), LocalDate.of(2026, 12, 28)) // Monday
        assertNotNull(next)
        assertEquals(LocalDate.of(2026, 12, 29), next!!.first)
        assertEquals("Push", next.second.name)
        assertNull(RoutinePlanner.nextPlanned(Tokens(ctx).also { it.put("routine_schedule", "") }, listOf(r1, r2), LocalDate.of(2026, 12, 28)))
        // order list keeps unknown ids out and appends unscheduled routines at the end.
        assertEquals(listOf("Pull", "Push"), RoutinePlanner.ordered(listOf(r1, r2), listOf(2L, 99L)).map { it.name })
    }
}
