package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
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
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class TrainingSafetyTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun workout(id: Long, date: String) = Workout(
        id = id, date = date, startTs = 0L, name = "Gym", type = "Strength", durationMin = 40,
        distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual"
    )

    private fun session(id: Long, date: String, exercise: String, weight: Double, reps: Int): Pair<Workout, List<WorkoutSet>> {
        val w = workout(id, date)
        val rows = rowsFor(id, listOf(WorkoutExercise(exercise, listOf(SetEntry(weight, reps)))))
        return w to rows
    }

    @Test
    fun flagsStoreRoundTripSanitizesAndRemoves() {
        val t = Tokens(ctx)
        val added = TrainingFlags.add(
            t, TrainingFlag(id = " f1 ", date = "2026-12-20", exercise = "  Bench   Press ", kind = " PAIN ", note = "  sharp at bottom  ", createdTs = 123L)
        )
        assertEquals(1, added.size)
        assertEquals("f1", added.single().id)
        assertEquals("Bench Press", added.single().exercise)
        assertEquals("pain", added.single().kind)
        assertEquals("sharp at bottom", added.single().note)
        TrainingFlags.add(t, TrainingFlag(id = "", date = "2026-12-21", exercise = "Squat", kind = "stall", createdTs = 456L))
        val all = TrainingFlags.load(t)
        assertEquals(2, all.size)
        assertNotNull(all.firstOrNull { it.kind == "stall" && it.exercise == "Squat" })
        val afterRemove = TrainingFlags.remove(t, "f1")
        assertEquals(1, afterRemove.size)
        assertEquals("stall", afterRemove.single().kind)
    }

    @Test
    fun flagsStoreSkipsInvalidEntriesAndCapsAt50() {
        val t = Tokens(ctx)
        TrainingFlags.save(
            t,
            listOf(
                TrainingFlag("bad-kind", "2026-12-20", "Squat", "other"),
                TrainingFlag("bad-date", "20.12.2026", "Squat", "pain"),
                TrainingFlag("", "2026-12-20", "Squat", "pain")
            )
        )
        assertTrue(TrainingFlags.load(t).isEmpty())
        repeat(55) { i ->
            TrainingFlags.add(t, TrainingFlag("id$i", "2026-12-20", "Lift $i", "stall", createdTs = i.toLong()))
        }
        val all = TrainingFlags.load(t)
        assertEquals(TrainingFlags.MAX, all.size)
        assertEquals("id54", all.last().id)
        assertNull(all.firstOrNull { it.id == "id0" })
    }

    @Test
    fun stalledLiftsFindsFlatAndFallingLifts() {
        val flat = (1..3).map { i -> session(i.toLong(), "2026-12-0$i", "Bench Press", 80.0, 8) }
        val falling = listOf(
            session(10L, "2026-12-01", "Squat", 100.0, 5),
            session(11L, "2026-12-08", "Squat", 95.0, 5),
            session(12L, "2026-12-15", "Squat", 90.0, 5)
        )
        val all = flat + falling
        val stalls = stalledLifts(all.map { it.first }, all.associate { it.first.id to it.second })
        assertEquals(listOf("Bench Press", "Squat"), stalls.map { it.exercise })
        val bench = stalls.first { it.exercise == "Bench Press" }
        assertEquals(3, bench.sessions)
        assertEquals("2026-12-03", bench.lastDate)
        assertEquals(80.0 * (1 + 8 / 30.0), bench.latestE1Rm, 0.001)
        assertEquals(bench.latestE1Rm, bench.bestE1Rm, 0.001)
        val squat = stalls.first { it.exercise == "Squat" }
        assertEquals(100.0 * (1 + 5 / 30.0), squat.bestE1Rm, 0.001)
        assertEquals(90.0 * (1 + 5 / 30.0), squat.latestE1Rm, 0.001)
    }

    @Test
    fun progressingLiftsAreNotFlagged() {
        val progress = listOf(
            session(1L, "2026-12-01", "Bench Press", 80.0, 8),
            session(2L, "2026-12-08", "Bench Press", 82.5, 8),
            session(3L, "2026-12-15", "Bench Press", 85.0, 8)
        )
        val stalls = stalledLifts(progress.map { it.first }, progress.associate { it.first.id to it.second })
        assertTrue(stalls.isEmpty())
        // Only two sessions is not enough evidence.
        val two = progress.take(2)
        assertTrue(stalledLifts(two.map { it.first }, two.associate { it.first.id to it.second }).isEmpty())
    }

    @Test
    fun bodyweightAndSameDaySessionsDoNotCreateFalseStalls() {
        val bodyweight = (1..3).map { i -> session(i.toLong(), "2026-12-0$i", "Pull-up", 0.0, 10) }
        assertTrue(stalledLifts(bodyweight.map { it.first }, bodyweight.associate { it.first.id to it.second }).isEmpty())
        val sameDay = (1..3).map { i -> session(i.toLong(), "2026-12-01", "Bench Press", 80.0, 8) }
        assertTrue(stalledLifts(sameDay.map { it.first }, sameDay.associate { it.first.id to it.second }).isEmpty())
    }

    @Test
    fun suggestedSwapsAreCaseInsensitiveAndHandleGermanNames() {
        assertEquals("Machine chest press", suggestedSwap("BENCH PRESS"))
        assertEquals("Leg press", suggestedSwap("Kniebeuge"))
        assertEquals("Glute bridge", suggestedSwap("Deadlift"))
        assertEquals("Cable row", suggestedSwap("Langhantelrudern"))
        assertEquals("Lat pulldown", suggestedSwap("Pull-up"))
        assertNull(suggestedSwap("Bicep curl"))
        assertNull(suggestedSwap(""))
    }

    @Test
    fun lighterWeekFollowsRecentPainAndStalls() {
        val today = LocalDate.of(2026, 12, 24)
        val pain = TrainingFlag("p", today.minusDays(2).toString(), "Bench Press", "pain")
        val oldPain = TrainingFlag("old", today.minusDays(15).toString(), "Bench Press", "pain")
        val stallFlag = TrainingFlag("s", today.toString(), "Squat", "stall")
        val stall = StallInfo("Squat", today.toString(), 3, 100.0, 98.0)
        assertTrue(offerLighterWeek(listOf(pain), emptyList(), today))
        assertFalse(offerLighterWeek(listOf(oldPain), emptyList(), today))
        assertFalse(offerLighterWeek(listOf(stallFlag), emptyList(), today))
        assertTrue(offerLighterWeek(emptyList(), listOf(stall), today))
    }

    @Test
    fun oldFlatLiftsAreIgnoredWhenTodayIsGiven() {
        val old = (1..3).map { i -> session(i.toLong(), "2026-09-0$i", "Bench Press", 80.0, 8) }
        assertTrue(
            stalledLifts(old.map { it.first }, old.associate { it.first.id to it.second }, today = LocalDate.of(2026, 12, 24)).isEmpty()
        )
        val recent = (1..3).map { i -> session(10L + i, "2026-12-${20 + i}", "Bench Press", 80.0, 8) }
        assertEquals(
            1,
            stalledLifts(recent.map { it.first }, recent.associate { it.first.id to it.second }, today = LocalDate.of(2026, 12, 24)).size
        )
    }
}
