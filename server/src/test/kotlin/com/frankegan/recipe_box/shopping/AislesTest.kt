package com.frankegan.recipe_box.shopping

import com.frankegan.recipe_box.TestDatabase
import com.frankegan.recipe_box.TestUser
import com.frankegan.recipe_box.model.AddShoppingItems
import com.frankegan.recipe_box.model.Aisle
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.ShoppingItem
import com.frankegan.recipe_box.model.BoxRequest
import com.frankegan.recipe_box.model.SyncChanges
import com.frankegan.recipe_box.model.SyncData
import com.frankegan.recipe_box.model.UpdateShoppingItem
import com.frankegan.recipe_box.module
import com.frankegan.recipe_box.signUp
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class AislesTest {
    /** A sorter that knows a few groceries and records what it was asked. */
    private class FakeSorter(var broken: Boolean = false) : AisleSorter {
        val asked = mutableListOf<List<String>>()
        private val known = mapOf("lemons" to Aisle.PRODUCE, "milk" to Aisle.DAIRY, "flour" to Aisle.PANTRY)

        override suspend fun sort(items: List<String>): Map<String, Aisle> {
            asked += items
            check(!broken) { "Decisions API answered 503" }
            return items.associateWith { known[it] ?: Aisle.OTHER }
        }
    }

    private class Setup(val alex: TestUser, val box: RecipeBox, val sorter: FakeSorter)

    private fun aislesTest(block: suspend ApplicationTestBuilder.(Setup) -> Unit) {
        val db = TestDatabase.fresh()
        val sorter = FakeSorter()
        testApplication {
            application { module(db, sorter = sorter) }
            startApplication()
            val alex = signUp(db, "alex")
            block(Setup(alex, alex.client.get("/boxes").body<List<RecipeBox>>().single(), sorter))
        }
    }

    private suspend fun Setup.changes(since: Long = 0) = alex.client.get("/changes?since=$since").body<SyncChanges>()

    private suspend fun Setup.add(vararg texts: String) =
        alex.client.post("/boxes/${box.id}/shopping") { setBody(AddShoppingItems(texts.toList())) }.body<List<ShoppingItem>>()

    @Test
    fun itemsAreSortedIntoAislesAsTheyreAdded() = aislesTest { s ->
        val list = s.add("2 lemons", "1 gallon milk", "Flour")
        assertEquals(listOf(Aisle.PRODUCE, Aisle.DAIRY, Aisle.PANTRY), list.map { it.aisle })
        // The offline copy gets them too.
        val synced = s.alex.client.get("/sync").body<SyncData>().shopping.single().items
        assertEquals(listOf(Aisle.PRODUCE, Aisle.DAIRY, Aisle.PANTRY), synced.map { it.aisle })
    }

    @Test
    fun eachKindOfItemIsOnlyAskedAboutOnce() = aislesTest { s ->
        s.add("2 lemons")
        val list = s.add("3 Lemons", "1 cup flour")
        assertEquals(listOf(listOf("lemons"), listOf("flour")), s.sorter.asked)
        assertEquals(listOf(Aisle.PRODUCE, Aisle.PRODUCE, Aisle.PANTRY), list.map { it.aisle })
    }

    @Test
    fun whenTheSorterFailsItemsAreStillAddedAndAskedAboutLater() = aislesTest { s ->
        s.sorter.broken = true
        assertEquals(listOf(Aisle.OTHER), s.add("milk").map { it.aisle })
        val before = s.changes().version
        s.sorter.broken = false
        // The next change asks about milk again, along with the new item.
        assertEquals(listOf(Aisle.DAIRY, Aisle.PRODUCE), s.add("lemons").map { it.aisle })
        // Milk's new aisle reaches the offline copy too, though milk itself didn't change.
        assertEquals(setOf("milk" to Aisle.DAIRY, "lemons" to Aisle.PRODUCE), s.changes(before).shopping.map { it.item.text to it.item.aisle }.toSet())
    }

    @Test
    fun movingAnItemToAnotherAisleIsRememberedForItemsLikeIt() = aislesTest { s ->
        val item = s.add("2 lemons").single()
        val moved = s.alex.client.patch("/shopping/${item.id}") { setBody(UpdateShoppingItem(aisle = Aisle.PANTRY)) }
        assertEquals(Aisle.PANTRY, moved.body<List<ShoppingItem>>().single().aisle)
        // Lemons added later go to the same aisle, without asking the sorter again.
        assertEquals(listOf(Aisle.PANTRY, Aisle.PANTRY), s.add("3 Lemons").map { it.aisle })
        assertEquals(listOf(listOf("lemons")), s.sorter.asked)
    }

    @Test
    fun movingAnItemReachesItemsLikeItInOtherBoxes() = aislesTest { s ->
        val other = s.alex.client.post("/boxes") { setBody(BoxRequest("Cabin")) }.body<RecipeBox>()
        val item = s.add("2 lemons").single()
        s.alex.client.post("/boxes/${other.id}/shopping") { setBody(AddShoppingItems(listOf("lemons"))) }
        val before = s.changes().version

        s.alex.client.patch("/shopping/${item.id}") { setBody(UpdateShoppingItem(aisle = Aisle.PANTRY)) }
        val moved = s.changes(before).shopping
        assertEquals(setOf(s.box.id to Aisle.PANTRY, other.id to Aisle.PANTRY), moved.map { it.boxId to it.item.aisle }.toSet())
    }

    @Test
    fun renamingAnItemSortsItAgain() = aislesTest { s ->
        val item = s.add("milk").single()
        val renamed = s.alex.client.patch("/shopping/${item.id}") { setBody(UpdateShoppingItem(text = "lemons")) }
        assertEquals(HttpStatusCode.OK, renamed.status)
        assertEquals(Aisle.PRODUCE, renamed.body<List<ShoppingItem>>().single().aisle)
    }
}
