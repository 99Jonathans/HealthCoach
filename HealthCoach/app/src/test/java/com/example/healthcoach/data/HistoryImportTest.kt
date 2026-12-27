package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** History file import: local parsers, AI answer parsing, overlap detection and keep/replace writing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class HistoryImportTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
    }

    private fun food(date: String, meal: String, text: String, kcal: Int, id: Long = 0) =
        Food(id = id, date = date, text = text, kcal = kcal.toDouble(), protein = 10.0, carbs = 50.0, fat = 5.0, meal = meal, grams = 100)

    private fun noon(date: String): Long =
        LocalDate.parse(date).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun workout(
        date: String, name: String, id: Long = 0, startTs: Long = noon(date),
        duration: Int = 45, description: String = ""
    ) = Workout(
        id = id, date = date, startTs = startTs, name = name, type = "WeightTraining",
        durationMin = duration, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = description
    )

    @Test
    fun localParsersReadKnownFilesAndFlagUnknownText() {
        val day = "2026-12-15"
        val foodCsv = "Date,Meal,Food,Kcal,Protein,Carbs,Fat\n$day,Breakfast,Haferflocken,300,10,54,6\n"
        val f = HistoryImport.parseText(ctx, "food.csv", foodCsv)
        assertEquals(1, f.entries.size)
        assertFalse(f.needsAi)
        assertEquals(ctx.getString(R.string.import_note_food, "food.csv", 1), f.note)
        assertEquals("Haferflocken", (f.entries.single() as HistoryImport.Entry.FoodEntry).food.text)

        val workoutCsv = "Date,Name,Duration,Description\n$day,Push day,45,Bench Press: 80x8\n"
        val w = HistoryImport.parseText(ctx, "w.csv", workoutCsv)
        assertEquals(1, w.entries.size)
        assertFalse(w.needsAi)
        assertEquals("Push day", (w.entries.single() as HistoryImport.Entry.WorkoutEntry).workout.name)

        val json = """[{"name":"Push day","date":"$day","durationMin":45}]"""
        val j = HistoryImport.parseText(ctx, "lift.json", json)
        assertEquals(1, j.entries.size)
        assertFalse(j.needsAi)

        val plain = "Push day\n$day\nBench Press: 80x8\nSquat: 100x5"
        val p = HistoryImport.parseText(ctx, "note.txt", plain)
        assertEquals(1, p.entries.size)
        assertFalse(p.needsAi)

        val free = HistoryImport.parseText(ctx, "diary.txt", "Gestern hatte ich zwei Eier zum Frühstück und war danach im Fitnessstudio.")
        assertTrue(free.entries.isEmpty())
        assertTrue(free.needsAi)

        // A recognised food table without nutrients is explained and never sent to the AI.
        val servings = "Day,Time,Group,Food Name,Amount,Category\n" +
            "2026-08-16,8:30 AM,Breakfast,\"Bagel, plain\",2.00 bagel,Baked Products\n"
        val s = HistoryImport.parseText(ctx, "servings.csv", servings)
        assertTrue(s.entries.isEmpty())
        assertFalse(s.needsAi)
        assertEquals(
            ctx.getString(R.string.import_note_failed, "servings.csv", ctx.getString(R.string.data_food_csv_no_nutrition)),
            s.note
        )
    }

    @Test
    fun aiAnswerIsParsedTolerantlyWithStableIds() {
        val today = LocalDate.of(2026, 12, 26)
        val raw = "```json\n[" +
            """{"type":"food","date":"2026-12-15","meal":"Frühstück","name":"Haferflocken","grams":80,"kcal":300,"protein":10,"carbs":54,"fat":6,"fiber":8,"sugar":1,"sodium":5},""" +
            """{"type":"workout","date":"15.12.2026","name":"Push day","durationMin":60,"kcal":400,"exercises":[{"name":"Bench Press","sets":[{"weight":80,"reps":8},{"weight":80,"reps":8}]}]},""" +
            """{"type":"food","date":"2026-12-15","name":"Water","kcal":0},""" +
            """{"type":"food","date":"2099-01-01","name":"Future","kcal":100},""" +
            """{"type":"food","date":"2026-12-15","name":"Apple","kcal":-5,"protein":999}""" +
            "]\n```"
        val entries = HistoryImport.parseAiAnswer(raw, "diary.txt", today)
        assertEquals(3, entries.size)

        val foods = entries.filterIsInstance<HistoryImport.Entry.FoodEntry>().map { it.food }
        val oats = foods.first { it.text == "Haferflocken" }
        assertEquals("2026-12-15", oats.date)
        assertEquals("breakfast", oats.meal)
        assertEquals(300.0, oats.kcal, 0.001)
        assertEquals(10.0, oats.protein, 0.001)
        assertEquals(54.0, oats.carbs, 0.001)
        assertEquals(6.0, oats.fat, 0.001)
        assertEquals(8.0, oats.fiber, 0.001)
        assertEquals(1.0, oats.sugar, 0.001)
        assertEquals(5.0, oats.sodium, 0.001)
        assertEquals(80, oats.grams)
        assertFalse(oats.planned)
        val apple = foods.first { it.text == "Apple" }
        assertEquals(0.0, apple.kcal, 0.001)
        assertEquals(500.0, apple.protein, 0.001)

        val w = entries.filterIsInstance<HistoryImport.Entry.WorkoutEntry>().single().workout
        assertEquals("Push day", w.name)
        assertEquals("2026-12-15", w.date)
        assertEquals(60, w.durationMin)
        assertEquals(400.0, w.kcal, 0.0)
        assertEquals(HistoryImport.WORKOUT_SOURCE_AI, w.source)
        assertTrue(w.description.contains("Bench Press: 80x8, 80x8"))

        // Same file name and answer -> identical ids, so a second import is detected as the same entry.
        assertEquals(entries.map { it.id }, HistoryImport.parseAiAnswer(raw, "diary.txt", today).map { it.id })
        // Separate id range from auto ids and CSV/JSON/AI-chat ids.
        assertTrue(entries.all { it.id >= (1L shl 43) })

        val wrapped = HistoryImport.parseAiAnswer(
            """{"items":[{"type":"food","date":"2026-12-15","name":"Toast","kcal":120}]}""", "x.txt", today
        )
        assertEquals(1, wrapped.size)
        assertTrue(HistoryImport.parseAiAnswer("Sorry, I cannot read this.", "x.txt", today).isEmpty())
        assertTrue(HistoryImport.parseAiAnswer("[]", "x.txt", today).isEmpty())
    }

    @Test
    fun reviewFindsOverlapsAndSkipsDuplicates() {
        val day = "2026-12-15"
        val existingFoods = listOf(food(day, "breakfast", "Haferflocken", 300, id = 10))
        val existingWorkouts = listOf(workout(day, "Push Day", id = 20))
        val file1 = HistoryImport.ParsedFile(
            "file1.csv",
            listOf(
                HistoryImport.Entry.FoodEntry(food(day, "breakfast", " haferflocken ", 350, id = 101)),
                HistoryImport.Entry.FoodEntry(food(day, "lunch", "Haferflocken", 350, id = 102)),
                HistoryImport.Entry.FoodEntry(food("2026-12-16", "lunch", "Reis", 400, id = 103)),
                HistoryImport.Entry.WorkoutEntry(
                    workout(day, "Push day", id = 104, startTs = existingWorkouts[0].startTs + 5 * 60_000L, duration = 60)
                ),
                HistoryImport.Entry.WorkoutEntry(workout("2026-12-14", "Legs", id = 105))
            ),
            "n"
        )
        val file2 = HistoryImport.ParsedFile(
            "file2.txt",
            listOf(HistoryImport.Entry.FoodEntry(food(day, "lunch", "Haferflocken", 400, id = 201))),
            "n", viaAi = true
        )
        val again = HistoryImport.ParsedFile(
            "file1.csv",
            listOf(HistoryImport.Entry.FoodEntry(food("2026-12-16", "lunch", "Reis", 400, id = 103))),
            "n"
        )
        val review = HistoryImport.review(listOf(file1, file2, again), existingFoods, existingWorkouts)
        assertEquals(5, review.items.size)
        assertEquals(2, review.duplicates)
        assertEquals(2, review.conflicts.size)
        assertEquals(3, review.fresh.size)

        val fc = review.conflicts.first { it.entry is HistoryImport.Entry.FoodEntry }
        assertEquals(listOf(10L), fc.conflict!!.existing.map { it.id })
        assertFalse(fc.conflict!!.sameId)

        val wc = review.conflicts.first { it.entry is HistoryImport.Entry.WorkoutEntry }
        assertEquals(listOf(20L), wc.conflict!!.existing.map { it.id })

        // Same stable id counts as the same entry, even when the values changed.
        val sameId = HistoryImport.review(
            listOf(
                HistoryImport.ParsedFile(
                    "file1.csv",
                    listOf(HistoryImport.Entry.FoodEntry(food(day, "breakfast", "Haferflocken", 380, id = 10)))
                )
            ),
            existingFoods, existingWorkouts
        )
        assertTrue(sameId.items.single().conflict!!.sameId)

        // Two identical foods inside one file stay separate entries; the same file picked twice is deduped.
        val repeated = HistoryImport.ParsedFile(
            "day.csv",
            listOf(
                HistoryImport.Entry.FoodEntry(food(day, "lunch", "Apfel", 80, id = 301)),
                HistoryImport.Entry.FoodEntry(food(day, "lunch", "Apfel", 80, id = 302))
            )
        )
        val twice = HistoryImport.review(listOf(repeated, repeated), emptyList(), emptyList())
        assertEquals(2, twice.items.size)
        assertEquals(2, twice.duplicates)
        assertTrue(twice.conflicts.isEmpty())

        // Different meal or different day is not an overlap; a workout on another day neither.
        val other = HistoryImport.review(
            listOf(
                HistoryImport.ParsedFile(
                    "x.csv",
                    listOf(
                        HistoryImport.Entry.FoodEntry(food(day, "dinner", "Haferflocken", 300, id = 401)),
                        HistoryImport.Entry.FoodEntry(food("2026-12-16", "breakfast", "Haferflocken", 300, id = 402)),
                        HistoryImport.Entry.WorkoutEntry(workout("2026-12-16", "Push Day", id = 403))
                    )
                )
            ),
            existingFoods, existingWorkouts
        )
        assertTrue(other.conflicts.isEmpty())
    }

    @Test
    fun applyAddsFreshEntriesAndKeepsOverlapsByDefault() = runBlocking {
        val day = "2026-12-15"
        Repo.saveFoods(ctx, listOf(food(day, "breakfast", "Haferflocken", 250, id = 501)))
        Repo.saveWorkouts(ctx, listOf(workout(day, "Push day", id = 601, duration = 45)))
        val parsed = HistoryImport.ParsedFile(
            "import.csv",
            listOf(
                HistoryImport.Entry.FoodEntry(food(day, "breakfast", "Haferflocken", 350, id = 701)),
                HistoryImport.Entry.FoodEntry(food("2026-12-16", "lunch", "Reis", 400, id = 703)),
                HistoryImport.Entry.WorkoutEntry(workout(day, "Push day", id = 702, duration = 60)),
                HistoryImport.Entry.WorkoutEntry(workout("2026-12-14", "Legs", id = 704))
            ),
            "n"
        )
        val review = HistoryImport.review(listOf(parsed), dao.allFood(), dao.allWorkoutsList())
        assertEquals(2, review.conflicts.size)
        assertEquals(2, review.fresh.size)

        val res = HistoryImport.apply(ctx, review, emptySet())
        assertEquals(1, res.addedFoods)
        assertEquals(1, res.addedWorkouts)
        assertEquals(0, res.replaced)
        assertEquals(2, res.kept)

        // Existing overlapping rows are unchanged, fresh rows are saved, skipped overlaps are not.
        assertEquals(250.0, dao.foodById(501)!!.kcal, 0.001)
        assertNull(dao.foodById(701))
        assertEquals(400.0, dao.foodById(703)!!.kcal, 0.001)
        assertEquals(45, dao.workoutById(601)!!.durationMin)
        assertNull(dao.workoutById(702))
        assertEquals("Legs", dao.workoutById(704)!!.name)
        assertEquals(2, dao.allFood().size)
        assertEquals(2, dao.allWorkoutsList().size)
    }

    @Test
    fun applyReplacesOnlyChosenEntries() = runBlocking {
        val day = "2026-12-15"
        Repo.saveFoods(ctx, listOf(food(day, "breakfast", "Haferflocken", 250, id = 501)))
        Repo.saveWorkouts(ctx, listOf(workout(day, "Push day", id = 601, duration = 45)))
        Repo.saveFoods(ctx, listOf(food("2026-12-16", "lunch", "Reis", 400, id = 703)))

        val parsed = HistoryImport.ParsedFile(
            "import.csv",
            listOf(
                HistoryImport.Entry.FoodEntry(food(day, "breakfast", "Haferflocken", 350, id = 701)),
                HistoryImport.Entry.WorkoutEntry(workout(day, "Push day", id = 702, duration = 60))
            ),
            "n"
        )
        val review = HistoryImport.review(listOf(parsed), dao.allFood(), dao.allWorkoutsList())
        assertEquals(2, review.conflicts.size)

        // Take the imported food, keep the existing workout.
        val first = HistoryImport.apply(ctx, review, setOf(review.items[0].key))
        assertEquals(1, first.addedFoods)
        assertEquals(0, first.addedWorkouts)
        assertEquals(1, first.replaced)
        assertEquals(1, first.kept)
        assertNull(dao.foodById(501))
        assertEquals(350.0, dao.foodById(701)!!.kcal, 0.001)
        assertEquals(400.0, dao.foodById(703)!!.kcal, 0.001)
        assertEquals(45, dao.workoutById(601)!!.durationMin)
        assertNull(dao.workoutById(702))
        assertEquals(2, dao.allFood().size)

        // Now take the imported workout as well.
        val again = HistoryImport.ParsedFile(
            "import.csv",
            listOf(HistoryImport.Entry.WorkoutEntry(workout(day, "Push day", id = 702, duration = 60)))
        )
        val review2 = HistoryImport.review(listOf(again), dao.allFood(), dao.allWorkoutsList())
        assertEquals(1, review2.conflicts.size)
        val second = HistoryImport.apply(ctx, review2, setOf(review2.items[0].key))
        assertEquals(0, second.addedFoods)
        assertEquals(1, second.addedWorkouts)
        assertEquals(1, second.replaced)
        assertEquals(0, second.kept)
        assertNull(dao.workoutById(601))
        assertEquals(60, dao.workoutById(702)!!.durationMin)
        assertEquals(1, dao.allWorkoutsList().size)
    }

    @Test
    fun reviewBuildsFileSummariesAndExcludingFilesFiltersTheBatch() {
        val a = HistoryImport.ParsedFile(
            "a.csv",
            listOf(
                HistoryImport.Entry.FoodEntry(food("2026-12-15", "breakfast", "Haferflocken", 300, id = 801)),
                HistoryImport.Entry.FoodEntry(food("2026-12-16", "lunch", "Reis", 200, id = 802)),
                HistoryImport.Entry.WorkoutEntry(workout("2026-12-14", "Legs", id = 803))
            ),
            "note a"
        )
        val b = HistoryImport.ParsedFile(
            "b.txt",
            listOf(HistoryImport.Entry.FoodEntry(food("2026-12-17", "dinner", "Suppe", 400, id = 804))),
            "note b", viaAi = true
        )
        val review = HistoryImport.review(listOf(a, b), emptyList(), emptyList())
        assertEquals(2, review.files.size)
        val fa = review.files.first { it.name == "a.csv" }
        assertEquals(2, fa.foodCount)
        assertEquals(1, fa.workoutCount)
        assertEquals(500, fa.kcalSum)
        assertEquals("2026-12-14", fa.firstDate)
        assertEquals("2026-12-16", fa.lastDate)
        assertFalse(fa.viaAi)
        val fb = review.files.first { it.name == "b.txt" }
        assertEquals(1, fb.foodCount)
        assertEquals(0, fb.workoutCount)
        assertEquals(400, fb.kcalSum)
        assertEquals("2026-12-17", fb.firstDate)
        assertEquals("2026-12-17", fb.lastDate)
        assertTrue(fb.viaAi)

        // Deselecting a file removes its entries and its summary from the filtered review.
        val onlyB = review.excluding(setOf("a.csv"))
        assertEquals(1, onlyB.items.size)
        assertEquals("b.txt", onlyB.items.single().source)
        assertEquals(listOf("b.txt"), onlyB.files.map { it.name })
        assertTrue(onlyB.conflicts.isEmpty())
        assertEquals(review, review.excluding(emptySet()))
        assertTrue(review.excluding(setOf("a.csv", "b.txt")).items.isEmpty())

        // Deselecting a file with an overlap removes that conflict as well.
        val seeded = listOf(food("2026-12-15", "breakfast", "Haferflocken", 250, id = 810))
        val withOverlap = HistoryImport.review(listOf(a, b), seeded, emptyList())
        assertEquals(1, withOverlap.conflicts.size)
        assertEquals(listOf("a.csv"), withOverlap.excluding(setOf("b.txt")).conflicts.map { it.source }.distinct())
        assertTrue(withOverlap.excluding(setOf("a.csv")).conflicts.isEmpty())
        assertEquals(1, withOverlap.excluding(setOf("a.csv")).items.size)
    }

    @Test
    fun applyReturnsUndoDataAndUndoReversesTheWholeBatch() = runBlocking {
        val day = "2026-12-15"
        Repo.saveFoods(ctx, listOf(food(day, "breakfast", "Haferflocken", 250, id = 901)))
        Repo.saveWorkouts(ctx, listOf(workout(day, "Push day", id = 902, duration = 45)))
        val parsed = HistoryImport.ParsedFile(
            "import.csv",
            listOf(
                HistoryImport.Entry.FoodEntry(food(day, "breakfast", "Haferflocken", 350, id = 903)),
                HistoryImport.Entry.FoodEntry(food("2026-12-16", "lunch", "Reis", 400, id = 904)),
                HistoryImport.Entry.WorkoutEntry(workout(day, "Push day", id = 905, duration = 60)),
                HistoryImport.Entry.WorkoutEntry(workout("2026-12-14", "Legs", id = 906))
            )
        )
        val review = HistoryImport.review(listOf(parsed), dao.allFood(), dao.allWorkoutsList())
        assertEquals(2, review.conflicts.size)
        val res = HistoryImport.apply(ctx, review, review.conflicts.map { it.key }.toSet())
        assertEquals(2, res.addedFoods)
        assertEquals(2, res.addedWorkouts)
        assertEquals(2, res.replaced)
        assertEquals(0, res.kept)
        assertTrue(res.undoable)
        assertEquals(setOf(903L, 904L), res.addedFoodIds.toSet())
        assertEquals(setOf(905L, 906L), res.addedWorkoutIds.toSet())
        assertEquals(listOf(901L), res.removedFoods.map { it.id })
        assertEquals(listOf(902L), res.removedWorkouts.map { it.id })
        assertEquals(350.0, dao.foodById(903)!!.kcal, 0.001)
        assertEquals(60, dao.workoutById(905)!!.durationMin)

        // Undo removes the imported rows and brings back the replaced ones unchanged.
        HistoryImport.undo(ctx, res)
        assertNull(dao.foodById(903))
        assertNull(dao.foodById(904))
        assertNull(dao.workoutById(905))
        assertNull(dao.workoutById(906))
        assertEquals(250.0, dao.foodById(901)!!.kcal, 0.001)
        assertEquals(45, dao.workoutById(902)!!.durationMin)
        assertEquals(1, dao.allFood().size)
        assertEquals(1, dao.allWorkoutsList().size)

        // A batch where everything was kept has nothing to undo (only the overlapping entries remain).
        val keptReview = HistoryImport.review(listOf(parsed), dao.allFood(), dao.allWorkoutsList())
        val keptOnly = HistoryImport.apply(ctx, keptReview.copy(items = keptReview.items.filter { it.conflict != null }), emptySet())
        assertFalse(keptOnly.undoable)

        // Fresh-only batch: undo simply deletes the added rows.
        val freshReview = HistoryImport.review(
            listOf(HistoryImport.ParsedFile("new.csv", listOf(HistoryImport.Entry.FoodEntry(food("2026-12-18", "snack", "Apfel", 80, id = 907))))),
            dao.allFood(), dao.allWorkoutsList()
        )
        val freshRes = HistoryImport.apply(ctx, freshReview, emptySet())
        assertTrue(freshRes.undoable)
        assertEquals(80.0, dao.foodById(907)!!.kcal, 0.001)
        HistoryImport.undo(ctx, freshRes)
        assertNull(dao.foodById(907))
        assertEquals(1, dao.allFood().size)
    }

    @Test
    fun undoRestoresStructuredSetsOfReplacedWorkout() = runBlocking {
        val day = "2026-12-15"
        val old = workout(day, "Push day", id = 902, duration = 45)
        Repo.addWorkout(ctx, old, listOf(WorkoutExercise("Bench Press", listOf(SetEntry(80.0, 8), SetEntry(85.0, 5)))))
        val before = dao.setsFor(902)
        assertEquals(2, before.size)
        val parsed = HistoryImport.ParsedFile(
            "push.csv",
            listOf(HistoryImport.Entry.WorkoutEntry(workout(day, "Push day", id = 905, duration = 60)))
        )
        val review = HistoryImport.review(listOf(parsed), emptyList(), dao.allWorkoutsList())
        val res = HistoryImport.apply(ctx, review, review.conflicts.map { it.key }.toSet())
        assertEquals(1, res.replaced)
        assertTrue(res.removedSets.isNotEmpty())
        assertNull(dao.workoutById(902))
        HistoryImport.undo(ctx, res)
        val after = dao.setsFor(902)
        assertEquals(
            before.map { Triple(it.exercise, it.reps, it.weightKg) },
            after.map { Triple(it.exercise, it.reps, it.weightKg) }
        )
    }

    @Test
    fun undoRestoresReplacedRowThatSharesTheSameStableId() = runBlocking {
        val day = "2026-12-15"
        val stableId = (1L shl 42) + 12345L
        Repo.saveFoods(ctx, listOf(food(day, "breakfast", "Haferflocken", 250, id = stableId)))
        val parsed = HistoryImport.ParsedFile(
            "same.csv",
            listOf(HistoryImport.Entry.FoodEntry(food(day, "breakfast", "Haferflocken", 380, id = stableId)))
        )
        val review = HistoryImport.review(listOf(parsed), dao.allFood(), dao.allWorkoutsList())
        assertTrue(review.items.single().conflict!!.sameId)
        val res = HistoryImport.apply(ctx, review, setOf(review.items.single().key))
        assertEquals(380.0, dao.foodById(stableId)!!.kcal, 0.001)
        HistoryImport.undo(ctx, res)
        assertEquals(1, dao.allFood().size)
        assertEquals(250.0, dao.foodById(stableId)!!.kcal, 0.001)
    }
}
