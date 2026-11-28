package com.frankegan.recipe_box.recipes

import com.frankegan.recipe_box.ApiException
import com.frankegan.recipe_box.auth.AUTH_SESSION
import com.frankegan.recipe_box.auth.currentUser
import com.frankegan.recipe_box.model.BoxRequest
import com.frankegan.recipe_box.model.CopyRecipeRequest
import com.frankegan.recipe_box.model.RecipeContent
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.application.ApplicationCall
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import java.util.UUID

fun Route.recipeRoutes(recipes: RecipeService) = authenticate(AUTH_SESSION) {
    route("/boxes") {
        get { call.respond(recipes.boxes(call.userId)) }
        post {
            val request = call.receive<BoxRequest>()
            call.respond(HttpStatusCode.Created, recipes.createBox(call.userId, request.name, request.id?.toUuid()))
        }
        route("/{boxId}") {
            put { call.respond(recipes.renameBox(call.userId, call.uuid("boxId"), call.receive<BoxRequest>().name)) }
            delete {
                recipes.deleteBox(call.userId, call.uuid("boxId"))
                call.respond(HttpStatusCode.NoContent)
            }
            get("/recipes") { call.respond(recipes.recipes(call.userId, call.uuid("boxId"))) }
            /** `?id=` gives the new recipe an id made by the app. */
            post("/recipes") {
                val id = call.request.queryParameters["id"]?.toUuid()
                val recipe = recipes.createRecipe(call.userId, call.uuid("boxId"), call.receive<RecipeContent>(), id)
                call.respond(HttpStatusCode.Created, recipe)
            }
        }
    }
    /** `?q=words` searches all your boxes; add `&boxId=` to search just one. */
    get("/search") {
        val query = call.request.queryParameters["q"].orEmpty()
        val boxId = call.request.queryParameters["boxId"]?.toUuid()
        call.respond(recipes.search(call.userId, query, boxId))
    }
    route("/recipes/{recipeId}") {
        get { call.respond(recipes.recipe(call.userId, call.uuid("recipeId"))) }
        put { call.respond(recipes.updateRecipe(call.userId, call.uuid("recipeId"), call.receive<RecipeContent>())) }
        delete {
            recipes.deleteRecipe(call.userId, call.uuid("recipeId"))
            call.respond(HttpStatusCode.NoContent)
        }
        post("/copy") {
            val request = call.receive<CopyRecipeRequest>()
            val copy = recipes.copyRecipe(call.userId, call.uuid("recipeId"), request.boxId.toUuid(), request.id?.toUuid())
            call.respond(HttpStatusCode.Created, copy)
        }
    }
}

internal val ApplicationCall.userId: UUID get() = currentUser().id

internal fun ApplicationCall.uuid(name: String): UUID = parameters[name].orEmpty().toUuid()

internal fun String.toUuid(): UUID =
    runCatching { UUID.fromString(this) }.getOrNull() ?: throw ApiException(HttpStatusCode.NotFound, "Not found.")
