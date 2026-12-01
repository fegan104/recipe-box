package com.frankegan.recipe_box.recipes

import com.frankegan.recipe_box.ApiException
import com.frankegan.recipe_box.db.BoxMembers
import com.frankegan.recipe_box.db.Changes
import com.frankegan.recipe_box.db.Deleted
import com.frankegan.recipe_box.db.Write
import com.frankegan.recipe_box.db.RecipeBoxes
import com.frankegan.recipe_box.db.Recipes
import com.frankegan.recipe_box.db.query
import com.frankegan.recipe_box.db.requireMember
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.model.RecipeSearchResult
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.JoinType
import org.jetbrains.exposed.v1.core.LikePattern
import org.jetbrains.exposed.v1.core.TextColumnType
import org.jetbrains.exposed.v1.core.castTo
import org.jetbrains.exposed.v1.core.compoundAnd
import org.jetbrains.exposed.v1.core.compoundOr
import org.jetbrains.exposed.v1.core.like
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.lowerCase
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Clock
import java.util.UUID

/**
 * Boxes and their recipes. Every call checks that [userId] is a member of the box involved,
 * and every change is announced on [changes].
 *
 * Creating something with an [id] the app made is safe to repeat: if it already exists
 * (the first try got through but its reply was lost), you get it back unchanged.
 */
