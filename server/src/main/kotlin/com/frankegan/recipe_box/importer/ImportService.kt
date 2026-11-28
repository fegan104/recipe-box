package com.frankegan.recipe_box.importer

import com.frankegan.recipe_box.ApiException
import com.frankegan.recipe_box.db.ImportCache
import com.frankegan.recipe_box.db.Recipes
import com.frankegan.recipe_box.db.query
import com.frankegan.recipe_box.db.requireMember
import com.frankegan.recipe_box.model.ImportResult
import com.frankegan.recipe_box.model.RecipeContent
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.upsert
import java.time.Clock
import java.util.UUID

/**
 * Imports a recipe from a link or pasted text into a draft for the user to review.
 * Links are cleaned and cached, so each page is fetched and parsed once.
 */
class ImportService(
    private val db: Database,
    private val fetcher: PageFetcher,
    /** Null when no Gemini key is configured. */
    private val parser: RecipeParser?,
    private val clock: Clock = Clock.systemUTC(),
) {
    companion object {
        /** Bump when the prompt or schema changes so cached drafts are parsed again. */
        const val PARSER_VERSION = 3
        private const val MAX_TEXT = 30_000
    }

    suspend fun import(userId: UUID, boxId: UUID, input: String, fresh: Boolean): ImportResult {
        db.query { requireMember(userId, boxId) }
        requireParser() // fail before fetching anything
        val link = Urls.link(input)
        return if (link != null) importLink(boxId, link, fresh) else ImportResult(parse(input.take(MAX_TEXT)))
    }

    private fun requireParser(): RecipeParser =
        parser ?: throw ApiException(HttpStatusCode.ServiceUnavailable, "Recipe import isn't set up on the server (no GEMINI_API_KEY).")

    /** Imports the already-cleaned address [shared]. */
    private suspend fun importLink(boxId: UUID, shared: String, fresh: Boolean): ImportResult {
        cached(shared, fresh)?.let { return result(boxId, it) }

        val page = fetcher.fetch(shared)
        val content = PageReader.read(page)
        val urls = listOfNotNull(shared, Urls.clean(page.url), content.canonicalUrl?.let(Urls::clean)).distinct()
        urls.drop(1).firstNotNullOfOrNull { cached(it, fresh) }?.let { return result(boxId, it, remember = urls) }

        val sourceUrl = urls.last()
        val draft = parse(content.recipeJsonLd ?: content.text).copy(sourceUrl = sourceUrl)
        return result(boxId, draft, remember = urls)
    }

    private suspend fun parse(source: String): RecipeContent {
        if (source.isBlank()) throw ApiException(HttpStatusCode.BadRequest, "Paste a link or a recipe.")
        val draft = requireParser().parse(source)
        if (draft.title.isBlank()) throw ApiException(HttpStatusCode.UnprocessableEntity, "Couldn't find a recipe there.")
        // Models sometimes repeat the amount as a "range" or send zero; keep the data clean.
        val ingredients = draft.ingredients.map { ingredient ->
            val quantity = ingredient.quantity?.takeIf { it > 0 }
            ingredient.copy(quantity = quantity, quantityMax = ingredient.quantityMax?.takeIf { quantity != null && it > quantity })
        }
        return draft.copy(servings = draft.servings.coerceIn(1, 1000), ingredients = ingredients)
    }

    private suspend fun cached(url: String, fresh: Boolean): RecipeContent? = if (fresh) null else db.query {
        ImportCache.selectAll()
            .where { (ImportCache.url eq url) and (ImportCache.parserVersion eq PARSER_VERSION) }
            .singleOrNull()
            ?.get(ImportCache.content)
    }

    /** Caches [draft] under every URL in [remember], and notes if the box already has it. */
    private suspend fun result(boxId: UUID, draft: RecipeContent, remember: List<String> = emptyList()): ImportResult = db.query {
        remember.forEach { url ->
            ImportCache.upsert {
                it[ImportCache.url] = url
                it[content] = draft
                it[parserVersion] = PARSER_VERSION
                it[createdAt] = clock.instant()
            }
        }
        val sources = (remember + listOfNotNull(draft.sourceUrl)).distinct()
        val existing = Recipes.selectAll()
            .where { (Recipes.boxId eq boxId) and (Recipes.sourceUrl inList sources) }
            .firstOrNull()
            ?.get(Recipes.id)?.value?.toString()
        ImportResult(draft, existing)
    }
}
