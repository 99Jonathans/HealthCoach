package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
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
import java.io.File
import java.nio.charset.Charset

/** Both Settings CSV buttons share one router: the header row decides food vs. workout, never the button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CsvImportTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao

    private val foodCsv = "Date,Group,Energy (kcal),Net Carbs (g),Carbs (g),Fat (g),Protein (g)\n" +
        "12/15/2026,Breakfast,400,38,50,15,25\n12/15/2026,Total,400,38,50,15,25\n"
    private val workoutCsv = "Date,Name,Duration,Description\n2026-12-15,Push day,45,Bench Press: 80x8\n"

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
    fun foodCsvIsImportedAsFoodAndReimportCountsUpdates() = runBlocking {
        val first = CsvImport.importText(ctx, foodCsv)
        assertEquals("food", first.kind)
        assertEquals(1, first.added)
        assertEquals(0, first.updated)
        assertEquals(ctx.getString(R.string.data_food_csv_import_result, 1, 0, 0), first.message)
        assertEquals(1, dao.allFood().size)
        assertTrue(dao.allWorkoutsList().isEmpty())

        val second = CsvImport.importText(ctx, foodCsv)
        assertEquals("food", second.kind)
        assertEquals(0, second.added)
        assertEquals(1, second.updated)
        assertEquals(1, dao.allFood().size)
    }

    @Test
    fun workoutCsvIsImportedAsWorkoutEvenWhenUserPicksFoodImport() = runBlocking {
        val res = CsvImport.importText(ctx, workoutCsv)
        assertEquals("workout", res.kind)
        assertEquals(1, res.added)
        assertEquals(ctx.getString(R.string.data_csv_import_result, 1, 0, 0), res.message)
        assertEquals("Push day", dao.allWorkoutsList().single().name)
        assertTrue(dao.allFood().isEmpty())
    }

    @Test
    fun servingsWithoutNutrientsReturnsExplanationAndWritesNothing() = runBlocking {
        val csv = "Day,Time,Group,Food Name,Amount,Category\n" +
            "2026-08-16,8:30 AM,Breakfast,\"Bagel, plain\",2.00 bagel,Baked Products\n"
        val res = CsvImport.importText(ctx, csv)
        assertEquals("", res.kind)
        assertEquals(ctx.getString(R.string.data_food_csv_no_nutrition), res.message)
        assertTrue(dao.allFood().isEmpty())
        assertTrue(dao.allWorkoutsList().isEmpty())
    }

    @Test
    fun importUriDecodesWindows1252GermanFoodCsv() {
        runBlocking {
            val csv = "Datum;Mahlzeit;Lebensmittel;Kalorien;Eiweiß\n15.12.2026;Frühstück;Kräuterquark;180;20\n"
            val file = File(ctx.cacheDir, "csvimport_test.csv")
            file.writeBytes(csv.toByteArray(Charset.forName("windows-1252")))
            val res = CsvImport.importUri(ctx, Uri.fromFile(file))
            assertEquals("food", res.kind)
            assertEquals(1, res.added)
            val f = dao.allFood().single()
            assertEquals("Kräuterquark", f.text)
            assertEquals("breakfast", f.meal)
            assertEquals(20.0, f.protein, 0.001)
            file.delete()
        }
    }

    @Test
    fun unknownCsvWritesNothingAndExplains() = runBlocking {
        val res = CsvImport.importText(ctx, "foo,bar,baz\n1,2,3\n")
        assertEquals("", res.kind)
        assertTrue(res.message.isNotBlank())
        assertTrue(dao.allFood().isEmpty())
        assertTrue(dao.allWorkoutsList().isEmpty())
    }
}
