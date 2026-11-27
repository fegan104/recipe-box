package com.frankegan.recipe_box.recipes

import com.frankegan.recipe_box.TestDatabase
import com.frankegan.recipe_box.TestUser
import com.frankegan.recipe_box.model.ApiError
import com.frankegan.recipe_box.model.Invite
import com.frankegan.recipe_box.model.JoinRequest
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.db.RecipeBoxes
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.UUID
import com.frankegan.recipe_box.passkeySignUp
import com.frankegan.recipe_box.model.User
import com.frankegan.recipe_box.module
import com.frankegan.recipe_box.signUp
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import org.jetbrains.exposed.v1.jdbc.Database
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SharingTest {
    private class Setup(val db: Database, val alex: TestUser, val sam: TestUser, val box: RecipeBox)

    private fun sharingTest(block: suspend ApplicationTestBuilder.(Setup) -> Unit) {
        val db = TestDatabase.fresh()
        testApplication {
            application { module(db) }
            startApplication()
            val alex = signUp(db, "alex")
            val sam = signUp(db, "sam")
            block(Setup(db, alex, sam, alex.client.get("/boxes").body<List<RecipeBox>>().single()))
        }
    }

    private suspend fun HttpClient.invite(box: RecipeBox) = post("/boxes/${box.id}/invites").body<Invite>()
    private suspend fun HttpClient.join(code: String) = post("/invites/join") { setBody(JoinRequest(code)) }
    private suspend fun HttpClient.members(box: RecipeBox) = get("/boxes/${box.id}/members")

    @Test
    fun existingUserJoinsWithACode() = sharingTest { s ->
        val invite = s.alex.client.invite(s.box)
        assertTrue(Regex("^[A-Z2-9]{4}-[A-Z2-9]{4}$").matches(invite.code))

        val joined = s.sam.client.join(invite.code.lowercase())
        assertEquals(HttpStatusCode.OK, joined.status)
        assertEquals(s.box, joined.body<RecipeBox>())
        assertEquals(listOf("Alex", "Sam"), s.sam.client.members(s.box).body<List<User>>().map { it.displayName })

        // Sam can now add recipes to Alex's box, and joining twice is harmless.
        assertEquals(HttpStatusCode.Created, s.sam.client.post("/boxes/${s.box.id}/recipes") { setBody(RecipeContent("Soup", servings = 2)) }.status)
        assertEquals(HttpStatusCode.OK, s.sam.client.join(invite.code).status)
    }

    @Test
    fun oneCodeWorksForSeveralPeople() = sharingTest { s ->
        val code = s.alex.client.invite(s.box).code
        s.sam.client.join(code)
        // Someone new signs up with the same code and lands in the box.
        val newcomer = createClient { install(ContentNegotiation) { json() } }
        val registered = newcomer.passkeySignUp(code, "jordan")
        assertEquals(HttpStatusCode.Created, registered.status)
        assertEquals(listOf("Alex", "Jordan", "Sam"), s.alex.client.members(s.box).body<List<User>>().map { it.displayName })
    }

    @Test
    fun badCodesAreRejected() = sharingTest { s ->
        assertEquals(HttpStatusCode.NotFound, s.sam.client.join("AAAA-AAAA").status)
    }

    @Test
    fun outsidersCantInviteOrSeeMembers() = sharingTest { s ->
        assertEquals(HttpStatusCode.NotFound, s.sam.client.post("/boxes/${s.box.id}/invites").status)
        assertEquals(HttpStatusCode.NotFound, s.sam.client.members(s.box).status)
    }

    @Test
    fun anyMemberCanInvite() = sharingTest { s ->
        s.sam.client.join(s.alex.client.invite(s.box).code)
        assertEquals(HttpStatusCode.Created, s.sam.client.post("/boxes/${s.box.id}/invites").status)
    }

    @Test
    fun membersCanLeaveAndOwnersCanRemove() = sharingTest { s ->
        val code = s.alex.client.invite(s.box).code
        s.sam.client.join(code)

        // Sam can't remove Alex, and Alex (the owner) can't leave.
        assertEquals(HttpStatusCode.BadRequest, s.sam.client.delete("/boxes/${s.box.id}/members/${s.alex.id}").status)
        assertEquals(HttpStatusCode.BadRequest, s.alex.client.delete("/boxes/${s.box.id}/members/${s.alex.id}").status)

        // Sam leaves, rejoins, and is removed by Alex.
        assertEquals(HttpStatusCode.NoContent, s.sam.client.delete("/boxes/${s.box.id}/members/${s.sam.id}").status)
        assertEquals(HttpStatusCode.NotFound, s.sam.client.members(s.box).status)
        s.sam.client.join(code)
        assertEquals(HttpStatusCode.NoContent, s.alex.client.delete("/boxes/${s.box.id}/members/${s.sam.id}").status)
        assertEquals(HttpStatusCode.NotFound, s.sam.client.members(s.box).status)
    }

    @Test
    fun onlyTheOwnerRemovesOthers() = sharingTest { s ->
        val code = s.alex.client.invite(s.box).code
        s.sam.client.join(code)
        val jordan = signUp(s.db, "jordan")
        jordan.client.join(code)
        assertEquals(HttpStatusCode.Forbidden, s.sam.client.delete("/boxes/${s.box.id}/members/${jordan.id}").status)
    }

    @Test
    fun appInvitesCreateAnAccountWithoutJoiningABox() = sharingTest { s ->
        val invite = s.sam.client.post("/invites").body<Invite>()
        assertEquals(null, invite.boxId)
        val newcomer = createClient { install(ContentNegotiation) { json() } }
        for (name in listOf("jordan", "casey")) { // reusable, like box codes
            val registered = newcomer.passkeySignUp(invite.code, name)
            assertEquals(HttpStatusCode.Created, registered.status)
        }
        // Neither newcomer joined Alex's box; each only has a box of their own.
        assertEquals(listOf("Alex"), s.alex.client.get("/boxes/${s.box.id}/members").body<List<User>>().map { it.displayName })
    }

    @Test
    fun deletingAnAccountHandsSharedBoxesOn() = sharingTest { s ->
        // Sam joins Alex's box and adds a recipe; Jordan joins later.
        s.sam.client.join(s.alex.client.invite(s.box).code)
        val soup = s.sam.client.post("/boxes/${s.box.id}/recipes") { setBody(RecipeContent("Soup", servings = 2)) }.body<Recipe>()
        val jordan = signUp(s.db, "jordan")
        jordan.client.join(s.alex.client.invite(s.box).code)
        val alexOwnBoxes = s.alex.client.get("/boxes").body<List<RecipeBox>>().filter { it.id != s.box.id }

        assertEquals(HttpStatusCode.NoContent, s.alex.client.delete("/me").status)

        // Alex is signed out everywhere, and their box nobody else used is gone.
        assertEquals(HttpStatusCode.Unauthorized, s.alex.client.get("/me").status)
        transaction(s.db) {
            alexOwnBoxes.forEach { box -> assertTrue(RecipeBoxes.selectAll().where { RecipeBoxes.id eq UUID.fromString(box.id) }.empty()) }
        }
        // The shared box stays, with Sam's recipe, and now belongs to Sam, who joined first.
        val shared = s.sam.client.get("/boxes").body<List<RecipeBox>>().single { it.id == s.box.id }
        assertEquals(s.sam.id, shared.ownerId)
        assertEquals(listOf(soup.id), s.sam.client.get("/boxes/${s.box.id}/recipes").body<List<Recipe>>().map { it.id })
        assertEquals(listOf("Jordan", "Sam"), s.sam.client.members(s.box).body<List<User>>().map { it.displayName })
    }

    @Test
    fun appInvitesCantBeUsedToJoinABox() = sharingTest { s ->
        val code = s.alex.client.post("/invites").body<Invite>().code
        val response = s.sam.client.post("/invites/join") { setBody(JoinRequest(code)) }
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("That code is for creating an account, not joining a box.", response.body<ApiError>().message)
    }

    @Test
    fun onlySignedInPeopleCanMakeAppInvites() = sharingTest { _ ->
        val stranger = createClient { install(ContentNegotiation) { json() } }
        assertEquals(HttpStatusCode.Unauthorized, stranger.post("/invites").status)
    }
}
