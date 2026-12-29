package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Training 3.0: starter plans, routine estimates, live summary/PRs, insights and snapshot notes. */
class TrainingPremiumTest {
    private fun workout(
        id: Long, date: String, name: String = "Gym", ts: Long = id * 1000L,
        durationMin: Int = 45
    ) = Workout(
        id = id, date = date, startTs = ts, name = name, type = "Workout", durationMin = durationMin,
        distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual"
    )

    private fun set(
        workoutId: Long, exercise: String, weight: Double, reps: Int,
        setIndex: Int = 0, exerciseIndex: Int = 0, rpe: Double? = null, warmup: Boolean = false
    ) = WorkoutSet(
        workoutId = workoutId, exercise = exercise, exerciseIndex = exerciseIndex, setIndex = setIndex,
        weightKg = weight, reps = reps, rpe = rpe, warmup = warmup
    )

    @Test
    fun restPresetAdjustmentStaysInRange() {
        assertEquals(105 to 75, adjustedRest(90, 60, 15))
        assertEquals(120 to 115, adjustedRest(90, 85, 30))
        assertEquals(75 to 0, adjustedRest(90, 10, -15))
        // Never below zero and never above one hour.
        assertEquals(3600 to 3600, adjustedRest(3590, 3590, 120))
        val (total, remaining) = adjustedRest(60, 5, -120)
        assertTrue(remaining == 0)
        assertTrue(total in 1..3600)
    }

    @Test
    fun starterPlansCoverThreeSplitsAndBuildRoutines() {
        assertEquals(listOf("ppl3", "upper_lower", "fullbody"), STARTER_PLANS.map { it.id })
        assertEquals(listOf(3, 4, 2), STARTER_PLANS.map { it.routines.size })
        val keys = STARTER_PLANS.flatMap { p -> p.routines.map { it.nameKey } }
        assertEquals(keys.size, keys.distinct().size)
        STARTER_PLANS.forEach { plan ->
            plan.routines.forEach { r ->
                assertTrue("days of ${r.nameKey}", r.days.isNotEmpty() && r.days.all { it in 1..7 })
                val exercises = routineToLiveExercises(r.items)
                assertTrue("${r.nameKey} has exercises", exercises.size >= 4)
                assertTrue(exercises.all { it.sets.isNotEmpty() })
            }
        }
        assertNotNull(starterPlan("ppl3"))
        assertNull(starterPlan("missing"))

        val routines = starterPlanRoutines("ppl3", listOf("Drücken", "Ziehen", "Beine"), 100L)
        assertEquals(listOf("Drücken", "Ziehen", "Beine"), routines.map { it.name })
        assertEquals(listOf(100L, 101L, 102L), routines.map { it.createdTs })
        assertTrue(routines.all { it.items.isNotBlank() })
        // Missing or blank names fall back to a readable key ("Upper A").
        val fallback = starterPlanRoutines("upper_lower", listOf("", "  "))
        assertEquals(listOf("Upper A", "Lower A", "Upper B", "Lower B"), fallback.take(4).map { it.name })
        assertTrue(starterPlanRoutines("missing", listOf("x")).isEmpty())
        // Every plan routine name fits the routine name limit.
        assertTrue(routines.all { it.name.length <= 60 })
    }

    @Test
    fun routineHelpersEstimateTimeAndFindLastWorkout() {
        val items = "Bench Press: 60x8, 60x8, 60x8\nPlank"
        assertEquals(listOf("Bench Press", "Plank"), routineExerciseNames(items))
        assertEquals(2, routineExerciseTotal(items))
        assertEquals(1, routineExerciseCount(items))
        assertEquals(3, routineWorkingSetCount(items))
        assertEquals(25, routineEstimatedMinutes(items))
        assertEquals(0, routineEstimatedMinutes(""))
        assertEquals(10, routineEstimatedMinutes("Bench Press: 60x8"))
        assertTrue(MuscleGroup.CHEST in routineMuscleGroups(items))
        assertTrue(MuscleGroup.CORE in routineMuscleGroups(items))

        val routine = Routine(id = 1, name = "Push Day", createdTs = 1, items = items)
        val old = workout(1, "2026-12-01", name = "push day", ts = 100)
        val new = workout(2, "2026-12-10", name = " Push Day ", ts = 500)
        val other = workout(3, "2026-12-20", name = "Pull", ts = 900)
        assertEquals(new, routineLastWorkout(routine, listOf(old, other, new)))
        assertNull(routineLastWorkout(routine.copy(name = " "), listOf(old)))
        assertNull(routineLastWorkout(routine, listOf(other)))
    }

