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
import com.frankegan.recipe_box.model.SyncChanges
import com.frankegan.recipe_box.model.SyncData
import com.frankegan.recipe_box.model.UpdateShoppingItem
import com.frankegan.recipe_box.module
import com.frankegan.recipe_box.signUp
import io.ktor.client.call.body
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.plugins.sse.sse
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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
    private suspend fun TestUser.changes(since: Long = 0) = client.get("/changes?since=$since").body<SyncChanges>()
    private suspend fun TestUser.addItems(box: RecipeBox, vararg texts: String) =
        client.post("/boxes/${box.id}/shopping") { setBody(AddShoppingItems(texts.toList())) }.body<List<ShoppingItem>>()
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
    fun changesSendOnlyWhatsNew() = syncTest { s ->
        val soup = s.alex.addRecipe(s.box, "Soup").body<Recipe>()
        s.alex.addRecipe(s.box, "Stew")
        val (milk, _) = s.alex.addItems(s.box, "milk", "eggs")

        val first = s.alex.changes()
        assertTrue(first.full)
        assertEquals(listOf(s.box), first.boxes)
        assertEquals(setOf("Soup", "Stew"), first.recipes.map { it.content.title }.toSet())
        assertEquals(listOf("milk" to 0, "eggs" to 1), first.shopping.sortedBy { it.position }.map { it.item.text to it.position })

        s.alex.client.put("/recipes/${soup.id}") { setBody(RecipeContent("Better soup", servings = 4)) }
        s.alex.client.patch("/shopping/${milk.id}") { setBody(UpdateShoppingItem(checked = true)) }
        val next = s.alex.changes(first.version)
        assertFalse(next.full)
        assertEquals(listOf(s.box.id), next.boxIds)
        assertEquals(emptyList(), next.boxes)
        assertEquals(listOf("Better soup"), next.recipes.map { it.content.title })
        assertEquals(listOf(milk.copy(checked = true)), next.shopping.map { it.item })

        val nothing = s.alex.changes(next.version)
        assertEquals(next.version, nothing.version)
        assertEquals(SyncChanges(next.version, false, listOf(s.box.id), emptyList(), emptyList(), emptyList(), emptyList(), emptyList()), nothing)
    }

    @Test
    fun deletionsComeThrough() = syncTest { s ->
        val soup = s.alex.addRecipe(s.box, "Soup").body<Recipe>()
        val (milk, eggs, flour) = s.alex.addItems(s.box, "milk", "eggs", "flour")
        val before = s.alex.changes().version

        s.alex.client.delete("/recipes/${soup.id}")
        s.alex.client.delete("/shopping/${milk.id}")
        s.alex.client.patch("/shopping/${eggs.id}") { setBody(UpdateShoppingItem(checked = true)) }
        s.alex.client.delete("/boxes/${s.box.id}/shopping?checked=true")

        val changes = s.alex.changes(before)
        assertEquals(listOf(soup.id), changes.deletedRecipes)
        assertEquals(setOf(milk.id, eggs.id), changes.deletedItems.toSet())
        assertEquals(emptyList(), changes.shopping.map { it.item })
        assertEquals(listOf(flour.id), s.alex.changes().shopping.map { it.item.id })
    }

    @Test
    fun joiningSendsTheWholeBoxAndLeavingDropsIt() = syncTest { s ->
        s.alex.addRecipe(s.box, "Soup")
        s.alex.addItems(s.box, "milk")
        val before = s.sam.changes().version

        val code = s.alex.client.post("/boxes/${s.box.id}/invites").body<Invite>().code
        s.sam.client.post("/invites/join") { setBody(JoinRequest(code)) }
        val joined = s.sam.changes(before)
        assertFalse(joined.full)
        assertTrue(s.box.id in joined.boxIds)
        assertEquals(listOf(s.box), joined.boxes)
        assertEquals(listOf("Soup"), joined.recipes.map { it.content.title })
        assertEquals(listOf("milk"), joined.shopping.map { it.item.text })

        s.sam.client.delete("/boxes/${s.box.id}/members/${s.sam.id}")
        val left = s.sam.changes(joined.version)
        assertFalse(s.box.id in left.boxIds)
        assertEquals(1, left.boxIds.size)
    }

    @Test
    fun aVersionTheServerNeverReachedGetsEverything() = syncTest { s ->
        s.alex.addRecipe(s.box, "Soup")
        val changes = s.alex.changes(since = 1_000_000)
        assertTrue(changes.full)
        assertEquals(listOf("Soup"), changes.recipes.map { it.content.title })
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
                                if (event.event == "changed") checkNotNull(event.data?.toLongOrNull()) { "no version in ${event.data}" }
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
