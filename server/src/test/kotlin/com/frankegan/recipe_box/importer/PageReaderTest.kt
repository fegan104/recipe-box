package com.frankegan.recipe_box.importer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PageReaderTest {
    @Test
    fun findsRecipeJsonLdInsideAGraph() {
        val html = """
            <html><head>
              <link rel="canonical" href="/pancakes">
              <script type="application/ld+json">{"@context":"https://schema.org","@graph":[
                {"@type":"WebPage","name":"Blog"},
                {"@type":["Recipe","NewsArticle"],"name":"Pancakes","recipeIngredient":["1 cup flour"]}
              ]}</script>
            </head><body><p>My grandmother…</p></body></html>
        """.trimIndent()
        val content = PageReader.read(Page("https://example.com/pancakes?utm_source=x", html))
        assertEquals("https://example.com/pancakes", content.canonicalUrl)
        assertTrue(content.recipeJsonLd!!.contains("\"name\":\"Pancakes\""))
    }

    @Test
    fun fallsBackToTheMainText() {
        val html = """
            <html><body>
              <nav>Home | Recipes</nav>
              <script>var ads = true;</script>
              <article><h1>Soup</h1><p>2 carrots</p></article>
              <footer>© 2026</footer>
            </body></html>
        """.trimIndent()
        val content = PageReader.read(Page("https://example.com/soup", html))
        assertNull(content.recipeJsonLd)
        assertNull(content.canonicalUrl)
        assertEquals("Soup 2 carrots", content.text)
        assertFalse(content.text.contains("ads"))
    }
}
