package com.example.healthcoach.ui

import android.app.Application
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RichTextTest {
    @Test
    fun boldAndBulletsBecomeFormattedText() {
        val out = formatMarkdown("**Fett** und normal\n- Punkt eins\n* Punkt zwei")
        assertEquals("Fett und normal\n• Punkt eins\n• Punkt zwei", out.text)
        assertTrue(out.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
    }

    @Test
    fun headingsAndInlineCodeAreStyled() {
        val out = formatMarkdown("## Dein Plan\nNutze `Protein` täglich")
        assertEquals("Dein Plan\nNutze Protein täglich", out.text)
        assertTrue(out.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(out.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
    }

    @Test
    fun plainTextIsUnchanged() {
        val out = formatMarkdown("Guten Morgen!\nAlles im Ziel.")
        assertEquals("Guten Morgen!\nAlles im Ziel.", out.text)
        assertTrue(out.spanStyles.isEmpty())
    }
}
