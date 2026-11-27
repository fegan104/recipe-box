package com.frankegan.recipe_box.importer

import com.frankegan.recipe_box.auth.AUTH_SESSION
import com.frankegan.recipe_box.IMPORT_LIMIT
import io.ktor.server.plugins.ratelimit.rateLimit
import com.frankegan.recipe_box.model.ImportRequest
import com.frankegan.recipe_box.recipes.userId
import com.frankegan.recipe_box.recipes.uuid
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

fun Route.importRoutes(imports: ImportService) = authenticate(AUTH_SESSION) {
    // Each import can be a Gemini call, so each account gets a generous allowance.
    rateLimit(IMPORT_LIMIT) {
        importRoute(imports)
    }
}

private fun Route.importRoute(imports: ImportService) {
    post("/boxes/{boxId}/import") {
        val request = call.receive<ImportRequest>()
        call.respond(imports.import(call.userId, call.uuid("boxId"), request.input, request.fresh))
    }
}
