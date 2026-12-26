package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.AiSettings
import com.example.healthcoach.data.HistoryImport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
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

/** AI fallback for unknown history files: request shape, input cap, missing key and answer parsing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CoachImportTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        Coach.resetHooks()
        Coach.onlineCheck = { true }
    }

    @After
    fun tearDown() {
        Coach.resetHooks()
    }

    private fun reply(content: String): JsonObject = buildJsonObject {
        put("choices", buildJsonArray {
            add(buildJsonObject { put("message", buildJsonObject { put("content", content) }) })
        })
    }

    @Test
    fun extractHistorySendsTodayAndCapAndParsesTheAnswer() {
        var requestBody = ""
        var requestUrl = ""
        val answer = "```json\n[{\"type\":\"food\",\"date\":\"2026-12-15\",\"meal\":\"breakfast\",\"name\":\"Haferflocken\",\"grams\":80,\"kcal\":300,\"protein\":10,\"carbs\":54,\"fat\":6}," +
            "{\"type\":\"workout\",\"date\":\"2026-12-15\",\"name\":\"Push day\",\"durationMin\":45,\"description\":\"Bench Press: 80x8\"}]\n```"
        Coach.httpCall = { req ->
            requestUrl = req.url.toString()
            val body = Buffer()
            req.body!!.writeTo(body)
            requestBody = body.readUtf8()
            reply(answer)
        }
        val coach = Coach(ctx, AiSettings("test-key", "https://ai.test/v1", "test-model"))
        val today = LocalDate.of(2026, 12, 26)
        val text = "STARTMARKER " + "x".repeat(16_000) + " ENDMARKER"
        val raw = runBlocking { coach.extractHistory("notes.txt", text, today) }

        assertEquals("https://ai.test/v1/chat/completions", requestUrl)
        val request = Json.parseToJsonElement(requestBody).jsonObject
        assertEquals("test-model", request["model"].toString().trim('"'))
        val messages = request["messages"].toString()
        assertTrue(messages.contains("TODAY: 2026-12-26"))
        assertTrue(messages.contains("FILE: notes.txt"))
        assertTrue(messages.contains("STARTMARKER"))
        // Only the first IMPORT_AI_MAX_CHARS characters are sent to the AI.
        assertFalse(messages.contains("ENDMARKER"))
        assertTrue(requestBody.contains("JSON array"))

        val entries = HistoryImport.parseAiAnswer(raw, "notes.txt", today)
        assertEquals(2, entries.size)
        assertEquals("Haferflocken", (entries[0] as HistoryImport.Entry.FoodEntry).food.text)
        assertEquals("Push day", (entries[1] as HistoryImport.Entry.WorkoutEntry).workout.name)
    }

    @Test
    fun extractHistoryWithoutKeyFailsWithClearMessage() {
        val coach = Coach(ctx, AiSettings("", "https://ai.test/v1", "test-model"))
        val error = runCatching { runBlocking { coach.extractHistory("notes.txt", "some text") } }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("AI_API_KEY"))
    }
}
