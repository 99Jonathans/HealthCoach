package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.ui.bedtimeShiftMin
import com.example.healthcoach.ui.sleepRegularity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** Focused checks for the review pass: decimal helpers, backup defaults/merge, routine plan, sleep regularity, muscles, quick commands. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ReviewPassTest {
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
    fun numberHelpersRoundFormatAndParseDecimals() {
        assertEquals(23.5, 23.46.round1(), 0.0001)
        assertEquals(82.46, 82.464.round2(), 0.0001)
        assertTrue(23.46.fmt1() == "23.5" || 23.46.fmt1() == "23,5")
        assertTrue(24.0.fmt1() == "24")
        assertEquals("0", 0.04.fmt1())
        assertEquals("0", 0.004.fmt2())
        assertEquals("23.5", 23.46.pnum())
        assertEquals("24", 24.0.pnum())
        assertEquals(1234.5, parseDecimal("1.234,5")!!, 0.0001)
        assertEquals(1234.5, parseDecimal("1,234.5")!!, 0.0001)
        assertEquals(82.5, parseDecimal(" 82,5 ")!!, 0.0001)
        assertEquals("4.5", 4.46.input1())
        assertNull(parseDecimal("abc"))
        assertNull(parseDecimal(""))
    }

    @Test
    fun backupWritesDefaultsForUnsetSettingsAndMergeKeepsThem() = runBlocking {
        val file = File(ctx.cacheDir, "review_pass_backup.json")
        val t = Tokens(ctx)
        runBlocking(Dispatchers.IO) {
            dao.addFood(
                Food(id = 1, date = "2026-12-15", text = "BackupFood", kcal = 123.4, protein = 10.5, carbs = 20.2, fat = 4.1, meal = "lunch", grams = 150)
            )
        }
        t.put("profile", "Backup profile")
        // rem_wd, rem_quiet_start, rem_daily_cap and web_lookup stay unset -> export must write their real defaults.
        Backup.exportJson(ctx, Uri.fromFile(file))
        val json = file.readText()
        val settings = Json.parseToJsonElement(json).jsonObject["settings"]!!.jsonObject
        assertEquals(31L, settings["rem_wd"]!!.jsonPrimitive.long)
        assertEquals(1320L, settings["rem_quiet_start"]!!.jsonPrimitive.long)
        assertEquals(8L, settings["rem_daily_cap"]!!.jsonPrimitive.long)
        assertEquals(1L, settings["web_lookup"]!!.jsonPrimitive.long)

        // A different current state: another food (different id), another profile, explicit reminder settings.
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        runBlocking(Dispatchers.IO) {
            dao.addFood(Food(id = 5, date = "2026-12-16", text = "CurrentFood", kcal = 100.0, protein = 5.0, carbs = 10.0, fat = 2.0, meal = "snack"))
        }
        t.put("profile", "Current profile")
        t.put("rem_daily_cap", 3L)
        t.put("web_lookup", 0L)

        // Merge without settings keeps current settings/profile and adds the backup rows.
        Backup.restoreJson(ctx, Uri.fromFile(file), replace = false, includeSettings = false)
        assertEquals("Current profile", t.str("profile"))
        assertEquals(3L, t.long("rem_daily_cap"))
        assertEquals(0L, t.long("web_lookup"))
        val merged = dao.allFood().map { it.text }.toSet()
        assertTrue(merged.containsAll(setOf("CurrentFood", "BackupFood")))

        // Replace with settings restores profile, the exported defaults and the decimal nutrition values.
        Backup.restoreJson(ctx, Uri.fromFile(file), replace = true, includeSettings = true)
        assertEquals("Backup profile", t.str("profile"))
        assertEquals(31L, t.long("rem_wd"))
        assertEquals(8L, t.long("rem_daily_cap"))
        val restored = dao.allFood().single()
        assertEquals("BackupFood", restored.text)
        assertEquals(123.4, restored.kcal, 0.001)
        assertEquals(10.5, restored.protein, 0.001)
        assertEquals(4.1, restored.fat, 0.001)
    }

    @Test
    fun routinePlannerOrderMoveAndWeeklySchedule() {
        val t = Tokens(ctx)
        val routines = listOf(
            Routine(id = 1, name = "Push", createdTs = 1, items = ""),
            Routine(id = 2, name = "Pull", createdTs = 2, items = ""),
            Routine(id = 3, name = "Legs", createdTs = 3, items = "")
        )
        assertEquals(listOf(2L, 1L, 3L), RoutinePlanner.ordered(routines, listOf(2L, 1L)).map { it.id })
        val moved = RoutinePlanner.move(routines, listOf(1L, 2L, 3L), id = 3L, direction = -1)
        assertEquals(listOf(1L, 3L, 2L), moved)
        RoutinePlanner.saveOrder(t, moved)
        assertEquals(listOf(1L, 3L, 2L), RoutinePlanner.order(t))

        var schedule = RoutinePlanner.withDays(emptyMap(), 1L, setOf(1, 4))
        schedule = RoutinePlanner.withDays(schedule, 2L, setOf(7))
        RoutinePlanner.saveSchedule(t, schedule)
        assertEquals(mapOf(1L to setOf(1, 4), 2L to setOf(7)), RoutinePlanner.schedule(t))
        // 2026-12-28 is a Monday (ISO weekday 1).
        val monday = LocalDate.of(2026, 12, 28)
        assertEquals(listOf(1L), RoutinePlanner.plannedForToday(t, routines, monday).map { it.id })
        RoutinePlanner.removeRoutine(t, 1L)
        assertTrue(RoutinePlanner.schedule(t).keys == setOf(2L))
        assertTrue(1L !in RoutinePlanner.order(t))
    }

    @Test
    fun sleepRegularityMuscleMappingAndQuickCommands() {
        assertEquals(390, bedtimeShiftMin(30))
        val dates = listOf("2026-12-20", "2026-12-21", "2026-12-22", "2026-12-23")
        val times = dates.associateWith { 1380 to 420 } // 23:00 to 07:00 every night
        val reg = sleepRegularity(times, dates)
        assertNotNull(reg)
        assertEquals(4, reg!!.nights)
        assertEquals(1380, reg.avgBedMin)
        assertEquals(420, reg.avgWakeMin)
        assertEquals(0, reg.spreadMin)
        assertEquals(100, reg.score)
        assertNull(sleepRegularity(emptyMap(), dates))

        assertTrue(muscleGroupsFor("Rowing").isEmpty())
        assertTrue(muscleGroupsFor("Rowing Machine").isEmpty())
        assertTrue(MuscleGroup.BACK in muscleGroupsFor("Romanian Deadlift"))
        assertTrue(MuscleGroup.LEGS in muscleGroupsFor("Romanian Deadlift"))
        assertTrue(MuscleGroup.SHOULDERS in muscleGroupsFor("Seated Dumbbell Press"))
        assertTrue(MuscleGroup.CHEST in muscleGroupsFor("Incline Dumbbell Press"))
        assertTrue(MuscleGroup.BACK in muscleGroupsFor("Chin-up"))

        // Sentences starting with \"plan\" are no longer swallowed into a fixed planning prompt.
        val free = QuickCommand.parse("Plan my week")
        assertEquals("coach", free.route)
        assertEquals("Plan my week", free.prompt)
        assertEquals("Plan a high-protein dinner", QuickCommand.parse("Plan a high-protein dinner").prompt)
        assertTrue(QuickCommand.parse("plan tomorrow").prompt.contains("tomorrow"))
        // Ambiguous bare numbers below 100 go to the coach; explicit or 3-digit amounts still log water.
        assertEquals("coach", QuickCommand.parse("82").route)
        val water = QuickCommand.parse("250")
        assertEquals("water", water.route)
        assertEquals(250, water.amount)
    }
}
