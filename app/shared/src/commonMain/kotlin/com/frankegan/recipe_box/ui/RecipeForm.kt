package com.frankegan.recipe_box.ui

import com.frankegan.recipe_box.model.Ingredient
import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.model.amountText
import com.frankegan.recipe_box.model.withAmount
import kotlinx.serialization.Serializable
import kotlin.random.Random

/** One editable ingredient row. Fields are raw text so half-typed amounts are allowed. [key] keeps rows stable in lists. */
@Serializable
data class IngredientRow(val amount: String = "", val unit: String = "", val item: String = "", val key: Long = Random.nextLong())

@Serializable
data class StepRow(val text: String = "", val key: Long = Random.nextLong())

/** What the edit screen holds while typing. [toContent] turns it into a recipe. */
@Serializable
data class RecipeForm(
    val title: String = "",
    val description: String = "",
    val servings: String = "4",
    val prepMinutes: String = "",
    val cookMinutes: String = "",
    val sourceUrl: String = "",
    val ingredients: List<IngredientRow> = listOf(IngredientRow()),
    val steps: List<StepRow> = listOf(StepRow()),
) {
    /** The recipe, or a failure whose message says what to fix. Empty rows are dropped. */
    fun toContent(): Result<RecipeContent> = runCatching {
        require(title.isNotBlank()) { "Give the recipe a title." }
        val servingCount = servings.trim().toIntOrNull()
        require(servingCount != null && servingCount > 0) { "Servings must be a whole number." }
        RecipeContent(
            title = title.trim(),
            description = description.trim().ifEmpty { null },
            servings = servingCount,
            prepMinutes = minutes(prepMinutes, "Prep time"),
            cookMinutes = minutes(cookMinutes, "Cook time"),
            sourceUrl = sourceUrl.trim().ifEmpty { null },
            ingredients = ingredients.filter { it.item.isNotBlank() }.map { row ->
                Ingredient(item = row.item.trim(), unit = row.unit.trim().ifEmpty { null }).withAmount(row.amount)
                    ?: throw IllegalArgumentException("“${row.amount.trim()}” isn't an amount (${row.item.trim()}).")
            },
            steps = steps.map { it.text.trim() }.filter { it.isNotEmpty() },
        )
    }

    companion object {
        fun from(content: RecipeContent) = RecipeForm(
            title = content.title,
            description = content.description.orEmpty(),
            servings = content.servings.toString(),
            prepMinutes = content.prepMinutes?.toString().orEmpty(),
            cookMinutes = content.cookMinutes?.toString().orEmpty(),
            sourceUrl = content.sourceUrl.orEmpty(),
            ingredients = content.ingredients.map { IngredientRow(it.amountText().orEmpty(), it.unit.orEmpty(), it.item) },
            steps = content.steps.map { StepRow(it) },
        )
    }
}

private fun minutes(text: String, label: String): Int? {
    if (text.isBlank()) return null
    val value = text.trim().toIntOrNull()
    require(value != null && value >= 0) { "$label must be a number of minutes." }
    return value
}
