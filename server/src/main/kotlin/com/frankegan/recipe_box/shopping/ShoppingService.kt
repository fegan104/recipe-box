package com.frankegan.recipe_box.shopping

import com.frankegan.recipe_box.ApiException
import com.frankegan.recipe_box.db.ShoppingItems
import com.frankegan.recipe_box.db.query
import com.frankegan.recipe_box.db.requireMember
import com.frankegan.recipe_box.model.ShoppingItem
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.max
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Clock
import java.util.UUID

/**
 * A shopping list per box. Anyone in the box can read and change it, and every
 * change is announced on [changes] so open lists can refresh straight away.
 *
 * The announcements live in this server's memory, so they reach everyone only
 * while the app runs as a single instance (Cloud Run max-instances=1, which a
 * family app never outgrows).
 */
class ShoppingService(private val db: Database, private val clock: Clock = Clock.systemUTC()) {
    private val changedBoxes = MutableSharedFlow<UUID>(extraBufferCapacity = 64)

    /** The id of every box whose list changes. */
    val changes: SharedFlow<UUID> = changedBoxes

    suspend fun items(userId: UUID, boxId: UUID): List<ShoppingItem> = db.query {
        requireMember(userId, boxId)
        list(boxId)
    }

    suspend fun add(userId: UUID, boxId: UUID, texts: List<String>, recipeId: UUID?): List<ShoppingItem> = change(boxId) {
        requireMember(userId, boxId)
        val lines = texts.map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.any { it.length > 300 }) throw ApiException(HttpStatusCode.BadRequest, "Items must be under 300 characters.")
        val next = (ShoppingItems.select(ShoppingItems.position.max()).where { ShoppingItems.boxId eq boxId }
            .single()[ShoppingItems.position.max()] ?: -1) + 1
        val now = clock.instant()
        ShoppingItems.batchInsert(lines.withIndex()) { (index, line) ->
            this[ShoppingItems.boxId] = boxId
            this[ShoppingItems.text] = line
            this[ShoppingItems.position] = next + index
            this[ShoppingItems.recipeId] = recipeId
            this[ShoppingItems.createdBy] = userId
            this[ShoppingItems.createdAt] = now
        }
    }

    suspend fun update(userId: UUID, itemId: UUID, text: String?, checked: Boolean?): List<ShoppingItem> {
        val boxId = db.query { requireItem(userId, itemId) }
        return change(boxId) {
            val clean = text?.trim()
            if (clean != null && clean.isEmpty()) throw ApiException(HttpStatusCode.BadRequest, "An item can't be empty.")
            ShoppingItems.update({ ShoppingItems.id eq itemId }) {
                if (clean != null) it[ShoppingItems.text] = clean.take(300)
                if (checked != null) it[ShoppingItems.checked] = checked
            }
        }
    }

    suspend fun delete(userId: UUID, itemId: UUID): List<ShoppingItem> {
        val boxId = db.query { requireItem(userId, itemId) }
        return change(boxId) { ShoppingItems.deleteWhere { id eq itemId } }
    }

    /** Puts items in the given order. Items missing from [itemIds] (say, added meanwhile) keep their place at the end. */
    suspend fun reorder(userId: UUID, boxId: UUID, itemIds: List<UUID>): List<ShoppingItem> = change(boxId) {
        requireMember(userId, boxId)
        val current = list(boxId).map { UUID.fromString(it.id) }
        val ordered = itemIds.filter { it in current }.distinct() + current.filterNot { it in itemIds }
        ordered.forEachIndexed { index, id ->
            ShoppingItems.update({ (ShoppingItems.id eq id) and (ShoppingItems.boxId eq boxId) }) { it[position] = index }
        }
    }

    /** Clears the whole list, or only what's checked off. */
    suspend fun clear(userId: UUID, boxId: UUID, onlyChecked: Boolean): List<ShoppingItem> = change(boxId) {
        requireMember(userId, boxId)
        ShoppingItems.deleteWhere { if (onlyChecked) (ShoppingItems.boxId eq boxId) and (checked eq true) else ShoppingItems.boxId eq boxId }
    }

    /** Runs [block], announces the change, and returns the box's list as it now stands. */
    private suspend fun change(boxId: UUID, block: JdbcTransaction.() -> Unit): List<ShoppingItem> {
        val items = db.query { block(); list(boxId) }
        changedBoxes.tryEmit(boxId)
        return items
    }

    private fun JdbcTransaction.list(boxId: UUID): List<ShoppingItem> =
        ShoppingItems.selectAll()
            .where { ShoppingItems.boxId eq boxId }
            .orderBy(ShoppingItems.position to SortOrder.ASC, ShoppingItems.createdAt to SortOrder.ASC)
            .map {
                ShoppingItem(
                    id = it[ShoppingItems.id].value.toString(),
                    text = it[ShoppingItems.text],
                    checked = it[ShoppingItems.checked],
                    recipeId = it[ShoppingItems.recipeId]?.toString(),
                )
            }

    /** The item's box, or 404 if the item doesn't exist or isn't in one of the user's boxes. */
    private fun JdbcTransaction.requireItem(userId: UUID, itemId: UUID): UUID {
        val boxId = ShoppingItems.selectAll().where { ShoppingItems.id eq itemId }.singleOrNull()?.get(ShoppingItems.boxId)?.value
            ?: throw ApiException(HttpStatusCode.NotFound, "Item not found.")
        runCatching { requireMember(userId, boxId) }.onFailure { throw ApiException(HttpStatusCode.NotFound, "Item not found.") }
        return boxId
    }
}
