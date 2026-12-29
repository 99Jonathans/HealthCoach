package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/** LiftOff imports Strong and Hevy CSV exports: the builders must round-trip through the app's own importer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class LiftOffExportTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private val zone = ZoneId.systemDefault()

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
    }

    private fun sampleWorkout(): Workout {
        val start = LocalDateTime.of(2026, 12, 15, 18, 30)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return Workout(
            id = 1L, date = "2026-12-15", startTs = start, name = "Push, Day", type = "WeightTraining",
            durationMin = 65, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0,
            description = "Heavy day; Bench Press: 80x8, 82.5x6; Pull Up: 10 reps", source = "manual"
        )
    }

    private fun sampleSets(): List<WorkoutSet> = listOf(
        WorkoutSet(id = 1, workoutId = 1L, exercise = "Bench Press", exerciseIndex = 0, setIndex = 0, weightKg = 80.0, reps = 8, rpe = 8.0),
        WorkoutSet(id = 2, workoutId = 1L, exercise = "Bench Press", exerciseIndex = 0, setIndex = 1, weightKg = 82.5, reps = 6, rpe = 8.5, warmup = true),
        WorkoutSet(id = 3, workoutId = 1L, exercise = "Pull Up", exerciseIndex = 1, setIndex = 0, weightKg = 0.0, reps = 10)
    )

    @Test
    fun strongCsvHasExactHeaderAndOneRowPerSet() {
        val csv = LiftOffExport.strongCsv(listOf(sampleWorkout()), mapOf(1L to sampleSets()), zone)
        val rows = CsvImporter.parseCsv(csv, ',')
        assertEquals(LiftOffExport.STRONG_HEADER, csv.lineSequence().first())
        assertEquals(12, rows[0].size)
        assertEquals(4, rows.size) // header + 3 sets
        val r1 = rows[1]
        assertEquals("2026-12-15 18:30:00", r1[0])
        assertEquals("Push, Day", r1[1])
        assertEquals("1h 5m", r1[2])
        assertEquals("Bench Press", r1[3])
        assertEquals("1", r1[4])
        assertEquals("80", r1[5])
        assertEquals("8", r1[6])
        assertEquals("", r1[7])
        assertEquals("", r1[8])
        assertEquals("", r1[9])
        assertEquals("Heavy day", r1[10])
        assertEquals("8", r1[11])
        val r2 = rows[2]
        assertEquals("2", r2[4])
        assertEquals("82.5", r2[5])
        assertEquals("6", r2[6])
        assertEquals("Warm-up", r2[9]) // warm-up sets are marked in the per-set Notes column
        assertEquals("8.5", r2[11])
        val r3 = rows[3]
        assertEquals("Pull Up", r3[3])
        assertEquals("1", r3[4])
        assertEquals("0", r3[5])
        assertEquals("10", r3[6])
        assertEquals("Heavy day", r3[10])
        assertEquals("", r3[11])
    }

    @Test
    fun durationTextFormatsStrongTokens() {
        assertEquals("", LiftOffExport.durationText(0))
        assertEquals("45m", LiftOffExport.durationText(45))
        assertEquals("1h", LiftOffExport.durationText(60))
        assertEquals("1h 5m", LiftOffExport.durationText(65))
        assertEquals("2h 38m", LiftOffExport.durationText(158))
    }

    @Test
    fun hevyCsvHasExactHeaderTimestampsAndSetTypes() {
        val csv = LiftOffExport.hevyCsv(listOf(sampleWorkout()), mapOf(1L to sampleSets()), zone)
        val rows = CsvImporter.parseCsv(csv, ',')
        assertEquals(LiftOffExport.HEVY_HEADER, csv.lineSequence().first())
        assertEquals(14, rows[0].size)
        assertEquals(4, rows.size)
        val r1 = rows[1]
        assertEquals("Push, Day", r1[0])
        assertEquals("15 Dec 2026, 18:30", r1[1])
        assertEquals("15 Dec 2026, 19:35", r1[2])
        assertEquals("Heavy day", r1[3])
        assertEquals("Bench Press", r1[4])
        assertEquals("", r1[5])
        assertEquals("", r1[6])
        assertEquals("0", r1[7])
        assertEquals("normal", r1[8])
        assertEquals("80", r1[9])
        assertEquals("8", r1[10])
        assertEquals("", r1[11])
        assertEquals("", r1[12])
        assertEquals("8", r1[13])
        val r2 = rows[2]
        assertEquals("1", r2[7])
        assertEquals("warmup", r2[8])
        assertEquals("82.5", r2[9])
        assertEquals("6", r2[10])
        assertEquals("8.5", r2[13])
        val r3 = rows[3]
        assertEquals("Pull Up", r3[4])
        assertEquals("0", r3[7])
        assertEquals("normal", r3[8])
        assertEquals("0", r3[9])
        assertEquals("10", r3[10])
    }

    @Test
    fun workoutsWithoutSetsFallBackToDescriptionAndEmptyWorkoutsAreSkipped() {
        val start = LocalDateTime.of(2026, 12, 15, 9, 0).atZone(zone).toInstant().toEpochMilli()
        val fromText = Workout(
            id = 10L, date = "2026-12-15", startTs = start, name = "Legs", type = "WeightTraining",
            durationMin = 40, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0,
            description = "Squat: 100x5, 100x5", source = "manual"
        )
        val empty = fromText.copy(id = 11L, name = "Walk", description = "Just a note", durationMin = 30)
        val csv = LiftOffExport.strongCsv(listOf(fromText, empty), emptyMap(), zone)
        val rows = CsvImporter.parseCsv(csv, ',')
        assertEquals(3, rows.size) // header + 2 squat sets
        assertTrue(rows.drop(1).all { it[1] == "Legs" && it[3] == "Squat" })
        assertEquals("100", rows[1][5])
        assertEquals("5", rows[1][6])
        assertFalse(csv.contains("Walk"))
    }

    @Test
    fun strongRoundTripImportsWorkoutSetsNotesDurationAndDate() = runBlocking {
        val csv = LiftOffExport.strongCsv(listOf(sampleWorkout()), mapOf(1L to sampleSets()))
        val res = CsvImport.importText(ctx, csv)
        assertEquals("workout", res.kind)
        assertEquals(1, res.added)
        assertEquals(0, res.updated)
        val w = dao.allWorkoutsList().single()
        assertEquals("Push, Day", w.name)
        assertEquals("2026-12-15", w.date)
        assertEquals(65, w.durationMin)
        assertTrue(w.description.contains("Bench Press: 80x8 @8, 82.5x6 @8.5 W"))
        assertTrue(w.description.contains("Pull Up: 10 reps"))
        // Warm-up sets stay stored but do not count toward volume (80x8 = 640 kg).
        assertTrue(w.description.contains("total volume 640 kg"))
        assertTrue(w.description.contains("Heavy day"))
        val sets = dao.setsFor(w.id).sortedWith(compareBy({ it.exerciseIndex }, { it.setIndex }))
        assertEquals(3, sets.size)
        assertEquals("Bench Press", sets[0].exercise)
        assertEquals(80.0, sets[0].weightKg, 0.001)
        assertEquals(8, sets[0].reps)
        assertEquals(8.0, sets[0].rpe!!, 0.001)
        assertEquals(false, sets[0].warmup)
        assertEquals(82.5, sets[1].weightKg, 0.001)
        assertEquals(6, sets[1].reps)
        assertEquals(8.5, sets[1].rpe!!, 0.001)
        assertEquals(true, sets[1].warmup)
        assertEquals("Pull Up", sets[2].exercise)
        assertEquals(0.0, sets[2].weightKg, 0.001)
        assertEquals(10, sets[2].reps)
        // Re-importing the same export updates the same workout instead of duplicating it.
        val again = CsvImport.importText(ctx, csv)
        assertEquals(0, again.added)
        assertEquals(1, again.updated)
        assertEquals(1, dao.allWorkoutsList().size)
    }

    @Test
    fun hevyRoundTripReadsTimestampDurationSetsAndNotes() = runBlocking {
        val csv = LiftOffExport.hevyCsv(listOf(sampleWorkout()), mapOf(1L to sampleSets()))
        val res = CsvImport.importText(ctx, csv)
        assertEquals("workout", res.kind)
        assertEquals(1, res.added)
        val got = dao.allWorkoutsList().single()
        assertEquals("Push, Day", got.name)
        assertEquals("2026-12-15", got.date)
        assertEquals(65, got.durationMin)
        assertEquals(18, java.time.Instant.ofEpochMilli(got.startTs).atZone(ZoneId.systemDefault()).hour)
        assertTrue(got.description.contains("Bench Press: 80x8 @8, 82.5x6 @8.5 W"))
        assertTrue(got.description.contains("Heavy day"))
        val sets = dao.setsFor(got.id)
        assertEquals(3, sets.size)
        assertTrue(sets.any { it.exercise == "Pull Up" && it.reps == 10 })
        // Hevy set_type / RPE survive the round trip as structured rows.
        val warm = sets.single { it.exercise == "Bench Press" && it.setIndex == 1 }
        assertEquals(true, warm.warmup)
        assertEquals(8.5, warm.rpe!!, 0.001)
    }

    @Test
    fun csvRouterSendsStrongAndHevyCsvToWorkouts() {
        val strong = LiftOffExport.strongCsv(listOf(sampleWorkout()), mapOf(1L to sampleSets()))
        val hevy = LiftOffExport.hevyCsv(listOf(sampleWorkout()), mapOf(1L to sampleSets()))
        assertTrue(CsvImport.parse(ctx, strong) is CsvImport.Parsed.Workouts)
        assertTrue(CsvImport.parse(ctx, hevy) is CsvImport.Parsed.Workouts)
    }

    @Test
    fun autoExportFlagDefaultsOnAndCanBeDisabled() {
        val tokens = Tokens(ctx)
        assertTrue(LiftOffExport.isAutoEnabled(tokens))
        tokens.put(LiftOffExport.AUTO_TOKEN, 0L)
        assertFalse(LiftOffExport.isAutoEnabled(tokens))
        tokens.put(LiftOffExport.AUTO_TOKEN, 1L)
        assertTrue(LiftOffExport.isAutoEnabled(tokens))
    }

    @Test
    @Config(sdk = [28])
    fun autoExportWritesStrongCsvAndRecordsTimeAndPath() = runBlocking {
        val tokens = Tokens(ctx)
        val csv = LiftOffExport.strongCsv(listOf(sampleWorkout()), mapOf(1L to sampleSets()))
        // Disabled: nothing is written.
        tokens.put(LiftOffExport.AUTO_TOKEN, 0L)
        assertFalse(LiftOffExport.autoExport(ctx, listOf(sampleWorkout()), mapOf(1L to sampleSets())))
        assertEquals(0L, tokens.long(LiftOffExport.LAST_AT_TOKEN))

        tokens.put(LiftOffExport.AUTO_TOKEN, 1L)
        assertTrue(LiftOffExport.autoExport(ctx, listOf(sampleWorkout()), mapOf(1L to sampleSets())))
        val path = tokens.str(LiftOffExport.LAST_PATH_TOKEN)
        assertNotNull(path)
        assertTrue(path!!.endsWith(LiftOffExport.AUTO_FILE_NAME))
        assertTrue(tokens.long(LiftOffExport.LAST_AT_TOKEN) > 0L)
        assertEquals(csv, File(path).readText())
    }

    @Test
    fun writeCsvToUriWritesUtf8Content() {
        val file = File(ctx.cacheDir, "liftoff-export-test.csv")
        file.delete()
        val csv = LiftOffExport.strongCsv(listOf(sampleWorkout()), mapOf(1L to sampleSets()))
        assertTrue(LiftOffExport.writeCsvToUri(ctx, Uri.fromFile(file), csv))
        assertEquals(csv, file.readText())
        file.delete()
    }
}
