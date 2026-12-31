package com.example.healthcoach

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.ai.Coach
import com.example.healthcoach.data.ActionLog
import com.example.healthcoach.data.ActionUndo
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.FoodLookup
import com.example.healthcoach.data.FoodMatch
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.LOOKUP_SOURCE_WEB
import com.example.healthcoach.data.LookupCandidate
import com.example.healthcoach.data.Repo
import com.example.healthcoach.data.Tokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList

/** ViewModel wiring for local quick commands: stored weekly/monthly reports, undo and fasting. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MainViewModelQuickCommandTest {
    private lateinit var app: Application
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private val dispatcher = StandardTestDispatcher()
    private val today = LocalDate.now()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        app = ApplicationProvider.getApplicationContext()
        ctx = app
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
        Tokens(ctx).put("last_sync_ms", System.currentTimeMillis())
        // Reports require a configured key; the HTTP call itself is replaced by the test seam.
        Tokens(ctx).put("ai_key", "test-key")
        Tokens(ctx).put("ai_base", "https://ai.test/v1")
        Tokens(ctx).put("ai_model", "test-model")
        Coach.onlineCheck = { true }
        Coach.httpCall = { req -> aiReply(req) }
        Coach.reviewCall = { _, items, _, _ -> items }
    }

    @After
    fun tearDown() {
        Coach.resetHooks()
        Dispatchers.resetMain()
    }

    /** Minimal OpenAI-compatible answer: reports are identified by their user prompt. */
    private fun aiReply(req: Request): JsonObject {
        val body = Buffer()
        req.body!!.writeTo(body)
        val request = Json.parseToJsonElement(body.readUtf8()).jsonObject
        val messages = request["messages"]?.toString().orEmpty()
        val text = if (messages.contains("monthly report")) "Monthly summary" else "Weekly summary"
        return buildJsonObject {
            put("choices", buildJsonArray {
                add(buildJsonObject { put("message", buildJsonObject { put("content", text) }) })
            })
        }
    }

    private fun waitFor(timeoutMs: Long = 60_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            dispatcher.scheduler.advanceUntilIdle()
            if (cond()) return
            if (System.currentTimeMillis() > end) fail("Condition was not met in ${timeoutMs}ms")
            Thread.sleep(10)
        }
    }

    @Test
    fun weeklyReviewQuickCommandStoresWeeklyReport() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        assertTrue(vm.runQuickCommand("Weekly review!"))
        waitFor { runBlocking { dao.allReports().any { it.kind == "weekly" } } }
        val report = runBlocking { dao.allReports().single() }
        assertEquals("weekly", report.kind)
        assertTrue(report.text.contains("Weekly summary"))
        assertTrue(report.text.isNotBlank())
        assertFalse(report.text.contains("<"))
    }

    @Test
    fun monthlyReportQuickCommandStoresMonthlyReport() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        assertTrue(vm.runQuickCommand("Monatsbericht"))
        waitFor { runBlocking { dao.allReports().any { it.kind == "monthly" } } }
        val report = runBlocking { dao.allReports().single() }
        assertEquals("monthly", report.kind)
        assertTrue(report.text.contains("Monthly summary"))
        assertTrue(report.text.isNotBlank())
        assertEquals(today.withDayOfMonth(1).toString(), report.weekStart)
    }

    @Test
    fun undoQuickCommandRemovesLastAiFoodAction() = runBlocking {
        val id = Repo.addFood(
            ctx, Food(date = today.toString(), text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast")
        )
        ActionLog.add(Tokens(ctx), "food_added", "Oats", ActionUndo.idsJson(listOf(id)))
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        assertNotNull(dao.foodById(id))
        assertTrue(vm.runQuickCommand("undo"))
        // Wait for the undo coroutine to finish both the delete and the action-log update.
        waitFor { runBlocking { dao.foodById(id) == null && ActionLog.list(Tokens(ctx)).isEmpty() } }
        assertTrue(ActionLog.list(Tokens(ctx)).isEmpty())
    }

    @Test
    fun fastQuickCommandsStartAndEndTheFast() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        assertTrue(vm.runQuickCommand("fast start"))
        waitFor { runBlocking { dao.activeFastNow() != null } }
        assertTrue(vm.runQuickCommand("fasten ende"))
        waitFor { runBlocking { dao.activeFastNow() == null } }
        assertTrue(runBlocking { dao.allFasts().isNotEmpty() })
    }

    @Test
    fun freeTextIsNotSwallowedByQuickCommands() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        assertFalse(vm.runQuickCommand("2 eggs"))
        assertFalse(vm.runQuickCommand("weekly review please"))
    }

    private fun aiContent(content: String, finish: String = "stop"): JsonObject = buildJsonObject {
        put("choices", buildJsonArray {
            add(buildJsonObject {
                put("message", buildJsonObject { put("content", content) })
                put("finish_reason", finish)
            })
        })
    }

    /** Offline lookup stub so no real product search runs during the food card tests. */
    private fun webLookup() {
        Coach.lookupCall = { _, _, q, date, meal, planned ->
            val c = LookupCandidate(
                name = q.desc, source = LOOKUP_SOURCE_WEB, sourceLabel = "web",
                kcal100 = 100.0, protein100 = 10.0, carbs100 = 10.0, fat100 = 1.0
            )
            val base = FoodMatch(
                query = q, date = date, meal = meal, planned = planned, chosen = c, alternatives = emptyList(),
                grams = q.grams.coerceAtLeast(1), kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0
            )
            FoodLookup.recalc(base, base.grams, c)
        }
    }

    @Test
    fun aiLogTextShowsCardWhenFirstReplyWasCutOff() {
        webLookup()
        val bodies = mutableListOf<String>()
        var calls = 0
        Coach.httpCall = { req ->
            calls++
            val b = Buffer()
            req.body!!.writeTo(b)
            bodies += b.readUtf8()
            val good = "Ich trage es ein.\n<dish>{\"name\":\"Bowl\",\"meal\":\"lunch\",\"ingredients\":[{\"desc\":\"Reis\",\"grams\":150,\"kcal100\":130,\"protein100\":3,\"carbs100\":28,\"fat100\":0.3}]}</dish>"
            if (calls == 1) aiContent("Ich trage es ein.\n<dish>{\"name\":\"Bowl\",\"meal\":\"lunch\",\"ingredients\":[{\"desc\":\"Reis\",\"grams\":150", finish = "length")
            else aiContent(good)
        }
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.aiLogText("Bowl mit Reis", "lunch", today)
        waitFor { vm.pendingItems.value?.isNotEmpty() == true }
        val pending = vm.pendingItems.value!!
        assertEquals(listOf("Reis"), pending.map { it.displayName })
        assertEquals("Bowl", pending.single().dishName)
        assertEquals(2, calls)
        assertTrue(bodies[1].contains("\"max_tokens\":3200"))
    }

    @Test
    fun aiLogTextShowsWarningWhenFoodTagStaysUnreadable() {
        var calls = 0
        Coach.httpCall = { _ ->
            calls++
            aiContent("Versuch.\n<item>{kaputt}</item>")
        }
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val msgs = CopyOnWriteArrayList<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch { vm.messages.collect { msgs += it } }
        Thread.sleep(150)
        vm.aiLogText("Apfel", null, today)
        waitFor { calls == 3 && msgs.isNotEmpty() }
        assertTrue(vm.pendingItems.value.isNullOrEmpty())
        assertEquals(ctx.getString(R.string.data_coach_food_tag_unreadable), msgs.last())
        scope.cancel()
    }
}
