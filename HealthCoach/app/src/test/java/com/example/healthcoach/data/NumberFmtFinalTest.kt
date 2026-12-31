package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** Number formatting follows a locale change at runtime (in-app language switch) instead of a stale cache. */
class NumberFmtFinalTest {
    @Test
    fun formatAndInputFollowLocaleSwitch() {
        val old = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("12,5", 12.5.fmt1())
            assertEquals("82,45", 82.45.fmt2())
            assertEquals("12.5", 12.5.input1())
            assertEquals("82.45", 82.45.input2())
            assertEquals("+1,5", 1.5.signedFmt1())
            assertEquals("−0,5", (-0.5).signedFmt1())
            assertEquals("+1", 1.0.signedFmt1())
            assertEquals("±0", 0.01.signedFmt1())
            assertEquals("±0", (-0.04).signedFmt1())

            // Same thread, new locale: the cached formatter must be rebuilt.
            Locale.setDefault(Locale.US)
            assertEquals("12.5", 12.5.fmt1())
            assertEquals("82.45", 82.45.fmt2())
            assertEquals("1234.5", 1234.5.fmt1())
            assertEquals("+1.5", 1.5.signedFmt1())
            assertEquals("−0.5", (-0.5).signedFmt1())

            Locale.setDefault(Locale.GERMANY)
            assertEquals("12,5", 12.5.fmt1())
        } finally {
            Locale.setDefault(old)
        }
    }
}
