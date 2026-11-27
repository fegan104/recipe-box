package com.frankegan.recipe_box.auth

import com.frankegan.recipe_box.TestDatabase
import com.frankegan.recipe_box.config.SignInConfig
import com.frankegan.recipe_box.model.ApiError
import com.frankegan.recipe_box.model.CodeRequest
import com.frankegan.recipe_box.model.CodeResult
import com.frankegan.recipe_box.model.PasskeyCeremony
import com.frankegan.recipe_box.model.PasskeyFinish
import com.frankegan.recipe_box.model.PasskeySignUpRequest
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.RegisterRequest
import com.frankegan.recipe_box.model.SessionResponse
import com.frankegan.recipe_box.model.User
import com.frankegan.recipe_box.module
import com.frankegan.recipe_box.signUp
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import org.jetbrains.exposed.v1.jdbc.Database
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PasskeyTest {
    private val signIn = SignInConfig(
        publicUrl = "http://localhost",
        androidCertSha256 = listOf("AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89"),
        reviewCode = "REVW-2024",
    )

    private fun passkeyTest(block: suspend ApplicationTestBuilder.(db: Database, client: HttpClient, invite: String) -> Unit) {
        val db = TestDatabase.fresh()
        testApplication {
            application { module(db, signIn = signIn) }
            startApplication()
            val client = createClient {
                install(ContentNegotiation) { json() }
                defaultRequest { contentType(ContentType.Application.Json) }
            }
            block(db, client, assertNotNull(AuthService(db).bootstrapInvite()))
        }
    }

    private suspend fun HttpClient.signUpWithPasskey(
        invite: String,
        phone: SoftwareAuthenticator,
        username: String = "alex",
    ): HttpResponse {
        val ceremony = post("/auth/passkey/sign-up/start") { setBody(PasskeySignUpRequest(invite, username, "Alex")) }
            .body<PasskeyCeremony>()
        return post("/auth/passkey/sign-up/finish") { setBody(PasskeyFinish(ceremony.ceremonyId, phone.create(ceremony.options))) }
    }

    private suspend fun HttpClient.signInWithPasskey(phone: SoftwareAuthenticator): HttpResponse {
        val ceremony = post("/auth/passkey/sign-in/start").body<PasskeyCeremony>()
        return post("/auth/passkey/sign-in/finish") { setBody(PasskeyFinish(ceremony.ceremonyId, phone.get(ceremony.options))) }
    }

    @Test
    fun signUpThenSignInWithAPasskey() = passkeyTest { _, client, invite ->
        val phone = SoftwareAuthenticator()
        assertNull(client.post("/auth/code") { setBody(CodeRequest(invite)) }.body<CodeResult>().session)

        val signedUp = client.signUpWithPasskey(invite, phone)
        assertEquals(HttpStatusCode.Created, signedUp.status)
        val first = signedUp.body<SessionResponse>()
        assertEquals("alex", first.user.username)
        val boxes = client.get("/boxes") { bearerAuth(first.token) }.body<List<RecipeBox>>()
        assertEquals(listOf("Alex's Recipes"), boxes.map { it.name })

        val signedIn = client.signInWithPasskey(phone)
        assertEquals(HttpStatusCode.OK, signedIn.status)
        val session = signedIn.body<SessionResponse>()
        assertEquals(first.user, session.user)
        assertEquals(first.user, client.get("/me") { bearerAuth(session.token) }.body<User>())
    }

    @Test
    fun aPromptCanOnlyBeAnsweredOnce() = passkeyTest { _, client, invite ->
        val phone = SoftwareAuthenticator()
        client.signUpWithPasskey(invite, phone)
        val ceremony = client.post("/auth/passkey/sign-in/start").body<PasskeyCeremony>()
        val answer = PasskeyFinish(ceremony.ceremonyId, phone.get(ceremony.options))
        assertEquals(HttpStatusCode.OK, client.post("/auth/passkey/sign-in/finish") { setBody(answer) }.status)
        assertEquals(HttpStatusCode.BadRequest, client.post("/auth/passkey/sign-in/finish") { setBody(answer) }.status)
    }

    @Test
    fun passkeysFromAnotherSiteAreRejected() = passkeyTest { db, client, invite ->
        val response = client.signUpWithPasskey(invite, SoftwareAuthenticator(origin = "https://evil.example"))
        assertEquals(HttpStatusCode.BadRequest, response.status)
        // Nothing was created, so the first-run invite still works.
        assertEquals(HttpStatusCode.Created, client.signUpWithPasskey(invite, SoftwareAuthenticator()).status)
    }

    @Test
    fun theAndroidAppIsAnAllowedOrigin() = passkeyTest { _, client, invite ->
        val app = SoftwareAuthenticator(origin = "android:apk-key-hash:" + PasskeyService.apkKeyHash(signIn.androidCertSha256.single()))
        assertEquals(HttpStatusCode.Created, client.signUpWithPasskey(invite, app).status)
        assertEquals(HttpStatusCode.OK, client.signInWithPasskey(app).status)
    }

    @Test
    fun unknownPasskeysCantSignIn() = passkeyTest { _, client, invite ->
        val stranger = SoftwareAuthenticator()
        stranger.create(strangerOptions)
        val response = client.signInWithPasskey(stranger)
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun takenUsernamesAreRefusedBeforeThePrompt() = passkeyTest { _, client, invite ->
        client.signUpWithPasskey(invite, SoftwareAuthenticator())
        val second = client.post("/auth/passkey/sign-up/start") { setBody(PasskeySignUpRequest(invite, "alex", "Alex")) }
        // The first-run invite is used up, which is checked first.
        assertEquals(HttpStatusCode.Forbidden, second.status)
    }

    @Test
    fun aPasswordAccountCanAddAPasskey() = passkeyTest { db, _, _ ->
        val sam = signUp(db, "sam")
        val phone = SoftwareAuthenticator()
        val ceremony = sam.client.post("/auth/passkey/add/start").body<PasskeyCeremony>()
        val added = sam.client.post("/auth/passkey/add/finish") { setBody(PasskeyFinish(ceremony.ceremonyId, phone.create(ceremony.options))) }
        assertEquals(HttpStatusCode.NoContent, added.status)

        val anonymous = createClient { install(ContentNegotiation) { json() }; defaultRequest { contentType(ContentType.Application.Json) } }
        assertEquals("sam", anonymous.signInWithPasskey(phone).body<SessionResponse>().user.username)
    }

    @Test
    fun theReviewCodeSignsIntoTheReviewAccount() = passkeyTest { _, client, _ ->
        val first = client.post("/auth/code") { setBody(CodeRequest("revw 2024")) }.body<CodeResult>().session
        val second = client.post("/auth/code") { setBody(CodeRequest("REVW-2024")) }.body<CodeResult>().session
        assertNotNull(first)
        assertEquals(REVIEW_USERNAME, first.user.username)
        assertEquals(first.user, second?.user)

        // It has a box to look around in, but can't invite anyone.
        val box = client.get("/boxes") { bearerAuth(first.token) }.body<List<RecipeBox>>().single()
        assertEquals(HttpStatusCode.Forbidden, client.post("/invites") { bearerAuth(first.token) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.post("/boxes/${box.id}/invites") { bearerAuth(first.token) }.status)
    }

    @Test
    fun badCodesAndTheReviewUsernameAreRefused() = passkeyTest { _, client, invite ->
        assertEquals(HttpStatusCode.Forbidden, client.post("/auth/code") { setBody(CodeRequest("NOPE-NOPE")) }.status)
        val taken = client.post("/auth/register") { setBody(RegisterRequest(invite, REVIEW_USERNAME, "Sneaky", "password123")) }
        assertEquals(HttpStatusCode.Conflict, taken.status)
        assertEquals("That username is taken.", taken.body<ApiError>().message)
    }

    @Test
    fun withoutAReviewCodeNoCodeSignsIn() {
        val db = TestDatabase.fresh()
        testApplication {
            application { module(db) }
            val client = createClient { install(ContentNegotiation) { json() }; defaultRequest { contentType(ContentType.Application.Json) } }
            assertEquals(HttpStatusCode.Forbidden, client.post("/auth/code") { setBody(CodeRequest("REVW-2024")) }.status)
        }
    }

    @Test
    fun assetLinksListTheAppsCertificate() = passkeyTest { _, client, _ ->
        val body = client.get("/.well-known/assetlinks.json").bodyAsText()
        assertTrue("com.frankegan.recipe_box" in body)
        assertTrue(signIn.androidCertSha256.single() in body)
        assertTrue("get_login_creds" in body)
    }

    /** Registration options the server never issued, so the stranger's passkey is registered nowhere. */
    private val strangerOptions =
        """{"rp":{"id":"localhost"},"user":{"id":"AAAAAAAAAAAAAAAAAAAAAA"},"challenge":"AAAA"}"""
}
