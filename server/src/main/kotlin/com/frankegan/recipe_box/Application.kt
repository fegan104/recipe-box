package com.frankegan.recipe_box

import com.frankegan.recipe_box.auth.AuthService
import com.frankegan.recipe_box.auth.PasskeyService
import com.frankegan.recipe_box.auth.assetLinks
import com.frankegan.recipe_box.auth.passkeyRoutes
import com.frankegan.recipe_box.config.SignInConfig
import com.frankegan.recipe_box.auth.authRoutes
import com.frankegan.recipe_box.auth.installAuth
import com.frankegan.recipe_box.config.AppConfig
import com.frankegan.recipe_box.db.DatabaseFactory
import com.frankegan.recipe_box.importer.GeminiRecipeParser
import com.frankegan.recipe_box.importer.HttpPageFetcher
import com.frankegan.recipe_box.importer.ImportService
import com.frankegan.recipe_box.importer.PageFetcher
import com.frankegan.recipe_box.importer.RecipeParser
import com.frankegan.recipe_box.importer.importRoutes
import com.frankegan.recipe_box.model.ApiError
import com.frankegan.recipe_box.recipes.RecipeService
import com.frankegan.recipe_box.recipes.SharingService
import com.frankegan.recipe_box.recipes.sharingRoutes
import com.frankegan.recipe_box.shopping.ShoppingService
import com.frankegan.recipe_box.shopping.shoppingRoutes
import com.frankegan.recipe_box.recipes.recipeRoutes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.application.ApplicationCall
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import com.frankegan.recipe_box.auth.currentUser
import io.ktor.server.http.content.ETagProvider
import io.ktor.server.http.content.staticResources
import io.ktor.server.plugins.conditionalheaders.ConditionalHeaders
import io.ktor.server.response.header
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.excludeContentType
import io.ktor.server.sse.SSE
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.jdbc.Database

/** Webpack names these by content hash (e.g. 658820f72b4617efb380.wasm), so a new build means a new name. */
private val hashedFile = Regex("""(^|/)[0-9a-f]{16,}\.\w+$""")

/**
 * Cache rules for the web app's files, for browsers and for a CDN like Cloudflare.
 * Content-hashed files never change, so they're kept for a year. Everything else
 * (index.html, webApp.js, fonts) keeps its name across builds, so it's checked for
 * changes on every visit, which costs only a 304 when nothing changed.
 */
fun webCacheControl(path: String): String =
    if (hashedFile.containsMatchIn(path)) "public, max-age=31536000, immutable" else "public, no-cache"

/** The rate limit shared by sign-in, sign-up and joining a box. */
val SIGN_IN_LIMIT = RateLimitName("sign-in")

/** Imports per account, since each can be a Gemini call. Far more than anyone imports by hand. */
val IMPORT_LIMIT = RateLimitName("import")

/**
 * The visitor's address, for rate limiting. Behind Cloudflare that's CF-Connecting-IP;
 * on Cloud Run alone it's the last X-Forwarded-For entry, which Google's front end adds.
 * (Someone bypassing Cloudflare could fake the header, but only to spread their own
 * tries across made-up addresses, which is fine for a family app.)
 */
fun ApplicationCall.clientAddress(): String =
    request.headers["CF-Connecting-IP"]
        ?: request.headers[HttpHeaders.XForwardedFor]?.split(",")?.last()?.trim()
        ?: request.local.remoteHost

/** Thrown from services to send a specific status and message to the client. */
class ApiException(val status: HttpStatusCode, override val message: String) : RuntimeException(message)

fun main(args: Array<String>) {
    val config = AppConfig.fromEnv()
    if (args.firstOrNull() == "recovery-code") return printRecoveryCode(config, username = args.getOrNull(1))
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") { module(config) }
        .start(wait = true)
}

/**
 * `server recovery-code <username>`: prints a one-time code that signs that person in, for
 * when they've lost every device with their passkey. They enter it under "I have a code",
 * then add a new passkey from the menu. Run it with DATABASE_URL pointing at the database.
 */
