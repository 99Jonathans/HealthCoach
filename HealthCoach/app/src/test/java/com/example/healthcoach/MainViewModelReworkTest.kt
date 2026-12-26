package com.example.healthcoach

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.ai.Attachments
import com.example.healthcoach.ai.Coach
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Chat
import com.example.healthcoach.data.ChatImageCleanup
import com.example.healthcoach.data.ChatThread
import com.example.healthcoach.data.DietProfile
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.joinImagePaths
import com.example.healthcoach.data.splitImagePaths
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
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList

/** Rework round: daily nutrition chat, multi attachments, immediate undo, chat content search, diet profile, app lock. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MainViewModelReworkTest {
    private lateinit var app: Application
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private val dispatcher = StandardTestDispatcher()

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
        Tokens(ctx).put("ai_key", "test-key")
        Tokens(ctx).put("ai_base", "https://ai.test/v1")
        Tokens(ctx).put("ai_model", "test-model")
        Coach.onlineCheck = { true }
    }

    @After
    fun tearDown() {
        Coach.resetHooks()
        Dispatchers.resetMain()
    }

    private fun waitFor(timeoutMs: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            dispatcher.scheduler.advanceUntilIdle()
            if (cond()) return
            if (System.currentTimeMillis() > end) fail("Condition was not met in ${timeoutMs}ms")
            Thread.sleep(10)
        }
    }

    @Test
    fun nutritionChatStartsNewThreadEveryDayAndKeepsHistory() = runBlocking {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val today = LocalDate.now()
        val yesterday = today.minusDays(1)
        val idOld = vm.ensureThread("nutrition", yesterday)
        assertEquals(idOld, vm.ensureThread("nutrition", yesterday))
        assertTrue(dao.threadById(idOld)!!.title.contains(yesterday.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))))
        dao.addChat(Chat(role = "user", content = "Frühstück gestern", ts = 1, context = "nutrition", threadId = idOld))

        val idToday = vm.ensureThread("nutrition", today)
        assertTrue(idToday != idOld)
        assertEquals(today.toString() + ":" + idToday, Tokens(ctx).str("thread_nutrition_day"))
        // The old daily chat stays in the history of the persona.
        val all = dao.threadsNow("nutrition")
        assertEquals(2, all.size)
        assertTrue(all.any { it.id == idOld })

        // General chats keep their single active thread (no daily split).
        val g1 = vm.ensureThread("general")
        val g2 = vm.ensureThread("general")
        assertEquals(g1, g2)

        // Switching back to the old nutrition chat works and is not overwritten.
        vm.setCoachContext("nutrition")
        waitFor { vm.activeThread.value == idToday && vm.coachContext.value == "nutrition" }
        vm.selectThread(idOld)
        assertEquals(idOld, vm.activeThread.value)
        assertEquals(idOld, Tokens(ctx).long("thread_nutrition"))
        assertTrue(dao.allChats().any { it.threadId == idOld && it.content == "Frühstück gestern" })
        assertEquals(idToday, vm.ensureThread("nutrition", today))
    }

    @Test
    fun severalAttachmentsAreStoredTogetherAndCleanedUpCorrectly() {
        // Helper: several file names on the leading attachment lines, caption below.
        val content = Attachments.buildAll(listOf("a.pdf", "b.txt"), "Was steht drin?")
        assertEquals("\uD83D\uDCCE a.pdf\n\uD83D\uDCCE b.txt\nWas steht drin?", content)
        assertEquals(listOf("a.pdf", "b.txt"), Attachments.names(content))
        assertEquals("a.pdf", Attachments.name(content))
        assertEquals("Was steht drin?", Attachments.caption(content))
        assertEquals("", Attachments.caption(Attachments.buildAll(listOf("a.pdf"), "  ")))
        assertNull(Attachments.name("Normale Nachricht"))
        // Paths of one message are stored newline-separated and split again.
        val joined = joinImagePaths(listOf("/a/1.jpg", "/a/2.txt"))
        assertEquals(listOf("/a/1.jpg", "/a/2.txt"), splitImagePaths(joined))
        assertNull(joinImagePaths(emptyList()))

        // Chat cleanup keeps every referenced file of a multi-attachment message.
        runBlocking {
            val dir = File(ctx.filesDir, "chat_images").apply { mkdirs() }
            val f1 = File(dir, "multi_a.jpg").apply { writeBytes(byteArrayOf(1)) }
            val f2 = File(dir, "multi_b.jpg").apply { writeBytes(byteArrayOf(2)) }
            val orphan = File(dir, "multi_c.jpg").apply { writeBytes(byteArrayOf(3)) }
            val th = dao.addThread(ChatThread(title = "x", createdTs = 1, context = "general"))
            dao.addChat(
                Chat(
                    role = "user", content = "two photos", ts = 1, context = "general", threadId = th,
                    imagePath = joinImagePaths(listOf(f1.absolutePath, f2.absolutePath))
                )
            )
            ChatImageCleanup.cleanup(ctx, dao)
            assertTrue(f1.exists())
            assertTrue(f2.exists())
            assertFalse(orphan.exists())
        }
    }

    @Test
    fun aiChangeOffersImmediateUndoAndUndoRemovesIt() {
        Coach.streamOverride = { _, _ -> "<water>{\"ml\":250}</water> Wasser gespeichert." }
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val bars = CopyOnWriteArrayList<UndoBar>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch { vm.undoBars.collect { bars += it } }
        Thread.sleep(150) // let the collector subscribe before the change happens
        vm.send("Ich habe 250 ml Wasser getrunken")
        waitFor { runBlocking { dao.allWater().isNotEmpty() } && bars.isNotEmpty() }
        assertEquals("Undo", bars.first().actionLabel)
        assertTrue(bars.first().message.isNotBlank())

        bars.first().onAction()
        waitFor { runBlocking { dao.allWater().isEmpty() } }
        scope.cancel()
    }

    @Test
    fun chatSearchFindsMessageContentAndEscapesWildcards() = runBlocking {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.setCoachContext("general")
        waitFor { vm.activeThread.value > 0L && vm.coachContext.value == "general" }
        val generalId = vm.activeThread.value
        val other = dao.addThread(ChatThread(title = "Lunch ideas", createdTs = 1, context = "general"))
        dao.addChat(Chat(role = "user", content = "Banana bread recipe please", ts = 10, context = "general", threadId = generalId))
        dao.addChat(Chat(role = "user", content = "100% cocoa", ts = 11, context = "general", threadId = other))

        val hits = vm.searchChatThreads("banana")
        assertTrue(hits.containsKey(generalId))
        assertTrue(hits[generalId]!!.contains("Banana bread", ignoreCase = true))
        assertFalse(hits.containsKey(other))
        // '%' is searched literally, not as an SQL wildcard, and very short queries are ignored.
        assertEquals(setOf(other), vm.searchChatThreads("100%").keys)
        assertTrue(vm.searchChatThreads("x").isEmpty())
        assertTrue(chatSearchSnippet("Eine lange Nachricht mit Banane am Ende", "Banane", radius = 6).contains("Banane"))
    }

    @Test
    fun dietProfileAndAppLockAreSavedReloadedAndAiSettingsRefresh() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        vm.saveDietProfile(DietProfile("vegan", listOf("Peanuts", "peanuts", " "), listOf("Mushrooms")))
        assertEquals(DietProfile("vegan", listOf("Peanuts"), listOf("Mushrooms")), vm.dietProfile.value)
        assertEquals("vegan", Tokens(ctx).str("diet_type"))
        assertEquals("Peanuts", Tokens(ctx).str("diet_allergies"))

        vm.saveAppLock(true)
        assertTrue(vm.appLock.value)
        assertEquals(1L, Tokens(ctx).long("app_lock"))

        // Values set by the AI (tokens) are visible after refreshAiState.
        Tokens(ctx).put("coach_mode", "chat")
        Tokens(ctx).put("autopilot", 0L)
        Tokens(ctx).put("style_nutrition", "short")
        vm.refreshAiState()
        assertEquals("chat", vm.coachMode.value)
        assertEquals(0, vm.autopilot.value)
        assertEquals("short", vm.chatStyles.value["nutrition"])

        val vm2 = MainViewModel(app)
        waitFor { vm2.activeThread.value > 0L }
        assertEquals(vm.dietProfile.value, vm2.dietProfile.value)
        assertTrue(vm2.appLock.value)

        // Restore/wipe reload: changed tokens become visible right away, not only after a restart.
        Tokens(ctx).put("diet_type", "vegetarian")
        Tokens(ctx).remove("diet_allergies")
        Tokens(ctx).put("app_lock", 0L)
        vm.reloadFromTokens()
        assertEquals("vegetarian", vm.dietProfile.value.dietType)
        assertTrue(vm.dietProfile.value.allergies.isEmpty())
        assertEquals(false, vm.appLock.value)
    }

    @Test
    fun sendingSeveralFilesCreatesOneMessageAndSendsAllTextsToTheModel() {
        var prompt = ""
        Coach.streamOverride = { req, _ ->
            val body = Buffer()
            req.body!!.writeTo(body)
            prompt = body.readUtf8()
            "Alles gelesen."
        }
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val f1 = File(ctx.cacheDir, "meal_plan.txt").apply { writeText("Haferflocken mit Beeren") }
        val f2 = File(ctx.cacheDir, "shopping.txt").apply { writeText("Milch, Brot, Aepfel") }
        vm.sendAttachments("Bitte zusammenfassen", null, emptyList(), listOf(Uri.fromFile(f1), Uri.fromFile(f2)))
        waitFor { runBlocking { dao.allChats().any { it.role == "assistant" } } && !vm.thinking.value }
        val user = runBlocking { dao.allChats().first { it.role == "user" } }
        assertEquals(listOf("meal_plan.txt", "shopping.txt"), Attachments.names(user.content))
        assertEquals("Bitte zusammenfassen", Attachments.caption(user.content))
        assertEquals(2, splitImagePaths(user.imagePath).size)
        assertTrue(prompt.contains("Haferflocken mit Beeren"))
        assertTrue(prompt.contains("Milch, Brot, Aepfel"))
        assertTrue(runBlocking { dao.allChats().any { it.role == "assistant" && it.content.contains("Alles gelesen") } })
    }
}
