package com.frankegan.recipe_box.ui

import com.frankegan.recipe_box.model.Ingredient
import com.frankegan.recipe_box.model.RecipeContent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrintPageTest {
    private val recipe = RecipeContent(
        title = "Mac & <Cheese>",
        servings = 4,
        prepMinutes = 10,
        ingredients = listOf(Ingredient("macaroni", 0.5, unit = "lb"), Ingredient("salt to taste")),
        steps = listOf("Boil.", "Stir in the \"cheese\"."),
        sourceUrl = "https://example.com/mac",
    )

    @Test
    fun printsTheRecipeAsWritten() {
        val html = printPage(recipe)
        assertTrue("<p class=\"meta\">Serves 4 · Prep 10 min</p>" in html)
        assertTrue("<li>½ lb macaroni</li>" in html)
        assertTrue("<li>salt to taste</li>" in html)
        assertTrue("<li>Boil.</li>" in html)
        assertTrue("https://example.com/mac" in html)
    }

    @Test
    fun printsScaledAmounts() {
        val html = printPage(recipe, servings = 8)
        assertTrue("Serves 8 (scaled from 4)" in html)
        assertTrue("<li>1 lb macaroni</li>" in html)
    }

    @Test
    fun escapesText() {
        val html = printPage(recipe)
        assertTrue("<h1>Mac &amp; &lt;Cheese&gt;</h1>" in html)
        assertTrue("Stir in the &quot;cheese&quot;." in html)
        assertFalse("<Cheese>" in html)
    }
}
