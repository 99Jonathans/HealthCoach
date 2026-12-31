package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class LookTest {
    private lateinit var ctx: Context
    private lateinit var tokens: Tokens
    private val today = LocalDate.of(2026, 12, 30)

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        tokens = Tokens(ctx)
    }

    @After
    fun tearDown() {
        File(ctx.filesDir, LookPhotos.DIR).deleteRecursively()
    }

    private fun analysis(
        id: String, ts: Long, scores: LookScores = LookScores(80, 80, 80, 80, 80, 80, 80, 80),
        front: String = "/tmp/$id.jpg", side: String = "", date: String = today.toString()
    ) = LookAnalysis(
        id = id, createdTs = ts, date = date, frontPath = front, sidePath = side, scores = scores,
        summary = "Summary $id", strengths = listOf("Strength"), tips = listOf(LookTip("skin", "T", "Text", 1)),
        hairRecommended = listOf("Textured Crop"), hairAvoid = listOf("Pompadour"), barberTip = "Barber $id",
        skinTips = listOf("SPF"), styleTips = listOf("Navy")
    )

    private fun tsAt(d: LocalDate): Long = d.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    // ---- profile ---------------------------------------------------------

    @Test
    fun profileStoreCleansSavesAndToleratesCorruptData() {
        val saved = LookProfileStore.save(
            tokens,
            LookProfile(
                faceShape = "oval", skinType = "dry", concerns = listOf("blemishes", "bogus", "blemishes"),
                hairTexture = "curly", hairLength = "medium", hairEffort = "low", styleGoal = "modern",
                undertone = "warm", beard = "short", glasses = true, notes = "  Hallo Welt  "
            )
        )
        assertEquals(listOf("blemishes"), saved.concerns)
        assertEquals("Hallo Welt", saved.notes)
        val loaded = LookProfileStore.load(tokens)
        assertEquals(saved, loaded)

        val invalid = LookProfileStore.save(
            tokens,
            LookProfile(faceShape = "triangle", skinType = "shiny", hairTexture = "x", undertone = "green", notes = "x".repeat(400))
        )
        assertEquals("", invalid.faceShape)
        assertEquals("", invalid.skinType)
        assertEquals("", invalid.hairTexture)
        assertEquals("", invalid.undertone)
        assertEquals(300, invalid.notes.length)

        tokens.put(LookProfileStore.KEY, "{not json")
        assertEquals(LookProfile(), LookProfileStore.load(tokens))
        tokens.put(LookProfileStore.KEY, """{"faceShape":"round","glasses":"true","concerns":["pores","nope"]}""")
        val partial = LookProfileStore.load(tokens)
        assertEquals("round", partial.faceShape)
        assertEquals(listOf("pores"), partial.concerns)
        assertTrue(partial.glasses)
    }

    // ---- scores and analysis --------------------------------------------

    @Test
    fun scoreOverallUsesWeightsAndPartsAreOrdered() {
        assertEquals(0, LookScores().overall)
        assertEquals(100, LookScores(100, 100, 100, 100, 100, 100, 100, 100).overall)
        assertEquals(50, LookScores(50, 50, 50, 50, 50, 50, 50, 50).overall)
        assertEquals(18, LookScores(skin = 100).overall)
        assertEquals(14, LookScores(grooming = 100).overall)
        val mixed = LookScores(skin = 10, symmetry = 20, proportions = 30, jawline = 40, eyes = 50, smile = 60, grooming = 70, hair = 80)
        assertEquals(43, mixed.overall)
        assertEquals(
            listOf("skin", "symmetry", "proportions", "jawline", "eyes", "smile", "grooming", "hair"),
            mixed.parts().map { it.id }
        )
        assertEquals("skin", mixed.lowestPart?.id)
        assertEquals("hair", mixed.highestPart?.id)
        assertTrue(mixed.sameAs(mixed.copy()))
        assertFalse(mixed.sameAs(mixed.copy(skin = 11)))
        // Values above the range are clamped before weighting.
        assertEquals(18, LookScores(skin = 250).overall)
        assertEquals(100, LookScores(250, 250, 250, 250, 250, 250, 250, 250).overall)
    }

    @Test
    fun analysisStoreKeepsNewestEightAndRemoveReturnsRemovedEntry() {
        val dropped = mutableListOf<String>()
        for (i in 1..10) {
            dropped += LookAnalysisStore.add(tokens, analysis("a$i", i.toLong())).dropped.map { it.id }
        }
        assertEquals(setOf("a1", "a2"), dropped.toSet())
        val loaded = LookAnalysisStore.load(tokens)
        assertEquals(listOf("a10", "a9", "a8", "a7", "a6", "a5", "a4", "a3"), loaded.map { it.id })
        val first = loaded.first()
        assertEquals("Summary a10", first.summary)
        assertEquals(listOf("Strength"), first.strengths)
        assertEquals("skin", first.tips.single().category)
        assertEquals(1, first.tips.single().priority)
        assertEquals(listOf("Textured Crop"), first.hairRecommended)
        assertEquals(listOf("Pompadour"), first.hairAvoid)
        assertEquals("Barber a10", first.barberTip)
        assertEquals(listOf("SPF"), first.skinTips)
        assertEquals(listOf("Navy"), first.styleTips)
        assertEquals("", first.cleanFaceShape)

        val (next, removed) = LookAnalysisStore.remove(tokens, "a5")
        assertEquals("a5", removed?.id)
        assertEquals(7, next.size)
        assertTrue(next.none { it.id == "a5" })
        assertEquals(next.map { it.id }, LookAnalysisStore.load(tokens).map { it.id })
        assertNull(LookAnalysisStore.remove(tokens, "missing").second)

        tokens.put(LookAnalysisStore.KEY, "broken")
        assertTrue(LookAnalysisStore.load(tokens).isEmpty())
        // Entries without valid scores / date / photo path are ignored.
        tokens.put(LookAnalysisStore.KEY, """[{"id":"x","date":"2026-12-30","frontPath":"/tmp/x.jpg"}]""")
        assertTrue(LookAnalysisStore.load(tokens).isEmpty())
    }

    @Test
    fun analysisCleanGettersRejectInvalidEnumValues() {
        val a = analysis("x", 1).copy(faceShape = "oval", skinType = "oily", undertone = "cool")
        assertEquals("oval", a.cleanFaceShape)
        assertEquals("oily", a.cleanSkinType)
        assertEquals("cool", a.cleanUndertone)
        val b = a.copy(faceShape = "weird", skinType = "shiny", undertone = "purple")
        assertEquals("", b.cleanFaceShape)
        assertEquals("", b.cleanSkinType)
        assertEquals("", b.cleanUndertone)
    }

    // ---- habits and diary ------------------------------------------------

    @Test
    fun habitStoreTogglesRoundTripsAndKeepsSixtyDays() {
        var map = LookHabitStore.toggle(tokens, today, "am_spf")
        assertEquals(setOf("am_spf"), map[today.toString()])
        map = LookHabitStore.toggle(tokens, today, "gr_teeth")
        assertEquals(setOf("am_spf", "gr_teeth"), map[today.toString()])
        assertEquals(map, LookHabitStore.load(tokens))
        map = LookHabitStore.toggle(tokens, today, "gr_teeth")
        assertEquals(setOf("am_spf"), map[today.toString()])
        map = LookHabitStore.toggle(tokens, today, "am_spf")
        assertNull(map[today.toString()])
        assertTrue(LookHabitStore.load(tokens).isEmpty())

        val start = LocalDate.of(2026, 1, 1)
        val big = (0 until 70).associate { i -> start.plusDays(i.toLong()).toString() to setOf("am_spf") }
        val saved = LookHabitStore.save(tokens, big)
        assertEquals(60, saved.size)
        assertEquals(start.plusDays(10).toString(), saved.keys.first())
        assertEquals(start.plusDays(69).toString(), saved.keys.last())
        assertEquals(saved, LookHabitStore.load(tokens))

        tokens.put(LookHabitStore.KEY, "[]")
        assertTrue(LookHabitStore.load(tokens).isEmpty())
        tokens.put(LookHabitStore.KEY, """{"bad-date":["am_spf"],"2026-12-30":["ok"]}""")
        assertEquals(mapOf("2026-12-30" to setOf("ok")), LookHabitStore.load(tokens))
    }

    @Test
    fun skinDiarySavesClampsUpdatesAndRemoves() {
        val d1 = today.minusDays(1).toString()
        val d2 = today.toString()
        tokens.put(SkinDiaryStore.KEY, "corrupt") // ignored
        SkinDiaryStore.save(tokens, SkinDiaryEntry(d2, 9, "  sehr gut  ", 200))
        SkinDiaryStore.save(tokens, SkinDiaryEntry(d1, 2, "rot", 100))
        var list = SkinDiaryStore.load(tokens)
        assertEquals(listOf(d1, d2), list.map { it.date })
        assertEquals(2, list.first().condition)
        assertEquals(5, list.last().condition)
        assertEquals("sehr gut", list.last().note)

        SkinDiaryStore.save(tokens, SkinDiaryEntry(d2, 1, "y".repeat(300), 300))
        list = SkinDiaryStore.load(tokens)
        assertEquals(2, list.size)
        assertEquals(SkinDiaryStore.MAX_NOTE, list.last().note.length)
        assertEquals(1, list.last().condition)
        assertEquals(300L, list.last().ts)

        val afterRemove = SkinDiaryStore.remove(tokens, d2)
        assertEquals(listOf(d1), afterRemove.map { it.date })
        assertEquals(afterRemove, SkinDiaryStore.load(tokens))
        tokens.put(SkinDiaryStore.KEY, "[{\"date\":\"bad\",\"condition\":3},{\"date\":\"$d2\",\"condition\":9}]")
        assertTrue(SkinDiaryStore.load(tokens).isEmpty())
    }

    @Test
    fun favoritesAndAdviceStoresFilterAndPersist() {
        assertTrue(LookFavoriteStore.toggle(tokens, "buzz_cut").contains("buzz_cut"))
        LookFavoriteStore.toggle(tokens, "buzz_cut")
        LookFavoriteStore.toggle(tokens, "buzz_cut")
        assertEquals(setOf("buzz_cut"), LookFavoriteStore.load(tokens))
        assertEquals(setOf("buzz_cut"), LookFavoriteStore.toggle(tokens, "not-a-style"))
        LookFavoriteStore.toggle(tokens, "buzz_cut")
        assertTrue(LookFavoriteStore.load(tokens).isEmpty())
        tokens.put(LookFavoriteStore.KEY, """["buzz_cut","nope",12]""")
        assertEquals(setOf("buzz_cut"), LookFavoriteStore.load(tokens))

        LookAdviceStore.save(tokens, LookAdvice("hair", "Old", listOf("A"), listOf("X"), 1))
        val saved = LookAdviceStore.save(
            tokens,
            LookAdvice("hair", "  Hair headline  ", listOf("Cut", "Style", "Cut", " "), listOf("Avoid", "Avoid"), 2, "fp1")
        )
        LookAdviceStore.save(tokens, LookAdvice("skin", "Skin headline", listOf("SPF"), emptyList(), 3, "fp2"))
        assertEquals(setOf("hair"), saved.keys)
        assertEquals(listOf("Cut", "Style"), saved.getValue("hair").points)
        val loaded = LookAdviceStore.load(tokens)
        assertEquals(setOf("hair", "skin"), loaded.keys)
        assertEquals("Hair headline", loaded.getValue("hair").headline)
        assertEquals(listOf("Cut", "Style"), loaded.getValue("hair").points)
        assertEquals(listOf("Avoid"), loaded.getValue("hair").avoid)
        assertEquals(2L, loaded.getValue("hair").createdTs)
        assertEquals("fp1", loaded.getValue("hair").sourceKey)
        assertEquals("skin", loaded.getValue("skin").kind)
        assertEquals("fp2", loaded.getValue("skin").sourceKey)
        // Removing one card keeps the other; removing the last card clears the token.
        val afterRemove = LookAdviceStore.remove(tokens, "hair")
        assertEquals(setOf("skin"), afterRemove.keys)
        assertEquals(setOf("skin"), LookAdviceStore.load(tokens).keys)
        assertTrue(LookAdviceStore.remove(tokens, "skin").isEmpty())
        assertNull(tokens.str(LookAdviceStore.KEY))
        assertTrue(LookAdviceStore.load(tokens).isEmpty())
        tokens.put(LookAdviceStore.KEY, """{"hair":{"headline":"","points":[]}}""")
        assertTrue(LookAdviceStore.load(tokens).isEmpty())
    }

    @Test
    fun photoCleanupKeepsReferencedAndExtraFiles() {
        val dir = LookPhotos.dir(ctx).apply { mkdirs() }
        val front = File(dir, "front.jpg").apply { writeBytes(byteArrayOf(1)) }
        val side = File(dir, "side.jpg").apply { writeBytes(byteArrayOf(2)) }
        val extra = File(dir, "draft.jpg").apply { writeBytes(byteArrayOf(3)) }
        val orphan = File(dir, "orphan.jpg").apply { writeBytes(byteArrayOf(4)) }
        LookAnalysisStore.add(tokens, analysis("a1", 1, front = front.absolutePath, side = side.absolutePath))
        assertEquals(1, LookPhotos.cleanup(ctx, tokens, keepExtra = setOf(extra.absolutePath)))
        assertTrue(front.exists())
        assertTrue(side.exists())
        assertTrue(extra.exists())
        assertFalse(orphan.exists())
        assertEquals(1, LookPhotos.cleanup(ctx, tokens))
        assertFalse(extra.exists())
        dir.deleteRecursively()
        assertEquals(0, LookPhotos.cleanup(ctx, tokens))
    }

    // ---- skin routine, adherence, tips, grooming --------------------------

    @Test
    fun skinRoutineBaseAndConcernSpecificSteps() {
        val base = skinRoutine(LookProfile())
        assertEquals(listOf("am_cleanse", "am_moist", "am_spf", "pm_cleanse", "pm_moist"), base.map { it.id })
        assertTrue(base.all { it.titleEn.isNotBlank() && it.titleDe.isNotBlank() && it.bodyEn.isNotBlank() && it.bodyDe.isNotBlank() })
        assertTrue(base.all { it.period in setOf("am", "pm") })

        val full = skinRoutine(
            LookProfile(
                skinType = "dry", concerns = listOf("blemishes", "redness", "pigmentation", "under_eyes", "fine_lines", "dryness")
            )
        )
        val ids = full.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        for (expected in listOf("am_antiox", "pm_eye", "pm_blemish", "pm_soothe", "pm_renew", "pm_barrier")) {
            assertTrue("missing $expected", expected in ids)
        }
        // Blemish care also for pores, barrier for sensitive skin.
        assertTrue("pm_blemish" in skinRoutine(LookProfile(concerns = listOf("pores"))).map { it.id })
        assertTrue("pm_barrier" in skinRoutine(LookProfile(skinType = "sensitive")).map { it.id })
        assertTrue("pm_eye" in skinRoutine(LookProfile(concerns = listOf("under_eyes"))).map { it.id })
        assertTrue("pm_renew" !in skinRoutine(LookProfile(concerns = listOf("dullness"))).map { it.id })
        assertTrue("am_antiox" in skinRoutine(LookProfile(concerns = listOf("dullness"))).map { it.id })
        assertTrue(skinRoutine(LookProfile()).none { it.id == "pm_renew" })
    }

    @Test
    fun skinAdherenceCountsCheckedStepsFromFirstEntry() {
        val p = LookProfile()
        val ids = skinRoutine(p).map { it.id }
        assertTrue(ids.size >= 5)
        assertEquals(0, skinAdherence(emptyMap(), p, today))
        val oneDay = mapOf(today.toString() to ids.take(2).toSet())
        assertEquals(40, skinAdherence(oneDay, p, today))
        val full = mapOf(today.toString() to ids.toSet())
        assertEquals(100, skinAdherence(full, p, today))

        // First recorded day is yesterday; today is empty -> 5 of 10 expected steps = 50 %.
        val twoDays = mapOf(today.minusDays(1).toString() to ids.toSet())
        assertEquals(50, skinAdherence(twoDays, p, today))
        // Empty days after the first entry count as 0; entries older than 7 days are outside the window except today.
        val oldAndToday = mapOf(
            today.minusDays(20).toString() to ids.toSet(),
            today.toString() to ids.take(3).toSet()
        )
        assertEquals(9, skinAdherence(oldAndToday, p, today))
        // Grooming ids do not count for skin adherence.
        val groomingOnly = mapOf(today.toString() to setOf("gr_teeth", "gr_sleep"))
        assertEquals(0, skinAdherence(groomingOnly, p, today))
    }

    @Test
    fun tipsAreLocalizedAndSortedForConcerns() {
        val all = skinTipsFor(LookProfile())
        assertEquals(LOOK_SKIN_TIPS.size, all.size)
        assertTrue(all.size >= 12)
        val forBlemishes = skinTipsFor(LookProfile(concerns = listOf("blemishes")))
        assertEquals("bha", forBlemishes.first().id)
        assertTrue(forBlemishes.first().concerns.contains("blemishes"))
        assertTrue(skinTipsFor(LookProfile(concerns = listOf("redness"))).first().concerns.contains("redness"))
        assertTrue(skinTipsFor(LookProfile(skinType = "dry")).first().concerns.contains("dryness"))
        LOOK_SKIN_TIPS.forEach {
            assertTrue(it.title(false).isNotBlank() && it.title(true).isNotBlank())
            assertTrue(it.body(false).isNotBlank() && it.body(true).isNotBlank())
            assertTrue(it.category in setOf("protect", "cleanse", "treat", "habit"))
            assertEquals(it.titleDe, it.title(true))
            assertEquals(it.textEn, it.body(false))
        }

        assertEquals(18, LOOK_DAILY_TIPS.size)
        val jan1 = LocalDate.of(2026, 1, 1)
        assertEquals(LOOK_DAILY_TIPS[0].id, dailyLookTip(jan1).id)
        assertEquals(LOOK_DAILY_TIPS[0].id, dailyLookTip(jan1.plusDays(18)).id)
        assertEquals(LOOK_DAILY_TIPS[1].id, dailyLookTip(jan1.plusDays(1)).id)
        LOOK_DAILY_TIPS.forEach {
            assertTrue(it.titleEn.isNotBlank() && it.titleDe.isNotBlank() && it.textEn.isNotBlank() && it.textDe.isNotBlank())
            assertEquals(it.titleDe, it.title(true))
            assertEquals(it.textEn, it.body(false))
        }
    }

    @Test
    fun groomingChecksDependOnBeardAndCoverBothLanguages() {
        val empty = groomingChecks(LookProfile())
        assertEquals(6, empty.size)
        assertTrue(empty.any { it.id == "gr_contour" })
        assertTrue(groomingChecks(LookProfile(beard = "none")).none { it.id == "gr_contour" })
        assertEquals(5, groomingChecks(LookProfile(beard = "none")).size)
        assertTrue(groomingChecks(LookProfile(beard = "short")).any { it.id == "gr_contour" })
        assertEquals(empty.map { it.id }.size, empty.map { it.id }.distinct().size)
        empty.forEach {
            assertTrue(it.title(false).isNotBlank() && it.title(true).isNotBlank())
            assertTrue(it.body(false).isNotBlank() && it.body(true).isNotBlank())
            assertEquals(it.titleDe, it.title(true))
            assertEquals(it.bodyEn, it.body(false))
        }
    }

    // ---- form progress ---------------------------------------------------

    @Test
    fun formCheckEmptyIsNullAndSinglePartsUseTheirOwnValue() {
        val empty = lookFormCheck(emptyList(), emptyList(), emptyList(), emptyList(), today, 3)
        assertNull(empty.score)
        assertNull(empty.trainingScore)
        assertNull(empty.measurementScore)
        assertNull(empty.checkinScore)
        assertNull(empty.latestWeightKg)
        assertNull(empty.weightChange30d)
        assertTrue(empty.measurementDeltas.isEmpty())
        assertEquals(0, empty.sessionsLast28)
        assertEquals(0, empty.photosLast30)

        val workouts = (0 until 4).map { i ->
            Workout(
                id = (i + 1).toLong(), date = today.minusDays((i * 3).toLong()).toString(), startTs = i.toLong(), name = "Push",
                type = "strength", durationMin = 45, distanceKm = 0.0, kcal = 300.0, avgHr = 0.0, description = ""
            )
        }
        val onlyTraining = lookFormCheck(emptyList(), emptyList(), workouts, emptyList(), today, 2)
        assertEquals(4, onlyTraining.sessionsLast28)
        assertEquals(50, onlyTraining.trainingScore)
    }

    @Test
    fun formCheckScoresTrainingMeasurementsAndPhotosTransparently() {
        val workouts = (0 until 12).map { i ->
            Workout(
                id = (i + 1).toLong(), date = today.minusDays((i % 20).toLong()).toString(), startTs = i.toLong(), name = "Push",
                type = "strength", durationMin = 45, distanceKm = 0.0, kcal = 300.0, avgHr = 0.0, description = ""
            )
        } + Workout(
            id = 99, date = today.minusDays(40).toString(), startTs = 99, name = "Old", type = "strength",
            durationMin = 30, distanceKm = 0.0, kcal = 200.0, avgHr = 0.0, description = ""
        )
        val mOld = Measurement(
            id = 1, date = today.minusDays(40).toString(), ts = tsAt(today.minusDays(40)),
            waistCm = 90.0, hipCm = 100.0, chestCm = 100.0, neckCm = 38.0, armCm = 35.0
        )
        val mNew = Measurement(
            id = 2, date = today.minusDays(5).toString(), ts = tsAt(today.minusDays(5)),
            waistCm = 86.0, hipCm = 98.0, chestCm = 100.0, neckCm = 37.5, armCm = 36.0
        )
        val mOldest = Measurement(
            id = 3, date = today.minusDays(80).toString(), ts = tsAt(today.minusDays(80)),
            waistCm = 95.0, hipCm = 0.0, chestCm = 0.0, neckCm = 0.0, armCm = 0.0
        )
        val photos = listOf(
            ProgressPhoto(id = 1, date = today.minusDays(2).toString(), ts = 1, path = "/tmp/p1.jpg"),
            ProgressPhoto(id = 2, date = today.minusDays(10).toString(), ts = 2, path = "/tmp/p2.jpg"),
            ProgressPhoto(id = 3, date = today.minusDays(45).toString(), ts = 3, path = "/tmp/p3.jpg")
        )
        val body = listOf(
            Body(tsAt(today.minusDays(40)), 85.0, null, null),
            Body(tsAt(today.minusDays(20)), 82.0, null, null),
            Body(tsAt(today.minusDays(2)), 80.5, null, null),
            Body(tsAt(today), null, 20.0, null)
        )
        val f = lookFormCheck(listOf(mOld, mNew, mOldest), body, workouts, photos, today, 3)
        assertEquals(12, f.sessionsLast28)
        assertEquals(100, f.trainingScore)
        assertEquals(2, f.measurementsLast60)
        assertEquals(80, f.measurementScore)
        assertEquals(2, f.photosLast30)
        assertEquals(70, f.checkinScore)
        assertEquals(85, f.score)
        assertEquals(3, f.weeklyGoal)
        assertEquals(80.5, f.latestWeightKg!!, 0.0001)
        assertEquals(-1.5, f.weightChange30d!!, 0.0001)
        assertEquals(-9.0, f.measurementDeltas.getValue("waist").delta, 0.0001)
        assertEquals(95.0, f.measurementDeltas.getValue("waist").first, 0.0001)
        assertEquals(86.0, f.measurementDeltas.getValue("waist").latest, 0.0001)
        assertEquals(1.0, f.measurementDeltas.getValue("arm").delta, 0.0001)
        assertEquals(-2.0, f.measurementDeltas.getValue("hip").delta, 0.0001)
        assertEquals(0.0, f.measurementDeltas.getValue("chest").delta, 0.0001)
        assertEquals(-0.5, f.measurementDeltas.getValue("neck").delta, 0.0001)
    }

    @Test
    fun formCheckOnlyTrainingAndMeasurementCompleteness() {
        val workouts = (0 until 4).map { i ->
            Workout(
                id = (i + 1).toLong(), date = today.minusDays(i.toLong()).toString(), startTs = i.toLong(), name = "Push",
                type = "strength", durationMin = 45, distanceKm = 0.0, kcal = 300.0, avgHr = 0.0, description = ""
            )
        }
        val onlyTraining = lookFormCheck(emptyList(), emptyList(), workouts, emptyList(), today, 2)
        assertEquals(4, onlyTraining.sessionsLast28)
        assertEquals(2, onlyTraining.weeklyGoal)
        assertEquals(50, onlyTraining.trainingScore) // 4 of 8 sessions
        assertEquals(50, onlyTraining.score)
        assertNull(onlyTraining.measurementScore)
        assertNull(onlyTraining.checkinScore)

        // One measurement with only one field in the last 60 days: 60 * 1/5 + 40 * 1/4 = 12 + 10 = 22.
        val m = Measurement(id = 1, date = today.toString(), ts = tsAt(today), waistCm = 80.0)
        val onlyMeasure = lookFormCheck(listOf(m), emptyList(), emptyList(), emptyList(), today, 3)
        assertEquals(22, onlyMeasure.measurementScore)
        assertEquals(22, onlyMeasure.score)
        assertEquals(1, onlyMeasure.measurementsLast60)
        assertNull(onlyMeasure.trainingScore)

        // A photo older than 30 days gives the base check-in value of 20; one recent photo gives 50.
        val oldPhoto = ProgressPhoto(id = 1, date = today.minusDays(40).toString(), ts = 1, path = "/tmp/a.jpg")
        assertEquals(20, lookFormCheck(emptyList(), emptyList(), emptyList(), listOf(oldPhoto), today, 3).checkinScore)
        val recentPhoto = ProgressPhoto(id = 2, date = today.toString(), ts = 2, path = "/tmp/b.jpg")
        assertEquals(50, lookFormCheck(emptyList(), emptyList(), emptyList(), listOf(recentPhoto), today, 3).checkinScore)
    }

    // ---- overview and next steps -----------------------------------------

    @Test
    fun overviewMixesAvailablePartsAndSkipsMissingOnes() {
        val older = analysis("old", 1, LookScores(70, 70, 70, 70, 70, 70, 70, 70), date = today.minusDays(20).toString())
        val newer = analysis("new", 2, LookScores(80, 80, 80, 80, 80, 80, 80, 80))
        val p = LookProfile()
        val ids = skinRoutine(p).map { it.id }.toSet()
        val habits = mapOf(today.toString() to ids)
        val o = lookOverview(listOf(older, newer), FormCheck(score = 60), habits, p, today)
        assertEquals(80, o.faceScore)
        assertEquals(10, o.faceDelta)
        assertEquals(60, o.formScore)
        assertEquals(90, o.skinScore) // (skin 80 + adherence 100) / 2
        assertEquals(77, o.overall) // 80*.55 + 60*.25 + 90*.20
        assertEquals(100, o.skinAdherence)
        assertEquals("skin", o.strongest)
        assertEquals("form", o.focus)

        val empty = lookOverview(emptyList(), FormCheck(), emptyMap(), p, today)
        assertNull(empty.overall)
        assertNull(empty.faceScore)
        assertNull(empty.formScore)
        assertNull(empty.skinScore)
        assertNull(empty.strongest)
        assertNull(empty.focus)

        val onlyFace = lookOverview(listOf(newer), FormCheck(), mapOf(today.toString() to setOf("am_spf")), p, today)
        assertEquals(80, onlyFace.faceScore)
        assertEquals(20, onlyFace.skinAdherence) // 1 of 5 steps today -> 20 %, skin = (80 + 20) / 2 = 50
        assertEquals(50, onlyFace.skinScore)
        assertEquals(72, onlyFace.overall) // (80 * .55 + 50 * .20) / .75

        val onlyForm = lookOverview(emptyList(), FormCheck(score = 60), emptyMap(), p, today)
        assertEquals(60, onlyForm.overall)
        assertNull(onlyForm.strongest)
        val formAndSkin = lookOverview(emptyList(), FormCheck(score = 60), mapOf(today.toString() to ids), p, today)
        assertEquals(100, formAndSkin.skinScore)
        assertEquals(78, formAndSkin.overall) // (60 * .25 + 100 * .20) / .45
        assertEquals("skin", formAndSkin.strongest)
        assertEquals("form", formAndSkin.focus)
    }

    @Test
    fun nextStepsRespectMissingDataAndLimit() {
        val p0 = LookProfile()
        val empty = lookNextStepIds(p0, emptyList(), emptyMap(), today, 0, 0)
        assertEquals(listOf("face_scan", "profile", "skin_today", "form_photo"), empty)

        val ids = skinRoutine(p0).map { it.id }.toSet()
        val filled = LookProfile(faceShape = "oval", hairTexture = "straight", hairEffort = "low")
        val next = lookNextStepIds(filled, emptyList(), mapOf(today.toString() to ids), today, 2, 1)
        assertEquals(listOf("face_scan"), next)

        val oneAnalysis = analysis("a1", 1)
        assertEquals(
            listOf("face_progress"),
            lookNextStepIds(filled, listOf(oneAnalysis), mapOf(today.toString() to ids), today, 2, 1)
        )
        // Even with a completed profile, a missing hair effort adds the optional hair hint when there is room.
        val noEffort = LookProfile(faceShape = "oval", hairTexture = "straight", hairEffort = "", hairLength = "short", styleGoal = "clean")
        assertEquals(
            listOf("face_progress", "hair_profile"),
            lookNextStepIds(noEffort, listOf(oneAnalysis), mapOf(today.toString() to ids), today, 2, 1)
        )
        assertTrue(lookNextStepIds(filled, listOf(oneAnalysis, analysis("a2", 2)), mapOf(today.toString() to ids), today, 2, 1).isEmpty())
        // Incomplete skin routine today still asks for it.
        assertTrue("skin_today" in lookNextStepIds(filled, listOf(oneAnalysis), emptyMap(), today, 2, 1))
        // Too few photos / no measurements / no analysis are reported.
        assertTrue("form_photo" in lookNextStepIds(filled, listOf(oneAnalysis), mapOf(today.toString() to ids), today, 1, 0))
        assertEquals(
            listOf("face_scan", "form_photo", "form_measure"),
            lookNextStepIds(filled, emptyList(), mapOf(today.toString() to ids), today, 1, 0)
        )
        // Two analyses, but the latest is older than 30 days -> a new check is suggested.
        val oldLatest = analysis("a3", 3, date = today.minusDays(35).toString())
        val older = analysis("a2", 2, date = today.minusDays(60).toString())
        assertEquals(
            listOf("face_recheck"),
            lookNextStepIds(filled, listOf(oldLatest, older), mapOf(today.toString() to ids), today, 2, 1)
        )
        // A recent latest analysis does not trigger the reminder.
        val recent = analysis("a4", 4, date = today.minusDays(29).toString())
        assertTrue(lookNextStepIds(filled, listOf(recent, oldLatest), mapOf(today.toString() to ids), today, 2, 1).isEmpty())
        // Own routine steps count for the daily routine hint.
        val custom = listOf(LookCustomStep("cs_1", "pm", "Retinol", "Pea-sized"))
        assertEquals(
            listOf("skin_today", "face_progress"),
            lookNextStepIds(filled, listOf(oneAnalysis), mapOf(today.toString() to ids), today, 2, 1, custom)
        )
        val allDone = mapOf(today.toString() to (ids + "cs_1"))
        assertEquals(
            listOf("face_progress"),
            lookNextStepIds(filled, listOf(oneAnalysis), allDone, today, 2, 1, custom)
        )
    }

    @Test
    fun adviceSourceKeyIsStableAndTracksInputs() {
        val profile = LookProfile(faceShape = "round", skinType = "dry", concerns = listOf("redness", "blemishes"), hairTexture = "curly")
        val a1 = analysis("a1", 1)
        val k1 = lookAdviceSourceKey("skin", profile, a1)
        assertEquals(24, k1.length)
        assertTrue(k1.all { it in "0123456789abcdef" })
        assertEquals(k1, lookAdviceSourceKey("skin", profile.copy(concerns = listOf("blemishes", "redness"), notes = "  "), a1))
        assertTrue(k1 != lookAdviceSourceKey("hair", profile, a1))
        assertTrue(k1 != lookAdviceSourceKey("skin", profile.copy(skinType = "oily"), a1))
        assertTrue(k1 != lookAdviceSourceKey("skin", profile.copy(glasses = true), a1))
        assertTrue(k1 != lookAdviceSourceKey("skin", profile, null))
        assertTrue(k1 != lookAdviceSourceKey("skin", profile, a1.copy(scores = LookScores(70, 70, 70, 70, 70, 70, 70, 70))))
        assertEquals(k1, lookAdviceSourceKey("skin", profile, a1.copy()))
    }

    @Test
    fun draftStoreRoundTripsAndClears() {
        assertEquals(LookDraft(), LookDraftStore.load(tokens))
        tokens.put(LookDraftStore.KEY, "not json")
        assertEquals(LookDraft(), LookDraftStore.load(tokens))

        val saved = LookDraftStore.save(tokens, LookDraft("  /tmp/front.jpg ", "/tmp/side.jpg"))
        assertEquals(LookDraft("/tmp/front.jpg", "/tmp/side.jpg"), saved)
        assertEquals(saved, LookDraftStore.load(tokens))

        // Saving an empty draft clears the stored token.
        assertEquals(LookDraft(), LookDraftStore.save(tokens, LookDraft()))
        assertNull(tokens.str(LookDraftStore.KEY))
        LookDraftStore.save(tokens, saved)
        LookDraftStore.clear(tokens)
        assertNull(tokens.str(LookDraftStore.KEY))
        assertEquals(LookDraft(), LookDraftStore.load(tokens))
    }

    @Test
    fun customStepStoreAddsCleansLimitsAndRemoves() {
        assertTrue(LookCustomStepStore.load(tokens).isEmpty())
        var list = LookCustomStepStore.add(tokens, "pm", "  Retinol  ", "  Pea-sized  ", 100)
        assertEquals(1, list.size)
        assertEquals(LookCustomStep("cs_100", "pm", "Retinol", "Pea-sized"), list.single())
        assertEquals(list, LookCustomStepStore.load(tokens))

        // Same timestamp gets a new id; weird period falls back to AM; blank titles are ignored.
        list = LookCustomStepStore.add(tokens, "morning", "SPF", "", 100)
        assertEquals(listOf("cs_100", "cs_101"), list.map { it.id })
        assertEquals("am", list.last().period)
        assertEquals(list, LookCustomStepStore.add(tokens, "am", "   ", "note", 500))

        // Fill up to MAX, further additions stay unchanged.
        for (i in 0 until 10) list = LookCustomStepStore.add(tokens, "am", "Step $i", "", 200L + i)
        assertEquals(LookCustomStepStore.MAX, list.size)
        assertEquals(list, LookCustomStepStore.add(tokens, "am", "Overflow", "", 999))
        assertEquals(list.size, list.map { it.id }.distinct().size)

        // Removing one id keeps the rest; removing all clears the token.
        val first = list.first().id
        val next = LookCustomStepStore.remove(tokens, first)
        assertEquals(list.size - 1, next.size)
        assertTrue(next.none { it.id == first })
        assertEquals(next, LookCustomStepStore.load(tokens))
        assertTrue(LookCustomStepStore.remove(tokens, "missing").size == next.size)
        LookCustomStepStore.save(tokens, emptyList())
        assertNull(tokens.str(LookCustomStepStore.KEY))

        // Corrupt or invalid entries are dropped; long text is clamped.
        tokens.put(LookCustomStepStore.KEY, """[{"id":"bad","period":"am","title":"X"},{"id":"cs_1","period":"night","title":"X"},{"id":"cs_2","period":"am","title":"  "},{"id":"cs_3","period":"pm","title":"Good","note":"N"}]""")
        assertEquals(listOf("cs_3"), LookCustomStepStore.load(tokens).map { it.id })
        val cleaned = LookCustomStepStore.save(
            tokens,
            listOf(
                LookCustomStep("nope", "am", "X"),
                LookCustomStep("cs_9", "weird", "  " + "t".repeat(100), "n".repeat(300)),
                LookCustomStep("cs_9", "pm", "Duplicate id", "")
            )
        )
        assertEquals(1, cleaned.size)
        assertEquals("cs_9", cleaned.single().id)
        assertEquals("am", cleaned.single().period)
        assertEquals(LookCustomStepStore.MAX_TITLE, cleaned.single().title.length)
        assertEquals(LookCustomStepStore.MAX_NOTE, cleaned.single().note.length)
    }

    @Test
    fun customStepsExtendRoutineAdherenceAndWeekHistory() {
        val p = LookProfile(concerns = listOf("blemishes"))
        val custom = listOf(
            LookCustomStep("cs_1", "pm", "Retinol", "Pea-sized"),
            LookCustomStep("cs_2", "am", "Vitamin C", "")
        )
        val base = skinRoutine(p).map { it.id }.toSet()
        val routine = skinRoutine(p, custom)
        assertEquals(base + setOf("cs_1", "cs_2"), routine.map { it.id }.toSet())
        assertEquals(routine.size, routine.map { it.id }.distinct().size)
        val step = routine.first { it.id == "cs_1" }
        assertTrue(step.custom)
        assertEquals("Retinol", step.title(true))
        assertEquals("Retinol", step.title(false))
        assertEquals("Pea-sized", step.body(true))
        assertEquals("am", routine.first { it.id == "cs_2" }.period)
        assertEquals(custom[0].asRoutineStep(), step)

        val ids = routine.map { it.id }.toSet()
        val total = ids.size
        // Only the custom step checked today -> 1/total percent adherence and 1 done in the week grid.
        val habits = mapOf(today.toString() to setOf("cs_1"))
        val expected = ((1 * 100.0) / total).toInt().let { if ((1 * 100.0) / total - it >= 0.5) it + 1 else it }
        assertEquals(expected, skinAdherence(habits, p, today, customSteps = custom))
        // Without the custom step in the routine, the same habit does not count.
        assertEquals(0, skinAdherence(habits, p, today))

        val week = skinRoutineHistory(habits, p, today, 7, custom)
        assertEquals(7, week.size)
        assertEquals(today.minusDays(6), week.first().date)
        assertEquals(today, week.last().date)
        assertEquals(0, week.first().done)
        assertEquals(1, week.last().done)
        assertEquals(total, week.last().total)
        assertTrue(!week.last().complete)
        assertEquals(expected, week.last().percent)

        val fullToday = mapOf(today.toString() to ids, today.minusDays(1).toString() to ids)
        val fullWeek = skinRoutineHistory(fullToday, p, today, 7, custom)
        assertTrue(fullWeek.last().complete)
        assertEquals(100, fullWeek.last().percent)
        assertTrue(fullWeek[fullWeek.size - 2].complete)
        assertTrue(!fullWeek.first().complete)
        assertEquals(100, skinAdherence(fullToday, p, today, customSteps = custom) / 1) // two complete days -> 100 %
        assertTrue(skinRoutineHistory(habits, p, today, 0, custom).size == 1)
        assertTrue(skinRoutineHistory(habits, p, today, 100, custom).size == 60)
    }

    @Test
    fun measureInputValidatesDateValuesAndSkipsBlanks() {
        val ok = parseLookMeasureInput(today.toString(), "86,5", "", " 101 ", "38.0", "", today)
        assertTrue(ok.canSave)
        assertEquals(today.toString(), ok.date)
        assertEquals(86.5, ok.waist!!, 0.0)
        assertNull(ok.hip)
        assertEquals(101.0, ok.chest!!, 0.0)
        assertEquals(38.0, ok.neck!!, 0.0)
        assertNull(ok.arm)
        assertTrue(ok.anyValue && !ok.invalidDate && !ok.invalidValue)

        val empty = parseLookMeasureInput(today.toString(), "", "", "", "", "", today)
        assertTrue(!empty.canSave && !empty.anyValue && !empty.invalidValue && !empty.invalidDate)

        val badValue = parseLookMeasureInput(today.toString(), "5", "", "abc", "", "", today)
        assertTrue(badValue.invalidValue && !badValue.canSave && !badValue.anyValue)
        assertNull(badValue.waist)
        assertTrue(!badValue.invalidDate)

        val tooLarge = parseLookMeasureInput(today.toString(), "", "", "", "", "301", today)
        assertTrue(tooLarge.invalidValue && !tooLarge.canSave && !tooLarge.anyValue)

        val future = parseLookMeasureInput(today.plusDays(1).toString(), "80", "", "", "", "", today)
        assertTrue(future.invalidDate && !future.canSave && future.anyValue && future.date == null)

        val badDate = parseLookMeasureInput("30.12.2026", "80", "", "", "", "", today)
        assertTrue(badDate.invalidDate && !badDate.canSave)

        // Past date is allowed for backfilling; boundaries are inclusive.
        val past = parseLookMeasureInput(today.minusDays(30).toString(), "20", "300", "", "", "", today)
        assertTrue(past.canSave)
        assertEquals(today.minusDays(30).toString(), past.date)
        assertEquals(20.0, past.waist!!, 0.0)
        assertEquals(300.0, past.hip!!, 0.0)
    }

    @Test
    fun progressPhotosSortByShownDateNotUploadTime() {
        val oldShown = ProgressPhoto(id = 1, date = today.minusDays(20).toString(), ts = 900, path = "/tmp/old.jpg")
        val midShown = ProgressPhoto(id = 2, date = today.minusDays(5).toString(), ts = 100, path = "/tmp/mid.jpg")
        val newShown = ProgressPhoto(id = 3, date = today.toString(), ts = 50, path = "/tmp/new.jpg")
        val list = listOf(newShown, oldShown, midShown)
        assertEquals(oldShown, progressPhotoOldest(list))
        assertEquals(newShown, progressPhotoNewest(list))
        assertNull(progressPhotoOldest(emptyList()))
        assertNull(progressPhotoNewest(emptyList()))
        // Same shown date: upload time and id break ties.
        val sameTodayEarly = ProgressPhoto(id = 4, date = today.toString(), ts = 10, path = "/tmp/a.jpg")
        val sameTodayLate = ProgressPhoto(id = 5, date = today.toString(), ts = 20, path = "/tmp/b.jpg")
        assertEquals(sameTodayEarly, progressPhotoOldest(listOf(sameTodayLate, sameTodayEarly)))
        assertEquals(sameTodayLate, progressPhotoNewest(listOf(sameTodayEarly, sameTodayLate, midShown)))
        assertEquals(oldShown, progressPhotoOldest(listOf(sameTodayLate, sameTodayEarly, oldShown)))
        // Same shown date and same upload time: the id breaks the tie.
        val tieA = ProgressPhoto(id = 6, date = today.toString(), ts = 20, path = "/tmp/c.jpg")
        assertEquals(sameTodayLate, progressPhotoOldest(listOf(tieA, sameTodayLate)))
        assertEquals(tieA, progressPhotoNewest(listOf(tieA, sameTodayLate)))
    }

    @Test
    fun sourcePhotoHelpersSkipMissingFiles() {
        val older = ProgressPhoto(id = 1, date = today.minusDays(10).toString(), ts = 10, path = "/tmp/older.jpg")
        val newestMissing = ProgressPhoto(id = 2, date = today.toString(), ts = 20, path = "/tmp/missing.jpg")
        val newerPresent = ProgressPhoto(id = 3, date = today.minusDays(2).toString(), ts = 30, path = "/tmp/present.jpg")
        val exists: (String) -> Boolean = { it == "/tmp/older.jpg" || it == "/tmp/present.jpg" }
        assertEquals(newerPresent, progressPhotoNewestAvailable(listOf(older, newestMissing, newerPresent), exists))
        assertEquals(older, progressPhotoNewestAvailable(listOf(older, newestMissing), exists))
        assertNull(progressPhotoNewestAvailable(listOf(newestMissing), exists))
        assertNull(progressPhotoNewestAvailable(emptyList(), exists))

        val aOld = analysis("a_old", 10, front = "/tmp/old_face.jpg")
        val aNew = analysis("a_new", 20, front = "/tmp/new_face.jpg")
        // Newest analysis photo is missing: the older existing analysis photo wins over the draft.
        val oldOrDraft: (String) -> Boolean = { it == "/tmp/old_face.jpg" || it == "/tmp/draft.jpg" }
        assertEquals("/tmp/old_face.jpg", lookFaceSourcePath(listOf(aNew, aOld), LookDraft("/tmp/draft.jpg"), oldOrDraft))
        // No analysis photo exists: the draft photo is used.
        assertEquals("/tmp/draft.jpg", lookFaceSourcePath(listOf(aNew, aOld), LookDraft("/tmp/draft.jpg")) { it == "/tmp/draft.jpg" })
        // Nothing exists: blank, never a missing path.
        assertEquals("", lookFaceSourcePath(listOf(aNew), LookDraft("/tmp/draft.jpg")) { false })
        // Newest existing analysis wins over older analyses and the draft.
        assertEquals("/tmp/new_face.jpg", lookFaceSourcePath(listOf(aOld, aNew), LookDraft("/tmp/draft.jpg")) { true })
    }

    @Test
    fun outfitIdeasUsePaletteColoursAndAreLocalized() {
        for (undertone in listOf("warm", "cool", "olive", "neutral", "")) {
            val palette = lookPalette(undertone)
            val allowed = palette.base + palette.accent
            val outfits = lookOutfits(undertone)
            assertEquals(6, outfits.size)
            assertEquals(outfits.size, outfits.map { it.id }.distinct().size)
            outfits.forEach { o ->
                assertTrue(o.occasionEn.isNotBlank() && o.occasionDe.isNotBlank() && o.occasionEn != o.occasionDe)
                assertTrue(o.titleEn.isNotBlank() && o.titleDe.isNotBlank() && o.titleEn != o.titleDe)
                assertEquals(4, o.piecesEn.size)
                assertEquals(4, o.piecesDe.size)
                assertEquals(o.piecesEn.size, o.piecesDe.size)
                assertTrue(o.piecesEn.all { it.isNotBlank() } && o.piecesDe.all { it.isNotBlank() })
                assertEquals(3, o.colors.size)
                assertTrue(o.colors.all { c -> c in allowed })
            }
        }
        assertEquals(lookOutfits(""), lookOutfits("neutral"))
        assertTrue(lookOutfits("warm").first().colors.first().hex != lookOutfits("cool").first().colors.first().hex)
        assertEquals(listOf("everyday", "work", "evening", "weekend", "date", "active"), lookOutfits("warm").map { it.id })
    }

    // ---- hair ------------------------------------------------------------

    @Test
    fun hairCatalogMatchingAndNameLookup() {
        assertEquals(20, LOOK_HAIR_STYLES.size)
        assertEquals(20, LOOK_HAIR_STYLES.map { it.id }.distinct().size)
        LOOK_HAIR_STYLES.forEach { s ->
            assertTrue(s.nameEn.isNotBlank() && s.nameDe.isNotBlank())
            assertTrue(s.descEn.isNotBlank() && s.descDe.isNotBlank())
            assertTrue(s.barberEn.isNotBlank() && s.barberDe.isNotBlank())
            assertTrue(s.careEn.isNotBlank() && s.careDe.isNotBlank())
            assertTrue(s.glyph.isNotBlank())
            assertTrue(s.faceShapes.isNotEmpty())
            assertTrue(s.textures.isNotEmpty())
            assertTrue(s.length in LOOK_HAIR_LENGTHS)
            assertTrue(s.effort in LOOK_HAIR_EFFORTS)
            assertTrue(s.vibes.isNotEmpty())
            assertEquals(s.nameDe, s.displayName(true))
            assertEquals(s.barberEn, s.barberText(false))
            assertEquals(s.careEn, s.careText(false))
            assertEquals(s.descDe, s.description(true))
            // English and German instructions differ so a swapped pair is caught.
            assertTrue("barber text ${s.id}", s.barberEn != s.barberDe)
            assertTrue("care text ${s.id}", s.careEn != s.careDe)
        }
        val crop = hairStyleById("textured_crop")!!
        assertTrue(crop.barberEn.contains("Short on the sides"))
        assertTrue(crop.barberDe.contains("Kurz an den Seiten"))
        assertTrue(crop.careEn.contains("Matte Paste"))
        assertTrue(crop.careDe.contains("Matte Paste"))
        assertTrue(crop.careEn.contains("sea-salt spray") && crop.careDe.contains("Meersalz-Spray"))

        val empty = matchHairStyles(LookProfile())
        assertEquals(20, empty.size)
        assertTrue(empty.all { it.score == 48 && it.reasons.isEmpty() })
        assertEquals("textured_crop", empty.first().style.id)

        val p = LookProfile(
            faceShape = "round", hairTexture = "curly", hairLength = "short", hairEffort = "low", styleGoal = "clean"
        )
        val matches = matchHairStyles(p)
        assertEquals(20, matches.size)
        assertEquals(matches.map { it.score }.sortedDescending(), matches.map { it.score })
        val top = matches.first()
        assertEquals("textured_crop", top.style.id)
        assertEquals(98, top.score)
        assertEquals(setOf("face", "texture", "length", "effort", "goal"), top.reasons.toSet())
        val bob = matches.first { it.style.id == "bob" }
        assertEquals(43, bob.score) // avoids round (-22), texture mismatch (+3), short (+12), low-effort penalty (-6), goal match (+8)
        assertEquals("slick_back", matches.last().style.id)
        assertEquals(30, matches.last().score)
        assertTrue(matches.all { it.score in 25..98 })
        assertEquals(3, matchHairStyles(p, limit = 3).size)
        assertEquals(0, matchHairStyles(p, limit = 0).size)
        // Unknown profile values are cleaned and do not change the base score.
        assertEquals(48, matchHairStyles(LookProfile(faceShape = "weird", hairTexture = "weird")).first().score)
        assertEquals("buzz_cut", hairStyleById("buzz_cut")?.id)
        assertNull(hairStyleById("unknown"))

        val named = matchHairNames(listOf("Textured Crop", "textured crop", "Fade", "Buzz Cut", "Seitenscheitel", "Unbekannt", ""))
        assertEquals(listOf("textured_crop", "taper_fade", "buzz_cut", "side_part"), named.map { it.id })
        assertTrue(matchHairNames(emptyList()).isEmpty())
    }

    // ---- palettes, rules and localization helpers ------------------------

    @Test
    fun palettesCoverUndertonesAndAreLocalized() {
        for (u in listOf("warm", "cool", "olive", "neutral")) {
            val p = lookPalette(u)
            assertEquals(u, p.undertone)
            assertTrue(p.base.isNotEmpty() && p.accent.isNotEmpty() && p.avoid.isNotEmpty())
            assertTrue(p.ruleEn.isNotBlank() && p.ruleDe.isNotBlank() && p.ruleDe != p.ruleEn)
            assertEquals(p.ruleDe, p.rule(true))
            (p.base + p.accent + p.avoid).forEach { sw ->
                assertTrue(sw.name(false).isNotBlank() && sw.name(true).isNotBlank())
                assertEquals(sw.nameDe, sw.name(true))
                assertEquals(0xFFL, (sw.hex shr 24) and 0xFFL)
                assertTrue(java.lang.Long.toHexString(sw.hex).length in 7..8)
            }
        }
        val warm = lookPalette("warm")
        // The warm rule names the same avoid colours as the swatch list (no unrelated "black").
        assertTrue(warm.ruleDe.contains("Kaltgrau") && warm.ruleDe.contains("Eisblau") && warm.ruleDe.contains("Neon"))
        assertFalse(warm.ruleDe.contains("Schwarz"))
        assertEquals(listOf("Creme", "Camel", "Schokobraun", "Oliv"), warm.base.map { it.nameDe })
        assertEquals("Terrakotta", warm.accent.first().nameDe)
        assertEquals("neutral", lookPalette("").undertone)
        assertEquals("neutral", lookPalette("purple").undertone)
        assertEquals(lookPalette("neutral"), lookPalette(""))
    }

    @Test
    fun styleRulesAdaptToGlassesBeardAndFaceShape() {
        val base = lookStyleRules(LookProfile())
        assertEquals(listOf("fit", "contrast", "details"), base.map { it.id })
        val roundGlassesBeard = LookProfile(faceShape = "round", glasses = true, beard = "short")
        val full = lookStyleRules(roundGlassesBeard)
        assertEquals(listOf("fit", "contrast", "glasses", "beard", "details"), full.map { it.id })
        val beardRule = full.first { it.id == "beard" }
        assertTrue(beardRule.textDe.contains("Kinnbart"))
        assertTrue(beardRule.textEn.contains("goatee"))
        assertEquals("Bartform", beardRule.title(true))
        assertEquals("Beard shape", beardRule.title(false))
        assertEquals(beardRule.titleDe, beardRule.title(true))
        val glassesRule = full.first { it.id == "glasses" }
        assertTrue(glassesRule.textDe.contains("Eckige"))
        assertEquals("Brille für dein Gesicht", glassesRule.title(true))
        // No beard rule for "none" / "unsure", no glasses rule without glasses.
        assertTrue(lookStyleRules(LookProfile(beard = "none", glasses = false)).none { it.id == "beard" || it.id == "glasses" })
        assertTrue(lookStyleRules(LookProfile(beard = "unsure", glasses = true)).none { it.id == "beard" })
        assertTrue(lookStyleRules(LookProfile(glasses = true)).any { it.id == "glasses" })
    }

    @Test
    fun measurementValueMapsAllKeys() {
        val m = Measurement(id = 1, date = "2026-12-30", ts = 1, waistCm = 80.0, hipCm = 95.0, chestCm = 100.0, neckCm = 37.0, armCm = 33.0)
        assertEquals(80.0, measurementValue(m, "waist"), 0.0)
        assertEquals(95.0, measurementValue(m, "hip"), 0.0)
        assertEquals(100.0, measurementValue(m, "chest"), 0.0)
        assertEquals(37.0, measurementValue(m, "neck"), 0.0)
        assertEquals(33.0, measurementValue(m, "arm"), 0.0)
        assertEquals(0.0, measurementValue(m, "unknown"), 0.0)
        assertEquals(setOf("am_spf"), lookHabitsDoneOn(mapOf("2026-12-30" to setOf("am_spf")), today))
        assertTrue(lookHabitsDoneOn(emptyMap(), today).isEmpty())
    }

    @Test
    fun habitSetDoneIsExplicitIdempotentAndPersists() {
        var map = LookHabitStore.setDone(tokens, today, "am_spf", true)
        assertEquals(setOf("am_spf"), map[today.toString()])
        assertEquals(map, LookHabitStore.load(tokens))
        // Setting the same state again keeps the stored data unchanged.
        assertEquals(map, LookHabitStore.setDone(tokens, today, "am_spf", true))
        map = LookHabitStore.setDone(tokens, today, "gr_teeth", true)
        assertEquals(setOf("am_spf", "gr_teeth"), map[today.toString()])
        map = LookHabitStore.setDone(tokens, today, "am_spf", false)
        assertEquals(setOf("gr_teeth"), map[today.toString()])
        assertEquals(map, LookHabitStore.load(tokens))
        map = LookHabitStore.setDone(tokens, today, "gr_teeth", false)
        assertTrue(map.isEmpty())
        assertTrue(LookHabitStore.load(tokens).isEmpty())
    }

    // ---- backup/wipe cleanup --------------------------------------------

    @Test
    fun wipeAllAndReplaceRestoreRemoveAppearancePhotos() = runBlocking<Unit> {
        val dir = LookPhotos.dir(ctx).apply { mkdirs() }
        val f = File(dir, "face_wipe.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertTrue(f.exists())
        Backup.wipeAll(ctx)
        assertFalse(f.exists())
        assertFalse(dir.exists())

        // Replace restore drops local look photos (they are never part of a backup); merge keeps them.
        val backup = File(ctx.cacheDir, "look_backup.json")
        Backup.exportJson(ctx, Uri.fromFile(backup))
        dir.mkdirs()
        val local = File(dir, "face_local.jpg").apply { writeBytes(byteArrayOf(4, 5)) }
        Backup.restoreJson(ctx, Uri.fromFile(backup), replace = false)
        assertTrue(local.exists())
        Backup.restoreJson(ctx, Uri.fromFile(backup), replace = true)
        assertFalse(local.exists())
        assertFalse(dir.exists())
        backup.delete()
    }

    // ---- hair try-ons and mog persistence --------------------------------

    @Test
    fun tryOnStoreKeepsNewestSixValidatesAndRemoves() {
        val tokens = Tokens(ctx)
        val entries = (1..7).map { i ->
            LookTryOn("t$i", if (i % 2 == 0) "buzz_cut" else "textured_crop", i.toLong() * 1000, "/tmp/t$i.jpg")
        }
        entries.forEach { LookTryOnStore.add(tokens, it) }
        val list = LookTryOnStore.load(tokens)
        assertEquals(LookTryOnStore.MAX, list.size)
        assertEquals(listOf("t7", "t6", "t5", "t4", "t3", "t2"), list.map { it.id })
        // Unknown style or a blank path is ignored and never drops a valid entry.
        assertEquals(list, LookTryOnStore.add(tokens, LookTryOn("bad", "not_a_style", 99_000, "/tmp/bad.jpg")).list)
        assertTrue(LookTryOnStore.add(tokens, LookTryOn("bad2", "buzz_cut", 99_000, " ")).dropped.isEmpty())
        assertEquals(list, LookTryOnStore.load(tokens))

        val (next, removed) = LookTryOnStore.remove(tokens, "t7")
        assertEquals("t7", removed?.id)
        assertEquals(5, next.size)
        assertEquals(next, LookTryOnStore.load(tokens))
        LookTryOnStore.clear(tokens)
        assertTrue(LookTryOnStore.load(tokens).isEmpty())
    }

    @Test
    fun analysisStoreRoundTripsMogAndKeepsOlderEntriesReadable() {
        val tokens = Tokens(ctx)
        val dir = LookPhotos.dir(ctx).apply { mkdirs() }
        val front = File(dir, "face_mog.jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        val a = LookAnalysis(
            id = "mog1", createdTs = 5, date = "2026-12-30", frontPath = front.absolutePath,
            scores = LookScores(50, 48, 45, 42, 55, 50, 44, 46), mogScore = 4.3,
            mogText = "Ehrlich: Haut und Bart sind die Baustellen."
        )
        LookAnalysisStore.add(tokens, a)
        val loaded = LookAnalysisStore.load(tokens).single()
        assertEquals(4.3, loaded.mogScore!!, 0.0001)
        assertEquals("Ehrlich: Haut und Bart sind die Baustellen.", loaded.mogText)

        // Older entries without a mog value stay readable and do not invent one.
        val plain = a.copy(id = "old", createdTs = 1, mogScore = null, mogText = "")
        LookAnalysisStore.add(tokens, plain)
        val old = LookAnalysisStore.load(tokens).first { it.id == "old" }
        assertNull(old.mogScore)
        assertEquals("", old.mogText)
    }

    @Test
    fun cleanupKeepsTryOnPhotosAndRemovesThemAfterDelete() {
        val tokens = Tokens(ctx)
        val dir = LookPhotos.dir(ctx).apply { mkdirs() }
        val img = File(dir, "tryon_keep.jpg").apply { writeBytes(byteArrayOf(9, 8)) }
        val orphan = File(dir, "tryon_orphan.jpg").apply { writeBytes(byteArrayOf(7)) }
        LookTryOnStore.add(tokens, LookTryOn("t1", "buzz_cut", 1, img.absolutePath))
        LookPhotos.cleanup(ctx, tokens)
        assertTrue(img.exists())
        assertFalse(orphan.exists())
        LookTryOnStore.remove(tokens, "t1")
        LookPhotos.cleanup(ctx, tokens)
        assertFalse(img.exists())
    }

    @Test
    fun forecastStoreKeepsNewestSixValidatesAndRemoves() {
        val tokens = Tokens(ctx)
        val entries = (1..7).map { i ->
            LookForecast(
                "f$i", kind = if (i % 2 == 0) "face" else "body", months = if (i % 2 == 0) 6 else 3,
                goal = if (i % 2 == 0) "routine" else "muscle", createdTs = i.toLong() * 1000,
                path = "/tmp/f$i.jpg", note = "Plan $i", summary = "Ehrlich $i", sourcePath = "/tmp/f${i}_src.jpg"
            )
        }
        entries.forEach { LookForecastStore.add(tokens, it) }
        val list = LookForecastStore.load(tokens)
        assertEquals(LookForecastStore.MAX, list.size)
        assertEquals(listOf("f7", "f6", "f5", "f4", "f3", "f2"), list.map { it.id })
        val face = list.first { it.id == "f6" }
        assertEquals("face", face.kind); assertEquals(6, face.months); assertEquals("routine", face.goal)
        assertEquals("Plan 6", face.note); assertEquals("Ehrlich 6", face.summary)
        assertEquals("/tmp/f6_src.jpg", face.sourcePath)
        // Invalid entries are ignored and never drop a valid one.
        assertEquals(list, LookForecastStore.add(tokens, LookForecast("bad2", "legs", 6, "routine", 99_000, "/tmp/bad.jpg")).list)
        assertEquals(list, LookForecastStore.add(tokens, LookForecast("bad3", "face", 25, "routine", 99_000, "/tmp/bad.jpg")).list)
        assertEquals(list, LookForecastStore.add(tokens, LookForecast("bad4", "face", 6, "muscle", 99_000, "/tmp/bad.jpg")).list)
        assertEquals(list, LookForecastStore.add(tokens, LookForecast("bad5", "face", 6, "routine", 99_000, " ")).list)
        assertEquals(list, LookForecastStore.load(tokens))
        val (next, removed) = LookForecastStore.remove(tokens, "f7")
        assertEquals("f7", removed?.id)
        assertEquals(5, next.size)
        assertEquals(next, LookForecastStore.load(tokens))
        LookForecastStore.clear(tokens)
        assertTrue(LookForecastStore.load(tokens).isEmpty())
    }

    @Test
    fun cleanupAlwaysKeepsTheSavedDraftAndForecasts() {
        val tokens = Tokens(ctx)
        val dir = LookPhotos.dir(ctx).apply { mkdirs() }
        val draftFront = File(dir, "face_draft_front.jpg").apply { writeBytes(byteArrayOf(1)) }
        val draftSide = File(dir, "face_draft_side.jpg").apply { writeBytes(byteArrayOf(2)) }
        val tryOn = File(dir, "tryon_keep.jpg").apply { writeBytes(byteArrayOf(3)) }
        val forecast = File(dir, "forecast_keep.jpg").apply { writeBytes(byteArrayOf(4)) }
        val forecastSrc = File(dir, "forecast_src_keep.jpg").apply { writeBytes(byteArrayOf(6)) }
        val orphan = File(dir, "orphan.jpg").apply { writeBytes(byteArrayOf(5)) }
        LookDraftStore.save(tokens, LookDraft(draftFront.absolutePath, draftSide.absolutePath))
        LookTryOnStore.add(tokens, LookTryOn("t1", "buzz_cut", 1, tryOn.absolutePath))
        LookForecastStore.add(
            tokens, LookForecast("f1", "face", 6, "routine", 2, forecast.absolutePath, sourcePath = forecastSrc.absolutePath)
        )
        // No keepExtra: the saved draft and previews (incl. before-photo copies) are protected by the cleanup itself.
        assertEquals(1, LookPhotos.cleanup(ctx, tokens))
        assertTrue(draftFront.exists()); assertTrue(draftSide.exists())
        assertTrue(tryOn.exists()); assertTrue(forecast.exists()); assertTrue(forecastSrc.exists())
        assertFalse(orphan.exists())
        // Deleting a try-on triggers a cleanup: the open draft must survive (regression).
        LookTryOnStore.remove(tokens, "t1")
        LookPhotos.cleanup(ctx, tokens)
        assertTrue(draftFront.exists()); assertTrue(draftSide.exists())
        assertFalse(tryOn.exists()); assertTrue(forecast.exists()); assertTrue(forecastSrc.exists())
        // Clearing the draft releases its photos; previews stay until they are deleted.
        LookDraftStore.clear(tokens)
        LookPhotos.cleanup(ctx, tokens)
        assertFalse(draftFront.exists()); assertFalse(draftSide.exists()); assertTrue(forecast.exists()); assertTrue(forecastSrc.exists())
        LookForecastStore.clear(tokens)
        LookPhotos.cleanup(ctx, tokens)
        assertFalse(forecast.exists()); assertFalse(forecastSrc.exists())
    }

    // ---- physique check & detailed visual descriptions --------------------

    @Test
    fun physiqueScoresWeightPartsAndOverall() {
        val s = PhysiqueScores(80, 70, 60, 50, 90, 40, 80, 70)
        assertEquals(listOf("muscle", "definition", "shoulders", "chest", "arms", "core", "legs", "posture"), s.parts().map { it.id })
        assertEquals(listOf(80, 70, 60, 50, 90, 40, 80, 70), s.parts().map { it.value })
        // 80*20 + 70*18 + 60*14 + 50*10 + 90*10 + 40*12 + 80*8 + 70*8 = 6780 -> 68
        assertEquals(68, s.overall)
        assertEquals(0, PhysiqueScores().overall)
        assertEquals(100, PhysiqueScores(120, 100, 100, 100, 100, 100, 100, 100).overall)
    }

    @Test
    fun physiqueStoreRoundTripsKeepsNewestEightAndRemoves() {
        val base = PhysiqueAnalysis(
            id = "p0", createdTs = 1, date = today.toString(), photoPath = "/tmp/p.jpg",
            scores = PhysiqueScores(50, 40, 55, 45, 48, 42, 50, 60), rating = 4.6, ratingText = "Ehrlich.",
            summary = "Solide.", strengths = listOf("Haltung"),
            tips = listOf(LookTip("training", "Klimmzüge", "Zweimal pro Woche", 1)),
            visualDescription = "Frontale Aufnahme in Jacke, runde Schultern."
        )
        val added = LookPhysiqueStore.add(tokens, base)
        assertEquals(listOf(base), added.list)
        assertTrue(added.dropped.isEmpty())
        assertEquals(listOf(base), LookPhysiqueStore.load(tokens))
        for (i in 1..9) LookPhysiqueStore.add(tokens, base.copy(id = "p$i", createdTs = (i + 1).toLong()))
        val loaded = LookPhysiqueStore.load(tokens)
        assertEquals(LookPhysiqueStore.MAX, loaded.size)
        assertEquals("p9", loaded.first().id)
        assertTrue(loaded.none { it.id == "p0" })

        // Entries without rating, tips or description stay readable and do not invent values.
        val plain = base.copy(
            id = "old", createdTs = 100, rating = null, ratingText = "", tips = emptyList(),
            strengths = emptyList(), visualDescription = "", summary = ""
        )
        LookPhysiqueStore.add(tokens, plain)
        val old = LookPhysiqueStore.load(tokens).first { it.id == "old" }
        assertNull(old.rating)
        assertEquals("", old.ratingText)
        assertTrue(old.tips.isEmpty())
        assertEquals("", old.visualDescription)

        val (next, removed) = LookPhysiqueStore.remove(tokens, "old")
        assertEquals("old", removed?.id)
        assertTrue(next.none { it.id == "old" })
        assertNull(LookPhysiqueStore.remove(tokens, "missing").second)
        LookPhysiqueStore.clear(tokens)
        assertTrue(LookPhysiqueStore.load(tokens).isEmpty())
        assertNull(tokens.str(LookPhysiqueStore.KEY))
    }

    @Test
    fun analysisStoreKeepsDetailedVisualDescriptionAndOlderEntriesReadable() {
        val a = analysis("desc1", 50).copy(
            visualDescription = "Detaillierte Beschreibung: kurze Haare, leichter Bart, Rötung an den Wangen."
        )
        LookAnalysisStore.add(tokens, a)
        val loaded = LookAnalysisStore.load(tokens).single()
        assertEquals("Detaillierte Beschreibung: kurze Haare, leichter Bart, Rötung an den Wangen.", loaded.visualDescription)
        val plain = analysis("desc_old", 10).copy(visualDescription = "")
        LookAnalysisStore.add(tokens, plain)
        assertEquals("", LookAnalysisStore.load(tokens).first { it.id == "desc_old" }.visualDescription)
    }

    @Test
    fun lookCheckContextLinesIncludeProfileFaceAndPhysiqueBounded() {
        assertTrue(lookCheckContextLines(LookProfile(), null, null).isEmpty())
        val profile = LookProfile(
            faceShape = "oval", skinType = "oily", concerns = listOf("blemishes"), hairTexture = "curly", hairLength = "short",
            beard = "short", glasses = true, notes = "mag schlichte Kleidung"
        )
        val face = analysis("f1", 10, scores = LookScores(70, 60, 80, 50, 90, 60, 70, 80)).copy(
            mogScore = 6.4, mogText = "Solide Ausstrahlung.",
            visualDescription = "Kurze dunkle Haare, " + "x".repeat(5000)
        )
        val phys = PhysiqueAnalysis(
            id = "p1", createdTs = 20, date = today.toString(), photoPath = "/tmp/p.jpg",
            scores = PhysiqueScores(60, 55, 50, 45, 40, 65, 50, 70), rating = 5.2, ratingText = "Athletisch mit Luft nach oben.",
            summary = "Solide Basis.", strengths = listOf("Schultern"),
            tips = listOf(LookTip("muscle", "Progressive Überlastung", "Mehr Wiederholungen.", 1)),
            visualDescription = "Frontale Aufnahme, " + "y".repeat(5000)
        )
        val lines = lookCheckContextLines(profile, face, phys)
        val text = lines.joinToString("\n")
        assertTrue(text.contains("face shape oval"))
        assertTrue(text.contains("skin concerns blemishes"))
        assertTrue(text.contains("hair curly, short"))
        assertTrue(text.contains("glasses"))
        assertTrue(text.contains("face check (AI photo estimate, ${today}): overall 70/100"))
        assertTrue(text.contains("mog rating: 6.4/10 — Solide Ausstrahlung."))
        assertTrue(text.contains("face visual description: Kurze dunkle Haare,"))
        assertTrue(text.contains("physique check (AI photo estimate, ${today}): overall 55/100"))
        assertTrue(text.contains("physique rating: 5.2/10 — Athletisch mit Luft nach oben."))
        assertTrue(text.contains("Progressive Überlastung: Mehr Wiederholungen."))
        assertTrue(lines.first { it.startsWith("face visual description:") }.length <= "face visual description: ".length + 800)
        assertTrue(lines.first { it.startsWith("physique visual description:") }.length <= "physique visual description: ".length + 800)
        // Without checks only the profile line is present.
        val onlyProfile = lookCheckContextLines(profile, null, null)
        assertEquals(1, onlyProfile.size)
        assertTrue(onlyProfile.single().startsWith("look profile:"))
    }

    @Test
    fun progressPhotoUpdateChangesDateAndNoteAndValidates() = runBlocking {
        val dao = AppDb.get(ctx).dao()
        dao.clearProgressPhotos()
        dao.addProgressPhoto(ProgressPhoto(date = "2026-12-20", ts = 1234L, path = "/tmp/pp-update.jpg", note = "alt"))
        val photo = dao.allProgressPhotos().single()
        val updated = ProgressPhotos.update(ctx, photo, "2026-12-15", "  Neues Licht  ", today)
        assertNotNull(updated)
        assertEquals("2026-12-15", updated!!.date)
        assertEquals("Neues Licht", updated.note)
        assertEquals(1234L, updated.ts)
        assertEquals(photo.path, updated.path)
        val stored = dao.allProgressPhotos().single()
        assertEquals("2026-12-15", stored.date)
        assertEquals("Neues Licht", stored.note)
        // Future dates, garbage and unknown ids leave the row untouched.
        assertNull(ProgressPhotos.update(ctx, stored, "2026-12-31", "x", today))
        assertNull(ProgressPhotos.update(ctx, stored, "morgen", "x", today))
        assertNull(ProgressPhotos.update(ctx, stored.copy(id = 999), "2026-12-14", "x", today))
        assertEquals("Neues Licht", dao.allProgressPhotos().single().note)
        // Notes are trimmed and bounded.
        val long = ProgressPhotos.update(ctx, stored, "2026-12-14", "  " + "n".repeat(500), today)
        assertEquals("2026-12-14", long!!.date)
        assertEquals(ProgressPhotos.MAX_NOTE, long.note.length)
        dao.clearProgressPhotos()
    }

    @Test
    fun adviceSourceKeyTracksPhysiqueForStyle() {
        val a = analysis("a1", 10)
        val base = lookAdviceSourceKey("style", LookProfile(undertone = "warm"), a)
        val physique = PhysiqueAnalysis(
            id = "p1", createdTs = 20, date = today.toString(), photoPath = "/tmp/p.jpg",
            scores = PhysiqueScores(50, 40, 55, 45, 48, 42, 50, 60), rating = 4.6, summary = "Solide."
        )
        val withCheck = lookAdviceSourceKey("style", LookProfile(undertone = "warm"), a, physique)
        assertNotEquals(base, withCheck)
        assertEquals(withCheck, lookAdviceSourceKey("style", LookProfile(undertone = "warm"), a, physique.copy()))
        assertNotEquals(withCheck, lookAdviceSourceKey("style", LookProfile(undertone = "warm"), a, physique.copy(id = "p2", createdTs = 21)))
    }

    @Test
    fun lookChatStoreRoundTripsFiltersErrorsAndLimits() {
        val saved = LookAiChatStore.save(
            tokens, listOf(
                LookAiMessage("user", "Hallo"),
                LookAiMessage("assistant", "Fehler", error = true),
                LookAiMessage(
                    "assistant", "Antwort", changes = listOf("Profil aktualisiert"),
                    followups = listOf("Und jetzt?", "Noch was?")
                )
            )
        )
        assertEquals(2, saved.size)
        val loaded = LookAiChatStore.load(tokens)
        assertEquals(2, loaded.size)
        assertEquals("Hallo", loaded[0].text)
        assertEquals(listOf("Profil aktualisiert"), loaded[1].changes)
        assertEquals(listOf("Und jetzt?", "Noch was?"), loaded[1].followups)
        assertFalse(loaded.any { it.error })
        val many = (1..40).map { LookAiMessage("user", "m$it") }
        assertEquals(LookAiChatStore.MAX, LookAiChatStore.save(tokens, many).size)
        assertEquals("m40", LookAiChatStore.load(tokens).last().text)
        tokens.put(LookAiChatStore.KEY, "{kaputt")
        assertTrue(LookAiChatStore.load(tokens).isEmpty())
        LookAiChatStore.clear(tokens)
        assertTrue(LookAiChatStore.load(tokens).isEmpty())
    }

    @Test
    fun profileCompletenessCountsNineFields() {
        assertEquals(0, lookProfileCompleteness(LookProfile()))
        assertEquals(33, lookProfileCompleteness(LookProfile(faceShape = "oval", hairLength = "short", beard = "none")))
        val full = LookProfile(
            faceShape = "oval", skinType = "dry", concerns = listOf("redness"), hairTexture = "wavy",
            hairLength = "short", hairEffort = "low", styleGoal = "clean", undertone = "warm", beard = "none"
        )
        assertEquals(100, lookProfileCompleteness(full))
    }

    @Test
    fun routineStreakCountsCompleteDaysAndSurvivesOpenToday() {
        val profile = LookProfile()
        val ids = skinRoutine(profile).map { it.id }.toSet()
        val openToday = mapOf(
            today.toString() to (ids - "pm_moist"),
            today.minusDays(1).toString() to ids,
            today.minusDays(2).toString() to ids,
            today.minusDays(3).toString() to (ids - "am_spf")
        )
        assertEquals(2, lookRoutineStreak(openToday, profile, today))
        val completeToday = openToday + (today.toString() to ids)
        assertEquals(3, lookRoutineStreak(completeToday, profile, today))
        assertEquals(0, lookRoutineStreak(emptyMap(), profile, today))
    }
}
