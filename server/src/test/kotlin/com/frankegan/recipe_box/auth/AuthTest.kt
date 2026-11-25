package com.frankegan.recipe_box.auth

import com.frankegan.recipe_box.TestDatabase
import com.frankegan.recipe_box.db.BoxMembers
import com.frankegan.recipe_box.db.RecipeBoxes
import com.frankegan.recipe_box.model.ApiError
import com.frankegan.recipe_box.model.RegisterRequest
import com.frankegan.recipe_box.model.SessionResponse
import com.frankegan.recipe_box.model.User
import com.frankegan.recipe_box.module
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.basicAuth
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AuthTest {

    private fun authTest(block: suspend ApplicationTestBuilder.(db: Database, client: HttpClient, invite: String) -> Unit) {
        val db = TestDatabase.fresh()
        testApplication {
            application { module(db) }
            startApplication()
            val client = createClient { install(ContentNegotiation) { json() } }
            val invite = assertNotNull(AuthService(db).bootstrapInvite())
            block(db, client, invite)
        }
    }

    private suspend fun HttpClient.register(invite: String, username: String = "alex", password: String = "correct horse") =
        post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest(invite, username, "Alex", password))
        }

    @Test
    fun registerThenUseSession() = authTest { db, client, invite ->
        val response = client.register(invite)
        assertEquals(HttpStatusCode.Created, response.status)
        val session = response.body<SessionResponse>()
        assertEquals("alex", session.user.username)

        val me = client.get("/me") { bearerAuth(session.token) }
        assertEquals(HttpStatusCode.OK, me.status)
        assertEquals(session.user, me.body<User>())

        // New users get a box of their own.
        transaction(db) {
            val box = RecipeBoxes.selectAll().single()
            assertEquals("Alex's Recipes", box[RecipeBoxes.name])
            assertEquals(1, BoxMembers.selectAll().where { BoxMembers.boxId eq box[RecipeBoxes.id] }.count())
        }
    }

    @Test
    fun bootstrapInviteStopsOnceSomeoneSignsUp() = authTest { db, client, invite ->
        client.register(invite)
        assertNull(AuthService(db).bootstrapInvite())
    }

    @Test
    fun firstRunInviteStopsWorkingOnceSomeoneSignsUp() = authTest { _, client, invite ->
        client.register(invite, username = "alex")
        assertEquals(HttpStatusCode.Forbidden, client.register(invite, username = "sam").status)
    }

    @Test
    fun inviteCodesIgnoreCaseAndDashes() = authTest { _, client, invite ->
        assertEquals(HttpStatusCode.Created, client.register(" ${invite.lowercase().replace("-", "")} ").status)
    }

    @Test
    fun unknownInviteIsRejected() = authTest { _, client, _ ->
        assertEquals(HttpStatusCode.Forbidden, client.register("not-a-real-invite").status)
    }

    @Test
    fun weakInputIsRejected() = authTest { _, client, invite ->
        val shortPassword = client.register(invite, password = "short")
        assertEquals(HttpStatusCode.BadRequest, shortPassword.status)
        assertEquals("Password must be at least 8 characters.", shortPassword.body<ApiError>().message)

        assertEquals(HttpStatusCode.BadRequest, client.register(invite, username = "no spaces!").status)
        // The invite wasn't used up by the failed attempts.
        assertEquals(HttpStatusCode.Created, client.register(invite).status)
    }

    @Test
    fun loginWithBasicAuthReturnsNewSession() = authTest { _, client, invite ->
        client.register(invite)

        val login = client.post("/auth/login") { basicAuth("ALEX", "correct horse") }
        assertEquals(HttpStatusCode.OK, login.status)
        val token = login.body<SessionResponse>().token
        assertEquals(HttpStatusCode.OK, client.get("/me") { bearerAuth(token) }.status)
    }

    @Test
    fun wrongPasswordOrUnknownUserIsUnauthorized() = authTest { _, client, invite ->
        client.register(invite)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/auth/login") { basicAuth("alex", "wrong password") }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/auth/login") { basicAuth("nobody", "correct horse") }.status)
    }

    @Test
    fun logoutRevokesToken() = authTest { _, client, invite ->
        val token = client.register(invite).body<SessionResponse>().token
        assertEquals(HttpStatusCode.NoContent, client.post("/auth/logout") { bearerAuth(token) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/me") { bearerAuth(token) }.status)
    }

    @Test
    fun meRequiresToken() = authTest { _, client, _ ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/me").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/me") { bearerAuth("garbage") }.status)
    }
}
