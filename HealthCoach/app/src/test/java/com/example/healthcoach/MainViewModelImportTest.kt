package com.example.healthcoach

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.ai.Coach
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.Repo
import com.example.healthcoach.data.Tokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

/** ViewModel wiring for history file import: review, overlap choices, AI fallback and error notes. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MainViewModelImportTest {
    private lateinit var app: Application
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private val dispatcher = StandardTestDispatcher()
    private val day = LocalDate.now().minusDays(3).toString()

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
        Coach.httpCall = { req -> reply(aiAnswer(req)) }
    }

    @After
    fun tearDown() {
        Coach.resetHooks()
        Dispatchers.resetMain()
    }

    private fun reply(content: String): JsonObject = buildJsonObject {
        put("choices", buildJsonArray {
            add(buildJsonObject { put("message", buildJsonObject { put("content", content) }) })
        })
    }

    /** Minimal OpenAI-compatible answer: free-form file import returns one food and one workout. */
    private fun aiAnswer(req: okhttp3.Request): String {
        val body = Buffer()
        req.body!!.writeTo(body)
        val request = Json.parseToJsonElement(body.readUtf8()).jsonObject
        val messages = request["messages"].toString()
        if (!messages.contains("history")) return "[]"
        return "[" +
            """{"type":"food","date":"$day","meal":"frühstück","name":"2 Eier mit Brot","grams":250,"kcal":450,"protein":22,"carbs":35,"fat":22},""" +
            """{"type":"workout","date":"$day","name":"Push day","durationMin":45,"kcal":300,"description":"Bench Press: 80x8, 80x8"}""" +
            "]"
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

    private fun writeFile(name: String, text: String): File {
        val dir = File(ctx.cacheDir, "import_test").apply { mkdirs() }
        val f = File(dir, name)
        f.writeText(text, Charsets.UTF_8)
        return f
    }

    private fun foodCsv(kcal: Int): String =
        "Date,Meal,Food,Kcal,Protein,Carbs,Fat\n$day,Breakfast,Haferflocken,$kcal,10,54,6\n"

    private fun collectMessages(vm: MainViewModel): Pair<MutableList<String>, Job> {
        val msgs = mutableListOf<String>()
        val job = CoroutineScope(SupervisorJob() + dispatcher).launch { vm.messages.collect { msgs += it } }
        dispatcher.scheduler.advanceUntilIdle()
        return msgs to job
    }

    @Test
    fun csvFilesAreReviewedAndAddedOnce() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val uri = Uri.fromFile(writeFile("food.csv", foodCsv(300)))
        // The same file picked twice is deduplicated inside the review.
        vm.importHistoryUris(listOf(uri, uri))
        waitFor { vm.importReview.value != null }
        val review = vm.importReview.value!!
        assertEquals(1, review.items.size)
        assertEquals(0, review.conflicts.size)
        assertEquals(1, review.duplicates)
        assertTrue(review.notes.any { it.contains("food.csv") })
        assertTrue(review.notes.any { it.contains(app.getString(R.string.import_note_duplicates, 1)) })
        assertTrue(runBlocking { dao.allFood().isEmpty() })

        vm.applyHistoryImport(emptySet())
        waitFor { vm.importReview.value == null && runBlocking { dao.allFood().size } == 1 }
        val f = runBlocking { dao.allFood().single() }
        assertEquals(day, f.date)
        assertEquals("breakfast", f.meal)
        assertEquals("Haferflocken", f.text)
        assertEquals(300.0, f.kcal, 0.001)
        assertEquals(10.0, f.protein, 0.001)
        assertNull(vm.importBusy.value)
        assertTrue(runBlocking { dao.allWorkoutsList().isEmpty() })
    }

    @Test
    fun overlapIsAskedAndKeptOrReplacedByChoice() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        runBlocking {
            Repo.saveFoods(
                ctx,
                listOf(Food(date = day, text = "Haferflocken", kcal = 250.0, protein = 10.0, carbs = 50.0, fat = 5.0, meal = "breakfast", grams = 100))
            )
        }
        val uri = Uri.fromFile(writeFile("food.csv", foodCsv(300)))

        // Default: keep the existing row.
        vm.importHistoryUris(listOf(uri))
        waitFor { vm.importReview.value != null }
        val keepReview = vm.importReview.value!!
        assertEquals(1, keepReview.conflicts.size)
        assertTrue(keepReview.fresh.isEmpty())
        vm.applyHistoryImport(emptySet())
        waitFor { vm.importReview.value == null && vm.importBusy.value == null }
        val kept = runBlocking { dao.allFood() }
        assertEquals(1, kept.size)
        assertEquals(250.0, kept.single().kcal, 0.001)

        // Second import: take the imported row.
        vm.importHistoryUris(listOf(uri))
        waitFor { vm.importReview.value != null }
        val takeReview = vm.importReview.value!!
        assertEquals(1, takeReview.conflicts.size)
        val key = takeReview.conflicts.single().key
        vm.applyHistoryImport(setOf(key))
        waitFor { vm.importReview.value == null && runBlocking { dao.allFood().single().kcal } == 300.0 }
        val replaced = runBlocking { dao.allFood() }
        assertEquals(1, replaced.size)
        assertEquals(300.0, replaced.single().kcal, 0.001)
        assertEquals("Haferflocken", replaced.single().text)
    }

    @Test
    fun freeformTextIsReadByAiAndWorkoutSetsAreCreated() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val text = "Gestern zum Frühstück hatte ich 2 Eier mit Brot und einen Kaffee.\nDanach war ich im Fitnessstudio."
        val uri = Uri.fromFile(writeFile("diary.txt", text))
        vm.importHistoryUris(listOf(uri))
        waitFor { vm.importReview.value != null }
        val review = vm.importReview.value!!
        assertEquals(2, review.items.size)
        assertTrue(review.items.all { it.viaAi })
        assertTrue(review.conflicts.isEmpty())
        assertTrue(review.notes.any { it == app.getString(R.string.import_note_ai, "diary.txt", 2) })

        vm.applyHistoryImport(emptySet())
        waitFor { vm.importReview.value == null && runBlocking { dao.allFood().size == 1 && dao.allWorkoutsList().size == 1 } }
        val food = runBlocking { dao.allFood().single() }
        assertEquals("2 Eier mit Brot", food.text)
        assertEquals("breakfast", food.meal)
        assertEquals(450.0, food.kcal, 0.001)
        assertEquals(22.0, food.protein, 0.001)
        assertEquals(250, food.grams)
        assertEquals(day, food.date)
        val workout = runBlocking { dao.allWorkoutsList().single() }
        assertEquals("Push day", workout.name)
        assertEquals(45, workout.durationMin)
        assertEquals("import_ai", workout.source)
        assertEquals(day, workout.date)
        val sets = runBlocking { dao.setsFor(workout.id) }
        assertEquals(2, sets.size)
        assertEquals("Bench Press", sets[0].exercise)
        assertEquals(80.0, sets[0].weightKg, 0.0)
        assertEquals(8, sets[0].reps)
    }

    @Test
    fun failedAiReadAddsNothingAndShowsTheReason() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val (msgs, job) = collectMessages(vm)
        Coach.httpCall = { throw IllegalStateException("HTTP 401") }
        val uri = Uri.fromFile(writeFile("diary.txt", "Gestern hatte ich zwei Eier zum Frühstück und war im Fitnessstudio."))
        vm.importHistoryUris(listOf(uri))
        waitFor { msgs.isNotEmpty() }
        job.cancel()
        val msg = msgs.joinToString("\n")
        assertTrue(msg.contains("diary.txt"))
        assertTrue(msg.contains(app.getString(R.string.data_ai_bad_key)))
        assertNull(vm.importReview.value)
        assertNull(vm.importBusy.value)
        assertTrue(runBlocking { dao.allFood().isEmpty() && dao.allWorkoutsList().isEmpty() })
    }

    @Test
    fun mixedFilesCombineInOneReview() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val csv = Uri.fromFile(writeFile("food.csv", foodCsv(300)))
        val notes = Uri.fromFile(writeFile("diary.txt", "Gestern hatte ich zwei Eier zum Frühstück und war im Fitnessstudio."))
        vm.importHistoryUris(listOf(csv, notes))
        waitFor { vm.importReview.value != null }
        val review = vm.importReview.value!!
        assertEquals(3, review.items.size)
        assertEquals(1, review.items.count { !it.viaAi })
        assertEquals(2, review.items.count { it.viaAi })
        assertTrue(review.items.any { it.entry is com.example.healthcoach.data.HistoryImport.Entry.FoodEntry && !it.viaAi })
        assertTrue(review.items.any { it.entry is com.example.healthcoach.data.HistoryImport.Entry.WorkoutEntry && it.viaAi })
        vm.cancelHistoryImport()
        assertNull(vm.importReview.value)
        assertTrue(runBlocking { dao.allFood().isEmpty() && dao.allWorkoutsList().isEmpty() })
    }

    private fun foodCsvLunch(kcal: Int): String =
        "Date,Meal,Food,Kcal,Protein,Carbs,Fat\n$day,Lunch,Reis,$kcal,8,60,3\n"

    @Test
    fun excludedFilesAreNotWritten() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val uriA = Uri.fromFile(writeFile("food.csv", foodCsv(300)))
        val uriB = Uri.fromFile(writeFile("more.csv", foodCsvLunch(450)))
        vm.importHistoryUris(listOf(uriA, uriB))
        waitFor { vm.importReview.value != null }
        val review = vm.importReview.value!!
        assertEquals(2, review.files.size)
        assertEquals(2, review.items.size)
        assertEquals(setOf("food.csv", "more.csv"), review.files.map { it.name }.toSet())
        val more = review.files.first { it.name == "more.csv" }
        assertEquals(1, more.foodCount)
        assertEquals(450, more.kcalSum)

        // Deselect the second file: only the first file is written.
        vm.applyHistoryImport(emptySet(), setOf("more.csv"))
        waitFor { runBlocking { dao.allFood().size } == 1 }
        waitFor { vm.importReview.value == null && vm.importBusy.value == null }
        val foods = runBlocking { dao.allFood() }
        assertEquals("Haferflocken", foods.single().text)
        assertEquals(300.0, foods.single().kcal, 0.001)
    }

    @Test
    fun applyShowsUndoBarAndUndoReversesTheBatch() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        runBlocking {
            Repo.saveFoods(
                ctx,
                listOf(Food(date = day, text = "Haferflocken", kcal = 250.0, protein = 10.0, carbs = 50.0, fat = 5.0, meal = "breakfast", grams = 100))
            )
        }
        val (msgs, msgJob) = collectMessages(vm)
        val bars = mutableListOf<UndoBar>()
        val barJob = CoroutineScope(SupervisorJob() + dispatcher).launch { vm.undoBars.collect { bars += it } }
        dispatcher.scheduler.advanceUntilIdle()
        try {
            val uri = Uri.fromFile(writeFile("food.csv", foodCsv(300)))
            vm.importHistoryUris(listOf(uri))
            waitFor { vm.importReview.value != null }
            val review = vm.importReview.value!!
            val key = review.conflicts.single().key
            vm.applyHistoryImport(setOf(key))
            waitFor { vm.importReview.value == null && runBlocking { dao.allFood().singleOrNull()?.kcal } == 300.0 }
            waitFor { bars.isNotEmpty() }
            val bar = bars.last()
            assertEquals(app.getString(R.string.import_done, 1, 1, 0), bar.message)
            assertEquals(app.getString(R.string.common_undo), bar.actionLabel)
            assertNull(vm.importBusy.value)

            // One tap on the snackbar action reverses the whole batch: replaced row is back, imported row gone.
            bar.onAction()
            waitFor { runBlocking { dao.allFood().singleOrNull()?.kcal } == 250.0 }
            val restored = runBlocking { dao.allFood() }
            assertEquals(1, restored.size)
            assertEquals("Haferflocken", restored.single().text)
            assertEquals(250.0, restored.single().kcal, 0.001)
            waitFor { msgs.any { it == app.getString(R.string.import_undo_action) } }
        } finally {
            barJob.cancel(); msgJob.cancel()
        }
    }

    @Test
    fun undoBarAlsoReversesFreshEntries() {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        val bars = mutableListOf<UndoBar>()
        val barJob = CoroutineScope(SupervisorJob() + dispatcher).launch { vm.undoBars.collect { bars += it } }
        dispatcher.scheduler.advanceUntilIdle()
        try {
            val uri = Uri.fromFile(writeFile("food.csv", foodCsv(300)))
            vm.importHistoryUris(listOf(uri))
            waitFor { vm.importReview.value != null }
            vm.applyHistoryImport(emptySet())
            waitFor { runBlocking { dao.allFood().size } == 1 }
            waitFor { bars.isNotEmpty() }
            assertEquals(app.getString(R.string.import_done, 1, 0, 0), bars.single().message)
            bars.single().onAction()
            waitFor { runBlocking { dao.allFood().isEmpty() } }
        } finally {
            barJob.cancel()
        }
    }
}
