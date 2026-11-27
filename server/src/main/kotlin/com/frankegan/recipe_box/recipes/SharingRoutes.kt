package com.frankegan.recipe_box.recipes

import com.frankegan.recipe_box.ApiException
import com.frankegan.recipe_box.auth.AUTH_SESSION
import com.frankegan.recipe_box.auth.currentUser
import io.ktor.server.application.ApplicationCall
import com.frankegan.recipe_box.model.JoinRequest
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.plugins.ratelimit.rateLimit
import com.frankegan.recipe_box.SIGN_IN_LIMIT

fun Route.sharingRoutes(sharing: SharingService) = authenticate(AUTH_SESSION) {
    post("/boxes/{boxId}/invites") {
        call.refuseReviewer()
        call.respond(HttpStatusCode.Created, sharing.createInvite(call.userId, call.uuid("boxId")))
    }
    get("/boxes/{boxId}/members") {
        call.respond(sharing.members(call.userId, call.uuid("boxId")))
    }
    delete("/boxes/{boxId}/members/{userId}") {
        sharing.removeMember(call.userId, call.uuid("boxId"), call.uuid("userId"))
        call.respond(HttpStatusCode.NoContent)
    }
    /** An invite to the app: creates an account without joining a box. */
    post("/invites") {
        call.refuseReviewer()
        call.respond(HttpStatusCode.Created, sharing.createAppInvite(call.userId))
    }
    rateLimit(SIGN_IN_LIMIT) {
        // The code goes in the body, not the URL, so it stays out of request logs.
        post("/invites/join") {
            call.respond(sharing.join(call.userId, call.receive<JoinRequest>().code))
        }
    }
}

/** The app-review account can't invite anyone, so the shared review code can't let new people in. */
private fun ApplicationCall.refuseReviewer() {
    if (currentUser().isReviewer) throw ApiException(HttpStatusCode.Forbidden, "The review account can't invite people.")
}
