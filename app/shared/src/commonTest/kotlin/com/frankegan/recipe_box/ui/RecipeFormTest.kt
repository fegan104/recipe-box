package com.frankegan.recipe_box.ui

import com.frankegan.recipe_box.model.Ingredient
import com.frankegan.recipe_box.model.RecipeContent
import kotlin.test.Test
import kotlin.test.assertEquals

class RecipeFormTest {
    private val content = RecipeContent(
        title = "Pancakes",
        servings = 4,
        prepMinutes = 10,
        ingredients = listOf(Ingredient("flour", 1.5, unit = "cups"), Ingredient("salt to taste")),
        steps = listOf("Mix.", "Cook."),
    )

    @Test
    fun roundTripsARecipe() {
        assertEquals(content, RecipeForm.from(content).toContent().getOrThrow())
    }

    @Test
    fun dropsEmptyRows() {
        val form = RecipeForm.from(content).let { it.copy(ingredients = it.ingredients + IngredientRow(), steps = it.steps + StepRow()) }
        assertEquals(content, form.toContent().getOrThrow())
    }

    @Test
    fun explainsWhatToFix() {
        fun error(form: RecipeForm) = form.toContent().exceptionOrNull()?.message
        assertEquals("Give the recipe a title.", error(RecipeForm()))
        assertEquals("Servings must be a whole number.", error(RecipeForm(title = "x", servings = "two")))
        assertEquals("Prep time must be a number of minutes.", error(RecipeForm(title = "x", prepMinutes = "soon")))
        assertEquals(
            "“some” isn't an amount (flour).",
            error(RecipeForm(title = "x", ingredients = listOf(IngredientRow(amount = "some", item = "flour")))),
        )
    }
}
