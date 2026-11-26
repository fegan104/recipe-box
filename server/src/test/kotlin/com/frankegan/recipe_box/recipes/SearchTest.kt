package com.frankegan.recipe_box.recipes

import com.frankegan.recipe_box.TestDatabase
import com.frankegan.recipe_box.TestUser
import com.frankegan.recipe_box.model.BoxRequest
import com.frankegan.recipe_box.model.Ingredient
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.model.RecipeSearchResult
import com.frankegan.recipe_box.module
import com.frankegan.recipe_box.signUp
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class SearchTest {
    private class Setup(val alex: TestUser, val sam: TestUser, val mine: RecipeBox, val desserts: RecipeBox, val samsBox: RecipeBox)

    private fun recipe(title: String, vararg ingredients: String, steps: List<String> = emptyList()) =
        RecipeContent(title, servings = 4, ingredients = ingredients.map { Ingredient(it) }, steps = steps)

    /** Alex has two boxes of recipes; Sam has a box Alex can't see. */
    private fun searchTest(block: suspend ApplicationTestBuilder.(Setup) -> Unit) {
        val db = TestDatabase.fresh()
        testApplication {
            application { module(db) }
            startApplication()
            val alex = signUp(db, "alex")
            val sam = signUp(db, "sam")
            val mine = alex.client.get("/boxes").body<List<RecipeBox>>().single()
            val desserts = alex.client.post("/boxes") { setBody(BoxRequest("Desserts")) }.body<RecipeBox>()
            val samsBox = sam.client.get("/boxes").body<List<RecipeBox>>().single()
            suspend fun add(user: TestUser, box: RecipeBox, content: RecipeContent) =
                user.client.post("/boxes/${box.id}/recipes") { setBody(content) }
            add(alex, mine, recipe("Pancakes", "flour", "milk", steps = listOf("Whisk and fry.")))
            add(alex, mine, recipe("Hot chocolate", "milk", "cocoa"))
            add(alex, desserts, recipe("Chocolate chip cookies", "flour", "chocolate chips"))
            add(alex, desserts, recipe("Lemon bars", "lemons", "sugar", steps = listOf("Dust with powdered sugar, 100% optional.")))
            add(sam, samsBox, recipe("Secret chocolate cake", "chocolate"))
            block(Setup(alex, sam, mine, desserts, samsBox))
        }
    }

    private suspend fun TestUser.search(q: String, box: RecipeBox? = null) =
        client.get("/search") { parameter("q", q); box?.let { parameter("boxId", it.id) } }

    private suspend fun TestUser.titles(q: String, box: RecipeBox? = null) =
        search(q, box).body<List<RecipeSearchResult>>().map { it.recipe.content.title }

    @Test
    fun searchesAllYourBoxesTitleMatchesFirst() = searchTest { s ->
        // "Hot chocolate" and the cookies match by title; Sam's cake isn't Alex's to see.
        assertEquals(listOf("Chocolate chip cookies", "Hot chocolate"), s.alex.titles("chocolate"))
        // Matches in ingredients and steps count too.
        assertEquals(listOf("Hot chocolate", "Pancakes"), s.alex.titles("MILK"))
        assertEquals(listOf("Pancakes"), s.alex.titles("whisk"))
        val hit = s.alex.search("lemon").body<List<RecipeSearchResult>>().single()
        assertEquals("Desserts", hit.boxName)
    }

    @Test
    fun everyWordMustMatch() = searchTest { s ->
        assertEquals(listOf("Hot chocolate"), s.alex.titles("chocolate milk"))
        assertEquals(listOf("Chocolate chip cookies", "Pancakes"), s.alex.titles("  flour  "))
        assertEquals(emptyList(), s.alex.titles("chocolate lemons"))
    }

    @Test
    fun canSearchJustOneBox() = searchTest { s ->
        assertEquals(listOf("Chocolate chip cookies"), s.alex.titles("chocolate", s.desserts))
        assertEquals(HttpStatusCode.NotFound, s.alex.search("chocolate", s.samsBox).status)
    }

    @Test
    fun typedWildcardsAreJustCharacters() = searchTest { s ->
        // As wildcards these would match everything; as characters only the lemon bars' "100%" has one.
        assertEquals(listOf("Lemon bars"), s.alex.titles("%"))
        assertEquals(emptyList(), s.alex.titles("_"))
        assertEquals(listOf("Lemon bars"), s.alex.titles("100%"))
        assertEquals(emptyList(), s.alex.titles("   "))
    }
}
