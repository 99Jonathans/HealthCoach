package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Weekly muscle-group balance: exercise mapping, week window, structured vs text sets, hints. */
class MuscleBalanceTest {
    private fun workout(id: Long, date: String, description: String = "", startTs: Long = id * 1000L) =
        Workout(
            id = id, date = date, startTs = startTs, name = "Session", type = "WeightTraining", durationMin = 45,
            distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = description, source = "manual"
        )

    @Test
    fun mapsEnglishAndGermanExerciseNames() {
        assertEquals(listOf(MuscleGroup.CHEST), muscleGroupsFor("Bench Press"))
        assertEquals(listOf(MuscleGroup.CHEST), muscleGroupsFor("Bankdrücken"))
        assertEquals(listOf(MuscleGroup.CHEST), muscleGroupsFor("Liegestütze"))
        assertEquals(listOf(MuscleGroup.CHEST), muscleGroupsFor("Butterfly"))
        assertEquals(listOf(MuscleGroup.SHOULDERS), muscleGroupsFor("Reverse Butterfly"))
        assertEquals(listOf(MuscleGroup.BACK), muscleGroupsFor("Pull-up"))
        assertEquals(listOf(MuscleGroup.BACK), muscleGroupsFor("Klimmzüge"))
        assertEquals(listOf(MuscleGroup.BACK), muscleGroupsFor("Kabelrudern"))
        assertEquals(listOf(MuscleGroup.LEGS), muscleGroupsFor("Squat"))
        assertEquals(listOf(MuscleGroup.LEGS), muscleGroupsFor("Kniebeuge"))
        assertEquals(listOf(MuscleGroup.LEGS), muscleGroupsFor("Leg Curl"))
        assertEquals(listOf(MuscleGroup.SHOULDERS), muscleGroupsFor("Shoulder Press"))
        assertEquals(listOf(MuscleGroup.SHOULDERS), muscleGroupsFor("Seitheben"))
        assertEquals(listOf(MuscleGroup.SHOULDERS), muscleGroupsFor("Upright Row"))
        assertEquals(listOf(MuscleGroup.ARMS), muscleGroupsFor("Biceps Curl"))
        assertEquals(listOf(MuscleGroup.ARMS), muscleGroupsFor("Trizepsdrücken"))
        assertEquals(listOf(MuscleGroup.CORE), muscleGroupsFor("Plank"))
        assertEquals(listOf(MuscleGroup.CORE), muscleGroupsFor("Hanging Leg Raise"))
    }

    @Test
    fun compoundExercisesCountForBothGroupsAndUnknownNamesAreIgnored() {
        assertEquals(listOf(MuscleGroup.CHEST, MuscleGroup.ARMS), muscleGroupsFor("Dips"))
        assertEquals(listOf(MuscleGroup.BACK, MuscleGroup.LEGS), muscleGroupsFor("Deadlift"))
        assertEquals(listOf(MuscleGroup.BACK, MuscleGroup.LEGS), muscleGroupsFor("Kreuzheben"))
        assertTrue(muscleGroupsFor("Running").isEmpty())
        assertTrue(muscleGroupsFor("Stretching").isEmpty())
        assertTrue(muscleGroupsFor("  ").isEmpty())
    }

    @Test
    fun onlyWorkoutsInsideTheMondayToSundayWeekCount() {
        val today = LocalDate.of(2026, 12, 26) // Saturday
        assertEquals(LocalDate.of(2026, 12, 21), muscleWeekStart(today))
        val workouts = listOf(
            workout(1, "2026-12-20", "Bench Press: 80x8, 80x8"), // Sunday before -> ignored
            workout(2, "2026-12-21", "Bench Press: 80x8"), // Monday -> counts
            workout(3, "2026-12-27", "Squat: 100x5, 100x5"), // Sunday -> counts (2 sets)
            workout(4, "2026-12-28", "Squat: 100x5") // next Monday -> ignored
        )
        val balance = weeklyMuscleBalance(workouts, emptyMap(), today)
        assertEquals(LocalDate.of(2026, 12, 21), balance.weekStart)
        assertEquals(LocalDate.of(2026, 12, 27), balance.weekEnd)
        assertEquals(3, balance.totalSets)
        assertEquals(1, balance.groups.first { it.group == MuscleGroup.CHEST }.sets)
        assertEquals(2, balance.groups.first { it.group == MuscleGroup.LEGS }.sets)
    }

