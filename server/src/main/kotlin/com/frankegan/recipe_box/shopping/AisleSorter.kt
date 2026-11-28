package com.frankegan.recipe_box.shopping

import com.frankegan.recipe_box.model.Aisle
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Says which aisle each shopping-list item is in. Items it isn't sure about go in [Aisle.OTHER]. */
fun interface AisleSorter {
    /** [items] are [aisleKey][com.frankegan.recipe_box.model.aisleKey]s, like "flour"; returns an aisle for each. */
    suspend fun sort(items: List<String>): Map<String, Aisle>
}

/**
 * Asks Gemini's Decisions API: one multiple-choice question per item, all in one request,
 * answered with the aisle and how sure it is.
 */
class GeminiAisleSorter(
    private val apiKey: String,
    private val model: String = "gemini-decision-1",
    private val client: HttpClient = HttpClient(CIO) {
        install(HttpTimeout) { requestTimeoutMillis = 20_000 }
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    },
) : AisleSorter {
    // The API takes up to 1,000 questions a request.
    override suspend fun sort(items: List<String>): Map<String, Aisle> =
        items.chunked(500).fold(emptyMap()) { sorted, chunk -> sorted + sortChunk(chunk) }

    private suspend fun sortChunk(items: List<String>): Map<String, Aisle> {
        val response = client.post("https://generativelanguage.googleapis.com/v1beta/decisions") {
            header("x-goog-api-key", apiKey)
            contentType(ContentType.Application.Json)
            setBody(request(items))
        }
        check(response.status.isSuccess()) { "Decisions API answered ${response.status.value}" }
        val answers = response.body<JsonObject>()["answers"]?.jsonObject ?: error("Decisions API returned no answers")
        return items.withIndex().associate { (i, item) ->
            val answer = answers["item$i"]?.jsonObject
            val choice = answer?.get("choice")?.jsonPrimitive?.content
            val confidence = answer?.get("confidence")?.jsonPrimitive?.doubleOrNull ?: 0.0
            val aisle = Aisle.entries.firstOrNull { it.name == choice }?.takeIf { confidence >= MIN_CONFIDENCE }
            item to (aisle ?: Aisle.OTHER)
        }
    }

    private fun request(items: List<String>) = buildJsonObject {
        put("model", model)
        put("input", "A family's grocery shopping list. Each question is about one item on it.")
        putJsonObject("questions") {
            items.forEachIndexed { i, item ->
                putJsonObject("item$i") {
                    put("type", "choice")
                    put("instructions", "Which aisle of a typical grocery store is \"$item\" found in?")
                    putJsonObject("criteria") { Aisle.entries.forEach { put(it.name, it.description) } }
                }
            }
        }
    }

    private companion object {
        /** Below this, a wrong aisle is likelier than not, and "Other" is more honest. */
        const val MIN_CONFIDENCE = 0.5
    }
}
