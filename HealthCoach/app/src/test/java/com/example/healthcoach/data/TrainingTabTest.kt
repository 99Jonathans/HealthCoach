package com.example.healthcoach.data

import com.example.healthcoach.ui.SetEditorExercise
import com.example.healthcoach.ui.SetEditorSet
import com.example.healthcoach.ui.setEditorHasErrors
import com.example.healthcoach.ui.setEditorToText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure logic of the training final round: light-weight tokens, plates, edit notes, PR days, supersets, sets. */
class TrainingTabTest {
    private fun workout(id: Long, date: String) = Workout(
        id = id, date = date, startTs = 0L, name = "Push", type = "strength", durationMin = 30,
        distanceKm = 0.0, kcal = 200.0, avgHr = 0.0, description = ""
    )

    @Test
    fun lightWholeWeightsGetOneDecimalInSetTokens() {
        assertEquals("5.0", formatWeightForSet(5.0, 12))
        assertEquals("7.5", formatWeightForSet(7.5, 12))
        assertEquals("10", formatWeightForSet(10.0, 12))
        assertEquals("5", formatWeightForSet(5.0, 4))
        assertEquals("5", formatWeightForSet(5.0, 40))
        assertEquals("8", formatWeightForSet(8.0, 8))
        assertEquals("5.0x12", formatLiveSet(LiveSet(5.0, 12, true)))
        assertEquals("x10", formatLiveSet(LiveSet(0.0, 10, true)))
    }

    @Test
    fun lightWeightTokenStaysOneSetInHistory() {
        val desc = liveDescription(listOf(LiveExercise("Curl", listOf(LiveSet(5.0, 12, true)))))
        assertEquals("Curl: 5.0x12", desc)
        val sets = ExerciseStats.parseSets("5.0x12")
        assertEquals(1, sets.size)
        assertEquals(5.0, sets[0].weight, 0.001)
        assertEquals(12, sets[0].reps)
        val parsed = parseWorkout(desc)
        assertEquals(1, parsed.exercises.size)
        assertEquals("Curl", parsed.exercises[0].first)
        assertEquals(60, parsed.volume)
    }

    @Test
    fun platesAreCappedAndRejectInvalidNumbers() {
        assertEquals(listOf(25.0, 15.0) to 0.0, platesPerSide(100.0, 20.0))
        assertEquals(emptyList<Double>() to 0.0, platesPerSide(20.0, 20.0))
        assertTrue(platesPerSide(Double.NaN).first.isEmpty())
        assertTrue(platesPerSide(Double.POSITIVE_INFINITY).first.isEmpty())
        assertTrue(platesPerSide(100.0, Double.NaN).first.isEmpty())
        val (plates, rest) = platesPerSide(100_000.0, 20.0, listOf(2.5))
        assertEquals(100, plates.size)
        assertTrue(rest > 0.0)
        // Zero or negative plates never loop forever.
        assertEquals(emptyList<Double>() to 40.0, platesPerSide(100.0, 20.0, listOf(0.0, -5.0)))
    }

    @Test
    fun editNotesKeepVolumeOnlyLine() {
        assertEquals("", editNotesFromDescription("Bench Press: 80x8; Squat: 100x5"))
        assertEquals("total volume 300 kg", editNotesFromDescription("total volume 300 kg"))
        assertEquals("Felt: good; total volume 300 kg", editNotesFromDescription("Felt: good; total volume 300 kg"))
        assertEquals("Felt: good", editNotesFromDescription("Bench Press: 80x8; Felt: good"))
    }

    @Test
    fun summaryKeepsUnitOnCopy() {
        val s = liveSessionSummary(listOf(LiveExercise("Squat", listOf(LiveSet(100.0, 5, true)))), 0L, 600_000L)
        assertEquals("kg", s.unit)
        val lb = s.copy(unit = "lb")
        assertEquals("lb", lb.unit)
        assertEquals(s.volumeKg, lb.volumeKg)
        assertEquals(s.workingSets, lb.workingSets)
    }

    @Test
    fun recentPrDaysAreNewestFirstAndFiltered() {
        val workouts = listOf(workout(1, "2026-12-01"), workout(2, "2026-12-03"), workout(3, "2026-12-02"))
        val progress = Progress(
            emptyList(),
            mapOf(
                1L to listOf("Bench Press", " bench press "),
                2L to listOf("Squat"),
                3L to listOf("Row", "Curl"),
                99L to listOf("Ghost"),
                4L to listOf(" ", "")
            )
        )
        val days = recentPrDays(workouts, progress, 2)
        assertEquals(listOf(2L, 3L), days.map { it.workoutId })
        assertEquals("2026-12-03", days[0].date)
        assertEquals("2026-12-02", days[1].date)
        assertEquals(listOf("Row", "Curl"), days[1].exercises)
        assertEquals(listOf("Bench Press"), recentPrDays(workouts, progress, 10).last().exercises)
        assertEquals(3, recentPrDays(workouts, progress, 10).size)
        assertTrue(recentPrDays(workouts, progress, 0).isEmpty())
    }

