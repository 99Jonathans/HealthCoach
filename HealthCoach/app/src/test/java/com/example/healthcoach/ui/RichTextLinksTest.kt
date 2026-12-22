package com.example.healthcoach.ui

import android.app.Application
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RichTextLinksTest {
    @Test
    fun linksBecomeClickableAnnotationsWithoutChangingTheText() {
        val out = formatMarkdown("Mehr Infos: https://example.com/a.")
        assertEquals("Mehr Infos: https://example.com/a.", out.text)
        val links = out.getLinkAnnotations(0, out.text.length)
        assertTrue(links.any { (it.item as? LinkAnnotation.Url)?.url == "https://example.com/a" })
    }

    @Test
    fun singleAsterisksMakeItalicText() {
        val out = formatMarkdown("Das ist *wichtig* und **fett**.")
        assertEquals("Das ist wichtig und fett.", out.text)
        assertTrue(out.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
        assertTrue(out.spanStyles.any { it.item.fontWeight == androidx.compose.ui.text.font.FontWeight.Bold })
    }

    @Test
    fun bulletAndLinkInSameLineWork() {
        val out = formatMarkdown("- Plan: https://example.org/plan")
        assertEquals("• Plan: https://example.org/plan", out.text)
        assertTrue(out.getLinkAnnotations(0, out.text.length).isNotEmpty())
    }
}
