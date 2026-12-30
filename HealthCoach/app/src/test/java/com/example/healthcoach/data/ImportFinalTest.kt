package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Final import hardening: foreign ids, blank per-set dates, backup JSON detection and notes round-trip. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ImportFinalTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
    }

    @Test
    fun foreignFoodCsvIdNeverBecomesLocalRowId() {
        // A third-party export with an "id" column must not overwrite local food rows with ids 1..N.
        val csv = "id,date,meal,name,kcal,protein_g,carbs_g,fat_g\n" +
            "5,2026-12-28,lunch,Apple,80,0.4,20,0.3\n"
        val r = FoodCsvImporter.parseText(csv, ctx)
        assertTrue(r.recognized)
        assertEquals(1, r.foods.size)
        assertNotEquals(5L, r.foods.single().id)
        assertTrue(r.foods.single().id != 0L)

        // Our own export signature (DishId + Planned + Sodium) still keeps explicit ids.
        val own = "date,meal,name,kcal,protein_g,carbs_g,fat_g,fiber_g,sugar_g,sodium_mg,grams,planned,dishId,id\n" +
            "2026-12-28,lunch,Apple,80,0.4,20,0.3,2,10,1,120,false,0,77\n"
        val o = FoodCsvImporter.parseText(own, ctx)
        assertEquals(77L, o.foods.single().id)
    }

    @Test
    fun foreignWorkoutCsvIdNeverBecomesLocalRowId() {
        val csv = "Date,Name,Duration,Description,id\n" +
            "2026-12-28,Run,30,5k easy,5\n"
        val r = CsvImporter.parseText(csv, ctx)
        assertEquals(1, r.workouts.size)
        assertNotEquals(5L, r.workouts.single().id)
    }

    @Test
    fun perSetCsvCarriesTheDateForwardWhenLaterRowsLeaveItBlank() {
        val csv = "Date,Workout Name,Exercise,Set,Weight (kg),Reps\n" +
            "2026-12-15,Push day,Bench Press,1,80,8\n" +
            ",Push day,Bench Press,2,85,6\n"
        val r = CsvImporter.parseText(csv, ctx)
        assertEquals(1, r.workouts.size)
        val w = r.workouts.single()
        assertEquals("2026-12-15", w.date)
        assertTrue(w.description, w.description.contains("80x8"))
        assertTrue(w.description, w.description.contains("85x6"))
    }

    @Test
    fun backupJsonIsNotReadAsWorkoutHistoryAndGetsAHint() {
        val backup = """{"app":"HealthCoach","version":18,"dishes":[{"name":"Pasta","date":"2026-12-28"}],"mealPlan":[{"name":"Pasta","date":"2026-12-28","meal":"lunch"}]}"""
        val parsed = HistoryImport.parseText(ctx, "backup.json", backup)
        assertTrue(parsed.entries.isEmpty())
        assertFalse("a backup must never be sent to the AI", parsed.needsAi)
        assertTrue(parsed.note.isNotBlank())

        val shared = runBlocking { SharedImport.importSummary(ctx, backup) }
        assertEquals(0, shared.added)
        assertEquals(0, shared.updated)
        assertEquals("", shared.kind)
        assertTrue(shared.message.isNotBlank())
    }

    @Test
    fun recipeJsonIsNotReadAsWorkoutHistory() {
        val recipes = """{"app":"HealthCoachRecipes","recipes":[{"name":"Pasta","date":"2026-12-28","kcal":550}]}"""
        val parsed = HistoryImport.parseText(ctx, "recipes.json", recipes)
        assertTrue(parsed.entries.isEmpty())
        assertFalse(parsed.needsAi)
        assertTrue(parsed.note.isNotBlank())
    }

    @Test
    fun ownWorkoutCsvRoundTripKeepsNotesNextToSets() {
        val start = 1_797_630_000_000L
        val csv = "Date,Name,Type,Duration_min,Calories,Avg_hr,Description,Source,id,Sets,Start_ts,Distance_km\n" +
            "2026-12-28,Morning Run,Run,32,310.5,142.0,\"Easy pace\",manual,77,\"Bench Press: 85x6 @8 W; 95x4\",$start,5.25\n"
        val w = CsvImporter.parseText(csv, ctx).workouts.single()
        assertEquals(77L, w.id)
        assertTrue(w.description, w.description.contains("95x4"))
        assertTrue(w.description, w.description.contains("Easy pace"))
    }

    @Test
    fun sharedJsonWorkoutsWithMinutesOrDistanceAreRecognized() = runBlocking {
        val minutes = SharedImport.importSummary(ctx, """{"name":"Push day","date":"2026-12-20","minutes":45}""")
        assertEquals(1, minutes.added)
        val distance = SharedImport.importSummary(ctx, """{"name":"Easy Run","date":"2026-12-21","distance_km":5.0}""")
        assertEquals(1, distance.added)
        val workouts = AppDb.get(ctx).dao().allWorkoutsList()
        assertEquals(45, workouts.first { it.name == "Push day" }.durationMin)
        assertEquals(5.0, workouts.first { it.name == "Easy Run" }.distanceKm, 0.001)
        // Values that are not workout evidence still stay out.
        val food = SharedImport.importSummary(ctx, """{"name":"Pasta","date":"2026-12-22","kcal":550}""")
        assertEquals(0, food.added)
    }
}