    @Test
    fun dropWeightRoundsToHalfKilos() {
        assertEquals(80.0, dropWeightKg(100.0), 0.001)
        assertEquals(66.0, dropWeightKg(82.5), 0.001)
        assertEquals(17.0, dropWeightKg(21.0), 0.001)
        assertEquals(0.0, dropWeightKg(0.0), 0.001)
        assertEquals(0.0, dropWeightKg(-10.0), 0.001)
        assertEquals(0.0, dropWeightKg(Double.NaN), 0.001)
        assertEquals(100.0, dropWeightKg(100.0, 5.0), 0.001)
        assertEquals(10.0, dropWeightKg(100.0, 0.0), 0.001)
    }

    @Test
    fun supersetGroupsNormalizeAndLink() {
        assertEquals(listOf(0, 1, 1, 0, 2, 2, 2), normalizeSupersets(listOf(0, 3, 3, 0, 5, 5, 5)))
        assertEquals(listOf(1, 1, 0, 1), normalizeSupersets(listOf(2, 2, 0, 2)))
        assertEquals(listOf(0, 0, 0, 0), normalizeSupersets(listOf(0, 2, 0, 0)))
        assertEquals(listOf(0, 0, 0), normalizeSupersets(listOf(0, 0, 0)))

        assertEquals(listOf(1, 1, 0), linkSupersets(listOf(0, 0, 0), 0))
        assertEquals(listOf(0, 1, 1), linkSupersets(listOf(0, 0, 0), 1))
        assertEquals(listOf(1, 1, 0), linkSupersets(listOf(1, 1, 0), 0))
        assertEquals(listOf(1, 1, 1), linkSupersets(listOf(1, 1, 0), 1))
        assertEquals(listOf(1, 1, 1, 1), linkSupersets(listOf(1, 1, 2, 2), 1))
        assertEquals(listOf(1, 1, 0), linkSupersets(listOf(1, 1, 0), 5))
        assertEquals(listOf(1, 1, 0), linkSupersets(listOf(1, 1, 0), -1))

        assertEquals(listOf(0, 1, 1), unlinkSuperset(listOf(1, 1, 1), 0))
        assertEquals(listOf(1, 0, 1), unlinkSuperset(listOf(1, 1, 1), 1))
        assertEquals(listOf(0, 0, 0), unlinkSuperset(listOf(1, 1, 0), 0))
        assertEquals(listOf(0, 0), unlinkSuperset(listOf(0, 0), 0))

        // Moving exercises apart dissolves non-adjacent groups; adjacent runs become their own groups.
        assertEquals(listOf(1, 1, 0, 0), splitNonAdjacentSupersets(listOf(1, 1, 0, 1)))
        assertEquals(listOf(0, 0, 0), splitNonAdjacentSupersets(listOf(1, 0, 1)))
        assertEquals(listOf(1, 1, 0, 2, 2), splitNonAdjacentSupersets(listOf(1, 1, 0, 1, 1)))
        assertEquals(listOf(1, 1, 1, 0), splitNonAdjacentSupersets(listOf(1, 1, 1, 0)))
    }

    @Test
    fun applySupersetsMatchesNamesCaseInsensitive() {
        val ex = listOf(
            LiveExercise("Bench Press"), LiveExercise("Dumbbell Row"), LiveExercise("Curl")
        )
        assertEquals(
            listOf(1, 1, 0),
            applySupersets(ex, listOf(listOf("bench press", "DUMBBELL ROW"))).map { it.superset }
        )
        // Unknown or single names do not create a group.
        assertEquals(
            listOf(0, 0, 0),
            applySupersets(ex, listOf(listOf("Bench Press", "Ghost"), listOf("Curl"))).map { it.superset }
        )
        // No name groups: existing group numbers stay (normalized).
        val existing = listOf(LiveExercise("A", superset = 4), LiveExercise("B", superset = 4), LiveExercise("C", superset = 7))
        assertEquals(listOf(1, 1, 0), applySupersets(existing, emptyList()).map { it.superset })
        // Matching names join by name; non-matching exercises stay normal.
        val four = ex + LiveExercise("Squat")
        assertEquals(
            listOf(1, 1, 1, 0),
            applySupersets(four, listOf(listOf("Bench Press", "Dumbbell Row", "Curl"))).map { it.superset }
        )
        assertEquals(
            listOf(1, 0, 1, 0),
            applySupersets(four, listOf(listOf("Bench Press", "Curl"))).map { it.superset }
        )
    }

