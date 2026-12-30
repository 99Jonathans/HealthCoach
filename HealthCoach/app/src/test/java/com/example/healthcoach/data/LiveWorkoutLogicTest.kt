package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test


class LiveWorkoutLogicTest {
    @Test
    fun formatsWeightsAndSets() {
        assertEquals("80x8", formatLiveSet(LiveSet(80.0, 8)))
        assertEquals("82.5x6", formatLiveSet(LiveSet(82.5, 6)))
        assertEquals("60x10", formatLiveSet(LiveSet(59.999, 10))) // rounded to one decimal
        assertEquals("x10", formatLiveSet(LiveSet(0.0, 10)))
        assertEquals("80", formatWeight(80.0))
        assertEquals("82.5", formatWeight(82.46))
        assertEquals("0", formatWeight(-3.0))
    }

    @Test
    fun parsesSetTextVariants() {
        assertEquals(LiveSet(80.0, 8), parseLiveSet("80x8"))
        assertEquals(LiveSet(82.5, 6), parseLiveSet("82,5 x 6"))
        assertEquals(LiveSet(100.0, 5), parseLiveSet(" 100X5 "))
        assertEquals(LiveSet(0.0, 12), parseLiveSet("x12"))
        assertEquals(LiveSet(0.0, 15), parseLiveSet("15"))
        assertNull(parseLiveSet(""))
        assertNull(parseLiveSet("abc"))
        assertNull(parseLiveSet("80x0"))
        assertNull(parseLiveSet("80x-2"))
    }

    @Test
    fun routineLinesBecomeExercisesWithSets() {
        val items = "Bench Press: 80x8, 80x8, 82.5x6\nPull-ups: x10, x8\n\nPlank\nCurl: bad, 12,5x10"
        val ex = routineToLiveExercises(items)
        assertEquals(listOf("Bench Press", "Pull-ups", "Plank", "Curl"), ex.map { it.name })
        assertEquals(listOf(80.0, 80.0, 82.5), ex[0].sets.map { it.weightKg })
        assertEquals(listOf(8, 8, 6), ex[0].sets.map { it.reps })
        assertEquals(listOf(LiveSet(0.0, 10), LiveSet(0.0, 8)), ex[1].sets)
        assertEquals(emptyList<LiveSet>(), ex[2].sets)
        assertEquals(listOf(LiveSet(12.5, 10)), ex[3].sets) // invalid part is skipped
    }

    @Test
    fun descriptionUsesDoneSetsWhenPresentAndFallsBackToAllFilledSets() {
        val bench = LiveExercise(
            "Bench Press",
            listOf(LiveSet(80.0, 8, done = true), LiveSet(80.0, 8, done = false), LiveSet(85.0, 5, done = false))
        )
        val row = LiveExercise("Row", listOf(LiveSet(60.0, 10), LiveSet(60.0, 10)))
        val empty = LiveExercise("Stretch", listOf(LiveSet(0.0, 0)))
        assertEquals("Bench Press: 80x8; Row: 60x10, 60x10", liveDescription(listOf(bench, row, empty)))
    }

    @Test
    fun volumeAndSetCountUseCountingSets() {
        val ex = listOf(
            LiveExercise("Squat", listOf(LiveSet(100.0, 5, done = true), LiveSet(100.0, 5, done = true), LiveSet(100.0, 5))),
            LiveExercise("Push-up", listOf(LiveSet(0.0, 20), LiveSet(0.0, 15))),
            LiveExercise("Empty", listOf(LiveSet(50.0, 0)))
        )
        assertEquals(4, liveSetCount(ex)) // 2 done squat sets + 2 push-up sets (none done -> all filled)
        assertEquals(1000, liveVolume(ex)) // squats 2 x 100 x 5; bodyweight adds 0
    }

    @Test
    fun historyExerciseNamesAreDeduplicatedAndSortedByFrequency() {
        val workouts = listOf(
            Workout(1L, "2026-12-01", 1L, "Push", "Workout", 45, 0.0, 200.0, 0.0, "Bench Press: 80x8, 80x8; Incline DB Press: 30x10", "manual"),
            Workout(2L, "2026-12-02", 2L, "Push", "Workout", 45, 0.0, 200.0, 0.0, "bench press: 82.5x6; Lat Pulldown: 60x10", "manual"),
            Workout(3L, "2026-12-03", 3L, "Cardio", "Workout", 30, 0.0, 300.0, 0.0, "Locker laufen", "manual")
        )
        assertEquals(listOf("Bench Press", "Incline DB Press", "Lat Pulldown"), exerciseNamesFromHistory(workouts).take(3))
        assertEquals(3, exerciseNamesFromHistory(workouts).size)
        assertEquals(emptyList<String>(), exerciseNamesFromHistory(emptyList()))
    }

    @Test
    fun routineKeepsGermanExerciseNamesAndSkipsDayLabelsAndNotes() {
        val items = "Schulterdrücken: 30x8, 30x10\nLatzug\nSeitheben\nTrizepsdrücken: 4 Sätze x 12\n" +
            "Push\nBeine\nOberkörper\nRPE 8\n10 Minuten Aufwärmen\nFühl mich stark."
        val ex = routineToLiveExercises(items)
        val expected = listOf("Schulterdrücken", "Latzug", "Seitheben", "Trizepsdrücken")
        assertEquals(expected, ex.map { it.name })
        assertEquals(listOf(LiveSet(30.0, 8), LiveSet(30.0, 10)), ex[0].sets)
        assertEquals(emptyList<LiveSet>(), ex[1].sets)
        assertEquals(emptyList<LiveSet>(), ex[3].sets)
        assertEquals(expected, routineExerciseNames(items))
        assertEquals(4, routineExerciseTotal(items))
    }

    @Test
    fun suggestedNextFollowsRotationAfterLastWorkoutAndWrapsAround() {
        val routines = listOf(
            Routine(id = 1, name = "Push", createdTs = 1, items = "Bankdrücken"),
            Routine(id = 2, name = "Pull", createdTs = 2, items = "Latzug"),
            Routine(id = 3, name = "Beine", createdTs = 3, items = "Squat")
        )
        fun w(id: Long, name: String, ts: Long) = Workout(
            id = id, date = "2026-12-01", startTs = ts, name = name, type = "WeightTraining", durationMin = 45,
            distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual"
        )
        val order = listOf(1L, 2L, 3L)
        assertEquals("Push", RoutinePlanner.suggestedNext(routines, order, emptyList())?.name)
        assertEquals("Push", RoutinePlanner.suggestedNext(routines, order, listOf(w(1, "Beine", 1000)))?.name)
        assertEquals("Pull", RoutinePlanner.suggestedNext(routines, order, listOf(w(2, "Push", 2000)))?.name)
        assertEquals("Beine", RoutinePlanner.suggestedNext(routines, order, listOf(w(3, "Pull", 2500)))?.name)
        assertEquals("Pull", RoutinePlanner.suggestedNext(routines, order, listOf(w(3, "Push Day", 3000)))?.name)
        assertEquals("Push", RoutinePlanner.suggestedNext(routines, order, listOf(w(4, "Other", 4000)))?.name)
        assertNull(RoutinePlanner.suggestedNext(emptyList(), emptyList(), emptyList()))
    }
}
