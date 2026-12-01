package com.frankegan.recipe_box.model

import kotlinx.serialization.Serializable

/**
 * One ingredient line, e.g. "1 ½ cups flour, sifted". [quantity] is numeric so the
 * recipe can be scaled. A line with no amount ("salt to taste") keeps all of its
 * text in [item] and is never scaled.
 */
@Serializable
data class Ingredient(
    val item: String,
    val quantity: Double? = null,
    /** Upper end of a range: "2–3 cloves" is quantity 2.0, quantityMax 3.0. */
    val quantityMax: Double? = null,
    val unit: String? = null,
)

/** The part of a recipe people write and edit. Used to create, update and (later) import. */
@Serializable
data class RecipeContent(
    val title: String,
    val description: String? = null,
    /** The recipe's yield as written: how many it serves or makes. Shown as "Yield". */
    val servings: Int,
    val prepMinutes: Int? = null,
    val cookMinutes: Int? = null,
    val sourceUrl: String? = null,
    val ingredients: List<Ingredient> = emptyList(),
    val steps: List<String> = emptyList(),
)

@Serializable
data class Recipe(
    val id: String,
    val boxId: String,
    val content: RecipeContent,
    val copiedFromRecipeId: String? = null,
    val createdBy: String? = null,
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

/** Creates or renames a box. A new box can bring its own [id], made by the app, so it can be created offline. */
@Serializable
data class BoxRequest(val name: String, val id: String? = null)

/** Copies a recipe into [boxId]; [id], if given, is the copy's id. */
@Serializable
data class CopyRecipeRequest(val boxId: String, val id: String? = null)

/**
 * An invite code, valid until [expiresAt] (ISO-8601). With a [boxId] it also adds whoever
 * uses it to that box; without one it only lets someone create an account.
 */
@Serializable
data class Invite(val code: String, val boxId: String? = null, val expiresAt: String)

@Serializable
data class JoinRequest(val code: String)

/**
 * Import a recipe into a box from [input]: either a link to a recipe page or the
 * recipe's text. [fresh] skips the cache and reads the page again.
 */
@Serializable
data class ImportRequest(val input: String, val fresh: Boolean = false)

/**
 * A draft to review before saving. [existingRecipeId] is set when the box
 * already has a recipe from the same page.
 */
@Serializable
data class ImportResult(val content: RecipeContent, val existingRecipeId: String? = null)

/** A photo or PDF of a recipe; [data] is the file's bytes in base64. */
@Serializable
data class RecipeFile(val name: String, val mimeType: String, val data: String)

/** Imports a recipe from one PDF, or from one or more photos of its pages in order. */
@Serializable
data class ImportFilesRequest(val files: List<RecipeFile>)

/** One line on a box's shopping list, e.g. "1 ½ cups flour". */
@Serializable
data class ShoppingItem(
    val id: String,
    val text: String,
    val checked: Boolean = false,
    /** The recipe it was added from, if any. */
    val recipeId: String? = null,
    /** Where it is in the store; [Aisle.OTHER] until it's been sorted. */
    val aisle: Aisle = Aisle.OTHER,
)

/** Adds lines to the end of a shopping list, e.g. a recipe's scaled ingredients. [ids], if given, match [texts] one to one. */
@Serializable
data class AddShoppingItems(val texts: List<String>, val recipeId: String? = null, val ids: List<String>? = null)

/** Changes one item. Fields left null stay as they are. */
@Serializable
data class UpdateShoppingItem(
    val text: String? = null,
    val checked: Boolean? = null,
    /** Moves it to another aisle, and remembers that aisle for this kind of item from now on. */
    val aisle: Aisle? = null,
)

/** The list's new order, as item ids from top to bottom. */
@Serializable
data class ReorderShoppingItems(val itemIds: List<String>)

/** A search hit: the recipe and the name of the box it's in. */
@Serializable
data class RecipeSearchResult(val recipe: Recipe, val boxName: String)

/** Everything the user can see, for the app's offline copy: their boxes, the recipes in them and each box's shopping list. */
@Serializable
data class SyncData(
    val boxes: List<RecipeBox>,
    val recipes: List<Recipe>,
    val shopping: List<BoxShopping>,
)

/** One box's shopping list, in order. */
@Serializable
data class BoxShopping(val boxId: String, val items: List<ShoppingItem>)

/**
 * What changed since the version an app has (`GET /changes?since=`), for its offline copy.
 * [version] is what to ask from next time. When [full], this is everything and replaces the
 * app's copy; otherwise it's merged in: drop any box not in [boxIds] (left, removed or deleted),
 * save [boxes], [recipes] and [shopping], and delete [deletedRecipes] and [deletedItems].
 */
@Serializable
data class SyncChanges(
    val version: Long,
    val full: Boolean,
    val boxIds: List<String>,
    val boxes: List<RecipeBox>,
    val recipes: List<Recipe>,
    val shopping: List<SyncedShoppingItem>,
    val deletedRecipes: List<String>,
    val deletedItems: List<String>,
)

/** A shopping-list item with its box and its place in that box's list. */
@Serializable
data class SyncedShoppingItem(val boxId: String, val position: Int, val item: ShoppingItem)
