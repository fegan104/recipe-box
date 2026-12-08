package com.frankegan.recipe_box.importer

import java.util.Base64
import com.frankegan.recipe_box.model.RecipeFile
import com.frankegan.recipe_box.model.ImportFilesRequest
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
import com.frankegan.recipe_box.model.displayText
import com.frankegan.recipe_box.model.scaledBy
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
import kotlin.test.assertTrue
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.http.ContentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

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
        val files = mutableListOf<List<RecipeFile>>()
        override suspend fun parse(source: String): RecipeContent = result.also { inputs += source }
        override suspend fun parseFiles(files: List<RecipeFile>): RecipeContent = result.also { this.files += files }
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

    private suspend fun TestUser.importFiles(box: RecipeBox, vararg files: RecipeFile): HttpResponse =
        client.post("/boxes/${box.id}/import/files") { setBody(ImportFilesRequest(files.toList())) }

    private fun file(name: String, type: String, bytes: Int = 100) =
        RecipeFile(name, type, Base64.getEncoder().encodeToString(ByteArray(bytes)))

    @Test
    fun importsPhotosOfARecipesPagesInOrder() = importTest { s ->
        // Bigger than the 1 MB other requests are allowed.
        val pages = arrayOf(file("page1.jpg", "image/jpeg", 900_000), file("page2.jpg", "image/jpeg", 900_000))
        val result = s.alex.importFiles(s.box, *pages)
        assertEquals(HttpStatusCode.OK, result.status)
        assertEquals(pancakes, result.body<ImportResult>().content)
        assertEquals(listOf("page1.jpg", "page2.jpg"), s.parser.files.single().map { it.name })
    }

    @Test
    fun importsOnePdf() = importTest { s ->
        assertEquals(HttpStatusCode.OK, s.alex.importFiles(s.box, file("cookbook.pdf", "application/pdf")).status)
    }

    @Test
    fun aPdfComesAloneAndOnlyPhotosAndPdfsAreRead() = importTest { s ->
        val mixed = s.alex.importFiles(s.box, file("cookbook.pdf", "application/pdf"), file("page.jpg", "image/jpeg"))
        assertEquals("Pick one PDF, or one or more photos.", mixed.body<ApiError>().message)
        val text = s.alex.importFiles(s.box, file("notes.txt", "text/plain"))
        assertEquals("notes.txt isn't a photo or a PDF.", text.body<ApiError>().message)
        assertEquals(HttpStatusCode.BadRequest, s.alex.importFiles(s.box).status)
        assertEquals(emptyList(), s.parser.files)
    }

    @Test
    fun filesHaveASizeLimit() = importTest { s ->
        val tooBig = s.alex.importFiles(s.box, file("huge.jpg", "image/jpeg", 16 * 1024 * 1024))
        assertEquals(HttpStatusCode.PayloadTooLarge, tooBig.status)
        assertEquals(emptyList(), s.parser.files)
    }

    @Test
    fun onlyMembersCanImportFiles() = importTest { s ->
        assertEquals(HttpStatusCode.NotFound, s.sam.importFiles(s.box, file("page.jpg", "image/jpeg")).status)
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

    /**
     * The Gemini parser against a stand-in for Gemini: the prompt says how to read package sizes
     * ("1 28-oz. can"), and the answer comes back as a count of cans with the size kept in the item.
     */
    @Test
    fun geminiParserReadsPackageSizesAsACountOfPackages() = testApplication {
        val beans = RecipeContent(
            "Weeknight Beans on Toast", servings = 4,
            ingredients = listOf(
                Ingredient("crushed tomatoes (28 oz)", 1.0, unit = "can"),
                Ingredient("white beans (15.5 oz), rinsed", 2.0, unit = "can"),
                Ingredient("baby spinach (5 oz), coarsely chopped", 1.0, unit = "package"),
                Ingredient("Canned Tomatoes (14 oz)", 1.0, unit = "can"),
            ),
        )
        var request = ""
        externalServices {
            hosts("https://generativelanguage.googleapis.com") {
                routing {
                    post("{...}") {
                        request = call.receiveText()
                        val answer = buildJsonObject {
                            putJsonArray("candidates") {
                                add(buildJsonObject {
                                    putJsonObject("content") {
                                        putJsonArray("parts") { add(buildJsonObject { put("text", Json.encodeToString(beans)) }) }
                                    }
                                })
                            }
                        }
                        call.respondText(answer.toString(), ContentType.Application.Json)
                    }
                }
            }
        }
        val client = createClient { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }
        val lines = "1 28-oz. can crushed tomatoes\n2 15.5-oz. cans white beans, rinsed\n1 14- ounce Canned Tomatoes"
        val draft = GeminiRecipeParser("test-key", "test-model", client).parse(lines)
        assertEquals(beans, draft)
        // A cook sees cans, and doubling the recipe doubles the cans, not the ounces.
        assertEquals("1 can crushed tomatoes (28 oz)", draft.ingredients[0].displayText())
        assertEquals("2 cans crushed tomatoes (28 oz)", draft.ingredients[0].scaledBy(2.0).displayText())
        for (example in listOf("1 28-oz. can crushed tomatoes", "1 14- ounce Canned Tomatoes", "crushed tomatoes (28 oz)")) {
            assertTrue(example in request, "The prompt should show how to read \"$example\"")
        }
        assertTrue(lines.replace("\n", "\\n") in request)
    }

    @Test
    fun refusesPrivateAddresses() {
        for (url in listOf("http://localhost:8080/me", "http://127.0.0.1/", "http://10.0.0.5/", "http://192.168.1.1/", "http://[::1]/")) {
            val error = assertFailsWith<ApiException>(url) { runBlocking { HttpPageFetcher().fetch(url) } }
            assertEquals(HttpStatusCode.BadRequest, error.status, url)
        }
    }
}
