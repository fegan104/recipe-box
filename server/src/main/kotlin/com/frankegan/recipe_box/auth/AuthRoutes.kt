package com.frankegan.recipe_box.auth

import com.frankegan.recipe_box.model.CodeRequest
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.auth.parseAuthorizationHeader
import io.ktor.server.auth.principal
import io.ktor.http.auth.HttpAuthHeader
import io.ktor.server.application.install
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.application.ApplicationCall
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.plugins.ratelimit.rateLimit
import com.frankegan.recipe_box.SIGN_IN_LIMIT
import com.frankegan.recipe_box.ApiException

const val AUTH_SESSION = "session"

fun Application.installAuth(auth: AuthService) {
    install(Authentication) {
        // Every authenticated endpoint: the session token from signing in.
        bearer(AUTH_SESSION) {
            realm = "recipe-box"
            authenticate { credential -> auth.userForToken(credential.token) }
        }
    }
}

fun Route.authRoutes(auth: AuthService) {
    route("/auth") {
        // Codes can be guessed, so tries are limited.
        rateLimit(SIGN_IN_LIMIT) {
            post("/code") {
                call.respond(auth.checkCode(call.receive<CodeRequest>().code))
            }
        }
        authenticate(AUTH_SESSION) {
            post("/logout") {
                call.bearerToken()?.let { auth.logout(it) }
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
    authenticate(AUTH_SESSION) {
        get("/me") {
            call.respond(call.currentUser().toDto())
        }
    }
}

/**
 * Stops the app-review account here. Its code is shared with app-store reviewers, so it
 * can't do anything that lets people in or spends the Gemini quota.
 */
fun ApplicationCall.refuseReviewer(message: String) {
    if (currentUser().isReviewer) throw ApiException(HttpStatusCode.Forbidden, message)
}

fun ApplicationCall.currentUser(): UserPrincipal =
    principal<UserPrincipal>() ?: error("No authenticated user on this route")

private fun ApplicationCall.bearerToken(): String? =
    (request.parseAuthorizationHeader() as? HttpAuthHeader.Single)
        ?.takeIf { it.authScheme.equals("Bearer", ignoreCase = true) }
        ?.blob
