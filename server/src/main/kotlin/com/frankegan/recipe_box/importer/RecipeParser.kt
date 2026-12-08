package com.frankegan.recipe_box.importer

import com.frankegan.recipe_box.ApiException
import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.model.RecipeFile
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Turns recipe text (or a page's recipe JSON-LD), or photos or a PDF of a recipe, into a [RecipeContent] draft. */
interface RecipeParser {
    suspend fun parse(source: String): RecipeContent

    /** [files] are one PDF, or photos of the recipe's pages in order. */
    suspend fun parseFiles(files: List<RecipeFile>): RecipeContent
}

/** Asks Gemini for JSON shaped exactly like [RecipeContent]. */
class GeminiRecipeParser(
    private val apiKey: String,
    private val model: String,
    private val client: HttpClient = HttpClient(CIO) {
        expectSuccess = false
        install(HttpTimeout) { requestTimeoutMillis = 60_000 }
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    },
) : RecipeParser {
    override suspend fun parse(source: String): RecipeContent =
        read(listOf(buildJsonObject { put("text", source) }))

    override suspend fun parseFiles(files: List<RecipeFile>): RecipeContent = read(
        listOf(buildJsonObject { put("text", "The recipe is in these files, in page order.") }) +
            files.map { file ->
                buildJsonObject {
                    putJsonObject("inlineData") {
                        put("mimeType", file.mimeType)
                        put("data", file.data)
                    }
                }
            },
    )

    /** Sends [parts] (text, and any photos or PDF) and reads back the draft. */
    private suspend fun read(parts: List<JsonObject>): RecipeContent {
        var response = send(parts)
        // Gemini sometimes answers "busy" (429/5xx) for a moment; wait and try again a couple of times.
        for (delayMillis in listOf(1_000L, 3_000L)) {
            if (response.status.value != 429 && response.status.value < 500) break
            delay(delayMillis)
            response = send(parts)
        }
        if (response.status.value == 429 || response.status.value >= 500) {
            throw ApiException(HttpStatusCode.ServiceUnavailable, "The recipe reader is busy right now. Try again in a minute.")
        }
        if (!response.status.isSuccess()) {
            throw ApiException(HttpStatusCode.BadGateway, "The recipe reader failed (${response.status.value}).")
        }
        val text = response.body<JsonObject>()["candidates"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("text")?.jsonPrimitive?.content
            ?: throw ApiException(HttpStatusCode.BadGateway, "The recipe reader returned nothing.")
        return runCatching { lenientJson.decodeFromString<RecipeContent>(text) }.getOrElse {
            throw ApiException(HttpStatusCode.BadGateway, "The recipe reader returned something unreadable.")
        }
    }

    private suspend fun send(parts: List<JsonObject>): HttpResponse = try {
        client.post("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent") {
            header("x-goog-api-key", apiKey)
            contentType(ContentType.Application.Json)
            setBody(request(parts))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw ApiException(HttpStatusCode.BadGateway, "Couldn't reach the recipe reader.")
    }

    private fun request(parts: List<JsonObject>) = buildJsonObject {
        putJsonObject("systemInstruction") {
            putJsonArray("parts") { add(buildJsonObject { put("text", INSTRUCTIONS) }) }
        }
        putJsonArray("contents") {
            add(buildJsonObject {
                put("role", "user")
                putJsonArray("parts") { parts.forEach { add(it) } }
            })
        }
        putJsonObject("generationConfig") {
            put("responseMimeType", "application/json")
            put("responseJsonSchema", schema)
            put("temperature", 0)
        }
    }

    companion object {
        private val lenientJson = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        private val INSTRUCTIONS = """
            You turn recipes into structured data for a home cook's recipe box.
            The input is a schema.org Recipe in JSON-LD, the text of a web page or note, or photos
            or a PDF of a recipe (a cookbook page, a recipe card, a handwritten note).
            Extract the one main recipe. Ignore ads, stories, comments and navigation.
            - title: the recipe's name. If there is no recipe at all, return an empty title.
            - description: the recipe's own short description, or null if it has none. Never write one yourself.
            - servings: the recipe's yield as a whole number: how many it serves, or how many it makes
              ("makes 2 dozen cookies" is 24). Estimate 4 if it doesn't say.
            - prepMinutes / cookMinutes: whole minutes, or null if not given.
            - ingredients: one entry per line, in order. quantity is a decimal number
              ("1 1/2" is 1.5, "½" is 0.5); for a range like "2-3" use quantity 2 and quantityMax 3.
              quantityMax is null unless the amount really is a range.
              unit uses the short form for measures (tsp, tbsp, cup, oz, lb, g, kg, ml, l) and a
              singular word for anything else (clove, can, pinch, slice), or null when there is none
              (as in "3 eggs"). item is everything else, including notes like ", finely chopped".
              A count followed by a size is a count of packages or pieces, never an amount of the size:
              "1 28-oz. can crushed tomatoes" is quantity 1, unit can, item "crushed tomatoes (28 oz)";
              "2 15.5-oz. cans white beans, rinsed" is quantity 2, unit can, item "white beans (15.5 oz), rinsed";
              "1 14- ounce Canned Tomatoes" is quantity 1, unit can, item "Canned Tomatoes (14 oz)";
              "1 5-oz. package baby spinach" is quantity 1, unit package, item "baby spinach (5 oz)";
              "1 12" sub roll" is quantity 1, unit null, item "12-inch sub roll".
              Lines without an amount ("salt to taste") have a null quantity and unit and keep the whole line in item.
            - steps: each step as plain sentences, without numbers or headings. Leave out filler
              like "Gather all ingredients." that isn't an actual instruction.
            Copy the recipe faithfully. Don't invent ingredients or steps.
        """.trimIndent()

        private fun nullable(type: String) = buildJsonObject { putJsonArray("type") { add(type); add("null") } }

        private val schema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("title") { put("type", "string") }
                put("description", nullable("string"))
                putJsonObject("servings") { put("type", "integer") }
                put("prepMinutes", nullable("integer"))
                put("cookMinutes", nullable("integer"))
                putJsonObject("ingredients") {
                    put("type", "array")
                    putJsonObject("items") {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("item") { put("type", "string") }
                            put("quantity", nullable("number"))
                            put("quantityMax", nullable("number"))
                            put("unit", nullable("string"))
                        }
                        putJsonArray("required") { add("item"); add("quantity"); add("quantityMax"); add("unit") }
                    }
                }
                putJsonObject("steps") {
                    put("type", "array")
                    putJsonObject("items") { put("type", "string") }
                }
            }
            putJsonArray("required") {
                listOf("title", "description", "servings", "prepMinutes", "cookMinutes", "ingredients", "steps").forEach { add(it) }
            }
        }
    }
}