private fun printRecoveryCode(config: AppConfig, username: String?) {
    requireNotNull(username) { "Usage: server recovery-code <username>" }
    val (db, dataSource) = DatabaseFactory.connect(config.databaseUrl)
    dataSource.use {
        DatabaseFactory.createSchema(db)
        val code = runBlocking { AuthService(db).createRecoveryCode(username) }
        println(if (code == null) "No user called \"$username\"." else "Recovery code for $username (works once, for a day): $code")
    }
}

fun Application.module(config: AppConfig) {
    val (db, dataSource) = DatabaseFactory.connect(config.databaseUrl)
    monitor.subscribe(ApplicationStopped) { dataSource.close() }
    val parser = config.geminiApiKey?.let { GeminiRecipeParser(it, config.geminiModel) }
    if (parser == null) log.warn("GEMINI_API_KEY isn't set, so recipe import is turned off.")
    module(db, parser = parser, signIn = config.signIn)
}

fun Application.module(
    db: Database,
    fetcher: PageFetcher = HttpPageFetcher(),
    parser: RecipeParser? = null,
    signIn: SignInConfig = SignInConfig(),
) {
    DatabaseFactory.createSchema(db)
    val auth = AuthService(db)

    runBlocking { auth.bootstrapInvite() }?.let { token ->
        log.warn("No users yet. Register the first account with invite code: $token")
    }

    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true })
    }
    install(CallLogging)
    // Nothing the app sends is anywhere near this; it just stops oversized uploads from eating memory.
    install(RequestBodyLimit) { bodyLimit { 1024L * 1024L } }
    install(RateLimit) {
        // Slows down guessing codes (invites, recovery and review): 10 tries a minute per address.
        register(SIGN_IN_LIMIT) {
            rateLimiter(limit = 10, refillPeriod = 60.seconds)
            requestKey { call -> call.clientAddress() }
        }
        register(IMPORT_LIMIT) {
            rateLimiter(limit = 30, refillPeriod = 1.hours)
            requestKey { call -> call.currentUser().id }
        }
    }
    // The web app's Wasm and fonts are large; gzip shrinks them a lot.
    // Server-sent events, for live shopping-list updates.
    install(SSE)
    install(Compression) {
        // Compressing an event stream would hold events back until a buffer fills.
        excludeContentType(ContentType.Text.EventStream)
    }
    // Answers If-None-Match with 304 Not Modified when a file's ETag hasn't changed.
    install(ConditionalHeaders)
    install(StatusPages) {
        exception<ApiException> { call, e ->
            call.respond(e.status, ApiError(e.message))
        }
        exception<PayloadTooLargeException> { call, _ ->
            call.respond(HttpStatusCode.PayloadTooLarge, ApiError("That's too big to send."))
        }
        status(HttpStatusCode.TooManyRequests) { call, status ->
            call.respond(status, ApiError("Too many tries. Wait a while and try again."))
        }
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ApiError("Malformed request."))
        }
        exception<Throwable> { call, e ->
            call.application.log.error("Unhandled error", e)
            call.respond(HttpStatusCode.InternalServerError, ApiError("Something went wrong."))
        }
    }
    installAuth(auth)

    routing {
        get("/health") { call.respondText("ok") }
        // The web app: index.html at /, plus its scripts, Wasm and resources.
        staticResources("/", "web") {
            contentType { url -> if (url.path.endsWith(".wasm")) ContentType("application", "wasm") else null }
            // With an ETag, a browser or CDN can ask "has this changed?" and get a cheap 304 back.
            etag(ETagProvider.StrongSha256)
            modify { url, call -> call.response.header(HttpHeaders.CacheControl, webCacheControl(url.path)) }
        }
        assetLinks(signIn)
        authRoutes(auth)
        passkeyRoutes(PasskeyService(db, auth, signIn))
        recipeRoutes(RecipeService(db))
        sharingRoutes(SharingService(db))
        importRoutes(ImportService(db, fetcher, parser))
        shoppingRoutes(ShoppingService(db), db)
    }
}
