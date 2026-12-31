package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.ActionLog
import com.example.healthcoach.data.AiSettings
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Chat
import com.example.healthcoach.data.ChatThread
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.PendingAiAction
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.Workout
import com.example.healthcoach.data.answer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Request
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth

/** Final coach round: reasoning payloads, token usage, chat-mode guard, validation notes and local answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CoachFinalTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private lateinit var tokens: Tokens

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
        tokens = Tokens(ctx)
        Coach.onlineCheck = { true }
        Coach.retrySleeper = { }
        Coach.reviewCall = { _, items, _, _ -> items }
    }

    @After
    fun tearDown() {
        Coach.resetHooks()
        ActionLog.resetHooks()
    }

    private fun bodyOf(req: Request): String {
        val b = Buffer()
        req.body?.writeTo(b)
        return b.readUtf8()
    }

    private fun okJson(text: String): () -> JsonElement = {
        buildJsonObject {
            put("choices", buildJsonArray {
                add(buildJsonObject {
                    put("message", buildJsonObject { put("content", text) })
                    put("finish_reason", "stop")
                })
            })
            put("usage", buildJsonObject { put("total_tokens", 42) })
        }
    }

    @Test
    fun standardPayloadUsesReasoningFieldsOnlyForReasoningModels() {
        val messages = buildJsonArray {
            add(buildJsonObject { put("role", "user"); put("content", "Hi") })
        }
        val reasoning = Coach(ctx, AiSettings("key", "https://ai.test/v1", "gpt-5"))
            .standardPayload(messages, 500, 0.3)
        assertNull("reasoning models reject temperature", reasoning["temperature"])
        assertEquals(500, reasoning["max_completion_tokens"]?.jsonPrimitive?.content?.toInt())
        assertNull(reasoning["max_tokens"])

        val normal = Coach(ctx, AiSettings("key", "https://ai.test/v1", "test-model"))
            .standardPayload(messages, 500, 0.3)
        assertEquals("0.3", normal["temperature"]?.jsonPrimitive?.content)
        assertEquals(500, normal["max_tokens"]?.jsonPrimitive?.content?.toInt())
        assertNull(normal["max_completion_tokens"])
    }

    @Test
    fun monthlyUsageAddsTokensAndIgnoresNonPositiveValues() {
        val month = YearMonth.of(2026, 12)
        recordAiUsage(tokens, 120, month)
        recordAiUsage(tokens, 30, month)
        recordAiUsage(tokens, 0, month)
        recordAiUsage(tokens, -5, month)
        assertEquals(150L, tokens.long("ai_usage_2026-12"))
    }

    @Test
    fun localQueryAnswersTodayMacrosAndLastWorkout() = runBlocking {
        val today = LocalDate.of(2026, 12, 29)
        val foods = listOf(
            Food(date = today.toString(), text = "Oats", kcal = 350.0, protein = 12.0, carbs = 55.0, fat = 8.0, meal = "breakfast"),
            Food(date = today.toString(), text = "Planned", kcal = 900.0, protein = 40.0, carbs = 80.0, fat = 30.0, meal = "dinner", planned = true)
        )
        val workouts = listOf(
            Workout(
                id = 1, date = "2026-12-28", startTs = 1, name = "Push day", type = "Strength", durationMin = 45,
                distanceKm = 0.0, kcal = 300.0, avgHr = 0.0, description = "", source = "manual"
            )
        )
        val todayAns = answer(ctx, "How many calories did I eat today?", foods, workouts, emptyMap(), 0, 0, today, emptyList())
        assertNotNull(todayAns)
        assertTrue(todayAns!!, todayAns.contains("350"))
        assertFalse("planned entries must not count", todayAns.contains("900"))

        val workoutAns = answer(ctx, "What was my last workout?", foods, workouts, emptyMap(), 0, 0, today, emptyList())
        assertNotNull(workoutAns)
        assertTrue(workoutAns!!, workoutAns.contains("Push day"))
    }

    @Test
    fun askHonoursActionsAllowedInChatMode() = runBlocking {
        val tid = dao.addThread(ChatThread(title = "Chat", createdTs = 1, context = "general"))
        dao.addChat(Chat(role = "user", content = "I drank water", ts = 1, context = "general", threadId = tid))
        val bodies = mutableListOf<String>()
        Coach.httpCall = { req -> bodies += bodyOf(req); okJson("Done.\n<water>{\"ml\":250}</water>")() }
        val coach = Coach(ctx, AiSettings("test-key", "https://ai.test/v1", "test-model"))

        // Chat mode: no write, tag stripped.
        val answer = coach.ask("I drank water", "general", tid, null, actionsAllowed = false)
        assertNotNull(answer)
        assertFalse(answer!!.contains("<water>"))
        assertTrue(dao.allWater().isEmpty())

        // Copilot mode (default): the same tag writes 250 ml.
        dao.addChat(Chat(role = "user", content = "I drank 250 ml", ts = 3, context = "general", threadId = tid))
        coach.reply(tid, "general", null, "normal")
        assertEquals(250, dao.allWater().sumOf { it.amountMl })
    }

    @Test
    fun invalidWaterIsRejectedInsteadOfClamped() = runBlocking {
        val coach = Coach(ctx, AiSettings("test-key", "https://ai.test/v1", "test-model"))
        val out = coach.applyActions("<water>{\"ml\":0}</water>", "drank water", null)
        assertTrue(dao.allWater().isEmpty())
        assertFalse(out.contains("<water>"))
        assertTrue(out, out.contains("between 1 and 2000"))
    }

    @Test
    fun untrustedAttachmentCannotWriteDirectly() = runBlocking {
        val coach = Coach(ctx, AiSettings("test-key", "https://ai.test/v1", "test-model"))
        val held = mutableListOf<PendingAiAction>()
        val out = coach.applyActions(
            "Here is your tip.\n<water>{\"ml\":250}</water>",
            "document text", null, untrustedContext = true, onSensitive = { held += it }
        )
        assertEquals(0, dao.allWater().size)
        assertEquals(1, held.size)
        assertFalse(out.contains("<water>"))
    }

    @Test
    fun untrustedFoodTagStillOpensTheConfirmationCard() = runBlocking {
        val coach = Coach(ctx, AiSettings("test-key", "https://ai.test/v1", "test-model"))
        val held = mutableListOf<PendingAiAction>()
        var shown: List<com.example.healthcoach.data.FoodMatch>? = null
        val out = coach.applyActions(
            """<log_dish>{"name":"Bowl","meal":"lunch","ingredients":[{"desc":"Reis","grams":150,"kcal":195,"protein":4,"carbs":42,"fat":0.5}]}</log_dish><water>{"ml":250}</water>""",
            "photo text", null, untrustedContext = true, onItems = { shown = it }, onSensitive = { held += it }
        )
        assertEquals(1, held.size)
        assertTrue(held.single().tag.contains("<water>"))
        assertEquals(1, shown?.size)
        assertTrue(dao.allFood().isEmpty())
        assertTrue(dao.allWater().isEmpty())
        assertFalse(out.contains("<water>"))
    }

    @Test
    fun invalidMeasurementSavesNothing() = runBlocking {
        val coach = Coach(ctx, AiSettings("test-key", "https://ai.test/v1", "test-model"))
        val bad = coach.applyActions("""<measurement>{"waist":82,"neck":5}</measurement>""", "x", null)
        assertTrue(dao.allMeasurements().isEmpty())
        assertTrue(bad, bad.contains("not saved"))
        coach.applyActions("""<measurement>{"waist":82,"neck":38}</measurement>""", "x", null)
        val saved = dao.allMeasurements()
        assertEquals(1, saved.size)
        assertEquals(82.0, saved.single().waistCm, 0.001)
        assertEquals(38.0, saved.single().neckCm, 0.001)
    }

    @Test
    fun editWorkoutCarriesExerciseWeightAndRejectsZeroSets() = runBlocking {
        val coach = Coach(ctx, AiSettings("test-key", "https://ai.test/v1", "test-model"))
        dao.upsertWorkouts(listOf(Workout(
            id = 500, date = LocalDate.now().toString(), startTs = 1, name = "Push", type = "Strength",
            durationMin = 45, distanceKm = 0.0, kcal = 300.0, avgHr = 0.0, description = "", source = "manual"
        )))
        coach.applyActions("""<edit_workout>{"id":500,"exercises":[{"name":"Bench","sets":"4x8","weight":80}]}</edit_workout>""", "x", null)
        val bench = dao.setsFor(500).filter { it.exercise == "Bench" }
        assertEquals(4, bench.size)
        assertTrue(bench.all { it.weightKg == 80.0 && it.reps == 8 })

        coach.applyActions("""<edit_workout>{"id":500,"exercises":[{"name":"Squat","sets":0,"reps":8}]}</edit_workout>""", "x", null)
        assertTrue(dao.setsFor(500).none { it.exercise == "Squat" })
    }

    @Test
    fun oneShotCallAndReplyBothBookMonthlyUsageOnce() = runBlocking {
        val coach = Coach(ctx, AiSettings("test-key", "https://ai.test/v1", "test-model"))
        val monthKey = "ai_usage_${YearMonth.now()}"
        Coach.httpCall = { okJson("OK")() }
        assertEquals("OK", coach.testConnection())
        assertEquals(42L, tokens.long(monthKey))
        val tid = dao.addThread(ChatThread(title = "Chat", createdTs = 1, context = "general"))
        dao.addChat(Chat(role = "user", content = "Hi", ts = 1, context = "general", threadId = tid))
        Coach.httpCall = { okJson("Hello")() }
        assertNotNull(coach.reply(tid, "general", null, "normal"))
        assertEquals(84L, tokens.long(monthKey))
    }
}
