package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Share-sheet imports: JSON/CSV workouts, food CSV (Cronometer), and the strict plain-text fallback. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SharedImportTest {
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

    @Test
    fun plainTextWithoutWorkoutPatternIsNotImported() = runBlocking {
        val res = SharedImport.importSummary(ctx, "Meet me at 14:30 in the gym tomorrow.\nBring water.")
        assertEquals(0, res.added)
        assertEquals(0, res.updated)
        assertEquals(ctx.getString(R.string.data_share_no_workouts), res.message)
        assertTrue(dao.allWorkoutsList().isEmpty())
    }

    @Test
    fun plainTextWithRecognisedSetsImportsOneWorkout() = runBlocking {
        val text = "Push day\n2026-12-15\nBench Press: 80x8, 80x8\nSquat: 100x5"
        val res = SharedImport.importSummary(ctx, text)
        assertEquals(1, res.added)
        val w = dao.allWorkoutsList().single()
        assertEquals("Push day", w.name)
        assertEquals("liftoff", w.source)
        assertEquals("2026-12-15", w.date)
        assertTrue(w.description.contains("Bench Press: 80x8, 80x8"))
        assertEquals(3, dao.setsFor(w.id).size)
        // Sharing the same text again updates the same workout instead of adding a duplicate.
        val again = SharedImport.importSummary(ctx, text)
        assertEquals(0, again.added)
        assertEquals(1, again.updated)
        assertEquals(1, dao.allWorkoutsList().size)
    }

    @Test
    fun sharedWorkoutCsvImportsWorkoutNotFood() = runBlocking {
        val csv = "Date,Name,Duration,Description\n2026-12-15,Push day,45,Bench Press: 80x8\n"
        val res = SharedImport.importSummary(ctx, csv)
        assertEquals(1, res.added)
        val w = dao.allWorkoutsList().single()
        assertEquals("Push day", w.name)
        assertEquals("csv", w.source)
        assertEquals(45, w.durationMin)
        assertTrue(dao.allFood().isEmpty())
    }

    @Test
    fun sharedCronometerFoodCsvImportsMealsOnce() = runBlocking {
        val csv = "Date,Group,Energy (kcal),Net Carbs (g),Carbs (g),Fiber (g),Sugars (g),Fat (g),Protein (g),Sodium (mg),Completed\n" +
            "12/15/2026,Breakfast,400,38,50,5,20,15,25,600,true\n" +
            "12/15/2026,Lunch,650,60,80,8,10,20,40,900,true\n" +
            "12/15/2026,Total,1050,98,130,13,30,35,65,1500,true\n"
        val first = SharedImport.importSummary(ctx, csv)
        assertEquals(2, first.added)
        assertEquals(0, first.updated)
        val foods = dao.allFood()
        assertEquals(2, foods.size)
        assertEquals(0, dao.allWorkoutsList().size)
        val b = foods.first { it.meal == "breakfast" }
        assertEquals("Cronometer · Breakfast", b.text)
        assertEquals("2026-12-15", b.date)
        assertEquals(400.0, b.kcal, 0.001)
        assertEquals(50.0, b.carbs, 0.001)
        assertEquals(25.0, b.protein, 0.001)
        assertEquals(15.0, b.fat, 0.001)
        assertEquals(600.0, b.sodium, 0.001)
        assertTrue(foods.none { it.text.contains("Total") })

        val ids = foods.map { it.id }.toSet()
        val second = SharedImport.importSummary(ctx, csv)
        assertEquals(0, second.added)
        assertEquals(2, second.updated)
        assertEquals(2, dao.allFood().size)
        assertEquals(ids, dao.allFood().map { it.id }.toSet())
    }

    @Test
    fun sharedOwnFoodCsvWithQuotedCommaIsImported() = runBlocking {
        val csv = "date,meal,name,kcal,protein_g,carbs_g,fat_g,fiber_g,sugar_g,sodium_mg,grams,planned\n" +
            "2026-12-15,snack,\"Skyr, plain\",150,25,8,2,0,7,60,200,false\n"
        val res = SharedImport.importSummary(ctx, csv)
        assertEquals(1, res.added)
        val f = dao.allFood().single()
        assertEquals("Skyr, plain", f.text)
        assertEquals("snack", f.meal)
        assertEquals(150.0, f.kcal, 0.001)
        assertEquals(25.0, f.protein, 0.001)
        assertEquals(200, f.grams)
        assertTrue(dao.allWorkoutsList().isEmpty())
    }

    @Test
    fun sharedCronometerServingsWithoutNutrientsImportsNothing() = runBlocking {
        val csv = "Day,Time,Group,Food Name,Amount,Category\n" +
            "2026-08-16,8:30 AM,Breakfast,\"Bagel, plain\",2.00 bagel,Baked Products\n"
        val res = SharedImport.importSummary(ctx, csv)
        assertEquals(0, res.added)
        assertEquals(ctx.getString(R.string.data_food_csv_no_nutrition), res.message)
        assertTrue(dao.allFood().isEmpty())
        assertTrue(dao.allWorkoutsList().isEmpty())
    }

    @Test
    fun sharedJsonImportsAndUpdatesWorkouts() = runBlocking {
        val json = """[{"name":"Push day","date":"2026-12-15","durationMin":45,""" +
            """"exercises":[{"name":"Bench Press","sets":[{"weight":80,"reps":8}]}]}]"""
        val first = SharedImport.importSummary(ctx, json)
        assertEquals(1, first.added)
        assertEquals(0, first.updated)
        val w = dao.allWorkoutsList().single()
        assertEquals("Push day", w.name)
        assertEquals("liftoff", w.source)
        assertTrue(w.description.contains("Bench Press: 80x8"))
        val second = SharedImport.importSummary(ctx, json)
        assertEquals(0, second.added)
        assertEquals(1, second.updated)
        assertEquals(1, dao.allWorkoutsList().size)
    }

    @Test
    fun sharedJsonWithoutWorkoutObjectsImportsNothing() = runBlocking {
        val res = SharedImport.importSummary(ctx, """{"note":"hello","value":42}""")
        assertEquals(0, res.added)
        assertEquals(ctx.getString(R.string.data_share_no_workouts), res.message)
        assertTrue(dao.allWorkoutsList().isEmpty())
    }

    @Test
    fun plainTextShareUsesGermanDateLineAndSkipsItAsName() = runBlocking {
        val text = "Push day\n15.12.2026\nBench Press: 80x8\nSquat: 100x5"
        val res = SharedImport.importSummary(ctx, text)
        assertEquals(1, res.added)
        val w = dao.allWorkoutsList().single()
        assertEquals("Push day", w.name)
        assertEquals("2026-12-15", w.date)
    }

    @Test
    fun plainTextShareWithOnlyDateAndSetsUsesDefaultWorkoutName() = runBlocking {
        val res = SharedImport.importSummary(ctx, "2026-12-15\nBench Press: 80x8")
        assertEquals(1, res.added)
        val w = dao.allWorkoutsList().single()
        assertEquals(ctx.getString(R.string.data_default_workout_name), w.name)
        assertEquals("2026-12-15", w.date)
    }

    @Test
    fun plainTextShareStripsDateAndTimeFromTheNameLine() = runBlocking {
        val text = "Push day 15.12.2026 18:30\nBench Press: 80x8\nSquat: 100x5"
        val res = SharedImport.importSummary(ctx, text)
        assertEquals(1, res.added)
        val w = dao.allWorkoutsList().single()
        assertEquals("Push day", w.name)
        assertEquals("2026-12-15", w.date)
    }

    @Test
    fun sharedCsvWithPreambleLinesImportsFood() = runBlocking {
        val csv = "Export from Cronometer\nGenerated on 2026-12-15\n\n" +
            "Date,Group,Energy (kcal),Carbs (g)\n" +
            "12/15/2026,Breakfast,400,50\n12/15/2026,Total,400,50\n"
        val res = SharedImport.importSummary(ctx, csv)
        assertEquals(1, res.added)
        val f = dao.allFood().single()
        assertEquals("Cronometer · Breakfast", f.text)
        assertEquals("2026-12-15", f.date)
        assertEquals(400.0, f.kcal, 0.001)
        assertTrue(dao.allWorkoutsList().isEmpty())
    }

    @Test
    fun blankShareImportsNothing() = runBlocking {
        val res = SharedImport.importSummary(ctx, "   \n  ")
        assertEquals(0, res.added)
        assertEquals(ctx.getString(R.string.data_nothing_to_import), res.message)
    }
}
