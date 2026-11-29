package com.frankegan.recipe_box.shopping

import com.frankegan.recipe_box.auth.AUTH_SESSION
import com.frankegan.recipe_box.db.query
import com.frankegan.recipe_box.db.requireMember
import com.frankegan.recipe_box.model.AddShoppingItems
import com.frankegan.recipe_box.model.ReorderShoppingItems
import com.frankegan.recipe_box.model.UpdateShoppingItem
import com.frankegan.recipe_box.recipes.toUuid
import com.frankegan.recipe_box.recipes.userId
import com.frankegan.recipe_box.recipes.uuid
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.sse.heartbeat
import io.ktor.server.sse.SSEServerContent
import io.ktor.server.response.header
import io.ktor.http.HttpHeaders
import io.ktor.sse.ServerSentEvent
import kotlinx.coroutines.flow.filter
import org.jetbrains.exposed.v1.jdbc.Database
import kotlin.time.Duration.Companion.seconds

fun Route.shoppingRoutes(shopping: ShoppingService, db: Database) = authenticate(AUTH_SESSION) {
    route("/boxes/{boxId}/shopping") {
        get { call.respond(shopping.items(call.userId, call.uuid("boxId"))) }
        post {
            val request = call.receive<AddShoppingItems>()
            call.respond(shopping.add(call.userId, call.uuid("boxId"), request.texts, request.recipeId?.toUuid(), request.ids?.map { it.toUuid() }))
        }
        put("/order") {
            val ids = call.receive<ReorderShoppingItems>().itemIds.map { it.toUuid() }
            call.respond(shopping.reorder(call.userId, call.uuid("boxId"), ids))
        }
        /** `?checked=true` clears only what's checked off. */
        delete {
            val onlyChecked = call.request.queryParameters["checked"] == "true"
            call.respond(shopping.clear(call.userId, call.uuid("boxId"), onlyChecked))
        }
        /**
         * Live updates: a "changed" event whenever anything in this box changes.
         * Clients fetch the list again when they get one. Older apps use this; newer ones use /events.
         */
        get("/events") {
            // Check membership before the stream starts; once it has, the response is already 200.
            val boxId = call.uuid("boxId")
            db.query { requireMember(call.userId, boxId) }
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.response.header("X-Accel-Buffering", "no")
            call.respond(
                SSEServerContent(call) {
                    heartbeat { period = 25.seconds }
                    send(ServerSentEvent(event = "ready"))
                    shopping.changes.all.filter { it.boxId == boxId }.collect { send(ServerSentEvent(event = "changed")) }
                },
            )
        }
    }
    route("/shopping/{itemId}") {
        patch {
            val request = call.receive<UpdateShoppingItem>()
            call.respond(shopping.update(call.userId, call.uuid("itemId"), request.text, request.checked, request.aisle))
        }
        delete { call.respond(shopping.delete(call.userId, call.uuid("itemId"))) }
    }
}
