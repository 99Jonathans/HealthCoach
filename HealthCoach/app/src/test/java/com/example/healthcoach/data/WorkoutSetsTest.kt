package com.example.healthcoach.data

import com.example.healthcoach.ui.setEditorFromText
import com.example.healthcoach.ui.setEditorToText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Structured workout sets: text round-trips, table rows, fallback and display model. */
class WorkoutSetsTest {
    @Test
    fun descriptionParserReadsExercisesSetsAndBodyweight() {
        val exercises = listOf(
            WorkoutExercise("Bench Press", listOf(SetEntry(80.0, 8), SetEntry(82.5, 6))),
            WorkoutExercise("Pull-up", listOf(SetEntry(0.0, 10)))
        )
        assertEquals(exercises, exercisesFromDescription("Bench Press: 80x8, 82.5x6; Pull-up: x10"))
    }

    @Test
    fun rowsForAndFromRowsKeepOrderAndBodyweight() {
        val exercises = listOf(
            WorkoutExercise("Squat", listOf(SetEntry(100.0, 5), SetEntry(100.0, 5))),
            WorkoutExercise("Pull-up", listOf(SetEntry(0.0, 12)))
        )
        val rows = rowsFor(7L, exercises)
        assertEquals(3, rows.size)
        assertEquals(listOf(0, 0, 1), rows.map { it.exerciseIndex })
        assertEquals(listOf(0, 1, 0), rows.map { it.setIndex })
        assertTrue(rows.all { it.workoutId == 7L })
        assertEquals(exercises, exercisesFromRows(rows.reversed()))
    }

    @Test
    fun exercisesToDescriptionRoundTripsAndSanitizesNames() {
        val exercises = listOf(
            WorkoutExercise("Bench Press", listOf(SetEntry(80.0, 8), SetEntry(82.5, 6))),
            WorkoutExercise("Pull-up", listOf(SetEntry(0.0, 10)))
        )
        val text = exercisesToDescription(exercises)
        assertEquals("Bench Press: 80x8, 82.5x6\nPull-up: x10", text)
        assertEquals(exercises, exercisesFromDescription(text))
        // Empty sets/names are skipped and separators inside a name cannot break the round-trip.
        val odd = listOf(
            WorkoutExercise("A: B; C", listOf(SetEntry(10.0, 5))),
            WorkoutExercise("No sets", emptyList()),
            WorkoutExercise("Only zero reps", listOf(SetEntry(10.0, 0)))
        )
        val saved = exercisesToDescription(odd)
        assertEquals(1, exercisesFromDescription(saved).size)
        assertEquals(10.0, exercisesFromDescription(saved).single().sets.single().weight, 0.001)
    }

    @Test
    fun structuredRowsWinOverDescription() {
        val w = Workout(1L, "2026-12-20", 0L, "Gym", "WeightTraining", 40, 0.0, 0.0, 0.0, "Old: 10x1", "manual")
        val rows = rowsFor(1L, listOf(WorkoutExercise("Squat", listOf(SetEntry(100.0, 5)))))
        assertEquals(listOf(WorkoutExercise("Squat", listOf(SetEntry(100.0, 5)))), exercisesFor(w, rows))
        // Without rows the description is the fallback.
        assertEquals(listOf(WorkoutExercise("Old", listOf(SetEntry(10.0, 1)))), exercisesFor(w, emptyList()))
    }

    @Test
    fun parsedWorkoutUsesRowsAndKeepsExplicitVolume() {
        val w = Workout(1L, "2026-12-20", 0L, "Gym", "WeightTraining", 40, 0.0, 0.0, 0.0, "Squat: 100x5; RPE 8", "manual")
        val rows = rowsFor(1L, listOf(WorkoutExercise("Squat", listOf(SetEntry(100.0, 5), SetEntry(90.0, 5)))))
        val p = parsedWorkout(w, rows)
        assertEquals(listOf("Squat" to "100x5, 90x5"), p.exercises)
        assertEquals(950, p.volume)
        assertEquals("RPE 8", p.notes)
        // No rows: description fallback.
        assertEquals(500, parsedWorkout(w, emptyList()).volume)
        // Explicit total volume in the description wins over the derived sum.
        val csv = w.copy(description = "Squat: 100x5; total volume 501 kg")
        assertEquals(501, parsedWorkout(csv, rows).volume)
    }

    @Test
    fun statsBuildWithStructuredSetsOnly() {
        val a = Workout(1L, "2026-12-01", 0L, "Gym", "WeightTraining", 40, 0.0, 0.0, 0.0, "", "manual")
        val b = Workout(2L, "2026-12-08", 10L, "Gym", "WeightTraining", 40, 0.0, 0.0, 0.0, "", "manual")
        val sets = mapOf(
            1L to rowsFor(1L, listOf(WorkoutExercise("Bench Press", listOf(SetEntry(80.0, 8))))),
            2L to rowsFor(2L, listOf(WorkoutExercise("Bench Press", listOf(SetEntry(85.0, 8)))))
        )
        val h = ExerciseStats.build(listOf(a, b), sets).exercises.single()
        assertEquals("Bench Press", h.name)
        assertEquals(2, h.sessions.size)
        assertEquals(85.0, h.bestWeight, 0.001)
        assertEquals(setOf("2026-12-08"), h.prDates)
        assertEquals(680, h.bestVolume)
        assertEquals(listOf("Bench Press"), exerciseNamesFromHistory(listOf(a, b), sets))
    }

    @Test
    fun legacyRoutineFreeTextSurvivesStructuredEditorRoundTrip() {
        val legacy = "Push day\nBench Press: 80x8"
        val exercises = setEditorFromText(legacy)
        assertEquals(listOf("Bench Press"), exercises.map { it.name })
        val notes = parseWorkout(legacy).notes
        assertEquals("Push day", notes)
        val saved = listOf(setEditorToText(exercises), notes.trim()).filter { it.isNotBlank() }.joinToString("\n")
        val parsed = parseWorkout(saved)
        assertEquals(listOf("Bench Press" to "80x8"), parsed.exercises)
        assertEquals("Push day", parsed.notes)
        // A routine with only free text keeps its text instead of disappearing.
        assertTrue(setEditorFromText("Leg day").isEmpty())
        assertEquals("Leg day", parseWorkout("Leg day").notes)
    }

    @Test
    fun liveExercisesKeepOnlyCountingSets() {
        val live = listOf(
            LiveExercise("Squat", listOf(LiveSet(100.0, 5, true), LiveSet(100.0, 5, false))),
            LiveExercise("Warmup", listOf(LiveSet(0.0, 0, false)))
        )
        val ex = liveToExercises(live)
        assertEquals(listOf(WorkoutExercise("Squat", listOf(SetEntry(100.0, 5)))), ex)
        assertEquals("Squat: 100x5", liveDescription(live))
    }
}
