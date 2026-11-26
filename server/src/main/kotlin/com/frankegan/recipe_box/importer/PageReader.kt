package com.frankegan.recipe_box.importer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup

/**
 * What we take from a page: its canonical URL, the schema.org Recipe JSON-LD
 * if it has one, and otherwise its readable text.
 */
data class PageContent(val canonicalUrl: String?, val recipeJsonLd: String?, val text: String)

object PageReader {
    /** Enough for any recipe, and keeps LLM calls small. */
    private const val MAX_TEXT = 30_000

    fun read(page: Page): PageContent {
        val doc = Jsoup.parse(page.html, page.url)
        val canonical = doc.selectFirst("link[rel=canonical]")?.absUrl("href")?.ifEmpty { null }
        val jsonLd = doc.select("script[type=application/ld+json]")
            .asSequence()
            .mapNotNull { runCatching { Json.parseToJsonElement(it.data()) }.getOrNull() }
            .mapNotNull(::findRecipe)
            .firstOrNull()
            ?.toString()
        doc.select("script, style, noscript, iframe, svg, nav, header, footer, aside, form").remove()
        val main = doc.selectFirst("article") ?: doc.selectFirst("main") ?: doc.body()
        return PageContent(canonical, jsonLd, main.text().take(MAX_TEXT))
    }

    /** Finds a Recipe object anywhere in JSON-LD: top level, in an array, or in "@graph". */
    private fun findRecipe(element: JsonElement): JsonObject? = when (element) {
        is JsonArray -> element.firstNotNullOfOrNull(::findRecipe)
        is JsonObject -> when {
            element.isRecipe() -> element
            else -> element["@graph"]?.let(::findRecipe)
        }
        else -> null
    }

    private fun JsonObject.isRecipe(): Boolean = when (val type = this["@type"]) {
        is JsonPrimitive -> type.content == "Recipe"
        is JsonArray -> type.any { (it as? JsonPrimitive)?.content == "Recipe" }
        else -> false
    }
}
