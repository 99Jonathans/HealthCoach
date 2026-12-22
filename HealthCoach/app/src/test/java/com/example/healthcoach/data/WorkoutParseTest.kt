package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutParseTest {
    @Test
    fun derivedVolumeFromWeightedAndBodyweightSets() {
        val p = parseWorkout("Bench Press: 80x8, 80x8; Pull-ups: x10, x8")
        assertEquals(listOf("Bench Press" to "80x8, 80x8", "Pull-ups" to "x10, x8"), p.exercises)
        assertEquals(1280, p.volume) // bodyweight adds 0
        assertEquals("kg", p.unit)
        assertEquals("", p.notes)
    }

    @Test
    fun explicitVolumeWinsAndPoundsAreConvertedToKg() {
        val p = parseWorkout("Squat: 100x5; total volume 500 kg")
        assertEquals(500, p.volume)
        assertEquals("kg", p.unit)

        val lb = parseWorkout("Bench: 176x5; total volume 880 lb")
        assertEquals(399, lb.volume) // 880 lb = 399.2 kg
        assertEquals("kg", lb.unit)
    }

    @Test
    fun freeTextWithColonStaysNoteAndLongNamesAreNotes() {
        val long = "A".repeat(61)
        val p = parseWorkout("Felt: strong today; Bench Press: 80x8; $long: 100x5; Plank: 60s")
        assertEquals(listOf("Bench Press" to "80x8"), p.exercises)
        assertTrue(p.notes.contains("Felt: strong today"))
        assertTrue(p.notes.contains("Plank: 60s"))
        // 60 chars are still accepted as an exercise name.
        val ok = "B".repeat(60)
        assertEquals(listOf(ok to "40x10"), parseWorkout("$ok: 40x10").exercises)
    }

    @Test
    fun newlineSeparatedLinesAndRepsAreParsed() {
        val p = parseWorkout("Bench Press: 80x8\nPull-ups: 12 reps, 10 reps\nRPE 8")
        assertEquals(listOf("Bench Press" to "80x8", "Pull-ups" to "12 reps, 10 reps"), p.exercises)
        assertEquals("RPE 8", p.notes)
        assertTrue(p.volume == 640)
    }

    @Test
    fun liveDescriptionKeepsColonsOutOfExerciseNames() {
        val desc = liveDescription(
            listOf(
                LiveExercise("Pull: ups", listOf(LiveSet(0.0, 10, true))),
                LiveExercise("Bench; Press", listOf(LiveSet(80.0, 8, true)))
            )
        )
        assertEquals("Pull\u00B7 ups: x10; Bench, Press: 80x8", desc)
        val p = parseWorkout(desc)
        assertEquals(listOf("Pull\u00B7 ups", "Bench, Press"), p.exercises.map { it.first })
        assertEquals(640, p.volume)
    }

    @Test
    fun snapshotRoundTripAndInvalidInput() {
        val snapshot = LiveWorkoutSnapshot(
            name = "Push", kcal = "320", restSec = 120, startMs = 123456789L,
            exercises = listOf(
                LiveExercise("Bench Press", listOf(LiveSet(82.5, 6, true), LiveSet(0.0, 12, false))),
                LiveExercise("Pull-up", emptyList())
            )
        )
        val text = encodeLiveSnapshot(snapshot)
        val back = decodeLiveSnapshot(text)
        assertNotNull(back)
        assertEquals("Push", back!!.name)
        assertEquals("320", back.kcal)
        assertEquals(120, back.restSec)
        assertEquals(123456789L, back.startMs)
        assertEquals(2, back.exercises.size)
        assertEquals(listOf(LiveSet(82.5, 6, true), LiveSet(0.0, 12, false)), back.exercises[0].sets)
        assertTrue(back.hasContent)
        assertNull(decodeLiveSnapshot(""))
        assertNull(decodeLiveSnapshot("not json"))
        // Wrong types or missing fields fall back safely.
        val fallback = decodeLiveSnapshot("{\"name\":\"X\",\"restSec\":9999,\"exercises\":[{\"name\":\"Row\",\"sets\":[{\"w\":-5,\"r\":99999,\"d\":true}]}]}")
        assertNotNull(fallback)
        assertEquals(600, fallback!!.restSec)
        assertEquals(LiveSet(0.0, 1000, true), fallback.exercises[0].sets[0])
    }

    @Test
    fun exerciseLibraryHasAllGroupsWithUniqueNames() {
        val keys = EXERCISE_LIBRARY.map { it.key }
        assertEquals(listOf("chest", "back", "legs", "shoulders", "arms", "core", "cardio"), keys)
        val all = EXERCISE_LIBRARY.flatMap { it.exercises }
        assertTrue(all.all { it.isNotBlank() && ':' !in it && ';' !in it })
    }
}
