package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.R
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Body
import com.example.healthcoach.data.Daily
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.WaterEntry
import com.example.healthcoach.data.Workout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.UnknownHostException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CoachPhase1Test {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private lateinit var coach: Coach
    private val today = LocalDate.now()
    private val todayKey = LocalDate.now().toString()

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
        coach = Coach(ctx)
    }

    @Test
    fun monthlyPromptCovers60DaysAndHasPreviousPeriodComparison() = runBlocking {
        // Daily metrics for 70 days, body for 100 days, workouts and food/water across the whole window.
        for (i in 0..70) {
            val d = today.minusDays(i.toLong()).toString()
            dao.upsertDaily(Daily(date = d, sleepMin = 420L + i, steps = 1000L * i.toLong()))
        }
        val zone = ZoneId.systemDefault()
        fun ts(daysAgo: Int) = today.minusDays(daysAgo.toLong()).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        dao.upsertBody(listOf(Body(ts(5), 81.0, 18.0, null), Body(ts(80), 84.0, 21.0, null), Body(ts(95), 90.0, 25.0, null)))
        dao.upsertWorkouts(
            listOf(
                Workout(1L, today.minusDays(1).toString(), ts(1), "Recent Push", "WeightTraining", 40, 0.0, 200.0, 0.0, "Bench Press: 80x8", "manual"),
                Workout(2L, today.minusDays(40).toString(), ts(40), "Old Pull", "WeightTraining", 50, 0.0, 250.0, 0.0, "Rows: 60x10", "manual")
            )
        )
        dao.addFood(Food(date = today.minusDays(5).toString(), text = "Current oats", kcal = 300.0, protein = 10.0, carbs = 50.0, fat = 5.0, meal = "breakfast"))
        dao.addFood(Food(date = today.minusDays(40).toString(), text = "Previous oats", kcal = 320.0, protein = 11.0, carbs = 52.0, fat = 6.0, meal = "breakfast"))
        dao.addFood(Food(date = today.minusDays(62).toString(), text = "Too old oats", kcal = 999.0, protein = 1.0, carbs = 1.0, fat = 1.0, meal = "snack"))
        dao.addWater(WaterEntry(date = today.minusDays(5).toString(), amountMl = 2000, ts = ts(5)))
        dao.addWater(WaterEntry(date = today.minusDays(45).toString(), amountMl = 1500, ts = ts(45)))

        val p = coach.buildSystemPrompt("general", null, actions = false, dataDays = 60, bodyDays = 90)

        // Daily window = last 60 days: oldest day included, day 61 excluded.
        assertTrue(p.contains("last 60 days"))
        assertTrue(p.contains("${today.minusDays(59)}: sleep"))
        assertFalse(p.contains("${today.minusDays(60)}: sleep"))
        // Body window = last 90 days: day 80 kept, day 95 dropped.
        assertTrue(p.contains("${today.minusDays(80)}: weight 84.0 kg"))
        assertFalse(p.contains("${today.minusDays(95)}: weight"))
        // Workouts: old session listed as summary line, only last 3 days carry details.
        assertTrue(p.contains("Old Pull"))
        assertFalse(p.contains("details: Rows: 60x10"))
        assertTrue(p.contains("details: Bench Press: 80x8"))
        // Food / water windows: for 60-day prompts only the last 14 days list every item;
        // older days keep their daily totals so the prompt stays small.
        assertTrue(p.contains("Current oats"))
        assertTrue(p.contains("individual items only for the last 14 days"))
        assertTrue(p.contains("${today.minusDays(40)} total: 320 kcal, P 11 C 52 F 6"))
        assertFalse(p.contains("Previous oats"))
        assertFalse(p.contains("Too old oats"))
        assertTrue(p.contains("${today.minusDays(45)}: 1500"))
        // Previous-period comparison for the two 30-day halves.
        val curFrom = today.minusDays(29)
        val prevFrom = today.minusDays(59)
        val prevTo = today.minusDays(30)
        assertTrue(p.contains("PERIOD COMPARISON"))
        assertTrue(p.contains("CURRENT PERIOD ($curFrom..$today):"))
        assertTrue(p.contains("PREVIOUS PERIOD ($prevFrom..$prevTo):"))
        assertTrue(p.contains("CURRENT PERIOD ($curFrom..$today): avg sleep "))
        assertFalse(p.contains("CURRENT PERIOD ($curFrom..$today): avg sleep -"))
        assertTrue(p.contains("CURRENT PERIOD ($curFrom..$today): avg sleep ") && p.contains("workouts 1 (40 min)"))
        assertTrue(p.contains("PREVIOUS PERIOD ($prevFrom..$prevTo): avg sleep ") && p.contains("workouts 1 (50 min)"))
    }

    @Test
    fun weeklyPromptUses14DaysAnd7v7Comparison() = runBlocking {
        for (i in 0..20) dao.upsertDaily(Daily(date = today.minusDays(i.toLong()).toString(), sleepMin = 450))
        val p = coach.buildSystemPrompt("general", null, actions = false, dataDays = 14)
        assertTrue(p.contains("last 14 days"))
        assertTrue(p.contains("${today.minusDays(13)}: sleep"))
        assertFalse(p.contains("${today.minusDays(14)}: sleep"))
        assertTrue(p.contains("CURRENT PERIOD (${today.minusDays(6)}..$today):"))
        assertTrue(p.contains("PREVIOUS PERIOD (${today.minusDays(13)}..${today.minusDays(7)}):"))
    }

    @Test
    fun waterAndWeightDefaultToTodayNotTheViewedDay() = runBlocking {
        val yesterday = today.minusDays(1)
        coach.applyActions("<water>{\"ml\":250}</water>", "drank water", null, defaultDate = yesterday)
        coach.applyActions("<weight>{\"kg\":82.0}</weight>", "weighed myself", null, defaultDate = yesterday)
        assertEquals(250, dao.waterTotalNow(todayKey))
        assertEquals(0, dao.waterTotalNow(yesterday.toString()))
        val bodyDay = java.time.Instant.ofEpochMilli(dao.allBody().single().ts).atZone(ZoneId.systemDefault()).toLocalDate()
        assertEquals(today, bodyDay)
        // An explicit date still targets that day.
        coach.applyActions("<water>{\"ml\":500,\"date\":\"$yesterday\"}</water>", "yesterday 500 ml", null, defaultDate = yesterday)
        assertEquals(500, dao.waterTotalNow(yesterday.toString()))
    }

    @Test
    fun workoutTagSkipsSimilarWorkoutWithin15Minutes() = runBlocking {
        val start = today.atTime(LocalTime.now().withSecond(0).withNano(0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        dao.upsertWorkouts(
            listOf(
                Workout(10L, todayKey, start, "Push Day", "WeightTraining", 45, 0.0, 250.0, 0.0, "Bench Press: 80x8", "health_connect")
            )
        )
        val out = coach.applyActions("<workout>{\"name\":\"Push day\",\"durationMin\":50}</workout>", "did push day", null)
        assertEquals(1, dao.allWorkoutsList().size)
        assertTrue(out.contains("not added twice"))
        // A different workout at the same minute is still logged.
        coach.applyActions("<workout>{\"name\":\"Evening run\",\"durationMin\":25}</workout>", "ran", null)
        assertEquals(2, dao.allWorkoutsList().size)
    }

    @Test
    fun stripTagsAndSanitizeReportRemoveEveryAndUnfinishedTag() {
        val all = listOf(
            "<food>x</food>", "<item>x</item>", "<dish>x</dish>", "<edit_food>x</edit_food>", "<delete_food>x</delete_food>",
            "<set_targets>x</set_targets>", "<water>x</water>", "<workout>x</workout>", "<edit_workout>x</edit_workout>",
            "<delete_workout>x</delete_workout>", "<weight>x</weight>"
        )
        all.forEach { tag ->
            assertEquals("Hello", coach.stripTags("Hello $tag").trim())
            assertEquals("Hello", coach.stripTags("Hello ${tag.substringBefore('>') + ">{\"partial\":1"}").trim())
            assertEquals("Summary", coach.sanitizeReport("Summary $tag"))
        }
        // Unfinished tag at the end of a report and unknown tag names are removed too.
        assertEquals("Summary", coach.sanitizeReport("Summary\n<water>{\"ml\":250"))
        assertEquals("Summary", coach.sanitizeReport("Summary <t>{\"x\":1}</t>"))
    }

    @Test
    fun friendlyTextsCoverMoreHttpAndDomainErrors() {
        fun check(e: Exception, res: Int) = assertEquals(ctx.getString(res), coach.friendly(e))
        check(IOException("HTTP 402: quota"), R.string.data_ai_payment_required)
        check(IOException("HTTP 404: not found"), R.string.data_ai_not_found)
        check(IOException("HTTP 413: too large"), R.string.data_ai_too_large)
        check(IOException("HTTP 408: timeout"), R.string.data_ai_timeout)
        check(IOException("HTTP 429: slow down"), R.string.data_ai_rate_limit)
        check(IOException("HTTP 500: oops"), R.string.data_ai_service_trouble)
        assertTrue(coach.friendly(IOException("HTTP 400: bad")).contains("HTTP 400: bad"))
        check(IOException("rate limit exceeded"), R.string.data_ai_rate_limit)
        check(UnknownHostException("offline"), R.string.data_ai_no_connection)
        check(java.net.SocketTimeoutException("timeout"), R.string.data_ai_timeout)
        check(IOException("empty stream"), R.string.data_ai_empty_answer)
        check(IOException("Could not read the photo"), R.string.data_could_not_read_photo)
        check(IOException("The AI returned no nutrition values"), R.string.data_ai_no_label_values)
        check(IOException("The label has no calories"), R.string.data_ai_no_label_values)
        check(IOException("The AI returned no recipe"), R.string.data_ai_no_recipe)
        check(IOException("The AI returned no recipe name"), R.string.data_ai_no_recipe)
    }

    @Test
    fun reportPromptsNeverAllowActions() = runBlocking {
        val noActions = coach.buildSystemPrompt("general", null, actions = false, dataDays = 60, bodyDays = 90)
        assertTrue(noActions.contains("No data-changing actions exist"))
        assertFalse(noActions.contains("ACTIONS - you can change"))
    }
}
