package com.frankegan.recipe_box.data

import com.frankegan.recipe_box.model.ApiError
import com.frankegan.recipe_box.model.BoxRequest
import com.frankegan.recipe_box.model.CopyRecipeRequest
import com.frankegan.recipe_box.model.ImportRequest
import com.frankegan.recipe_box.model.ImportResult
import com.frankegan.recipe_box.model.Invite
import com.frankegan.recipe_box.model.JoinRequest
import com.frankegan.recipe_box.model.Recipe
import com.frankegan.recipe_box.model.RecipeBox
import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.model.RegisterRequest
import com.frankegan.recipe_box.model.SessionResponse
import com.frankegan.recipe_box.model.User
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.basicAuth
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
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
import kotlinx.serialization.json.Json

/** An error to show the user: the server's message, or a connection problem. */
class ApiException(override val message: String) : Exception(message)

/** The server's API. [token] is read for every request; [onUnauthorized] runs when the server rejects it. */
class RecipeBoxApi(
    serverUrl: String,
    private val token: () -> String?,
    private val onUnauthorized: () -> Unit,
) {
    private val client = HttpClient {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        defaultRequest {
            url(serverUrl)
            contentType(ContentType.Application.Json)
            token()?.let { bearerAuth(it) }
        }
    }

    suspend fun register(request: RegisterRequest): SessionResponse = send { post("auth/register") { setBody(request) } }
    suspend fun login(username: String, password: String): SessionResponse =
        send(signingIn = true) { post("auth/login") { basicAuth(username, password) } }
    suspend fun logout(): Unit = send { post("auth/logout") }

    suspend fun boxes(): List<RecipeBox> = send { get("boxes") }
    suspend fun createBox(name: String): RecipeBox = send { post("boxes") { setBody(BoxRequest(name)) } }
    suspend fun renameBox(boxId: String, name: String): RecipeBox = send { put("boxes/$boxId") { setBody(BoxRequest(name)) } }
    suspend fun deleteBox(boxId: String): Unit = send { delete("boxes/$boxId") }

    suspend fun createInvite(boxId: String): Invite = send { post("boxes/$boxId/invites") }
    suspend fun join(code: String): RecipeBox = send { post("invites/join") { setBody(JoinRequest(code)) } }
    suspend fun members(boxId: String): List<User> = send { get("boxes/$boxId/members") }
    /** Removes someone from a box; pass your own id to leave it. */
    suspend fun removeMember(boxId: String, userId: String): Unit = send { delete("boxes/$boxId/members/$userId") }

    suspend fun recipes(boxId: String): List<Recipe> = send { get("boxes/$boxId/recipes") }
    suspend fun recipe(recipeId: String): Recipe = send { get("recipes/$recipeId") }
    suspend fun createRecipe(boxId: String, content: RecipeContent): Recipe =
        send { post("boxes/$boxId/recipes") { setBody(content) } }
    suspend fun updateRecipe(recipeId: String, content: RecipeContent): Recipe =
        send { put("recipes/$recipeId") { setBody(content) } }
    suspend fun deleteRecipe(recipeId: String): Unit = send { delete("recipes/$recipeId") }
    /** [input] is a link to a recipe page or the recipe's text. */
    suspend fun importRecipe(boxId: String, input: String, fresh: Boolean = false): ImportResult =
        send { post("boxes/$boxId/import") { setBody(ImportRequest(input, fresh)) } }
    suspend fun copyRecipe(recipeId: String, toBoxId: String): Recipe =
        send { post("recipes/$recipeId/copy") { setBody(CopyRecipeRequest(toBoxId)) } }

    private suspend inline fun <reified T> send(signingIn: Boolean = false, request: HttpClient.() -> HttpResponse): T {
        val response = try {
            client.request()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiException("Couldn't reach the server.")
        }
        if (response.status.isSuccess()) return response.body()
        if (response.status == HttpStatusCode.Unauthorized) {
            if (signingIn) throw ApiException("Wrong username or password.")
            onUnauthorized()
            throw ApiException("Please sign in again.")
        }
        val message = runCatching { response.body<ApiError>().message }.getOrNull()
        throw ApiException(message ?: "Something went wrong (${response.status.value}).")
    }
}
