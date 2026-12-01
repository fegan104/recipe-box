package com.frankegan.recipe_box.data

import com.frankegan.recipe_box.model.RecipeFile
import com.frankegan.recipe_box.model.ImportFilesRequest
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.HttpTimeout
import com.frankegan.recipe_box.model.Aisle
import com.frankegan.recipe_box.model.ApiError
import com.frankegan.recipe_box.model.BoxRequest
import com.frankegan.recipe_box.model.AddShoppingItems
import com.frankegan.recipe_box.model.CopyRecipeRequest
import com.frankegan.recipe_box.model.PasskeyCeremony
import com.frankegan.recipe_box.model.PasskeyFinish
import com.frankegan.recipe_box.model.PasskeySignUpRequest
import com.frankegan.recipe_box.model.ImportRequest
import com.frankegan.recipe_box.model.ImportResult
import com.frankegan.recipe_box.model.Invite
import com.frankegan.recipe_box.model.JoinRequest
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.model.ReorderShoppingItems
import com.frankegan.recipe_box.model.SessionResponse
import com.frankegan.recipe_box.model.ShoppingItem
import com.frankegan.recipe_box.model.SyncChanges
import com.frankegan.recipe_box.model.UpdateShoppingItem
import com.frankegan.recipe_box.model.User
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.plugins.sse.sse
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.json.Json

/** An error to show the user: the server's message, or a connection problem when [offline]. */
class ApiException(override val message: String, val offline: Boolean = false) : Exception(message)

