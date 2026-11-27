package com.frankegan.recipe_box

import com.frankegan.recipe_box.auth.AuthService
import com.frankegan.recipe_box.db.BoxMembers
import com.frankegan.recipe_box.db.Invites
import com.frankegan.recipe_box.db.RecipeBoxes
import com.frankegan.recipe_box.auth.SoftwareAuthenticator
import com.frankegan.recipe_box.model.PasskeyCeremony
import com.frankegan.recipe_box.model.PasskeyFinish
import com.frankegan.recipe_box.model.PasskeySignUpRequest
import io.ktor.client.statement.HttpResponse
import io.ktor.http.isSuccess
import com.frankegan.recipe_box.model.SessionResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.Instant
import java.util.UUID

/** A signed-up test user and a client that sends their session token as JSON. */
class TestUser(val client: HttpClient, val id: String, val token: String)

/**
 * Registers a user through the API. The first user uses the first-run invite. Later
 * users borrow an invite to an existing box and are taken back out of it, so each
 * test user starts with only their own box.
 */
suspend fun ApplicationTestBuilder.signUp(db: Database, username: String): TestUser {
    val borrowedBox = transaction(db) { RecipeBoxes.selectAll().firstOrNull()?.get(RecipeBoxes.id) }
    val code = if (borrowedBox == null) AuthService(db).bootstrapInvite()!! else {
        val code = "TEST${UUID.randomUUID().toString().take(8).uppercase()}".filter { it.isLetterOrDigit() }
        transaction(db) {
            Invites.insert {
                it[token] = code
                it[boxId] = borrowedBox
                it[createdAt] = Instant.now()
                it[expiresAt] = Instant.now().plusSeconds(60)
            }
        }
        code
    }
    val anonymous = createClient { install(ContentNegotiation) { json() } }
    val session = anonymous.passkeySignUp(code, username).body<SessionResponse>()
    if (borrowedBox != null) transaction(db) {
        BoxMembers.deleteWhere { (boxId eq borrowedBox) and (userId eq UUID.fromString(session.user.id)) }
    }
    val client = createClient {
        install(ContentNegotiation) { json() }
        defaultRequest {
            bearerAuth(session.token)
            contentType(ContentType.Application.Json)
        }
    }
    return TestUser(client, session.user.id, session.token)
}

/**
 * Creates an account through the API with a new passkey from [phone]. Returns the finishing
 * response, or the starting one if that already failed (a bad code or username).
 */
suspend fun HttpClient.passkeySignUp(
    code: String,
    username: String,
    displayName: String = username.replaceFirstChar { it.uppercase() },
    phone: SoftwareAuthenticator = SoftwareAuthenticator(),
): HttpResponse {
    val start = post("/auth/passkey/sign-up/start") {
        contentType(ContentType.Application.Json)
        setBody(PasskeySignUpRequest(code, username, displayName))
    }
    if (!start.status.isSuccess()) return start
    val prompt = start.body<PasskeyCeremony>()
    return post("/auth/passkey/sign-up/finish") {
        contentType(ContentType.Application.Json)
        setBody(PasskeyFinish(prompt.ceremonyId, phone.create(prompt.options)))
    }
}

/** Signs in through the API with [phone]'s passkey. */
suspend fun HttpClient.passkeySignIn(phone: SoftwareAuthenticator): HttpResponse {
    val prompt = post("/auth/passkey/sign-in/start") { contentType(ContentType.Application.Json) }.body<PasskeyCeremony>()
    return post("/auth/passkey/sign-in/finish") {
        contentType(ContentType.Application.Json)
        setBody(PasskeyFinish(prompt.ceremonyId, phone.get(prompt.options)))
    }
}