    @Test
    fun structuredSetsWinAndDescriptionIsTheFallback() {
        val today = LocalDate.of(2026, 12, 23)
        val w1 = workout(1, "2026-12-22", "Bench Press: 60x10, 60x10, 60x10, 60x10") // text fallback: 4 sets
        val w2 = workout(2, "2026-12-23", "Squat: 100x5") // structured rows replace the text: 3 sets
        val rows = mapOf(
            2L to rowsFor(
                2L,
                listOf(
                    WorkoutExercise("Squat", listOf(SetEntry(100.0, 5), SetEntry(100.0, 5), SetEntry(100.0, 5)))
                )
            )
        )
        val balance = weeklyMuscleBalance(listOf(w1, w2), rows, today)
        val chest = balance.groups.first { it.group == MuscleGroup.CHEST }
        val legs = balance.groups.first { it.group == MuscleGroup.LEGS }
        assertEquals(4, chest.sets)
        assertEquals(listOf("Bench Press"), chest.exercises)
        assertEquals(3, legs.sets)
        assertEquals(listOf("Squat"), legs.exercises)
        assertEquals(7, balance.totalSets)
    }

    @Test
    fun flagsUntrainedGroupsHighVolumeAndFocus() {
        val today = LocalDate.of(2026, 12, 24)
        // Chest 30 sets, back 10, legs 10, shoulders 5, arms 5, core 0 -> total 60, average 10
        val desc = listOf(
            "Bench Press: " + List(30) { "80x8" }.joinToString(", "),
            "Row: " + List(10) { "60x10" }.joinToString(", "),
            "Squat: " + List(10) { "100x5" }.joinToString(", "),
            "Shoulder Press: " + List(5) { "40x8" }.joinToString(", "),
            "Biceps Curl: " + List(5) { "12x10" }.joinToString(", ")
        ).joinToString("\n")
        val balance = weeklyMuscleBalance(listOf(workout(1, "2026-12-21", desc)), emptyMap(), today)
        assertEquals(60, balance.totalSets)
        assertEquals(10.0, balance.averageSets, 0.001)
        assertEquals(listOf(MuscleGroup.CORE), balance.untrained)
        assertEquals(listOf(MuscleGroup.CHEST), balance.highVolume)
        assertEquals(MuscleGroup.CORE, balance.focus)
        assertTrue(balance.hasData)
    }

    @Test
    fun balancedWeekHasNoFocusOrWarnings() {
        val today = LocalDate.of(2026, 12, 25)
        val desc = listOf(
            "Bench Press: " + List(10) { "80x8" }.joinToString(", "),
            "Row: " + List(10) { "60x10" }.joinToString(", "),
            "Squat: " + List(10) { "100x5" }.joinToString(", "),
            "Shoulder Press: " + List(10) { "40x8" }.joinToString(", "),
            "Biceps Curl: " + List(10) { "12x10" }.joinToString(", "),
            "Plank: " + List(10) { "x60" }.joinToString(", ")
        ).joinToString("\n")
        val balance = weeklyMuscleBalance(listOf(workout(1, "2026-12-23", desc)), emptyMap(), today)
        assertEquals(60, balance.totalSets)
        assertTrue(balance.untrained.isEmpty())
        assertTrue(balance.highVolume.isEmpty())
        assertNull(balance.focus)
    }

    @Test
    fun noWorkoutsOrOnlyCardioMeansNoData() {
        val today = LocalDate.of(2026, 12, 26)
        val empty = weeklyMuscleBalance(emptyList(), emptyMap(), today)
        assertFalse(empty.hasData)
        assertEquals(0, empty.totalSets)
        assertTrue(empty.untrained.isEmpty())
        assertNull(empty.focus)
        val cardio = weeklyMuscleBalance(listOf(workout(1, "2026-12-26", "30 min easy run")), emptyMap(), today)
        assertFalse(cardio.hasData)
        assertTrue(cardio.groups.all { it.sets == 0 })
    }
}