/** The server's API. [token] is read for every request; [onUnauthorized] runs when the server rejects it. */
class RecipeBoxApi(
    serverUrl: String,
    private val token: () -> String?,
    private val onUnauthorized: () -> Unit,
) {
    private val client = HttpClient {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        install(SSE)
        // Only requests that ask for it get a timeout (reading photos with Gemini takes a while).
        install(HttpTimeout)
        defaultRequest {
            url(serverUrl)
            contentType(ContentType.Application.Json)
            token()?.let { bearerAuth(it) }
        }
    }

    suspend fun logout(): Unit = send { post("auth/logout") }

    /** Creates an account from an invite, with a new passkey. */
    suspend fun signUpWithPasskey(passkeys: Passkeys, request: PasskeySignUpRequest): SessionResponse {
        val prompt: PasskeyCeremony = send { post("auth/passkey/sign-up/start") { setBody(request) } }
        val answer = passkeys.create(prompt.options)
        return send { post("auth/passkey/sign-up/finish") { setBody(PasskeyFinish(prompt.ceremonyId, answer)) } }
    }

    suspend fun signInWithPasskey(passkeys: Passkeys): SessionResponse {
        val prompt: PasskeyCeremony = send { post("auth/passkey/sign-in/start") }
        val answer = passkeys.get(prompt.options)
        return send { post("auth/passkey/sign-in/finish") { setBody(PasskeyFinish(prompt.ceremonyId, answer)) } }
    }

    /** Adds a passkey to the signed-in account. */
    suspend fun addPasskey(passkeys: Passkeys) {
        val prompt: PasskeyCeremony = send { post("auth/passkey/add/start") }
        val answer = passkeys.create(prompt.options)
        send<Unit> { post("auth/passkey/add/finish") { setBody(PasskeyFinish(prompt.ceremonyId, answer)) } }
    }

    suspend fun createBox(name: String, id: String? = null): RecipeBox = send { post("boxes") { setBody(BoxRequest(name, id)) } }
    suspend fun renameBox(boxId: String, name: String): RecipeBox = send { put("boxes/$boxId") { setBody(BoxRequest(name)) } }
    suspend fun deleteBox(boxId: String): Unit = send { delete("boxes/$boxId") }

    suspend fun createInvite(boxId: String): Invite = send { post("boxes/$boxId/invites") }
    /** A code that lets someone create an account without joining a box. */
    suspend fun createAppInvite(): Invite = send { post("invites") }
    suspend fun join(code: String): RecipeBox = send { post("invites/join") { setBody(JoinRequest(code)) } }
    suspend fun members(boxId: String): List<User> = send { get("boxes/$boxId/members") }
    /** Removes someone from a box; pass your own id to leave it. */
    suspend fun removeMember(boxId: String, userId: String): Unit = send { delete("boxes/$boxId/members/$userId") }

    suspend fun createRecipe(boxId: String, content: RecipeContent, id: String? = null): Recipe =
        send { post("boxes/$boxId/recipes") { id?.let { parameter("id", it) }; setBody(content) } }
    suspend fun updateRecipe(recipeId: String, content: RecipeContent): Recipe =
        send { put("recipes/$recipeId") { setBody(content) } }
    suspend fun deleteRecipe(recipeId: String): Unit = send { delete("recipes/$recipeId") }
    /** [input] is a link to a recipe page or the recipe's text. */
    /** [files] are one PDF, or photos of the recipe's pages in order. */
    suspend fun importFiles(boxId: String, files: List<RecipeFile>): ImportResult = send {
        post("boxes/$boxId/import/files") {
            timeout { requestTimeoutMillis = 90_000; socketTimeoutMillis = 90_000 }
            setBody(ImportFilesRequest(files))
        }
    }

    suspend fun importRecipe(boxId: String, input: String, fresh: Boolean = false): ImportResult =
        send { post("boxes/$boxId/import") { setBody(ImportRequest(input, fresh)) } }
    suspend fun addToShopping(boxId: String, texts: List<String>, recipeId: String? = null, ids: List<String>? = null): List<ShoppingItem> =
        send { post("boxes/$boxId/shopping") { setBody(AddShoppingItems(texts, recipeId, ids)) } }
    suspend fun updateShoppingItem(itemId: String, text: String? = null, checked: Boolean? = null, aisle: Aisle? = null): List<ShoppingItem> =
        send { patch("shopping/$itemId") { setBody(UpdateShoppingItem(text, checked, aisle)) } }
    suspend fun deleteShoppingItem(itemId: String): List<ShoppingItem> = send { delete("shopping/$itemId") }
    suspend fun reorderShopping(boxId: String, itemIds: List<String>): List<ShoppingItem> =
        send { put("boxes/$boxId/shopping/order") { setBody(ReorderShoppingItems(itemIds)) } }
    /** Clears the whole list, or only what's checked off. */
    suspend fun clearShopping(boxId: String, onlyChecked: Boolean): List<ShoppingItem> =
        send { delete("boxes/$boxId/shopping") { if (onlyChecked) parameter("checked", "true") } }

    /** What changed since [since], the version the offline copy has (0 for everything). */
    suspend fun changes(since: Long): SyncChanges = send { get("changes") { parameter("since", since) } }

    /**
     * Emits the server's new version whenever anything in the user's boxes changes, and null each time
     * it (re)connects, since changes may have been missed meanwhile. Reconnects by itself if the
     * connection drops.
     */
    fun events(): Flow<Long?> = channelFlow {
        while (true) {
            try {
                // The server sends a heartbeat every 25s; without this, Android's 10s read timeout drops the
                // stream between heartbeats. A minute of silence still means it's dead, so reconnect.
                client.sse("events", request = { timeout { socketTimeoutMillis = 60_000 } }) {
                    incoming.collect { event ->
                        when (event.event) {
                            "ready" -> send(null)
                            "changed" -> send(event.data?.toLongOrNull())
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) { // on the web a failed fetch is a JsError, which isn't an Exception
                // Dropped (server restart, network change, Cloud Run's request timeout): try again shortly.
            }
            delay(3_000)
        }
    }

    suspend fun copyRecipe(recipeId: String, toBoxId: String, id: String? = null): Recipe =
        send { post("recipes/$recipeId/copy") { setBody(CopyRecipeRequest(toBoxId, id)) } }

    private suspend inline fun <reified T> send(request: HttpClient.() -> HttpResponse): T {
        val response = try {
            client.request()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) { // on the web a failed fetch is a JsError, which isn't an Exception
            throw ApiException("You're offline. Try again when you're connected.", offline = true)
        }
        if (response.status.isSuccess()) return response.body()
        if (response.status == HttpStatusCode.Unauthorized) {
            onUnauthorized()
            throw ApiException("Please sign in again.")
        }
        val message = runCatching { response.body<ApiError>().message }.getOrNull()
        throw ApiException(message ?: "Something went wrong (${response.status.value}).")
    }
}
