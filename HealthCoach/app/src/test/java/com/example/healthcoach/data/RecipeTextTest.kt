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

    @Test
    fun jsonLdRecipeIsParsedIncludingGraphAndHowToSteps() {
        val html = """
            <html><head><script type="application/ld+json">
            {"@context":"https://schema.org","@graph":[
              {"@type":"WebPage","name":"Blog"},
              {"@type":["Recipe","NewsArticle"],"name":"Protein Pancakes","recipeYield":"2 portions",
               "recipeIngredient":["2 Eier","100 g Haferflocken","200 ml Milch"],
               "recipeInstructions":[
                 {"@type":"HowToStep","text":"Alles mixen."},
                 {"@type":"HowToSection","name":"Braten","itemListElement":[{"@type":"HowToStep","text":"In der Pfanne backen."}]}
               ]}
            ]}
            </script></head><body>Recipe page</body></html>
        """.trimIndent()
        val text = recipeJsonLdText(html)!!
        assertTrue(text.startsWith("Recipe: Protein Pancakes"))
        assertTrue(text.contains("Servings: 2 portions"))
        assertTrue(text.contains("- 2 Eier"))
        assertTrue(text.contains("- 100 g Haferflocken"))
        assertTrue(text.contains("1. Alles mixen."))
        assertTrue(text.contains("2. In der Pfanne backen."))
    }

    @Test
    fun jsonLdRecipeWithStringStepsAndArrayRootWorks() {
        val html = """<script type='application/ld+json'>[{"@type":"Recipe","name":"Soup",
            "recipeIngredient":"1 l Water\nSalt","recipeInstructions":"Boil.\nServe."}]</script>"""
        val text = recipeJsonLdText(html)!!
        assertTrue(text.contains("- 1 l Water"))
        assertTrue(text.contains("- Salt"))
        assertTrue(text.contains("1. Boil.") && text.contains("2. Serve."))
    }

    @Test
    fun jsonLdWithoutRecipeReturnsNullAndBrokenJsonIsIgnored() {
        assertTrue(recipeJsonLdText("<html><body>No recipe here</body></html>") == null)
        assertTrue(recipeJsonLdText("""<script type="application/ld+json">{broken json</script>""") == null)
        assertTrue(recipeJsonLdText("""<script type="application/ld+json">{"@type":"Organization","name":"Coop"}</script>""") == null)
    }
}
