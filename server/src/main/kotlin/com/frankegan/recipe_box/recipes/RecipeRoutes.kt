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
            call.respond(HttpStatusCode.Created, recipes.createBox(call.userId, call.receive<BoxRequest>().name))
        }
        route("/{boxId}") {
            put { call.respond(recipes.renameBox(call.userId, call.uuid("boxId"), call.receive<BoxRequest>().name)) }
            delete {
                recipes.deleteBox(call.userId, call.uuid("boxId"))
                call.respond(HttpStatusCode.NoContent)
            }
            get("/recipes") { call.respond(recipes.recipes(call.userId, call.uuid("boxId"))) }
            post("/recipes") {
                val recipe = recipes.createRecipe(call.userId, call.uuid("boxId"), call.receive<RecipeContent>())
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
            val toBox = call.receive<CopyRecipeRequest>().boxId.toUuid()
            call.respond(HttpStatusCode.Created, recipes.copyRecipe(call.userId, call.uuid("recipeId"), toBox))
        }
    }
}

internal val ApplicationCall.userId: UUID get() = currentUser().id

internal fun ApplicationCall.uuid(name: String): UUID = parameters[name].orEmpty().toUuid()

internal fun String.toUuid(): UUID =
    runCatching { UUID.fromString(this) }.getOrNull() ?: throw ApiException(HttpStatusCode.NotFound, "Not found.")
