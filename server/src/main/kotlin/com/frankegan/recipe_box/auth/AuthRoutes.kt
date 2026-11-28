package com.frankegan.recipe_box.auth

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.auth.parseAuthorizationHeader
import io.ktor.server.auth.principal
import io.ktor.http.auth.HttpAuthHeader
import io.ktor.server.application.install
import io.ktor.server.response.respond
import io.ktor.server.application.ApplicationCall
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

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

fun ApplicationCall.currentUser(): UserPrincipal =
    principal<UserPrincipal>() ?: error("No authenticated user on this route")

private fun ApplicationCall.bearerToken(): String? =
    (request.parseAuthorizationHeader() as? HttpAuthHeader.Single)
        ?.takeIf { it.authScheme.equals("Bearer", ignoreCase = true) }
        ?.blob
