package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PortionsTest {
    @Test
    fun foodKeyIgnoresCaseAndSpaces() {
        assertEquals("magerquark", foodKey("  MagerQuark "))
        assertEquals("hähnchenbrust", foodKey("Hähnchenbrust"))
    }

    @Test
    fun lastGramsRoundTripKeepsAllKeys() {
        val a = lastGramsPut(null, "quark", 200)
        val b = lastGramsPut(a, "oats", 80)
        assertEquals(200, lastGramsGet(b, "quark"))
        assertEquals(80, lastGramsGet(b, "oats"))
        assertNull(lastGramsGet(b, "unknown"))
        assertNull(lastGramsGet(null, "quark"))
        assertNull(lastGramsGet("not json", "quark"))
    }

    @Test
    fun lastGramsClampsAndRejectsInvalidValues() {
        assertEquals(1, lastGramsGet(lastGramsPut(null, "a", 0), "a"))
        assertEquals(5000, lastGramsGet(lastGramsPut(null, "a", 99999), "a"))
        assertNull(lastGramsGet("{\"a\":-5}", "a"))
        assertNull(lastGramsGet("{\"a\":\"x\"}", "a"))
    }
}
