package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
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
            LookAdvice("hair", "Hair headline", listOf("Cut", "Style", "Cut"), listOf("Avoid"), 2)
        )
        LookAdviceStore.save(tokens, LookAdvice("skin", "Skin headline", listOf("SPF"), emptyList(), 3))
        assertEquals(setOf("hair"), saved.keys)
        val loaded = LookAdviceStore.load(tokens)
        assertEquals(setOf("hair", "skin"), loaded.keys)
        assertEquals("Hair headline", loaded.getValue("hair").headline)
        assertEquals(listOf("Cut", "Style"), loaded.getValue("hair").points)
        assertEquals(2L, loaded.getValue("hair").createdTs)
        assertEquals("skin", loaded.getValue("skin").kind)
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
        }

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
}
