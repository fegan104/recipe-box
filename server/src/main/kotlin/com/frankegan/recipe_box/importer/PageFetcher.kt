package com.frankegan.recipe_box.importer

import com.frankegan.recipe_box.ApiException
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import java.net.InetAddress
import java.net.URI

/** A downloaded page. [url] is where we ended up after redirects. */
data class Page(val url: String, val html: String)

fun interface PageFetcher {
    suspend fun fetch(url: String): Page
}

/**
 * Fetches public web pages. The server will fetch any link it's given, so this
 * refuses addresses on private networks (including the server's own), follows
 * redirects itself to check each hop, and caps the size and time.
 */
class HttpPageFetcher(
    private val client: HttpClient = HttpClient(CIO) {
        followRedirects = false
        expectSuccess = false
        install(HttpTimeout) { requestTimeoutMillis = 15_000 }
    },
) : PageFetcher {
    private val maxBytes = 5L * 1024 * 1024
    private val maxRedirects = 5

    override suspend fun fetch(url: String): Page {
        var current = url
        repeat(maxRedirects + 1) {
            requirePublic(current)
            val response = try {
                client.get(current) {
                    header(HttpHeaders.UserAgent, "Mozilla/5.0 (compatible; RecipeBox/1.0)")
                    header(HttpHeaders.Accept, "text/html,application/xhtml+xml")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw ApiException(HttpStatusCode.BadGateway, "Couldn't open that page.")
            }
            val location = response.headers[HttpHeaders.Location]
            if (response.status.value in 300..399 && location != null) {
                current = URI(current).resolve(location).toString()
                return@repeat
            }
            // Some sites (Serious Eats, for one) put pages behind a bot check that only a real browser passes.
            if (response.status.value in setOf(401, 403, 429) || response.headers["cf-mitigated"] != null) {
                val site = URI(current).host.removePrefix("www.")
                throw ApiException(
                    HttpStatusCode.UnprocessableEntity,
                    "$site doesn't let apps read its pages. Open the recipe in your browser, copy its text, and paste that here instead.",
                )
            }
            if (!response.status.isSuccess()) {
                throw ApiException(HttpStatusCode.BadGateway, "Couldn't load that page (it answered ${response.status.value}).")
            }
            val bytes = response.bodyAsChannel().readRemaining(maxBytes).readByteArray()
            return Page(current, bytes.decodeToString())
        }
        throw ApiException(HttpStatusCode.BadGateway, "That page redirects too many times.")
    }

    private suspend fun requirePublic(url: String) {
        val host = runCatching { URI(url).host }.getOrNull()
            ?: throw ApiException(HttpStatusCode.BadRequest, "That isn't a web address.")
        val addresses = withContext(Dispatchers.IO) { runCatching { InetAddress.getAllByName(host).toList() }.getOrNull() }
            ?: throw ApiException(HttpStatusCode.BadGateway, "Couldn't find that website.")
        val private = addresses.any {
            it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress || it.isAnyLocalAddress ||
                it.isMulticastAddress || (it.address.size == 16 && (it.address[0].toInt() and 0xfe) == 0xfc)
        }
        if (private) throw ApiException(HttpStatusCode.BadRequest, "That address isn't a public website.")
    }
}
