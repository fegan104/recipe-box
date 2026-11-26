package com.frankegan.recipe_box.importer

import com.frankegan.recipe_box.ApiException
import com.frankegan.recipe_box.TestDatabase
import com.frankegan.recipe_box.TestUser
import com.frankegan.recipe_box.model.ApiError
import com.frankegan.recipe_box.model.ImportRequest
import com.frankegan.recipe_box.model.ImportResult
import com.frankegan.recipe_box.model.Ingredient
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.module
import com.frankegan.recipe_box.signUp
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ImportTest {
    private val pancakes = RecipeContent("Pancakes", servings = 4, ingredients = listOf(Ingredient("flour", 1.5, unit = "cup")))

    /** Serves canned pages and counts fetches. */
    private class FakeWeb(val pages: Map<String, Page>) : PageFetcher {
        val fetched = mutableListOf<String>()
        override suspend fun fetch(url: String): Page {
            fetched += url
            return pages[url] ?: throw ApiException(HttpStatusCode.BadGateway, "No such page.")
        }
    }

    /** Returns [result] and records what it was asked to parse. */
    private class FakeParser(val result: RecipeContent) : RecipeParser {
        val inputs = mutableListOf<String>()
        override suspend fun parse(source: String): RecipeContent = result.also { inputs += source }
    }

    private val blog = Page(
        "https://blog.example/pancakes",
        """<html><head><link rel="canonical" href="https://blog.example/pancakes">
           <script type="application/ld+json">{"@type":"Recipe","name":"Pancakes"}</script></head>
           <body>Long story…</body></html>""",
    )

    private class Setup(val alex: TestUser, val sam: TestUser, val box: RecipeBox, val web: FakeWeb, val parser: FakeParser)

    private fun importTest(
        pages: Map<String, Page> = mapOf("https://blog.example/pancakes" to blog),
        parser: FakeParser? = FakeParser(pancakes),
        block: suspend ApplicationTestBuilder.(Setup) -> Unit,
    ) {
        val db = TestDatabase.fresh()
        val web = FakeWeb(pages)
        testApplication {
            application { module(db, fetcher = web, parser = parser) }
            startApplication()
            val alex = signUp(db, "alex")
            val sam = signUp(db, "sam")
            val box = alex.client.get("/boxes").body<List<RecipeBox>>().single()
            block(Setup(alex, sam, box, web, parser ?: FakeParser(pancakes)))
        }
    }

    private suspend fun TestUser.import(box: RecipeBox, input: String, fresh: Boolean = false): HttpResponse =
        client.post("/boxes/${box.id}/import") { setBody(ImportRequest(input, fresh)) }

    @Test
    fun importsALinkUsingItsJsonLd() = importTest { s ->
        val result = s.alex.import(s.box, "https://blog.example/pancakes?utm_source=pinterest#recipe").body<ImportResult>()
        assertEquals(pancakes.copy(sourceUrl = "https://blog.example/pancakes"), result.content)
        assertNull(result.existingRecipeId)
        assertEquals(listOf("https://blog.example/pancakes"), s.web.fetched)
        assertEquals(listOf("""{"@type":"Recipe","name":"Pancakes"}"""), s.parser.inputs)
    }

    @Test
    fun theSamePageIsOnlyParsedOnce() = importTest { s ->
        s.alex.import(s.box, "https://blog.example/pancakes")
        s.alex.import(s.box, "https://www.blog.example/pancakes/?fbclid=123")
        assertEquals(1, s.web.fetched.size)
        assertEquals(1, s.parser.inputs.size)
    }

    @Test
    fun redirectsAndCanonicalUrlsShareTheCache() = importTest(
        pages = mapOf(
            "https://short.example/p" to blog.copy(url = "https://blog.example/pancakes"),
            "https://m.blog.example/pancakes" to blog.copy(url = "https://m.blog.example/pancakes"),
        ),
    ) { s ->
        s.alex.import(s.box, "https://short.example/p")
        // A different link to the same page: fetched (we can't know yet), but not parsed again.
        val result = s.alex.import(s.box, "https://m.blog.example/pancakes").body<ImportResult>()
        assertEquals("https://blog.example/pancakes", result.content.sourceUrl)
        assertEquals(1, s.parser.inputs.size)
        // And the canonical URL itself is a cache hit without fetching.
        s.alex.import(s.box, "https://blog.example/pancakes")
        assertEquals(2, s.web.fetched.size)
    }

    @Test
    fun freshSkipsTheCache() = importTest { s ->
        s.alex.import(s.box, "https://blog.example/pancakes")
        s.alex.import(s.box, "https://blog.example/pancakes", fresh = true)
        assertEquals(2, s.parser.inputs.size)
    }

    @Test
    fun noticesTheBoxAlreadyHasIt() = importTest { s ->
        val draft = s.alex.import(s.box, "https://blog.example/pancakes").body<ImportResult>().content
        val saved = s.alex.client.post("/boxes/${s.box.id}/recipes") { setBody(draft) }.body<Recipe>()
        val again = s.alex.import(s.box, "https://blog.example/pancakes?utm_campaign=x").body<ImportResult>()
        assertEquals(saved.id, again.existingRecipeId)
    }

    @Test
    fun importsPastedText() = importTest { s ->
        val text = "Pancakes\n1 1/2 cups flour\nMix and cook."
        val result = s.alex.import(s.box, text).body<ImportResult>()
        assertEquals(pancakes, result.content)
        assertEquals(listOf(text), s.parser.inputs)
        assertEquals(emptyList(), s.web.fetched)
    }

    @Test
    fun tidiesWhatTheModelReturns() = importTest(
        parser = FakeParser(
            RecipeContent(
                "Soup", servings = 0,
                ingredients = listOf(Ingredient("carrots", 2.0, 2.0), Ingredient("salt", 0.0, unit = "pinch"), Ingredient("leeks", 1.0, 2.0)),
            ),
        ),
    ) { s ->
        val draft = s.alex.import(s.box, "Soup with carrots").body<ImportResult>().content
        assertEquals(1, draft.servings)
        assertEquals(
            listOf(Ingredient("carrots", 2.0), Ingredient("salt", unit = "pinch"), Ingredient("leeks", 1.0, 2.0)),
            draft.ingredients,
        )
    }

    @Test
    fun noRecipeFound() = importTest(parser = FakeParser(RecipeContent("", servings = 4))) { s ->
        val response = s.alex.import(s.box, "just some words")
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals("Couldn't find a recipe there.", response.body<ApiError>().message)
    }

    @Test
    fun turnedOffWithoutAKey() = importTest(parser = null) { s ->
        assertEquals(HttpStatusCode.ServiceUnavailable, s.alex.import(s.box, "Pancakes").status)
        assertEquals(HttpStatusCode.ServiceUnavailable, s.alex.import(s.box, "https://blog.example/pancakes").status)
        assertEquals(emptyList(), s.web.fetched)
    }

    @Test
    fun onlyMembersCanImportIntoABox() = importTest { s ->
        assertEquals(HttpStatusCode.NotFound, s.sam.import(s.box, "https://blog.example/pancakes").status)
        assertEquals(emptyList(), s.web.fetched)
    }

    @Test
    fun refusesPrivateAddresses() {
        for (url in listOf("http://localhost:8080/me", "http://127.0.0.1/", "http://10.0.0.5/", "http://192.168.1.1/", "http://[::1]/")) {
            val error = assertFailsWith<ApiException>(url) { runBlocking { HttpPageFetcher().fetch(url) } }
            assertEquals(HttpStatusCode.BadRequest, error.status, url)
        }
    }
}
