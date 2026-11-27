package com.frankegan.recipe_box.auth

import com.frankegan.recipe_box.TestDatabase
import com.frankegan.recipe_box.db.BoxMembers
import com.frankegan.recipe_box.db.RecipeBoxes
import com.frankegan.recipe_box.model.ApiError
import com.frankegan.recipe_box.model.CodeRequest
import com.frankegan.recipe_box.model.CodeResult
import com.frankegan.recipe_box.model.PasskeyCeremony
import com.frankegan.recipe_box.model.PasskeyFinish
import com.frankegan.recipe_box.passkeySignIn
import com.frankegan.recipe_box.passkeySignUp
import io.ktor.client.plugins.defaultRequest
import com.frankegan.recipe_box.model.SessionResponse
import com.frankegan.recipe_box.model.User
import com.frankegan.recipe_box.module
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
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
            val client = createClient {
                install(ContentNegotiation) { json() }
                defaultRequest { contentType(ContentType.Application.Json) }
            }
            val invite = assertNotNull(AuthService(db).bootstrapInvite())
            block(db, client, invite)
        }
    }

    @Test
    fun signUpThenUseSession() = authTest { db, client, invite ->
        val response = client.passkeySignUp(invite, "alex")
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
        client.passkeySignUp(invite, "alex")
        assertNull(AuthService(db).bootstrapInvite())
    }

    @Test
    fun firstRunInviteStopsWorkingOnceSomeoneSignsUp() = authTest { _, client, invite ->
        client.passkeySignUp(invite, "alex")
        assertEquals(HttpStatusCode.Forbidden, client.passkeySignUp(invite, "sam").status)
        assertEquals(HttpStatusCode.Forbidden, client.post("/auth/code") { setBody(CodeRequest(invite)) }.status)
    }

    @Test
    fun inviteCodesIgnoreCaseAndDashes() = authTest { _, client, invite ->
        assertEquals(HttpStatusCode.Created, client.passkeySignUp(" ${invite.lowercase().replace("-", "")} ", "alex").status)
    }

    @Test
    fun unknownInviteIsRejected() = authTest { _, client, _ ->
        assertEquals(HttpStatusCode.Forbidden, client.passkeySignUp("not-a-real-invite", "alex").status)
    }

    @Test
    fun badUsernamesAreRejected() = authTest { _, client, invite ->
        val bad = client.passkeySignUp(invite, "no spaces!")
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        assertEquals("Username must be 3–32 characters: letters, numbers, '.', '_' or '-'.", bad.body<ApiError>().message)
        // The invite wasn't used up by the failed attempt.
        assertEquals(HttpStatusCode.Created, client.passkeySignUp(invite, "alex").status)
    }

    @Test
    fun aRecoveryCodeSignsInOnce() = authTest { db, client, invite ->
        val alex = client.passkeySignUp(invite, "alex").body<SessionResponse>().user
        val code = assertNotNull(AuthService(db).createRecoveryCode("Alex"))

        val session = assertNotNull(client.post("/auth/code") { setBody(CodeRequest(code)) }.body<CodeResult>().session)
        assertEquals(alex, session.user)
        // Signed in, they can add a passkey for their new phone.
        val newPhone = SoftwareAuthenticator()
        val prompt = client.post("/auth/passkey/add/start") { bearerAuth(session.token) }.body<PasskeyCeremony>()
        client.post("/auth/passkey/add/finish") { bearerAuth(session.token); setBody(PasskeyFinish(prompt.ceremonyId, newPhone.create(prompt.options))) }
        assertEquals(alex, client.passkeySignIn(newPhone).body<SessionResponse>().user)

        // The code is used up.
        assertEquals(HttpStatusCode.Forbidden, client.post("/auth/code") { setBody(CodeRequest(code)) }.status)
        assertNull(AuthService(db).createRecoveryCode("nobody"))
    }

    @Test
    fun passwordSignInIsGone() = authTest { _, client, _ ->
        assertEquals(HttpStatusCode.NotFound, client.post("/auth/login").status)
        assertEquals(HttpStatusCode.NotFound, client.post("/auth/register").status)
    }

    @Test
    fun logoutRevokesToken() = authTest { _, client, invite ->
        val token = client.passkeySignUp(invite, "alex").body<SessionResponse>().token
        assertEquals(HttpStatusCode.NoContent, client.post("/auth/logout") { bearerAuth(token) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/me") { bearerAuth(token) }.status)
    }

    @Test
    fun meRequiresToken() = authTest { _, client, _ ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/me").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/me") { bearerAuth("garbage") }.status)
    }
}
