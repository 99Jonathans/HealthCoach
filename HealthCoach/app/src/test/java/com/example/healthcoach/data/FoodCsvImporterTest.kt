package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class FoodCsvImporterTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
    }

    private val cronometerHeader =
        "Date,Group,Energy (kcal),Net Carbs (g),Carbs (g),Fiber (g),Sugars (g),Fat (g),Protein (g),Sodium (mg),Completed"

    @Test
    fun cronometerDailyNutritionUsesGroupsSkipsTotalsAndIgnoresNetCarbs() {
        val csv = "$cronometerHeader\n" +
            "12/15/2026,Breakfast,400,38,50,5,20,15,25,600,true\n" +
            "12/15/2026,Lunch,650,60,80,8,10,20,40,900,true\n" +
            "12/15/2026,Total,1050,98,130,13,30,35,65,1500,true\n"
        val r = FoodCsvImporter.parseText(csv, ctx)
        assertTrue(r.recognized)
        assertEquals(2, r.foods.size)
        assertEquals(0, r.skipped)
        val b = r.foods.first { it.meal == "breakfast" }
        assertEquals("Cronometer · Breakfast", b.text)
        assertEquals("2026-12-15", b.date)
        assertEquals(400.0, b.kcal, 0.001)
        assertEquals(50.0, b.carbs, 0.001) // "Carbs (g)", not "Net Carbs (g)"
        assertEquals(25.0, b.protein, 0.001)
        assertEquals(15.0, b.fat, 0.001)
        assertEquals(5.0, b.fiber, 0.001)
        assertEquals(20.0, b.sugar, 0.001)
        assertEquals(600.0, b.sodium, 0.001)
        assertTrue(r.foods.none { it.text.contains("Total") })
        assertEquals("lunch", r.foods.first { it.text == "Cronometer · Lunch" }.meal)
    }

    @Test
    fun cronometerDailyTotalsWithoutGroupColumnGetOneEntryPerDay() {
        val csv = "Date,Energy (kcal),Protein (g),Carbs (g),Fat (g),Completed\n" +
            "2026-12-15,2000,150,200,60,true\n"
        val r = FoodCsvImporter.parseText(csv, ctx)
        assertEquals(1, r.foods.size)
        val f = r.foods[0]
        assertEquals("Cronometer daily total", f.text)
        assertEquals("2026-12-15", f.date)
        assertEquals(2000.0, f.kcal, 0.001)
        assertEquals(150.0, f.protein, 0.001)
        assertEquals("snack", f.meal)
    }

    @Test
    fun ownFoodExportHeaderIsRecognisedAndStable() {
        val csv = "date,meal,name,kcal,protein_g,carbs_g,fat_g,fiber_g,sugar_g,sodium_mg,grams,planned\n" +
            "2026-12-15,snack,\"Skyr, plain\",150,25,8,2,0,7,60,200,false\n" +
            "2026-12-15,lunch,Oats,350,12,60,6,8,1,5,80,true\n"
        val a = FoodCsvImporter.parseText(csv, ctx)
        val b = FoodCsvImporter.parseText(csv, ctx)
        assertEquals(2, a.foods.size)
        val skyr = a.foods.first { it.text == "Skyr, plain" }
        assertEquals("snack", skyr.meal)
        assertEquals(150.0, skyr.kcal, 0.001)
        assertEquals(25.0, skyr.protein, 0.001)
        assertEquals(8.0, skyr.carbs, 0.001)
        assertEquals(2.0, skyr.fat, 0.001)
        assertEquals(7.0, skyr.sugar, 0.001)
        assertEquals(60.0, skyr.sodium, 0.001)
        assertEquals(200, skyr.grams)
        assertFalse(skyr.planned)
        val oats = a.foods.first { it.text == "Oats" }
        assertEquals("lunch", oats.meal)
        assertEquals(8.0, oats.fiber, 0.001)
        assertTrue(oats.planned)
        assertEquals(a.foods.map { it.id }, b.foods.map { it.id })
    }

    @Test
    fun germanHeadersSemicolonAndUnitsAreDetected() {
        val csv = "Datum;Mahlzeit;Lebensmittel;Kalorien;Eiweiß;Kohlenhydrate;Fett;Ballaststoffe;Zucker;Natrium;Gramm\n" +
            "15.12.2026;Frühstück;Haferflocken;350;12;60;6;8;1;5;80\n"
        val r = FoodCsvImporter.parseText(csv, ctx)
        assertEquals(1, r.foods.size)
        val f = r.foods[0]
        assertEquals("2026-12-15", f.date)
        assertEquals("breakfast", f.meal)
        assertEquals("Haferflocken", f.text)
        assertEquals(350.0, f.kcal, 0.001)
        assertEquals(12.0, f.protein, 0.001)
        assertEquals(60.0, f.carbs, 0.001)
        assertEquals(6.0, f.fat, 0.001)
        assertEquals(8.0, f.fiber, 0.001)
        assertEquals(1.0, f.sugar, 0.001)
        assertEquals(5.0, f.sodium, 0.001)
        assertEquals(80, f.grams)
    }

    @Test
    fun headerAfterPreambleLinesIsFound() {
        val csv = "Export from MyFoodApp\nGenerated on 2026-12-15\n\n" +
            "Date,Food,Calories\n2026-12-15,Apple,95\n"
        val r = FoodCsvImporter.parseText(csv, ctx)
        assertEquals(1, r.foods.size)
        assertEquals("Apple", r.foods[0].text)
        assertEquals(95.0, r.foods[0].kcal, 0.001)
    }

    @Test
    fun repeatedFoodSameDayAndMealGetsOccurrenceIds() {
        val csv = "Date,Meal,Food,Calories\n" +
            "2026-12-15,Breakfast,Coffee,50\n" +
            "2026-12-15,Breakfast,Coffee,50\n"
        val a = FoodCsvImporter.parseText(csv, ctx)
        val b = FoodCsvImporter.parseText(csv, ctx)
        assertEquals(2, a.foods.size)
        assertEquals(2, a.foods.map { it.id }.distinct().size)
        assertEquals(a.foods.map { it.id }, b.foods.map { it.id })
    }

    @Test
    fun unreadableRowsAreSkippedAndCounted() {
        val valid = (1..9).joinToString("\n") { i -> "2026-12-1$i,Food $i,100" }
        val csv = "Date,Food,Calories\n$valid\nnot-a-date,Bad row,50\n"
        val r = FoodCsvImporter.parseText(csv, ctx)
        assertEquals(9, r.foods.size)
        assertEquals(1, r.skipped)
        assertTrue(r.note.contains("1 unreadable rows skipped"))
    }

    @Test
    fun cronometerServingsWithoutNutrientsIsRecognisedButEmpty() {
        val csv = "Day,Time,Group,Food Name,Amount,Category\n" +
            "2026-08-16,8:30 AM,Breakfast,\"Bagel, plain\",2.00 bagel,Baked Products\n"
        val r = FoodCsvImporter.parseText(csv, ctx)
        assertTrue(r.recognized)
        assertTrue(r.foods.isEmpty())
        assertTrue(r.note.contains("no calories or macros"))
    }

    @Test
    fun workoutCsvIsNotTreatedAsFood() {
        val csv = "Date,Name,Duration,Description\n2026-12-15,Push day,45,Bench Press: 80x8\n"
        val r = FoodCsvImporter.parseText(csv, ctx)
        assertFalse(r.recognized)
        assertTrue(r.foods.isEmpty())
    }

    @Test
    fun germanFddbStyleExportWithDecimalCommaAndMengeGrams() {
        val csv = "Datum;Mahlzeit;Produkt;Menge (g);Kalorien (kcal);Fett (g);Kohlenhydrate (g);Eiweiß (g)\n" +
            "15.12.2026;Abendessen;Linsensuppe;350;280,5;6,5;38,2;16,4\n"
        val r = FoodCsvImporter.parseText(csv, ctx)
        assertEquals(1, r.foods.size)
        val f = r.foods[0]
        assertEquals("2026-12-15", f.date)
        assertEquals("dinner", f.meal)
        assertEquals("Linsensuppe", f.text)
        assertEquals(350, f.grams)
        assertEquals(280.5, f.kcal, 0.001)
        assertEquals(6.5, f.fat, 0.001)
        assertEquals(38.2, f.carbs, 0.001)
        assertEquals(16.4, f.protein, 0.001)
    }

    @Test
    fun saturatedFatColumnIsNotUsedAsTotalFat() {
        val csv = "Date,Food,Calories,Gesättigte Fettsäuren (g)\n2026-12-15,Apple,95,0.1\n"
        val r = FoodCsvImporter.parseText(csv, ctx)
        assertEquals(1, r.foods.size)
        assertEquals(0.0, r.foods[0].fat, 0.001)
        assertEquals(95.0, r.foods[0].kcal, 0.001)
    }

    @Test
    fun addedSugarsColumnIsNotUsedAsTotalSugar() {
        val csv = "Date,Food,Calories,Added Sugars (g),Protein (g)\n2026-12-15,Apple,95,8,0\n"
        val r = FoodCsvImporter.parseText(csv, ctx)
        assertEquals(1, r.foods.size)
        assertEquals(0.0, r.foods[0].sugar, 0.001)
        assertEquals(95.0, r.foods[0].kcal, 0.001)
    }

    @Test
    fun ownExportRoundTripKeepsIdDishLinkAndAllMacros() {
        val csv = "date,meal,name,kcal,protein_g,carbs_g,fat_g,fiber_g,sugar_g,sodium_mg,grams,planned,dishId,id\n" +
            "2026-12-20,lunch,\"Bowl\",520.5,32.1,48.2,18.4,6.5,7.2,640,350,false,42,9001\n"
        val r = FoodCsvImporter.parseText(csv, ctx)
        assertEquals(1, r.foods.size)
        val f = r.foods[0]
        assertEquals(9001L, f.id)
        assertEquals(42L, f.dishId)
        assertEquals("2026-12-20", f.date)
        assertEquals("lunch", f.meal)
        assertEquals(520.5, f.kcal, 0.001)
        assertEquals(32.1, f.protein, 0.001)
        assertEquals(48.2, f.carbs, 0.001)
        assertEquals(18.4, f.fat, 0.001)
        assertEquals(6.5, f.fiber, 0.001)
        assertEquals(7.2, f.sugar, 0.001)
        assertEquals(640.0, f.sodium, 0.001)
        assertEquals(350, f.grams)
        assertFalse(f.planned)
    }

    @Test
    fun emptyAndRandomFilesReturnEmptyResultWithNote() {
        assertTrue(FoodCsvImporter.parseText("", ctx).foods.isEmpty())
        val r = FoodCsvImporter.parseText("hello\nworld\n", ctx)
        assertFalse(r.recognized)
        assertTrue(r.note.isNotBlank())
    }
}