    @Test
    fun snapshotRoundTripKeepsNotesAndSetMetadata() {
        val snap = LiveWorkoutSnapshot(
            name = "Push", kcal = "320", restSec = 90, startMs = 123456L,
            exercises = listOf(
                LiveExercise(
                    "Bench Press",
                    listOf(
                        LiveSet(60.0, 8, true, 7.5, true),
                        LiveSet(80.0, 8, true, 8.5, false),
                        LiveSet(82.5, 6, false, null, false)
                    )
                ),
                LiveExercise("Pull-up", listOf(LiveSet(0.0, 10, true)))
            ),
            unit = "lb", notes = "Fokus auf Technik"
        )
        val decoded = decodeLiveSnapshot(encodeLiveSnapshot(snap))
        assertEquals(snap, decoded)
        assertTrue(decoded!!.hasContent)
        assertNull(decodeLiveSnapshot(""))
        assertNull(decodeLiveSnapshot("not json"))
        assertEquals("", LiveWorkoutSnapshot().notes)
    }

    @Test
    fun liveSessionSummaryCountsSetsVolumeMusclesAndPrs() {
        val previous = workout(1, "2026-12-01")
        val previousSets = listOf(
            set(1, "Bench Press", 70.0, 8, 0, 0, 8.0),
            set(1, "Bench Press", 70.0, 8, 1, 0, 8.0),
            set(1, "Bench Press", 70.0, 8, 2, 0, 8.0),
            set(1, "Pull-up", 0.0, 8, 0, 1, 8.0),
            set(1, "Pull-up", 0.0, 8, 1, 1, 8.0)
        )
        val progress = ExerciseStats.build(listOf(previous), mapOf(1L to previousSets)).exercises

        val live = listOf(
            LiveExercise(
                "Bench Press",
                listOf(
                    LiveSet(60.0, 8, true, 7.5, true),
                    LiveSet(80.0, 8, true, 8.5, false),
                    LiveSet(80.0, 8, true, 8.0, false),
                    LiveSet(80.0, 0, false)
                )
            ),
            LiveExercise("Pull-up", listOf(LiveSet(0.0, 10, true), LiveSet(0.0, 8, true))),
            LiveExercise(" ", listOf(LiveSet(20.0, 5, true)))
        )
        val summary = liveSessionSummary(live, 0L, 30 * 60_000L, progress)
        assertEquals(30, summary.minutes)
        assertEquals(4, summary.workingSets)
        assertEquals(1, summary.warmupSets)
        assertEquals(8 + 8 + 8 + 10 + 8, summary.totalReps)
        assertEquals(1280, summary.volumeKg)
        assertEquals(listOf("Bench Press" to 2, "Pull-up" to 2), summary.exercises)
        assertTrue(MuscleGroup.CHEST in summary.muscleGroups)
        assertTrue(MuscleGroup.BACK in summary.muscleGroups)
        assertEquals(setOf("e1rm", "reps"), summary.prs.map { it.kind }.toSet())
        assertEquals("Bench Press", summary.prs.first { it.kind == "e1rm" }.exercise)
        assertEquals(10, summary.prs.first { it.kind == "reps" }.reps)

        // No previous history means no records, even for strong sets.
        assertTrue(liveSessionSummary(live, 0L, 60_000L).prs.isEmpty())
        assertEquals(1, liveSessionSummary(emptyList(), 0L, 0L).minutes)

        // Warm-up only: counts as warm-up sets but never shows up as an exercise with 0 sets.
        val warmOnly = liveSessionSummary(
            listOf(LiveExercise("Squat", listOf(LiveSet(60.0, 5, true, null, true)))), 0L, 60_000L
        )
        assertEquals(0, warmOnly.workingSets)
        assertEquals(1, warmOnly.warmupSets)
        assertTrue(warmOnly.exercises.isEmpty())
    }

    @Test
    fun livePrDetectsVolumeRecordWhenE1RmDoesNotImprove() {
        val previous = workout(1, "2026-12-01")
        val previousSets = listOf(set(1, "Squat", 100.0, 5, 0, 0, 8.0))
        val progress = ExerciseStats.build(listOf(previous), mapOf(1L to previousSets)).exercises
        // 100x5 e1RM = 116.7, volume = 500. New: 80x8 x3 e1RM = 101.3 (lower), volume = 1920 (higher).
        val live = listOf(
            LiveExercise(
                "Squat",
                listOf(LiveSet(80.0, 8, true), LiveSet(80.0, 8, true), LiveSet(80.0, 8, true))
            )
        )
        val prs = liveSessionPrs(live, progress)
        assertEquals(1, prs.size)
        assertEquals("volume", prs.single().kind)
        assertEquals(1920, prs.single().volumeKg)
        // Warm-up sets alone never create a record.
        val warmupsOnly = listOf(LiveExercise("Squat", listOf(LiveSet(120.0, 5, true, null, true))))
        assertTrue(liveSessionPrs(warmupsOnly, progress).isEmpty())
    }

