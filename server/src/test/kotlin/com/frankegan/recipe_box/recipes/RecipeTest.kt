package com.frankegan.recipe_box.recipes

import com.frankegan.recipe_box.TestDatabase
import com.frankegan.recipe_box.db.BoxMembers
import com.frankegan.recipe_box.db.Invites
import com.frankegan.recipe_box.model.BoxRequest
import com.frankegan.recipe_box.model.CopyRecipeRequest
import com.frankegan.recipe_box.model.Ingredient
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.model.RegisterRequest
import com.frankegan.recipe_box.model.SessionResponse
import com.frankegan.recipe_box.module
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class RecipeTest {
    private val pancakes = RecipeContent(
        title = "  Pancakes ",
        servings = 4,
        ingredients = listOf(
            Ingredient("flour", 1.5, unit = "cup"),
            Ingredient("  "), // blank rows are dropped
            Ingredient("salt to taste"),
        ),
        steps = listOf("Mix.", "", "Cook."),
    )

    private class Users(val db: Database, val alex: HttpClient, val sam: HttpClient)

    private fun recipeTest(block: suspend ApplicationTestBuilder.(Users) -> Unit) {
        val db = TestDatabase.fresh()
        testApplication {
            application { module(db) }
            startApplication()
            block(Users(db, signUp(db, "alex"), signUp(db, "sam")))
        }
    }

    /** Registers a user through the API and returns a client that sends their token. */
    private suspend fun ApplicationTestBuilder.signUp(db: Database, username: String): HttpClient {
        val invite = UUID.randomUUID().toString()
        transaction(db) {
            Invites.insert {
                it[token] = invite
                it[createdAt] = Instant.now()
                it[expiresAt] = Instant.now().plusSeconds(60)
            }
        }
        val anonymous = createClient { install(ContentNegotiation) { json() } }
        val session = anonymous.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest(invite, username, username.replaceFirstChar { it.uppercase() }, "password123"))
        }.body<SessionResponse>()
        return createClient {
            install(ContentNegotiation) { json() }
            defaultRequest {
                bearerAuth(session.token)
                contentType(ContentType.Application.Json)
            }
        }
    }

    private suspend fun HttpClient.myBox(): RecipeBox = get("/boxes").body<List<RecipeBox>>().first()

    private suspend fun HttpClient.addRecipe(boxId: String, content: RecipeContent = pancakes): Recipe =
        post("/boxes/$boxId/recipes") { setBody(content) }.body()

    @Test
    fun createAndListBoxes() = recipeTest { (_, alex) ->
        val created = alex.post("/boxes") { setBody(BoxRequest(" Desserts ")) }
        assertEquals(HttpStatusCode.Created, created.status)
        assertEquals("Desserts", created.body<RecipeBox>().name)
        assertEquals(listOf("Alex's Recipes", "Desserts"), alex.get("/boxes").body<List<RecipeBox>>().map { it.name })
    }

    @Test
    fun recipeLifecycle() = recipeTest { (_, alex) ->
        val box = alex.myBox()
        val recipe = alex.addRecipe(box.id)
        assertEquals("Pancakes", recipe.content.title)
        assertEquals(listOf("flour", "salt to taste"), recipe.content.ingredients.map { it.item })
        assertEquals(listOf("Mix.", "Cook."), recipe.content.steps)

        assertEquals(listOf(recipe), alex.get("/boxes/${box.id}/recipes").body<List<Recipe>>())

        val updated = alex.put("/recipes/${recipe.id}") { setBody(recipe.content.copy(servings = 2)) }.body<Recipe>()
        assertEquals(2, updated.content.servings)
        assertEquals(updated, alex.get("/recipes/${recipe.id}").body<Recipe>())

        assertEquals(HttpStatusCode.NoContent, alex.delete("/recipes/${recipe.id}").status)
        assertEquals(HttpStatusCode.NotFound, alex.get("/recipes/${recipe.id}").status)
    }

    @Test
    fun invalidRecipesAreRejected() = recipeTest { (_, alex) ->
        val box = alex.myBox()
        assertEquals(HttpStatusCode.BadRequest, alex.post("/boxes/${box.id}/recipes") { setBody(pancakes.copy(title = " ")) }.status)
        assertEquals(HttpStatusCode.BadRequest, alex.post("/boxes/${box.id}/recipes") { setBody(pancakes.copy(servings = 0)) }.status)
    }

    @Test
    fun nonMembersCantSeeOrTouchABox() = recipeTest { (_, alex, sam) ->
        val box = alex.myBox()
        val recipe = alex.addRecipe(box.id)

        assertEquals(HttpStatusCode.NotFound, sam.get("/boxes/${box.id}/recipes").status)
        assertEquals(HttpStatusCode.NotFound, sam.get("/recipes/${recipe.id}").status)
        assertEquals(HttpStatusCode.NotFound, sam.put("/recipes/${recipe.id}") { setBody(pancakes) }.status)
        assertEquals(HttpStatusCode.NotFound, sam.post("/boxes/${box.id}/recipes") { setBody(pancakes) }.status)
        assertEquals(HttpStatusCode.NotFound, sam.post("/recipes/${recipe.id}/copy") { setBody(CopyRecipeRequest(sam.myBox().id)) }.status)
        // Nor copy their own recipe into a box they aren't in.
        val samsRecipe = sam.addRecipe(sam.myBox().id)
        assertEquals(HttpStatusCode.NotFound, sam.post("/recipes/${samsRecipe.id}/copy") { setBody(CopyRecipeRequest(box.id)) }.status)
    }

    @Test
    fun copiesAreIndependent() = recipeTest { (db, alex, sam) ->
        val alexBox = alex.myBox()
        val original = alex.addRecipe(alexBox.id)
        share(db, alexBox.id, sam)

        val samBox = sam.get("/boxes").body<List<RecipeBox>>().single { it.ownerId != alexBox.ownerId }
        val copy = sam.post("/recipes/${original.id}/copy") { setBody(CopyRecipeRequest(samBox.id)) }
        assertEquals(HttpStatusCode.Created, copy.status)
        val copied = copy.body<Recipe>()
        assertEquals(samBox.id, copied.boxId)
        assertEquals(original.id, copied.copiedFromRecipeId)
        assertEquals(original.content, copied.content)

        sam.put("/recipes/${copied.id}") { setBody(copied.content.copy(title = "Sam's pancakes")) }
        assertEquals("Pancakes", alex.get("/recipes/${original.id}").body<Recipe>().content.title)
        assertNotEquals(original.id, copied.id)
    }

    @Test
    fun membersCanEditButOnlyOwnersDeleteBoxes() = recipeTest { (db, alex, sam) ->
        val box = alex.myBox()
        share(db, box.id, sam)

        val recipe = sam.addRecipe(box.id)
        assertEquals(HttpStatusCode.OK, sam.put("/recipes/${recipe.id}") { setBody(pancakes) }.status)
        assertEquals("Family", sam.put("/boxes/${box.id}") { setBody(BoxRequest("Family")) }.body<RecipeBox>().name)

        assertEquals(HttpStatusCode.Forbidden, sam.delete("/boxes/${box.id}").status)
        assertEquals(HttpStatusCode.NoContent, alex.delete("/boxes/${box.id}").status)
        assertEquals(HttpStatusCode.NotFound, alex.get("/recipes/${recipe.id}").status)
    }

    /** Adds [member] to the box directly; invites to existing boxes come in a later phase. */
    private suspend fun share(db: Database, boxId: String, member: HttpClient) {
        val memberBox = member.myBox()
        transaction(db) {
            BoxMembers.insert {
                it[BoxMembers.boxId] = UUID.fromString(boxId)
                it[userId] = UUID.fromString(memberBox.ownerId)
                it[joinedAt] = Instant.now()
            }
        }
    }

    private operator fun Users.component1() = db
    private operator fun Users.component2() = alex
    private operator fun Users.component3() = sam
}
