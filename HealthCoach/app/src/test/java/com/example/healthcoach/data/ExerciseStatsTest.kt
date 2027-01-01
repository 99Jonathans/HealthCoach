package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class ExerciseStatsTest {
    private fun w(id: Long, date: String, desc: String, start: Long? = null) = Workout(
        id, date, start ?: LocalDate.parse(date).toEpochDay(), "Gym", "WeightTraining", 45, 0.0, 200.0, 0.0,
        desc, "manual"
    )

    @Test
    fun parseSetsSupportsWeightedBodyweightAndReps() {
        assertEquals(listOf(SetEntry(80.0, 8), SetEntry(82.5, 6)), ExerciseStats.parseSets("80x8, 82,5 x 6"))
        assertEquals(listOf(SetEntry(0.0, 10), SetEntry(0.0, 8)), ExerciseStats.parseSets("x10, x8"))
        assertEquals(listOf(SetEntry(0.0, 12), SetEntry(0.0, 10)), ExerciseStats.parseSets("12 reps, 10 reps"))
        assertEquals(listOf(SetEntry(20.0, 1000)), ExerciseStats.parseSets("20x1000"))
        // Mixed weighted and bodyweight sets keep their order.
        assertEquals(
            listOf(SetEntry(80.0, 8), SetEntry(0.0, 12), SetEntry(20.0, 10)),
            ExerciseStats.parseSets("80x8, x12, 20x10")
        )
        // Out-of-range reps and free text without sets are ignored.
        assertTrue(ExerciseStats.parseSets("20x1500").isEmpty())
        assertTrue(ExerciseStats.parseSets("felt good").isEmpty())
        assertTrue(ExerciseStats.parseSets("").isEmpty())
    }

    @Test
    fun bodyweightExercisesCountWithRepsPrs() {
        val progress = ExerciseStats.build(
            listOf(
                w(1, "2026-12-01", "Pull-up: x10, x8"),
                w(2, "2026-12-08", "Pull-up: x12, x9"),
                w(3, "2026-12-15", "Pull-up: x11, x10")
            )
        )
        val h = progress.exercises.single()
        assertEquals("Pull-up", h.name)
        assertEquals(3, h.sessions.size)
        assertEquals(12, h.bestReps)
        assertEquals(0.0, h.bestE1rm, 0.001)
        assertEquals(0, h.bestVolume)
        assertFalse(h.hasWeight)
        assertEquals(setOf("2026-12-08"), h.prDates)
        assertEquals(listOf("Pull-up"), progress.prByWorkout[2])
        assertEquals(11, h.last.bestReps)
    }

    @Test
    fun weightedVolumeUsesRoundedSetValuesAndBestSession() {
        val progress = ExerciseStats.build(
            listOf(
                w(1, "2026-12-01", "Bench Press: 80x8, 80x8, 82.5x6"),
                w(2, "2026-12-08", "Bench Press: 85x6, 80x6")
            )
        )
        val h = progress.exercises.single()
        assertEquals(2, h.sessions.size)
        // 80*8 + 80*8 + 82.5*6 = 1775
        assertEquals(1775, h.sessions[0].volume)
        assertEquals(990, h.sessions[1].volume) // 85*6 + 80*6
        assertEquals(1775, h.bestVolume)
        assertEquals(85.0, h.bestWeight, 0.001)
        // Epley: 85x6 = 102.0 > 80x8 = 101.33
        assertEquals(102.0, h.bestE1rm, 0.001)
        assertEquals(setOf("2026-12-08"), h.prDates)
        assertTrue(h.hasWeight)
    }

    @Test
    fun liveDescriptionsFeedStatsAndParsedVolume() {
        val live = liveDescription(
            listOf(
                LiveExercise("Squat", listOf(LiveSet(100.0, 5, true), LiveSet(100.0, 5, true))),
                LiveExercise("Pull-up", listOf(LiveSet(0.0, 10, true)))
            )
        )
        val workout = w(7, "2026-12-20", live)
        val parsed = parseWorkout(workout.description)
        assertEquals(1000, parsed.volume)
        assertEquals(listOf("Squat", "Pull-up"), parsed.exercises.map { it.first })
        val progress = ExerciseStats.build(listOf(workout))
        assertEquals(listOf("Pull-up", "Squat"), progress.exercises.map { it.name }.sorted())
        assertEquals(10, progress.exercises.first { it.name == "Pull-up" }.bestReps)
        assertEquals(1000, progress.exercises.first { it.name == "Squat" }.bestVolume)
    }

    @Test
    fun exerciseNamesMergeCaseInsensitivelyUnderTurkishLocale() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            val progress = ExerciseStats.build(
                listOf(
                    w(1, "2026-12-01", "Incline Press: 60x8"),
                    w(2, "2026-12-08", "incline press: 62.5x8")
                )
            )
            val h = progress.exercises.single()
            assertEquals(2, h.sessions.size)
            assertEquals(62.5, h.bestWeight, 0.001)
        } finally {
            Locale.setDefault(saved)
        }
    }

    @Test
    fun equalTimestampsOrderIsDeterministicByIdAndDate() {
        val a = w(1, "2026-12-01", "Row: 60x10", start = 5L)
        val b = w(2, "2026-12-02", "Row: 65x10", start = 5L)
        val progress = ExerciseStats.build(listOf(b, a))
        val h = progress.exercises.single()
        assertEquals(listOf("2026-12-01", "2026-12-02"), h.sessions.map { it.date })
        assertEquals(65.0, h.bestWeight, 0.001)
    }
}
