package com.frankegan.recipe_box.model

import kotlinx.serialization.Serializable

/**
 * One ingredient line. Quantities are numeric so a recipe can be scaled.
 * A line that can't be parsed ("salt to taste") has no [quantity] and keeps
 * all of its text in [item]; it is shown as-is and never scaled.
 */
@Serializable
data class Ingredient(
    val item: String,
    val quantity: Double? = null,
    /** Upper end of a range, e.g. "2–3 cloves" is quantity 2.0, quantityMax 3.0. */
    val quantityMax: Double? = null,
    val unit: String? = null,
    /** Preparation note, e.g. "finely chopped". */
    val note: String? = null,
    /** Optional group heading, e.g. "For the sauce". */
    val section: String? = null,
)

@Serializable
data class Step(
    val text: String,
    /** Optional group heading, e.g. "Make the dough". */
    val section: String? = null,
)

@Serializable
data class Recipe(
    val id: String,
    val boxId: String,
    val title: String,
    val description: String? = null,
    /** How many servings the recipe makes as written. */
    val servings: Int,
    val prepMinutes: Int? = null,
    val cookMinutes: Int? = null,
    val sourceUrl: String? = null,
    val ingredients: List<Ingredient> = emptyList(),
    val steps: List<Step> = emptyList(),
    val copiedFromRecipeId: String? = null,
    val createdBy: String,
    /** ISO-8601 instant. */
    val createdAt: String,
    /** ISO-8601 instant. */
    val updatedAt: String,
)

@Serializable
data class RecipeBox(
    val id: String,
    val name: String,
    val ownerId: String,
)
