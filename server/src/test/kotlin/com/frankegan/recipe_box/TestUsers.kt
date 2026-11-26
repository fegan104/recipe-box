package com.frankegan.recipe_box

import com.frankegan.recipe_box.auth.AuthService
import com.frankegan.recipe_box.db.BoxMembers
import com.frankegan.recipe_box.db.Invites
import com.frankegan.recipe_box.db.RecipeBoxes
import com.frankegan.recipe_box.model.RegisterRequest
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
    val session = anonymous.post("/auth/register") {
        contentType(ContentType.Application.Json)
        setBody(RegisterRequest(code, username, username.replaceFirstChar { it.uppercase() }, "password123"))
    }.body<SessionResponse>()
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
