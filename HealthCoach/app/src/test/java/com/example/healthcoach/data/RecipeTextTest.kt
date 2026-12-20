package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipeTextTest {
    @Test
    fun htmlToTextDropsScriptsStylesAndTags() {
        val html = """
            <html><head><style>body { color: red; }</style><script>alert('x')</script></head>
            <body><!-- comment --><h1>Pasta</h1><p>200&nbsp;g Tomaten &amp; Basilikum</p>
            <ul><li>1 EL Olivenöl</li></ul></body></html>
        """.trimIndent()
        val text = htmlToText(html)
        assertTrue(text.contains("Pasta"))
        assertTrue(text.contains("200 g Tomaten & Basilikum"))
        assertTrue(text.contains("1 EL Olivenöl"))
        assertFalse(text.contains("alert"))
        assertFalse(text.contains("color: red"))
        assertFalse(text.contains("<"))
        assertFalse(text.contains("comment"))
    }

    @Test
    fun htmlToTextRespectsMaxCharsAndCollapsesWhitespace() {
        assertEquals(10, htmlToText("<p>Hallo    Welt, das ist ein langer Satz</p>", maxChars = 10).length)
        assertEquals("A B", htmlToText("<p>A</p>\n\n\n<p>B</p>").replace("\n", " ").trim())
        assertEquals("Tom's &amp; Co".replace("&amp;", "&"), htmlToText("Tom&#39;s &amp; Co"))
    }

    @Test
    fun recipeWebDetectsLinks() {
        assertTrue(RecipeWeb.isUrl("https://www.chefkoch.de/rezepte/123"))
        assertTrue(RecipeWeb.isUrl("  http://example.com/r "))
        assertFalse(RecipeWeb.isUrl("200 g Nudeln\n1 Dose Tomaten\nSalz und Pfeffer"))
        assertFalse(RecipeWeb.isUrl("www.example.com"))
    }
}
