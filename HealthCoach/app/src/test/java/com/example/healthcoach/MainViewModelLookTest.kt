package com.example.healthcoach

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.ai.Coach
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Backup
import com.example.healthcoach.data.LookAdvice
import com.example.healthcoach.data.LookAdviceStore
import com.example.healthcoach.data.LookAiChatStore
import com.example.healthcoach.data.LookAnalysis
import com.example.healthcoach.data.LookAnalysisStore
import com.example.healthcoach.data.LookCustomStepStore
import com.example.healthcoach.data.LookDraft
import com.example.healthcoach.data.LookDraftStore
import com.example.healthcoach.data.LookFavoriteStore
import com.example.healthcoach.data.LookForecast
import com.example.healthcoach.data.LookForecastStore
import com.example.healthcoach.data.ProgressPhoto
import com.example.healthcoach.data.SkinDiaryDraft
import com.example.healthcoach.data.LookHabitStore
import com.example.healthcoach.data.LookPhotos
import com.example.healthcoach.data.LookPhysiqueStore
import com.example.healthcoach.data.PhysiqueAnalysis
import com.example.healthcoach.data.PhysiqueScores
import com.example.healthcoach.data.LookProfile
import com.example.healthcoach.data.LookProfileStore
import com.example.healthcoach.data.LookScores
import com.example.healthcoach.data.LookTip
import com.example.healthcoach.data.LookTryOn
import com.example.healthcoach.data.LookTryOnStore
import com.example.healthcoach.data.ProgressPhotos
import com.example.healthcoach.data.SkinDiaryEntry
import com.example.healthcoach.data.SkinDiaryStore
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.lookAdviceSourceKey
import com.example.healthcoach.data.lookHabitsDoneOn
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
import kotlinx.serialization.json.add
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MainViewModelLookTest {
    private lateinit var app: Application
    private lateinit var ctx: Context
    private lateinit var tokens: Tokens
    private val dispatcher = StandardTestDispatcher()
    private val today: LocalDate = LocalDate.now()
    private val todayKey: String = today.toString()
    private var aiCalls = 0
    private var lastBody = ""
    private var responder: (Request, String) -> String = { _, _ -> ANALYSIS_OK }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        app = ApplicationProvider.getApplicationContext()
        ctx = app
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        LookPhotos.dir(ctx).deleteRecursively()
        tokens = Tokens(ctx)
        tokens.put("ai_key", "test-key")
        tokens.put("ai_base", "https://ai.test/v1")
        tokens.put("ai_model", "test-model")
        aiCalls = 0
        lastBody = ""
        responder = { _, _ -> ANALYSIS_OK }
        Coach.onlineCheck = { true }
        Coach.httpCall = { req ->
            aiCalls++
            val buffer = Buffer()
            req.body!!.writeTo(buffer)
            lastBody = buffer.readUtf8()
            reply(responder(req, lastBody))
        }
    }

    @After
    fun tearDown() {
        Coach.resetHooks()
        Dispatchers.resetMain()
        LookPhotos.dir(ctx).deleteRecursively()
    }

    private fun reply(content: String): JsonObject = buildJsonObject {
        put("choices", buildJsonArray {
            add(buildJsonObject { put("message", buildJsonObject { put("content", content) }) })
        })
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

    private fun newVm(): MainViewModel {
        val vm = MainViewModel(app)
        waitFor { vm.activeThread.value > 0L }
        return vm
    }

    private fun collectMessages(vm: MainViewModel): Pair<MutableList<String>, Job> {
        val msgs = mutableListOf<String>()
        val job = CoroutineScope(SupervisorJob() + dispatcher).launch { vm.messages.collect { msgs += it } }
        dispatcher.scheduler.advanceUntilIdle()
        return msgs to job
    }

    private fun lookFile(name: String, content: String = name): File {
        val dir = LookPhotos.dir(ctx).apply { mkdirs() }
        return File(dir, name).apply { writeBytes(content.toByteArray()) }
    }

    /** Real decodable PNG bytes, so AI image results are stored as JPEG like on a phone. */
    private fun pngBytes(w: Int = 12, h: Int = 12): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)
        return bos.toByteArray()
    }

    private fun analysis(
        id: String, ts: Long, front: String, side: String = "",
        scores: LookScores = LookScores(80, 78, 74, 70, 82, 76, 72, 68)
    ) = LookAnalysis(
        id = id, createdTs = ts, date = todayKey, frontPath = front, sidePath = side, scores = scores,
        summary = "Guter Start", strengths = listOf("Augen"), tips = listOf(LookTip("skin", "SPF", "Jeden Morgen", 1)),
        hairRecommended = listOf("Textured Crop"), hairAvoid = listOf("Pompadour"), barberTip = "Seiten kurz",
        skinTips = listOf("Reinigen"), styleTips = listOf("Marineblau")
    )

    private fun adviceJson(headline: String, points: List<String>, avoid: List<String> = emptyList()): String =
        buildJsonObject {
            put("headline", headline)
            put("points", buildJsonArray { points.forEach { add(it) } })
            put("avoid", buildJsonArray { avoid.forEach { add(it) } })
        }.toString()

    // ---- face analysis ---------------------------------------------------

    @Test
    fun analyzeLookStoresResultFillsProfileGapsAndCleansUp() {
        val vm = newVm()
        val front = lookFile("front.jpg", "FRONT")
        val side = lookFile("side.jpg", "SIDE")
        vm.saveLookProfile(LookProfile(skinType = "dry", hairTexture = "curly", concerns = listOf("blemishes")))
        vm.lookDraft.value = LookDraft(front.absolutePath, side.absolutePath)
        val orphan = lookFile("orphan.jpg", "ORPHAN")
        val (msgs, job) = collectMessages(vm)

        vm.analyzeLook()
        waitFor { vm.lookAnalyses.value.isNotEmpty() && vm.lookBusy.value == null }

        assertEquals(1, aiCalls)
        assertTrue(lastBody.contains("image_url"))
        assertTrue(lastBody.contains("data:image/jpeg;base64,"))
        assertTrue(lastBody.contains("face_shape: dry") || lastBody.contains("skin_type: dry"))
        val a = vm.lookAnalyses.value.single()
        assertTrue(a.id.startsWith("look_"))
        assertEquals(todayKey, a.date)
        assertEquals(front.absolutePath, a.frontPath)
        assertEquals(side.absolutePath, a.sidePath)
        assertEquals("round", a.faceShape)
        assertEquals("sensitive", a.skinType)
        assertEquals("warm", a.undertone)
        assertEquals(LookScores(80, 78, 74, 70, 82, 76, 72, 68), a.scores)
        assertEquals(listOf("Textured Crop"), a.hairRecommended)
        assertEquals("Seiten kurz", a.barberTip)

        // Profile gaps are filled; existing values stay.
        val profile = vm.lookProfile.value
        assertEquals("round", profile.faceShape)
        assertEquals("dry", profile.skinType)
        assertEquals("warm", profile.undertone)
        assertEquals("curly", profile.hairTexture)
        assertEquals(listOf("blemishes"), profile.concerns)
        assertEquals(profile, LookProfileStore.load(tokens))
        assertEquals(listOf(a), LookAnalysisStore.load(tokens))

        assertEquals(LookDraft(), vm.lookDraft.value)
        assertEquals(LookDraft(), LookDraftStore.load(tokens))
        assertNull(vm.lookError.value)
        assertTrue(front.exists())
        assertTrue(side.exists())
        assertFalse(orphan.exists())
        waitFor { msgs.any { it == ctx.getString(R.string.look_analysis_saved) } }
        job.cancel()
    }

    @Test
    fun analyzeFailureKeepsDraftAndMapsErrors() {
        val vm = newVm()
        val front = lookFile("front.jpg", "FRONT")
        val draft = LookDraft(front.absolutePath, "")
        vm.lookDraft.value = draft

        responder = { _, _ -> """{"photo_ok": false, "reason": "Zu dunkel"}""" }
        vm.analyzeLook()
        waitFor { vm.lookError.value != null && vm.lookBusy.value == null }
        assertEquals(ctx.getString(R.string.look_photo_unusable, "Zu dunkel"), vm.lookError.value)
        assertTrue(vm.lookAnalyses.value.isEmpty())
        assertEquals(draft, vm.lookDraft.value)
        assertTrue(front.exists())

        vm.clearLookError()
        assertNull(vm.lookError.value)
        responder = { _, _ -> "Das Foto ist leider nicht nutzbar." }
        vm.analyzeLook()
        waitFor { vm.lookError.value != null && vm.lookBusy.value == null }
        assertEquals(ctx.getString(R.string.look_error_no_analysis), vm.lookError.value)
        assertEquals(draft, vm.lookDraft.value)
        assertEquals(2, aiCalls)

        vm.clearLookError()
        responder = { _, _ -> ANALYSIS_OK }
        vm.analyzeLook()
        waitFor { vm.lookAnalyses.value.isNotEmpty() && vm.lookBusy.value == null }
        assertEquals(LookDraft(), vm.lookDraft.value)
        assertNull(vm.lookError.value)
        assertEquals(3, aiCalls)
    }

    @Test
    fun analyzeWithoutFrontPhotoAsksForPhotoAndDoesNotCallAi() {
        val vm = newVm()
        val (msgs, job) = collectMessages(vm)
        vm.analyzeLook()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, aiCalls)
        assertNull(vm.lookError.value)
        assertNull(vm.lookBusy.value)
        assertTrue(vm.lookAnalyses.value.isEmpty())
        waitFor { msgs.any { it == ctx.getString(R.string.look_photo_need) } }
        job.cancel()
    }

    @Test
    fun removeLookAnalysisDeletesItsPhotosAndKeepsShared() {
        val front1 = lookFile("front1.jpg", "1")
        val front2 = lookFile("front2.jpg", "2")
        val sharedSide = lookFile("shared_side.jpg", "S")
        LookAnalysisStore.add(tokens, analysis("a1", 100, front1.absolutePath, sharedSide.absolutePath))
        LookAnalysisStore.add(tokens, analysis("a2", 200, front2.absolutePath, sharedSide.absolutePath))
        val vm = newVm()
        assertEquals(listOf("a2", "a1"), vm.lookAnalyses.value.map { it.id })
        val (msgs, job) = collectMessages(vm)

        vm.removeLookAnalysis("a1")
        waitFor { !front1.exists() }
        assertEquals(listOf("a2"), vm.lookAnalyses.value.map { it.id })
        assertTrue(front2.exists())
        assertTrue(sharedSide.exists())
        assertEquals(listOf("a2"), LookAnalysisStore.load(tokens).map { it.id })
        waitFor { msgs.any { it == ctx.getString(R.string.look_analysis_deleted) } }

        vm.removeLookAnalysis("a2")
        waitFor { vm.lookAnalyses.value.isEmpty() && !front2.exists() && !sharedSide.exists() }
        assertTrue(LookAnalysisStore.load(tokens).isEmpty())
        job.cancel()
    }

    // ---- advice ----------------------------------------------------------

    @Test
    fun lookAdviceSavesPerKindUsesAnalysisAndRemovesPersistently() {
        val vm = newVm()
        vm.saveLookProfile(LookProfile(faceShape = "round", hairTexture = "curly", hairEffort = "low", styleGoal = "clean"))
        vm.lookAnalyses.value = listOf(analysis("a1", 100, "/tmp/f.jpg"))
        responder = { _, body ->
            when {
                body.contains("Create my hair advice.") -> adviceJson("Frisurplan", listOf("Crop testen", "Seiten kurz"), listOf("Pompadour"))
                body.contains("Create my skin advice.") -> adviceJson("Hautplan", listOf("SPF täglich", "Sanft reinigen"))
                body.contains("Create my style advice.") -> adviceJson("Stilplan", listOf("Marineblau"))
                else -> adviceJson("Unbekannt", listOf("?"))
            }
        }

        // Unknown kinds are ignored without a request.
        vm.requestLookAdvice("bogus")
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, aiCalls)
        assertTrue(vm.lookAdvice.value.isEmpty())

        vm.requestLookAdvice("hair")
        waitFor { vm.lookAdvice.value.containsKey("hair") && vm.lookBusy.value == null }
        val hair = vm.lookAdvice.value.getValue("hair")
        assertEquals("hair", hair.kind)
        assertEquals("Frisurplan", hair.headline)
        assertEquals(listOf("Crop testen", "Seiten kurz"), hair.points)
        assertEquals(listOf("Pompadour"), hair.avoid)
        assertTrue(lastBody.contains("Create my hair advice."))
        assertTrue(lastBody.contains("Latest face analysis (AI estimate, data only)"))
        assertTrue(lastBody.contains("hair_texture: curly"))
        assertEquals("Frisurplan", LookAdviceStore.load(tokens).getValue("hair").headline)
        val expectedKey = lookAdviceSourceKey("hair", vm.lookProfile.value, vm.lookAnalyses.value.first())
        assertEquals(expectedKey, hair.sourceKey)
        assertEquals(24, hair.sourceKey.length)
        assertEquals(expectedKey, LookAdviceStore.load(tokens).getValue("hair").sourceKey)

        vm.requestLookAdvice("skin")
        waitFor { vm.lookAdvice.value.containsKey("skin") && vm.lookBusy.value == null }
        assertEquals("Hautplan", vm.lookAdvice.value.getValue("skin").headline)
        assertEquals(setOf("hair", "skin"), vm.lookAdvice.value.keys)
        assertEquals(setOf("hair", "skin"), LookAdviceStore.load(tokens).keys)

        vm.removeLookAdvice("hair")
        assertEquals(setOf("skin"), vm.lookAdvice.value.keys)
        assertEquals(setOf("skin"), LookAdviceStore.load(tokens).keys)
        assertEquals("Hautplan", LookAdviceStore.load(tokens).getValue("skin").headline)
        assertEquals(
            lookAdviceSourceKey("skin", vm.lookProfile.value, vm.lookAnalyses.value.first()),
            vm.lookAdvice.value.getValue("skin").sourceKey
        )

        // A later profile change makes the saved advice stale according to the fingerprint.
        val oldKey = vm.lookAdvice.value.getValue("skin").sourceKey
        vm.saveLookProfile(vm.lookProfile.value.copy(skinType = "oily"))
        assertNotEquals(oldKey, lookAdviceSourceKey("skin", vm.lookProfile.value, vm.lookAnalyses.value.first()))
        // The stored card stays until the user recreates or removes it.
        assertEquals(oldKey, vm.lookAdvice.value.getValue("skin").sourceKey)
    }

    @Test
    fun lookAdviceFailureShowsErrorWithoutSaving() {
        val vm = newVm()
        responder = { _, _ -> "Keine Beratung möglich." }
        vm.requestLookAdvice("style")
        waitFor { vm.lookError.value != null && vm.lookBusy.value == null }
        assertEquals(ctx.getString(R.string.look_error_no_advice), vm.lookError.value)
        assertTrue(vm.lookAdvice.value.isEmpty())
        assertTrue(LookAdviceStore.load(tokens).isEmpty())
        assertEquals(1, aiCalls)

        vm.clearLookError()
        responder = { _, _ -> adviceJson("Stilplan", listOf("Marineblau"), listOf("Neon")) }
        vm.requestLookAdvice("style")
        waitFor { vm.lookAdvice.value.containsKey("style") && vm.lookBusy.value == null }
        assertNull(vm.lookError.value)
        assertEquals("Stilplan", vm.lookAdvice.value.getValue("style").headline)
        assertEquals(listOf("Neon"), vm.lookAdvice.value.getValue("style").avoid)
        assertEquals(2, aiCalls)
    }

    // ---- profile, habits, diary, favorites --------------------------------

    @Test
    fun profileHabitsDiaryAndFavoritesPersistAndReload() {
        val vm = newVm()
        val (msgs, job) = collectMessages(vm)

        vm.saveLookProfile(LookProfile(faceShape = "oval", skinType = "dry", concerns = listOf("blemishes", "nope"), notes = "  Hallo  "))
        assertEquals("oval", vm.lookProfile.value.faceShape)
        assertEquals(listOf("blemishes"), vm.lookProfile.value.concerns)
        assertEquals("Hallo", vm.lookProfile.value.notes)
        assertEquals(vm.lookProfile.value, LookProfileStore.load(tokens))
        waitFor { msgs.any { it == ctx.getString(R.string.look_profile_saved) } }

        vm.toggleLookHabit("am_spf", today)
        vm.toggleLookHabit("gr_teeth", today)
        assertEquals(setOf("am_spf", "gr_teeth"), lookHabitsDoneOn(vm.lookHabits.value, today))
        assertEquals(vm.lookHabits.value, LookHabitStore.load(tokens))
        vm.toggleLookHabit("am_spf", today)
        assertEquals(setOf("gr_teeth"), lookHabitsDoneOn(vm.lookHabits.value, today))

        vm.saveSkinDiary(4, "  gut  ", today)
        assertEquals(listOf(SkinDiaryEntry(todayKey, 4, "gut", vm.lookDiary.value.single().ts)), vm.lookDiary.value)
        assertEquals(vm.lookDiary.value, SkinDiaryStore.load(tokens))
        waitFor { msgs.any { it == ctx.getString(R.string.look_diary_saved) } }
        vm.saveSkinDiary(2, "besser", today)
        assertEquals(1, vm.lookDiary.value.size)
        assertEquals(2, vm.lookDiary.value.single().condition)
        assertEquals("besser", vm.lookDiary.value.single().note)

        vm.toggleLookFavorite("buzz_cut")
        assertEquals(setOf("buzz_cut"), vm.lookFavorites.value)
        vm.toggleLookFavorite("not-a-style")
        assertEquals(setOf("buzz_cut"), vm.lookFavorites.value)
        assertEquals(setOf("buzz_cut"), LookFavoriteStore.load(tokens))

        // A fresh ViewModel loads the persisted state; reloadFromTokens behaves the same and clears transient state.
        vm.lookDraft.value = LookDraft("/tmp/draft.jpg")
        vm.lookDiaryDraft = SkinDiaryDraft(today.toString(), 4, "unsaved diary text")
        vm.lookError.value = "old error"
        vm.lookBusy.value = "analyze"
        vm.reloadFromTokens()
        assertEquals("oval", vm.lookProfile.value.faceShape)
        assertEquals("besser", vm.lookDiary.value.single().note)
        assertEquals(setOf("gr_teeth"), lookHabitsDoneOn(vm.lookHabits.value, today))
        assertEquals(setOf("buzz_cut"), vm.lookFavorites.value)
        assertEquals(LookDraft(), vm.lookDraft.value)
        assertNull(vm.lookDiaryDraft)
        assertNull(vm.lookError.value)
        assertNull(vm.lookBusy.value)

        val vm2 = newVm()
        assertEquals("oval", vm2.lookProfile.value.faceShape)
        assertEquals(setOf("buzz_cut"), vm2.lookFavorites.value)
        assertEquals("besser", vm2.lookDiary.value.single().note)
        assertEquals(setOf("gr_teeth"), lookHabitsDoneOn(vm2.lookHabits.value, today))

        vm.deleteSkinDiary(todayKey)
        assertTrue(vm.lookDiary.value.isEmpty())
        assertTrue(SkinDiaryStore.load(tokens).isEmpty())
        vm.toggleLookFavorite("buzz_cut")
        assertTrue(vm.lookFavorites.value.isEmpty())
        job.cancel()
    }

    @Test
    fun wipeAllDataClearsLookStateAndAppearancePhotos() {
        val vm = newVm()
        vm.saveLookProfile(LookProfile(faceShape = "oval", skinType = "dry"))
        vm.toggleLookHabit("am_spf", today)
        vm.saveSkinDiary(3, "ok", today)
        vm.toggleLookFavorite("buzz_cut")
        vm.addLookCustomStep("am", "Vitamin C", "Nach dem Waschen")
        vm.saveLookProfile(vm.lookProfile.value)
        LookAdviceStore.save(tokens, LookAdvice("hair", "Plan", listOf("A"), emptyList(), 1))
        vm.lookAdvice.value = LookAdviceStore.load(tokens)
        val photo = lookFile("face_wipe.jpg", "X")
        vm.lookDraft.value = LookDraft(photo.absolutePath)
        LookDraftStore.save(tokens, vm.lookDraft.value)
        vm.completeLookIntro()
        vm.lookAiChat.value = listOf(com.example.healthcoach.data.LookAiMessage("user", "Hallo"))

        vm.wipeAllData()
        waitFor {
            vm.lookProfile.value == LookProfile() && vm.lookHabits.value.isEmpty() &&
                vm.lookCustomSteps.value.isEmpty() && !LookPhotos.dir(ctx).exists()
        }
        assertFalse(vm.lookIntroDone.value)
        assertTrue(vm.lookAiChat.value.isEmpty())
        assertEquals(0L, tokens.long("look_intro_done"))
        assertTrue(vm.lookAnalyses.value.isEmpty())
        assertTrue(vm.lookDiary.value.isEmpty())
        assertTrue(vm.lookFavorites.value.isEmpty())
        assertTrue(vm.lookAdvice.value.isEmpty())
        assertEquals(LookDraft(), vm.lookDraft.value)
        assertEquals(LookDraft(), LookDraftStore.load(tokens))
        assertTrue(LookCustomStepStore.load(tokens).isEmpty())
        assertNull(vm.lookError.value)
        assertNull(vm.lookBusy.value)
        assertFalse(photo.exists())
        assertTrue(LookProfileStore.load(tokens) == LookProfile())
        assertTrue(LookAdviceStore.load(tokens).isEmpty())
    }

    // ---- draft photos ----------------------------------------------------

    @Test
    fun draftPhotoSavesSideRemovesAndUpdatesCleanup() {
        val bmp = Bitmap.createBitmap(40, 52, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(120, 150, 180))
        val source = File(ctx.cacheDir, "look_source.jpg")
        FileOutputStream(source).use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 90, out) }
        val vm = newVm()

        vm.setLookDraftPhoto(Uri.fromFile(source), side = false)
        waitFor { vm.lookDraft.value.frontPath.isNotBlank() && vm.lookBusy.value == null }
        val front = vm.lookDraft.value.frontPath
        assertTrue(front.startsWith(LookPhotos.dir(ctx).absolutePath))
        assertTrue(File(front).exists() && File(front).length() > 0)
        assertTrue(vm.lookDraft.value.sidePath.isEmpty())

        vm.setLookDraftPhoto(Uri.fromFile(source), side = true)
        waitFor { vm.lookDraft.value.sidePath.isNotBlank() && vm.lookBusy.value == null }
        val side = vm.lookDraft.value.sidePath
        assertTrue(side.startsWith(LookPhotos.dir(ctx).absolutePath))
        assertNotEquals(front, side)
        assertTrue(File(front).exists() && File(side).exists())

        vm.clearLookDraft(side = true)
        waitFor { vm.lookDraft.value.sidePath.isEmpty() && !File(side).exists() }
        assertEquals(front, vm.lookDraft.value.frontPath)
        assertTrue(File(front).exists())

        // Replacing the front photo removes the previous unreferenced draft file.
        vm.setLookDraftPhoto(Uri.fromFile(source), side = false)
        waitFor { vm.lookDraft.value.frontPath.isNotBlank() && vm.lookDraft.value.frontPath != front && vm.lookBusy.value == null }
        val newFront = vm.lookDraft.value.frontPath
        waitFor { !File(front).exists() }
        assertTrue(File(newFront).exists())

        vm.clearLookDraft()
        waitFor { vm.lookDraft.value.frontPath.isEmpty() && !File(newFront).exists() }
        source.delete()
    }

    @Test
    fun draftPhotoWithUnreadableUriKeepsDraftAndShowsMessage() {
        val vm = newVm()
        val (msgs, job) = collectMessages(vm)
        vm.setLookDraftPhoto(Uri.parse("content://com.example.healthcoach.test/missing"), side = false)
        waitFor { vm.lookBusy.value == null && msgs.any { it == ctx.getString(R.string.data_could_not_read_photo) } }
        assertEquals(LookDraft(), vm.lookDraft.value)
        assertNull(vm.lookError.value)
        job.cancel()
    }

    @Test
    fun draftPhotosSurviveRestartAndAreRemovedAfterReload() {
        val bmp = Bitmap.createBitmap(40, 52, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(90, 120, 150))
        val source = File(ctx.cacheDir, "look_draft_source.jpg")
        FileOutputStream(source).use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 90, out) }
        val vm = newVm()

        vm.setLookDraftPhoto(Uri.fromFile(source), side = false)
        waitFor { vm.lookDraft.value.frontPath.isNotBlank() && vm.lookBusy.value == null }
        val front = vm.lookDraft.value.frontPath
        assertEquals(vm.lookDraft.value, LookDraftStore.load(tokens))
        assertTrue(File(front).exists())

        // A fresh ViewModel (simulated process restart) restores the draft and keeps its photo.
        val vm2 = newVm()
        assertEquals(front, vm2.lookDraft.value.frontPath)
        Thread.sleep(250)
        assertTrue("init cleanup must keep draft photos", File(front).exists())

        // Restore/wipe reload clears the draft and its stored token; the next start removes the orphan photo.
        vm2.reloadFromTokens()
        waitFor { vm2.lookDraft.value == LookDraft() }
        assertEquals(LookDraft(), LookDraftStore.load(tokens))
        val vm3 = newVm()
        assertEquals(LookDraft(), vm3.lookDraft.value)
        waitFor(10_000) { !File(front).exists() }
        source.delete()
    }

    @Test
    fun setLookDraftPhotoDoesNotStartWhileBusy() {
        val vm = newVm()
        val source = File(ctx.cacheDir, "look_busy_source.jpg")
        source.writeBytes(byteArrayOf(1, 2, 3))
        vm.lookBusy.value = "photo"
        vm.setLookDraftPhoto(Uri.fromFile(source), side = false)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(LookDraft(), vm.lookDraft.value)
        assertEquals(LookDraft(), LookDraftStore.load(tokens))
        assertEquals("photo", vm.lookBusy.value)
        vm.lookBusy.value = null
        source.delete()
    }

    @Test
    fun customStepsPersistReloadAndReportChanges() {
        val vm = newVm()
        val (msgs, job) = collectMessages(vm)
        vm.addLookCustomStep("pm", "  Retinol  ", "  Erbsengroß  ")
        val step = vm.lookCustomSteps.value.single()
        assertEquals("pm", step.period)
        assertEquals("Retinol", step.title)
        assertEquals("Erbsengroß", step.note)
        assertEquals(vm.lookCustomSteps.value, LookCustomStepStore.load(tokens))
        waitFor { msgs.any { it == ctx.getString(R.string.look_skin_custom_saved) } }

        // Blank titles and a full list do not add entries.
        val before = vm.lookCustomSteps.value
        msgs.clear()
        vm.addLookCustomStep("am", "   ", "")
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(before, vm.lookCustomSteps.value)
        assertTrue(msgs.none { it == ctx.getString(R.string.look_skin_custom_saved) })
        for (i in 0 until LookCustomStepStore.MAX) vm.addLookCustomStep("am", "Step $i", "")
        assertEquals(LookCustomStepStore.MAX, vm.lookCustomSteps.value.size)
        val full = vm.lookCustomSteps.value
        dispatcher.scheduler.advanceUntilIdle()
        msgs.clear()
        vm.addLookCustomStep("am", "Overflow", "")
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(full, vm.lookCustomSteps.value)
        assertTrue(msgs.none { it == ctx.getString(R.string.look_skin_custom_saved) })

        // Remove one step and persist through reload and a fresh ViewModel.
        dispatcher.scheduler.advanceUntilIdle()
        msgs.clear()
        vm.removeLookCustomStep(step.id)
        assertEquals(full.size - 1, vm.lookCustomSteps.value.size)
        assertTrue(vm.lookCustomSteps.value.none { it.id == step.id })
        assertEquals(vm.lookCustomSteps.value, LookCustomStepStore.load(tokens))
        waitFor { msgs.any { it == ctx.getString(R.string.look_skin_custom_deleted) } }

        vm.reloadFromTokens()
        assertEquals(full.size - 1, vm.lookCustomSteps.value.size)
        assertEquals(full.size - 1, newVm().lookCustomSteps.value.size)
        job.cancel()
    }

    // ---- intro & Look assistant ------------------------------------------

    @Test
    fun lookIntroIsShownOncePersistsAndClearsWithReloadAndWipe() {
        val vm = newVm()
        assertFalse(vm.lookIntroDone.value)
        vm.completeLookIntro()
        assertTrue(vm.lookIntroDone.value)
        assertEquals(1L, tokens.long("look_intro_done"))
        assertTrue(newVm().lookIntroDone.value)

        vm.lookAiChat.value = listOf(com.example.healthcoach.data.LookAiMessage("user", "Hallo"))
        vm.reloadFromTokens()
        assertTrue(vm.lookIntroDone.value)
        assertTrue(vm.lookAiChat.value.isEmpty())

        vm.wipeAllData()
        waitFor { !vm.lookIntroDone.value && vm.lookAiChat.value.isEmpty() }
        assertEquals(0L, tokens.long("look_intro_done"))
        assertFalse(newVm().lookIntroDone.value)
    }

    @Test
    fun lookAssistantAppliesValidatedChangesAndSkipsInvalidActions() {
        val vm = newVm()
        // Subscribe to the DB-backed flows so the StateFlows update after the assistant writes measurements/weight.
        val measureJob = CoroutineScope(SupervisorJob() + dispatcher).launch { vm.measurements.collect {} }
        val bodyJob = CoroutineScope(SupervisorJob() + dispatcher).launch { vm.body.collect {} }
        dispatcher.scheduler.advanceUntilIdle()
        val assistantJson = """
            {"answer":"Alles gespeichert.","actions":[
              {"type":"profile","set":{"faceShape":"oval","skinType":"dry","hairTexture":"wavy","beard":"none","notes":"mag Blau"},"addConcerns":["redness","pores"],"glasses":true},
              {"type":"skin_diary","date":"$todayKey","condition":4,"note":"wenig Rötung"},
              {"type":"habit","id":"am_spf","date":"$todayKey","done":true},
              {"type":"custom_step","period":"pm","title":"Retinol","note":"2x pro Woche"},
              {"type":"measurement","date":"$todayKey","waist":84.5,"hip":0,"chest":101},
              {"type":"weight","kg":78.5,"fatPct":20},
              {"type":"habit","id":"not_real","date":"$todayKey","done":true}
            ]}
        """.trimIndent()
        responder = { _, body -> if (body.contains("User request:")) assistantJson else ANALYSIS_OK }
        val ask = "Profil ändern, Haut 4, Taille 84.5, Gewicht 78.5, Routine"

        vm.sendLookAiMessage(ask)
        waitFor { vm.lookAiChat.value.size == 2 && vm.lookBusy.value == null }
        waitFor { vm.measurements.value.isNotEmpty() && vm.body.value.any { it.weightKg == 78.5 } }

        assertTrue(lastBody.contains("Current look data"))
        assertTrue(lastBody.contains(ask))
        val (user, assistant) = vm.lookAiChat.value
        assertEquals("user", user.role)
        assertEquals(ask, user.text)
        assertEquals("assistant", assistant.role)
        assertFalse(assistant.error)
        assertEquals(6, assistant.changes.size)
        assertTrue(assistant.text.startsWith("Alles gespeichert."))
        assertTrue(assistant.text.contains(ctx.getString(R.string.look_ai_skipped, 1)))

        val profile = vm.lookProfile.value
        assertEquals("oval", profile.faceShape)
        assertEquals("dry", profile.skinType)
        assertEquals("wavy", profile.hairTexture)
        assertEquals("none", profile.beard)
        assertTrue(profile.glasses)
        assertEquals(listOf("redness", "pores"), profile.concerns)
        assertEquals("mag Blau", profile.notes)
        assertEquals(profile, LookProfileStore.load(tokens))
        val diary = vm.lookDiary.value.single()
        assertEquals(todayKey, diary.date)
        assertEquals(4, diary.condition)
        assertEquals("wenig Rötung", diary.note)
        assertEquals("Retinol", vm.lookCustomSteps.value.single().title)
        assertEquals("pm", vm.lookCustomSteps.value.single().period)
        assertEquals(setOf("am_spf"), lookHabitsDoneOn(vm.lookHabits.value, today))
        val m = vm.measurements.value.single()
        assertEquals(84.5, m.waistCm, 0.0)
        assertEquals(101.0, m.chestCm, 0.0)
        assertEquals(0.0, m.hipCm, 0.0)
        val w = vm.body.value.first { it.weightKg != null }
        assertEquals(78.5, w.weightKg!!, 0.0)
        assertEquals(20.0, w.fatPct!!, 0.0)

        // A pure question returns text without changes or mutations.
        responder = { _, _ -> """{"answer":"Textured Crop passt gut.","actions":[]}""" }
        vm.sendLookAiMessage("Welche Frisur passt?")
        waitFor { vm.lookAiChat.value.size == 4 && vm.lookBusy.value == null }
        val answer2 = vm.lookAiChat.value.last()
        assertEquals("assistant", answer2.role)
        assertEquals("Textured Crop passt gut.", answer2.text)
        assertTrue(answer2.changes.isEmpty())
        assertEquals(profile, vm.lookProfile.value)

        // While busy, new messages are ignored without a new AI call.
        val callsBefore = aiCalls
        vm.lookBusy.value = "assistant"
        vm.sendLookAiMessage("Noch etwas?")
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(callsBefore, aiCalls)
        assertEquals(4, vm.lookAiChat.value.size)
        vm.lookBusy.value = null
        measureJob.cancel()
        bodyJob.cancel()
    }

    @Test
    fun lookAssistantNewActionsPersistChatAndRestartLoadsIt() {
        val vm = newVm()
        vm.addLookCustomStep("pm", "Retinol", "2x pro Woche")
        vm.saveSkinDiary(4, "wenig Rötung", today)
        assertTrue(vm.lookDiary.value.isNotEmpty())
        val assistantJson = """
            {"answer":"Erledigt.","followups":["Und morgen?"],"actions":[
              {"type":"habits","ids":["am_spf","pm_cleanse","not_real"],"date":"$todayKey","done":true},
              {"type":"favorite_hair","styleId":"textured_crop","favorite":true},
              {"type":"delete_skin_diary","date":"$todayKey"},
              {"type":"delete_custom_step","title":"Retinol"}
            ]}
        """.trimIndent()
        responder = { _, body -> if (body.contains("User request:")) assistantJson else ANALYSIS_OK }
        vm.sendLookAiMessage("Habits ticken, Favorit setzen, Eintrag und Routine löschen")
        waitFor { vm.lookAiChat.value.size == 2 && vm.lookBusy.value == null }

        val assistant = vm.lookAiChat.value.last()
        assertFalse(assistant.error)
        assertEquals(listOf("Und morgen?"), assistant.followups)
        assertEquals(4, assistant.changes.size)
        assertTrue(assistant.text.startsWith("Erledigt."))
        assertEquals(setOf("am_spf", "pm_cleanse"), lookHabitsDoneOn(vm.lookHabits.value, today))
        assertTrue("textured_crop" in vm.lookFavorites.value)
        assertTrue(vm.lookDiary.value.isEmpty())
        assertTrue(vm.lookCustomSteps.value.isEmpty())
        assertTrue(vm.lookCustomSteps.value.isEmpty())

        // The chat is stored locally and survives a restart; clearing removes the stored copy too.
        val stored = LookAiChatStore.load(tokens)
        assertEquals(2, stored.size)
        assertEquals(listOf("Und morgen?"), stored.last().followups)
        val vm2 = newVm()
        assertEquals(2, vm2.lookAiChat.value.size)
        assertEquals("Erledigt.", vm2.lookAiChat.value.last().text)
        vm2.clearLookAiChat()
        assertTrue(vm2.lookAiChat.value.isEmpty())
        assertTrue(LookAiChatStore.load(tokens).isEmpty())
    }

    @Test
    fun lookAssistantErrorCanBeRetriedWithoutDuplicateUserMessage() {
        val vm = newVm()
        responder = { _, _ -> "kein json" }
        vm.sendLookAiMessage("Hallo")
        waitFor { vm.lookAiChat.value.size == 2 && vm.lookBusy.value == null }
        assertTrue(vm.lookAiChat.value.last().error)
        assertEquals(1, aiCalls)
        responder = { _, _ -> """{"answer":"Hallo! Wie kann ich helfen?","actions":[]}""" }
        vm.retryLookAiMessage()
        waitFor {
            vm.lookBusy.value == null && vm.lookAiChat.value.size == 2 && !vm.lookAiChat.value.last().error
        }
        assertEquals(2, aiCalls)
        assertEquals("user", vm.lookAiChat.value.first().role)
        assertEquals("Hallo", vm.lookAiChat.value.first().text)
        assertEquals("Hallo! Wie kann ich helfen?", vm.lookAiChat.value.last().text)
        assertEquals(2, LookAiChatStore.load(tokens).size)
    }

    @Test
    fun lookAssistantFailureShowsErrorBubbleAndKeepsErrorOutOfHistory() {
        val vm = newVm()
        responder = { _, _ -> "Das ist keine JSON-Antwort." }
        vm.sendLookAiMessage("Hallo")
        waitFor { vm.lookAiChat.value.size == 2 && vm.lookBusy.value == null }
        val err = vm.lookAiChat.value.last()
        assertTrue(err.error)
        assertEquals(ctx.getString(R.string.look_error_no_answer), err.text)
        assertEquals("user", vm.lookAiChat.value.first().role)

        // A later valid answer works; the error bubble is not sent back to the model as history.
        responder = { _, _ -> """{"answer":"Hallo! Wie kann ich helfen?","actions":[]}""" }
        vm.sendLookAiMessage("Frage")
        waitFor { vm.lookAiChat.value.size == 4 && vm.lookBusy.value == null }
        assertTrue(lastBody.contains("Frage"))
        assertFalse(lastBody.contains("Das ist keine JSON-Antwort."))
        assertFalse(lastBody.contains("Hallo! Wie kann ich helfen?"))
        assertFalse(vm.lookAiChat.value.last().error)
        assertEquals("Hallo! Wie kann ich helfen?", vm.lookAiChat.value.last().text)
    }

    // ---- honest mog & hair try-on ----------------------------------------

    @Test
    fun analyzeStoresMogAndKeepsItAcrossRestart() {
        val vm = newVm()
        val front = lookFile("front_mog.jpg", "FRONT")
        vm.lookDraft.value = LookDraft(front.absolutePath)
        responder = { _, _ ->
            """{"photo_ok": true, "face_shape": "round", "skin_type": "dry", "undertone": "warm",
                "mog": {"score": 4.1, "text": "Klare Schwächen bei Hautbild und Bart."},
                "scores": {"skin": 52, "symmetry": 48, "proportions": 45, "jawline": 40, "eyes": 56, "smile": 50, "grooming": 44, "hair": 46},
                "summary": "Direkt und ehrlich.", "strengths": [], "tips": []}"""
        }
        vm.analyzeLook()
        waitFor { vm.lookAnalyses.value.isNotEmpty() && vm.lookBusy.value == null }
        val a = vm.lookAnalyses.value.single()
        assertEquals(4.1, a.mogScore!!, 0.0001)
        assertEquals("Klare Schwächen bei Hautbild und Bart.", a.mogText)
        assertTrue(a.strengths.isEmpty())
        assertEquals(4.1, newVm().lookAnalyses.value.single().mogScore!!, 0.0001)
    }

    @Test
    fun lookTryOnSavesReloadsAndRemovesTheLocalPhoto() {
        val vm = newVm()
        val front = lookFile("front_tryon.jpg", "FRONT")
        vm.lookAnalyses.value = LookAnalysisStore.add(tokens, analysis("a_tryon", 10, front.absolutePath)).list
        val imgBytes = pngBytes()
        val imgB64 = java.util.Base64.getEncoder().encodeToString(imgBytes)
        var requestBody = ""
        Coach.httpCall = { req ->
            aiCalls++
            val buffer = Buffer()
            req.body!!.writeTo(buffer)
            requestBody = buffer.readUtf8()
            Json.parseToJsonElement(
                """{"choices":[{"message":{"content":"","images":[{"type":"image_url","image_url":{"url":"data:image/png;base64,$imgB64"}}]}}]}"""
            )
        }
        vm.startLookTryOn("buzz_cut")
        waitFor { vm.lookTryOns.value.isNotEmpty() && vm.lookBusy.value == null }
        val t = vm.lookTryOns.value.single()
        assertEquals("buzz_cut", t.styleId)
        assertTrue(File(t.path).exists())
        // Generated images are stored as a compact JPEG (longer edge max. 1280 px).
        assertTrue(t.path.endsWith(".jpg"))
        assertTrue(t.path.startsWith(LookPhotos.dir(ctx).absolutePath))
        assertTrue(requestBody.contains("\"modalities\""))
        assertTrue(requestBody.contains("Buzz Cut"))
        assertEquals("RlJPTlQ=", requestBody.substringAfter("data:image/jpeg;base64,").substringBefore("\""))
        assertEquals(listOf(t), LookTryOnStore.load(tokens))
        assertNull(vm.lookError.value)

        vm.reloadFromTokens()
        assertEquals(listOf(t), vm.lookTryOns.value)
        assertEquals(listOf(t), newVm().lookTryOns.value)

        vm.removeLookTryOn(t.id)
        waitFor { vm.lookTryOns.value.isEmpty() && vm.lookBusy.value == null }
        waitFor { !File(t.path).exists() }
        assertTrue(LookTryOnStore.load(tokens).isEmpty())
    }

    @Test
    fun lookTryOnNeedsPhotoAndReportsNoImageOrModelErrors() {
        val vm = newVm()
        vm.startLookTryOn("buzz_cut")
        waitFor { vm.lookError.value != null && vm.lookBusy.value == null }
        assertEquals(ctx.getString(R.string.look_tryon_need_photo), vm.lookError.value)
        assertEquals(0, aiCalls)

        val front = lookFile("front_tryon_err.jpg", "FRONT")
        vm.lookDraft.value = LookDraft(front.absolutePath)
        responder = { _, _ -> """{"choices":[{"message":{"content":"kein Bild"}}]}""" }
        vm.startLookTryOn("buzz_cut")
        waitFor { vm.lookBusy.value == null && vm.lookError.value != null }
        assertEquals(ctx.getString(R.string.look_tryon_error_no_image), vm.lookError.value)
        assertTrue(vm.lookTryOns.value.isEmpty())

        Coach.httpCall = { _ -> throw com.example.healthcoach.data.HttpError(400, "bad model") }
        vm.clearLookError()
        vm.startLookTryOn("buzz_cut")
        waitFor { vm.lookBusy.value == null && vm.lookError.value != null }
        assertEquals(ctx.getString(R.string.look_tryon_error_model), vm.lookError.value)
        assertTrue(vm.lookTryOns.value.isEmpty())
    }

    @Test
    fun lookDraftSurvivesTryOnAndAnalysisCleanup() {
        val vm = newVm()
        val draftFront = lookFile("face_draft_keep.jpg", "DRAFT")
        val draftSide = lookFile("face_draft_keep_side.jpg", "SIDE")
        LookDraftStore.save(tokens, LookDraft(draftFront.absolutePath, draftSide.absolutePath))
        vm.lookDraft.value = LookDraft(draftFront.absolutePath, draftSide.absolutePath)
        val tryImg = lookFile("tryon_regress.jpg", "TRY")
        LookTryOnStore.add(tokens, LookTryOn("t_regress", "buzz_cut", 1, tryImg.absolutePath))
        vm.lookTryOns.value = LookTryOnStore.load(tokens)
        vm.removeLookTryOn("t_regress")
        waitFor { vm.lookTryOns.value.isEmpty() && !tryImg.exists() }
        assertTrue(draftFront.exists()); assertTrue(draftSide.exists())
        assertEquals(draftFront.absolutePath, vm.lookDraft.value.frontPath)
        assertEquals(draftFront.absolutePath, LookDraftStore.load(tokens).frontPath)

        val oldImg = lookFile("analysis_old_regress.jpg", "OLD")
        vm.lookAnalyses.value = LookAnalysisStore.add(tokens, analysis("a_old", 5, oldImg.absolutePath)).list
        vm.removeLookAnalysis("a_old")
        waitFor { vm.lookAnalyses.value.isEmpty() && !oldImg.exists() }
        assertTrue(draftFront.exists()); assertTrue(draftSide.exists())
        assertEquals(draftFront.absolutePath, LookDraftStore.load(tokens).frontPath)

        val forecastImg = lookFile("forecast_regress.jpg", "FORECAST")
        LookForecastStore.add(tokens, LookForecast("f_regress", "face", 3, "routine", 2, forecastImg.absolutePath))
        vm.lookForecasts.value = LookForecastStore.load(tokens)
        vm.removeLookForecast("f_regress")
        waitFor { vm.lookForecasts.value.isEmpty() && !forecastImg.exists() }
        assertTrue(draftFront.exists()); assertTrue(draftSide.exists())
        assertEquals(draftFront.absolutePath, LookDraftStore.load(tokens).frontPath)
    }

    @Test
    fun lookForecastPlansThenRendersAndKeepsTheResultLocally() {
        val vm = newVm()
        val front = lookFile("front_forecast.jpg", "FRONT")
        LookDraftStore.save(tokens, LookDraft(front.absolutePath))
        vm.lookDraft.value = LookDraft(front.absolutePath)
        val imgBytes = pngBytes()
        val imgB64 = java.util.Base64.getEncoder().encodeToString(imgBytes)
        val bodies = ArrayList<String>()
        Coach.httpCall = { req ->
            aiCalls++
            val buffer = Buffer()
            req.body!!.writeTo(buffer)
            val body = buffer.readUtf8()
            bodies += body
            if (bodies.size == 1) {
                reply("""{"summary":"In 6 Monaten ist ruhigere Haut realistisch, Narben bleiben.","visual_brief":"Clearer skin, less redness on the cheeks."}""")
            } else {
                Json.parseToJsonElement("""{"choices":[{"message":{"content":"","images":[{"type":"image_url","image_url":{"url":"data:image/png;base64,$imgB64"}}]}}]}""")
            }
        }
        vm.startLookForecast("face", 6, "routine", "Vitamin C und LSF 50")
        waitFor { vm.lookForecasts.value.isNotEmpty() && vm.lookBusy.value == null }
        val f = vm.lookForecasts.value.single()
        assertEquals("face", f.kind); assertEquals(6, f.months); assertEquals("routine", f.goal)
        assertEquals("In 6 Monaten ist ruhigere Haut realistisch, Narben bleiben.", f.summary)
        assertEquals("Vitamin C und LSF 50", f.note)
        assertTrue(File(f.path).exists()); assertTrue(f.path.endsWith(".jpg"))
        assertTrue(f.path.startsWith(LookPhotos.dir(ctx).absolutePath))
        // A small copy of the source photo is saved for the before/after view.
        assertTrue(f.sourcePath.isNotBlank() && f.sourcePath != f.path)
        assertTrue(File(f.sourcePath).exists())
        assertTrue(f.sourcePath.startsWith(LookPhotos.dir(ctx).absolutePath))
        assertTrue(f.sourcePath.endsWith(".jpg"))
        assertEquals(2, aiCalls)
        assertTrue(bodies[0].contains("Plan my realistic face forecast"))
        assertTrue(bodies[0].contains("Vitamin C und LSF 50"))
        assertTrue(bodies[1].contains("\"modalities\""))
        assertTrue(bodies[1].contains("Clearer skin, less redness on the cheeks."))
        assertTrue(bodies[1].contains("photorealistic preview"))
        assertTrue(bodies[1].contains("data:image/jpeg;base64,RlJPTlQ="))
        assertEquals(listOf(f), LookForecastStore.load(tokens))
        assertNull(vm.lookError.value)
        assertTrue(front.exists())

        assertEquals(listOf(f), newVm().lookForecasts.value)
        vm.reloadFromTokens()
        assertEquals(listOf(f), vm.lookForecasts.value)

        vm.removeLookForecast(f.id)
        waitFor { vm.lookForecasts.value.isEmpty() }
        // The image and the small before-photo copy are deleted one after the other on IO; wait for both.
        waitFor { !File(f.path).exists() && !File(f.sourcePath).exists() }
        assertFalse(File(f.sourcePath).exists())
        assertTrue(LookForecastStore.load(tokens).isEmpty())
    }

    @Test
    fun lookForecastBodyUsesNewestProgressPhotoAndReportsErrors() {
        val vm = newVm()
        vm.startLookForecast("body", 3, "muscle", "")
        waitFor { vm.lookError.value != null && vm.lookBusy.value == null }
        assertEquals(ctx.getString(R.string.look_forecast_need_photo_body), vm.lookError.value)
        assertEquals(0, aiCalls)

        // Invalid kind or time frame never call the AI (an unknown goal falls back to the kind default).
        vm.clearLookError()
        vm.startLookForecast("legs", 3, "muscle", "")
        vm.startLookForecast("body", 0, "muscle", "")
        waitFor { vm.lookBusy.value == null }
        assertEquals(0, aiCalls)
        assertTrue(vm.lookForecasts.value.isEmpty())

        val bodyImg = lookFile("body_progress.jpg", "BODY")
        runBlocking(Dispatchers.IO) {
            AppDb.get(ctx).dao().addProgressPhoto(ProgressPhoto(date = todayKey, ts = 1, path = bodyImg.absolutePath))
        }
        vm.lookPhysique.value = LookPhysiqueStore.add(
            tokens,
            PhysiqueAnalysis(
                id = "p_forecast", createdTs = 50, date = todayKey, photoPath = bodyImg.absolutePath,
                scores = PhysiqueScores(50, 40, 55, 45, 48, 42, 50, 60), rating = 4.6, ratingText = "Wenig Definition.",
                summary = "Solider Rahmen.", visualDescription = "Körperbeschreibung mit runden Schultern."
            )
        ).list
        val imgB64 = java.util.Base64.getEncoder().encodeToString(pngBytes())
        var planRequest = ""
        var imageRequest = ""
        Coach.httpCall = { req ->
            aiCalls++
            val buffer = Buffer()
            req.body!!.writeTo(buffer)
            val raw = buffer.readUtf8()
            if (raw.contains("\"modalities\"")) {
                imageRequest = raw
                Json.parseToJsonElement("""{"choices":[{"message":{"content":"","images":[{"type":"image_url","image_url":{"url":"data:image/png;base64,$imgB64"}}]}}]}""")
            } else {
                planRequest = raw
                reply("""{"summary":"In 3 Monaten sind etwas mehr Schulter- und Armmuskeln realistisch.","visual_brief":"Slightly broader shoulders and arms, a little less waist fat."}""")
            }
        }
        vm.startLookForecast("body", 3, "fat", "3x Krafttraining, 300 kcal Defizit")
        waitFor { vm.lookForecasts.value.isNotEmpty() && vm.lookBusy.value == null }
        val f = vm.lookForecasts.value.single()
        assertEquals("body", f.kind); assertEquals(3, f.months); assertEquals("fat", f.goal)
        assertTrue(File(f.path).exists())
        assertTrue(planRequest.contains("lose fat"))
        assertTrue(planRequest.contains("3x Krafttraining, 300 kcal Defizit"))
        assertTrue(planRequest.contains("latest_weight_kg") || planRequest.contains("workouts_last_28_days"))
        // The honest physique check (incl. its detailed description) is part of the body forecast plan.
        assertTrue(planRequest.contains("Latest physique check"))
        assertTrue(planRequest.contains("Solider Rahmen."))
        assertTrue(planRequest.contains("Körperbeschreibung mit runden Schultern."))
        assertTrue(imageRequest.contains("data:image/jpeg;base64,Qk9EWQ=="))
        assertTrue(imageRequest.contains("Slightly broader shoulders and arms, a little less waist fat."))

        // Plan error and image model error become clear messages and save nothing extra.
        val faceErr = lookFile("face_err_forecast.jpg", "FACE")
        vm.lookDraft.value = LookDraft(faceErr.absolutePath)
        Coach.httpCall = { _ -> reply("kein json") }
        vm.clearLookError()
        vm.startLookForecast("face", 3, "routine", "")
        waitFor { vm.lookBusy.value == null && vm.lookError.value != null }
        assertEquals(ctx.getString(R.string.look_forecast_error_plan), vm.lookError.value)
        Coach.httpCall = { _ -> throw com.example.healthcoach.data.HttpError(400, "bad model") }
        vm.clearLookError()
        vm.startLookForecast("face", 3, "routine", "")
        waitFor { vm.lookBusy.value == null && vm.lookError.value != null }
        assertEquals(ctx.getString(R.string.look_forecast_error_model), vm.lookError.value)
        assertEquals(1, vm.lookForecasts.value.size)
    }

    // ---- photo safety around running AI jobs ----------------------------

    @Test
    fun clearLookDraftIsBlockedWhileALookJobRuns() {
        val vm = newVm()
        val front = lookFile("face_draft_busy.jpg", "DRAFT")
        LookDraftStore.save(tokens, LookDraft(front.absolutePath))
        vm.lookDraft.value = LookDraft(front.absolutePath)
        // Every running Look job (photo, analysis, try-on, preview, assistant) may still read the draft photo.
        for (job in listOf("photo", "analyze", "tryon", "forecast", "assistant")) {
            vm.lookBusy.value = job
            vm.clearLookDraft()
            dispatcher.scheduler.advanceUntilIdle()
            assertEquals(front.absolutePath, vm.lookDraft.value.frontPath)
            assertTrue(front.exists())
            assertEquals(front.absolutePath, LookDraftStore.load(tokens).frontPath)
        }
        vm.lookBusy.value = null
        vm.clearLookDraft()
        waitFor { vm.lookDraft.value.frontPath.isEmpty() && !front.exists() }
        assertEquals("", LookDraftStore.load(tokens).frontPath)
    }

    @Test
    fun lookTryOnFallsBackToDraftWhenStoredAnalysisPhotoIsMissing() {
        val vm = newVm()
        val missing = File(LookPhotos.dir(ctx), "gone_face.jpg").absolutePath
        vm.lookAnalyses.value = LookAnalysisStore.add(tokens, analysis("a_missing", 10, missing)).list
        val draft = lookFile("face_draft_fallback.jpg", "DRAFT")
        vm.lookDraft.value = LookDraft(draft.absolutePath)
        val imgB64 = java.util.Base64.getEncoder().encodeToString(pngBytes())
        var requestBody = ""
        Coach.httpCall = { req ->
            aiCalls++
            val buffer = Buffer()
            req.body!!.writeTo(buffer)
            requestBody = buffer.readUtf8()
            Json.parseToJsonElement(
                """{"choices":[{"message":{"content":"","images":[{"type":"image_url","image_url":{"url":"data:image/png;base64,$imgB64"}}]}}]}"""
            )
        }
        vm.startLookTryOn("buzz_cut")
        waitFor { vm.lookTryOns.value.isNotEmpty() && vm.lookBusy.value == null }
        val expected = java.util.Base64.getEncoder().encodeToString("DRAFT".toByteArray())
        assertTrue(requestBody.contains("data:image/jpeg;base64,$expected"))
        assertTrue(File(vm.lookTryOns.value.single().path).exists())
    }

    @Test
    fun lookForecastBodySkipsProgressPhotosWhoseFileIsMissing() {
        val vm = newVm()
        val ppDir = File(ctx.filesDir, ProgressPhotos.DIR).apply { mkdirs() }
        val older = File(ppDir, "body_older_ok_forecast.jpg").apply { writeBytes("OLDER".toByteArray()) }
        val newerMissing = File(ppDir, "body_newer_gone_forecast.jpg")
        runBlocking(Dispatchers.IO) {
            val dao = AppDb.get(ctx).dao()
            dao.addProgressPhoto(ProgressPhoto(date = today.minusDays(3).toString(), ts = 1, path = older.absolutePath))
            dao.addProgressPhoto(ProgressPhoto(date = today.toString(), ts = 2, path = newerMissing.absolutePath))
        }
        val imgB64 = java.util.Base64.getEncoder().encodeToString(pngBytes())
        var planRequest = ""
        var imageRequest = ""
        Coach.httpCall = { req ->
            aiCalls++
            val buffer = Buffer()
            req.body!!.writeTo(buffer)
            val raw = buffer.readUtf8()
            if (raw.contains("\"modalities\"")) {
                imageRequest = raw
                Json.parseToJsonElement("""{"choices":[{"message":{"content":"","images":[{"type":"image_url","image_url":{"url":"data:image/png;base64,$imgB64"}}]}}]}""")
            } else {
                planRequest = raw
                reply("""{"summary":"Realistisch.","visual_brief":"Slightly more muscle."}""")
            }
        }
        vm.startLookForecast("body", 3, "muscle", "")
        waitFor { vm.lookForecasts.value.isNotEmpty() && vm.lookBusy.value == null }
        assertTrue(planRequest.isNotEmpty())
        val expected = java.util.Base64.getEncoder().encodeToString("OLDER".toByteArray())
        assertTrue(imageRequest.contains("data:image/jpeg;base64,$expected"))
        val saved = vm.lookForecasts.value.single()
        assertTrue(File(saved.path).exists())
        assertTrue(saved.sourcePath.isNotBlank() && File(saved.sourcePath).exists())
        assertTrue(older.exists())
        runCatching { older.delete() }
    }

    @Test
    fun deleteProgressPhotoDuringLookJobKeepsTheFileForDeferredCleanup() {
        val vm = newVm()
        val ppDir = File(ctx.filesDir, ProgressPhotos.DIR).apply { mkdirs() }
        fun addPhoto(name: String): Pair<ProgressPhoto, File> {
            val f = File(ppDir, name).apply { writeBytes("BODY".toByteArray()) }
            runBlocking(Dispatchers.IO) {
                AppDb.get(ctx).dao().addProgressPhoto(ProgressPhoto(date = todayKey, ts = 1, path = f.absolutePath))
            }
            val row = runBlocking(Dispatchers.IO) {
                AppDb.get(ctx).dao().allProgressPhotos().first { it.path == f.absolutePath }
            }
            return row to f
        }
        // While a Look job runs, deleting the row keeps the file so the AI call can still read it.
        val (photo, file) = addPhoto("pp_busy_keep.jpg")
        vm.lookBusy.value = "forecast"
        vm.deleteProgressPhoto(photo)
        waitFor { runBlocking(Dispatchers.IO) { AppDb.get(ctx).dao().allProgressPhotos().isEmpty() } }
        assertTrue(file.exists())
        // The deferred cleanup after the job removes the orphaned file.
        runBlocking(Dispatchers.IO) { ProgressPhotos.cleanupOrphans(ctx) }
        assertFalse(file.exists())
        // With no Look job running the file is removed right away.
        vm.lookBusy.value = null
        val (photo2, file2) = addPhoto("pp_idle_delete.jpg")
        vm.deleteProgressPhoto(photo2)
        waitFor { !file2.exists() && runBlocking(Dispatchers.IO) { AppDb.get(ctx).dao().allProgressPhotos().isEmpty() } }
    }

    // ---- honest physique check & chat photos ------------------------------

    @Test
    fun analyzeLookPhysiqueStoresHonestResultAndKeepsProgressPhoto() {
        val vm = newVm()
        vm.saveLookProfile(LookProfile(faceShape = "round", skinType = "dry"))
        // No progress photo yet: asks for one without an AI call.
        vm.analyzeLookPhysique()
        waitFor { vm.lookError.value != null && vm.lookBusy.value == null }
        assertEquals(ctx.getString(R.string.look_physique_need_photo), vm.lookError.value)
        assertEquals(0, aiCalls)
        vm.clearLookError()

        val ppDir = File(ctx.filesDir, ProgressPhotos.DIR).apply { mkdirs() }
        val file = File(ppDir, "pp_physique.jpg").apply { writeBytes("BODYIMG".toByteArray()) }
        runBlocking(Dispatchers.IO) {
            AppDb.get(ctx).dao().upsertBody(
                listOf(com.example.healthcoach.data.Body(ts = System.currentTimeMillis(), weightKg = 78.5, fatPct = null, muscleKg = null))
            )
            AppDb.get(ctx).dao().addMeasurement(
                com.example.healthcoach.data.Measurement(date = todayKey, ts = System.currentTimeMillis(), waistCm = 84.0)
            )
            AppDb.get(ctx).dao().addProgressPhoto(ProgressPhoto(date = todayKey, ts = 1, path = file.absolutePath))
        }
        responder = { _, _ -> PHYSIQUE_OK }
        val (msgs, job) = collectMessages(vm)

        vm.analyzeLookPhysique()
        waitFor { vm.lookPhysique.value.isNotEmpty() && vm.lookBusy.value == null }

        assertEquals(1, aiCalls)
        assertTrue(lastBody.contains("image_url"))
        assertTrue(lastBody.contains("data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString("BODYIMG".toByteArray())))
        assertTrue(lastBody.contains("face_shape: round"))
        assertTrue(lastBody.contains("latest_weight_kg: 78.5"))
        assertTrue(lastBody.contains("latest_measurements_cm: waist=84.0"))
        val p = vm.lookPhysique.value.single()
        assertTrue(p.id.startsWith("phys_"))
        assertEquals(todayKey, p.date)
        assertEquals(file.absolutePath, p.photoPath)
        assertEquals(PhysiqueScores(52, 40, 48, 44, 46, 42, 50, 60), p.scores)
        assertEquals(4.6, p.rating!!, 0.0001)
        assertEquals("Solide Basis, aber wenig Definition.", p.ratingText)
        assertEquals("Guter Rahmen, wenig Definition.", p.summary)
        assertEquals(listOf("Haltung"), p.strengths)
        assertEquals(LookTip("training", "Klimmzüge", "Zweimal pro Woche", 1), p.tips.single())
        assertEquals("Frontale Aufnahme in Jacke, runde Schultern.", p.visualDescription)
        assertEquals(listOf(p), LookPhysiqueStore.load(tokens))
        assertEquals(listOf(p), newVm().lookPhysique.value)
        assertNull(vm.lookError.value)
        assertTrue(file.exists())
        assertTrue(runBlocking(Dispatchers.IO) {
            AppDb.get(ctx).dao().allProgressPhotos().any { it.path == file.absolutePath && it.id > 0 }
        })
        waitFor { msgs.any { it == ctx.getString(R.string.look_physique_saved) } }

        // Unusable photo and unusable answer map to clear errors without saving a check.
        responder = { _, _ -> """{"photo_ok": false, "reason": "Nur Gesicht"}""" }
        vm.analyzeLookPhysique()
        waitFor { vm.lookBusy.value == null && vm.lookError.value != null }
        assertEquals(ctx.getString(R.string.look_photo_unusable, "Nur Gesicht"), vm.lookError.value)
        vm.clearLookError()
        responder = { _, _ -> "Keine Werte." }
        vm.analyzeLookPhysique()
        waitFor { vm.lookBusy.value == null && vm.lookError.value != null }
        assertEquals(ctx.getString(R.string.look_physique_error_no_analysis), vm.lookError.value)
        assertEquals(1, vm.lookPhysique.value.size)

        // Deleting a check removes only the entry; the progress photo stays.
        vm.removeLookPhysique(p.id)
        waitFor { vm.lookPhysique.value.isEmpty() }
        assertTrue(LookPhysiqueStore.load(tokens).isEmpty())
        assertTrue(file.exists())
        waitFor { msgs.any { it == ctx.getString(R.string.look_physique_deleted) } }
        job.cancel()
    }

    @Test
    fun lookAssistantSeesChecksInTextAndAttachesPhotosOnlyWhenEnabled() {
        val vm = newVm()
        val face = lookFile("chat_face.jpg", "FACEIMG")
        val side = lookFile("chat_side.jpg", "SIDEIMG")
        vm.lookAnalyses.value = LookAnalysisStore.add(
            tokens,
            analysis("a_chat", 100, face.absolutePath, side.absolutePath).copy(visualDescription = "Gesichtsbeschreibung mit Bart.")
        ).list
        val ppDir = File(ctx.filesDir, ProgressPhotos.DIR).apply { mkdirs() }
        val bodyFile = File(ppDir, "chat_body.jpg").apply { writeBytes("BODYIMG".toByteArray()) }
        runBlocking(Dispatchers.IO) {
            AppDb.get(ctx).dao().addProgressPhoto(ProgressPhoto(date = todayKey, ts = 5, path = bodyFile.absolutePath))
        }
        val physique = PhysiqueAnalysis(
            id = "p_chat", createdTs = 200, date = todayKey, photoPath = bodyFile.absolutePath,
            scores = PhysiqueScores(50, 40, 55, 45, 48, 42, 50, 60), rating = 4.6, ratingText = "Wenig Definition.",
            summary = "Solider Rahmen.", strengths = listOf("Haltung"),
            tips = listOf(LookTip("training", "Klimmzüge", "Zweimal pro Woche", 1)),
            visualDescription = "Körperbeschreibung mit aufrechter Haltung."
        )
        vm.lookPhysique.value = LookPhysiqueStore.add(tokens, physique).list
        responder = { _, _ -> """{"answer":"Fokus auf Zugübungen.","actions":[]}""" }

        // Photos off (default): checks and detailed descriptions reach the model, no image is sent.
        vm.sendLookAiMessage("Was fällt dir auf?")
        waitFor { vm.lookAiChat.value.size == 2 && vm.lookBusy.value == null }
        assertTrue(lastBody.contains("latest_physique_check"))
        assertTrue(lastBody.contains("Gesichtsbeschreibung mit Bart."))
        assertTrue(lastBody.contains("Körperbeschreibung mit aufrechter Haltung."))
        assertTrue(lastBody.contains("physique_rating: 4.6/10"))
        assertFalse(lastBody.contains("image_url"))
        assertFalse(lastBody.contains("data:image/jpeg;base64,"))
        assertEquals("Fokus auf Zugübungen.", vm.lookAiChat.value.last().text)

        // Photos on: face front + side and the newest progress photo are attached.
        vm.clearLookAiChat()
        vm.lookAiSendPhotos.value = true
        vm.sendLookAiMessage("Schau dir die Fotos an")
        waitFor { vm.lookAiChat.value.size == 2 && vm.lookBusy.value == null }
        assertEquals(3, Regex("\"type\"\\s*:\\s*\"image_url\"").findAll(lastBody).count())
        assertTrue(lastBody.contains(java.util.Base64.getEncoder().encodeToString("FACEIMG".toByteArray())))
        assertTrue(lastBody.contains(java.util.Base64.getEncoder().encodeToString("SIDEIMG".toByteArray())))
        assertTrue(lastBody.contains(java.util.Base64.getEncoder().encodeToString("BODYIMG".toByteArray())))
        assertTrue(lastBody.contains("face check front ($todayKey)"))
        assertTrue(lastBody.contains("face check side ($todayKey)"))
        assertTrue(lastBody.contains("progress photo ($todayKey)"))
        assertEquals(2, aiCalls)

        // A missing side photo is skipped, the remaining photos are still attached.
        assertTrue(side.delete())
        vm.clearLookAiChat()
        vm.sendLookAiMessage("Nochmal")
        waitFor { vm.lookAiChat.value.size == 2 && vm.lookBusy.value == null }
        assertEquals(2, Regex("\"type\"\\s*:\\s*\"image_url\"").findAll(lastBody).count())
        assertFalse(lastBody.contains(java.util.Base64.getEncoder().encodeToString("SIDEIMG".toByteArray())))
        assertEquals(3, aiCalls)

        // The photo toggle is in-memory only; reload resets it to off.
        vm.reloadFromTokens()
        assertFalse(vm.lookAiSendPhotos.value)
    }

    @Test
    fun lookAssistantFallsBackWhenModelRejectsPhotos() {
        val vm = newVm()
        val face = lookFile("fallback_chat_face.jpg", "FACEIMG")
        vm.lookAnalyses.value = LookAnalysisStore.add(
            tokens, analysis("a_fb", 100, face.absolutePath).copy(visualDescription = "Gesichtsbeschreibung.")
        ).list
        vm.lookAiSendPhotos.value = true
        val bodies = ArrayList<String>()
        var attempt = 0
        Coach.httpCall = { req ->
            aiCalls++
            val buffer = Buffer()
            req.body!!.writeTo(buffer)
            bodies += buffer.readUtf8()
            attempt++
            // First call with images: the "model" rejects image input; the retry without images succeeds.
            if (attempt == 1) throw com.example.healthcoach.data.HttpError(400, "image input not supported")
            reply("""{"answer":"Textantwort ohne Bilder.","actions":[]}""")
        }
        vm.sendLookAiMessage("Schau dir mein Foto an")
        waitFor { vm.lookAiChat.value.size == 2 && vm.lookBusy.value == null }
        assertEquals(2, aiCalls)
        assertEquals(2, bodies.size)
        assertTrue(bodies[0].contains("\"image_url\""))
        assertFalse(bodies[1].contains("\"image_url\""))
        assertTrue(bodies[1].contains("Gesichtsbeschreibung."))
        val answer = vm.lookAiChat.value.last()
        assertFalse(answer.error)
        assertTrue(answer.text.contains("Textantwort ohne Bilder."))
        assertTrue(answer.text.contains(ctx.getString(R.string.look_assistant_images_unsupported)))
    }

    @Test
    fun styleAdviceUsesPhysiqueCheckAndKeepsHairFaceOnly() {
        val vm = newVm()
        vm.saveLookProfile(LookProfile(faceShape = "round", undertone = "warm"))
        vm.lookAnalyses.value = LookAnalysisStore.add(tokens, analysis("a_style", 100, "/tmp/f.jpg")).list
        val physique = PhysiqueAnalysis(
            id = "p_style", createdTs = 200, date = todayKey, photoPath = "/tmp/b.jpg",
            scores = PhysiqueScores(50, 40, 55, 45, 48, 42, 50, 60), rating = 4.6, ratingText = "Wenig Definition.",
            summary = "Solider Rahmen.", strengths = listOf("Haltung"),
            visualDescription = "Körperbeschreibung mit runden Schultern."
        )
        vm.lookPhysique.value = LookPhysiqueStore.add(tokens, physique).list
        responder = { _, body ->
            if (body.contains("Create my style advice.")) adviceJson("Stilplan", listOf("Slim fit"))
            else adviceJson("Frisurplan", listOf("Crop"))
        }
        vm.requestLookAdvice("style")
        waitFor { vm.lookAdvice.value.containsKey("style") && vm.lookBusy.value == null }
        assertTrue(lastBody.contains("Latest physique check"))
        assertTrue(lastBody.contains("Solider Rahmen."))
        assertTrue(lastBody.contains("Körperbeschreibung mit runden Schultern."))
        assertEquals(
            lookAdviceSourceKey("style", vm.lookProfile.value, vm.lookAnalyses.value.first(), physique),
            vm.lookAdvice.value.getValue("style").sourceKey
        )

        // Hair advice stays face-only even with a physique check present.
        vm.requestLookAdvice("hair")
        waitFor { vm.lookAdvice.value.containsKey("hair") && vm.lookBusy.value == null }
        assertFalse(lastBody.contains("Latest physique check"))
        assertEquals(
            lookAdviceSourceKey("hair", vm.lookProfile.value, vm.lookAnalyses.value.first()),
            vm.lookAdvice.value.getValue("hair").sourceKey
        )
    }

    @Test
    fun clearLookAiChatEmptiesTheConversation() {
        val vm = newVm()
        vm.lookAiChat.value = listOf(
            com.example.healthcoach.data.LookAiMessage("user", "Hallo"),
            com.example.healthcoach.data.LookAiMessage("assistant", "Hi")
        )
        vm.clearLookAiChat()
        assertTrue(vm.lookAiChat.value.isEmpty())
    }

    companion object {
        private val PHYSIQUE_OK = """
            {"photo_ok": true, "rating": {"score": 4.6, "text": "Solide Basis, aber wenig Definition."},
             "scores": {"muscle": 52, "definition": 40, "shoulders": 48, "chest": 44, "arms": 46, "core": 42, "legs": 50, "posture": 60},
             "summary": "Guter Rahmen, wenig Definition.", "strengths": ["Haltung"],
             "tips": [{"category":"training","title":"Klimmzüge","text":"Zweimal pro Woche","priority":1}],
             "visual_description": "Frontale Aufnahme in Jacke, runde Schultern."}
        """.trimIndent()

        private val ANALYSIS_OK = """
            {"photo_ok": true, "face_shape": "round", "skin_type": "sensitive", "undertone": "warm",
             "scores": {"skin": 80, "symmetry": 78, "proportions": 74, "jawline": 70, "eyes": 82, "smile": 76, "grooming": 72, "hair": 68},
             "summary": "Guter Start", "strengths": ["Augen"], "tips": [{"category":"skin","title":"SPF","text":"Jeden Morgen","priority":1}],
             "haircuts": {"recommended": ["Textured Crop"], "avoid": ["Pompadour"], "barber_tip": "Seiten kurz"},
             "skin_tips": ["Reinigen"], "style_tips": ["Marineblau"]}
        """.trimIndent()
    }
}