class RecipeService(
    private val db: Database,
    private val changes: Changes = Changes(),
    private val clock: Clock = Clock.systemUTC(),
) {

    suspend fun boxes(userId: UUID): List<RecipeBox> = db.query {
        (RecipeBoxes innerJoin BoxMembers)
            .selectAll()
            .where { BoxMembers.userId eq userId }
            .orderBy(RecipeBoxes.name.lowerCase())
            .map { it.toBox() }
    }

    suspend fun createBox(userId: UUID, name: String, id: UUID? = null): RecipeBox = changes.record(db) { write ->
        if (id != null && RecipeBoxes.selectAll().where { RecipeBoxes.id eq id }.any()) {
            return@record requireMember(userId, id).toBox()
        }
        val now = clock.instant()
        val boxId = RecipeBoxes.insertAndGetId {
            if (id != null) it[RecipeBoxes.id] = id
            it[RecipeBoxes.name] = validBoxName(name)
            it[ownerId] = userId
            it[createdAt] = now
            it[version] = write.version
        }
        BoxMembers.insert {
            it[BoxMembers.boxId] = boxId
            it[BoxMembers.userId] = userId
            it[joinedAt] = now
            it[version] = write.version
        }
        write.touch(boxId.value)
        RecipeBox(boxId.value.toString(), validBoxName(name), userId.toString())
    }

    suspend fun renameBox(userId: UUID, boxId: UUID, name: String): RecipeBox = changes.record(db) { write ->
        requireMember(userId, boxId)
        write.touch(boxId)
        RecipeBoxes.update({ RecipeBoxes.id eq boxId }) {
            it[RecipeBoxes.name] = validBoxName(name)
            it[version] = write.version
        }
        RecipeBoxes.selectAll().where { RecipeBoxes.id eq boxId }.single().toBox()
    }

    /**
     * Only the owner can delete a box, so a friend can't wipe out someone's recipes. Apps notice the box
     * is gone when it's missing from what they can see, so nothing needs recording as deleted.
     */
    suspend fun deleteBox(userId: UUID, boxId: UUID) = changes.record(db) { write ->
        val box = requireMember(userId, boxId)
        if (box[RecipeBoxes.ownerId].value != userId) {
            throw ApiException(HttpStatusCode.Forbidden, "Only the box's owner can delete it.")
        }
        write.touch(boxId)
        RecipeBoxes.deleteWhere { id eq boxId }
    }

    suspend fun recipes(userId: UUID, boxId: UUID): List<Recipe> = db.query {
        requireMember(userId, boxId)
        Recipes.selectAll()
            .where { Recipes.boxId eq boxId }
            .orderBy(Recipes.title.lowerCase() to SortOrder.ASC)
            .map { it.toRecipe() }
    }

    /**
     * Recipes in the user's boxes (or just [boxId]) matching every word of [query]
     * somewhere in the title, description, ingredients or steps. Title matches come first.
     */
    suspend fun search(userId: UUID, query: String, boxId: UUID?): List<RecipeSearchResult> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(8)
        if (words.isEmpty()) return emptyList()
        return db.query {
            if (boxId != null) requireMember(userId, boxId)
            val searchable = listOf(
                Recipes.title.lowerCase(),
                Recipes.description.lowerCase(),
                Recipes.ingredients.castTo(TextColumnType()).lowerCase(),
                Recipes.steps.castTo(TextColumnType()).lowerCase(),
            )
            val matchesEveryWord = words
                .map { word -> searchable.map { it like containing(word) }.compoundOr() }
                .compoundAnd()
            Recipes.join(BoxMembers, JoinType.INNER, Recipes.boxId, BoxMembers.boxId)
                .join(RecipeBoxes, JoinType.INNER, Recipes.boxId, RecipeBoxes.id)
                .selectAll()
                .where {
                    val mine = BoxMembers.userId eq userId
                    val scoped = if (boxId != null) mine and (Recipes.boxId eq boxId) else mine
                    scoped and matchesEveryWord
                }
                .limit(100)
                .map { RecipeSearchResult(it.toRecipe(), it[RecipeBoxes.name]) }
                .sortedWith(compareBy<RecipeSearchResult> { result ->
                    words.count { it !in result.recipe.content.title.lowercase() }
                }.thenBy { it.recipe.content.title.lowercase() })
        }
    }

    suspend fun recipe(userId: UUID, recipeId: UUID): Recipe = db.query { requireRecipe(userId, recipeId).toRecipe() }

    suspend fun createRecipe(userId: UUID, boxId: UUID, content: RecipeContent, id: UUID? = null): Recipe = changes.record(db) { write ->
        existingRecipe(userId, id)?.let { return@record it }
        requireMember(userId, boxId)
        write.touch(boxId)
        insertRecipe(write, userId, boxId, content.validated(), copiedFrom = null, id)
    }

    suspend fun updateRecipe(userId: UUID, recipeId: UUID, content: RecipeContent): Recipe = changes.record(db) { write ->
        write.touch(requireRecipe(userId, recipeId)[Recipes.boxId].value)
        Recipes.update({ Recipes.id eq recipeId }) {
            it.setContent(content.validated())
            it[updatedAt] = clock.instant()
            it[version] = write.version
        }
        Recipes.selectAll().where { Recipes.id eq recipeId }.single().toRecipe()
    }

    suspend fun deleteRecipe(userId: UUID, recipeId: UUID) = changes.record(db) { write ->
        val boxId = requireRecipe(userId, recipeId)[Recipes.boxId].value
        write.touch(boxId)
        write.deleted(Deleted.RECIPE, boxId, listOf(recipeId))
        Recipes.deleteWhere { id eq recipeId }
    }

    /** Copies a recipe into another box. The copy is independent: editing one never changes the other. */
    suspend fun copyRecipe(userId: UUID, recipeId: UUID, toBoxId: UUID, id: UUID? = null): Recipe = changes.record(db) { write ->
        existingRecipe(userId, id)?.let { return@record it }
        val original = requireRecipe(userId, recipeId).toRecipe()
        requireMember(userId, toBoxId)
        write.touch(toBoxId)
        insertRecipe(write, userId, toBoxId, original.content, copiedFrom = recipeId, id)
    }

    /** The recipe with this app-made [id] if it was already created, so creating it again is harmless. */
    private fun JdbcTransaction.existingRecipe(userId: UUID, id: UUID?): Recipe? =
        id?.takeIf { Recipes.selectAll().where { Recipes.id eq it }.any() }?.let { requireRecipe(userId, it).toRecipe() }

    private fun JdbcTransaction.insertRecipe(write: Write, userId: UUID, boxId: UUID, content: RecipeContent, copiedFrom: UUID?, newId: UUID?): Recipe {
        val now = clock.instant()
        val id = Recipes.insertAndGetId {
            if (newId != null) it[Recipes.id] = newId
            it[Recipes.boxId] = boxId
            it.setContent(content)
            it[copiedFromRecipeId] = copiedFrom
            it[createdBy] = userId
            it[createdAt] = now
            it[updatedAt] = now
            it[version] = write.version
        }
        return Recipes.selectAll().where { Recipes.id eq id }.single().toRecipe()
    }

    private fun JdbcTransaction.requireRecipe(userId: UUID, recipeId: UUID): ResultRow =
        Recipes.join(BoxMembers, JoinType.INNER, Recipes.boxId, BoxMembers.boxId)
            .selectAll()
            .where { (Recipes.id eq recipeId) and (BoxMembers.userId eq userId) }
            .singleOrNull()
            ?: throw ApiException(HttpStatusCode.NotFound, "Recipe not found.")
}

