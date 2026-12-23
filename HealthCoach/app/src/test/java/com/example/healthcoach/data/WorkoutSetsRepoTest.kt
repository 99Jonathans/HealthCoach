package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Write paths keep the workout_set table in sync with workouts (add, edit, delete, restore, import, backfill). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class WorkoutSetsRepoTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
    }

    private fun workout(id: Long, desc: String) = Workout(
        id, "2026-12-20", id * 1000, "Gym", "WeightTraining", 40, 0.0, 200.0, 0.0, desc, "manual"
    )

    @Test
    fun addWorkoutDerivesSetsFromDescriptionAndExplicitExercisesWin() = runBlocking {
        Repo.addWorkout(ctx, workout(1L, "Bench Press: 80x8, 80x8"))
        val derived = dao.setsFor(1L)
        assertEquals(2, derived.size)
        assertEquals(80.0, derived.first().weightKg, 0.001)
        assertEquals("Bench Press", derived.first().exercise)
        Repo.addWorkout(ctx, workout(2L, "ignored text"), listOf(WorkoutExercise("Squat", listOf(SetEntry(100.0, 5)))))
        assertEquals(listOf("Squat"), dao.setsFor(2L).map { it.exercise })
        assertEquals(5, dao.setsFor(2L).single().reps)
    }

    @Test
    fun updateDeleteAndRestoreKeepSetsInSync() = runBlocking {
        Repo.addWorkout(ctx, workout(5L, "Bench Press: 80x8"))
        Repo.updateWorkout(ctx, workout(5L, "Bench Press: 85x6, 85x6"))
        assertEquals(listOf(85.0, 85.0), dao.setsFor(5L).map { it.weightKg })
        val w = dao.workoutById(5L)!!
        Repo.deleteWorkout(ctx, w)
        assertTrue(dao.setsFor(5L).isEmpty())
        Repo.restoreWorkout(ctx, w)
        assertEquals(2, dao.setsFor(5L).size)
    }

    @Test
    fun saveWorkoutsReplacesSetsForImportedRows() = runBlocking {
        val imported = listOf(workout(6L, "Run: 1x1"), workout(7L, "Pull-up: x10, x8"))
        Repo.saveWorkouts(ctx, imported)
        assertEquals(2, dao.setsFor(7L).size)
        assertEquals(0.0, dao.setsFor(7L).first().weightKg, 0.001)
        assertEquals(10, dao.setsFor(7L).first().reps)
    }

    @Test
    fun backfillParsesLegacyDescriptionsOnce() = runBlocking {
        dao.upsertWorkouts(listOf(workout(9L, "Deadlift: 120x5"), workout(10L, "Stretch: 5 min")))
        assertTrue(dao.allSets().isEmpty())
        assertEquals(1, WorkoutSetBackfill.ensure(ctx))
        assertEquals(listOf(120.0), dao.setsFor(9L).map { it.weightKg })
        assertTrue(dao.setsFor(10L).isEmpty())
        // Second call is a no-op (token set).
        assertEquals(0, WorkoutSetBackfill.ensure(ctx))
        // Force still skips workouts that already have sets.
        assertEquals(0, WorkoutSetBackfill.ensure(ctx, force = true))
    }
}
