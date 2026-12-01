package com.frankegan.recipe_box.shopping

import com.frankegan.recipe_box.ApiException
import com.frankegan.recipe_box.db.Changes
import com.frankegan.recipe_box.db.Deleted
import com.frankegan.recipe_box.db.Write
import com.frankegan.recipe_box.db.ItemAisles
import com.frankegan.recipe_box.db.ShoppingItems
import com.frankegan.recipe_box.db.query
import com.frankegan.recipe_box.db.requireMember
import com.frankegan.recipe_box.model.Aisle
import com.frankegan.recipe_box.model.ShoppingItem
import com.frankegan.recipe_box.model.aisleKey
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.max
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.insert
import java.time.Clock
import java.util.UUID

/**
 * A shopping list per box. Anyone in the box can read and change it, and every
 * change is announced on [changes] so open lists can refresh straight away.
 *
 * Items are sorted into store aisles by [sorter] as they're added or renamed. Each item's aisle is
 * remembered by what it is ("flour"), so the sorter is only asked about things it hasn't seen.
 */
class ShoppingService(
    private val db: Database,
    val changes: Changes = Changes(),
    private val sorter: AisleSorter? = null,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(ShoppingService::class.java)

    suspend fun items(userId: UUID, boxId: UUID): List<ShoppingItem> = db.query {
        requireMember(userId, boxId)
        list(boxId)
    }

    /**
     * Adds [texts] to the end of the list. [ids], made by the app, match [texts] one to one;
     * an id that already exists is skipped, so sending the same items twice adds them once.
     */
    suspend fun add(userId: UUID, boxId: UUID, texts: List<String>, recipeId: UUID?, ids: List<UUID>? = null): List<ShoppingItem> {
        db.query { requireMember(userId, boxId) }
        val learned = sortAisles(boxId, texts)
        return addSorted(userId, boxId, texts, recipeId, ids, learned)
    }

    private suspend fun addSorted(userId: UUID, boxId: UUID, texts: List<String>, recipeId: UUID?, ids: List<UUID>?, learned: Set<String>) = change(boxId) { write ->
        requireMember(userId, boxId)
        if (ids != null && ids.size != texts.size) throw ApiException(HttpStatusCode.BadRequest, "Give one id per item.")
        val existing = ids?.let { ShoppingItems.select(ShoppingItems.id).where { ShoppingItems.id inList it }.map { row -> row[ShoppingItems.id].value }.toSet() }.orEmpty()
        val lines = texts.indices
            .map { ids?.get(it) to texts[it].trim() }
            .filter { (id, text) -> text.isNotEmpty() && id !in existing }
        if (lines.any { it.second.length > 300 }) throw ApiException(HttpStatusCode.BadRequest, "Items must be under 300 characters.")
        val next = (ShoppingItems.select(ShoppingItems.position.max()).where { ShoppingItems.boxId eq boxId }
            .single()[ShoppingItems.position.max()] ?: -1) + 1
        val now = clock.instant()
        ShoppingItems.batchInsert(lines.withIndex()) { (index, line) ->
            val (id, text) = line
            if (id != null) this[ShoppingItems.id] = id
            this[ShoppingItems.boxId] = boxId
            this[ShoppingItems.text] = text
            this[ShoppingItems.position] = next + index
            this[ShoppingItems.recipeId] = recipeId
            this[ShoppingItems.createdBy] = userId
            this[ShoppingItems.createdAt] = now
            this[ShoppingItems.version] = write.version
        }
        restampItemsLike(write, learned)
    }

    /** Changes an item. Moving it to another [aisle] also corrects that aisle for every item like it ("flour"). */
    suspend fun update(userId: UUID, itemId: UUID, text: String?, checked: Boolean?, aisle: Aisle? = null): List<ShoppingItem> {
        val boxId = db.query { requireItem(userId, itemId) }
        val learned = if (text != null) sortAisles(boxId, listOf(text)) else emptySet()
        return change(boxId) { write ->
            val clean = text?.trim()
            if (clean != null && clean.isEmpty()) throw ApiException(HttpStatusCode.BadRequest, "An item can't be empty.")
            if (clean != null || checked != null) {
                ShoppingItems.update({ ShoppingItems.id eq itemId }) {
                    if (clean != null) it[ShoppingItems.text] = clean.take(300)
                    if (checked != null) it[ShoppingItems.checked] = checked
                    it[version] = write.version
                }
            }
            restampItemsLike(write, learned)
            if (aisle != null) {
                val key = aisleKey(ShoppingItems.select(ShoppingItems.text).where { ShoppingItems.id eq itemId }.single()[ShoppingItems.text])
                ItemAisles.deleteWhere { ItemAisles.key eq key }
                ItemAisles.insert {
                    it[ItemAisles.key] = key
                    it[ItemAisles.aisle] = aisle
                    it[ItemAisles.createdAt] = clock.instant()
                }
                restampItemsLike(write, setOf(key))
            }
        }
    }

    suspend fun delete(userId: UUID, itemId: UUID): List<ShoppingItem> {
        val boxId = db.query { requireItem(userId, itemId) }
        return change(boxId) { write ->
            write.deleted(Deleted.SHOPPING_ITEM, boxId, listOf(itemId))
            ShoppingItems.deleteWhere { id eq itemId }
        }
    }

    /** Puts items in the given order. Items missing from [itemIds] (say, added meanwhile) keep their place at the end. */
    suspend fun reorder(userId: UUID, boxId: UUID, itemIds: List<UUID>): List<ShoppingItem> = change(boxId) { write ->
        requireMember(userId, boxId)
        val current = list(boxId).map { UUID.fromString(it.id) }
        val ordered = itemIds.filter { it in current }.distinct() + current.filterNot { it in itemIds }
        ordered.forEachIndexed { index, id ->
            ShoppingItems.update({ (ShoppingItems.id eq id) and (ShoppingItems.boxId eq boxId) }) {
                it[position] = index
                it[version] = write.version
            }
        }
    }

    /** Clears the whole list, or only what's checked off. */
    suspend fun clear(userId: UUID, boxId: UUID, onlyChecked: Boolean): List<ShoppingItem> = change(boxId) { write ->
        requireMember(userId, boxId)
        val cleared = if (onlyChecked) (ShoppingItems.boxId eq boxId) and (ShoppingItems.checked eq true) else ShoppingItems.boxId eq boxId
        write.deleted(Deleted.SHOPPING_ITEM, boxId, ShoppingItems.select(ShoppingItems.id).where(cleared).map { it[ShoppingItems.id].value })
        ShoppingItems.deleteWhere { cleared }
    }

    /** Runs [block], announces the change, and returns the box's list as it now stands. */
    private suspend fun change(boxId: UUID, block: JdbcTransaction.(Write) -> Unit): List<ShoppingItem> =
        changes.record(db) { write -> write.touch(boxId); block(write); list(boxId) }

    /**
     * An item's aisle is looked up by what it is ("flour"), so learning or changing the aisle of [keys]
     * changes every item like them, in every box. Stamps those so apps fetch them again.
     * (This reads every item's text, which is fine for a family's lists.)
     */
    private fun JdbcTransaction.restampItemsLike(write: Write, keys: Set<String>) {
        if (keys.isEmpty()) return
        val like = ShoppingItems.select(ShoppingItems.id, ShoppingItems.boxId, ShoppingItems.text)
            .filter { aisleKey(it[ShoppingItems.text]) in keys }
        if (like.isEmpty()) return
        like.map { it[ShoppingItems.boxId].value }.distinct().forEach(write::touch)
        ShoppingItems.update({ ShoppingItems.id inList like.map { it[ShoppingItems.id].value } }) { it[version] = write.version }
    }

    private fun JdbcTransaction.list(boxId: UUID): List<ShoppingItem> =
        ShoppingItems.selectAll()
            .where { ShoppingItems.boxId eq boxId }
            .orderBy(ShoppingItems.position to SortOrder.ASC, ShoppingItems.createdAt to SortOrder.ASC)
            .toList()
            .withAisles()

    /**
     * Asks the sorter about [texts], and anything else on the box's list, whose aisle isn't known yet,
     * and remembers the answers, returning what it learned. Never fails: if the sorter can't help, those
     * items just stay in "Other" and are asked about again next time.
     */
    private suspend fun sortAisles(boxId: UUID, texts: List<String>): Set<String> {
        val sorter = sorter ?: return emptySet()
        val unknown = db.query {
            val onList = ShoppingItems.select(ShoppingItems.text).where { ShoppingItems.boxId eq boxId }.map { it[ShoppingItems.text] }
            val keys = (texts + onList).map(::aisleKey).filter { it.isNotEmpty() }.distinct()
            keys - ItemAisles.select(ItemAisles.key).where { ItemAisles.key inList keys }.map { it[ItemAisles.key] }.toSet()
        }
        if (unknown.isEmpty()) return emptySet()
        val sorted = try {
            sorter.sort(unknown)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Couldn't sort ${unknown.size} shopping items into aisles: ${e.message}")
            return emptySet()
        }
        val now = clock.instant()
        db.query {
            ItemAisles.batchInsert(sorted.entries, ignore = true) { (key, aisle) ->
                this[ItemAisles.key] = key
                this[ItemAisles.aisle] = aisle
                this[ItemAisles.createdAt] = now
            }
        }
        return sorted.keys
    }

    /** The item's box, or 404 if the item doesn't exist or isn't in one of the user's boxes. */
    private fun JdbcTransaction.requireItem(userId: UUID, itemId: UUID): UUID {
        val boxId = ShoppingItems.selectAll().where { ShoppingItems.id eq itemId }.singleOrNull()?.get(ShoppingItems.boxId)?.value
            ?: throw ApiException(HttpStatusCode.NotFound, "Item not found.")
        runCatching { requireMember(userId, boxId) }.onFailure { throw ApiException(HttpStatusCode.NotFound, "Item not found.") }
        return boxId
    }
}

/** These shopping-list rows as items, each with its aisle if it's known. */
internal fun List<ResultRow>.withAisles(): List<ShoppingItem> {
    val keys = map { aisleKey(it[ShoppingItems.text]) }
    val aisles = ItemAisles.selectAll().where { ItemAisles.key inList keys.distinct() }
        .associate { it[ItemAisles.key] to it[ItemAisles.aisle] }
    return mapIndexed { i, row ->
        ShoppingItem(
            id = row[ShoppingItems.id].value.toString(),
            text = row[ShoppingItems.text],
            checked = row[ShoppingItems.checked],
            recipeId = row[ShoppingItems.recipeId]?.toString(),
            aisle = aisles[keys[i]] ?: Aisle.OTHER,
        )
    }
}