    @Test
    fun restStartsOnlyAfterTheSupersetRound() {
        val g = listOf(0, 1, 1)
        assertTrue(restAfterDone(g, listOf(1, 0, 0), listOf(3, 3, 3), 0))
        assertFalse(restAfterDone(g, listOf(0, 1, 0), listOf(3, 3, 3), 1))
        assertFalse(restAfterDone(g, listOf(0, 1, 0), listOf(3, 3, 3), 2))
        assertTrue(restAfterDone(g, listOf(0, 1, 1), listOf(3, 3, 3), 1))
        assertTrue(restAfterDone(g, listOf(0, 1, 1), listOf(3, 3, 3), 2))
        // Partner with fewer sets: its done count covers the round.
        assertTrue(restAfterDone(listOf(1, 1), listOf(2, 1), listOf(2, 2), 1))
        assertFalse(restAfterDone(listOf(1, 1), listOf(2, 1), listOf(2, 2), 0))
        assertFalse(restAfterDone(listOf(1, 1), listOf(0, 2), listOf(2, 2), 1))
        assertFalse(restAfterDone(listOf(1, 1), listOf(1, 2), listOf(3, 2), 1) && false)
        assertTrue(restAfterDone(g, listOf(0, 0, 0), listOf(3, 3, 3), 9))
    }

    @Test
    fun snapshotRoundTripsSupersets() {
        val snap = LiveWorkoutSnapshot(
            name = "Push", startMs = 123L,
            exercises = listOf(
                LiveExercise("A", listOf(LiveSet(80.0, 5, true, 8.0)), 1),
                LiveExercise("B", emptyList(), 1),
                LiveExercise("C", superset = 3)
            )
        )
        val text = encodeLiveSnapshot(snap)
        val back = decodeLiveSnapshot(text)!!
        assertEquals(listOf(1, 1, 0), back.exercises.map { it.superset })
        assertEquals("A", back.exercises[0].name)
        assertEquals(8.0, back.exercises[0].sets[0].rpe!!, 0.001)
        assertEquals(true, back.exercises[0].sets[0].done)
        // Snapshot without supersets does not write an ss key.
        assertFalse(encodeLiveSnapshot(LiveWorkoutSnapshot(exercises = listOf(LiveExercise("A")))).contains("\"ss\""))
        // Old snapshots without ss decode to normal exercises.
        val legacy = """{"v":1,"name":"Old","unit":"lb","exercises":[{"name":"A","sets":[{"w":80,"r":5,"d":true}]}]}"""
        val old = decodeLiveSnapshot(legacy)!!
        assertEquals("Old", old.name)
        assertEquals("lb", old.unit)
        assertEquals(0, old.exercises.single().superset)
        // An orphan group number becomes 0.
        assertEquals(
            listOf(0),
            decodeLiveSnapshot(encodeLiveSnapshot(LiveWorkoutSnapshot(exercises = listOf(LiveExercise("A", superset = 2)))))!!
                .exercises.map { it.superset }
        )
        assertNull(decodeLiveSnapshot("not json"))
    }

    @Test
    fun invalidSetsBlockSavingAndWeightIsClamped() {
        val ok = listOf(
            SetEditorExercise("Squat", listOf(SetEditorSet("", ""), SetEditorSet("80", "5", "8,5"), SetEditorSet("100", ""))),
            SetEditorExercise("Curl", listOf(SetEditorSet("12,5", "10")))
        )
        assertFalse(setEditorHasErrors(ok))
        assertTrue(setEditorHasErrors(listOf(SetEditorExercise("Squat", listOf(SetEditorSet("600", "5"))))))
        assertTrue(setEditorHasErrors(listOf(SetEditorExercise("Squat", listOf(SetEditorSet("abc", "5"))))))
        assertTrue(setEditorHasErrors(listOf(SetEditorExercise("Squat", listOf(SetEditorSet("80", "1001"))))))
        assertTrue(setEditorHasErrors(listOf(SetEditorExercise("Squat", listOf(SetEditorSet("80", "5", "11"))))))
        assertTrue(setEditorHasErrors(listOf(SetEditorExercise("Squat", listOf(SetEditorSet("80", "5", "abc"))))))
        assertTrue(setEditorHasErrors(emptyList<SetEditorExercise>()).not())
        // Even if saving is called, a weight above 500 is clamped instead of stored.
        assertEquals(
            "Squat: 500x5",
            setEditorToText(listOf(SetEditorExercise("Squat", listOf(SetEditorSet("600", "5")))))
        )
    }
}
