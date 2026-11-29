package com.frankegan.recipe_box.importer

import com.frankegan.recipe_box.auth.AUTH_SESSION
import com.frankegan.recipe_box.model.ImportFilesRequest
import com.frankegan.recipe_box.model.ImportRequest
import com.frankegan.recipe_box.recipes.userId
import com.frankegan.recipe_box.recipes.uuid
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

fun Route.importRoutes(imports: ImportService) = authenticate(AUTH_SESSION) {
    post("/boxes/{boxId}/import") {
        val request = call.receive<ImportRequest>()
        call.respond(imports.import(call.userId, call.uuid("boxId"), request.input, request.fresh))
    }
    /** One PDF, or photos of the recipe's pages in order. Allowed a bigger body than other routes; see [IMPORT_FILES_LIMIT]. */
    post("/boxes/{boxId}/import/files") {
        val request = call.receive<ImportFilesRequest>()
        call.respond(imports.importFiles(call.userId, call.uuid("boxId"), request.files))
    }
}

/** The request size allowed for importing files: 15 MB of photos or PDF, plus base64's extra third. */
const val IMPORT_FILES_LIMIT = 21L * 1024 * 1024
