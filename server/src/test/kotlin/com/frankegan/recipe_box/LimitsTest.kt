package com.frankegan.recipe_box

import com.frankegan.recipe_box.model.ApiError
import com.frankegan.recipe_box.model.JoinRequest
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.RecipeContent
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import com.frankegan.recipe_box.model.PasskeySignUpRequest
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class LimitsTest {
    @Test
    fun tooManySignInTriesAreSlowedDown() = testApplication {
        application { module(TestDatabase.fresh()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        fun guess(n: Int) = PasskeySignUpRequest("GUESS-00$n", "alex", "Alex")
        repeat(10) {
            assertEquals(HttpStatusCode.Forbidden, client.post("/auth/passkey/sign-up/start") { contentType(ContentType.Application.Json); setBody(guess(it)) }.status)
        }
        val blocked = client.post("/auth/passkey/sign-up/start") { contentType(ContentType.Application.Json); setBody(guess(10)) }
        assertEquals(HttpStatusCode.TooManyRequests, blocked.status)
        assertEquals("Too many tries. Wait a minute and try again.", blocked.body<ApiError>().message)

        // Someone at another address isn't affected.
        val elsewhere = client.post("/auth/passkey/sign-up/start") {
            contentType(ContentType.Application.Json)
            setBody(guess(11))
            header("CF-Connecting-IP", "203.0.113.7")
        }
        assertEquals(HttpStatusCode.Forbidden, elsewhere.status)
    }

    @Test
    fun joiningShareTheSameLimit() = testApplication {
        val db = TestDatabase.fresh()
        application { module(db) }
        startApplication()
        val alex = signUp(db, "alex") // one try used by signing up
        repeat(9) {
            assertEquals(HttpStatusCode.NotFound, alex.client.post("/invites/join") { setBody(JoinRequest("AAAA-AAA$it")) }.status)
        }
        assertEquals(HttpStatusCode.TooManyRequests, alex.client.post("/invites/join") { setBody(JoinRequest("AAAA-AAAZ")) }.status)
        // Everything else is unaffected.
        assertEquals(HttpStatusCode.OK, alex.client.get("/boxes").status)
    }

    @Test
    fun oversizedBodiesAreRefused() = testApplication {
        val db = TestDatabase.fresh()
        application { module(db) }
        startApplication()
        val alex = signUp(db, "alex")
        val box = alex.client.get("/boxes").body<List<RecipeBox>>().single()
        val huge = RecipeContent("Soup", servings = 4, description = "x".repeat(2 * 1024 * 1024))
        val response = alex.client.post("/boxes/${box.id}/recipes") { setBody(huge) }
        assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
        assertEquals("That's too big to send.", response.body<ApiError>().message)
    }
}
