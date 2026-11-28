package com.frankegan.recipe_box.sync

import com.frankegan.recipe_box.auth.AUTH_SESSION
import com.frankegan.recipe_box.db.BoxMembers
import com.frankegan.recipe_box.db.Changes
import com.frankegan.recipe_box.db.RecipeBoxes
import com.frankegan.recipe_box.db.Recipes
import com.frankegan.recipe_box.db.ShoppingItems
import com.frankegan.recipe_box.db.query
import com.frankegan.recipe_box.model.BoxShopping
import com.frankegan.recipe_box.model.SyncData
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
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * For the app's offline copy: `GET /sync` returns everything the user can see, and
 * `GET /events` sends a "changed" event whenever any of it changes, so the app knows to sync.
 */
fun Route.syncRoutes(db: Database, changes: Changes) = authenticate(AUTH_SESSION) {
    get("/sync") { call.respond(db.everything(call.userId)) }
    get("/events") {
        val userId = call.userId
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.response.header("X-Accel-Buffering", "no")
        call.respond(
            SSEServerContent(call) {
                heartbeat { period = 25.seconds }
                send(ServerSentEvent(event = "ready"))
                changes.all.filter { userId in it.userIds }.collect { send(ServerSentEvent(event = "changed")) }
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