    @Test
    fun trainingInsightsSummarizeConsistencyAndProgress() {
        val today = LocalDate.of(2026, 12, 23)
        val w1 = workout(1, "2026-12-22", ts = 200, durationMin = 50)
        val w2 = workout(2, "2026-12-01", ts = 100, durationMin = 40)
        val old = workout(3, "2026-01-05", ts = 0, durationMin = 60)
        val future = workout(4, "2026-12-30", ts = 300, durationMin = 60)
        val rows = mapOf(
            1L to listOf(
                set(1, "Bench Press", 80.0, 8, 0, 0, 8.5),
                set(1, "Bench Press", 80.0, 8, 1, 0, 9.0),
                set(1, "Bench Press", 100.0, 5, 2, 0, 7.0, warmup = true)
            ),
            2L to listOf(
                set(2, "Bench Press", 70.0, 8, 0, 0, 8.0),
                set(2, "Bench Press", 70.0, 8, 1, 0, 7.5),
                set(2, "Bench Press", 70.0, 8, 2, 0, 8.0)
            )
        )
        val workouts = listOf(w1, w2, old, future)
        val progress = ExerciseStats.build(workouts, rows)
        val insights = trainingInsights(workouts, rows, progress, today)
        assertEquals(2, insights.sessions28)
        assertEquals(2, insights.activeDays28)
        assertEquals(7, insights.consistencyPct)
        assertEquals(45, insights.avgDurationMin)
        assertEquals(2.5, insights.avgSetsPerSession, 0.0001)
        assertEquals(8.2, insights.avgRpe!!, 0.0001)
        assertEquals(4, insights.totalSessions)
        assertEquals(5, insights.totalWorkingSets)
        assertEquals(3 * 70 * 8, insights.bestWeekVolumeKg)
        assertEquals(java.time.DayOfWeek.TUESDAY, insights.busiestWeekday)
        assertEquals(1, insights.prCount)
        assertEquals("Bench Press", insights.mostImproved!!.name)
        assertEquals("Bench Press", insights.topLift!!.name)
        assertTrue(insights.mostImproved!!.changePct > 0.0)

        val trends = exerciseTrends(progress)
        assertEquals(1, trends.size)
        assertEquals(2, trends.single().sessions)
        assertTrue(trends.single().latestE1rm > trends.single().firstE1rm)
        assertTrue(exerciseTrends(progress, minSessions = 3).isEmpty())

        val empty = trainingInsights(emptyList(), emptyMap(), Progress(emptyList(), emptyMap()), today)
        assertEquals(0, empty.sessions28)
        assertEquals(0, empty.consistencyPct)
        assertNull(empty.avgRpe)
        assertNull(empty.busiestWeekday)
        assertNull(empty.mostImproved)
        assertNull(empty.topLift)

        assertEquals(2, activeTrainingDays(workouts, today, 28))
        assertEquals(0, activeTrainingDays(workouts, today, 1))
        assertEquals(1, daysSinceLastWorkout(listOf(w1), today))
        assertNull(daysSinceLastWorkout(emptyList(), today))
        assertNull(daysSinceLastWorkout(listOf(future), today))
    }

    @Test
    fun workoutSetHelpersIgnoreWarmupsAndInvalidRpe() {
        val w = workout(1, "2026-12-22")
        val rows = mapOf(
            1L to listOf(
                set(1, "Bench Press", 60.0, 8, 0, 0, 7.0, warmup = true),
                set(1, "Bench Press", 80.0, 8, 1, 0, 8.0),
                set(1, "Bench Press", 80.0, 8, 2, 0, 9.0),
                set(1, "Bench Press", 80.0, 0, 3, 0, 10.0),
                set(1, "Bench Press", 80.0, 6, 4, 0, 12.0)
            )
        )
        assertEquals(3, workoutWorkingSetCount(w, rows))
        assertEquals(8.5, workoutAverageRpe(w, rows)!!, 0.0001)
        assertNull(workoutAverageRpe(w, emptyMap()))
        assertNull(workoutAverageRpe(w, mapOf(1L to listOf(set(1, "Bench Press", 80.0, 8, 0, 0, 12.0)))))
        assertFalse(w.name.isBlank())
    }
}
