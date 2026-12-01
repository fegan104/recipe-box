package com.frankegan.recipe_box.sync

import com.frankegan.recipe_box.auth.AUTH_SESSION
import com.frankegan.recipe_box.db.BoxMembers
import com.frankegan.recipe_box.db.Changes
import com.frankegan.recipe_box.db.Deleted
import com.frankegan.recipe_box.db.Deletions
import com.frankegan.recipe_box.db.SyncClock
import com.frankegan.recipe_box.db.snapshot
import com.frankegan.recipe_box.db.RecipeBoxes
import com.frankegan.recipe_box.db.Recipes
import com.frankegan.recipe_box.db.ShoppingItems
import com.frankegan.recipe_box.db.query
import com.frankegan.recipe_box.model.BoxShopping
import com.frankegan.recipe_box.model.SyncChanges
import com.frankegan.recipe_box.model.SyncData
import com.frankegan.recipe_box.model.SyncedShoppingItem
import com.frankegan.recipe_box.recipes.toBox
import com.frankegan.recipe_box.recipes.toRecipe
import com.frankegan.recipe_box.recipes.userId
import com.frankegan.recipe_box.shopping.withAisles
import io.ktor.http.HttpHeaders
import io.ktor.server.auth.authenticate
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.sse.SSEServerContent
import io.ktor.server.sse.heartbeat
import io.ktor.sse.ServerSentEvent
import kotlinx.coroutines.flow.filter
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * For the app's offline copy: `GET /changes?since=` returns what changed since the version the app
 * has, and `GET /events` sends a "changed" event (whose data is the new version) whenever any of it
 * changes, so the app knows to fetch it. `GET /sync`, everything at once, is for apps from before
 * `/changes`.
 */
fun Route.syncRoutes(db: Database, changes: Changes) = authenticate(AUTH_SESSION) {
    get("/changes") { call.respond(db.changesSince(call.userId, call.request.queryParameters["since"]?.toLongOrNull() ?: 0)) }
    get("/sync") { call.respond(db.everything(call.userId)) }
    get("/events") {
        val userId = call.userId
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.response.header("X-Accel-Buffering", "no")
        call.respond(
            SSEServerContent(call) {
                heartbeat { period = 25.seconds }
                send(ServerSentEvent(event = "ready"))
                changes.all.filter { userId in it.userIds }.collect { send(ServerSentEvent(it.version.toString(), event = "changed")) }
            },
        )
    }
}

private suspend fun Database.everything(userId: UUID): SyncData = query {
    val boxes = (RecipeBoxes innerJoin BoxMembers).selectAll().where { BoxMembers.userId eq userId }.map { it.toBox() }
    val boxIds = boxes.map { UUID.fromString(it.id) }
    val recipes = Recipes.selectAll().where { Recipes.boxId inList boxIds }.map { it.toRecipe() }
    val items = ShoppingItems.selectAll()
        .where { ShoppingItems.boxId inList boxIds }
        .orderBy(ShoppingItems.position to SortOrder.ASC, ShoppingItems.createdAt to SortOrder.ASC)
        .toList()
        .let { rows -> rows.map { it[ShoppingItems.boxId].value.toString() }.zip(rows.withAisles()) }
        .groupBy({ it.first }, { it.second })
    SyncData(boxes, recipes, boxes.map { BoxShopping(it.id, items[it.id].orEmpty()) })
}

/**
 * Everything in the user's boxes stamped after [since], plus every box they joined since then in
 * full, and what was deleted. Starting from nothing (or from a version this server never reached,
 * say after a restore) it's everything, marked full.
 */
private suspend fun Database.changesSince(userId: UUID, since: Long): SyncChanges = snapshot {
    val now = SyncClock.selectAll().single()[SyncClock.version]
    val full = since <= 0 || since > now
    val after = if (full) -1 else since
    val memberships = BoxMembers.selectAll().where { BoxMembers.userId eq userId }.toList()
    val boxIds = memberships.map { it[BoxMembers.boxId].value }
    val joined = memberships.filter { it[BoxMembers.version] > after }.map { it[BoxMembers.boxId].value }
    // Rows of the user's boxes that changed, or of boxes they've only just joined.
    fun changed(box: Column<EntityID<UUID>>, version: Column<Long>) =
        (box inList boxIds) and ((version greater after) or (box inList joined))

    val boxes = RecipeBoxes.selectAll().where { changed(RecipeBoxes.id, RecipeBoxes.version) }.map { it.toBox() }
    val recipes = Recipes.selectAll().where { changed(Recipes.boxId, Recipes.version) }.map { it.toRecipe() }
    val itemRows = ShoppingItems.selectAll().where { changed(ShoppingItems.boxId, ShoppingItems.version) }.toList()
    val shopping = itemRows.zip(itemRows.withAisles()) { row, item ->
        SyncedShoppingItem(row[ShoppingItems.boxId].value.toString(), row[ShoppingItems.position], item)
    }
    // Deleted and then made again (an app retrying something it already sent) means it's there after all.
    val sent = (recipes.map { it.id } + shopping.map { it.item.id }).toSet()
    val deleted = if (full) emptyList() else Deletions.selectAll()
        .where { (Deletions.boxId inList boxIds) and (Deletions.version greater after) }
        .map { it[Deletions.kind] to it[Deletions.id].toString() }
        .filter { (_, id) -> id !in sent }
    SyncChanges(
        version = now,
        full = full,
        boxIds = boxIds.map { it.toString() },
        boxes = boxes,
        recipes = recipes,
        shopping = shopping,
        deletedRecipes = deleted.filter { it.first == Deleted.RECIPE }.map { it.second },
        deletedItems = deleted.filter { it.first == Deleted.SHOPPING_ITEM }.map { it.second },
    )
}
