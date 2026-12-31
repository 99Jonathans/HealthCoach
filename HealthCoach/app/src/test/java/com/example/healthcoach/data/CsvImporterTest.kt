package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CsvImporterTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun standardLayoutWithHeader() {
        val csv = "Date,Name,Duration,Description\n" +
            "2026-12-15,Push day,45,Bench Press: 80x8; RPE 8\n" +
            "2026-12-16,Pull day,50,Deadlift: 140x5\n"
        val r = CsvImporter.parseText(csv, ctx)
        assertEquals(2, r.workouts.size)
        assertEquals(0, r.skipped)
        val w = r.workouts.first { it.name == "Push day" }
        assertEquals("2026-12-15", w.date)
        assertEquals(45, w.durationMin)
        assertEquals("Bench Press: 80x8; RPE 8", w.description)
        assertEquals("csv", w.source)
    }

    @Test
    fun ownExportRoundTripKeepsStartTimeTypeDistanceAvgHrAndRpeSets() {
        val start = 1_797_630_000_000L // fixed instant; the local date is irrelevant here
        val csv = "Date,Name,Type,Duration_min,Calories,Avg_hr,Description,Source,id,Sets,Start_ts,Distance_km\n" +
            "2026-12-28,Morning Run,Run,32,310.5,142.0,\"Easy pace\",manual,77,\"Bench Press: 85x6 @8 W; 95x4\",$start,5.25\n"
        val r = CsvImporter.parseText(csv, ctx)
        assertEquals(1, r.workouts.size)
        val w = r.workouts[0]
        assertEquals(77L, w.id)
        assertEquals(start, w.startTs)
        assertEquals("Run", w.type)
        assertEquals(32, w.durationMin)
        assertEquals(310.5, w.kcal, 0.01)
        assertEquals(142.0, w.avgHr, 0.01)
        assertEquals(5.25, w.distanceKm, 0.001)
        // Free-text notes from Description survive next to the structured sets.
        assertEquals("Bench Press: 85x6 @8 W; 95x4; Easy pace", w.description)
        val sets = ExerciseStats.parseSets(w.description)
        assertEquals(2, sets.size)
        assertEquals(8.0, sets[0].rpe ?: 0.0, 0.001)
        assertTrue(sets[0].warmup)
        assertEquals(4, sets[1].reps)
    }

    @Test
    fun alternateHeadersSemicolonAndGermanDate() {
        val csv = "Datum;Workout;Dauer;Notiz;Kalorien\n" +
            "15.12.2026;Beine;1h 5m;Squat: 100x5;420\n"
        val r = CsvImporter.parseText(csv, ctx)
        assertEquals(1, r.workouts.size)
        val w = r.workouts[0]
        assertEquals("2026-12-15", w.date)
        assertEquals("Beine", w.name)
        assertEquals(65, w.durationMin)
        assertEquals(420.0, w.kcal, 0.01)
    }

    @Test
    fun headerlessLayoutIsDetectedByContent() {
        val csv = "2026-12-15,Push day,45,\"Bench Press: 80x8, 80x8, 82.5x6\"\n"
        val r = CsvImporter.parseText(csv, ctx)
        assertEquals(1, r.workouts.size)
        assertEquals("Push day", r.workouts[0].name)
        assertEquals("2026-12-15", r.workouts[0].date)
        assertEquals(45, r.workouts[0].durationMin)
        assertEquals("Bench Press: 80x8, 80x8, 82.5x6", r.workouts[0].description)
    }

    @Test
    fun perSetRowsAreGroupedWithSetsAndVolume() {
        val csv = "Date,Workout Name,Exercise,Set,Weight (kg),Reps\n" +
            "2026-12-15,Push day,Bench Press,1,80,8\n" +
            "2026-12-15,Push day,Bench Press,2,80,8\n" +
            "2026-12-15,Push day,Incline DB Press,1,30,10\n"
        val r = CsvImporter.parseText(csv, ctx)
        assertEquals(1, r.workouts.size)
        val w = r.workouts[0]
        assertEquals("Push day", w.name)
        assertTrue(w.description.contains("Bench Press: 80x8, 80x8"))
        assertTrue(w.description.contains("Incline DB Press: 30x10"))
        assertTrue(w.description.contains("total volume 1580 kg"))
    }

    @Test
    fun reimportProducesSameIds() {
        val csv = "Date,Name,Duration,Description\n" +
            "2026-12-15,Push day,45,Bench Press: 80x8\n" +
            "2026-12-16,Pull day,50,Deadlift: 140x5\n"
        val a = CsvImporter.parseText(csv, ctx)
        val b = CsvImporter.parseText(csv, ctx)
        assertEquals(a.workouts.map { it.id }, b.workouts.map { it.id })
    }

    @Test
    fun unreadableRowsAreSkippedAndCounted() {
        // Date format detection needs a clear majority of readable dates, so use 9 valid rows + 1 bad row.
        val valid = (1..9).joinToString("\n") { i -> "2026-12-1$i,Push day $i,45" }
        val csv = "Date,Name,Duration\n$valid\nnot-a-date,Bad row,30\n"
        val r = CsvImporter.parseText(csv, ctx)
        assertEquals(9, r.workouts.size)
        assertEquals(1, r.skipped)
        assertTrue(r.note.contains("1 unreadable rows skipped"))
    }

    @Test
    fun numbersHandleThousandsSeparatorsAndDecimalCommas() {
        assertEquals(12.5, CsvImporter.num("12,5"), 0.0)
        assertEquals(0.125, CsvImporter.num("0,125"), 0.0)
        assertEquals(1234.0, CsvImporter.num("1,234"), 0.0)
        assertEquals(1234.5, CsvImporter.num("1,234.5 kcal"), 0.0)
        assertEquals(1234.5, CsvImporter.num("1.234,5 g"), 0.0)
        assertEquals(0.0, CsvImporter.num("\u2014"), 0.0)
    }

    @Test
    fun emptyAndNonDateFilesReturnEmptyResultWithNote() {
        val empty = CsvImporter.parseText("", ctx)
        assertTrue(empty.workouts.isEmpty())
        assertTrue(empty.note.isNotBlank())

        val csv = "Date,Name,Duration\n2026-12-15,Push day,45\n"
        val r = CsvImporter.parseText(csv, ctx)
        assertTrue(r.workouts.isNotEmpty())
    }

    @Test
    fun uppercaseWorkoutHeadersParseUnderTurkishLocale() {
        val old = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            val csv = "DATE,NAME,DURATION,DESCRIPTION\n" +
                "2026-12-15,Push day,45,Bench Press: 80x8; RPE 8\n"
            val r = CsvImporter.parseText(csv, ctx)
            assertEquals(1, r.workouts.size)
            val w = r.workouts[0]
            assertEquals("Push day", w.name)
            assertEquals(45, w.durationMin)
            assertEquals("Bench Press: 80x8; RPE 8", w.description)
        } finally {
            Locale.setDefault(old)
        }
    }
}
