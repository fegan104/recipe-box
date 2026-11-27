package com.frankegan.recipe_box.auth

import com.frankegan.recipe_box.model.CodeRequest
import com.frankegan.recipe_box.model.RegisterRequest
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.basic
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

const val AUTH_LOGIN = "login"
const val AUTH_SESSION = "session"

fun Application.installAuth(auth: AuthService) {
    install(Authentication) {
        // Only used by POST /auth/login to trade a username and password for a session token.
        basic(AUTH_LOGIN) {
            realm = "recipe-box"
            validate { credentials -> auth.verifyPassword(credentials.name, credentials.password) }
        }
        // Every other authenticated endpoint.
        bearer(AUTH_SESSION) {
            realm = "recipe-box"
            authenticate { credential -> auth.userForToken(credential.token) }
        }
    }
}

fun Route.authRoutes(auth: AuthService) {
    route("/auth") {
        // Rate-limited before the password check, so failed guesses count too.
        rateLimit(SIGN_IN_LIMIT) {
            post("/code") {
                call.respond(auth.checkCode(call.receive<CodeRequest>().code))
            }
            post("/register") {
                val response = auth.register(call.receive<RegisterRequest>())
                call.respond(HttpStatusCode.Created, response)
            }
            authenticate(AUTH_LOGIN) {
                post("/login") {
                    call.respond(auth.login(call.currentUser()))
                }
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
