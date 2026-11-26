package com.frankegan.recipe_box.shopping

import com.frankegan.recipe_box.TestDatabase
import com.frankegan.recipe_box.TestUser
import com.frankegan.recipe_box.model.AddShoppingItems
import com.frankegan.recipe_box.model.JoinRequest
import com.frankegan.recipe_box.model.Invite
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.ReorderShoppingItems
import com.frankegan.recipe_box.model.ShoppingItem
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
import kotlin.test.Test
import kotlin.test.assertEquals

class ShoppingTest {
    private class Setup(val alex: TestUser, val sam: TestUser, val box: RecipeBox)

    /** Alex owns a box and Sam has joined it. */
    private fun shoppingTest(block: suspend ApplicationTestBuilder.(Setup) -> Unit) {
        val db = TestDatabase.fresh()
        testApplication {
            application { module(db) }
            startApplication()
            val alex = signUp(db, "alex")
            val sam = signUp(db, "sam")
            val box = alex.client.get("/boxes").body<List<RecipeBox>>().single()
            sam.client.post("/invites/join") { setBody(JoinRequest(alex.client.post("/boxes/${box.id}/invites").body<Invite>().code)) }
            block(Setup(alex, sam, box))
        }
    }

    private suspend fun TestUser.add(box: RecipeBox, vararg texts: String) =
        client.post("/boxes/${box.id}/shopping") { setBody(AddShoppingItems(texts.toList())) }.body<List<ShoppingItem>>()

    private suspend fun TestUser.list(box: RecipeBox) = client.get("/boxes/${box.id}/shopping").body<List<ShoppingItem>>()

    @Test
    fun anyoneInTheBoxSharesOneList() = shoppingTest { s ->
        s.alex.add(s.box, "1 ½ cups flour", "  ", "2 eggs")
        s.sam.add(s.box, "milk")
        assertEquals(listOf("1 ½ cups flour", "2 eggs", "milk"), s.alex.list(s.box).map { it.text })
    }

    @Test
    fun checkEditAndRemove() = shoppingTest { s ->
        val (flour, eggs) = s.alex.add(s.box, "flour", "eggs")
        s.sam.client.patch("/shopping/${flour.id}") { setBody(UpdateShoppingItem(checked = true)) }
        s.sam.client.patch("/shopping/${eggs.id}") { setBody(UpdateShoppingItem(text = "6 eggs")) }
        assertEquals(listOf(flour.copy(checked = true), eggs.copy(text = "6 eggs")), s.alex.list(s.box))

        assertEquals(listOf("6 eggs"), s.alex.client.delete("/shopping/${flour.id}").body<List<ShoppingItem>>().map { it.text })
    }

    @Test
    fun reorder() = shoppingTest { s ->
        val (a, _, c) = s.alex.add(s.box, "a", "b", "c")
        val reordered = s.sam.client.put("/boxes/${s.box.id}/shopping/order") {
            setBody(ReorderShoppingItems(listOf(c.id, a.id))) // b wasn't sent, so it keeps its place after them
        }.body<List<ShoppingItem>>()
        assertEquals(listOf("c", "a", "b"), reordered.map { it.text })
        assertEquals(listOf("c", "a", "b"), s.alex.list(s.box).map { it.text })
        // New items go to the end.
        assertEquals(listOf("c", "a", "b", "d"), s.alex.add(s.box, "d").map { it.text })
    }

    @Test
    fun clearCheckedOrEverything() = shoppingTest { s ->
        val (flour) = s.alex.add(s.box, "flour", "eggs")
        s.alex.client.patch("/shopping/${flour.id}") { setBody(UpdateShoppingItem(checked = true)) }
        assertEquals(listOf("eggs"), s.alex.client.delete("/boxes/${s.box.id}/shopping?checked=true").body<List<ShoppingItem>>().map { it.text })
        assertEquals(emptyList(), s.alex.client.delete("/boxes/${s.box.id}/shopping").body<List<ShoppingItem>>())
    }

    @Test
    fun outsidersCantSeeOrTouchTheList() = shoppingTest { s ->
        val (item) = s.alex.add(s.box, "flour")
        s.sam.client.delete("/boxes/${s.box.id}/members/${s.sam.id}") // Sam leaves
        assertEquals(HttpStatusCode.NotFound, s.sam.client.get("/boxes/${s.box.id}/shopping").status)
        assertEquals(HttpStatusCode.NotFound, s.sam.client.patch("/shopping/${item.id}") { setBody(UpdateShoppingItem(checked = true)) }.status)
        assertEquals(HttpStatusCode.NotFound, s.sam.client.delete("/shopping/${item.id}").status)
    }

    @Test
    fun changesAreAnnouncedLive() = shoppingTest { s ->
        val listener = createClient { install(SSE) }
        val connected = CompletableDeferred<Unit>()
        coroutineScope {
            // Alex has the list open and listens; Sam changes it twice.
            val events = async {
                withTimeout(10_000) {
                    val seen = mutableListOf<String>()
                    listener.sse("/boxes/${s.box.id}/shopping/events", request = { bearerAuth(s.alex.token) }) {
                        incoming
                            .filter { it.event != null }
                            .takeWhile { event ->
                                seen += event.event!!
                                if (event.event == "ready") connected.complete(Unit)
                                seen.count { it == "changed" } < 2
                            }
                            .collect()
                    }
                    seen
                }
            }
            connected.await()
            s.sam.add(s.box, "milk")
            s.sam.client.delete("/boxes/${s.box.id}/shopping")
            assertEquals(listOf("ready", "changed", "changed"), events.await())
        }
    }

    @Test
    fun outsidersCantListen() = shoppingTest { s ->
        s.sam.client.delete("/boxes/${s.box.id}/members/${s.sam.id}")
        assertEquals(HttpStatusCode.NotFound, s.sam.client.get("/boxes/${s.box.id}/shopping/events").status)
    }
}
