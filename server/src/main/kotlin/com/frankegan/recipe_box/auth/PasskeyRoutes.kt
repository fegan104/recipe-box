package com.frankegan.recipe_box.auth

import com.frankegan.recipe_box.SIGN_IN_LIMIT
import com.frankegan.recipe_box.config.SignInConfig
import com.frankegan.recipe_box.model.PasskeyFinish
import com.frankegan.recipe_box.model.PasskeySignUpRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.addJsonObject

fun Route.passkeyRoutes(passkeys: PasskeyService) {
    route("/auth/passkey") {
        // Starting checks an invite code (which can be guessed) and saves a prompt, so it's
        // limited. Finishing needs a device's signature over a one-time challenge, which can't be.
        rateLimit(SIGN_IN_LIMIT) {
            post("/sign-up/start") { call.respond(passkeys.startSignUp(call.receive<PasskeySignUpRequest>())) }
            post("/sign-in/start") { call.respond(passkeys.startSignIn()) }
        }
        post("/sign-up/finish") { call.respond(HttpStatusCode.Created, passkeys.finishSignUp(call.receive<PasskeyFinish>())) }
        post("/sign-in/finish") { call.respond(passkeys.finishSignIn(call.receive<PasskeyFinish>())) }
        authenticate(AUTH_SESSION) {
            post("/add/start") { call.respond(passkeys.startAdding(call.currentUser())) }
            post("/add/finish") {
                passkeys.finishAdding(call.currentUser(), call.receive<PasskeyFinish>())
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}

/**
 * Digital Asset Links: tells Android that the app signed with these certificates may use
 * this site's passkeys. Android fetches it from the site when the app is installed.
 * Google Password Manager checks get_login_creds; Bitwarden checks handle_all_urls.
 */
fun Route.assetLinks(config: SignInConfig) {
    val body = buildJsonArray {
        addJsonObject {
            putJsonArray("relation") {
                add("delegate_permission/common.get_login_creds")
                add("delegate_permission/common.handle_all_urls")
            }
            putJsonObject("target") {
                put("namespace", "android_app")
                put("package_name", "com.frankegan.recipe_box")
                putJsonArray("sha256_cert_fingerprints") { config.androidCertSha256.forEach { add(it.uppercase()) } }
            }
        }
    }.toString()
    get("/.well-known/assetlinks.json") { call.respondText(body, ContentType.Application.Json) }
}
