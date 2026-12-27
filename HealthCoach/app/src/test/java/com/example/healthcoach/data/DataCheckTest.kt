package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DataCheckTest {
    private fun ts(d: LocalDate, hour: Int = 9, minute: Int = 0): Long =
        d.atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun body(d: LocalDate, kg: Double?, hour: Int = 9, source: String = "manual") =
        Body(ts = ts(d, hour), weightKg = kg, fatPct = null, muscleKg = null, source = source)

    private fun workout(
        id: Long, d: LocalDate, hour: Int = 9, minute: Int = 0,
        name: String = "Push day", minutes: Int = 60
    ) = Workout(
        id = id, date = d.toString(), startTs = ts(d, hour, minute), name = name, type = "Workout",
        durationMin = minutes, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual"
    )

    private fun food(d: LocalDate, kcal: Int = 0, planned: Boolean = false) =
        Food(date = d.toString(), text = "Food", kcal = kcal.toDouble(), protein = 0.0, carbs = 0.0, fat = 0.0, planned = planned)

    @Test
    fun weightJumpsFlagTheNewerRowAndRespectTheSevenDayWindow() {
        val d1 = LocalDate.of(2026, 1, 1)
        val d2 = d1.plusDays(1)
        val d3 = d1.plusDays(8) // 7 days after d2
        val d4 = d1.plusDays(16) // 8 days after d3: too far apart
        val rows = listOf(
            body(d1, 70.0),
            body(d2, 73.0), // exactly +3.0 kg in 1 day -> flagged
            body(d3, 69.5), // -3.5 kg in 7 days -> flagged
            body(d4, 69.5),
            body(d4, null) // missing weight is ignored
        )
        val issues = findDataIssues(rows, emptyList(), emptyList())
        assertEquals(listOf("weight:${ts(d2)}", "weight:${ts(d3)}"), issues.map { it.id })
        assertEquals("weight_jump", issues[0].kind)
        assertEquals(d2.toString(), issues[0].date)
        assertEquals(3.0, issues[0].value, 0.0001)
        assertEquals(-3.5, issues[1].value, 0.0001)
        assertEquals("manual", issues[0].source)

        val healthConnect = findDataIssues(listOf(body(d1, 70.0), body(d2, 74.0, source = "health_connect")), emptyList(), emptyList())
        assertEquals("health_connect", healthConnect.single().source)
    }

    @Test
    fun smallChangesAndTooFarRowsAreNotFlagged() {
        val d = LocalDate.of(2026, 2, 1)
        val rows = listOf(
            body(d, 70.0), body(d.plusDays(1), 72.9), // +2.9
            body(d.plusDays(2), 70.0), // -2.9
            body(d.plusDays(10), 80.0) // 8 days later: not consecutive within 7 days
        )
        assertTrue(findDataIssues(rows, emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun duplicateWorkoutsUseSimilarNameAndTimeOrDuration() {
        val d = LocalDate.of(2026, 12, 20)
        val other = d.plusDays(1)
        val rows = listOf(
            workout(1, d, 9, 0, "Push day", 60),
            workout(2, d, 9, 10, "  push   DAY ", 30), // exactly 10 min, similar name -> flag 2
            workout(3, d, 18, 0, "Push day", 60), // same duration as 1 -> flag 3
            workout(4, d, 12, 0, "Push day", 45), // no time/duration match -> keep
            workout(5, d, 9, 0, "Leg day", 60), // different name -> keep
            workout(6, other, 9, 0, "Push day", 60) // other day -> keep
        )
        val issues = findDataIssues(emptyList(), rows, emptyList())
        assertEquals(listOf("workout:2", "workout:3"), issues.map { it.id })
        assertTrue(issues.all { it.kind == "duplicate_workout" && it.date == d.toString() })
        assertEquals(listOf(2L, 3L), issues.map { it.rowId })
    }

    @Test
    fun duplicateWorkoutsIgnoreTimestampsOutsideWindowWhenDurationsDiffer() {
        val d = LocalDate.of(2026, 12, 20)
        val rows = listOf(
            workout(10, d, 9, 0, "Push day", 60),
            workout(11, d, 9, 10, "Push day", 30), // duplicate of 10
            workout(12, d, 10, 31, "Leg day", 30),
            workout(13, d, 11, 0, "Push day", 45)
        )
        val issues = findDataIssues(emptyList(), rows, emptyList())
        assertEquals(listOf("workout:11"), issues.map { it.id })
    }

    @Test
    fun zeroCalorieDaysIgnorePlannedEntriesAndDaysWithCalories() {
        val d = LocalDate.of(2026, 3, 1)
        val food = listOf(
            food(d), food(d), // two eaten rows, 0 kcal -> flag
            food(d.plusDays(1), 0, planned = true), // only planned -> ignore
            food(d.plusDays(2), 0), food(d.plusDays(2), 120), // total > 0 -> keep
            food(d.plusDays(3), 0) // single eaten 0 kcal -> flag
        )
        val issues = findDataIssues(emptyList(), emptyList(), food)
        assertEquals(listOf("zero:$d", "zero:${d.plusDays(3)}"), issues.map { it.id })
        assertTrue(issues.all { it.kind == "zero_calorie_day" && it.rowId == 0L })
    }

    @Test
    fun hiddenIssuesAreFilteredAndOrderIsStable() {
        val d = LocalDate.of(2026, 4, 1)
        val rows = listOf(body(d, 70.0), body(d.plusDays(1), 74.0))
        val workouts = listOf(workout(1, d, 9, 0), workout(2, d, 9, 5))
        val food = listOf(food(d.plusDays(2), 0))
        val all = findDataIssues(rows, workouts, food)
        assertEquals(
            listOf("workout:2", "weight:${ts(d.plusDays(1))}", "zero:${d.plusDays(2)}"),
            all.map { it.id }
        )
        val hidden = setOf("workout:2", "zero:${d.plusDays(2)}")
        val shown = findDataIssues(rows, workouts, food, hidden)
        assertEquals(listOf("weight:${ts(d.plusDays(1))}"), shown.map { it.id })
        assertFalse(shown.any { it.id in hidden })
        assertEquals(all, findDataIssues(rows, workouts, food))
    }
}
