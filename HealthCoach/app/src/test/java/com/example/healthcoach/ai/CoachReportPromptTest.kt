package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.AiSettings
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Body
import com.example.healthcoach.data.Daily
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.WaterEntry
import com.example.healthcoach.data.Workout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Request
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Checks the real requests built by monthlyReport() and weeklyReport(): the data window sent to the
 * model, the user prompt, the previous-period comparison numbers and the read-only/sanitized result.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CoachReportPromptTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private lateinit var coach: Coach
    private val today = LocalDate.now()
    private val zone = ZoneId.systemDefault()
    private var captured: JsonObject? = null

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
        coach = Coach(ctx, AiSettings("test-key", "https://ai.test/v1", "test-model"))
        captured = null
        Coach.onlineCheck = { true }
        Coach.httpCall = { req ->
            captured = requestJson(req)
            buildJsonObject {
                put("choices", buildJsonArray {
                    add(buildJsonObject { put("message", buildJsonObject { put("content", REPORT_ANSWER) }) })
                })
            }
        }
    }

    @After
    fun tearDown() {
        Coach.resetHooks()
    }

    private fun requestJson(req: Request): JsonObject {
        val body = Buffer()
        req.body!!.writeTo(body)
        return Json.parseToJsonElement(body.readUtf8()).jsonObject
    }

    private fun ts(daysAgo: Int): Long =
        today.minusDays(daysAgo.toLong()).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun message(payload: JsonObject, index: Int): String =
        payload["messages"]!!.jsonArray[index].jsonObject["content"]!!.jsonPrimitive.content

    private suspend fun seedTwoHalves() {
        // Sleep 7h00 in the current 30 days, 8h00 in the 30 days before, older data outside the window.
        for (i in 0..70) {
            val sleep = if (i <= 29) 420L else 480L
            dao.upsertDaily(Daily(date = today.minusDays(i.toLong()).toString(), sleepMin = sleep, steps = 1000L * i))
        }
        dao.upsertBody(listOf(Body(ts(5), 81.0, 18.0, null), Body(ts(80), 84.0, 21.0, null), Body(ts(95), 90.0, 25.0, null)))
        dao.upsertWorkouts(
            listOf(
                Workout(1L, today.minusDays(1).toString(), ts(1), "Recent Push", "WeightTraining", 40, 0.0, 200.0, 0.0, "Bench Press: 80x8", "manual"),
                Workout(2L, today.minusDays(40).toString(), ts(40), "Old Pull", "WeightTraining", 50, 0.0, 250.0, 0.0, "Rows: 60x10", "manual"),
                Workout(3L, today.minusDays(65).toString(), ts(65), "Too old workout", "WeightTraining", 30, 0.0, 150.0, 0.0, "Squats: 100x5", "manual")
            )
        )
        dao.addFood(Food(date = today.minusDays(5).toString(), text = "Current oats", kcal = 300, protein = 10, carbs = 50, fat = 5, meal = "breakfast"))
        dao.addFood(Food(date = today.minusDays(40).toString(), text = "Previous oats", kcal = 320, protein = 11, carbs = 52, fat = 6, meal = "breakfast"))
        dao.addFood(Food(date = today.minusDays(62).toString(), text = "Too old oats", kcal = 999, protein = 1, carbs = 1, fat = 1, meal = "snack"))
        dao.addWater(WaterEntry(date = today.minusDays(5).toString(), amountMl = 2000, ts = ts(5)))
        dao.addWater(WaterEntry(date = today.minusDays(45).toString(), amountMl = 1500, ts = ts(45)))
        dao.addWater(WaterEntry(date = today.minusDays(65).toString(), amountMl = 999, ts = ts(65)))
    }

    @Test
    fun monthlyReportAsksFor30DaysAndSendsPreviousPeriodComparison() = runBlocking {
        seedTwoHalves()
        val out = coach.monthlyReport()
        val payload = captured ?: error("monthlyReport() sent no request")

        assertEquals("test-model", payload["model"]!!.jsonPrimitive.content)
        assertEquals(0.4, payload["temperature"]!!.jsonPrimitive.double, 0.0001)
        assertEquals(2200, payload["max_tokens"]!!.jsonPrimitive.int)
        val msgs = payload["messages"]!!.jsonArray
        assertEquals(2, msgs.size)
        assertEquals("system", msgs[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("user", msgs[1].jsonObject["role"]!!.jsonPrimitive.content)
        val system = message(payload, 0)
        val user = message(payload, 1)

        // User prompt: last 30 days and an explicit previous-period comparison, not 14 days.
        assertTrue(user.contains("last 30 days (today included)"))
        assertTrue(user.contains("data covers the last 60 days (body data up to 90 days)"))
        assertTrue(user.contains("CURRENT PERIOD (last 30 days)"))
        assertTrue(user.contains("PREVIOUS PERIOD (the 30 days before)"))
        assertTrue(user.contains("PERIOD COMPARISON"))
        assertTrue(user.contains("Overview, Sleep, Training, Nutrition & water, Trends, Goals for next month"))
        assertTrue(user.contains("exactly 3 numbered, measurable actions"))
        assertFalse(user.contains("14 days"))
        assertFalse(user.contains("last 7 days"))

        // System prompt: 60 days of data and a 30-vs-30 comparison built from real rows.
        val curFrom = today.minusDays(29)
        val prevFrom = today.minusDays(59)
        val prevTo = today.minusDays(30)
        assertTrue(system.contains("last 60 days"))
        assertTrue(system.contains("${today}: sleep 7h00"))
        assertTrue(system.contains("${today.minusDays(29)}: sleep 7h00"))
        assertTrue(system.contains("${today.minusDays(59)}: sleep 8h00"))
        assertFalse(system.contains("${today.minusDays(60)}: sleep"))
        assertTrue(system.contains("PERIOD COMPARISON"))
        assertTrue(
            system.contains(
                "CURRENT PERIOD ($curFrom..$today): avg sleep 7h00, workouts 1 (40 min), avg kcal 300 over 1 logged days, avg water 2000 ml over 1 days"
            )
        )
        assertTrue(
            system.contains(
                "PREVIOUS PERIOD ($prevFrom..$prevTo): avg sleep 8h00, workouts 1 (50 min), avg kcal 320 over 1 logged days, avg water 1500 ml over 1 days"
            )
        )

        // Data older than 60 days is not sent; older food and workouts keep summary rows only.
        assertTrue(system.contains("Old Pull"))
        assertFalse(system.contains("Too old workout"))
        assertTrue(system.contains("${today.minusDays(40)} total: 320 kcal, P 11 C 52 F 6"))
        assertFalse(system.contains("Previous oats"))
        assertFalse(system.contains("Too old oats"))
        assertTrue(system.contains("${today.minusDays(45)}: 1500"))
        assertFalse(system.contains("${today.minusDays(65)}: 999"))
        assertTrue(system.contains("${today.minusDays(80)}: weight 84.0 kg"))
        assertFalse(system.contains("${today.minusDays(95)}: weight"))

        // Reports are read-only and their answer is sanitized.
        assertTrue(system.contains("No data-changing actions exist"))
        assertFalse(system.contains("ACTIONS - you can change"))
        assertEquals("Report overview", out)
    }

    @Test
    fun weeklyReportStaysAt14DaysWith7v7Comparison() = runBlocking {
        for (i in 0..20) dao.upsertDaily(Daily(date = today.minusDays(i.toLong()).toString(), sleepMin = 450))
        dao.upsertWorkouts(
            listOf(
                Workout(1L, today.minusDays(1).toString(), ts(1), "This week run", "Running", 30, 0.0, 200.0, 0.0, "", "manual"),
                Workout(2L, today.minusDays(9).toString(), ts(9), "Last week run", "Running", 20, 0.0, 150.0, 0.0, "", "manual"),
                Workout(3L, today.minusDays(15).toString(), ts(15), "Too old run", "Running", 10, 0.0, 100.0, 0.0, "", "manual")
            )
        )
        val out = coach.weeklyReport()
        val payload = captured ?: error("weeklyReport() sent no request")
        assertEquals(1400, payload["max_tokens"]!!.jsonPrimitive.int)
        val system = message(payload, 0)
        val user = message(payload, 1)

        assertTrue(user.contains("last 7 days"))
        assertTrue(user.contains("previous week"))
        assertFalse(user.contains("30 days"))
        assertTrue(system.contains("last 14 days"))
        assertTrue(system.contains("${today.minusDays(13)}: sleep 7h30"))
        assertFalse(system.contains("${today.minusDays(14)}: sleep"))
        assertTrue(system.contains("CURRENT PERIOD (${today.minusDays(6)}..$today): avg sleep 7h30, workouts 1 (30 min)"))
        assertTrue(system.contains("PREVIOUS PERIOD (${today.minusDays(13)}..${today.minusDays(7)}): avg sleep 7h30, workouts 1 (20 min)"))
        assertFalse(system.contains("Too old run"))
        assertEquals("Report overview", out)
    }

    @Test
    fun comparisonSplitsTheTwo30DayHalvesAtExactBoundaries() = runBlocking {
        // Days 59 and 30 belong to the previous 30 days; days 29 and today belong to the current 30 days; day 60 is outside.
        dao.upsertWorkouts(
            listOf(
                Workout(1L, today.minusDays(60).toString(), ts(60), "Outside window", "Running", 90, 0.0, 0.0, 0.0, "", "manual"),
                Workout(2L, today.minusDays(59).toString(), ts(59), "Prev first", "Running", 30, 0.0, 0.0, 0.0, "", "manual"),
                Workout(3L, today.minusDays(30).toString(), ts(30), "Prev last", "Running", 20, 0.0, 0.0, 0.0, "", "manual"),
                Workout(4L, today.minusDays(29).toString(), ts(29), "Cur first", "Running", 10, 0.0, 0.0, 0.0, "", "manual"),
                Workout(5L, today.toString(), ts(0), "Cur last", "Running", 5, 0.0, 0.0, 0.0, "", "manual")
            )
        )
        val out = coach.monthlyReport()
        val system = message(captured ?: error("monthlyReport() sent no request"), 0)
        val curFrom = today.minusDays(29)
        val prevFrom = today.minusDays(59)
        val prevTo = today.minusDays(30)

        assertTrue(
            system.contains(
                "CURRENT PERIOD ($curFrom..$today): avg sleep -, workouts 2 (15 min), avg kcal - over 0 logged days, avg water - ml over 0 days"
            )
        )
        assertTrue(
            system.contains(
                "PREVIOUS PERIOD ($prevFrom..$prevTo): avg sleep -, workouts 2 (50 min), avg kcal - over 0 logged days, avg water - ml over 0 days"
            )
        )
        assertTrue(system.contains("Prev first"))
        assertTrue(system.contains("Prev last"))
        assertTrue(system.contains("Cur first"))
        assertTrue(system.contains("Cur last"))
        assertFalse(system.contains("Outside window"))
        assertEquals("Report overview", out)
    }

    private companion object {
        const val REPORT_ANSWER = "Report overview\n<water>{\"ml\":250}</water>\n<set_goals>{\"water\":4000}</set_goals>"
    }
}
