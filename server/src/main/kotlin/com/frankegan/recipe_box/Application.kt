package com.frankegan.recipe_box

import com.frankegan.recipe_box.auth.AuthService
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
import com.frankegan.recipe_box.recipes.recipeRoutes
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.http.content.staticResources
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.jdbc.Database

/** Thrown from services to send a specific status and message to the client. */
class ApiException(val status: HttpStatusCode, override val message: String) : RuntimeException(message)

fun main() {
    val config = AppConfig.fromEnv()
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") { module(config) }
        .start(wait = true)
}

fun Application.module(config: AppConfig) {
    val (db, dataSource) = DatabaseFactory.connect(config.databaseUrl)
    monitor.subscribe(ApplicationStopped) { dataSource.close() }
    val parser = config.geminiApiKey?.let { GeminiRecipeParser(it, config.geminiModel) }
    if (parser == null) log.warn("GEMINI_API_KEY isn't set, so recipe import is turned off.")
    module(db, parser = parser)
}

fun Application.module(db: Database, fetcher: PageFetcher = HttpPageFetcher(), parser: RecipeParser? = null) {
    DatabaseFactory.createSchema(db)
    val auth = AuthService(db)

    runBlocking { auth.bootstrapInvite() }?.let { token ->
        log.warn("No users yet. Register the first account with invite code: $token")
    }

    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true })
    }
    install(CallLogging)
    // The web app's Wasm and fonts are large; gzip shrinks them a lot.
    install(Compression)
    install(StatusPages) {
        exception<ApiException> { call, e ->
            call.respond(e.status, ApiError(e.message))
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
        }
        authRoutes(auth)
        recipeRoutes(RecipeService(db))
        sharingRoutes(SharingService(db))
        importRoutes(ImportService(db, fetcher, parser))
    }
}
