package com.frankegan.recipe_box.sync

import com.frankegan.recipe_box.TestDatabase
import com.frankegan.recipe_box.TestUser
import com.frankegan.recipe_box.model.AddShoppingItems
import com.frankegan.recipe_box.model.BoxRequest
import com.frankegan.recipe_box.model.CopyRecipeRequest
import com.frankegan.recipe_box.model.Invite
import com.frankegan.recipe_box.model.JoinRequest
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.model.ShoppingItem
import com.frankegan.recipe_box.model.SyncData
import com.frankegan.recipe_box.module
import com.frankegan.recipe_box.signUp
import io.ktor.client.call.body
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.plugins.sse.sse
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withTimeout
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class SyncTest {
    private class Setup(val alex: TestUser, val sam: TestUser, val box: RecipeBox)

    private fun syncTest(block: suspend ApplicationTestBuilder.(Setup) -> Unit) {
        val db = TestDatabase.fresh()
        testApplication {
            application { module(db) }
            startApplication()
            val alex = signUp(db, "alex")
            val sam = signUp(db, "sam")
            block(Setup(alex, sam, alex.client.get("/boxes").body<List<RecipeBox>>().single()))
        }
    }

    private suspend fun TestUser.sync() = client.get("/sync").body<SyncData>()
    private suspend fun TestUser.addRecipe(box: RecipeBox, title: String, id: String? = null) =
        client.post("/boxes/${box.id}/recipes" + (id?.let { "?id=$it" } ?: "")) { setBody(RecipeContent(title, servings = 2)) }

    @Test
    fun syncReturnsEverythingInYourBoxesAndNothingElse() = syncTest { s ->
        s.alex.addRecipe(s.box, "Soup")
        s.alex.client.post("/boxes/${s.box.id}/shopping") { setBody(AddShoppingItems(listOf("milk", "eggs"))) }
        val samsBox = s.sam.client.get("/boxes").body<List<RecipeBox>>().single()
        s.sam.addRecipe(samsBox, "Sam's secret stew")

        val data = s.alex.sync()
        assertEquals(listOf(s.box), data.boxes)
        assertEquals(listOf("Soup"), data.recipes.map { it.content.title })
        assertEquals(listOf("milk", "eggs"), data.shopping.single { it.boxId == s.box.id }.items.map { it.text })
    }

    @Test
    fun creatingWithTheAppsIdTwiceCreatesOnce() = syncTest { s ->
        val boxId = UUID.randomUUID().toString()
        val first = s.alex.client.post("/boxes") { setBody(BoxRequest("Desserts", boxId)) }.body<RecipeBox>()
        val again = s.alex.client.post("/boxes") { setBody(BoxRequest("Desserts", boxId)) }.body<RecipeBox>()
        assertEquals(boxId, first.id)
        assertEquals(first, again)

        val recipeId = UUID.randomUUID().toString()
        assertEquals(HttpStatusCode.Created, s.alex.addRecipe(first, "Pie", recipeId).status)
        assertEquals(recipeId, s.alex.addRecipe(first, "Pie", recipeId).body<Recipe>().id)

        val copyId = UUID.randomUUID().toString()
        repeat(2) { s.alex.client.post("/recipes/$recipeId/copy") { setBody(CopyRecipeRequest(s.box.id, copyId)) } }

        val itemIds = listOf(UUID.randomUUID().toString(), UUID.randomUUID().toString())
        repeat(2) { s.alex.client.post("/boxes/${s.box.id}/shopping") { setBody(AddShoppingItems(listOf("milk", "eggs"), ids = itemIds)) } }

        val data = s.alex.sync()
        assertEquals(2, data.boxes.size)
        assertEquals(listOf("Pie", "Pie"), data.recipes.map { it.content.title })
        assertEquals(itemIds, data.shopping.single { it.boxId == s.box.id }.items.map(ShoppingItem::id))
    }

    @Test
    fun someoneElsesIdIsNotFound() = syncTest { s ->
        val samsBox = s.sam.client.get("/boxes").body<List<RecipeBox>>().single()
        val response = s.alex.client.post("/boxes") { setBody(BoxRequest("Mine now", samsBox.id)) }
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun membersHearAboutAnyChangeInTheirBoxes() = syncTest { s ->
        s.sam.client.post("/invites/join") { setBody(JoinRequest(s.alex.client.post("/boxes/${s.box.id}/invites").body<Invite>().code)) }
        val listener = createClient { install(SSE) }
        val connected = CompletableDeferred<Unit>()
        coroutineScope {
            // Sam listens; Alex adds a recipe, renames the box and adds to the list.
            val events = async {
                withTimeout(10_000) {
                    val seen = mutableListOf<String>()
                    listener.sse("/events", request = { bearerAuth(s.sam.token) }) {
                        incoming
                            .filter { it.event != null }
                            .takeWhile { event ->
                                seen += event.event!!
                                if (event.event == "ready") connected.complete(Unit)
                                seen.count { it == "changed" } < 3
                            }
                            .collect()
                    }
                    seen
                }
            }
            connected.await()
            // Sam's own box changing is news to Sam too, but Alex's other box isn't.
            s.alex.client.post("/boxes") { setBody(BoxRequest("Alex only")) }
            s.alex.addRecipe(s.box, "Soup")
            s.alex.client.put("/boxes/${s.box.id}") { setBody(BoxRequest("Family")) }
            s.alex.client.post("/boxes/${s.box.id}/shopping") { setBody(AddShoppingItems(listOf("milk"))) }
            assertEquals(listOf("ready", "changed", "changed", "changed"), events.await())
        }
    }
}
