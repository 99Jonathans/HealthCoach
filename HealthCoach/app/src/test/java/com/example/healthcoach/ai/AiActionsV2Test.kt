package com.example.healthcoach.ai

import com.example.healthcoach.data.Workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pure unit tests for deterministic workout ids and the stronger duplicate check. */
class AiActionsV2Test {
    private fun w(
        id: Long, date: String = "2026-12-23", startTs: Long = 10_000L, name: String = "Push day",
        durationMin: Int = 45, description: String = "Bench Press: 80x8"
    ) = Workout(
        id = id, date = date, startTs = startTs, name = name, type = "Workout", durationMin = durationMin,
        distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = description, source = "manual"
    )

    @Test
    fun workoutIdIsDeterministicAndSensitiveToContent() {
        val a = AiActions.workoutId("2026-12-23", "Push day", 45, "Bench Press: 80x8")
        val b = AiActions.workoutId("2026-12-23", "  push   DAY ", 45, "bench press: 80x8")
        assertEquals(a, b)
        assertNotEquals(a, AiActions.workoutId("2026-12-22", "Push day", 45, "Bench Press: 80x8"))
        assertNotEquals(a, AiActions.workoutId("2026-12-23", "Push day", 50, "Bench Press: 80x8"))
        assertNotEquals(a, AiActions.workoutId("2026-12-23", "Push day", 45, "Bench Press: 85x8"))
        assertNotEquals(a, AiActions.workoutId("2026-12-23", "Push day", 45, "Bench Press: 80x8", bump = 1))
        // Positive and large enough to never clash with Room auto-ids or negative Health Connect ids.
        assertEquals(true, a >= (1L shl 42))
    }

    @Test
    fun duplicateNeedsSameDayAndSimilarName() {
        val existing = listOf(w(1L))
        // Other day or unrelated name: not a duplicate, even at the same start time.
        assertNull(AiActions.findDuplicateWorkout(existing, "2026-12-22", 10_000L, "Push day", 45, "Bench Press: 80x8"))
        assertNull(AiActions.findDuplicateWorkout(existing, "2026-12-23", 10_000L, "Evening run", 45, "Bench Press: 80x8"))
    }

    @Test
    fun duplicateMatchesStartWindowDurationOrDescription() {
        val existing = listOf(w(1L, startTs = 10_000L))
        // Same day + similar name + start within 15 minutes.
        assertEquals(1L, AiActions.findDuplicateWorkout(existing, "2026-12-23", 10_000L + 5 * 60_000L, "Push Day", 0, "")?.id)
        // Hours later, but the same duration.
        assertEquals(1L, AiActions.findDuplicateWorkout(existing, "2026-12-23", 10_000L + 6 * 3600_000L, "Push", 45, "")?.id)
        // Hours later, same non-blank description (different duration).
        assertEquals(1L, AiActions.findDuplicateWorkout(existing, "2026-12-23", 10_000L + 6 * 3600_000L, "Push day", 30, "  bench press: 80x8 ")?.id)
    }

    @Test
    fun hoursLaterWithDifferentDurationAndDescriptionIsNew() {
        val existing = listOf(w(1L, startTs = 10_000L))
        val later = 10_000L + 6 * 3600_000L
        assertNull(AiActions.findDuplicateWorkout(existing, "2026-12-23", later, "Push day", 30, "Other notes"))
        // Blank description never matches a blank description by description alone.
        assertNull(AiActions.findDuplicateWorkout(existing, "2026-12-23", later, "Push day", 30, "  "))
    }
}
