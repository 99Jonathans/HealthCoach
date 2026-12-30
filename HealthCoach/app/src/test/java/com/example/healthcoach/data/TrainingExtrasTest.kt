package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Exercise notes and routine supersets stored in Tokens (no database schema change). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class TrainingExtrasTest {
    private lateinit var ctx: Context
    private lateinit var tokens: Tokens

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        tokens = Tokens(ctx)
    }

    @Test
    fun notesAddReplaceAndRemoveCaseInsensitive() {
        var notes = ExerciseNotes.withNote(emptyMap(), "Bench Press", "  Elbows   tucked  ")
        assertEquals("Elbows tucked", ExerciseNotes.noteFor(notes, "bench press"))
        assertEquals("Elbows tucked", notes["bench press"])
        notes = ExerciseNotes.withNote(notes, "BENCH PRESS", "New cue")
        assertEquals(1, notes.size)
        assertEquals("New cue", ExerciseNotes.noteFor(notes, "Bench Press"))
        notes = ExerciseNotes.withNote(notes, "Squat", "Depth")
        assertEquals(2, notes.size)
        notes = ExerciseNotes.withNote(notes, "Squat", "   ")
        assertEquals(1, notes.size)
        assertEquals("", ExerciseNotes.noteFor(notes, "Squat"))
        assertEquals(notes, ExerciseNotes.withNote(notes, "  ", "ignored"))
        assertEquals("", ExerciseNotes.noteFor(emptyMap(), "Bench Press"))
    }

    @Test
    fun notesAreCappedAndSurviveTokensRoundTrip() {
        val long = "a".repeat(400)
        val notes = mapOf("Squat" to long, "Bench Press" to "Pause", "Empty" to "  ")
        ExerciseNotes.save(tokens, notes)
        val loaded = ExerciseNotes.load(tokens)
        assertEquals(setOf("squat", "bench press"), loaded.keys)
        assertEquals(ExerciseNotes.MAX_LEN, loaded["squat"]!!.length)
        assertEquals("Pause", loaded["bench press"])
        // Re-encoding keeps everything and stays valid JSON.
        assertEquals(loaded, ExerciseNotes.decode(ExerciseNotes.encode(loaded)))
        assertTrue(ExerciseNotes.decode("broken").isEmpty())
        assertTrue(ExerciseNotes.decode(null).isEmpty())
        assertTrue(ExerciseNotes.decode("[]").isEmpty())
        // More than MAX notes keeps the last MAX entries.
        val many = (1..ExerciseNotes.MAX + 20).associate { "ex$it" to "note $it" }
        val decoded = ExerciseNotes.decode(ExerciseNotes.encode(many))
        assertEquals(ExerciseNotes.MAX, decoded.size)
        assertFalse(decoded.containsKey("ex1"))
        assertTrue(decoded.containsKey("ex${ExerciseNotes.MAX + 20}"))
    }

    @Test
    fun supersetGroupsEncodeAndClean() {
        val groups = listOf(listOf("Bench Press", "Dumbbell Row"), listOf("Squat", "squat"), listOf("Curl"), listOf("Press", "Curl", "  "))
        val clean = RoutineSupersets.clean(groups)
        assertEquals(listOf(listOf("Bench Press", "Dumbbell Row"), listOf("Press", "Curl")), clean)
        assertEquals("[[\"Bench Press\",\"Dumbbell Row\"],[\"Press\",\"Curl\"]]", RoutineSupersets.encodeGroups(clean))
        assertEquals(clean, RoutineSupersets.decodeGroups(RoutineSupersets.encodeGroups(groups)))
        assertTrue(RoutineSupersets.decodeGroups("null").isEmpty())
        assertTrue(RoutineSupersets.decodeGroups("[1, \"x\"]").isEmpty())
        assertTrue(RoutineSupersets.decodeGroups(null).isEmpty())
        // Case-insensitive duplicates collapse within a group.
        assertEquals(listOf(listOf("Squat", "Curl")), RoutineSupersets.clean(listOf(listOf("Squat", " squat ", "Curl"))))
    }

    @Test
    fun supersetsAreStoredPerRoutineAndCopied() {
        val a = RoutineSupersets.clean(listOf(listOf("Bench Press", "Dumbbell Row")))
        val b = RoutineSupersets.clean(listOf(listOf("Squat", "Rdl")))
        RoutineSupersets.setForRoutine(tokens, 1L, a)
        RoutineSupersets.setForRoutine(tokens, 2L, "Squat: 100x5\nRdl: 80x8", b)
        assertEquals(a, RoutineSupersets.forRoutine(tokens, 1L))
        assertEquals(b, RoutineSupersets.forRoutine(tokens, 2L))
        assertTrue(RoutineSupersets.forRoutine(tokens, 3L).isEmpty())
        assertEquals(mapOf(1L to a, 2L to b), RoutineSupersets.load(tokens))

        // Groups with names not in the routine are dropped on save with items.
        val cleaned = listOf(listOf("Squat", "Ghost"), listOf("Rdl", "Squat"))
        RoutineSupersets.setForRoutine(tokens, 2L, "Squat: 100x5\nRdl: 80x8", cleaned)
        assertEquals(listOf(listOf("Rdl", "Squat")), RoutineSupersets.forRoutine(tokens, 2L))

        RoutineSupersets.copyRoutine(tokens, 1L, 7L)
        assertEquals(a, RoutineSupersets.forRoutine(tokens, 7L))
        RoutineSupersets.copyRoutine(tokens, 99L, 8L)
        assertTrue(RoutineSupersets.forRoutine(tokens, 8L).isEmpty())
        RoutineSupersets.copyRoutine(tokens, 1L, 1L)

        RoutineSupersets.removeRoutine(tokens, 1L)
        assertTrue(RoutineSupersets.forRoutine(tokens, 1L).isEmpty())
        assertEquals(listOf(listOf("Rdl", "Squat")), RoutineSupersets.forRoutine(tokens, 2L))
        RoutineSupersets.setForRoutine(tokens, 2L, emptyList())
        assertEquals(mapOf(7L to a), RoutineSupersets.load(tokens))

        // Broken stored JSON is ignored.
        tokens.put(RoutineSupersets.KEY, "{broken")
        assertTrue(RoutineSupersets.load(tokens).isEmpty())
        tokens.put(RoutineSupersets.KEY, """{"1":"nope","2":[["A","B"]],"x":[["A","B"]]}""")
        assertEquals(listOf(listOf("A", "B")), RoutineSupersets.forRoutine(tokens, 2L))
        assertTrue(RoutineSupersets.forRoutine(tokens, 1L).isEmpty())
    }

    @Test
    fun supersetLinkHelpersWorkCaseInsensitive() {
        val groups = listOf(listOf("Bench Press", "Dumbbell Row"))
        assertTrue(supersetsLinked(groups, "bench press", "DUMBBELL ROW"))
        assertFalse(supersetsLinked(groups, "bench press", "curl"))
        assertFalse(supersetsLinked(groups, "", "curl"))
        assertFalse(supersetsLinked(groups, "Squat", "squat"))

        // Toggling a new pair creates a group; toggling again separates them.
        val linked = supersetsToggled(emptyList(), "Squat", "Rdl")
        assertEquals(listOf(listOf("Squat", "Rdl")), linked)
        assertTrue(supersetsLinked(linked, "Squat", "Rdl"))
        assertTrue(supersetsToggled(linked, "Squat", "Rdl").isEmpty())

        // Adding a third exercise to the group of the upper one.
        val three = supersetsToggled(linked, "Rdl", "Curl")
        assertEquals(listOf(listOf("Squat", "Rdl", "Curl")), three)
        // Splitting removes the lower exercise only.
        val split = supersetsToggled(three, "Rdl", "Curl")
        assertEquals(listOf(listOf("Squat", "Rdl")), split)
        // Two groups merge when the boundary is toggled.
        val two = listOf(listOf("A", "B"), listOf("C", "D"))
        assertEquals(listOf(listOf("A", "B", "C", "D")), supersetsToggled(two, "B", "C"))
        // Unlinking the first boundary of a three-exercise group keeps the other pair together.
        assertEquals(listOf(listOf("Rdl", "Curl")), supersetsToggled(three, "Squat", "Rdl"))
        // Splitting the merged four-exercise group at its middle restores both groups.
        assertEquals(two, supersetsToggled(listOf(listOf("A", "B", "C", "D")), "B", "C"))
        // Same or blank names change nothing.
        assertEquals(linked, supersetsToggled(linked, "Squat", "squat"))
        assertEquals(linked, supersetsToggled(linked, "", "Curl"))
    }

    @Test
    fun alignedSupersetsDropLinksBrokenByReordering() {
        val groups = listOf(listOf("A", "B"), listOf("C", "D"))
        assertEquals(groups, supersetsAligned(groups, listOf("A", "B", "C", "D")))
        // Moving B behind D breaks A-B; C-D stays adjacent and linked.
        assertEquals(listOf(listOf("C", "D")), supersetsAligned(groups, listOf("A", "C", "D", "B")))
        // With C before and D after the pair, A-B stays adjacent and C-D dissolves.
        assertEquals(listOf(listOf("A", "B")), supersetsAligned(groups, listOf("C", "A", "B", "D")))
        // Group members follow the current order, unknown names are dropped.
        assertEquals(listOf(listOf("A", "B")), supersetsAligned(listOf(listOf("B", "A")), listOf("A", "B")))
        assertTrue(supersetsAligned(listOf(listOf("A", "Ghost")), listOf("A")).isEmpty())
        assertTrue(supersetsAligned(groups, emptyList()).isEmpty())
    }
}