/** "%word%", with any % or _ the user typed matched literally rather than as wildcards. */
private fun containing(word: String): LikePattern =
    LikePattern.ofLiteral(word).let { LikePattern("%${it.pattern}%", it.escapeChar) }

private fun validBoxName(name: String): String =
    name.trim().takeIf { it.length in 1..100 }
        ?: throw ApiException(HttpStatusCode.BadRequest, "Box name must be 1–100 characters.")

/** Trims text, drops empty ingredient and step rows, and checks the required fields. */
private fun RecipeContent.validated(): RecipeContent {
    val clean = copy(
        title = title.trim(),
        description = description?.trim()?.ifEmpty { null },
        sourceUrl = sourceUrl?.trim()?.ifEmpty { null },
        ingredients = ingredients
            .map { it.copy(item = it.item.trim(), unit = it.unit?.trim()?.ifEmpty { null }) }
            .filter { it.item.isNotEmpty() },
        steps = steps.map { it.trim() }.filter { it.isNotEmpty() },
    )
    fun invalid(message: String): Nothing = throw ApiException(HttpStatusCode.BadRequest, message)
    if (clean.title.isEmpty() || clean.title.length > 200) invalid("Title must be 1–200 characters.")
    if (clean.servings !in 1..1000) invalid("Yield must be between 1 and 1000.")
    if ((clean.prepMinutes ?: 0) < 0 || (clean.cookMinutes ?: 0) < 0) invalid("Times can't be negative.")
    if (clean.ingredients.any { (it.quantity ?: 1.0) <= 0 || (it.quantityMax ?: Double.MAX_VALUE) < (it.quantity ?: 0.0) }) {
        invalid("Ingredient amounts must be positive.")
    }
    return clean
}

private fun UpdateBuilder<*>.setContent(content: RecipeContent) {
    this[Recipes.title] = content.title
    this[Recipes.description] = content.description
    this[Recipes.servings] = content.servings
    this[Recipes.prepMinutes] = content.prepMinutes
    this[Recipes.cookMinutes] = content.cookMinutes
    this[Recipes.sourceUrl] = content.sourceUrl
    this[Recipes.ingredients] = content.ingredients
    this[Recipes.steps] = content.steps
}

internal fun ResultRow.toBox() =
    RecipeBox(this[RecipeBoxes.id].value.toString(), this[RecipeBoxes.name], this[RecipeBoxes.ownerId].value.toString())

internal fun ResultRow.toRecipe() = Recipe(
    id = this[Recipes.id].value.toString(),
    boxId = this[Recipes.boxId].value.toString(),
    content = RecipeContent(
        title = this[Recipes.title],
        description = this[Recipes.description],
        servings = this[Recipes.servings],
        prepMinutes = this[Recipes.prepMinutes],
        cookMinutes = this[Recipes.cookMinutes],
        sourceUrl = this[Recipes.sourceUrl],
        ingredients = this[Recipes.ingredients],
        steps = this[Recipes.steps],
    ),
    copiedFromRecipeId = this[Recipes.copiedFromRecipeId]?.toString(),
    createdBy = this[Recipes.createdBy]?.value?.toString(),
    createdAt = this[Recipes.createdAt].toString(),
    updatedAt = this[Recipes.updatedAt].toString(),
)
