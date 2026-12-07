package com.frankegan.recipe_box

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.http.fromHttpToGmtDate
import io.ktor.util.date.GMTDate
import io.ktor.util.date.truncateToSeconds
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The server serves the bundled web app, with cache rules a browser or CDN can follow. */
class WebAppTest {
    /** The content-hashed .wasm files in this build (their names change every build). */
    private val hashedWasm = File(javaClass.classLoader.getResource("web/index.html")!!.toURI()).parentFile
        .listFiles { file -> file.name.matches(Regex("[0-9a-f]{16,}\\.wasm")) }!!
        .map { it.name }

    private fun webTest(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application { module(TestDatabase.fresh()) }
        block()
    }

    private suspend fun ApplicationTestBuilder.fetch(path: String, gzip: Boolean = false, etag: String? = null): HttpResponse =
        client.get(path) {
            if (gzip) header(HttpHeaders.AcceptEncoding, "gzip")
            etag?.let { header(HttpHeaders.IfNoneMatch, it) }
        }

    @Test
    fun servesTheAppAtTheRoot() = webTest {
        val page = fetch("/")
        assertEquals(HttpStatusCode.OK, page.status)
        assertEquals(ContentType.Text.Html, page.contentType()?.withoutParameters())
        assertEquals("public, no-cache", page.headers[HttpHeaders.CacheControl])
    }

    @Test
    fun hashedWasmIsCachedForAYear() = webTest {
        assertTrue(hashedWasm.isNotEmpty())
        val wasm = fetch("/${hashedWasm.first()}")
        assertEquals(HttpStatusCode.OK, wasm.status)
        assertEquals(ContentType("application", "wasm"), wasm.contentType())
        assertEquals("public, max-age=31536000, immutable", wasm.headers[HttpHeaders.CacheControl])
    }

    @Test
    fun unchangedFilesAnswer304() = webTest {
        for (gzip in listOf(false, true)) {
            val first = fetch("/webApp.js", gzip = gzip)
            assertEquals("public, no-cache", first.headers[HttpHeaders.CacheControl])
            val etag = assertNotNull(first.headers[HttpHeaders.ETag], "gzip=$gzip")
            assertEquals(HttpStatusCode.NotModified, fetch("/webApp.js", gzip = gzip, etag = etag).status, "gzip=$gzip")
        }
    }

    @Test
    fun thePageAnswers304OnlyWhenUnchanged() = webTest {
        val etag = assertNotNull(fetch("/").headers[HttpHeaders.ETag])
        assertEquals(HttpStatusCode.NotModified, fetch("/", etag = etag).status)
        assertEquals(HttpStatusCode.OK, fetch("/", etag = "\"an-older-build\"").status)
    }

    /**
     * Files packed into the server's jar have no real modification time (it reads as 1970). Saying
     * so would tell browsers their old copy is still current, forever; the server's start time doesn't.
     */
    @Test
    fun oldCopiesAreReplacedAfterADeploy() {
        val beforeStart = GMTDate().truncateToSeconds()
        webTest {
        for (path in listOf("/", "/webApp.js")) {
            val old = client.get(path) { header(HttpHeaders.IfModifiedSince, "Thu, 01 Jan 1970 00:00:01 GMT") }
            assertEquals(HttpStatusCode.OK, old.status, path)
            val lastModified = assertNotNull(old.headers[HttpHeaders.LastModified], path)
            assertTrue(lastModified.fromHttpToGmtDate() >= beforeStart, "$path: $lastModified")
            val current = client.get(path) { header(HttpHeaders.IfModifiedSince, lastModified) }
            assertEquals(HttpStatusCode.NotModified, current.status, path)
        }
        }
    }

    @Test
    fun cacheRules() {
        assertEquals("public, max-age=31536000, immutable", webCacheControl("/658820f72b4617efb380.wasm"))
        assertEquals("public, no-cache", webCacheControl("/webApp.js"))
        assertEquals("public, no-cache", webCacheControl("/index.html"))
        assertEquals("public, no-cache", webCacheControl("/composeResources/recipe_box.app.shared.generated.resources/font/lekton_bold.ttf"))
    }
}
